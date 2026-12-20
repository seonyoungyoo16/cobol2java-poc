package c2j.console;

import c2j.harness.Compare;
import c2j.harness.FieldDiff;
import c2j.harness.IntendedDiff;
import c2j.harness.RecordDiff;

import c2j.conv.Catalog;
import c2j.conv.CobolProgramModel;
import c2j.conv.DepGraph;
import c2j.conv.Inventory;
import c2j.conv.JavaGenerator;
import c2j.conv.Lexer;
import c2j.conv.Parser;
import c2j.conv.RiskRules;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 콘솔 화면이 보여줄 데이터를 만든다. HTTP와 분리해 테스트에서 직접 부를 수 있게 했다.
 * 소스는 변환기로 직접 분석하고, 검증 결과는 scripts/verify.sh 가 남긴 out/verify/&lt;프로그램&gt;/&lt;데이터셋&gt;/ 을 읽는다.
 */
public final class Workspace {

    /** 요청한 대상이 없을 때. HTTP 404로 바뀐다. */
    public static final class NotFound extends RuntimeException {
        public NotFound(String message) {
            super(message);
        }
    }

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,40}");
    private static final Pattern MARKER = Pattern.compile("^(\\s*)// (\\S+):(\\d+) (\\S+)\\s*$");
    private static final Pattern ERROR = Pattern.compile("^(\\S+?):(\\d+) \\[([^\\]]+)\\] (.*)$");
    private static final String PACKAGE = "carddemo.batch";

    private final String projectName;
    private final List<Path> sources;
    private final List<Path> copyDirs;
    private final Path runsDir;
    private final RunEvidence evidence = new RunEvidence();
    /** 프로그램 → 승인된 비교 규칙 (CompareRules). 콘솔 통제가 꺼져 있으면 없음. */
    private java.util.function.Function<String, List<Map<String, Object>>> ruleSource = p -> List.of();
    private Map<String, Analysis> programs = Map.of();
    private Catalog catalog = Catalog.empty();
    private Path catalogFile;
    private GraphScope graphScope;
    private DepGraph graph;

    /** 의존성 지도 범위: COBOL·JCL·카피북 경로. 없으면 콘솔 소스와 카피북 폴더만 본다. */
    public record GraphScope(List<Path> cobol, List<Path> jcl, List<Path> copy) {
    }

    record Analysis(Path file, Inventory.Entry entry, JavaGenerator.Result java) {
    }

    public Workspace(String projectName, List<Path> sources, List<Path> copyDirs, Path runsDir) {
        this.projectName = projectName;
        this.sources = sources;
        this.copyDirs = copyDirs;
        this.runsDir = runsDir;
        reload();
    }

    /** 승인된 비교 예외·마스킹 규칙을 쓴다. */
    public synchronized Workspace withRules(java.util.function.Function<String, List<Map<String, Object>>> f) {
        this.ruleSource = f;
        return this;
    }

    /** 한글 설명 카탈로그(console/catalog.ko.tsv)를 쓴다. */
    public synchronized Workspace withCatalog(Path file) throws IOException {
        this.catalogFile = file;
        this.catalog = Catalog.load(file);
        this.graph = null;
        return this;
    }

    public synchronized Workspace withGraphScope(GraphScope scope) {
        this.graphScope = scope;
        this.graph = null;
        return this;
    }

    /** 소스를 다시 분석한다. */
    public synchronized void reload() {
        graph = null;
        if (catalogFile != null) {
            try {
                catalog = Catalog.load(catalogFile);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        Map<String, Analysis> m = new LinkedHashMap<>();
        for (Path f : sourceFiles()) {
            Inventory.Entry e = Inventory.analyze(f, copyDirs);
            JavaGenerator.Result r = null;
            if (e.model() != null && e.convertible()) {
                r = new JavaGenerator(e.model(), PACKAGE).generate();
            }
            String id = e.model() != null ? e.model().programId : stripExt(e.file());
            m.put(id, new Analysis(f, e, r));
        }
        programs = m;
    }

    private List<Path> sourceFiles() {
        List<Path> files = new ArrayList<>();
        for (Path s : sources) {
            if (Files.isDirectory(s)) {
                try (Stream<Path> st = Files.list(s)) {
                    st.filter(p -> p.getFileName().toString().toLowerCase().matches(".*\\.(cbl|cob)")).sorted().forEach(files::add);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            } else if (Files.isRegularFile(s)) {
                files.add(s);
            }
        }
        return files;
    }

    // ---------------------------------------------------------------- 인벤토리

    public synchronized Map<String, Object> overview() throws IOException {
        Map<String, List<Map<String, Object>>> runsByProgram = new LinkedHashMap<>();
        for (Map<String, Object> r : runs()) {
            runsByProgram.computeIfAbsent((String) r.get("program"), k -> new ArrayList<>()).add(r);
            for (Object sub : (List<?>) r.get("subprograms")) {
                runsByProgram.computeIfAbsent((String) sub, k -> new ArrayList<>()).add(r);
            }
        }
        List<Map<String, Object>> list = new ArrayList<>();
        int lines = 0;
        int stmts = 0;
        int convertible = 0;
        int verified = 0;
        Map<String, Map<String, Object>> features = new TreeMap<>();
        for (Map.Entry<String, Analysis> en : programs.entrySet()) {
            Inventory.Entry e = en.getValue().entry();
            CobolProgramModel m = e.model();
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("id", en.getKey());
            p.put("file", e.file());
            describe(p, en.getKey(), en.getValue().file());
            if (m == null) {
                p.put("status", "parse-failed");
                p.put("error", e.fatal());
                list.add(p);
                continue;
            }
            lines += m.sourceLines;
            stmts += m.statementCount();
            p.put("lines", m.sourceLines);
            p.put("statements", m.statementCount());
            p.put("paragraphs", m.paragraphs.size());
            p.put("files", fileList(m));
            p.put("copybooks", new ArrayList<>(m.copybooks));
            p.put("calls", new ArrayList<>(m.calls));
            p.put("blockers", e.convertErrors().size());
            Map<String, Object> risk = RiskRules.summary(RiskRules.check(m));
            p.put("risk", risk);
            p.put("riskScore", risk.get("score"));
            // 막힘 유형(F-07): UNSUPPORTED·PLATFORM·DEFECT, 막는 항목이 없으면 null
            p.put("blockerType", e.blocker() == null ? null : e.blocker().name());
            List<Map<String, Object>> pr = runsByProgram.getOrDefault(en.getKey(), List.of());
            p.put("runs", pr.size());
            p.put("intendedRuns", pr.stream().filter(r -> "INTENDED".equals(r.get("verdict"))).count());
            String status;
            if (!e.convertible()) {
                status = "blocked";
            } else {
                convertible++;
                if (pr.isEmpty()) {
                    status = "unverified";
                } else if (pr.stream().allMatch(Workspace::passes)) {
                    // 의도한 차이(문서화된 규칙으로 모든 차이가 설명됨)는 통과로 센다. 실행 목록에는 따로 보인다
                    status = "verified";
                    verified++;
                } else {
                    status = "mismatch";
                }
            }
            p.put("status", status);
            list.add(p);
            for (String err : e.convertErrors()) {
                Map<String, Object> pe = parseError(err);
                String key = pe.get("feature") + "\u0000" + pe.get("summary");
                Map<String, Object> f = features.computeIfAbsent(key, k -> {
                    Map<String, Object> x = new LinkedHashMap<>();
                    x.put("feature", pe.get("feature"));
                    x.put("summary", pe.get("summary"));
                    x.put("count", 0);
                    x.put("programs", new ArrayList<String>());
                    return x;
                });
                f.put("count", (Integer) f.get("count") + 1);
                @SuppressWarnings("unchecked")
                List<String> progs = (List<String>) f.get("programs");
                if (!progs.contains(en.getKey())) {
                    progs.add(en.getKey());
                }
            }
        }
        List<Map<String, Object>> feat = new ArrayList<>(features.values());
        feat.sort((a, b) -> (Integer) b.get("count") - (Integer) a.get("count"));
        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("programs", programs.size());
        totals.put("lines", lines);
        totals.put("statements", stmts);
        totals.put("convertible", convertible);
        totals.put("verified", verified);
        totals.put("runs", runs().size());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("project", projectName);
        out.put("totals", totals);
        out.put("programs", list);
        out.put("features", feat);
        return out;
    }

    /** 업무 기능(한글 이름)·설명. 카탈로그에 없으면 소스 머리 주석(Function:) 원문. */
    private void describe(Map<String, Object> p, String id, Path file) {
        Catalog.Entry c = catalog.get("PROGRAM", id);
        String origin = null;
        try {
            origin = Catalog.headerFunction(Files.readAllLines(file, StandardCharsets.ISO_8859_1));
        } catch (IOException e) {
            // 머리 주석을 못 읽으면 원문 설명 없이 둔다
        }
        p.put("title", c == null ? null : c.title());
        p.put("summary", c != null && !c.summary().isEmpty() ? c.summary() : origin);
        p.put("origin", origin);
    }

    // ---------------------------------------------------------------- 운영(z/OS) 데이터 수집

    /** 이 프로그램을 실행하는 Job JCL (의존성 지도 범위의 JCL 폴더). member → 단계 목록. */
    public synchronized Map<String, List<String>> captureJobs(String id) throws IOException {
        Map<String, List<String>> out = new LinkedHashMap<>();
        List<Path> roots = graphScope != null ? graphScope.jcl() : List.of();
        for (Path r : roots) {
            if (!Files.isDirectory(r)) {
                continue;
            }
            try (var st = Files.list(r)) {
                for (Path f : st.filter(x -> x.getFileName().toString().toUpperCase(Locale.ROOT).endsWith(".JCL")).sorted().toList()) {
                    List<String> steps = c2j.conv.ZosCapture.steps(Files.readAllLines(f, StandardCharsets.ISO_8859_1), id);
                    if (!steps.isEmpty()) {
                        out.putIfAbsent(f.getFileName().toString(), steps);
                    }
                }
            }
        }
        return out;
    }

    /** 수집 계획: Job JCL member 의 단계로 실행 전·뒤 스냅샷 JCL 과 수집 폴더 파일을 만든다. */
    public synchronized Map<String, Object> capture(String id, String member, String step, String hlq, String codepage) throws IOException {
        Analysis a = programs.get(id);
        if (a == null || a.entry().model() == null) {
            throw new NotFound("프로그램을 찾을 수 없습니다: " + id);
        }
        Map<String, List<String>> jobs = captureJobs(id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("program", id);
        List<Map<String, Object>> js = new ArrayList<>();
        jobs.forEach((k, v) -> js.add(new LinkedHashMap<>(Map.of("member", k, "steps", v))));
        out.put("jobs", js);
        if (jobs.isEmpty()) {
            return out;
        }
        String m = member != null && jobs.containsKey(member) ? member : jobs.keySet().iterator().next();
        Path file = null;
        for (Path r : graphScope.jcl()) {
            if (Files.isRegularFile(r.resolve(m))) {
                file = r.resolve(m);
                break;
            }
        }
        if (file == null) {
            throw new NotFound("JCL 을 찾을 수 없습니다: " + m);
        }
        String h = hlq == null || hlq.isBlank() ? "C2JCAPT" : hlq.trim().toUpperCase(Locale.ROOT);
        c2j.conv.ZosCapture.Plan p;
        try {
            p = c2j.conv.ZosCapture.plan(Files.readAllLines(file, StandardCharsets.ISO_8859_1), a.entry().model(), step, h);
        } catch (IllegalArgumentException e) {
            throw new Governance.Denied(400, "수집 JCL을 만들 수 없습니다: " + e.getMessage());
        }
        out.put("member", m);
        out.put("job", p.job());
        out.put("step", p.step());
        out.put("hlq", h);
        out.put("codepage", codepage == null || codepage.isBlank() ? "IBM037" : codepage);
        List<Map<String, Object>> dds = new ArrayList<>();
        for (c2j.conv.ZosCapture.Dd d : p.dds()) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("dd", d.dd());
            x.put("dsn", d.dsn() + (d.generation() == null ? "" : "(" + d.generation() + ")"));
            x.put("organization", d.organization());
            x.put("role", d.role());
            x.put("recordLength", d.recordLength());
            x.put("preDsn", d.role().equals("OUTPUT") ? null : d.preDsn());
            x.put("postDsn", d.role().equals("INPUT") ? null : d.postDsn());
            x.put("layout", d.layout() != null);
            dds.add(x);
        }
        out.put("dds", dds);
        out.put("problems", p.problems());
        out.put("files", c2j.conv.ZosCapture.files(p, (String) out.get("codepage"), m));
        return out;
    }

    // ---------------------------------------------------------------- 의존성 지도

    /** 의존성 그래프 (docs/spec/dependency-graph.md). 소스를 다시 분석하면 새로 만든다. */
    public synchronized DepGraph graph() throws IOException {
        if (graph == null) {
            GraphScope sc = graphScope != null ? graphScope : new GraphScope(sources, List.of(), copyDirs);
            graph = DepGraph.build(sc.cobol(), sc.jcl(), sc.copy(), catalog);
        }
        return graph;
    }

    /** 화면용 그래프: 콘솔에서 변환·검증하는 프로그램에는 인벤토리 상태를 붙인다. */
    @SuppressWarnings("unchecked")
    public synchronized Map<String, Object> graphView() throws IOException {
        Map<String, Object> g = graph().toMap();
        Map<String, String> status = new LinkedHashMap<>();
        for (Map<String, Object> p : (List<Map<String, Object>>) overview().get("programs")) {
            status.put((String) p.get("id"), (String) p.get("status"));
        }
        for (Map<String, Object> n : (List<Map<String, Object>>) g.get("nodes")) {
            String st = "PROGRAM".equals(n.get("kind")) ? status.get((String) n.get("name")) : null;
            if (st != null) {
                n.put("status", st);
            }
        }
        for (Map<String, Object> w : (List<Map<String, Object>>) ((Map<String, Object>) g.get("analysis")).get("waves")) {
            w.put("status", status.get((String) w.get("program")));
        }
        g.put("project", projectName);
        return g;
    }

    private static List<Map<String, Object>> fileList(CobolProgramModel m) {
        List<Map<String, Object>> files = new ArrayList<>();
        for (CobolProgramModel.FileDef f : m.files.values()) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("name", f.name);
            x.put("dd", f.assign == null ? f.name : f.assign);
            x.put("organization", f.organization);
            x.put("access", f.access);
            x.put("recordLength", f.recordLength);
            files.add(x);
        }
        return files;
    }

    /** "FILE:LINE [FEATURE] message: detail" → 구조화. summary는 같은 종류끼리 묶이는 한국어 이름. */
    static Map<String, Object> parseError(String err) {
        Map<String, Object> x = new LinkedHashMap<>();
        Matcher mm = ERROR.matcher(err);
        Matcher any = Pattern.compile("^(?:(\\S+?):(\\d+):? )?.*?\\[([^\\]]+)\\] (.*)$").matcher(err);
        String feature;
        String message;
        if (mm.matches()) {
            x.put("file", mm.group(1));
            x.put("line", Integer.parseInt(mm.group(2)));
            feature = mm.group(3);
            message = mm.group(4);
        } else if (any.matches()) {
            x.put("file", any.group(1));
            x.put("line", any.group(2) == null ? 0 : Integer.parseInt(any.group(2)));
            feature = any.group(3);
            message = any.group(4);
        } else {
            x.put("file", null);
            x.put("line", 0);
            feature = "ETC";
            message = err;
        }
        Matcher inner = Pattern.compile("^\\[([^\\]]+)\\] (.*)$").matcher(message);
        if (inner.matches()) {
            feature = inner.group(1);
            message = inner.group(2);
        }
        x.put("feature", feature);
        x.put("message", message);
        x.put("summary", label(feature, message));
        x.put("type", Inventory.classify(err).name()); // 막힘 유형(F-07): UNSUPPORTED·PLATFORM·DEFECT
        return x;
    }

    /** 변환을 막는 항목의 종류 이름 (화면 표시·묶음 기준). */
    static String label(String feature, String message) {
        String m = message.replaceAll(" \\(statement at [^)]*\\)", "");
        if (m.startsWith("LENGTH OF")) {
            return "LENGTH OF 특수 레지스터";
        }
        if (m.startsWith("FUNCTION ")) {
            return m.replaceAll(" is not supported.*", "") + " 내장 함수";
        }
        return switch (feature) {
            case "GO" -> "GO TO 분기";
            case "OCCURS" -> "표(OCCURS) 참조";
            case "ALL-LITERAL" -> "ALL 리터럴";
            case "DATA" -> "지원하지 않는 데이터 항목";
            case "SET" -> "지원하지 않는 SET 형식";
            case "ALTER" -> "ALTER 문";
            case "ACCEPT" -> "ACCEPT 문";
            case "FILE" -> "레코드에 없는 파일 키";
            case Inventory.PLATFORM -> "주소 직접 접근 (플랫폼 종속)";
            case Inventory.DEFECT -> "레코드 밖 RECORD KEY (원본 결함)";
            case "88" -> "FILLER의 88 조건";
            case "NEXT" -> "NEXT SENTENCE";
            case "SYNTAX" -> "구문 해석 실패";
            default -> m.startsWith("syntax error") ? feature + " 문 구문 해석 실패" : feature + " — " + m.replaceAll(": .*", "");
        };
    }

    // ---------------------------------------------------------------- 코드 비교

    public synchronized Map<String, Object> program(String id) throws IOException {
        Analysis a = programs.get(id);
        if (a == null) {
            throw new NotFound("프로그램을 찾을 수 없습니다: " + id);
        }
        Inventory.Entry e = a.entry();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("file", e.file());
        describe(out, id, a.file());
        String cobol = displayText(Files.readAllBytes(a.file()));
        out.put("cobol", Arrays.asList(cobol.replace("\r", "").split("\n", -1)));
        if (cobol.endsWith("\n")) {
            @SuppressWarnings("unchecked")
            List<String> l = new ArrayList<>((List<String>) out.get("cobol"));
            l.remove(l.size() - 1);
            out.put("cobol", l);
        }
        CobolProgramModel m = e.model();
        if (m != null) {
            out.put("statements", m.statementCount());
            out.put("paragraphs", m.paragraphs.size());
            out.put("files", fileList(m));
            out.put("copybooks", new ArrayList<>(m.copybooks));
            out.put("verbs", m.verbCounts);
        } else {
            out.put("fatal", e.fatal());
        }
        List<Map<String, Object>> errors = new ArrayList<>();
        for (String err : e.convertErrors()) {
            Map<String, Object> pe = parseError(err);
            pe.put("inSource", e.file().equals(pe.get("file")));
            errors.add(pe);
        }
        out.put("blockers", errors);
        JavaGenerator.Result r = a.java();
        if (r != null && r.ok()) {
            out.put("javaClass", PACKAGE + "." + r.className());
            out.put("javaFile", r.className() + ".java");
            List<String> javaLines = Arrays.asList(r.source().split("\n", -1));
            out.put("java", javaLines);
            out.put("javaToCobol", mapLines(javaLines, e.file()));
        } else {
            out.put("java", null);
        }
        out.put("coverage", coverageUnion(id));
        out.put("risk", risk(id));
        return out;
    }

    /** 정적 위험 규칙 결과: 요약(점수·등급·건수)과 건별 목록. 분석하지 못한 프로그램은 null. */
    public synchronized Map<String, Object> risk(String id) {
        Analysis a = programs.get(id);
        if (a == null || a.entry().model() == null) {
            return null;
        }
        List<RiskRules.Finding> fs = RiskRules.check(a.entry().model());
        Map<String, Object> out = new LinkedHashMap<>(RiskRules.summary(fs));
        String main = a.entry().model().sourceFile;
        List<Map<String, Object>> list = new ArrayList<>();
        for (RiskRules.Finding f : fs) {
            RiskRules.Rule r = RiskRules.RULES.stream().filter(x -> x.id().equals(f.rule())).findFirst().orElseThrow();
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("rule", f.rule());
            v.put("severity", f.severity().name());
            v.put("title", r.title());
            v.put("why", r.why());
            v.put("file", f.file());
            v.put("line", f.line());
            v.put("inSource", f.file().equals(main));
            v.put("message", f.message());
            list.add(v);
        }
        out.put("findings", list);
        return out;
    }

    /**
     * 화면에 보일 원본 글자. 원본이 올바른 UTF-8 이면 그대로 풀어 한글 주석이 보이게 하고,
     * 아니면(EBCDIC 변환본·레거시 인코딩) 바이트를 한 글자씩 보이는 ISO-8859-1 로 둔다.
     * 해시·크기 계산은 {@link #source(String)} 의 바이트 보존 문자열을 쓴다.
     */
    static String displayText(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (java.nio.charset.CharacterCodingException e) {
            return new String(bytes, StandardCharsets.ISO_8859_1);
        }
    }

    /** AI 검토에 넘길 원본·변환본·막는 구문·카피북. */
    public record Source(String id, String file, String cobol, String javaFile, String java,
                         List<String> blockers, Map<String, String> copybooks) {
    }

    public synchronized Source source(String id) throws IOException {
        Analysis a = programs.get(id);
        if (a == null) {
            throw new NotFound("프로그램을 찾을 수 없습니다: " + id);
        }
        Inventory.Entry e = a.entry();
        String cobol = new String(Files.readAllBytes(a.file()), StandardCharsets.ISO_8859_1).replace("\r", "");
        Map<String, String> cpy = new LinkedHashMap<>();
        if (e.model() != null) {
            for (String c : e.model().copybooks) {
                Path f = findCopybook(c);
                if (f != null) {
                    cpy.put(f.getFileName().toString(), new String(Files.readAllBytes(f), StandardCharsets.ISO_8859_1).replace("\r", ""));
                }
            }
        }
        JavaGenerator.Result r = a.java();
        boolean ok = r != null && r.ok();
        List<String> blockers = new ArrayList<>(e.convertErrors());
        if (e.fatal() != null) {
            blockers.add(0, e.fatal());
        }
        return new Source(id, e.file(), cobol, ok ? r.className() + ".java" : null, ok ? r.source() : null, blockers, cpy);
    }

    private Path findCopybook(String name) {
        for (Path d : copyDirs) {
            for (String n : List.of(name, name + ".cpy", name + ".CPY", name.toUpperCase() + ".cpy", name.toUpperCase() + ".CPY")) {
                Path f = d.resolve(n);
                if (Files.isRegularFile(f)) {
                    return f;
                }
            }
        }
        return null;
    }

    /**
     * 생성 Java 줄마다 대응하는 원본 COBOL 줄(없으면 0). 생성기가 문장마다 남긴 "// 파일:줄 동사" 주석을 기준으로,
     * 같은 들여쓰기 깊이 안의 줄은 가장 안쪽 문장에 속한다.
     */
    static int[] mapLines(List<String> java, String cobolFile) {
        int[] map = new int[java.size()];
        int[] stackIndent = new int[256];
        int[] stackLine = new int[256];
        int sp = 0;
        for (int i = 0; i < java.size(); i++) {
            String l = java.get(i);
            if (l.isBlank()) {
                continue;
            }
            int indent = 0;
            while (indent < l.length() && l.charAt(indent) == ' ') {
                indent++;
            }
            Matcher mk = MARKER.matcher(l);
            if (mk.matches() && mk.group(2).equals(cobolFile)) {
                while (sp > 0 && stackIndent[sp - 1] >= indent) {
                    sp--;
                }
                stackIndent[sp] = indent;
                stackLine[sp] = Integer.parseInt(mk.group(3));
                sp++;
                map[i] = stackLine[sp - 1];
                continue;
            }
            while (sp > 0 && stackIndent[sp - 1] > indent) {
                sp--;
            }
            map[i] = sp > 0 ? stackLine[sp - 1] : 0;
        }
        return map;
    }

    // ---------------------------------------------------------------- 동등성 검증

    /**
     * NIST COBOL85 회귀 지표 (scripts/nist.sh 가 남긴 &lt;out&gt;/nist/nist.json). 아직 돌리지 않았으면 available=false.
     * 프로그램별 목록은 거부·다름·컴파일 실패만 남겨 화면에 넘긴다 (같음·제외는 개수로 충분).
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> nist() throws IOException {
        Path f = runsDir.toAbsolutePath().normalize().getParent().resolve("nist/nist.json");
        Map<String, Object> out = new LinkedHashMap<>();
        if (!Files.isRegularFile(f)) {
            out.put("available", false);
            out.put("command", "scripts/nist.sh");
            return out;
        }
        Map<String, Object> d = (Map<String, Object>) Json.parse(Files.readString(f, StandardCharsets.UTF_8));
        out.put("available", true);
        out.putAll(d);
        List<Object> keep = new ArrayList<>();
        for (Object o : (List<Object>) d.getOrDefault("programs", List.of())) {
            Object v = ((Map<String, Object>) o).get("verdict");
            if (!"SAME".equals(v) && !"EXCLUDED".equals(v)) {
                keep.add(o);
            }
        }
        out.put("programs", keep);
        return out;
    }

    public List<Map<String, Object>> runs() throws IOException {
        List<Map<String, Object>> out = new ArrayList<>();
        if (!Files.isDirectory(runsDir)) {
            return out;
        }
        try (Stream<Path> progs = Files.list(runsDir)) {
            for (Path p : progs.sorted().toList()) {
                if (!Files.isDirectory(p) || !NAME.matcher(p.getFileName().toString()).matches()) {
                    continue;
                }
                try (Stream<Path> ds = Files.list(p)) {
                    for (Path d : ds.sorted().toList()) {
                        Path rep = d.resolve("report.json");
                        if (Files.isRegularFile(rep) && NAME.matcher(d.getFileName().toString()).matches()) {
                            Map<String, Object> s = summary(p.getFileName().toString(), d.getFileName().toString(), readReport(rep));
                            optionsFallback(s, d);
                            s.put("subprograms", subprograms(d));
                            Map<String, Object> ev = evidence.check(d, projectRoot());
                            s.put("evidence", ev.get("state"));
                            s.put("evidenceReasons", ((List<?>) ev.get("reasons")).size());
                            out.add(s);
                        }
                    }
                }
            }
        }
        return out;
    }

    /** 이 실행에서 함께 변환·실행한 서브프로그램 (verify.sh SUBS → subs.txt). 드라이버가 CALL 로 부르므로 그 프로그램의 검증으로도 센다. */
    private static List<String> subprograms(Path runDir) throws IOException {
        Path f = runDir.resolve("subs.txt");
        List<String> out = new ArrayList<>();
        if (Files.isRegularFile(f)) {
            for (String w : Files.readString(f, StandardCharsets.UTF_8).trim().split("\\s+")) {
                if (NAME.matcher(w).matches()) {
                    out.add(w);
                }
            }
        }
        return out;
    }

    /**
     * 이 프로그램을 실행한 검증: 프로그램 자신의 실행과, 이 프로그램을 서브프로그램으로 함께 실행한 드라이버의 실행.
     * 드라이버 실행에는 calledBy(드라이버 이름)를 붙인다. program·dataset 은 실행 기록의 위치 그대로다.
     */
    public List<Map<String, Object>> runsOf(String id) throws IOException {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : runs()) {
            if (id.equals(r.get("program"))) {
                out.add(r);
            } else if (((List<?>) r.get("subprograms")).contains(id)) {
                Map<String, Object> x = new LinkedHashMap<>(r);
                x.put("calledBy", r.get("program"));
                out.add(x);
            }
        }
        return out;
    }

    /**
     * 실행 판정 SAME·INTENDED·DIFF (Compare.Verdict). 판정이 없는 예전 기록은 바이트 비교(allSame)로 SAME·DIFF.
     * INTENDED 는 바이트가 다르지만(allSame=false) 다른 곳이 모두 문서화된 의도한 차이 규칙으로 설명된 실행이다.
     */
    static String verdictOf(Map<String, Object> rep) {
        if (Boolean.TRUE.equals(rep.get("allSame"))) {
            return "SAME";
        }
        return "INTENDED".equals(rep.get("verdict")) ? "INTENDED" : "DIFF";
    }

    /** 동등성 통과로 세는 실행: 모두 같음 또는 의도한 차이. */
    static boolean passes(Map<String, Object> run) {
        Object v = run.get("verdict");
        return v == null ? Boolean.TRUE.equals(run.get("allSame")) : "SAME".equals(v) || "INTENDED".equals(v);
    }

    /** 판정 기록에 옵션이 없는 예전 실행은 verify.sh 가 남긴 options.txt 에서 읽는다. */
    private static void optionsFallback(Map<String, Object> s, Path runDir) throws IOException {
        Path f = runDir.resolve("options.txt");
        if (!s.containsKey("options") && Files.isRegularFile(f)) {
            String o = IntendedDiff.optionsOf(Files.readString(f, StandardCharsets.UTF_8));
            if (!o.isEmpty()) {
                s.put("options", o);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> summary(String program, String dataset, Map<String, Object> rep) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("program", program);
        s.put("dataset", dataset);
        s.put("generatedAt", rep.get("generatedAt"));
        s.put("allSame", rep.get("allSame"));
        s.put("verdict", verdictOf(rep));
        if (rep.get("options") != null) {
            s.put("options", rep.get("options"));
        }
        List<Map<String, Object>> arts = (List<Map<String, Object>>) rep.get("artifacts");
        s.put("artifacts", arts.size());
        s.put("sameArtifacts", arts.stream().filter(a -> Boolean.TRUE.equals(a.get("same"))).count());
        List<String> names = new ArrayList<>();
        long records = 0;
        for (Map<String, Object> a : arts) {
            names.add((String) a.get("file"));
            if (!"rc.txt".equals(a.get("file"))) {
                records += ((Number) a.get("records")).longValue();
            }
        }
        s.put("artifactNames", names);
        s.put("records", records);
        return s;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readReport(Path rep) throws IOException {
        return (Map<String, Object>) Json.parse(Files.readString(rep, StandardCharsets.UTF_8));
    }

    private Path runDir(String program, String dataset) {
        if (!NAME.matcher(program).matches() || !NAME.matcher(dataset).matches()) {
            throw new NotFound("잘못된 검증 실행 이름입니다");
        }
        Path d = runsDir.resolve(program).resolve(dataset);
        if (!Files.isRegularFile(d.resolve("report.json"))) {
            throw new NotFound("검증 기록이 없습니다: " + program + " / " + dataset);
        }
        return d;
    }

    /** 이 실행에 쓰인 변환 Java(java/src 아래 .java 하나)의 SHA-256. 없으면 null. */
    public String runJavaSha(String program, String dataset) throws IOException {
        return runJavaSha(program, dataset, program);
    }

    /** program/dataset 실행에서 target 프로그램(드라이버 자신 또는 함께 실행한 서브프로그램)의 변환 Java SHA-256. */
    public String runJavaSha(String program, String dataset, String target) throws IOException {
        Path src = runDir(program, dataset).resolve("java/src");
        if (!Files.isDirectory(src)) {
            return null;
        }
        try (Stream<Path> st = Files.walk(src)) {
            List<Path> js = st.filter(f -> f.toString().endsWith(".java")).toList();
            if (js.size() > 1) {
                // CALL 드라이버로 검증한 실행: 드라이버와 대상 프로그램이 함께 있다. 대상 클래스(CBSTM03B → Cbstm03b.java)만 본다.
                String cls = target.replace("-", "").replace("_", "").toLowerCase(java.util.Locale.ROOT) + ".java";
                js = js.stream().filter(f -> f.getFileName().toString().toLowerCase(java.util.Locale.ROOT).equals(cls)).toList();
            }
            return js.size() == 1 ? AuditLog.sha256(Files.readAllBytes(js.get(0))) : null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> run(String program, String dataset) throws IOException {
        Path d = runDir(program, dataset);
        Map<String, Object> rep = readReport(d.resolve("report.json"));
        Map<String, Object> out = summary(program, dataset, rep);
        optionsFallback(out, d);
        List<Map<String, Object>> rules = ruleSource.apply(program);
        RecordDiff.Allow allow = CompareRules.allow(rules);
        List<Map<String, Object>> arts = new ArrayList<>();
        boolean anyDiff = false;
        boolean covered = true;
        for (Map<String, Object> a : (List<Map<String, Object>>) rep.get("artifacts")) {
            Map<String, Object> x = new LinkedHashMap<>(a);
            String f = (String) a.get("file");
            if (!Boolean.TRUE.equals(a.get("same"))) {
                anyDiff = true;
                if (f.equals("rc.txt")) {
                    covered = false; // 종료 코드 차이는 규칙으로 받아들이지 않는다
                } else {
                    int recLen = a.get("recLen") instanceof Number rl ? rl.intValue() : 0;
                    List<FieldDiff.Field> layout = layoutOf(program, d, f);
                    RecordDiff.Summary m = RecordDiff.summarize(f, read(d.resolve("cobol").resolve(f)), read(d.resolve("java").resolve(f)),
                            recLen, layout, allow);
                    Set<String> masks = CompareRules.masked(rules, f);
                    x.put("classes", m.classes());
                    x.put("fields", fieldsView(m, masks));
                    x.put("layout", layout != null);
                    if (!masks.isEmpty()) {
                        x.put("detail", "(마스킹 규칙이 있는 산출물이라 레코드 원문을 숨겼습니다. 필드별 차이를 보세요)");
                    }
                    // 규칙이 실제로 받아들인 차이가 있고 남은 차이가 없을 때만. 다시 읽은 파일에서 차이를 못 찾으면(파일 없음 등) 통과로 치지 않는다
                    covered &= m.allCovered() && m.allowed() > 0;
                }
            }
            arts.add(x);
        }
        out.put("artifactDetails", arts);
        // 엄격한 판정은 allSame 그대로. 다른 산출물이 모두 승인된 예외 규칙으로 설명되면 coveredByRules
        out.put("coveredByRules", anyDiff && covered);
        out.put("rules", rules);
        out.put("files", ddSpec(d.resolve("files.tsv")));
        List<Map<String, Object>> inputs = new ArrayList<>();
        Path in = d.resolve("input");
        if (Files.isDirectory(in)) {
            try (Stream<Path> st = Files.list(in)) {
                for (Path f : st.sorted().toList()) {
                    Map<String, Object> x = new LinkedHashMap<>();
                    x.put("name", f.getFileName().toString());
                    x.put("bytes", Files.size(f));
                    inputs.add(x);
                }
            }
        }
        out.put("inputs", inputs);
        Path dir = d.resolve("input-dir.txt");
        out.put("inputDir", Files.isRegularFile(dir) ? Files.readString(dir, StandardCharsets.UTF_8).trim() : null);
        Path missing = d.resolve("missing.txt");
        out.put("missing", Files.isRegularFile(missing) ? Files.readString(missing, StandardCharsets.UTF_8).trim() : null);
        Path driver = d.resolve("driver.txt");
        out.put("driver", Files.isRegularFile(driver) ? Files.readString(driver, StandardCharsets.UTF_8).trim() : null);
        Path rc = d.resolve("cobol/rc.txt");
        out.put("rc", Files.isRegularFile(rc) ? Files.readString(rc, StandardCharsets.UTF_8).trim() : null);
        out.put("evidence", evidence.check(d, projectRoot()));
        out.put("coverage", coverageOf(d));
        Path dv = d.resolve("divergence.json");
        out.put("divergence", Files.isRegularFile(dv) ? Json.parse(Files.readString(dv, StandardCharsets.UTF_8)) : null);
        for (String[] f : new String[][]{{"threeway", "threeway.json"}, {"zosImport", "zos-import.json"}, {"capture", "capture.json"}}) {
            Path x = d.resolve(f[1]);
            out.put(f[0], Files.isRegularFile(x) ? Json.parse(Files.readString(x, StandardCharsets.UTF_8)) : null);
        }
        Path bd = d.resolve("boundary.json");
        out.put("boundary", Files.isRegularFile(bd) ? Json.parse(Files.readString(bd, StandardCharsets.UTF_8)) : null);
        return out;
    }

    /** 실행 기록의 원본 커버리지(coverage.json, c2j.harness.Coverage). 추적 없이 돈 실행은 null. */
    @SuppressWarnings("unchecked")
    static Map<String, Object> coverageOf(Path runDir) throws IOException {
        Path f = runDir.resolve("coverage.json");
        return Files.isRegularFile(f) ? (Map<String, Object>) Json.parse(Files.readString(f, StandardCharsets.UTF_8)) : null;
    }

    /**
     * 프로그램의 데이터셋을 모두 합친 원본 커버리지. 다시 확인이 필요한(소스가 바뀐) 실행은 줄 번호가 어긋나므로 뺀다.
     * 한 데이터셋이라도 지난 문단·문장·갈래는 지난 것으로 센다.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> coverageUnion(String program) throws IOException {
        List<String> datasets = new ArrayList<>();
        Set<String> paraMissed = null;
        Set<String> stmtMissed = null;
        int stmtTotal = 0;
        int paraTotal = 0;
        Map<String, Map<String, Object>> arms = new LinkedHashMap<>();
        for (Map<String, Object> r : runs()) {
            if (!program.equals(r.get("program"))) {
                continue;
            }
            Object ev = r.get("evidence");
            if ("stale".equals(ev) || "tampered".equals(ev)) {
                continue;
            }
            String ds = (String) r.get("dataset");
            Map<String, Object> c = coverageOf(runDir(program, ds));
            if (c == null) {
                continue;
            }
            datasets.add(ds);
            Map<String, Object> pc = (Map<String, Object>) c.get("paragraphs");
            Map<String, Object> sc = (Map<String, Object>) c.get("statements");
            paraTotal = ((Number) pc.get("total")).intValue();
            stmtTotal = ((Number) sc.get("total")).intValue();
            Set<String> pm = new java.util.LinkedHashSet<>((List<String>) pc.get("missed"));
            paraMissed = paraMissed == null ? pm : intersect(paraMissed, pm);
            Set<String> sm = new java.util.LinkedHashSet<>();
            for (Map<String, Object> x : (List<Map<String, Object>>) sc.get("missed")) {
                sm.add(x.get("file") + ":" + x.get("line") + ":" + x.get("verb"));
            }
            stmtMissed = stmtMissed == null ? sm : intersect(stmtMissed, sm);
            for (Map<String, Object> d : (List<Map<String, Object>>) ((Map<String, Object>) c.get("branches")).get("decisions")) {
                for (Map<String, Object> a : (List<Map<String, Object>>) d.get("arms")) {
                    String k = d.get("file") + ":" + d.get("line") + ":" + d.get("id") + ":" + a.get("label");
                    Map<String, Object> u = arms.computeIfAbsent(k, kk -> {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("file", d.get("file"));
                        m.put("line", d.get("line"));
                        m.put("verb", d.get("verb"));
                        m.put("label", a.get("label"));
                        m.put("armLine", a.get("line"));
                        m.put("hit", false);
                        m.put("count", 0L);
                        return m;
                    });
                    long cnt = ((Number) a.get("count")).longValue();
                    u.put("count", ((Number) u.get("count")).longValue() + cnt);
                    if (Boolean.TRUE.equals(a.get("hit"))) {
                        u.put("hit", true);
                    }
                }
            }
        }
        if (datasets.isEmpty()) {
            return null;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("datasets", datasets);
        out.put("paragraphs", pct(paraTotal, paraTotal - paraMissed.size(), "missed", List.copyOf(paraMissed)));
        List<Map<String, Object>> sm = new ArrayList<>();
        for (String k : stmtMissed) {
            String[] p = k.split(":");
            sm.add(Map.of("file", p[0], "line", Integer.parseInt(p[1]), "verb", p[2]));
        }
        out.put("statements", pct(stmtTotal, stmtTotal - stmtMissed.size(), "missed", sm));
        List<Map<String, Object>> notTaken = arms.values().stream().filter(a -> !Boolean.TRUE.equals(a.get("hit"))).toList();
        out.put("branches", pct(arms.size(), arms.size() - notTaken.size(), "notTaken", notTaken));
        return out;
    }

    private static Set<String> intersect(Set<String> a, Set<String> b) {
        Set<String> r = new java.util.LinkedHashSet<>(a);
        r.retainAll(b);
        return r;
    }

    private static Map<String, Object> pct(int total, int hit, String listName, Object list) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", total);
        m.put("hit", hit);
        m.put("pct", total == 0 ? 100.0 : Math.round(1000.0 * hit / total) / 10.0);
        m.put(listName, list);
        return m;
    }

    /** 실행 기록의 증거 스냅샷 점검 결과 (RunEvidence). */
    public Map<String, Object> evidenceOf(String program, String dataset) throws IOException {
        return evidence.check(runDir(program, dataset), projectRoot());
    }

    /** 실행 기록의 evidence.json 원문 (증적 패키지에 그대로 넣는다). 없으면 null. */
    public String evidenceText(String program, String dataset) throws IOException {
        Path f = runDir(program, dataset).resolve("evidence.json");
        return Files.isRegularFile(f) ? Files.readString(f, StandardCharsets.UTF_8) : null;
    }

    /** 실행 기록이 기대는 원본 경로를 푸는 폴더: <루트>/out/verify 의 두 단계 위. */
    Path projectRoot() {
        Path r = runsDir.toAbsolutePath().normalize();
        Path up = r.getParent() == null ? null : r.getParent().getParent();
        return up == null ? r : up;
    }

    /** 지금 c2j 런타임 소스 트리 해시 (승인 대상에 남겨, 런타임이 바뀌면 승인을 무효로 돌린다). */
    public String runtimeSha() throws IOException {
        return evidence.treeSha(projectRoot().resolve("runtime/src/main/java"));
    }

    private static List<Map<String, Object>> ddSpec(Path tsv) throws IOException {
        List<Map<String, Object>> out = new ArrayList<>();
        if (!Files.isRegularFile(tsv)) {
            return out;
        }
        for (String line : Files.readAllLines(tsv, StandardCharsets.UTF_8)) {
            String[] f = line.split("\t");
            if (f.length < 8) {
                continue;
            }
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("name", f[0]);
            x.put("dd", f[1]);
            x.put("organization", f[2].replace('_', ' '));
            x.put("access", f[3]);
            x.put("recordLength", Integer.parseInt(f[4]));
            x.put("key", f[5]);
            x.put("alternateKeys", f[6]);
            x.put("open", f[7]);
            out.add(x);
        }
        return out;
    }

    /** 산출물 하나를 레코드 단위로 원본·변환본 나란히. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> records(String program, String dataset, String file, int from, int limit, boolean onlyDiff)
            throws IOException {
        Path d = runDir(program, dataset);
        Map<String, Object> rep = readReport(d.resolve("report.json"));
        Map<String, Object> art = null;
        for (Map<String, Object> a : (List<Map<String, Object>>) rep.get("artifacts")) {
            if (a.get("file").equals(file)) {
                art = a;
            }
        }
        if (art == null) {
            throw new NotFound("산출물이 없습니다: " + file);
        }
        int recLen = ((Number) art.get("recLen")).intValue();
        List<byte[]> cobol = split(read(d.resolve("cobol").resolve(file)), recLen);
        List<byte[]> java = split(read(d.resolve("java").resolve(file)), recLen);
        List<Map<String, Object>> rules = ruleSource.apply(program);
        RecordDiff.Allow allow = CompareRules.allow(rules);
        Set<String> masks = CompareRules.masked(rules, file);
        List<FieldDiff.Field> layout = layoutOf(program, d, file);
        int total = Math.max(cobol.size(), java.size());
        limit = Math.max(1, Math.min(limit, 500));
        from = Math.max(0, from);
        List<Map<String, Object>> rows = new ArrayList<>();
        int diffCount = 0;
        int matched = 0;
        for (int i = 0; i < total; i++) {
            byte[] c = i < cobol.size() ? cobol.get(i) : null;
            byte[] j = i < java.size() ? java.get(i) : null;
            boolean same = c != null && j != null && Arrays.equals(c, j);
            if (!same) {
                diffCount++;
            }
            if (onlyDiff && same) {
                continue;
            }
            if (matched++ < from || rows.size() >= limit) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("n", i + 1);
            row.put("cobol", c == null ? null : mask(show(c), layout, masks));
            row.put("java", j == null ? null : mask(show(j), layout, masks));
            row.put("same", same);
            row.put("diffAt", same || c == null || j == null ? -1 : firstDiff(c, j));
            if (!same) {
                RecordDiff.Row r = RecordDiff.row(file, i, c, j, layout, allow);
                row.put("cls", r.cls());
                List<Map<String, Object>> fs = new ArrayList<>();
                for (int k = 0; k < r.changes().size(); k++) {
                    FieldDiff.Change ch = r.changes().get(k);
                    boolean hide = masks.contains("*") || masks.contains(ch.field());
                    Map<String, Object> fm = new LinkedHashMap<>();
                    fm.put("field", ch.field());
                    fm.put("offset", ch.offset());
                    fm.put("length", ch.length());
                    fm.put("cobol", hide ? MASK : ch.cobol());
                    fm.put("java", hide ? MASK : ch.java());
                    fm.put("delta", hide || ch.delta() == null ? null : ch.delta().toPlainString());
                    fm.put("allowedBy", r.allowedBy().get(k));
                    fm.put("masked", hide);
                    fs.add(fm);
                }
                row.put("fields", fs);
            }
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("file", file);
        out.put("recLen", recLen);
        out.put("total", total);
        out.put("diffCount", diffCount);
        out.put("matching", onlyDiff ? diffCount : total);
        out.put("from", from);
        out.put("layout", layout != null);
        out.put("masked", new ArrayList<>(masks));
        out.put("rows", rows);
        return out;
    }

    static final String MASK = "****";

    /** 산출물의 레코드 배치: 실행 폴더 layout/ 에 있으면 그것, 없으면 지금 원본 모델에서 만든다. SYSOUT·rc 는 없음. */
    List<FieldDiff.Field> layoutOf(String program, Path runDir, String file) throws IOException {
        if (file.equals("SYSOUT.txt") || file.equals("rc.txt")) {
            return null;
        }
        List<FieldDiff.Field> l = Compare.layoutFor(runDir.resolve("layout"), file);
        if (l != null) {
            return l;
        }
        Analysis a;
        synchronized (this) {
            a = programs.get(program);
        }
        if (a == null || a.entry().model() == null) {
            return null;
        }
        String tsv = c2j.conv.Main.layouts(a.entry().model()).get(stripExt(file));
        return tsv == null ? null : FieldDiff.parse(tsv);
    }

    private static List<Map<String, Object>> fieldsView(RecordDiff.Summary m, Set<String> masks) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (RecordDiff.FieldStat f : m.fields().subList(0, Math.min(20, m.fields().size()))) {
            boolean hide = masks.contains("*") || masks.contains(f.field());
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("field", f.field());
            x.put("count", f.count());
            x.put("allowed", f.allowed());
            x.put("firstRecord", f.firstRecord());
            x.put("cobol", hide ? MASK : f.first().cobol());
            x.put("java", hide ? MASK : f.first().java());
            x.put("masked", hide);
            out.add(x);
        }
        return out;
    }

    /** 마스킹 필드 자리를 * 로 (한 바이트 = 한 글자라 위치가 그대로다). */
    static String mask(String shown, List<FieldDiff.Field> layout, Set<String> masks) {
        if (masks.isEmpty()) {
            return shown;
        }
        if (masks.contains("*")) {
            return "*".repeat(shown.length());
        }
        if (layout == null) {
            return shown;
        }
        char[] c = shown.toCharArray();
        for (FieldDiff.Field f : layout) {
            if (masks.contains(f.name())) {
                for (int i = f.offset(); i < Math.min(c.length, f.offset() + f.length()); i++) {
                    c[i] = '*';
                }
            }
        }
        return new String(c);
    }

    private static byte[] read(Path p) throws IOException {
        return Files.exists(p) ? Files.readAllBytes(p) : new byte[0];
    }

    private static List<byte[]> split(byte[] b, int recLen) {
        List<byte[]> out = new ArrayList<>();
        if (recLen > 0) {
            for (int i = 0; i + recLen <= b.length; i += recLen) {
                out.add(Arrays.copyOfRange(b, i, i + recLen));
            }
            if (b.length % recLen != 0) {
                out.add(Arrays.copyOfRange(b, b.length - b.length % recLen, b.length));
            }
        } else {
            int st = 0;
            for (int i = 0; i < b.length; i++) {
                if (b[i] == '\n') {
                    out.add(Arrays.copyOfRange(b, st, i));
                    st = i + 1;
                }
            }
            if (st < b.length) {
                out.add(Arrays.copyOfRange(b, st, b.length));
            }
        }
        return out;
    }

    private static int firstDiff(byte[] a, byte[] b) {
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) {
            if (a[i] != b[i]) {
                return i;
            }
        }
        return n;
    }

    /** 바이트를 글자 하나씩 (출력 불가 바이트는 0xNN 표기 대신 · 로, 위치가 어긋나지 않게). */
    private static String show(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length);
        for (byte v : b) {
            int c = v & 0xFF;
            sb.append(c >= 32 && c < 127 ? (char) c : '·');
        }
        return sb.toString();
    }

    private static String stripExt(String f) {
        int i = f.lastIndexOf('.');
        return i > 0 ? f.substring(0, i) : f;
    }
}
