package c2j.rt;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;

/**
 * 편집 숫자 항목 (NUMERIC-EDITED, RT-37). 숫자를 MOVE 하면 PICTURE 에 맞춰 편집한 문자열을 저장한다.
 * 저장된 값은 문자 그대로라 DISPLAY·비교·그룹 MOVE 는 영숫자처럼 동작한다.
 *
 * 지원 기호: 9, Z, *, 삽입 문자(, . B 0 /), 고정 부호(맨 앞·맨 뒤 + -), CR, DB, 부동 삽입(+ - $ 를 두 개 이상), V.
 * 정답은 harness/probes/batch/EDIT.cbl 을 GnuCOBOL 3.1.2 로 실행한 출력.
 */
public final class EditedField extends Field {
    /** 반복 표기((n))를 펼친 대문자 PICTURE. */
    private final String pic;
    public final int digits;
    public final int scale;
    /** 부동 삽입 문자('+', '-', '$'), 없으면 0. */
    private final char floating;

    public EditedField(String cobolName, Area area, int off, int len, String expandedPic) {
        super(cobolName, area, off, len);
        this.pic = expandedPic;
        this.floating = floatingChar(expandedPic);
        // 숫자 자리: 9 Z * 와 부동 삽입 문자(첫 자리 제외). 소수 자리: . 또는 V 뒤의 숫자 자리
        int d = 0;
        int s = 0;
        boolean afterPoint = false;
        boolean firstFloat = true;
        for (int i = 0; i < expandedPic.length(); i++) {
            char c = expandedPic.charAt(i);
            boolean digit = c == '9' || c == 'Z' || c == '*';
            if (floating != 0 && c == floating) {
                digit = !firstFloat;
                firstFloat = false;
            }
            if (c == '.' || c == 'V') {
                afterPoint = true;
            }
            if (digit) {
                d++;
                if (afterPoint) {
                    s++;
                }
            }
        }
        this.digits = d;
        this.scale = s;
    }

    @Override
    public boolean isNumericCategory() {
        return false;
    }

    /**
     * 숫자 v 를 편집해 저장한다. negative 는 보내는 쪽 부호. 잘린 결과가 0이면 부호는 양수로 쓴다.
     * GnuCOBOL 은 부동 삽입의 첫 자리도 숫자 한 자리를 받는다. 그 자리 숫자가 0이 아니면(값이 넘침)
     * 숫자 대신 부동 기호를 그 자리에 두고 나머지 자리는 0도 그대로 찍는다 (프로브 EDIT2).
     */
    public void edit(BigDecimal v, boolean negative) {
        int width = digits + (floating != 0 ? 1 : 0);
        BigInteger u = v.setScale(scale, RoundingMode.DOWN).unscaledValue().abs().mod(BigInteger.TEN.pow(width));
        String ds = u.toString();
        ds = Text.repeat('0', Math.max(0, width - ds.length())) + ds;
        boolean zero = u.signum() == 0;
        boolean neg = negative && !zero; // 편집 결과에는 -0 부호를 쓰지 않는다 (프로브 NEG ZERO)
        boolean hasNine = pic.indexOf('9') >= 0;
        boolean star = pic.indexOf('*') >= 0;
        char[] out = new char[pic.length()];
        // 값이 0이고 9 가 없으면: * 편집은 소수점만 남기고 모두 '*', 그 밖에는 모두 공백
        if (zero && !hasNine) {
            for (int i = 0; i < out.length; i++) {
                out[i] = star ? (pic.charAt(i) == '.' ? '.' : '*') : ' ';
            }
            store(out);
            return;
        }
        char fill = star ? '*' : ' ';
        boolean started = false;
        int di = 0;
        int o = 0;
        boolean firstFloat = true;
        int lastBlank = -1; // 부동 삽입 문자를 놓을 자리: 마지막으로 비운 위치
        for (int i = 0; i < pic.length(); i++) {
            char c = pic.charAt(i);
            if (c == 'V') {
                continue;
            }
            if (floating != 0 && c == floating) {
                if (firstFloat) {
                    firstFloat = false;
                    if (ds.charAt(di++) != '0') {
                        started = true;
                        out[o++] = floatSymbol(neg);
                    } else {
                        out[o] = ' ';
                        lastBlank = o++;
                    }
                    continue;
                }
                char d = ds.charAt(di++);
                if (!started && d == '0') {
                    out[o] = ' ';
                    lastBlank = o++;
                } else {
                    if (!started) {
                        started = true;
                        out[lastBlank] = floatSymbol(neg);
                    }
                    out[o++] = d;
                }
                continue;
            }
            switch (c) {
                case '9':
                    if (!started && floating != 0) {
                        out[lastBlank] = floatSymbol(neg);
                    }
                    started = true;
                    out[o++] = ds.charAt(di++);
                    break;
                case 'Z':
                case '*': {
                    char d = ds.charAt(di++);
                    if (!started && d == '0') {
                        out[o++] = c == '*' ? '*' : ' ';
                    } else {
                        started = true;
                        out[o++] = d;
                    }
                    break;
                }
                case '.':
                    if (!started) {
                        started = true;
                        if (floating != 0) {
                            out[lastBlank] = floatSymbol(neg);
                        }
                    }
                    out[o++] = '.';
                    break;
                case ',':
                case 'B':
                case '0':
                case '/': {
                    char ins = c == 'B' ? ' ' : c;
                    if (started) {
                        out[o++] = ins;
                    } else {
                        out[o] = fill;
                        lastBlank = o++;
                    }
                    break;
                }
                case '+':
                    out[o++] = neg ? '-' : '+';
                    break;
                case '-':
                    out[o++] = neg ? '-' : ' ';
                    break;
                case 'C':
                    out[o++] = neg ? 'C' : ' ';
                    out[o++] = neg ? 'R' : ' ';
                    i++;
                    break;
                case 'D':
                    out[o++] = neg ? 'D' : ' ';
                    out[o++] = neg ? 'B' : ' ';
                    i++;
                    break;
                default:
                    out[o++] = c;
                    break;
            }
        }
        store(out);
    }

    private char floatSymbol(boolean neg) {
        switch (floating) {
            case '+':
                return neg ? '-' : '+';
            case '-':
                return neg ? '-' : ' ';
            default:
                return floating;
        }
    }

    private void store(char[] out) {
        setRawBytes(new String(out).getBytes(StandardCharsets.ISO_8859_1));
    }

    /** 부동 삽입 문자: + - $ 중 같은 문자가 숫자 자리(9 Z *)보다 앞에 두 번 이상 나오면 그 문자. */
    static char floatingChar(String p) {
        for (char f : new char[]{'+', '-', '$'}) {
            int count = 0;
            for (int i = 0; i < p.length(); i++) {
                char c = p.charAt(i);
                if (c == '9' || c == 'Z' || c == '*' || c == '.' || c == 'V') {
                    break;
                }
                if (c == f) {
                    count++;
                }
            }
            if (count >= 2) {
                return f;
            }
        }
        return 0;
    }
}
