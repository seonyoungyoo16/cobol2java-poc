package c2j.harness;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 레코드 배치(카피북 → c2j.conv.Main layout 의 TSV)로 원본·변환본 레코드를 필드 단위로 비교한다.
 * <p>
 * 필드 종류: X 문자, Z 존 10진(부호는 마지막 바이트 오버펀치, GnuCOBOL -fsign=EBCDIC), P 팩 10진(COMP-3),
 * B 2진(빅엔디언). 숫자로 읽을 수 없는 바이트는 숫자 값 없이 원문만 보인다.
 */
public final class FieldDiff {

    public record Field(String name, int offset, int length, char kind, int digits, int scale, boolean signed) {
        public boolean numeric() {
            return kind == 'Z' || kind == 'P' || kind == 'B';
        }
    }

    /** 다른 필드 하나. cobolNum·javaNum 은 숫자 필드를 읽을 수 있을 때만. */
    public record Change(String field, int offset, int length, String cobol, String java, BigDecimal cobolNum, BigDecimal javaNum) {
        public BigDecimal delta() {
            return cobolNum == null || javaNum == null ? null : javaNum.subtract(cobolNum);
        }
    }

    private FieldDiff() {
    }

    /** layout TSV (# 머리줄, name offset length kind digits scale signed(S|U)). */
    public static List<Field> parse(String tsv) {
        List<Field> out = new ArrayList<>();
        for (String line : tsv.split("\n")) {
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] f = line.split("\t");
            if (f.length < 7) {
                continue;
            }
            out.add(new Field(f[0], Integer.parseInt(f[1]), Integer.parseInt(f[2]), f[3].charAt(0), Integer.parseInt(f[4]),
                    Integer.parseInt(f[5]), f[6].startsWith("S")));
        }
        return out;
    }

    /**
     * 같은 위치의 두 레코드에서 다른 필드. 레이아웃이 덮지 않는 바이트가 다르면 "(배치 밖 n–m)" 필드로 낸다.
     * 길이가 다르면 짧은 쪽은 공백 없이 잘린 것으로 본다.
     */
    public static List<Change> diff(List<Field> layout, byte[] a, byte[] b) {
        List<Change> out = new ArrayList<>();
        int covered = 0;
        for (Field f : layout) {
            byte[] x = slice(a, f.offset(), f.length());
            byte[] y = slice(b, f.offset(), f.length());
            if (!java.util.Arrays.equals(x, y)) {
                out.add(new Change(f.name(), f.offset(), f.length(), show(f, x), show(f, y), number(f, x), number(f, y)));
            }
            covered = Math.max(covered, f.offset() + f.length());
        }
        int n = Math.max(a.length, b.length);
        if (n > covered) {
            byte[] x = slice(a, covered, n - covered);
            byte[] y = slice(b, covered, n - covered);
            if (!java.util.Arrays.equals(x, y)) {
                out.add(new Change("(배치 밖 " + (covered + 1) + "–" + n + ")", covered, n - covered, text(x), text(y), null, null));
            }
        }
        return out;
    }

    /** 줄 단위 산출물(SYSOUT 등): 줄 전체를 하나의 필드로. */
    public static Change line(byte[] a, byte[] b) {
        return new Change("줄", 0, Math.max(a.length, b.length), text(a), text(b), null, null);
    }

    static byte[] slice(byte[] r, int off, int len) {
        if (off >= r.length) {
            return new byte[0];
        }
        return java.util.Arrays.copyOfRange(r, off, Math.min(r.length, off + len));
    }

    /** 사람이 읽는 값: 숫자 필드는 "부호 숫자.소수" (원문 바이트도 함께), 문자는 그대로. */
    static String show(Field f, byte[] v) {
        if (!f.numeric()) {
            return text(v);
        }
        BigDecimal n = number(f, v);
        if (n == null) {
            return text(v);
        }
        String s = n.toPlainString();
        return f.kind() == 'Z' ? s + " [" + text(v) + "]" : s;
    }

    /** 숫자 필드 값. 읽을 수 없는 바이트(숫자가 아닌 존, 잘못된 팩 부호)면 null. */
    public static BigDecimal number(Field f, byte[] v) {
        if (v.length != f.length() || v.length == 0) {
            return null;
        }
        try {
            return switch (f.kind()) {
                case 'Z' -> zoned(v, f.scale());
                case 'P' -> packed(v, f.scale());
                case 'B' -> new BigDecimal(new BigInteger(f.signed() ? v : unsigned(v)), f.scale());
                default -> null;
            };
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static byte[] unsigned(byte[] v) {
        byte[] u = new byte[v.length + 1];
        System.arraycopy(v, 0, u, 1, v.length);
        return u;
    }

    private static BigDecimal zoned(byte[] v, int scale) {
        StringBuilder digits = new StringBuilder();
        boolean neg = false;
        for (int i = 0; i < v.length; i++) {
            int c = v[i] & 0xFF;
            if (c >= '0' && c <= '9') {
                digits.append((char) c);
            } else if (i == v.length - 1 && c == '{') {
                digits.append('0');
            } else if (i == v.length - 1 && c >= 'A' && c <= 'I') {
                digits.append((char) ('1' + c - 'A'));
            } else if (i == v.length - 1 && c == '}') {
                digits.append('0');
                neg = true;
            } else if (i == v.length - 1 && c >= 'J' && c <= 'R') {
                digits.append((char) ('1' + c - 'J'));
                neg = true;
            } else {
                throw new NumberFormatException("not zoned");
            }
        }
        BigDecimal n = new BigDecimal(new BigInteger(digits.toString()), scale);
        return neg ? n.negate() : n;
    }

    private static BigDecimal packed(byte[] v, int scale) {
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < v.length; i++) {
            int hi = (v[i] >> 4) & 0xF;
            int lo = v[i] & 0xF;
            if (hi > 9) {
                throw new NumberFormatException("bad packed digit");
            }
            digits.append((char) ('0' + hi));
            if (i < v.length - 1) {
                if (lo > 9) {
                    throw new NumberFormatException("bad packed digit");
                }
                digits.append((char) ('0' + lo));
            } else if (lo < 0xA) {
                throw new NumberFormatException("bad packed sign");
            } else {
                BigDecimal n = new BigDecimal(new BigInteger(digits.toString()), scale);
                return lo == 0xD || lo == 0xB ? n.negate() : n;
            }
        }
        throw new NumberFormatException("empty");
    }

    /** 출력 가능한 ASCII 는 그대로, 나머지는 \xHH. */
    public static String text(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            int c = x & 0xFF;
            sb.append(c >= 32 && c < 127 ? String.valueOf((char) c) : String.format("\\x%02X", c));
        }
        return sb.toString();
    }

    /** 테스트용. */
    static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }
}
