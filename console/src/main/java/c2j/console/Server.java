package c2j.console;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * 전환 콘솔 서버. 127.0.0.1 에만 묶는다. 모든 API 는 로그인 세션이 있어야 하며(로그인·hint 제외),
 * GET 이 아닌 요청은 X-C2J-CSRF 헤더가 세션의 토큰과 같아야 한다. 통제 상태는 {@code --gov} 폴더(기본 out/governance).
 * <pre>
 *   java -cp build/converter:build/harness:build/console c2j.console.Server
 *        [--port 8790] [--root 프로젝트 폴더] [--src 폴더|파일...] [--copy 폴더] [--runs out/verify] [--web console/web]
 *        [--name 이름] [--gov 폴더] [--seed-accounts] [--javamap 지도폴더] [--javamap-runs 폴더...] [--bash 경로]
 * </pre>
 * --javamap: Java 지도 폴더(기본 out/java-map/app/floorplan, scripts/java-map.sh 가 만든다). 다시 만들기는 --bash 로 그 스크립트를 돌리고,
 *   동등성 기록은 --runs 폴더와 --javamap-runs 폴더(공백 없는 경로)에서 읽는다.
 * --seed-accounts: 계정 파일이 없을 때 교육용 계정 6개(비밀번호 공통)를 만들고 로그인 화면에 미리 채운다. 운영에서는 쓰지 않는다.
 */
public final class Server {
    private final HttpServer http;
    private final Workspace ws;
    private final Path web;
    private final Assistant assistant;
    private final Governance gov;
    private final GovApi govApi;
    private volatile JavaMap javaMap;

    public Server(Workspace ws, Path web, int port, Assistant assistant, Governance gov) throws IOException {
        this.ws = ws;
        this.assistant = assistant;
        this.gov = gov;
        CompareRules rules = new CompareRules(gov);
        ws.withRules(rules::approved);
        Approvals approvals = new Approvals(gov, ws);
        rules.withApprovals(approvals);
        approvals.sync();
        this.govApi = new GovApi(gov, approvals, new Evidence(gov, approvals), rules);
        this.web = web.toAbsolutePath().normalize();
        this.http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        http.createContext("/api/", this::api);
        http.createContext("/javamap/", this::javaMapFile);
        http.createContext("/", this::staticFile);
        http.setExecutor(Executors.newFixedThreadPool(8));
    }

    /** Java 지도를 붙인다 (없으면 화면이 "지도 없음"을 보여 준다). */
    public Server withJavaMap(JavaMap m) {
        this.javaMap = m;
        return this;
    }

    public void start() {
        http.start();
    }

    public void stop() {
        http.stop(0);
    }

    public int port() {
        return http.getAddress().getPort();
    }

    public static void main(String[] args) throws IOException {
        int port = 8790;
        List<Path> src = new ArrayList<>();
        List<Path> copy = new ArrayList<>();
        Path root = Path.of(".");
        Path runs = null;
        Path web = null;
        Path govDir = null;
        boolean seed = false;
        String name = "CardDemo 배치";
        Path catalog = null;
        Path javamap = null;
        String bash = "bash";
        List<Path> javamapRuns = new ArrayList<>();
        List<Path> gCobol = new ArrayList<>();
        List<Path> gJcl = new ArrayList<>();
        List<Path> gCopy = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--port" -> port = Integer.parseInt(args[++i]);
                case "--root" -> root = Path.of(args[++i]);
                case "--src" -> {
                    while (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                        src.add(Path.of(args[++i]));
                    }
                }
                case "--copy" -> copy.add(Path.of(args[++i]));
                case "--runs" -> runs = Path.of(args[++i]);
                case "--web" -> web = Path.of(args[++i]);
                case "--name" -> name = args[++i];
                case "--gov" -> govDir = Path.of(args[++i]);
                case "--seed-accounts" -> seed = true;
                case "--catalog" -> catalog = Path.of(args[++i]);
                case "--javamap" -> javamap = Path.of(args[++i]);
                case "--bash" -> bash = args[++i];
                case "--javamap-runs" -> {
                    while (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                        javamapRuns.add(Path.of(args[++i]));
                    }
                }
                case "--graph-cobol", "--graph-jcl", "--graph-copy" -> {
                    List<Path> target = args[i].equals("--graph-cobol") ? gCobol : args[i].equals("--graph-jcl") ? gJcl : gCopy;
                    while (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                        target.add(Path.of(args[++i]));
                    }
                }
                default -> {
                    System.err.println("unknown option " + args[i]);
                    System.exit(1);
                }
            }
        }
        if (runs == null) {
            runs = root.resolve("out/verify");
        }
        if (web == null) {
            web = root.resolve("console/web");
        }
        if (govDir == null) {
            govDir = root.resolve("out/governance");
        }
        if (catalog == null) {
            catalog = root.resolve("console/catalog.ko.tsv");
        }
        if (src.isEmpty() && gCobol.isEmpty() && gJcl.isEmpty()) {
            // 기본 의존성 지도: CardDemo 전체(배치·온라인·DB2 확장)와 JCL·PROC
            Path app = root.resolve("vendor/carddemo/app");
            Path db2 = app.resolve("app-transaction-type-db2");
            gCobol.addAll(List.of(app.resolve("cbl"), db2.resolve("cbl")));
            gJcl.addAll(List.of(app.resolve("jcl"), app.resolve("proc"), db2.resolve("jcl")));
            gCopy.addAll(List.of(app.resolve("cpy"), app.resolve("cpy-bms"), db2.resolve("cpy"), db2.resolve("dcl")));
        }
        if (src.isEmpty()) {
            Path cbl = root.resolve("vendor/carddemo/app/cbl");
            try (var st = Files.list(cbl)) {
                st.filter(p -> p.getFileName().toString().toUpperCase().matches("CB.*\\.CBL")).sorted().forEach(src::add);
            }
        }
        if (copy.isEmpty()) {
            copy.add(root.resolve("vendor/carddemo/app/cpy"));
        }
        Workspace ws = new Workspace(name, src, copy, runs).withCatalog(catalog);
        if (!gCobol.isEmpty() || !gJcl.isEmpty()) {
            ws.withGraphScope(new Workspace.GraphScope(gCobol.isEmpty() ? src : gCobol, gJcl, gCopy.isEmpty() ? copy : gCopy));
        }
        Governance gov;
        LlmClient ai;
        try {
            gov = new Governance(govDir, Clock.systemUTC(), seed);
            ai = gov.ai.client(System::getenv);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.exit(1);
            return;
        }
        Server s = new Server(ws, web, port, new Assistant(ws, ai, root.resolve("out/assist"), root, gov.ai), gov);
        Path rootAbs = root.toAbsolutePath().normalize();
        s.withJavaMap(new JavaMap(javamap != null ? javamap : rootAbs.resolve("out/java-map/app/floorplan"),
                List.of(bash, "scripts/java-map.sh"), rootAbs,
                Map.of("VERIFY_DIRS", String.join(" ", java.util.stream.Stream.concat(java.util.stream.Stream.of(runs), javamapRuns.stream())
                        .map(p -> p.toAbsolutePath().normalize().toString().replace('\\', '/')).toList()))));
        s.start();
        System.out.println("console ready: http://127.0.0.1:" + s.port() + "/");
        System.out.println("governance: " + govDir.toAbsolutePath().normalize() + (seed ? " (seed accounts)" : ""));
        System.out.println("AI server: " + gov.ai.format() + ", " + String.join(", ", gov.ai.modelIds())
                + (ai != null ? " (sending follows the AI policy)" : " (key not set: " + gov.ai.keyEnv() + ")"));
    }

    // ---------------------------------------------------------------- API

    static String ip(HttpExchange ex) {
        return ex.getRemoteAddress().getAddress().getHostAddress();
    }

    private static String cookie(HttpExchange ex, String name) {
        for (String h : ex.getRequestHeaders().getOrDefault("Cookie", List.of())) {
            for (String part : h.split(";")) {
                String p = part.trim();
                if (p.startsWith(name + "=")) {
                    return p.substring(name.length() + 1);
                }
            }
        }
        return null;
    }

    static void checkCsrf(HttpExchange ex, Governance.Session s) {
        String t = ex.getRequestHeaders().getFirst("X-C2J-CSRF");
        if (t == null || !MessageDigest.isEqual(t.getBytes(StandardCharsets.UTF_8), s.csrf.getBytes(StandardCharsets.UTF_8))) {
            throw new Governance.Denied(403, "요청을 확인할 수 없습니다. 화면을 새로 고친 뒤 다시 시도해 주세요.");
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> readJson(HttpExchange ex) throws IOException {
        byte[] raw = ex.getRequestBody().readNBytes(65_537);
        if (raw.length > 65_536) {
            throw new Governance.Denied(413, "요청이 너무 큽니다.");
        }
        if (raw.length == 0) {
            return Map.of();
        }
        try {
            Object o = Json.parse(new String(raw, StandardCharsets.UTF_8));
            if (o instanceof Map<?, ?> m) {
                return (Map<String, Object>) m;
            }
        } catch (RuntimeException e) {
            // 아래
        }
        throw new Governance.Denied(400, "요청 형식이 올바르지 않습니다");
    }

    private void api(HttpExchange ex) throws IOException {
        try (ex) {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            Map<String, String> q = query(ex.getRequestURI().getRawQuery());
            String[] seg = path.substring("/api/".length()).split("/");
            Object body;
            try {
                Governance.Session s = gov.session(cookie(ex, "c2j_sid"));
                if (seg[0].equals("auth")) {
                    body = govApi.auth(ex, method, seg, ip(ex), s);
                } else {
                    if (s == null) {
                        throw new Governance.Denied(401, "로그인이 필요합니다.", Map.of("login", true));
                    }
                    if (!method.equals("GET")) {
                        checkCsrf(ex, s);
                    }
                    if (gov.user(s.userId).mustChange) {
                        throw new Governance.Denied(403, "비밀번호를 먼저 바꿔 주세요.", Map.of("mustChange", true));
                    }
                    gov.touch(s);
                    body = govApi.handle(ex, s, method, seg, q);
                    if (body == null) {
                        body = console(ex, s, method, seg, q, path);
                    }
                }
                if (body == GovApi.SENT) {
                    return;
                }
            } catch (Governance.Denied e) {
                Map<String, Object> m = new LinkedHashMap<>(e.extra);
                m.put("error", e.getMessage());
                send(ex, e.status, "application/json", Json.write(m));
                return;
            } catch (Assistant.Rejected e) {
                send(ex, e.status, "application/json", Json.write(Map.of("error", e.getMessage())));
                return;
            } catch (Workspace.NotFound e) {
                send(ex, 404, "application/json", Json.write(Map.of("error", e.getMessage())));
                return;
            } catch (NumberFormatException e) {
                send(ex, 400, "application/json", Json.write(Map.of("error", "숫자 형식이 아닙니다")));
                return;
            } catch (Exception e) {
                e.printStackTrace();
                send(ex, 500, "application/json", Json.write(Map.of("error", "서버에서 처리하지 못했습니다: " + e)));
                return;
            }
            send(ex, 200, "application/json", Json.write(body));
        }
    }

    /** 기존 콘솔 API (인벤토리·코드·검증·AI 검토). 조회도 감사 기록에 남긴다. */
    private Object console(HttpExchange ex, Governance.Session s, String method, String[] seg, Map<String, String> q, String path)
            throws IOException, InterruptedException {
        if (seg[0].equals("javamap") && method.equals("POST")) {
            return javaMapApi(s, method, seg);
        }
        if (seg[0].equals("assist") && seg.length == 2 && method.equals("POST")) {
            assist(ex, s, seg[1]);
            return GovApi.SENT;
        }
        if (seg[0].equals("assist") && seg.length == 2 && method.equals("GET")) {
            return assistInfo(s, seg[1]);
        }
        if (seg[0].equals("assist") && seg.length == 3 && seg[2].equals("preview") && method.equals("GET")) {
            return preview(s, seg[1]);
        }
        if (method.equals("POST") && path.equals("/api/reload")) {
            ws.reload();
            return Map.of("ok", true);
        }
        if (method.equals("POST") && seg.length == 3 && seg[0].equals("programs") && seg[2].equals("download")) {
            Workspace.Source src = ws.source(seg[1]);
            if (src.java() == null) {
                throw new Workspace.NotFound("변환 Java가 없습니다: " + seg[1]);
            }
            gov.record(s, "JAVA_DOWNLOADED", seg[1], Map.of("file", src.javaFile(), "sha256", AuditLog.sha256(src.java())));
            return Map.of("ok", true);
        }
        if (!method.equals("GET")) {
            throw new Governance.Denied(405, "허용되지 않는 요청입니다");
        }
        if (seg[0].equals("javamap")) {
            return javaMapApi(s, method, seg);
        }
        if (seg.length == 1 && seg[0].equals("graph")) {
            return ws.graphView();
        }
        if (seg.length == 2 && seg[0].equals("graph") && seg[1].equals("export")) {
            exportGraph(ex, s, q.getOrDefault("format", "cypher"));
            return GovApi.SENT;
        }
        if (seg.length == 1 && seg[0].equals("nist")) {
            return ws.nist();
        }
        if (seg.length == 1 && seg[0].equals("overview")) {
            return ws.overview();
        }
        if (seg.length == 3 && seg[0].equals("programs") && seg[2].equals("capture")) {
            return ws.capture(seg[1], q.get("member"), q.get("step"), q.get("hlq"), q.get("codepage"));
        }
        if (seg.length == 3 && seg[0].equals("programs") && seg[2].equals("capture.zip")) {
            captureZip(ex, s, seg[1], q);
            return GovApi.SENT;
        }
        if (seg.length == 2 && seg[0].equals("programs")) {
            Map<String, Object> p = ws.program(seg[1]);
            gov.record(s, "SOURCE_VIEWED", seg[1], Map.of());
            return p;
        }
        if (seg.length == 1 && seg[0].equals("runs")) {
            return ws.runs();
        }
        if (seg.length == 3 && seg[0].equals("runs")) {
            Map<String, Object> r = ws.run(seg[1], seg[2]);
            gov.record(s, "RUN_VIEWED", seg[1] + "/" + seg[2], Map.of());
            return r;
        }
        if (seg.length == 4 && seg[0].equals("runs") && seg[3].equals("records")) {
            return ws.records(seg[1], seg[2], q.getOrDefault("file", ""), intParam(q, "from", 0),
                    intParam(q, "limit", 200), "true".equals(q.get("onlyDiff")));
        }
        throw new Workspace.NotFound("없는 API입니다: " + path);
    }

    // ---------------------------------------------------------------- Java 지도

    /** GET /api/javamap: 요약, POST /api/javamap/rebuild: 다시 만들기(전환 개발자만). 둘 다 감사 기록에 남긴다. */
    private Object javaMapApi(Governance.Session s, String method, String[] seg) throws IOException {
        JavaMap m = javaMap;
        if (method.equals("GET") && seg.length == 1) {
            if (m == null) {
                Map<String, Object> none = new LinkedHashMap<>();
                none.put("available", false);
                none.put("canRebuild", false);
                return none;
            }
            Map<String, Object> sum = m.summary();
            gov.record(s, "JAVAMAP_VIEWED", "java-map", Map.of("available", sum.get("available")));
            return sum;
        }
        if (method.equals("GET") && seg.length == 2 && seg[1].equals("status")) {
            return m == null ? Map.of("state", "idle") : m.status();
        }
        if (method.equals("POST") && seg.length == 2 && seg[1].equals("rebuild")) {
            Governance.User u = gov.user(s.userId);
            if (u.role != Governance.Role.dev) {
                throw gov.deny(s, "java-map", "지도 다시 만들기는 전환 개발자만 할 수 있습니다.");
            }
            if (m == null) {
                throw new Governance.Denied(409, "이 서버에는 Java 지도가 설정되지 않았습니다.");
            }
            String role = u.role.name();
            String ip = s.ip;
            String userId = s.userId;
            boolean started = m.start(userId, r -> {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("seconds", r.seconds());
                if (r.error() != null) {
                    d.put("error", r.error());
                }
                gov.audit.append(userId, role, ip, "JAVAMAP_REBUILT", "java-map", r.ok() ? "ok" : "fail", d);
            });
            if (!started) {
                throw new Governance.Denied(409, "지도를 이미 만드는 중입니다. 끝난 뒤 다시 시도해 주세요.", Map.of("rebuild", m.status()));
            }
            gov.record(s, "JAVAMAP_REBUILD_REQUESTED", "java-map", Map.of());
            return m.status();
        }
        throw new Workspace.NotFound("없는 API입니다: /api/" + String.join("/", seg));
    }

    /** /javamap/ 정적 파일: 로그인한 사용자만. */
    private void javaMapFile(HttpExchange ex) throws IOException {
        try (ex) {
            JavaMap m = javaMap;
            Governance.Session s = gov.session(cookie(ex, "c2j_sid"));
            if (!ex.getRequestMethod().equals("GET")) {
                send(ex, 405, "text/plain; charset=utf-8", "405");
                return;
            }
            if (s == null || gov.user(s.userId).mustChange) {
                send(ex, 401, "text/plain; charset=utf-8", "로그인이 필요합니다.");
                return;
            }
            if (m == null) {
                send(ex, 404, "text/plain; charset=utf-8", "not found");
                return;
            }
            String rel = URLDecoder.decode(ex.getRequestURI().getRawPath().substring("/javamap/".length()), StandardCharsets.UTF_8);
            m.serve(ex, rel);
        }
    }

    /** Neo4j 내보내기: cypher(붙여 넣어 실행) 또는 zip(LOAD CSV 용 CSV 2개와 스크립트). 감사 기록에 남긴다. */
    /** 운영 데이터 수집 폴더(zip): 실행 전·뒤 JCL, FTP 명령, 수집 목록, 레코드 배치. 내려받기는 감사 기록에 남긴다. */
    @SuppressWarnings("unchecked")
    private void captureZip(HttpExchange ex, Governance.Session s, String id, Map<String, String> q) throws IOException {
        Map<String, Object> c = ws.capture(id, q.get("member"), q.get("step"), q.get("hlq"), q.get("codepage"));
        Map<String, String> files = (Map<String, String>) c.get("files");
        if (files == null) {
            throw new Workspace.NotFound("이 프로그램을 실행하는 Job JCL 이 없습니다: " + id);
        }
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(bo)) {
            for (Map.Entry<String, String> f : files.entrySet()) {
                z.putNextEntry(new java.util.zip.ZipEntry(f.getKey()));
                z.write(f.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        byte[] body = bo.toByteArray();
        String name = "paritas-capture-" + id + "-" + c.get("job") + "-" + c.get("step") + ".zip";
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("member", c.get("member"));
        d.put("step", c.get("step"));
        d.put("hlq", c.get("hlq"));
        d.put("datasets", ((List<?>) c.get("dds")).size());
        d.put("sha256", AuditLog.sha256(body));
        gov.record(s, "CAPTURE_JCL_DOWNLOADED", id, d);
        ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + name + "\"");
        send(ex, 200, "application/zip", body);
    }

    private void exportGraph(HttpExchange ex, Governance.Session s, String format) throws IOException {
        c2j.conv.DepGraph g = ws.graph();
        byte[] body;
        String name;
        String type;
        if (format.equals("zip")) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(bo)) {
                Map<String, String> files = new LinkedHashMap<>();
                files.put("nodes.csv", g.nodesCsv());
                files.put("relationships.csv", g.edgesCsv());
                files.put("load-csv.cypher", c2j.conv.DepGraph.loadCsvCypher());
                files.put("graph.cypher", g.cypher());
                for (Map.Entry<String, String> f : files.entrySet()) {
                    z.putNextEntry(new java.util.zip.ZipEntry(f.getKey()));
                    z.write(f.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    z.closeEntry();
                }
            }
            body = bo.toByteArray();
            name = "paritas-graph-csv.zip";
            type = "application/zip";
        } else if (format.equals("cypher")) {
            body = g.cypher().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            name = "paritas-graph.cypher";
            type = "text/plain; charset=utf-8";
        } else {
            throw new Workspace.NotFound("없는 내보내기 형식입니다: " + format);
        }
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("format", format);
        d.put("nodes", g.nodes().size());
        d.put("edges", g.edges().size());
        d.put("sha256", AuditLog.sha256(body));
        gov.record(s, "GRAPH_EXPORTED", name, d);
        ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + name + "\"");
        send(ex, 200, type, body);
    }

    // ---------------------------------------------------------------- AI 검토 (외부 전송 정책)

    private boolean mayRequestAi(Governance.Session s) {
        Governance.Role r = gov.user(s.userId).role;
        return r == Governance.Role.dev || r == Governance.Role.qa;
    }

    private Map<String, Object> assistInfo(Governance.Session s, String id) throws IOException {
        Map<String, Object> info = new LinkedHashMap<>(assistant.info(id));
        Map<String, Object> p = gov.policy();
        Map<String, Object> pol = new LinkedHashMap<>();
        pol.put("mode", p.get("mode"));
        pol.put("host", "gateway".equals(p.get("mode")) ? URI.create((String) p.get("url")).getHost() : null);
        pol.put("models", p.get("models"));
        pol.put("daily", p.get("daily"));
        pol.put("today", p.get("today"));
        pol.put("changedAt", p.get("changedAt"));
        pol.put("changedByName", p.get("changedBy") instanceof String by ? gov.nameOf(by) : null);
        info.put("policy", pol);
        info.put("canRequest", mayRequestAi(s));
        return info;
    }

    /** 전송 전 확인용: 정책·권한 확인 후 보낼 파일과 내용 해시. */
    private Map<String, Object> preview(Governance.Session s, String id) throws IOException {
        Map<String, Object> p = checkAi(s, id);
        Map<String, Object> out = new LinkedHashMap<>(assistant.payload(id));
        out.put("url", p.get("url"));
        out.put("models", p.get("models"));
        out.put("today", p.get("today"));
        out.put("daily", p.get("daily"));
        return out;
    }

    private Map<String, Object> checkAi(Governance.Session s, String id) throws IOException {
        if (!mayRequestAi(s)) {
            throw gov.deny(s, id, "AI 검토 요청은 전환 개발자와 검토자만 할 수 있습니다.");
        }
        ws.source(id);
        Map<String, Object> p = gov.policy();
        if (!"gateway".equals(p.get("mode"))) {
            gov.audit.append(s.userId, gov.user(s.userId).role.name(), s.ip, "AI_BLOCKED", id, "denied", Map.of("reason", "외부 전송 정책: 차단"));
            throw new Governance.Denied(403, "AI 외부 전송이 꺼져 있습니다. 필요하면 보안관리자에게 허용을 요청하세요.");
        }
        if (!assistant.available()) {
            throw new Assistant.Rejected(503, gov.ai.unavailableReason());
        }
        return p;
    }

    /** AI 검토: 요청 본문 {"model":..., "sha256": 미리보기에서 받은 값}, 응답은 줄마다 JSON 하나(application/x-ndjson). */
    @SuppressWarnings("unchecked")
    private void assist(HttpExchange ex, Governance.Session s, String id) throws IOException, InterruptedException {
        Map<String, Object> req = readJson(ex);
        String model = Governance.str(req, "model");
        Map<String, Object> p = checkAi(s, id);
        if (!((List<String>) p.get("models")).contains(model)) {
            throw new Governance.Denied(400, "정책에서 허용하지 않은 모델입니다: " + model);
        }
        if (((Number) p.get("today")).longValue() >= ((Number) p.get("daily")).longValue()) {
            throw new Governance.Denied(429, "오늘 전송 한도(" + p.get("daily") + "건)를 모두 썼습니다. 보안관리자에게 한도 조정을 요청하세요.");
        }
        Assistant.Prepared pay = assistant.prepare(id);
        if (!pay.sha256().equals(Governance.str(req, "sha256"))) {
            throw new Governance.Denied(409, "확인한 뒤로 보낼 내용이 바뀌었습니다. 다시 확인해 주세요.");
        }
        String url = (String) p.get("url");
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("model", model);
        d.put("host", URI.create(url).getHost());
        d.put("bytes", pay.bytes());
        d.put("files", (long) pay.files().size());
        d.put("sha256", pay.sha256());
        gov.record(s, "AI_SENT", id, d);
        LlmClient client = assistant.client().withBaseUrl(url);
        ex.getResponseHeaders().set("Content-Type", "application/x-ndjson; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.sendResponseHeaders(200, 0);
        OutputStream os = ex.getResponseBody();
        try {
            assistant.run(pay, model, ev -> {
                if ("error".equals(ev.get("type"))) {
                    failed(s, id, d, ev);
                }
                try {
                    os.write((Json.write(ev) + "\n").getBytes(StandardCharsets.UTF_8));
                    os.flush();
                } catch (IOException e) {
                    throw LlmClient.closed(e);
                }
            }, client);
        } catch (Assistant.Rejected e) {
            Map<String, Object> ev = Map.of("type", "error", "message", e.getMessage(), "reason", "rejected", "transmitted", false);
            failed(s, id, d, ev);
            os.write((Json.write(ev) + "\n").getBytes(StandardCharsets.UTF_8));
        }
        try {
            os.close();
        } catch (IOException ignored) {
            // 화면이 먼저 닫혔다
        }
    }

    /** AI_SENT 뒤에 검토가 실패하면 원인을 남긴다. transmitted=false 면 본문이 이 PC 밖으로 나가지 않았고 하루 한도에서 빠진다. */
    private void failed(Governance.Session s, String id, Map<String, Object> sent, Map<String, Object> ev) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("host", sent.get("host"));
        d.put("model", sent.get("model"));
        d.put("sha256", sent.get("sha256"));
        d.put("reason", ev.get("reason"));
        d.put("transmitted", ev.get("transmitted"));
        d.put("message", ev.get("message"));
        gov.audit.append(s.userId, gov.user(s.userId).role.name(), s.ip, "AI_FAILED", id, "fail", d);
    }

    static int intParam(Map<String, String> q, String k, int def) {
        String v = q.get(k);
        return v == null || v.isEmpty() ? def : Integer.parseInt(v);
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> m = new HashMap<>();
        if (raw == null) {
            return m;
        }
        for (String kv : raw.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) {
                m.put(URLDecoder.decode(kv.substring(0, i), StandardCharsets.UTF_8),
                        URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
            }
        }
        return m;
    }

    // ---------------------------------------------------------------- 정적 파일

    private static final Map<String, String> TYPES = Map.of(
            "html", "text/html; charset=utf-8", "css", "text/css; charset=utf-8",
            "js", "text/javascript; charset=utf-8", "svg", "image/svg+xml", "ico", "image/x-icon", "png", "image/png");

    private void staticFile(HttpExchange ex) throws IOException {
        try (ex) {
            if (!ex.getRequestMethod().equals("GET")) {
                send(ex, 405, "text/plain; charset=utf-8", "405");
                return;
            }
            String p = ex.getRequestURI().getPath();
            if (p.equals("/") || !p.contains(".")) {
                p = "/index.html"; // 화면 경로(#/...)는 모두 한 페이지에서 처리
            }
            Path f = web.resolve(p.substring(1)).normalize();
            if (!f.startsWith(web) || !Files.isRegularFile(f)) {
                send(ex, 404, "text/plain; charset=utf-8", "not found");
                return;
            }
            String name = f.getFileName().toString();
            String type = TYPES.getOrDefault(name.substring(name.lastIndexOf('.') + 1), "application/octet-stream");
            send(ex, 200, type, Files.readAllBytes(f));
        }
    }

    static void send(HttpExchange ex, int status, String type, String body) throws IOException {
        send(ex, status, type.contains("charset") ? type : type + "; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
    }

    static void send(HttpExchange ex, int status, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            try (OutputStream os = ex.getResponseBody()) {
                os.write(body);
            }
        }
    }
}
