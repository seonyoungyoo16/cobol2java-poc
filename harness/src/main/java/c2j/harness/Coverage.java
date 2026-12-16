package c2j.harness;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 원본 커버리지: 변환기가 만든 커버리지 지도(c2j.conv.CoverageMap)와 GnuCOBOL 실행 추적(-ftraceall, COB_SET_TRACE)을 맞춰
 * 이 데이터셋이 원본의 문단·문장·분기를 얼마나 지나갔는지 계산한다.
 * <p>
 * 갈래의 첫 문장이 실행됐으면 그 갈래를 지난 것으로 본다. ELSE·WHEN OTHER 처럼 빈 갈래는
 * (결정 문장 실행 횟수) &gt; (다른 갈래 첫 문장 실행 횟수의 합)일 때 지난 것으로 본다.
 * 같은 줄에 같은 동사가 둘 이상 있으면 횟수가 합쳐져 빈 갈래 판정이 보수적으로(덜 지난 것으로) 나올 수 있다.
 * <pre>java c2j.harness.Coverage map.tsv trace.txt coverage.json</pre>
 */
public final class Coverage {
    private Coverage() {
    }

    static final Pattern LINE = Pattern.compile("^Program-Id:\\s+(\\S+)\\s+(.*?)\\s+Line:\\s+(\\d+)\\s*$");
    static final Pattern SOURCE = Pattern.compile("^Source:\\s+'(.*)'\\s*$");

    public record Para(String name, String file, int line) {
    }

    public record Stmt(String file, int line, String verb, String target) {
        public Stmt(String file, int line, String verb) {
            this(file, line, verb, null);
        }
    }

    public record Arm(String decision, String file, int line, String verb, String label, Stmt first) {
    }

    public record Map_(String program, List<Para> paras, List<Stmt> stmts, List<Arm> arms) {
    }

    /** 추적 집계: (파일:줄:동사) 실행 횟수, 문단 진입 횟수. */
    public record Trace(Map<String, Long> stmts, Map<String, Long> paras, long lines) {
        long count(String file, int line, String verb) {
            return stmts.getOrDefault(key(file, line, verb), 0L);
        }
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 3) {
            System.err.println("usage: Coverage map.tsv trace.txt coverage.json");
            System.exit(2);
        }
        Map_ m = parseMap(Files.readString(Path.of(args[0]), StandardCharsets.UTF_8));
        Trace t;
        try (BufferedReader r = Files.newBufferedReader(Path.of(args[1]), StandardCharsets.ISO_8859_1)) {
            t = parseTrace(r, m.program(), mainFile(m));
        }
        Map<String, Object> out = compute(m, t);
        Files.writeString(Path.of(args[2]), json(out) + "\n", StandardCharsets.UTF_8);
        @SuppressWarnings("unchecked")
        Map<String, Object> b = (Map<String, Object>) out.get("branches");
        @SuppressWarnings("unchecked")
        Map<String, Object> s = (Map<String, Object>) out.get("statements");
        System.out.println("coverage: 문장 " + s.get("hit") + "/" + s.get("total") + ", 분기 " + b.get("hit") + "/" + b.get("total"));
    }

    static String mainFile(Map_ m) {
        if (!m.stmts().isEmpty()) {
            return m.stmts().get(0).file();
        }
        return m.paras().isEmpty() ? "" : m.paras().get(0).file();
    }

    public static Map_ parseMap(String tsv) {
        String program = "";
        List<Para> paras = new ArrayList<>();
        List<Stmt> stmts = new ArrayList<>();
        List<Arm> arms = new ArrayList<>();
        for (String l : tsv.split("\n")) {
            if (l.isBlank()) {
                continue;
            }
            String[] c = l.split("\t", -1);
            switch (c[0]) {
                case "# program" -> program = c.length > 1 ? c[1].trim() : "";
                case "P" -> paras.add(new Para(c[1], c[2], Integer.parseInt(c[3])));
                case "S" -> stmts.add(new Stmt(c[1], Integer.parseInt(c[2]), c[3], c.length > 4 ? c[4] : null));
                case "B" -> arms.add(new Arm(c[1], c[2], Integer.parseInt(c[3]), c[4], c[5],
                        "-".equals(c[6]) ? null : new Stmt(c[6], Integer.parseInt(c[7]), c[8])));
                default -> {
                }
            }
        }
        return new Map_(program, paras, stmts, arms);
    }

    public static Trace parseTrace(BufferedReader r, String program, String mainFile) throws IOException {
        Map<String, Long> stmts = new HashMap<>();
        Map<String, Long> paras = new HashMap<>();
        String file = mainFile;
        long n = 0;
        for (String l; (l = r.readLine()) != null; ) {
            Matcher s = SOURCE.matcher(l);
            if (s.matches()) {
                file = Path.of(s.group(1)).getFileName().toString();
                continue;
            }
            Matcher m = LINE.matcher(l);
            if (!m.matches() || !m.group(1).equalsIgnoreCase(program)) {
                continue;
            }
            n++;
            String what = m.group(2).trim();
            int line = Integer.parseInt(m.group(3));
            if (what.startsWith("Paragraph:")) {
                paras.merge(what.substring("Paragraph:".length()).trim().toUpperCase(Locale.ROOT), 1L, Long::sum);
            } else if (!what.startsWith("Entry:") && !what.startsWith("Exit:") && !what.startsWith("Section:")) {
                stmts.merge(key(file, line, first(what)), 1L, Long::sum);
            }
        }
        return new Trace(stmts, paras, n);
    }

    static String first(String verb) {
        int sp = verb.indexOf(' ');
        return (sp < 0 ? verb : verb.substring(0, sp)).toUpperCase(Locale.ROOT);
    }

    static String key(String file, int line, String verb) {
        return file + ":" + line + ":" + first(verb);
    }

    public static Map<String, Object> compute(Map_ m, Trace t) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("schema", "c2j-coverage/1");
        out.put("program", m.program());
        out.put("traceLines", t.lines());

        List<String> missedParas = new ArrayList<>();
        int paraHit = 0;
        for (Para p : m.paras()) {
            if (t.paras().getOrDefault(p.name().toUpperCase(Locale.ROOT), 0L) > 0) {
                paraHit++;
            } else {
                missedParas.add(p.name());
            }
        }
        out.put("paragraphs", counts(m.paras().size(), paraHit, "missed", missedParas));

        int stHit = 0;
        List<Map<String, Object>> missedLines = new ArrayList<>();
        for (Stmt s : m.stmts()) {
            if (t.count(s.file(), s.line(), s.verb()) > 0) {
                stHit++;
            } else {
                missedLines.add(Map.of("file", s.file(), "line", s.line(), "verb", s.verb()));
            }
        }
        out.put("statements", counts(m.stmts().size(), stHit, "missed", missedLines));

        // 결정별로 갈래를 모은다
        Map<String, List<Arm>> byDecision = new LinkedHashMap<>();
        for (Arm a : m.arms()) {
            byDecision.computeIfAbsent(a.decision(), k -> new ArrayList<>()).add(a);
        }
        int armHit = 0;
        int full = 0;
        List<Map<String, Object>> decisions = new ArrayList<>();
        for (List<Arm> arms : byDecision.values()) {
            Arm d0 = arms.get(0);
            long reached = t.count(d0.file(), d0.line(), d0.verb());
            long viaFirst = 0;
            for (Arm a : arms) {
                if (a.first() != null) {
                    viaFirst += t.count(a.first().file(), a.first().line(), a.first().verb());
                }
            }
            List<Map<String, Object>> armViews = new ArrayList<>();
            int hitHere = 0;
            for (Arm a : arms) {
                long c = a.first() != null ? t.count(a.first().file(), a.first().line(), a.first().verb()) : Math.max(0, reached - viaFirst);
                boolean hit = c > 0;
                hitHere += hit ? 1 : 0;
                Map<String, Object> av = new LinkedHashMap<>();
                av.put("label", a.label());
                av.put("hit", hit);
                av.put("count", c);
                if (a.first() != null) {
                    av.put("line", a.first().line());
                }
                armViews.add(av);
            }
            armHit += hitHere;
            full += hitHere == arms.size() ? 1 : 0;
            Map<String, Object> dv = new LinkedHashMap<>();
            dv.put("id", d0.decision());
            dv.put("file", d0.file());
            dv.put("line", d0.line());
            dv.put("verb", d0.verb());
            dv.put("reached", reached);
            dv.put("arms", armViews);
            decisions.add(dv);
        }
        Map<String, Object> b = counts(m.arms().size(), armHit, "decisions", decisions);
        b.put("decisionsTotal", byDecision.size());
        b.put("decisionsFull", full);
        out.put("branches", b);
        return out;
    }

    static Map<String, Object> counts(int total, int hit, String listName, Object list) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", total);
        m.put("hit", hit);
        m.put("pct", total == 0 ? 100.0 : Math.round(1000.0 * hit / total) / 10.0);
        m.put(listName, list);
        return m;
    }

    /** 작은 JSON 쓰기 (하네스는 콘솔 모듈에 기대지 않는다). */
    static String json(Object v) {
        StringBuilder sb = new StringBuilder();
        write(sb, v);
        return sb.toString();
    }

    private static void write(StringBuilder sb, Object v) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof Map<?, ?> m) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                write(sb, String.valueOf(e.getKey()));
                sb.append(':');
                write(sb, e.getValue());
            }
            sb.append('}');
        } else if (v instanceof List<?> l) {
            sb.append('[');
            for (int i = 0; i < l.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                write(sb, l.get(i));
            }
            sb.append(']');
        } else if (v instanceof Number || v instanceof Boolean) {
            sb.append(v);
        } else {
            sb.append('"');
            for (char c : v.toString().toCharArray()) {
                switch (c) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    default -> {
                        if (c < 0x20) {
                            sb.append(String.format("\\u%04x", (int) c));
                        } else {
                            sb.append(c);
                        }
                    }
                }
            }
            sb.append('"');
        }
    }
}
