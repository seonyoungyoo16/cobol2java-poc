package c2j.harness;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NIST COBOL85 회귀 집계. scripts/nist.sh 의 결과 폴더(out/nist)에서 원본(cobol/)과 변환본(java/)을 프로그램별로 맞춰 판정하고
 * 모듈별로 센다. 결과는 out/nist/nist.json (콘솔 "NIST 회귀").
 * <p>
 * 프로그램 판정:
 * <ul>
 *   <li>EXCLUDED — 원본(GnuCOBOL)이 컴파일하지 못함 (X-카드 미치환, 통신·디버그 기능 등). 분모에서 뺀다.</li>
 *   <li>REJECTED — 변환기가 거부함 (미지원 구문을 진단하고 Java 를 만들지 않음). 잘못 바꾸지 않은 안전한 실패.</li>
 *   <li>COMPILE_FAIL — 생성한 Java 가 컴파일되지 않음 (변환기 결함).</li>
 *   <li>MISMATCH — 둘 다 실행했지만 인쇄 결과·표준 출력·종료 코드가 다름 (조용한 오변환 후보).</li>
 *   <li>SAME — 모든 단계의 인쇄 결과·표준 출력·종료 코드가 바이트 단위로 같음.</li>
 * </ul>
 * 이어지는 단계(STEP)와 피호출 프로그램(SUB)은 변환·컴파일이 되면 실행 단위(MAIN)의 판정을 따른다.
 * NIST 자체 판정(보고서 끝의 "TESTS WERE EXECUTED SUCCESSFULLY"·"TEST(S) FAILED")도 원본·변환본 각각 읽어 둔다.
 * <p>
 * 사용법: NistReport &lt;out/nist&gt; [묶음 SHA-256] [커밋]
 */
public final class NistReport {
    static final Map<String, String> MODULE_NAMES = new LinkedHashMap<>();

    static {
        MODULE_NAMES.put("NC", "핵심 기능");
        MODULE_NAMES.put("SQ", "순차 파일");
        MODULE_NAMES.put("RL", "상대 파일");
        MODULE_NAMES.put("IX", "색인 파일");
        MODULE_NAMES.put("ST", "정렬·병합");
        MODULE_NAMES.put("SM", "원문 조작(COPY·REPLACE)");
        MODULE_NAMES.put("IC", "프로그램 간 호출");
        MODULE_NAMES.put("IF", "내장 함수");
        MODULE_NAMES.put("SG", "세그먼트");
        MODULE_NAMES.put("OB", "폐지 예정 기능");
        MODULE_NAMES.put("RW", "보고서 작성");
        MODULE_NAMES.put("CM", "통신");
        MODULE_NAMES.put("DB", "디버그");
    }

    private static final Pattern EXECUTED = Pattern.compile("(\\d+) OF (\\d+)\\s+TESTS WERE EXECUTED SUCCESSFULLY");
    private static final Pattern FAILED = Pattern.compile("(NO|\\d+)\\s+TEST\\(S\\) FAILED");
    private static final Pattern DIAG = Pattern.compile("^\\S+?:\\d+ \\[([A-Z-]+)\\] (.*)$");

    record Prog(String name, String module, String role, String parent) {
    }

    private NistReport() {
    }

    public static void main(String[] args) throws IOException {
        Path root = Path.of(args[0]);
        String sha = args.length > 1 ? args[1] : "";
        String commit = args.length > 2 ? args[2] : "";
        Map<String, Object> out = compute(root, sha, commit);
        Files.writeString(root.resolve("nist.json"), Coverage.json(out), StandardCharsets.UTF_8);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> mods = (List<Map<String, Object>>) out.get("modules");
        System.out.printf("  %-4s %6s %6s %6s %6s %6s %6s%n", "모듈", "대상", "제외", "거부", "컴파일", "다름", "같음");
        for (Map<String, Object> m : mods) {
            System.out.printf("  %-4s %6s %6s %6s %6s %6s %6s%n", m.get("module"), m.get("programs"), m.get("excluded"),
                    m.get("rejected"), m.get("compileFail"), m.get("mismatch"), m.get("same"));
        }
        System.out.println("nist: " + root.resolve("nist.json"));
    }

    static Map<String, Object> compute(Path root, String sha, String commit) throws IOException {
        List<Prog> progs = new ArrayList<>();
        List<String> rows = Files.readAllLines(root.resolve("src/programs.tsv"), StandardCharsets.UTF_8);
        for (String r : rows.subList(1, rows.size())) {
            String[] c = r.split("\t");
            progs.add(new Prog(c[0], c[1], c[2], c[3]));
        }
        Map<String, Map<String, Object>> results = new LinkedHashMap<>();
        // 실행 단위(MAIN)부터 판정해 STEP·SUB 가 따른다
        for (Prog p : progs) {
            if (p.role().equals("MAIN") && ran(root, p)) {
                results.put(p.name(), judge(root, p, progs));
            }
        }
        for (Prog p : progs) {
            if (!p.role().equals("MAIN") && ran(root, p)) {
                results.put(p.name(), judge(root, p, progs, results.get(p.parent())));
            }
        }
        Map<String, int[]> counts = new TreeMap<>((a, b) -> order(a) - order(b));
        Map<String, Integer> reasons = new LinkedHashMap<>();
        List<Map<String, Object>> list = new ArrayList<>();
        for (Prog p : progs) {
            Map<String, Object> r = results.get(p.name());
            if (r == null) {
                continue;
            }
            list.add(r);
            int[] c = counts.computeIfAbsent(p.module(), k -> new int[6]);
            c[0]++;
            switch ((String) r.get("verdict")) {
                case "EXCLUDED" -> c[1]++;
                case "REJECTED" -> c[2]++;
                case "COMPILE_FAIL" -> c[3]++;
                case "MISMATCH" -> c[4]++;
                default -> c[5]++;
            }
            if ("REJECTED".equals(r.get("verdict")) && r.get("category") != null) {
                reasons.merge((String) r.get("category"), 1, Integer::sum);
            }
        }
        List<Map<String, Object>> mods = new ArrayList<>();
        int[] total = new int[6];
        for (Map.Entry<String, int[]> e : counts.entrySet()) {
            int[] c = e.getValue();
            for (int i = 0; i < 6; i++) {
                total[i] += c[i];
            }
            mods.add(moduleRow(e.getKey(), MODULE_NAMES.getOrDefault(e.getKey(), e.getKey()), c));
        }
        List<Map<String, Object>> reasonRows = new ArrayList<>();
        reasons.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).forEach(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("category", e.getKey());
            m.put("programs", e.getValue());
            reasonRows.add(m);
        });
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("generatedAt", Instant.now().toString());
        Map<String, Object> suite = new LinkedHashMap<>();
        suite.put("name", "NIST CCVS85 4.2 (newcob.val)");
        suite.put("sha256", sha);
        suite.put("programs", progs.size());
        out.put("suite", suite);
        out.put("commit", commit);
        out.put("total", moduleRow("ALL", "전체", total));
        out.put("modules", mods);
        out.put("rejectReasons", reasonRows);
        out.put("programs", list);
        return out;
    }

    private static int order(String mod) {
        int i = new ArrayList<>(MODULE_NAMES.keySet()).indexOf(mod);
        return i < 0 ? 100 + mod.charAt(0) : i;
    }

    private static Map<String, Object> moduleRow(String mod, String name, int[] c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("module", mod);
        m.put("name", name);
        m.put("programs", c[0]);
        m.put("excluded", c[1]);
        m.put("rejected", c[2]);
        m.put("compileFail", c[3]);
        m.put("mismatch", c[4]);
        m.put("same", c[5]);
        int base = c[0] - c[1];
        m.put("samePct", base == 0 ? null : Math.round(1000.0 * c[5] / base) / 10.0);
        return m;
    }

    /** 이번에 원본·변환본 양쪽을 돌린 모듈의 프로그램인가. */
    private static boolean ran(Path root, Prog p) {
        return Files.exists(root.resolve("cobol").resolve(p.module()).resolve(p.name()).resolve("compile.rc"))
                && Files.exists(root.resolve("java").resolve(p.module()).resolve(p.name()).resolve("status.txt"));
    }

    private static Map<String, Object> judge(Path root, Prog p, List<Prog> progs) throws IOException {
        return judge(root, p, progs, null);
    }

    private static Map<String, Object> judge(Path root, Prog p, List<Prog> progs, Map<String, Object> parent) throws IOException {
        Path cdir = root.resolve("cobol").resolve(p.module()).resolve(p.name());
        Path jdir = root.resolve("java").resolve(p.module()).resolve(p.name());
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("program", p.name());
        r.put("module", p.module());
        r.put("role", p.role());
        if (!p.role().equals("MAIN")) {
            r.put("parent", p.parent());
        }
        if (!read(cdir.resolve("compile.rc")).equals("0")) {
            r.put("verdict", "EXCLUDED");
            r.put("reason", firstLine(cdir.resolve("compile.txt"), "error"));
            return r;
        }
        String status = read(jdir.resolve("status.txt"));
        if (status.equals("REJECTED") || status.equals("COMPILE_FAIL")) {
            r.put("verdict", status);
            String detail = firstLine(jdir.resolve("convert.txt"), status.equals("COMPILE_FAIL") ? "error" : null);
            r.put("reason", detail);
            if (status.equals("REJECTED")) {
                r.put("category", category(detail));
            }
            return r;
        }
        if (!p.role().equals("MAIN")) {
            // 실행 단위의 판정을 따른다
            // 실행 단위가 거부·제외되면 이 프로그램도 확인하지 못한 것이라 같은 판정을 받는다 (거부 사유 집계에는 넣지 않는다)
            String v = parent == null ? "EXCLUDED" : (String) parent.get("verdict");
            r.put("verdict", v);
            r.put("reason", v.equals("SAME") ? null : "실행 단위 " + p.parent() + ": " + parent.get("reason"));
            return r;
        }
        List<String> steps = new ArrayList<>(List.of(p.name()));
        for (Prog q : progs) {
            if (q.role().equals("STEP") && q.parent().equals(p.name())) {
                steps.add(q.name());
            }
        }
        // 같은 실행 단위의 피호출 프로그램·이어지는 단계가 변환되지 않았으면 이 실행 단위도 확인하지 못한 것 (거부 사유 집계에는 넣지 않는다)
        for (Prog q : progs) {
            if (!q.role().equals("MAIN") && q.parent().equals(p.name())) {
                String qs = read(root.resolve("java").resolve(q.module()).resolve(q.name()).resolve("status.txt"));
                if (qs.equals("REJECTED") || qs.equals("COMPILE_FAIL")) {
                    r.put("verdict", qs);
                    r.put("reason", (q.role().equals("SUB") ? "피호출 프로그램 " : "이어지는 단계 ") + q.name() + "이(가) "
                            + (qs.equals("REJECTED") ? "변환 거부됨" : "Java 컴파일 실패"));
                    return r;
                }
            }
        }
        Path crun = cdir.resolve("run");
        Path jrun = jdir.resolve("run");
        String diff = null;
        for (String s : steps) {
            String crc = read(crun.resolve(s + ".rc"));
            String jrc = read(jrun.resolve(s + ".rc"));
            if (crc.equals("not-run") || jrc.equals("not-run")) {
                if (!crc.equals(jrc)) {
                    diff = s + ": 단계가 실행되지 않음";
                }
                break;
            }
            if (!crc.equals(jrc)) {
                diff = s + ": 종료 코드 " + crc + " ≠ " + jrc;
                break;
            }
            String d = firstDiff(crun.resolve(s + ".prt"), jrun.resolve(s + ".prt"));
            if (d != null) {
                diff = s + ": 인쇄 결과 " + d;
                break;
            }
            d = firstDiff(crun.resolve(s + ".out"), jrun.resolve(s + ".out"));
            if (d != null) {
                diff = s + ": 표준 출력 " + d;
                break;
            }
        }
        r.put("verdict", diff == null ? "SAME" : "MISMATCH");
        r.put("reason", diff);
        r.put("cobolNist", selfCheck(crun.resolve(p.name() + ".prt")));
        r.put("javaNist", selfCheck(jrun.resolve(p.name() + ".prt")));
        return r;
    }

    /** 거부 진단 첫 줄에서 묶을 범주: "[WRITE] WRITE ADVANCING is not supported" → "WRITE ADVANCING is not supported". */
    static String category(String detail) {
        if (detail == null) {
            return null;
        }
        Matcher m = DIAG.matcher(detail);
        String msg = m.matches() ? m.group(2) : detail;
        msg = msg.replaceAll("COLLATING SEQUENCE \\S+", "COLLATING SEQUENCE <이름>").replaceAll("\\b\\d+\\b", "N");
        return msg.length() > 120 ? msg.substring(0, 120) : msg;
    }

    /** NIST 보고서 끝의 자체 판정. 보고서가 없거나 끝까지 가지 못했으면 null. */
    static Map<String, Object> selfCheck(Path prt) throws IOException {
        if (!Files.exists(prt)) {
            return null;
        }
        String s = new String(Files.readAllBytes(prt), StandardCharsets.ISO_8859_1);
        Matcher e = EXECUTED.matcher(s);
        Matcher f = FAILED.matcher(s);
        if (!e.find()) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("passed", Integer.parseInt(e.group(1)));
        m.put("tests", Integer.parseInt(e.group(2)));
        m.put("failed", f.find() ? (f.group(1).equals("NO") ? 0 : Integer.parseInt(f.group(1))) : null);
        return m;
    }

    /** 두 파일의 첫 차이 ("N번째 줄" 또는 "한쪽만 있음"). 같으면 null. */
    static String firstDiff(Path a, Path b) throws IOException {
        boolean ea = Files.exists(a);
        boolean eb = Files.exists(b);
        if (!ea && !eb) {
            return null;
        }
        if (ea != eb) {
            return ea ? "변환본에 없음" : "원본에 없음";
        }
        byte[] x = Files.readAllBytes(a);
        byte[] y = Files.readAllBytes(b);
        if (Arrays.equals(x, y)) {
            return null;
        }
        int line = 1;
        int n = Math.min(x.length, y.length);
        for (int i = 0; i < n; i++) {
            if (x[i] != y[i]) {
                return line + "번째 줄부터 다름";
            }
            if (x[i] == '\n') {
                line++;
            }
        }
        return line + "번째 줄에서 길이가 다름";
    }

    private static String read(Path p) throws IOException {
        return Files.exists(p) ? Files.readString(p, StandardCharsets.ISO_8859_1).trim() : "";
    }

    /** 파일의 첫 줄(want 가 있으면 그 낱말이 든 첫 줄). 경로 앞부분은 지운다. */
    private static String firstLine(Path p, String want) throws IOException {
        if (!Files.exists(p)) {
            return null;
        }
        for (String l : Files.readAllLines(p, StandardCharsets.ISO_8859_1)) {
            if (!l.isBlank() && (want == null || l.contains(want))) {
                String t = l.trim().replaceAll("^\\S*[/\\\\]", "");
                return t.length() > 240 ? t.substring(0, 240) : t;
            }
        }
        return null;
    }
}
