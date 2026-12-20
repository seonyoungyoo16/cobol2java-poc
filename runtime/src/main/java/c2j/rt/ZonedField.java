package c2j.rt;

import java.math.BigDecimal;
import java.math.BigInteger;

/**
 * USAGE DISPLAY 숫자 (존드 십진). 부호는 마지막 자리 오버펀치(EBCDIC 규약, ASCII 코드로 저장).
 * 양수 {ABCDEFGHI, 음수 }JKLMNOPQR. GnuCOBOL -fsign=EBCDIC 과 같은 동작.
 */
public final class ZonedField extends NumericField {
    static final String POS = "{ABCDEFGHI";
    static final String NEG = "}JKLMNOPQR";

    public ZonedField(String cobolName, Area area, int off, int digits, int scale, boolean signed) {
        super(cobolName, area, off, digits, digits, scale, signed);
    }

    @Override
    public BigDecimal get() {
        byte[] b = area.bytes;
        BigInteger acc = BigInteger.ZERO;
        long small = 0;
        boolean negative = false;
        for (int i = 0; i < len; i++) {
            char c = (char) (b[off + i] & 0xFF);
            int d;
            if (i == len - 1 && signed) {
                int p = POS.indexOf(c);
                int n = NEG.indexOf(c);
                if (p >= 0) {
                    d = p;
                } else if (n >= 0) {
                    d = n;
                    negative = true;
                } else {
                    d = digitOf(c);
                    // GnuCOBOL·NUMPROC(NOPFD): 부호 없는 형태로 저장된 부호 필드를 읽으면 양수 오버펀치로 정규화한다.
                    // NUMPROC(PFD) 는 부호를 고치지 않는다
                    if (c >= '0' && c <= '9' && !CobOptions.current().numprocPfd) {
                        b[off + i] = (byte) POS.charAt(d);
                    }
                }
            } else {
                d = digitOf(c);
            }
            if (len <= 18) {
                small = small * 10 + d;
            } else {
                acc = acc.multiply(BigInteger.TEN).add(BigInteger.valueOf(d));
            }
        }
        BigInteger u = len <= 18 ? BigInteger.valueOf(small) : acc;
        if (negative) {
            u = u.negate();
        }
        return new BigDecimal(u, scale);
    }

    /**
     * 숫자가 아닌 바이트가 들어 있는지 (부호 필드의 마지막 자리 오버펀치는 정상으로 본다).
     * 이런 값은 산술 규칙이 아니라 GnuCOBOL이 실제로 하는 바이트 동작을 따라야 결과가 같다 (harness/probes/PROBENUMB.cbl).
     */
    public boolean hasNonDigit() {
        for (int i = 0; i < len; i++) {
            char c = (char) (area.bytes[off + i] & 0xFF);
            if (c >= '0' && c <= '9') {
                continue;
            }
            if (i == len - 1 && signed && (POS.indexOf(c) >= 0 || NEG.indexOf(c) >= 0)) {
                continue;
            }
            return true;
        }
        return false;
    }

    /**
     * 숫자가 아닌 바이트가 든 부호 없는 정수 존드 필드에서 존드 필드로 MOVE (GnuCOBOL 3.1.2 -fsign=EBCDIC 실측):
     * 길이가 같고 둘 다 부호 없음 → 바이트 그대로. 그 밖에는 오른쪽 맞춤 복사, 공백·NUL → '0', 왼쪽은 '0'으로 채움,
     * 받는 쪽이 부호 필드면 마지막 바이트가 숫자일 때 양수 오버펀치, 아니면 '{'(+0).
     */
    void moveInvalidFrom(ZonedField src) {
        byte[] s = src.area.bytes;
        int n = src.len;
        if (n == len && !signed) {
            System.arraycopy(s, src.off, area.bytes, off, len);
            return;
        }
        for (int i = 0; i < len; i++) {
            int si = src.off + n - len + i;
            byte b = si >= src.off ? s[si] : (byte) '0';
            if (b == 0 || b == ' ') {
                b = '0';
            }
            if (i == len - 1 && signed) {
                b = b >= '0' && b <= '9' ? (byte) POS.charAt(b - '0') : (byte) '{';
            }
            area.bytes[off + i] = b;
        }
    }

    /** 숫자가 아닌 바이트가 든 정수 필드의 DISPLAY: 바이트 그대로, 'B'만 공백. 부호 필드는 앞에 부호, 마지막 자리는 오버펀치를 풀고 숫자가 아니면 '0'. */
    @Override
    public String displayText() {
        if (CobOptions.current().dispSign != CobOptions.DispSign.GNU) {
            return ibmDisplayText(CobOptions.current().dispSign);
        }
        if (scale != 0 || !hasNonDigit()) {
            return super.displayText();
        }
        StringBuilder sb = new StringBuilder(len + 1);
        boolean negative = false;
        for (int i = 0; i < len; i++) {
            char c = (char) (area.bytes[off + i] & 0xFF);
            if (i == len - 1 && signed) {
                int p = POS.indexOf(c);
                int q = NEG.indexOf(c);
                negative = q >= 0;
                c = p >= 0 ? (char) ('0' + p) : q >= 0 ? (char) ('0' + q) : c >= '0' && c <= '9' ? c : '0';
            } else if (c == 'B') {
                c = ' ';
            }
            sb.append(c);
        }
        return signed ? (negative ? "-" : "+") + sb : sb.toString();
    }

    /** 존드는 오버펀치가 음수면 값이 0이어도 음수로 보낸다 (RT-33: '0000000000}' → '}' 유지). */
    @Override
    public boolean negativeForMove() {
        return signed && NEG.indexOf((char) (area.bytes[off + len - 1] & 0xFF)) >= 0;
    }

    @Override
    protected boolean keepsNegativeZero() {
        return true;
    }

    private static int digitOf(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        return c & 0x0F;
    }

    @Override
    protected void storeUnscaled(BigInteger unscaled, boolean negative) {
        String s = unscaled.toString();
        s = Text.repeat('0', digits - s.length()) + s;
        char[] cs = s.toCharArray();
        if (signed) {
            int last = cs[digits - 1] - '0';
            cs[digits - 1] = negative ? NEG.charAt(last) : POS.charAt(last);
        }
        for (int i = 0; i < digits; i++) {
            area.bytes[off + i] = (byte) cs[i];
        }
    }

    @Override
    public boolean isValidNumeric() {
        for (int i = 0; i < len; i++) {
            char c = (char) (area.bytes[off + i] & 0xFF);
            boolean ok = c >= '0' && c <= '9';
            if (!ok && i == len - 1 && signed) {
                ok = POS.indexOf(c) >= 0 || NEG.indexOf(c) >= 0;
            }
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /** IBM DISPSIGN=COMPAT: 존드 항목은 저장된 바이트(오버펀치 포함) 그대로 보인다. SEP 은 공통 규칙. */
    @Override
    protected String ibmDisplayText(CobOptions.DispSign mode) {
        if (mode == CobOptions.DispSign.COMPAT) {
            return raw();
        }
        return super.ibmDisplayText(mode);
    }
}
