package c2j.rt;

import java.nio.charset.Charset;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 컴파일 옵션 프로필 (docs/spec/compile-options.md). 원본이 어떤 옵션으로 컴파일됐는지에 따라 달라지는 동작을 정한다.
 * 변환된 프로그램은 생성자에서 {@link #use(CobOptions)} 로 자기 옵션을 알린다. 알리지 않으면 GnuCOBOL 기본값이다.
 */
public final class CobOptions {
    public enum Trunc { STD, OPT, BIN }

    public enum BinSize { IBM, GNU } // 2-4-8 / 1-2-4-8

    public enum DispSign { GNU, COMPAT, SEP }

    public enum Init { PICTURE, LOW }

    public enum Collate { ASCII, EBCDIC }

    public final Trunc trunc;
    public final BinSize binSize;
    public final DispSign dispSign;
    public final boolean zwb;
    public final boolean numprocPfd;
    public final boolean arithExtend;
    public final Init init;
    public final Collate collate;
    /** SSRANGE: 변환본이 첨자마다 범위를 검사하는가. 생성 코드가 정한다 (여기서는 표기만 왕복). */
    public final boolean ssrange;

    public static final CobOptions GNUCOBOL = new CobOptions(Trunc.STD, BinSize.GNU, DispSign.GNU, true, false, false,
            Init.PICTURE, Collate.ASCII, true);
    public static final CobOptions IBM = new CobOptions(Trunc.STD, BinSize.IBM, DispSign.COMPAT, true, false, false,
            Init.PICTURE, Collate.EBCDIC, true);

    private static volatile CobOptions current = GNUCOBOL;

    private CobOptions(Trunc trunc, BinSize binSize, DispSign dispSign, boolean zwb, boolean numprocPfd, boolean arithExtend,
                       Init init, Collate collate, boolean ssrange) {
        this.trunc = trunc;
        this.binSize = binSize;
        this.dispSign = dispSign;
        this.zwb = zwb;
        this.numprocPfd = numprocPfd;
        this.arithExtend = arithExtend;
        this.init = init;
        this.collate = collate;
        this.ssrange = ssrange;
    }

    public static CobOptions current() {
        return current;
    }

    /** 실행 단위의 옵션을 정한다. 변환된 프로그램의 생성자가 부른다. */
    public static void use(CobOptions o) {
        current = o;
    }

    /** 이 옵션에서 바뀐 비교 순서를 쓰는가. 소스의 PROGRAM COLLATING SEQUENCE 도 이걸로 켠다. */
    public CobOptions withCollate(Collate c) {
        return new CobOptions(trunc, binSize, dispSign, zwb, numprocPfd, arithExtend, init, c, ssrange);
    }

    /**
     * "ibm", "gnucobol", "TRUNC=BIN,DISPSIGN=COMPAT", "ibm,TRUNC=BIN" 처럼 프리셋과 옵션=값을 쉼표로 잇는다.
     * 뒤에 오는 것이 앞의 값을 덮는다. 모르는 이름·값은 IllegalArgumentException.
     */
    public static CobOptions parse(String spec) {
        Map<String, String> v = new LinkedHashMap<>(GNUCOBOL.toMap());
        if (spec != null) {
            for (String part : spec.split(",")) {
                String p = part.trim().toUpperCase(Locale.ROOT);
                if (p.isEmpty()) {
                    continue;
                }
                if (p.equals("GNUCOBOL") || p.equals("IBM")) {
                    v.putAll((p.equals("IBM") ? IBM : GNUCOBOL).toMap());
                    continue;
                }
                int eq = p.indexOf('=');
                if (eq < 0) {
                    throw new IllegalArgumentException("unknown preset: " + part.trim() + " (use gnucobol, ibm or NAME=VALUE)");
                }
                String name = p.substring(0, eq).trim();
                String val = p.substring(eq + 1).trim();
                if (!v.containsKey(name)) {
                    throw new IllegalArgumentException("unknown option: " + name + " (known: " + String.join(", ", v.keySet()) + ")");
                }
                v.put(name, val);
            }
        }
        try {
            return new CobOptions(
                    Trunc.valueOf(v.get("TRUNC")),
                    binSize(v.get("BINSIZE")),
                    DispSign.valueOf(v.get("DISPSIGN")),
                    yesNo("ZWB", v.get("ZWB")),
                    choice("NUMPROC", v.get("NUMPROC"), "NOPFD", "PFD"),
                    choice("ARITH", v.get("ARITH"), "COMPAT", "EXTEND"),
                    Init.valueOf(v.get("INIT")),
                    Collate.valueOf(v.get("COLLATE")),
                    yesNo("SSRANGE", v.get("SSRANGE")));
        } catch (IllegalArgumentException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("No enum constant")) {
                String bad = e.getMessage().substring(e.getMessage().lastIndexOf('.') + 1);
                throw new IllegalArgumentException("invalid option value: " + bad);
            }
            throw e;
        }
    }

    private static BinSize binSize(String v) {
        if ("2-4-8".equals(v)) {
            return BinSize.IBM;
        }
        if ("1-2-4-8".equals(v)) {
            return BinSize.GNU;
        }
        throw new IllegalArgumentException("BINSIZE must be 2-4-8 or 1-2-4-8: " + v);
    }

    /** off 값이면 false, on 값이면 true. 그 밖의 값은 거부. */
    private static boolean choice(String name, String v, String off, String on) {
        if (off.equals(v)) {
            return false;
        }
        if (on.equals(v)) {
            return true;
        }
        throw new IllegalArgumentException(name + " must be " + off + " or " + on + ": " + v);
    }

    private static boolean yesNo(String name, String v) {
        if ("YES".equals(v) || "Y".equals(v)) {
            return true;
        }
        if ("NO".equals(v) || "N".equals(v)) {
            return false;
        }
        throw new IllegalArgumentException(name + " must be YES or NO: " + v);
    }

    /** 옵션 이름 → 값 (parse 와 왕복된다). */
    public Map<String, String> toMap() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("TRUNC", trunc.name());
        m.put("BINSIZE", binSize == BinSize.IBM ? "2-4-8" : "1-2-4-8");
        m.put("DISPSIGN", dispSign.name());
        m.put("ZWB", zwb ? "YES" : "NO");
        m.put("NUMPROC", numprocPfd ? "PFD" : "NOPFD");
        m.put("ARITH", arithExtend ? "EXTEND" : "COMPAT");
        m.put("INIT", init.name());
        m.put("COLLATE", collate.name());
        m.put("SSRANGE", ssrange ? "YES" : "NO");
        return m;
    }

    /** "TRUNC=STD,BINSIZE=1-2-4-8,..." 전체 표기. */
    public String spec() {
        StringBuilder sb = new StringBuilder();
        toMap().forEach((k, val) -> sb.append(sb.length() == 0 ? "" : ",").append(k).append('=').append(val));
        return sb.toString();
    }

    public boolean isDefault() {
        return spec().equals(GNUCOBOL.spec());
    }

    // ---------------------------------------------------------------- EBCDIC 비교 순서 (cp037)

    private static final int[] EBCDIC_WEIGHT = new int[256];

    static {
        Charset cp = Charset.forName("IBM037");
        for (int i = 0; i < 256; i++) {
            byte[] b = String.valueOf((char) i).getBytes(cp);
            EBCDIC_WEIGHT[i] = b.length == 1 ? b[0] & 0xFF : i;
        }
    }

    /** 문자(ISO-8859-1 바이트) 하나의 비교 무게. ASCII 는 바이트 값, EBCDIC 은 cp037 코드. */
    public int weight(char c) {
        int b = c & 0xFF;
        return collate == Collate.EBCDIC ? EBCDIC_WEIGHT[b] : b;
    }

    /** 영숫자 문자열 비교 (같은 길이로 맞춘 뒤). */
    public int compareChars(String a, String b) {
        int n = Math.min(a.length(), b.length());
        for (int i = 0; i < n; i++) {
            int wa = weight(a.charAt(i));
            int wb = weight(b.charAt(i));
            if (wa != wb) {
                return wa < wb ? -1 : 1;
            }
        }
        return Integer.compare(a.length(), b.length());
    }

    @Override
    public String toString() {
        return spec();
    }
}
