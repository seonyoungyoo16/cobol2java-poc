package c2j.conv;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * COBOL 레거시의 정적 의존성 그래프 (docs/spec/dependency-graph.md).
 * 노드: Job, Step, Program, Utility, Copybook, Dataset, Table.
 * 관계: CONTAINS(Job→Step), EXECUTES(Step→Program), CALLS(Program→Program, 정적·동적·CICS LINK/XCTL),
 * INCLUDES(Program→Copybook), READS/WRITES/UPDATES(Program→Dataset·Table), USES(Step→Dataset, JCL DD).
 * PERFORM 같은 프로그램 안 흐름은 넣지 않는다. 소스는 변환기 파서가 아니라 가벼운 토큰 스캐너로 읽어
 * 변환기가 아직 못 읽는 온라인(CICS)·DB2 프로그램도 지도에 들어간다.
 */
public final class DepGraph {

    public enum Kind { JOB, STEP, PROGRAM, UTILITY, COPYBOOK, DATASET, TABLE }

    public static final class Node {
        public final String id;
        public final Kind kind;
        public final String name;
        public String title;
        public String summary;
        public final Map<String, Object> props = new LinkedHashMap<>();

        Node(String id, Kind kind, String name) {
            this.id = id;
            this.kind = kind;
            this.name = name;
        }
    }

    public record Edge(String from, String type, String to, Map<String, String> props) {
        String key() {
            return from + "|" + type + "|" + to + "|" + props;
        }
    }

    /** JCL 에서 PGM= 으로 실행하는 IBM 유틸리티. 소스가 없어도 '소스 없음'으로 보지 않는다. */
    static final Set<String> UTILITIES = Set.of("IDCAMS", "SORT", "DFSORT", "ICETOOL", "ICEMAN", "SYNCSORT", "IEBGENER",
            "IEFBR14", "IEBCOPY", "IKJEFT01", "IKJEFT1A", "IKJEFT1B", "SDSF", "FTP", "DFHCSDUP", "ADRDSSU", "DSNUTILB",
            "DSNTIAD", "DSNTEP2", "DSNTEP4", "DFSRRC00", "IEHLIST", "IEBUPDTE", "IRXJCL");
    private static final Set<String> TSO = Set.of("IKJEFT01", "IKJEFT1A", "IKJEFT1B");

    private final Map<String, Node> nodes = new LinkedHashMap<>();
    private final Map<String, Edge> edges = new LinkedHashMap<>();
    private final Map<String, ProgramScan> programs = new TreeMap<>();
    private final List<Map<String, Object>> dynamicCalls = new ArrayList<>();
    private final Catalog catalog;

    private DepGraph(Catalog catalog) {
        this.catalog = catalog == null ? Catalog.empty() : catalog;
    }

    // ================================================================ 만들기

    /**
     * @param cobol    COBOL 소스 파일이나 폴더(.cbl .cob)
     * @param jcl      JCL·PROC 파일이나 폴더(.jcl .prc .proc)
     * @param copyDirs 카피북 폴더 (있는지 확인만 한다)
     */
    public static DepGraph build(List<Path> cobol, List<Path> jcl, List<Path> copyDirs, Catalog catalog) throws IOException {
        DepGraph g = new DepGraph(catalog);
        for (Path f : files(cobol, "(?i).*\\.(cbl|cob|cobol)")) {
            ProgramScan s = scanCobol(f.getFileName().toString(), Files.readAllLines(f, StandardCharsets.ISO_8859_1));
            g.programs.putIfAbsent(s.id, s);
        }
        Map<String, List<Jcl.Stmt>> procs = new LinkedHashMap<>();
        Map<String, List<Jcl.Stmt>> jobs = new LinkedHashMap<>();
        for (Path f : files(jcl, "(?i).*\\.(jcl|prc|proc|jcl\\.txt)")) {
            String member = stripExt(f.getFileName().toString()).toUpperCase(Locale.ROOT);
            List<Jcl.Stmt> st = Jcl.parse(Files.readAllLines(f, StandardCharsets.ISO_8859_1));
            if (st.stream().anyMatch(s -> s.op.equals("JOB"))) {
                jobs.put(member, st);
            } else {
                procs.put(member, st);
            }
            Jcl.instreamProcs(st, procs);
        }
        g.assemble(jobs, procs, copyDirs);
        return g;
    }

    static List<Path> files(List<Path> roots, String regex) throws IOException {
        List<Path> out = new ArrayList<>();
        for (Path r : roots) {
            if (Files.isDirectory(r)) {
                try (Stream<Path> st = Files.list(r)) {
                    st.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().matches(regex)).sorted().forEach(out::add);
                }
            } else if (Files.isRegularFile(r)) {
                out.add(r);
            }
        }
        return out;
    }

    private void assemble(Map<String, List<Jcl.Stmt>> jobs, Map<String, List<Jcl.Stmt>> procs, List<Path> copyDirs) {
        // 프로그램과 카피북
        for (ProgramScan s : programs.values()) {
            Node p = node("pgm:" + s.id, Kind.PROGRAM, s.id);
            p.props.put("file", s.file);
            p.props.put("lines", s.lines);
            p.props.put("online", s.cics);
            p.props.put("sql", s.sql);
            describe(p, "PROGRAM", s.header);
            for (String c : s.copybooks) {
                Node cn = node("cpy:" + c, Kind.COPYBOOK, c);
                if (!cn.props.containsKey("found")) {
                    cn.props.put("found", findCopybook(copyDirs, c));
                    describe(cn, "COPYBOOK", null);
                }
                edge(p.id, "INCLUDES", cn.id, Map.of());
            }
            Set<String> seenCall = new HashSet<>();
            for (Call c : s.calls) {
                // 같은 대상을 여러 줄에서 부르면 첫 줄만 남긴다
                if (!seenCall.add(c.target + "|" + c.kind + "|" + c.via)) {
                    continue;
                }
                Map<String, String> pr = new LinkedHashMap<>();
                pr.put("kind", c.kind);
                pr.put("line", String.valueOf(c.line));
                if (c.via != null) {
                    pr.put("via", c.via);
                }
                if (c.target != null) {
                    edge(p.id, "CALLS", program(c.target).id, pr);
                }
                if (c.via != null) {
                    Map<String, Object> d = new LinkedHashMap<>();
                    d.put("program", s.id);
                    d.put("variable", c.via);
                    d.put("kind", c.kind);
                    d.put("line", c.line);
                    d.put("candidates", new ArrayList<>(c.candidates));
                    dynamicCalls.add(d);
                    for (String cand : c.candidates) {
                        Map<String, String> pc = new LinkedHashMap<>(pr);
                        pc.put("candidate", "true");
                        edge(p.id, "CALLS", program(cand).id, pc);
                    }
                }
            }
            for (Map.Entry<String, Set<String>> t : s.tables.entrySet()) {
                Node tn = node("tbl:" + t.getKey(), Kind.TABLE, t.getKey());
                describe(tn, "TABLE", null);
                Map<String, Set<String>> byType = new TreeMap<>();
                for (String op : t.getValue()) {
                    byType.computeIfAbsent(rwu(List.of(op)).get(0), x -> new TreeSet<>()).add(op);
                }
                byType.forEach((type, ops) -> edge(p.id, type, tn.id, Map.of("ops", String.join(",", ops))));
            }
            for (Map.Entry<String, Set<String>> f : s.cicsFiles.entrySet()) {
                Node fn = fileNode(f.getKey());
                fn.props.put("cics", true);
                for (String type : rwu(f.getValue())) {
                    edge(p.id, type, fn.id, Map.of("via", "CICS"));
                }
            }
        }
        // JCL job → step → program, DD 연결
        Set<String> bound = new HashSet<>();
        for (Map.Entry<String, List<Jcl.Stmt>> j : jobs.entrySet()) {
            jobSteps(j.getKey(), j.getValue(), procs, bound);
        }
        // JCL 에 연결되지 않은 프로그램 파일(DD 이름만 안다)
        for (ProgramScan s : programs.values()) {
            for (FileUse f : s.files.values()) {
                if (f.modes.isEmpty() || bound.contains(s.id + "|" + f.dd)) {
                    continue;
                }
                Node fn = fileNode(f.dd);
                for (String type : rwu(f.modes)) {
                    edge("pgm:" + s.id, type, fn.id, Map.of("dd", f.dd));
                }
            }
        }
    }

    private void jobSteps(String member, List<Jcl.Stmt> st, Map<String, List<Jcl.Stmt>> procs, Set<String> bound) {
        Node job = node("job:" + member, Kind.JOB, member);
        int order = 0;
        String procName = null;
        for (int i = 0; i < st.size(); i++) {
            Jcl.Stmt s = st.get(i);
            if (s.op.equals("JOB")) {
                job.props.put("jobName", s.name);
                String d = Jcl.firstQuoted(s.operands);
                if (d != null) {
                    job.props.put("description", d.trim());
                }
                describe(job, "JOB", d == null ? null : d.trim());
                continue;
            }
            if (s.op.equals("PROC")) {
                procName = s.name;
                continue;
            }
            if (s.op.equals("PEND")) {
                procName = null;
                continue;
            }
            if (procName != null || !s.op.equals("EXEC")) {
                continue;
            }
            // 이 단계의 DD 들(다음 EXEC 전까지). 프로시저 단계 재정의는 "PSTEP.DD"
            List<Jcl.Stmt> dds = new ArrayList<>();
            for (int k = i + 1; k < st.size() && !st.get(k).op.equals("EXEC") && !st.get(k).op.equals("PROC"); k++) {
                if (st.get(k).op.equals("DD")) {
                    dds.add(st.get(k));
                }
            }
            Map<String, String> kv = Jcl.keywords(s.operands);
            String pgm = kv.get("PGM");
            String proc = kv.get("PROC");
            if (pgm == null && proc == null) {
                String first = Jcl.firstPositional(s.operands);
                if (first != null && !first.contains("=")) {
                    proc = first;
                }
            }
            if (pgm != null) {
                order++;
                step(job, member, s.name == null ? "STEP" + order : s.name, null, pgm, dds, order, bound);
            } else if (proc != null) {
                List<Jcl.Stmt> body = procs.get(proc.toUpperCase(Locale.ROOT));
                if (body == null) {
                    order++;
                    Node stn = node(stepId(member, s.name == null ? "STEP" + order : s.name, order), Kind.STEP, s.name);
                    stn.props.put("job", member);
                    stn.props.put("order", order);
                    stn.props.put("proc", proc);
                    stn.props.put("procMissing", true);
                    edge(job.id, "CONTAINS", stn.id, Map.of("order", String.valueOf(order)));
                    continue;
                }
                for (int k = 0; k < body.size(); k++) {
                    Jcl.Stmt ps = body.get(k);
                    if (!ps.op.equals("EXEC")) {
                        continue;
                    }
                    String ppgm = Jcl.keywords(ps.operands).get("PGM");
                    if (ppgm == null) {
                        continue;
                    }
                    Map<String, Jcl.Stmt> merged = new LinkedHashMap<>();
                    for (int q = k + 1; q < body.size() && !body.get(q).op.equals("EXEC"); q++) {
                        if (body.get(q).op.equals("DD")) {
                            merged.put(Jcl.ddKey(body.get(q), merged.size()), body.get(q));
                        }
                    }
                    for (Jcl.Stmt o : dds) {
                        if (o.name != null && o.name.contains(".")) {
                            String[] pd = o.name.split("\\.", 2);
                            if (pd[0].equalsIgnoreCase(ps.name)) {
                                merged.put(pd[1], o.withName(pd[1]));
                            }
                        }
                    }
                    order++;
                    step(job, member, (s.name == null ? proc : s.name) + "." + ps.name, proc, ppgm,
                            new ArrayList<>(merged.values()), order, bound);
                }
            }
        }
    }

    private void step(Node job, String member, String stepName, String proc, String pgm, List<Jcl.Stmt> dds, int order,
                      Set<String> bound) {
        pgm = pgm.toUpperCase(Locale.ROOT);
        Node stn = node(stepId(member, stepName, order), Kind.STEP, stepName);
        stn.props.put("job", member);
        stn.props.put("order", order);
        stn.props.put("program", pgm);
        if (proc != null) {
            stn.props.put("proc", proc);
        }
        edge(job.id, "CONTAINS", stn.id, Map.of("order", String.valueOf(order)));
        Map<String, Jcl.Dd> ddMap = new LinkedHashMap<>();
        String lastName = null;
        for (Jcl.Stmt d : dds) {
            String name = d.name == null ? lastName : d.name;
            lastName = name;
            if (name == null) {
                continue;
            }
            Jcl.Dd dd = Jcl.dd(d);
            if (dd.instream() != null && TSO.contains(pgm) && name.equals("SYSTSIN")) {
                Matcher m = Pattern.compile("(?i)\\bRUN\\s+PROGRAM\\s*\\(\\s*([A-Z0-9#@$]+)\\s*\\)").matcher(dd.instream());
                while (m.find()) {
                    String run = m.group(1).toUpperCase(Locale.ROOT);
                    edge(stn.id, "EXECUTES", program(run).id, Map.of("via", "DSN RUN"));
                    bindFiles(member, stepName, run, ddMap, bound, new HashSet<>());
                }
            }
            if (dd.dsn() == null) {
                continue;
            }
            Node ds = dataset(dd.dsn(), member);
            Map<String, String> pr = new LinkedHashMap<>();
            pr.put("dd", name);
            if (dd.disp() != null) {
                pr.put("disp", dd.disp());
            }
            if (dd.gen() != null) {
                pr.put("generation", dd.gen());
            }
            edge(stn.id, "USES", ds.id, pr);
            ddMap.putIfAbsent(name, dd);
        }
        if (!TSO.contains(pgm)) {
            edge(stn.id, "EXECUTES", program(pgm).id, Map.of());
            bindFiles(member, stepName, pgm, ddMap, bound, new HashSet<>());
        } else {
            edge(stn.id, "EXECUTES", program(pgm).id, Map.of());
        }
        // DSN RUN 처럼 SYSTSIN 이 DD 보다 먼저 나올 수 있어 한 번 더 묶는다
        for (Edge e : List.copyOf(edges.values())) {
            if (e.from.equals(stn.id) && e.type.equals("EXECUTES") && "DSN RUN".equals(e.props.get("via"))) {
                bindFiles(member, stepName, e.to.substring(4), ddMap, bound, new HashSet<>());
            }
        }
    }

    /** 단계의 DD 로 프로그램(과 그 프로그램이 정적으로 CALL 하는 서브프로그램)의 파일을 데이터셋에 잇는다. */
    private void bindFiles(String job, String step, String pgm, Map<String, Jcl.Dd> ddMap, Set<String> bound, Set<String> seen) {
        if (!seen.add(pgm)) {
            return;
        }
        ProgramScan s = programs.get(pgm);
        if (s == null) {
            return;
        }
        for (FileUse f : s.files.values()) {
            Jcl.Dd dd = ddMap.get(f.dd);
            if (dd == null || dd.dsn() == null || f.modes.isEmpty()) {
                continue;
            }
            bound.add(pgm + "|" + f.dd);
            Node ds = dataset(dd.dsn(), job);
            for (String type : rwu(f.modes)) {
                Map<String, String> pr = new LinkedHashMap<>();
                pr.put("dd", f.dd);
                pr.put("job", job);
                pr.put("step", step);
                edge("pgm:" + pgm, type, ds.id, pr);
            }
        }
        for (Call c : s.calls) {
            if (c.target != null && c.kind.equals("static")) {
                bindFiles(job, step, c.target, ddMap, bound, seen);
            }
        }
    }

    private static List<String> rwu(Collection<String> ops) {
        Set<String> out = new LinkedHashSet<>();
        for (String o : ops) {
            switch (o) {
                case "INPUT", "SELECT", "READ" -> out.add("READS");
                case "OUTPUT", "EXTEND", "INSERT", "WRITE" -> out.add("WRITES");
                default -> out.add("UPDATES"); // I-O, UPDATE, DELETE, MERGE, REWRITE
            }
        }
        return new ArrayList<>(out);
    }

    /**
     * 단계 id. JCL은 한 Job 안에 같은 단계 이름을 허용한다(예: CardDemo DEFCUST 의 STEP05 두 번).
     * 두 번째부터는 순번을 붙여 다른 노드로 둔다. 합치면 두 단계의 DD 와 실행 프로그램이 섞인다.
     */
    private String stepId(String member, String stepName, int order) {
        String id = "step:" + member + "." + stepName;
        return nodes.containsKey(id) ? id + "#" + order : id;
    }

    private Node node(String id, Kind kind, String name) {
        return nodes.computeIfAbsent(id, k -> new Node(id, kind, name));
    }

    private Node program(String name) {
        String n = name.toUpperCase(Locale.ROOT);
        Node p = nodes.get("pgm:" + n);
        if (p != null) {
            return p;
        }
        boolean util = UTILITIES.contains(n);
        p = node("pgm:" + n, util ? Kind.UTILITY : Kind.PROGRAM, n);
        if (!util && !programs.containsKey(n)) {
            p.props.put("missing", true); // 소스가 없는 프로그램(외부 모듈·런타임 서비스 등)
        }
        describe(p, util ? "UTILITY" : "PROGRAM", null);
        return p;
    }

    private Node dataset(String dsn, String job) {
        String id = dsn.startsWith("&&") ? "ds:" + job + ":" + dsn : "ds:" + dsn;
        Node d = node(id, Kind.DATASET, dsn);
        if (dsn.startsWith("&&")) {
            d.props.put("temporary", true);
        }
        describe(d, "DATASET", null);
        return d;
    }

    private Node fileNode(String dd) {
        Node d = node("file:" + dd, Kind.DATASET, dd);
        d.props.put("unbound", true); // JCL DD 로 데이터셋 이름을 알 수 없는 파일
        describe(d, "DATASET", null);
        return d;
    }

    private void describe(Node n, String kind, String fallback) {
        if (n.title != null) {
            return;
        }
        Catalog.Entry e = catalog.get(kind, n.name);
        if (e != null) {
            n.title = e.title();
            n.summary = e.summary().isEmpty() ? null : e.summary();
            if (fallback != null) {
                n.props.put("origin", fallback);
            }
        } else if (fallback != null) {
            n.summary = fallback;
            n.props.put("origin", fallback);
        }
    }

    private void edge(String from, String type, String to, Map<String, String> props) {
        Edge e = new Edge(from, type, to, props);
        edges.putIfAbsent(e.key(), e);
    }

    private static boolean findCopybook(List<Path> dirs, String name) {
        for (Path d : dirs) {
            for (String ext : new String[] {"", ".cpy", ".CPY", ".cbl", ".CBL", ".cob", ".dcl", ".DCL", ".txt"}) {
                if (Files.isRegularFile(d.resolve(name + ext))) {
                    return true;
                }
            }
        }
        return false;
    }

    static String stripExt(String f) {
        int dot = f.indexOf('.');
        return dot < 0 ? f : f.substring(0, dot);
    }

    // ================================================================ COBOL 스캔

    record Call(String target, String kind, String via, Set<String> candidates, int line) {
    }

    static final class FileUse {
        final String file;
        String dd;
        final Set<String> modes = new LinkedHashSet<>();

        FileUse(String file) {
            this.file = file;
            this.dd = file;
        }
    }

    static final class ProgramScan {
        String id;
        String file;
        int lines;
        String header;
        boolean cics;
        boolean sql;
        final Set<String> copybooks = new LinkedHashSet<>();
        final List<Call> calls = new ArrayList<>();
        final Map<String, FileUse> files = new LinkedHashMap<>();
        final Map<String, Set<String>> tables = new TreeMap<>();
        final Map<String, Set<String>> cicsFiles = new TreeMap<>();
    }

    record Tok(String text, boolean literal, int line) {
        boolean is(String s) {
            return !literal && text.equals(s);
        }
    }

    private static final Pattern TOKEN = Pattern.compile(
            "'(?:[^']|'')*'?|\"(?:[^\"]|\"\")*\"?|[A-Za-z0-9#@$][A-Za-z0-9_#@$-]*(?:\\.[A-Za-z0-9_#@$][A-Za-z0-9_#@$-]*)*|[.(),:=]|\\S");
    private static final Pattern PROGRAM_NAME = Pattern.compile("[A-Z#@$][A-Z0-9#@$-]{0,29}");
    private static final Set<String> OPEN_MODES = Set.of("INPUT", "OUTPUT", "I-O", "EXTEND");

    static ProgramScan scanCobol(String fileName, List<String> lines) {
        ProgramScan s = new ProgramScan();
        s.file = fileName;
        s.lines = lines.size();
        s.header = Catalog.headerFunction(lines);
        List<Tok> toks = new ArrayList<>();
        for (int ln = 0; ln < lines.size(); ln++) {
            String raw = lines.get(ln);
            if (raw.length() > 6) {
                char ind = raw.charAt(6);
                if (ind == '*' || ind == '/' || ind == 'D' || ind == 'd') {
                    continue;
                }
            }
            String text = raw.length() <= 7 ? "" : raw.substring(7, Math.min(raw.length(), 72));
            int c = text.indexOf("*>");
            if (c >= 0) {
                text = text.substring(0, c);
            }
            Matcher m = TOKEN.matcher(text);
            while (m.find()) {
                String t = m.group();
                boolean lit = t.startsWith("'") || t.startsWith("\"");
                if (lit) {
                    t = t.length() >= 2 && t.charAt(t.length() - 1) == t.charAt(0) ? t.substring(1, t.length() - 1) : t.substring(1);
                } else {
                    t = t.toUpperCase(Locale.ROOT);
                }
                toks.add(new Tok(t, lit, ln + 1));
            }
        }
        Map<String, Set<String>> values = new HashMap<>(); // 항목 → VALUE·MOVE 로 들어가는 문자 값
        Map<String, Set<String>> pendingCics = new LinkedHashMap<>();
        boolean proc = false;
        String item = null;
        for (int i = 0; i < toks.size(); i++) {
            Tok t = toks.get(i);
            if (t.literal) {
                continue;
            }
            String w = t.text;
            if (w.equals("PROCEDURE") && i + 1 < toks.size() && toks.get(i + 1).is("DIVISION")) {
                proc = true;
                item = null;
                continue;
            }
            if (w.equals("PROGRAM-ID") && s.id == null) {
                int k = i + 1;
                if (k < toks.size() && toks.get(k).is(".")) {
                    k++;
                }
                if (k < toks.size()) {
                    s.id = toks.get(k).text.toUpperCase(Locale.ROOT);
                }
                continue;
            }
            if (w.equals("COPY") && i + 1 < toks.size()) {
                s.copybooks.add(stripExt(toks.get(i + 1).text.toUpperCase(Locale.ROOT)));
                continue;
            }
            if (w.equals("EXEC") && i + 1 < toks.size()) {
                String kind = toks.get(i + 1).text;
                int end = i + 2;
                while (end < toks.size() && !toks.get(end).is("END-EXEC")) {
                    end++;
                }
                List<Tok> body = toks.subList(Math.min(i + 2, end), end);
                if (kind.equals("SQL")) {
                    s.sql = true;
                    sql(s, body);
                } else if (kind.equals("CICS")) {
                    s.cics = true;
                    cics(s, body, values, pendingCics);
                }
                i = end;
                continue;
            }
            if (!proc) {
                if (w.matches("\\d{1,2}") && (i == 0 || toks.get(i - 1).is(".")) && i + 1 < toks.size() && !toks.get(i + 1).literal) {
                    item = toks.get(i + 1).text;
                    continue;
                }
                if (w.equals(".")) {
                    item = null;
                    continue;
                }
                if ((w.equals("VALUE") || w.equals("VALUES")) && item != null) {
                    int k = i + 1;
                    while (k < toks.size() && (toks.get(k).is("IS") || toks.get(k).is("ARE"))) {
                        k++;
                    }
                    if (k < toks.size() && toks.get(k).literal) {
                        values.computeIfAbsent(item, x -> new LinkedHashSet<>()).add(toks.get(k).text.trim().toUpperCase(Locale.ROOT));
                    }
                    continue;
                }
                if (w.equals("SELECT")) {
                    int k = i + 1;
                    if (k < toks.size() && toks.get(k).is("OPTIONAL")) {
                        k++;
                    }
                    if (k >= toks.size()) {
                        continue;
                    }
                    FileUse f = s.files.computeIfAbsent(toks.get(k).text, FileUse::new);
                    for (int q = k + 1; q < toks.size() && !toks.get(q).is("."); q++) {
                        if (toks.get(q).is("ASSIGN")) {
                            int a = q + 1;
                            if (a < toks.size() && toks.get(a).is("TO")) {
                                a++;
                            }
                            if (a < toks.size()) {
                                f.dd = ddName(toks.get(a));
                            }
                            break;
                        }
                    }
                }
                continue;
            }
            switch (w) {
                case "OPEN" -> {
                    String mode = null;
                    for (int k = i + 1; k < toks.size(); k++) {
                        Tok x = toks.get(k);
                        if (x.literal || x.is(".")) {
                            break;
                        }
                        if (OPEN_MODES.contains(x.text)) {
                            mode = x.text;
                        } else if (x.is(",") || x.is("WITH") || x.is("NO") || x.is("REWIND") || x.is("LOCK")) {
                            continue;
                        } else if (mode != null && s.files.containsKey(x.text)) {
                            s.files.get(x.text).modes.add(mode);
                        } else {
                            break;
                        }
                    }
                }
                case "CALL" -> {
                    if (i + 1 >= toks.size()) {
                        break;
                    }
                    Tok x = toks.get(i + 1);
                    if (x.literal) {
                        s.calls.add(new Call(x.text.trim().toUpperCase(Locale.ROOT), "static", null, Set.of(), t.line));
                    } else {
                        s.calls.add(new Call(null, "dynamic", x.text, new LinkedHashSet<>(), t.line));
                    }
                }
                case "MOVE" -> {
                    if (i + 3 < toks.size() && toks.get(i + 1).literal && toks.get(i + 2).is("TO") && !toks.get(i + 3).literal) {
                        values.computeIfAbsent(toks.get(i + 3).text, x -> new LinkedHashSet<>())
                                .add(toks.get(i + 1).text.trim().toUpperCase(Locale.ROOT));
                    }
                }
                default -> {
                }
            }
        }
        if (s.id == null) {
            s.id = stripExt(fileName).toUpperCase(Locale.ROOT);
        }
        // 동적 CALL·CICS 대상: 변수에 들어가는 문자 값 가운데 프로그램 이름 모양인 것을 후보로 둔다
        for (int k = 0; k < s.calls.size(); k++) {
            Call c = s.calls.get(k);
            if (c.via == null) {
                continue;
            }
            Set<String> cand = new LinkedHashSet<>();
            for (String v : values.getOrDefault(c.via, Set.of())) {
                if (PROGRAM_NAME.matcher(v).matches() && v.length() <= 8) {
                    cand.add(v);
                }
            }
            s.calls.set(k, new Call(null, c.kind, c.via, cand, c.line));
        }
        for (Map.Entry<String, Set<String>> e : pendingCics.entrySet()) {
            String name = e.getKey();
            if (name.startsWith("&")) { // 변수: 값으로 푼다
                Set<String> vs = values.getOrDefault(name.substring(1), Set.of());
                if (vs.isEmpty()) {
                    s.cicsFiles.computeIfAbsent(name.substring(1), x -> new TreeSet<>()).addAll(e.getValue());
                }
                for (String v : vs) {
                    s.cicsFiles.computeIfAbsent(v, x -> new TreeSet<>()).addAll(e.getValue());
                }
            } else {
                s.cicsFiles.computeIfAbsent(name, x -> new TreeSet<>()).addAll(e.getValue());
            }
        }
        return s;
    }

    private static String ddName(Tok t) {
        String v = t.text.trim().toUpperCase(Locale.ROOT);
        if (t.literal) {
            return v;
        }
        int dash = v.lastIndexOf('-'); // UT-S-DDNAME 형식은 마지막 부분이 DD 이름
        return dash >= 0 && v.matches("(?:UT|DA|UR|S|D|I|AS)-.*") ? v.substring(dash + 1) : v;
    }

    private static final Set<String> SQL_STOP = Set.of("WHERE", "ORDER", "GROUP", "HAVING", "FETCH", "FOR", "UNION", "WITH",
            "INNER", "LEFT", "RIGHT", "FULL", "OUTER", "CROSS", "JOIN", "ON", "EXCEPT", "INTERSECT", "OPTIMIZE", "QUERYNO",
            "LIMIT", ")", "SET", "VALUES", "INTO", "WITHOUT", "SKIP", "READ", "OFFSET");

    static void sql(ProgramScan s, List<Tok> body) {
        if (body.isEmpty()) {
            return;
        }
        String first = body.get(0).text;
        if (first.equals("INCLUDE") && body.size() > 1) {
            String n = body.get(1).text.toUpperCase(Locale.ROOT);
            if (!n.equals("SQLCA") && !n.equals("SQLDA")) {
                s.copybooks.add(n);
            }
            return;
        }
        if (first.equals("DECLARE") && body.size() > 2 && body.get(2).is("TABLE")) {
            return; // DCLGEN 표 선언: 사용 아님
        }
        switch (first) {
            case "INSERT" -> table(s, body, 1, "INTO", "INSERT");
            case "UPDATE" -> table(s, body, 0, "UPDATE", "UPDATE");
            case "DELETE" -> table(s, body, 1, "FROM", "DELETE");
            case "MERGE" -> table(s, body, 1, "INTO", "MERGE");
            default -> {
            }
        }
        boolean select = first.equals("SELECT") || first.equals("DECLARE") || first.equals("INSERT") || first.equals("WITH");
        if (!select) {
            return;
        }
        for (int i = 0; i < body.size(); i++) {
            Tok t = body.get(i);
            if (t.is("JOIN") && i + 1 < body.size()) {
                addTable(s, body.get(i + 1), "SELECT");
            } else if (t.is("FROM") && !(i > 0 && body.get(i - 1).is("DELETE"))) {
                int k = i + 1;
                while (k < body.size()) {
                    Tok x = body.get(k);
                    if (x.is("(") || SQL_STOP.contains(x.text)) {
                        break;
                    }
                    addTable(s, x, "SELECT");
                    k++;
                    while (k < body.size() && !body.get(k).is(",") && !SQL_STOP.contains(body.get(k).text)) {
                        k++; // 별칭
                    }
                    if (k < body.size() && body.get(k).is(",")) {
                        k++;
                    } else {
                        break;
                    }
                }
            }
        }
    }

    private static void table(ProgramScan s, List<Tok> body, int at, String kw, String op) {
        if (at < body.size() && body.get(at).is(kw) && at + 1 < body.size()) {
            addTable(s, body.get(at + 1), op);
        }
    }

    private static void addTable(ProgramScan s, Tok t, String op) {
        if (t.literal || t.text.startsWith(":") || !t.text.matches("[A-Z#@$][A-Z0-9_#@$.-]*")) {
            return;
        }
        s.tables.computeIfAbsent(t.text, x -> new TreeSet<>()).add(op);
    }

    static void cics(ProgramScan s, List<Tok> body, Map<String, Set<String>> values, Map<String, Set<String>> pending) {
        if (body.isEmpty()) {
            return;
        }
        String cmd = body.get(0).text;
        switch (cmd) {
            case "LINK", "XCTL" -> {
                Tok arg = argOf(body, "PROGRAM");
                if (arg == null) {
                    return;
                }
                String kind = cmd.equals("LINK") ? "cics-link" : "cics-xctl";
                if (arg.literal) {
                    s.calls.add(new Call(arg.text.trim().toUpperCase(Locale.ROOT), kind, null, Set.of(), arg.line));
                } else {
                    s.calls.add(new Call(null, kind, arg.text, new LinkedHashSet<>(), arg.line));
                }
            }
            case "READ", "READNEXT", "READPREV", "STARTBR", "WRITE", "REWRITE", "DELETE" -> {
                Tok arg = argOf(body, "FILE");
                if (arg == null) {
                    arg = argOf(body, "DATASET");
                }
                if (arg == null) {
                    return;
                }
                String op = switch (cmd) {
                    case "WRITE" -> "WRITE";
                    case "REWRITE", "DELETE" -> "REWRITE";
                    default -> "READ";
                };
                String key = arg.literal ? arg.text.trim().toUpperCase(Locale.ROOT) : "&" + arg.text;
                pending.computeIfAbsent(key, x -> new TreeSet<>()).add(op);
            }
            default -> {
            }
        }
    }

    private static Tok argOf(List<Tok> body, String option) {
        for (int i = 0; i + 2 < body.size(); i++) {
            if (body.get(i).is(option) && body.get(i + 1).is("(")) {
                return body.get(i + 2);
            }
        }
        return null;
    }

    // ================================================================ JCL

    static final class Jcl {
        static final class Stmt {
            final String name;
            final String op;
            final String operands;
            String instream;

            Stmt(String name, String op, String operands) {
                this.name = name;
                this.op = op;
                this.operands = operands;
            }

            Stmt withName(String n) {
                Stmt s = new Stmt(n, op, operands);
                s.instream = instream;
                return s;
            }
        }

        record Dd(String dsn, String disp, String gen, String instream) {
        }

        static List<Stmt> parse(List<String> lines) {
            List<Stmt> out = new ArrayList<>();
            Stmt cur = null;
            StringBuilder ops = null;
            String name = null;
            String op = null;
            boolean cont = false;
            StringBuilder in = null;
            for (String raw : lines) {
                String l = raw.length() > 72 ? raw.substring(0, 72) : raw;
                if (in != null) {
                    if (l.startsWith("/*") || l.startsWith("//")) {
                        cur.instream = in.toString();
                        in = null;
                        if (l.startsWith("/*")) {
                            continue;
                        }
                    } else {
                        in.append(l).append('\n');
                        continue;
                    }
                }
                if (!l.startsWith("//") || l.startsWith("//*")) {
                    continue;
                }
                String body = l.substring(2);
                if (cont && body.startsWith(" ")) {
                    String more = operandField(body.trim());
                    ops.append(more);
                    cont = more.endsWith(",");
                    if (!cont) {
                        cur = finish(out, name, op, ops.toString());
                        in = startsInstream(op, ops.toString()) ? new StringBuilder() : null;
                    }
                    continue;
                }
                cont = false;
                String nm = null;
                String rest = body;
                if (!body.startsWith(" ")) {
                    int sp = body.indexOf(' ');
                    nm = sp < 0 ? body : body.substring(0, sp);
                    rest = sp < 0 ? "" : body.substring(sp);
                }
                rest = rest.trim();
                if (rest.isEmpty()) {
                    continue; // null 문장
                }
                int sp = rest.indexOf(' ');
                op = (sp < 0 ? rest : rest.substring(0, sp)).toUpperCase(Locale.ROOT);
                name = nm == null ? null : nm.toUpperCase(Locale.ROOT);
                String o = sp < 0 ? "" : operandField(rest.substring(sp).trim());
                ops = new StringBuilder(o);
                if (o.endsWith(",")) {
                    cont = true;
                    continue;
                }
                cur = finish(out, name, op, o);
                in = startsInstream(op, o) ? new StringBuilder() : null;
            }
            if (cont) {
                finish(out, name, op, ops.toString());
            }
            if (in != null && cur != null) {
                cur.instream = in.toString();
            }
            return out;
        }

        private static Stmt finish(List<Stmt> out, String name, String op, String operands) {
            Stmt s = new Stmt(name, op, operands);
            out.add(s);
            return s;
        }

        private static boolean startsInstream(String op, String operands) {
            if (!"DD".equals(op)) {
                return false;
            }
            String f = firstPositional(operands);
            return "*".equals(f) || "DATA".equalsIgnoreCase(f);
        }

        /** 피연산자 필드: 따옴표 밖 첫 공백 앞까지(뒤는 주석). */
        static String operandField(String s) {
            boolean q = false;
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\'') {
                    q = !q;
                } else if (c == ' ' && !q) {
                    return s.substring(0, i);
                }
            }
            return s;
        }

        /** 최상위 쉼표로 나눈 피연산자. */
        static List<String> split(String ops) {
            List<String> out = new ArrayList<>();
            int depth = 0;
            boolean q = false;
            int start = 0;
            for (int i = 0; i < ops.length(); i++) {
                char c = ops.charAt(i);
                if (c == '\'') {
                    q = !q;
                } else if (!q && c == '(') {
                    depth++;
                } else if (!q && c == ')') {
                    depth--;
                } else if (!q && depth == 0 && c == ',') {
                    out.add(ops.substring(start, i));
                    start = i + 1;
                }
            }
            if (start < ops.length()) {
                out.add(ops.substring(start));
            }
            return out;
        }

        static Map<String, String> keywords(String ops) {
            Map<String, String> m = new LinkedHashMap<>();
            for (String p : split(ops)) {
                int eq = p.indexOf('=');
                if (eq > 0 && !p.startsWith("'")) {
                    m.put(p.substring(0, eq).trim().toUpperCase(Locale.ROOT), p.substring(eq + 1).trim());
                }
            }
            return m;
        }

        static String firstPositional(String ops) {
            List<String> p = split(ops);
            return p.isEmpty() ? null : p.get(0).trim();
        }

        static String firstQuoted(String ops) {
            Matcher m = Pattern.compile("'((?:[^']|'')*)'").matcher(ops);
            return m.find() ? m.group(1).replace("''", "'") : null;
        }

        static String ddKey(Stmt s, int idx) {
            return s.name == null ? "#" + idx : s.name;
        }

        static Dd dd(Stmt s) {
            Map<String, String> kv = keywords(s.operands);
            String dsn = kv.getOrDefault("DSN", kv.get("DSNAME"));
            String gen = null;
            if (dsn != null) {
                dsn = dsn.toUpperCase(Locale.ROOT);
                Matcher m = Pattern.compile("^(.+?)\\(([^)]*)\\)$").matcher(dsn);
                if (m.matches()) {
                    dsn = m.group(1);
                    gen = m.group(2);
                }
                // 참조 되돌림(*.STEP.DD)·기호 매개변수(&HLQ..)는 풀지 않고 이름 그대로 둔다
            }
            String disp = kv.get("DISP");
            if (disp != null) {
                disp = disp.replaceAll("^\\(", "").split("[,)]")[0].toUpperCase(Locale.ROOT);
                if (disp.isEmpty()) {
                    disp = "NEW";
                }
            }
            return new Dd(dsn, disp, gen, s.instream);
        }

        /** JCL 안 PROC ... PEND 를 프로시저 목록에 넣는다. */
        static void instreamProcs(List<Stmt> st, Map<String, List<Stmt>> procs) {
            for (int i = 0; i < st.size(); i++) {
                if (st.get(i).op.equals("PROC") && st.get(i).name != null) {
                    List<Stmt> body = new ArrayList<>();
                    int k = i + 1;
                    for (; k < st.size() && !st.get(k).op.equals("PEND"); k++) {
                        body.add(st.get(k));
                    }
                    if (k < st.size()) {
                        procs.putIfAbsent(st.get(i).name, body);
                    }
                }
            }
        }
    }

    // ================================================================ 조회·분석

    public Collection<Node> nodes() {
        return nodes.values();
    }

    public Collection<Edge> edges() {
        return edges.values();
    }

    public Node node(String id) {
        return nodes.get(id);
    }

    /** 소스로 읽은 COBOL 프로그램 이름. */
    public Set<String> sourcePrograms() {
        return programs.keySet();
    }

    /**
     * 전환 전략용 분석: 웨이브(말단 우선 순서), 카피북 영향도, 함께 전환할 묶음, 동적 호출, 끊긴 경로.
     * commonRatio: 프로그램의 이 비율 이상이 쓰는 카피북은 '공통'으로 보고 묶음 계산에서 뺀다.
     */
    public Map<String, Object> analysis() {
        Map<String, Set<String>> callees = new TreeMap<>();
        Map<String, Set<String>> callers = new TreeMap<>();
        Map<String, Set<String>> jobsOf = new TreeMap<>();
        Map<String, Set<String>> cpyOf = new TreeMap<>();
        Map<String, Set<String>> dataOf = new TreeMap<>();
        Map<String, String> stepJob = new HashMap<>();
        for (Node n : nodes.values()) {
            if (n.kind == Kind.STEP) {
                stepJob.put(n.id, (String) n.props.get("job"));
            }
        }
        for (String p : programs.keySet()) {
            callees.put(p, new TreeSet<>());
            callers.put(p, new TreeSet<>());
            jobsOf.put(p, new TreeSet<>());
            cpyOf.put(p, new TreeSet<>());
            dataOf.put(p, new TreeSet<>());
        }
        List<Map<String, Object>> unresolved = new ArrayList<>();
        Set<String> seenUnresolved = new HashSet<>();
        for (Edge e : edges.values()) {
            String from = e.from.startsWith("pgm:") ? e.from.substring(4) : null;
            String to = e.to.startsWith("pgm:") ? e.to.substring(4) : null;
            switch (e.type) {
                case "CALLS" -> {
                    // CICS XCTL 은 화면 이동(제어를 넘기고 돌아오지 않음)이라 전환 순서·묶음 계산에서 뺀다
                    if (programs.containsKey(to) && "cics-xctl".equals(e.props.get("kind"))) {
                        break;
                    }
                    if (programs.containsKey(to)) {
                        callees.get(from).add(to);
                        callers.get(to).add(from);
                    } else if (seenUnresolved.add(from + ">" + to)) {
                        Map<String, Object> u = new LinkedHashMap<>();
                        u.put("program", from);
                        u.put("target", to);
                        u.put("kind", e.props.get("kind"));
                        u.put("candidate", "true".equals(e.props.get("candidate")));
                        u.put("line", Integer.parseInt(e.props.getOrDefault("line", "0")));
                        unresolved.add(u);
                    }
                }
                case "EXECUTES" -> {
                    if (programs.containsKey(to)) {
                        jobsOf.get(to).add(stepJob.get(e.from));
                    }
                }
                case "INCLUDES" -> cpyOf.get(from).add(e.to.substring(4));
                case "READS", "WRITES", "UPDATES" -> {
                    if (from != null && dataOf.containsKey(from)) {
                        dataOf.get(from).add(e.to);
                    }
                }
                default -> {
                }
            }
        }
        // 웨이브: 말단(부르는 소스 프로그램 없음) = 1, 그 외 = 1 + 부르는 프로그램의 최대 웨이브. 순환은 한 웨이브로 묶는다
        Map<String, Integer> wave = new TreeMap<>();
        for (String p : programs.keySet()) {
            waveOf(p, callees, wave, new HashSet<>());
        }
        List<Map<String, Object>> waves = new ArrayList<>();
        for (String p : programs.keySet()) {
            Node n = nodes.get("pgm:" + p);
            Map<String, Object> w = new LinkedHashMap<>();
            w.put("program", p);
            w.put("title", n.title);
            w.put("wave", wave.get(p));
            w.put("calls", new ArrayList<>(callees.get(p)));
            w.put("calledBy", new ArrayList<>(callers.get(p)));
            w.put("jobs", new ArrayList<>(jobsOf.get(p)));
            w.put("copybooks", cpyOf.get(p).size());
            w.put("data", dataOf.get(p).size());
            w.put("lines", n.props.get("lines"));
            w.put("online", n.props.get("online"));
            w.put("sql", n.props.get("sql"));
            waves.add(w);
        }
        waves.sort(Comparator.<Map<String, Object>>comparingInt(w -> (Integer) w.get("wave"))
                .thenComparingInt(w -> ((List<?>) w.get("calledBy")).size())
                .thenComparingInt(w -> (Integer) w.get("lines"))
                .thenComparing(w -> (String) w.get("program")));
        // 카피북 영향도
        Map<String, Set<String>> usedBy = new TreeMap<>();
        cpyOf.forEach((p, cs) -> cs.forEach(c -> usedBy.computeIfAbsent(c, x -> new TreeSet<>()).add(p)));
        int total = Math.max(1, programs.size());
        int commonMin = Math.max(3, (int) Math.ceil(total * 0.4));
        List<Map<String, Object>> copybooks = new ArrayList<>();
        Set<String> common = new TreeSet<>();
        for (Map.Entry<String, Set<String>> e : usedBy.entrySet()) {
            Node n = nodes.get("cpy:" + e.getKey());
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("copybook", e.getKey());
            c.put("title", n == null ? null : n.title);
            c.put("programs", new ArrayList<>(e.getValue()));
            c.put("count", e.getValue().size());
            boolean isCommon = e.getValue().size() >= commonMin;
            c.put("common", isCommon);
            c.put("found", n != null && Boolean.TRUE.equals(n.props.get("found")));
            if (isCommon) {
                common.add(e.getKey());
            }
            copybooks.add(c);
        }
        copybooks.sort(Comparator.<Map<String, Object>>comparingInt(c -> -(Integer) c.get("count")).thenComparing(c -> (String) c.get("copybook")));
        // 함께 전환할 묶음: CALL 과 공통이 아닌 카피북을 같이 쓰는 프로그램끼리
        Map<String, String> parent = new HashMap<>();
        programs.keySet().forEach(p -> parent.put(p, p));
        callees.forEach((p, cs) -> cs.forEach(c -> union(parent, p, c)));
        usedBy.forEach((c, ps) -> {
            if (!common.contains(c)) {
                String first = ps.iterator().next();
                ps.forEach(p -> union(parent, first, p));
            }
        });
        Map<String, Set<String>> groupsMap = new TreeMap<>();
        programs.keySet().forEach(p -> groupsMap.computeIfAbsent(find(parent, p), x -> new TreeSet<>()).add(p));
        List<Map<String, Object>> groups = new ArrayList<>();
        for (Set<String> members : groupsMap.values()) {
            Set<String> shared = new TreeSet<>();
            usedBy.forEach((c, ps) -> {
                if (!common.contains(c) && ps.size() > 1 && members.containsAll(ps)) {
                    shared.add(c);
                }
            });
            Set<String> calls = new TreeSet<>();
            members.forEach(p -> callees.get(p).forEach(c -> calls.add(p + "→" + c)));
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("programs", new ArrayList<>(members));
            g.put("sharedCopybooks", new ArrayList<>(shared));
            g.put("calls", new ArrayList<>(calls));
            groups.add(g);
        }
        groups.sort(Comparator.<Map<String, Object>>comparingInt(g -> -((List<?>) g.get("programs")).size())
                .thenComparing(g -> (String) ((List<?>) g.get("programs")).get(0)));
        // 끊긴 경로: JCL 에 연결되지 않은 파일, 소스 없는 JCL 프로그램
        List<Map<String, Object>> unbound = new ArrayList<>();
        for (Edge e : edges.values()) {
            Node t = nodes.get(e.to);
            if (t != null && Boolean.TRUE.equals(t.props.get("unbound")) && e.from.startsWith("pgm:") && !Boolean.TRUE.equals(t.props.get("cics"))) {
                Map<String, Object> u = new LinkedHashMap<>();
                u.put("program", e.from.substring(4));
                u.put("dd", t.name);
                u.put("type", e.type);
                unbound.add(u);
            }
        }
        List<Map<String, Object>> missingJcl = new ArrayList<>();
        for (Edge e : edges.values()) {
            Node t = nodes.get(e.to);
            if (e.type.equals("EXECUTES") && t != null && Boolean.TRUE.equals(t.props.get("missing"))) {
                Map<String, Object> u = new LinkedHashMap<>();
                u.put("step", e.from.substring(5));
                u.put("program", t.name);
                missingJcl.add(u);
            }
        }
        Map<String, Object> counts = new LinkedHashMap<>();
        for (Kind k : Kind.values()) {
            counts.put(k.name(), nodes.values().stream().filter(n -> n.kind == k).count());
        }
        counts.put("edges", edges.size());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("counts", counts);
        out.put("waves", waves);
        out.put("copybooks", copybooks);
        out.put("commonCopybookMin", commonMin);
        out.put("groups", groups);
        out.put("dynamicCalls", dynamicCalls);
        out.put("unresolvedCalls", unresolved);
        out.put("unboundFiles", unbound);
        out.put("missingPrograms", missingJcl);
        return out;
    }

    private static int waveOf(String p, Map<String, Set<String>> callees, Map<String, Integer> wave, Set<String> stack) {
        Integer w = wave.get(p);
        if (w != null) {
            return w;
        }
        if (!stack.add(p)) {
            return 0; // 순환
        }
        int max = 0;
        for (String c : callees.getOrDefault(p, Set.of())) {
            if (!c.equals(p)) {
                max = Math.max(max, waveOf(c, callees, wave, stack));
            }
        }
        stack.remove(p);
        wave.put(p, max + 1);
        return max + 1;
    }

    private static String find(Map<String, String> parent, String x) {
        while (!parent.get(x).equals(x)) {
            parent.put(x, parent.get(parent.get(x)));
            x = parent.get(x);
        }
        return x;
    }

    private static void union(Map<String, String> parent, String a, String b) {
        if (!parent.containsKey(a) || !parent.containsKey(b)) {
            return;
        }
        String ra = find(parent, a);
        String rb = find(parent, b);
        if (!ra.equals(rb)) {
            parent.put(ra.compareTo(rb) < 0 ? rb : ra, ra.compareTo(rb) < 0 ? ra : rb);
        }
    }

    /** 화면·API 용 구조 (Json.write 로 쓸 수 있는 Map·List·문자열·수). */
    public Map<String, Object> toMap() {
        List<Map<String, Object>> ns = new ArrayList<>();
        for (Node n : nodes.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", n.id);
            m.put("kind", n.kind.name());
            m.put("name", n.name);
            m.put("title", n.title);
            m.put("summary", n.summary);
            m.putAll(n.props);
            ns.add(m);
        }
        List<Map<String, Object>> es = new ArrayList<>();
        for (Edge e : edges.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("from", e.from);
            m.put("type", e.type);
            m.put("to", e.to);
            m.putAll(e.props);
            es.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("nodes", ns);
        out.put("edges", es);
        out.put("analysis", analysis());
        return out;
    }

    // ================================================================ Neo4j 내보내기

    static final Map<Kind, String> LABEL = Map.of(Kind.JOB, "Job", Kind.STEP, "Step", Kind.PROGRAM, "Program",
            Kind.UTILITY, "Utility", Kind.COPYBOOK, "Copybook", Kind.DATASET, "Dataset", Kind.TABLE, "Table");
    static final List<String> EDGE_TYPES = List.of("CONTAINS", "EXECUTES", "CALLS", "INCLUDES", "READS", "WRITES", "UPDATES", "USES");
    static final List<String> EDGE_PROPS = List.of("order", "kind", "via", "candidate", "line", "dd", "job", "step", "disp", "generation", "ops");

    /** LOAD CSV 용 노드 파일. */
    public String nodesCsv() {
        StringBuilder sb = new StringBuilder("id,kind,label,name,title,summary,file,lines,online,sql,missing,unbound\n");
        for (Node n : nodes.values()) {
            sb.append(csv(n.id)).append(',').append(n.kind.name()).append(',').append(LABEL.get(n.kind)).append(',')
                    .append(csv(n.name)).append(',').append(csv(n.title)).append(',').append(csv(n.summary)).append(',')
                    .append(csv(str(n.props.get("file")))).append(',').append(csv(str(n.props.get("lines")))).append(',')
                    .append(csv(str(n.props.get("online")))).append(',').append(csv(str(n.props.get("sql")))).append(',')
                    .append(csv(str(n.props.get("missing")))).append(',').append(csv(str(n.props.get("unbound")))).append('\n');
        }
        return sb.toString();
    }

    /** LOAD CSV 용 관계 파일. */
    public String edgesCsv() {
        StringBuilder sb = new StringBuilder("from,type,to,key," + String.join(",", EDGE_PROPS) + "\n");
        for (Edge e : edges.values()) {
            sb.append(csv(e.from)).append(',').append(e.type).append(',').append(csv(e.to)).append(',')
                    .append(csv(e.props.toString()));
            for (String p : EDGE_PROPS) {
                sb.append(',').append(csv(e.props.get(p)));
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /** neo4j import 폴더에 nodes.csv·relationships.csv 를 두고 실행하는 스크립트. APOC 없이 동작한다. */
    public static String loadCsvCypher() {
        StringBuilder sb = new StringBuilder();
        sb.append("// Paritas 의존성 그래프 적재 (Neo4j 5, APOC 불필요)\n")
                .append("// nodes.csv 와 relationships.csv 를 Neo4j import 폴더에 두고 cypher-shell -f load-csv.cypher 로 실행한다.\n")
                .append("CREATE CONSTRAINT paritas_node_id IF NOT EXISTS FOR (n:Node) REQUIRE n.id IS UNIQUE;\n")
                .append("LOAD CSV WITH HEADERS FROM 'file:///nodes.csv' AS r\n")
                .append("MERGE (n:Node {id: r.id})\n")
                .append("SET n.kind = r.kind, n.name = r.name, n.title = r.title, n.summary = r.summary, n.file = r.file,\n")
                .append("    n.lines = toInteger(r.lines), n.online = r.online = 'true', n.sql = r.sql = 'true',\n")
                .append("    n.missing = r.missing = 'true', n.unbound = r.unbound = 'true'\n");
        for (Kind k : Kind.values()) {
            sb.append("FOREACH (_ IN CASE WHEN r.kind = '").append(k.name()).append("' THEN [1] ELSE [] END | SET n:")
                    .append(LABEL.get(k)).append(")\n");
        }
        sb.append(";\n");
        sb.append("LOAD CSV WITH HEADERS FROM 'file:///relationships.csv' AS r\n")
                .append("MATCH (a:Node {id: r.from}), (b:Node {id: r.to})\n");
        for (String t : EDGE_TYPES) {
            sb.append("FOREACH (_ IN CASE WHEN r.type = '").append(t).append("' THEN [1] ELSE [] END |\n")
                    .append("  MERGE (a)-[e:").append(t).append(" {key: r.key}]->(b)\n")
                    .append("  SET e.order = toInteger(r.order), e.line = toInteger(r.line), e.candidate = CASE r.candidate WHEN 'true' THEN true END,\n")
                    .append("      e.kind = r.kind, e.via = r.via, e.dd = r.dd, e.job = r.job, e.step = r.step, e.disp = r.disp,\n")
                    .append("      e.generation = r.generation, e.ops = r.ops)\n");
        }
        sb.append(";\n");
        sb.append(QUERIES);
        return sb.toString();
    }

    /** 파일 없이 붙여 넣어 실행하는 자체 완결 스크립트(UNWIND). */
    public String cypher() {
        StringBuilder sb = new StringBuilder();
        sb.append("// Paritas 의존성 그래프 (Neo4j 5, APOC 불필요). Neo4j Browser 나 cypher-shell -f graph.cypher 로 실행한다.\n")
                .append("// 노드 ").append(nodes.size()).append("개, 관계 ").append(edges.size()).append("개\n")
                .append("CREATE CONSTRAINT paritas_node_id IF NOT EXISTS FOR (n:Node) REQUIRE n.id IS UNIQUE;\n");
        for (Kind k : Kind.values()) {
            List<Node> ns = nodes.values().stream().filter(n -> n.kind == k).toList();
            if (ns.isEmpty()) {
                continue;
            }
            sb.append("UNWIND [\n");
            for (int i = 0; i < ns.size(); i++) {
                Node n = ns.get(i);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", n.id);
                m.put("kind", n.kind.name());
                m.put("name", n.name);
                if (n.title != null) {
                    m.put("title", n.title);
                }
                if (n.summary != null) {
                    m.put("summary", n.summary);
                }
                n.props.forEach((key, v) -> {
                    if (v instanceof String || v instanceof Number || v instanceof Boolean) {
                        m.put(key, v);
                    }
                });
                sb.append("  ").append(cypherMap(m)).append(i + 1 < ns.size() ? ",\n" : "\n");
            }
            sb.append("] AS r\nMERGE (n:Node {id: r.id}) SET n += r, n:").append(LABEL.get(k)).append(";\n");
        }
        for (String t : EDGE_TYPES) {
            List<Edge> es = edges.values().stream().filter(e -> e.type.equals(t)).toList();
            if (es.isEmpty()) {
                continue;
            }
            sb.append("UNWIND [\n");
            for (int i = 0; i < es.size(); i++) {
                Edge e = es.get(i);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("from", e.from);
                m.put("to", e.to);
                m.put("key", e.props.toString());
                Map<String, Object> p = new LinkedHashMap<>();
                e.props.forEach((k, v) -> p.put(k, k.equals("order") || k.equals("line") ? (Object) Integer.valueOf(v)
                        : k.equals("candidate") ? (Object) Boolean.valueOf(v) : (Object) v));
                m.put("p", p);
                sb.append("  ").append(cypherMap(m)).append(i + 1 < es.size() ? ",\n" : "\n");
            }
            sb.append("] AS r\nMATCH (a:Node {id: r.from}), (b:Node {id: r.to})\nMERGE (a)-[e:").append(t)
                    .append(" {key: r.key}]->(b) SET e += r.p;\n");
        }
        sb.append(QUERIES);
        return sb.toString();
    }

    static final String QUERIES = """
            // ── 전환 전략 질의 예 ──────────────────────────────
            // 1) 말단 프로그램(다른 소스 프로그램을 부르지 않음, CICS XCTL 화면 이동은 제외): 1차 전환 후보
            // MATCH (p:Program) WHERE coalesce(p.missing, false) = false
            //   AND NOT EXISTS { MATCH (p)-[e:CALLS]->(q:Program) WHERE coalesce(q.missing, false) = false AND coalesce(e.kind, '') <> 'cics-xctl' }
            // OPTIONAL MATCH (c:Program)-[:CALLS]->(p)
            // RETURN p.name AS program, p.title AS title, p.lines AS lines, count(c) AS calledBy ORDER BY calledBy, lines;
            // 2) 카피북 영향도: 이 카피북을 바꾸면 함께 봐야 할 프로그램과 그 프로그램을 돌리는 Job
            // MATCH (c:Copybook {name: 'CVACT01Y'})<-[:INCLUDES]-(p:Program) OPTIONAL MATCH (j:Job)-[:CONTAINS]->(:Step)-[:EXECUTES]->(p)
            // RETURN c.name, p.name, p.title, collect(DISTINCT j.name) AS jobs;
            // 3) 동적 호출: 정적 분석으로 대상이 확정되지 않은 CALL (후보 포함)
            // MATCH (p:Program)-[e:CALLS]->(t) WHERE e.via IS NOT NULL RETURN p.name, e.via, e.kind, t.name, e.candidate;
            // 4) Job 끝에서 끝까지: Job → Step → Program → 데이터셋·테이블
            // MATCH path = (j:Job {name: 'INTCALC'})-[:CONTAINS]->(:Step)-[:EXECUTES]->(:Program)-[:READS|WRITES|UPDATES]->() RETURN path;
            """;

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    static String csv(String s) {
        if (s == null) {
            return "";
        }
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    static String cypherMap(Map<String, Object> m) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : m.entrySet()) {
            if (!first) {
                sb.append(", ");
            }
            first = false;
            sb.append(e.getKey()).append(": ").append(cypherValue(e.getValue()));
        }
        return sb.append('}').toString();
    }

    @SuppressWarnings("unchecked")
    static String cypherValue(Object v) {
        if (v == null) {
            return "null";
        }
        if (v instanceof Number || v instanceof Boolean) {
            return String.valueOf(v);
        }
        if (v instanceof Map<?, ?> mm) {
            return cypherMap((Map<String, Object>) mm);
        }
        String s = String.valueOf(v);
        StringBuilder sb = new StringBuilder("'");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '\'' -> sb.append("\\'");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                default -> sb.append(c);
            }
        }
        return sb.append('\'').toString();
    }

    /**
     * 명령줄: --out 폴더 --cobol 경로.. --jcl 경로.. --copy 경로.. [--catalog 파일].
     * 폴더에 nodes.csv, relationships.csv, load-csv.cypher, graph.cypher 를 쓴다.
     */
    public static void main(String[] args) throws IOException {
        Path out = Path.of("out/graph");
        Path cat = null;
        Map<String, List<Path>> lists = new HashMap<>();
        String cur = null;
        for (String a : args) {
            if (a.startsWith("--")) {
                cur = a.substring(2);
                continue;
            }
            switch (cur == null ? "" : cur) {
                case "out" -> out = Path.of(a);
                case "catalog" -> cat = Path.of(a);
                case "cobol", "jcl", "copy" -> lists.computeIfAbsent(cur, k -> new ArrayList<>()).add(Path.of(a));
                default -> throw new IllegalArgumentException("unknown argument " + a);
            }
        }
        DepGraph g = build(lists.getOrDefault("cobol", List.of()), lists.getOrDefault("jcl", List.of()),
                lists.getOrDefault("copy", List.of()), Catalog.load(cat));
        Files.createDirectories(out);
        Files.writeString(out.resolve("nodes.csv"), g.nodesCsv(), StandardCharsets.UTF_8);
        Files.writeString(out.resolve("relationships.csv"), g.edgesCsv(), StandardCharsets.UTF_8);
        Files.writeString(out.resolve("load-csv.cypher"), loadCsvCypher(), StandardCharsets.UTF_8);
        Files.writeString(out.resolve("graph.cypher"), g.cypher(), StandardCharsets.UTF_8);
        System.out.print(g.summaryText());
        System.out.println("graph written: " + out.toAbsolutePath().normalize());
    }

    /** 사람이 읽는 요약(CLI). */
    public String summaryText() {
        Map<String, Object> a = analysis();
        StringBuilder sb = new StringBuilder();
        sb.append("nodes ").append(a.get("counts")).append('\n');
        Deque<String> lines = new ArrayDeque<>();
        for (Object o : (List<?>) a.get("waves")) {
            Map<?, ?> w = (Map<?, ?>) o;
            lines.add("wave " + w.get("wave") + "  " + w.get("program") + "  calls=" + w.get("calls") + " jobs=" + w.get("jobs"));
        }
        lines.forEach(l -> sb.append(l).append('\n'));
        return sb.toString();
    }
}
