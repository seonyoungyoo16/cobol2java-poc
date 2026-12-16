package c2j.harness;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 처음 갈라진 곳: 원본(GnuCOBOL 추적)과 변환본(c2j.rt.Trace)이 실행한 원본 문장 순서를 나란히 놓고,
 * 처음 다른 문장과 그 문단을 찾는다. 실행 경로가 끝까지 같으면 첫 차이 레코드를 쓴 문장(n번째 DISPLAY·WRITE)을 찾는다.
 * <pre>java c2j.harness.Divergence map.tsv cobol-trace.txt java-trace.txt report.json divergence.json</pre>
 */
public final class Divergence {
    private Divergence() {
    }

    /** 실행된 문장 하나. */
    public record Step(String file, int line, String verb) {
        String key() {
            return file + ":" + line + ":" + verb;
        }
    }

    static final Pattern JLINE = Pattern.compile("^([^\\t]+)\\t(\\d+)\\t(\\S+)");

    public static void main(String[] args) throws IOException {
        if (args.length != 5) {
            System.err.println("usage: Divergence map.tsv cobol-trace.txt java-trace.txt report.json divergence.json");
            System.exit(2);
        }
        Coverage.Map_ m = Coverage.parseMap(Files.readString(Path.of(args[0]), StandardCharsets.UTF_8));
        List<Step> cobol;
        try (BufferedReader r = Files.newBufferedReader(Path.of(args[1]), StandardCharsets.ISO_8859_1)) {
            cobol = cobolSteps(r, m.program(), Coverage.mainFile(m));
        }
        List<Step> java;
        try (BufferedReader r = Files.newBufferedReader(Path.of(args[2]), StandardCharsets.UTF_8)) {
            java = javaSteps(r);
        }
        Map<String, Object> first = firstDiff(Files.readString(Path.of(args[3]), StandardCharsets.UTF_8));
        Map<String, Object> out = compute(m, cobol, java, first);
        Files.writeString(Path.of(args[4]), Coverage.json(out) + "\n", StandardCharsets.UTF_8);
        System.out.println("divergence: " + (Boolean.TRUE.equals(out.get("pathSame")) ? "실행 경로 같음" : "실행 경로가 " + out.get("index") + "번째 문장에서 갈라짐"));
    }

    public static List<Step> cobolSteps(BufferedReader r, String program, String mainFile) throws IOException {
        List<Step> out = new ArrayList<>();
        String file = mainFile;
        for (String l; (l = r.readLine()) != null; ) {
            Matcher s = Coverage.SOURCE.matcher(l);
            if (s.matches()) {
                file = Path.of(s.group(1)).getFileName().toString();
                continue;
            }
            Matcher m = Coverage.LINE.matcher(l);
            if (!m.matches() || !m.group(1).equalsIgnoreCase(program)) {
                continue;
            }
            String what = m.group(2).trim();
            if (what.startsWith("Paragraph:") || what.startsWith("Entry:") || what.startsWith("Exit:") || what.startsWith("Section:")) {
                continue;
            }
            out.add(new Step(file, Integer.parseInt(m.group(3)), Coverage.first(what)));
        }
        return out;
    }

    public static List<Step> javaSteps(BufferedReader r) throws IOException {
        List<Step> out = new ArrayList<>();
        for (String l; (l = r.readLine()) != null; ) {
            Matcher m = JLINE.matcher(l);
            if (m.find()) {
                out.add(new Step(m.group(1), Integer.parseInt(m.group(2)), m.group(3).toUpperCase(Locale.ROOT)));
            }
        }
        return out;
    }

    /** report.json 에서 처음 다른 산출물과 레코드 번호 (rc 제외). 없으면 null. */
    static Map<String, Object> firstDiff(String reportJson) {
        Pattern art = Pattern.compile("\\{\"file\":\"([^\"]+)\"[^{}]*?\"same\":false[^{}]*?\"diffRecord\":(-?\\d+)");
        Matcher m = art.matcher(reportJson);
        while (m.find()) {
            if (!m.group(1).equals("rc.txt")) {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("file", m.group(1));
                d.put("record", Long.parseLong(m.group(2)));
                return d;
            }
        }
        return null;
    }

    public static Map<String, Object> compute(Coverage.Map_ m, List<Step> cobol, List<Step> java, Map<String, Object> firstDiff) {
        // 양쪽 모두 원본 지도의 문장만 센다. GnuCOBOL 이 추적하지 않는 종류(WHEN 등은 지도에 없음)는 자연히 빠진다
        Set<String> known = new HashSet<>();
        Map<String, String> targets = new HashMap<>();
        for (Coverage.Stmt s : m.stmts()) {
            String k = s.file() + ":" + s.line() + ":" + s.verb();
            known.add(k);
            if (s.target() != null) {
                targets.put(k, s.target());
            }
        }
        Set<String> tracedVerbs = new HashSet<>();
        for (Step s : cobol) {
            tracedVerbs.add(s.verb());
        }
        List<Step> a = cobol.stream().filter(s -> known.contains(s.key())).toList();
        List<Step> b = java.stream().filter(s -> known.contains(s.key()) && tracedVerbs.contains(s.verb())).toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("schema", "c2j-divergence/1");
        out.put("program", m.program());
        out.put("cobolSteps", a.size());
        out.put("javaSteps", b.size());
        int n = Math.min(a.size(), b.size());
        int i = 0;
        while (i < n && a.get(i).equals(b.get(i))) {
            i++;
        }
        boolean same = i == a.size() && i == b.size();
        out.put("pathSame", same);
        if (!same) {
            out.put("index", i + 1);
            out.put("cobol", i < a.size() ? view(m, a.get(i)) : null);
            out.put("java", i < b.size() ? view(m, b.get(i)) : null);
            out.put("last", i > 0 ? view(m, a.get(i - 1)) : null);
            List<Map<String, Object>> ctx = new ArrayList<>();
            for (int k = Math.max(0, i - 5); k < i; k++) {
                ctx.add(view(m, a.get(k)));
            }
            out.put("context", ctx);
            out.put("paragraph", paragraphOf(m, i < a.size() ? a.get(i) : i > 0 ? a.get(i - 1) : null));
        }
        if (firstDiff != null) {
            out.put("firstDiff", firstDiff);
            Map<String, Object> producer = producer(m, a, targets, (String) firstDiff.get("file"), ((Number) firstDiff.get("record")).longValue());
            if (producer != null) {
                out.put("producer", producer);
            }
        }
        return out;
    }

    /**
     * 차이 레코드를 쓴 원본 문장: SYSOUT 은 n번째 줄을 끝낸 DISPLAY, 파일은 그 파일의 n번째 WRITE·REWRITE.
     * DISPLAY ... NO ADVANCING 은 줄을 끝내지 않으므로 세지 않는다.
     */
    static Map<String, Object> producer(Coverage.Map_ m, List<Step> a, Map<String, String> targets, String file, long record) {
        if (record < 1) {
            return null;
        }
        String want = file.equals("SYSOUT.txt") ? "SYSOUT" : file.replaceFirst("\\.dat$", "");
        long seen = 0;
        for (Step s : a) {
            String t = targets.get(s.key());
            if (want.equals(t) && ++seen == record) {
                Map<String, Object> v = view(m, s);
                v.put("nth", record);
                return v;
            }
        }
        return null;
    }

    static Map<String, Object> view(Coverage.Map_ m, Step s) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("file", s.file());
        v.put("line", s.line());
        v.put("verb", s.verb());
        v.put("paragraph", paragraphOf(m, s));
        return v;
    }

    /** 문장이 속한 문단: 같은 파일에서 시작 줄이 문장 줄 이하인 마지막 문단. */
    static String paragraphOf(Coverage.Map_ m, Step s) {
        if (s == null) {
            return null;
        }
        String best = null;
        int bestLine = -1;
        for (Coverage.Para p : m.paras()) {
            if (p.file().equals(s.file()) && p.line() <= s.line() && p.line() > bestLine) {
                best = p.name();
                bestLine = p.line();
            }
        }
        return best;
    }
}
