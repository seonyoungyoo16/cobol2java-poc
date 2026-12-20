package c2j.rt.tools;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import c2j.rt.Text;

/**
 * 메인프레임 고정 길이 레코드 파일의 EBCDIC ↔ ASCII 변환 (RT-46). 카피북에서 뽑은 레이아웃(c2j.conv.Main layout)을 따라
 * 항목마다 다르게 바꾼다:
 * <ul>
 * <li>X(영숫자·편집): 코드 페이지(기본 IBM037) ↔ ISO-8859-1 바이트. IBM037 은 256자 모두 Latin-1 과 1:1 이라 손실이 없다.</li>
 * <li>Z(존드 십진): 자리마다 존 F + 숫자 ↔ '0'~'9'. 부호 있는 항목의 마지막 바이트는 존 C(양수)·D(음수)를
 *     GnuCOBOL -fsign=EBCDIC 의 ASCII 오버펀치('{','A'~'I' / '}','J'~'R')로 바꾼다. 존 F 는 부호 없는 숫자.</li>
 * <li>P(COMP-3)·B(BINARY): 바이트를 그대로 둔다. 팩드는 니블(숫자 0~9, 부호 C·D·F)을 검사한다.</li>
 * </ul>
 * 규칙에 맞지 않는 바이트는 바꾸지 않고(존드는 문자로 바꿔) 그대로 두며, 위치를 보고하고 종료 코드 3을 낸다.
 * 문자 변환은 코드 페이지의 디코드 표(EBCDIC 바이트 → 문자)와 그 역표만 쓴다. JDK IBM037 인코더는 LF(U+000A)를
 * EBCDIC NL(0x15)로 보내 0x25 가 왕복 뒤 0x15 로 바뀌므로 인코더를 쓰지 않는다 (CodePageTest).
 *
 * <p>혼합 코드 페이지(IBM933 한국어: 한 바이트 문자 + SO(0x0E) … 두 바이트 문자 … SI(0x0F), RT-47): 문자 항목을 항목마다
 * 한 바이트 상태에서 시작해 읽고, ASCII 쪽 코드 페이지(기본 MS949)로 바꾼다. SO·SI 가 빠지면서 짧아진 만큼 뒤를 공백으로 채운다.
 * 거꾸로는 SO·SI 가 붙어 길어지므로, 뒤 공백을 줄여도 항목에 들어가지 않으면 자르지 않고 보고한다. SO 로 열고 SI 로 닫지 않은
 * 항목도 보고한다. JDK x-IBM933 은 KS X 1001 기호 6자를 glibc·KS X 1001 표준과 다른 유니코드로 읽어(가운뎃점 → U+30FB 등)
 * MS949 로 바꿀 수 없으므로 표준 쪽으로 고쳐 쓴다 (CodePageTest 가 glibc iconv 표 8,479줄과 비교).</p>
 *
 * <p>사용법: {@code java c2j.rt.tools.CodePage to-ascii|to-ebcdic <layout.tsv> <입력> <출력> [코드페이지 [ASCII쪽 코드페이지]]}
 * 기본은 IBM037 ↔ ISO-8859-1, IBM933 이면 ASCII 쪽 기본은 MS949.</p>
 */
public final class CodePage {
    /** 레이아웃 한 줄. */
    public static final class Field {
        private final String name;
        private final int offset;
        private final int length;
        private final char kind;
        private final boolean signed;

        public Field(String name, int offset, int length, char kind, boolean signed) {
            this.name = name;
            this.offset = offset;
            this.length = length;
            this.kind = kind;
            this.signed = signed;
        }

        public String name() {
            return name;
        }

        public int offset() {
            return offset;
        }

        public int length() {
            return length;
        }

        public char kind() {
            return kind;
        }

        public boolean signed() {
            return signed;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Field)) {
                return false;
            }
            Field o = (Field) other;
            return java.util.Objects.equals(name, o.name) && offset == o.offset && length == o.length && kind == o.kind && signed == o.signed;
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(name, offset, length, kind, signed);
        }

        @Override
        public String toString() {
            return "Field[name=" + name + ", offset=" + offset + ", length=" + length + ", kind=" + kind + ", signed=" + signed + "]";
        }
    }

    /** 변환 결과: 레코드 수와 규칙에 맞지 않은 위치. */
    public static final class Result {
        private final int records;
        private final List<String> issues;

        public Result(int records, List<String> issues) {
            this.records = records;
            this.issues = issues;
        }

        public int records() {
            return records;
        }

        public List<String> issues() {
            return issues;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Result)) {
                return false;
            }
            Result o = (Result) other;
            return records == o.records && java.util.Objects.equals(issues, o.issues);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(records, issues);
        }

        @Override
        public String toString() {
            return "Result[records=" + records + ", issues=" + issues + "]";
        }
    }

    private static final String POS = "{ABCDEFGHI";
    private static final String NEG = "}JKLMNOPQR";

    private CodePage() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 4 || !(args[0].equals("to-ascii") || args[0].equals("to-ebcdic"))) {
            System.err.println("usage: CodePage to-ascii|to-ebcdic <layout.tsv> <in> <out> [charset, default IBM037]");
            System.exit(1);
        }
        List<Field> layout = readLayout(Paths.get(args[1]));
        Charset cs = Charset.forName(args.length > 4 ? args[4] : "IBM037");
        Charset host = args.length > 5 ? Charset.forName(args[5]) : defaultHost(cs);
        byte[] in = Files.readAllBytes(Paths.get(args[2]));
        byte[] out = new byte[in.length];
        Result r = convert(args[0].equals("to-ascii"), layout, cs, host, in, out);
        Files.write(Paths.get(args[3]), out);
        System.out.println(args[0] + " " + cs.name() + " <-> " + host.name() + ": " + r.records() + " records, "
                + layout.size() + " fields, "
                + r.issues().size() + " issues");
        r.issues().stream().limit(20).forEach(s -> System.out.println("  " + s));
        System.exit(r.issues().isEmpty() ? 0 : 3);
    }

    public static List<Field> readLayout(Path p) throws IOException {
        List<Field> list = new ArrayList<>();
        for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
            if (Text.isBlank(line) || line.startsWith("#")) {
                continue;
            }
            String[] c = line.split("\t");
            list.add(new Field(c[0], Integer.parseInt(c[1]), Integer.parseInt(c[2]), c[3].charAt(0), c[6].equals("S")));
        }
        return list;
    }

    public static int recordLength(List<Field> layout) {
        return layout.stream().mapToInt(f -> f.offset() + f.length()).max().orElse(0);
    }

    /** 혼합(한 바이트 + SO/SI 두 바이트) 코드 페이지인가. */
    public static boolean isMixed(Charset cs) {
        return cs.newEncoder().maxBytesPerChar() > 1;
    }

    /** ASCII 쪽 기본 코드 페이지: 혼합이면 MS949(CP949), 아니면 ISO-8859-1. */
    public static Charset defaultHost(Charset cs) {
        return isMixed(cs) ? Charset.forName("x-windows-949") : StandardCharsets.ISO_8859_1;
    }

    /** in 을 out(같은 길이)으로 바꾼다. toAscii=false 면 ASCII → EBCDIC. */
    public static Result convert(boolean toAscii, List<Field> layout, Charset cs, byte[] in, byte[] out) {
        return convert(toAscii, layout, cs, defaultHost(cs), in, out);
    }

    /** host: ASCII 쪽 문자 코드 페이지. 한 바이트 코드 페이지는 ISO-8859-1 만 받는다. */
    public static Result convert(boolean toAscii, List<Field> layout, Charset cs, Charset host, byte[] in, byte[] out) {
        boolean mixed = isMixed(cs);
        if (!mixed && !host.equals(StandardCharsets.ISO_8859_1)) {
            throw new IllegalArgumentException("single-byte " + cs.name() + " converts only to ISO-8859-1");
        }
        int len = recordLength(layout);
        if (len == 0 || in.length % len != 0) {
            throw new IllegalArgumentException("file size " + in.length + " is not a multiple of record length " + len);
        }
        System.arraycopy(in, 0, out, 0, in.length); // 레이아웃이 덮지 않는 바이트는 그대로
        List<String> issues = new ArrayList<>();
        int[][] t = tables(cs);
        int[] dec = t[0];
        int[] enc = t[1];
        int records = in.length / len;
        for (int r = 0; r < records; r++) {
            for (Field f : layout) {
                int at = r * len + f.offset();
                switch (f.kind()) {
                    case 'X':
                        if (mixed) {
                            mixedText(toAscii, cs, host, in, out, at, r, f, issues);
                        } else {
                            text(toAscii, dec, enc, in, out, at, f.length(), r, f, issues);
                        }
                        break;
                    case 'Z':
                        zoned(toAscii, in, out, at, f, r, issues, dec, enc);
                        break;
                    case 'P':
                        packed(in, at, f, r, issues);
                        break;
                    case 'B':
                        break;
                    default:
                        throw new IllegalArgumentException("unknown kind " + f.kind() + " at " + f.name());
                }
            }
        }
        return new Result(records, issues);
    }

    /**
     * {EBCDIC → Latin-1, Latin-1 → EBCDIC} 표. 디코드 결과가 Latin-1 밖이거나 두 바이트가 같은 문자로 가면 그 칸은 -1
     * (변환할 수 없는 바이트로 보고된다).
     */
    static int[][] tables(Charset cs) {
        CharsetDecoder d = cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        int[] dec = new int[256];
        int[] enc = new int[256];
        java.util.Arrays.fill(enc, -1);
        for (int b = 0; b < 256; b++) {
            dec[b] = -1;
            try {
                CharBuffer c = d.reset().decode(ByteBuffer.wrap(new byte[] {(byte) b}));
                if (c.length() == 1 && c.get(0) <= 0xFF) {
                    dec[b] = c.get(0);
                }
            } catch (CharacterCodingException e) {
                // -1 그대로
            }
        }
        // JDK 의 IBM037·IBM1047 계열은 NL(0x15)과 LF(0x25)를 둘 다 U+000A 로 읽는다. IBM CDRA 표(glibc iconv,
        // Python cp037 과 같음)대로 NL 은 U+0085 로 둔다 (CodePageTest 가 glibc 표와 256바이트 비교).
        if (dec[0x15] == 0x0A && dec[0x25] == 0x0A && java.util.Arrays.stream(dec).noneMatch(v -> v == 0x85)) {
            dec[0x15] = 0x85;
        }
        for (int b = 0; b < 256; b++) {
            if (dec[b] >= 0) {
                enc[dec[b]] = enc[dec[b]] == -1 ? b : -2; // -2: 둘 이상이 같은 문자
            }
        }
        for (int c = 0; c < 256; c++) {
            if (enc[c] == -2) {
                enc[c] = -1;
                for (int b = 0; b < 256; b++) {
                    if (dec[b] == c) {
                        dec[b] = -1;
                    }
                }
            }
        }
        return new int[][] {dec, enc};
    }

    private static void text(boolean toAscii, int[] dec, int[] enc, byte[] in, byte[] out, int at,
                             int n, int rec, Field f, List<String> issues) {
        for (int i = 0; i < n; i++) {
            Integer b = one(toAscii, dec, enc, in[at + i]);
            if (b == null) {
                issues.add(where(rec, f, in, at, n) + " byte " + i + " has no mapping");
            } else {
                out[at + i] = (byte) (int) b;
            }
        }
    }

    /** 한 바이트를 바꾼다. 대응이 없으면 null. */
    private static Integer one(boolean toAscii, int[] dec, int[] enc, byte b) {
        int v = (toAscii ? dec : enc)[b & 0xFF];
        return v < 0 ? null : v;
    }

    // ---------------------------------------------------------------- 혼합 코드 페이지 (RT-47)

    /** JDK x-IBM933 이 읽는 유니코드 → glibc iconv·KS X 1001 표준 유니코드. 쓸 때는 거꾸로. */
    private static final String[][] IBM933_FIX = {
        {"\u30FB", "\u00B7"}, // 0x4143 가운뎃점
        {"\u2010", "\u00AD"}, // 0x4148 붙임표
        {"\u2014", "\u2015"}, // 0x4149 가로줄
        {"\u301C", "\u223C"}, // 0x42A1 물결
        {"\u02DC", "\uFF5E"}, // 0x4954 전각 물결
        {"\u25C9", "\u2299"}, // 0x496F 원 안의 점
    };

    private static boolean fixesApply(Charset cs) {
        return cs.name().equals("x-IBM933");
    }

    /** 혼합 코드 페이지 바이트(항목 하나, 한 바이트 상태에서 시작) → 문자열. SO/SI 짝이 안 맞거나 읽을 수 없으면 예외. */
    public static String decodeMixed(byte[] b, int off, int len, Charset cs) throws CharacterCodingException {
        boolean dbcs = false;
        for (int i = off; i < off + len; i++) {
            if (b[i] == 0x0E) {
                if (dbcs) {
                    throw new CharacterCodingException();
                }
                dbcs = true;
            } else if (b[i] == 0x0F) {
                if (!dbcs) {
                    throw new CharacterCodingException();
                }
                dbcs = false;
            } else if (dbcs) {
                i++; // 두 바이트 문자: 둘째 바이트가 0x0E·0x0F 여도 문자 바이트다
                if (i >= off + len) {
                    throw new CharacterCodingException();
                }
            }
        }
        if (dbcs) {
            throw new CharacterCodingException(); // SO 로 열고 SI 로 닫지 않음
        }
        String s = strict(cs).decode(ByteBuffer.wrap(b, off, len)).toString();
        if (fixesApply(cs)) {
            for (String[] f : IBM933_FIX) {
                s = s.replace(f[0], f[1]);
            }
        }
        return s;
    }

    /** 문자열 → 혼합 코드 페이지 바이트 (SO/SI 포함). */
    public static byte[] encodeMixed(String s, Charset cs) throws CharacterCodingException {
        if (fixesApply(cs)) {
            for (String[] f : IBM933_FIX) {
                s = s.replace(f[1], f[0]);
            }
        }
        return bytes(strictEnc(cs).encode(CharBuffer.wrap(s)));
    }

    private static CharsetDecoder strict(Charset cs) {
        return cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
    }

    private static java.nio.charset.CharsetEncoder strictEnc(Charset cs) {
        return cs.newEncoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
    }

    private static byte[] bytes(ByteBuffer bb) {
        byte[] x = new byte[bb.remaining()];
        bb.get(x);
        return x;
    }

    private static void mixedText(boolean toAscii, Charset cs, Charset host, byte[] in, byte[] out, int at, int rec,
                                  Field f, List<String> issues) {
        int n = f.length();
        byte[] conv;
        try {
            if (toAscii) {
                conv = bytes(strictEnc(host).encode(CharBuffer.wrap(decodeMixed(in, at, n, cs))));
            } else {
                String s = strict(host).decode(ByteBuffer.wrap(in, at, n)).toString();
                conv = encodeMixed(s, cs);
                if (conv.length > n) {
                    conv = encodeMixed(Text.stripTrailing(s), cs); // SO/SI 가 붙어 길어진 만큼 뒤 공백을 줄여 본다
                }
            }
        } catch (CharacterCodingException e) {
            issues.add(where(rec, f, in, at, n) + (toAscii ? " is not valid " + cs.name() + " (SO/SI or code)"
                    : " is not valid " + host.name() + " or has no " + cs.name() + " mapping"));
            return;
        }
        if (conv.length > n) {
            issues.add(where(rec, f, in, at, n) + " needs " + conv.length + " bytes (" + n + " available)");
            return;
        }
        System.arraycopy(conv, 0, out, at, conv.length);
        java.util.Arrays.fill(out, at + conv.length, at + n, toAscii ? (byte) 0x20 : (byte) 0x40);
    }

    private static void zoned(boolean toAscii, byte[] in, byte[] out, int at, Field f, int rec, List<String> issues,
                              int[] dec, int[] enc) {
        for (int i = 0; i < f.length(); i++) {
            int b = in[at + i] & 0xFF;
            boolean last = i == f.length() - 1;
            Integer v = toAscii ? zonedToAscii(b, last && f.signed()) : zonedToEbcdic(b, last && f.signed());
            if (v == null) {
                issues.add(where(rec, f, in, at, f.length()) + " byte " + i + " is not a zoned digit");
                Integer c = one(toAscii, dec, enc, (byte) b); // 존드가 아닌 바이트(공백 등)는 문자로 바꿔 둔다
                if (c != null) {
                    out[at + i] = (byte) (int) c;
                }
            } else {
                out[at + i] = (byte) (int) v;
            }
        }
    }

    static Integer zonedToAscii(int b, boolean signByte) {
        int zone = b >>> 4;
        int d = b & 0x0F;
        if (d > 9) {
            return null;
        }
        if (zone == 0xF) {
            return '0' + d;
        }
        if (signByte && zone == 0xC) {
            return (int) POS.charAt(d);
        }
        if (signByte && zone == 0xD) {
            return (int) NEG.charAt(d);
        }
        return null;
    }

    static Integer zonedToEbcdic(int b, boolean signByte) {
        if (b >= '0' && b <= '9') {
            return 0xF0 | (b - '0');
        }
        if (signByte && POS.indexOf(b) >= 0) {
            return 0xC0 | POS.indexOf(b);
        }
        if (signByte && NEG.indexOf(b) >= 0) {
            return 0xD0 | NEG.indexOf(b);
        }
        return null;
    }

    private static void packed(byte[] in, int at, Field f, int rec, List<String> issues) {
        for (int i = 0; i < f.length(); i++) {
            int hi = (in[at + i] & 0xF0) >>> 4;
            int lo = in[at + i] & 0x0F;
            boolean last = i == f.length() - 1;
            if (hi > 9 || (!last && lo > 9) || (last && lo != 0xC && lo != 0xD && lo != 0xF)) {
                issues.add(where(rec, f, in, at, f.length()) + " is not valid COMP-3");
                return;
            }
        }
    }

    private static String where(int rec, Field f, byte[] in, int at, int n) {
        return "record " + (rec + 1) + " " + f.name() + " @" + f.offset() + " [" + Text.hex(in, at, at + n) + "]";
    }
}
