package c2j.conv;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 변환 시점의 컴파일 옵션 (docs/spec/compile-options.md). 런타임 c2j.rt.CobOptions 와 같은 표기·같은 규칙이다
 * (변환기는 런타임에 의존하지 않으므로 표만 같은 것을 둔다. 두 쪽이 같게 해석하는지는 CompileOptionsTest 가 확인한다).
 * 변환기가 직접 쓰는 것은 BINSIZE(레이아웃), ARITH(자릿수 한도), INIT(초깃값)이고, 나머지는 생성된 Java 가 런타임에 넘긴다.
 */
public final class CompileOptions {
    private static final Map<String, List<String>> VALUES = new LinkedHashMap<>();
    private static final Map<String, String> GNUCOBOL = new LinkedHashMap<>();
    private static final Map<String, String> IBM = new LinkedHashMap<>();

    static {
        def("TRUNC", "STD", "STD", "STD", "OPT", "BIN");
        def("BINSIZE", "1-2-4-8", "2-4-8", "2-4-8", "1-2-4-8");
        def("DISPSIGN", "GNU", "COMPAT", "GNU", "COMPAT", "SEP");
        def("ZWB", "YES", "YES", "YES", "NO");
        def("NUMPROC", "NOPFD", "NOPFD", "NOPFD", "PFD");
        def("ARITH", "COMPAT", "COMPAT", "COMPAT", "EXTEND");
        def("INIT", "PICTURE", "PICTURE", "PICTURE", "LOW");
        def("COLLATE", "ASCII", "EBCDIC", "ASCII", "EBCDIC");
        // SSRANGE: 변환본의 첨자 검사. 두 프리셋 모두 YES(첨자마다 검사해 멈춤)가 기본이다 — 원본 컴파일러의 기본값(NOSSRANGE·검사 없음)과
        // 일부러 다르게 둔 안전 쪽 선택이다 (docs/spec/occurs.md). NO 는 원본처럼 검사하지 않고 주소대로 읽고 쓴다.
        def("SSRANGE", "YES", "YES", "YES", "NO");
    }

    private static void def(String name, String gnu, String ibm, String... values) {
        VALUES.put(name, List.of(values));
        GNUCOBOL.put(name, gnu);
        IBM.put(name, ibm);
    }

    public static final CompileOptions DEFAULT = new CompileOptions(GNUCOBOL);

    private final Map<String, String> v;

    private CompileOptions(Map<String, String> v) {
        this.v = new LinkedHashMap<>(v);
    }

    /** "ibm", "gnucobol", "TRUNC=BIN,DISPSIGN=COMPAT", "ibm,TRUNC=BIN". 모르는 이름·값은 IllegalArgumentException. */
    public static CompileOptions parse(String spec) {
        Map<String, String> v = new LinkedHashMap<>(GNUCOBOL);
        if (spec != null) {
            for (String part : spec.split(",")) {
                String p = part.trim().toUpperCase(Locale.ROOT);
                if (p.isEmpty()) {
                    continue;
                }
                if (p.equals("GNUCOBOL") || p.equals("IBM")) {
                    v.putAll(p.equals("IBM") ? IBM : GNUCOBOL);
                    continue;
                }
                int eq = p.indexOf('=');
                if (eq < 0) {
                    throw new IllegalArgumentException("unknown preset: " + part.trim() + " (use gnucobol, ibm or NAME=VALUE)");
                }
                String name = p.substring(0, eq).trim();
                String val = p.substring(eq + 1).trim();
                if (val.equals("Y")) {
                    val = "YES";
                } else if (val.equals("N")) {
                    val = "NO";
                }
                List<String> allowed = VALUES.get(name);
                if (allowed == null) {
                    throw new IllegalArgumentException("unknown option: " + name + " (known: " + String.join(", ", VALUES.keySet()) + ")");
                }
                if (!allowed.contains(val)) {
                    throw new IllegalArgumentException(name + " must be one of " + String.join(", ", allowed) + ": " + val);
                }
                v.put(name, val);
            }
        }
        return new CompileOptions(v);
    }

    public String get(String name) {
        return v.get(name);
    }

    /** BINARY 크기: 1~2자리를 1바이트로 잡는가 (BINSIZE=1-2-4-8). */
    public boolean binaryOneByte() {
        return v.get("BINSIZE").equals("1-2-4-8");
    }

    /** 숫자 PIC·리터럴 최대 자릿수 (ARITH). */
    public int maxDigits() {
        return v.get("ARITH").equals("EXTEND") ? 31 : 18;
    }

    /** 첨자마다 범위를 검사하는가 (SSRANGE=YES). NO 면 원본(NOSSRANGE)처럼 01 영역 안에서 주소대로 읽고 쓴다. */
    public boolean subscriptCheck() {
        return v.get("SSRANGE").equals("YES");
    }

    public boolean initLow() {
        return v.get("INIT").equals("LOW");
    }

    /** "TRUNC=STD,BINSIZE=1-2-4-8,..." 전체 표기 (런타임 CobOptions.spec() 와 같은 순서). */
    public String spec() {
        StringBuilder sb = new StringBuilder();
        v.forEach((k, val) -> sb.append(sb.length() == 0 ? "" : ",").append(k).append('=').append(val));
        return sb.toString();
    }

    public boolean isDefault() {
        return v.equals(GNUCOBOL);
    }

    /** 원본과 비교할 수 없는 값이면 그 이유 (변환 경고·인벤토리용). 비교할 수 있으면 빈 목록. */
    public List<String> unverifiable() {
        List<String> r = new java.util.ArrayList<>();
        if (v.get("TRUNC").equals("OPT")) {
            r.add("TRUNC=OPT runs as TRUNC=STD (results differ only for data that exceeds its PICTURE)");
        }
        if (!v.get("DISPSIGN").equals("GNU")) {
            r.add("DISPSIGN=" + v.get("DISPSIGN") + " follows the IBM documentation; GnuCOBOL cannot reproduce it");
        }
        if (v.get("ZWB").equals("NO")) {
            r.add("ZWB=NO follows the IBM documentation; GnuCOBOL cannot reproduce it");
        }
        if (v.get("NUMPROC").equals("PFD")) {
            r.add("NUMPROC=PFD follows the IBM documentation; GnuCOBOL cannot reproduce it");
        }
        if (v.get("COLLATE").equals("EBCDIC")) {
            r.add("COLLATE=EBCDIC: indexed-file key order cannot be compared with GnuCOBOL (comparisons can)");
        }
        return r;
    }

    /** 원본 쪽(GnuCOBOL 3.1.2) 컴파일 플래그. 재현할 수 없는 값은 플래그가 없다 (unverifiable 참조). */
    public String gnuCobolFlags() {
        StringBuilder sb = new StringBuilder();
        if (v.get("TRUNC").equals("BIN")) {
            sb.append(" -fnotrunc");
        }
        sb.append(" -fbinary-size=").append(v.get("BINSIZE"));
        if (initLow()) {
            sb.append(" -fdefaultbyte=0");
        }
        return sb.toString().trim();
    }

    @Override
    public String toString() {
        return spec();
    }
}
