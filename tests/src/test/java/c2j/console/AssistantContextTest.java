package c2j.console;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * AI 검토 요청에 런타임 규칙 문서와 프로그램별 검증 기록 요약이 함께 가는지.
 * 프로젝트 루트를 임시 폴더로 흉내 내고(규칙 문서·데이터셋 설명·검증 기록), 가짜 Claude 엔드포인트로 실제 전송 본문을 받는다.
 */
class AssistantContextTest {
    static final Path CD = Path.of("vendor/carddemo/app");
    /** 입력 데이터 안에만 있는 문자열. 요청 본문에 나오면 데이터가 샌 것이다. */
    static final String SECRET = "ROW-CONTENT-7f3a";

    @TempDir
    static Path tmp;
    static Path root;
    static Path runs;
    static Workspace ws;
    static HttpServer fake;
    static ClaudeClient client;
    static final List<Map<String, Object>> bodies = new CopyOnWriteArrayList<>();

    @BeforeAll
    @SuppressWarnings("unchecked")
    static void start() throws Exception {
        root = tmp.resolve("project");
        Files.createDirectories(root.resolve("docs"));
        Files.copy(Path.of(Assistant.RULES_FILE), root.resolve(Assistant.RULES_FILE));
        Files.createDirectories(root.resolve("test-data"));
        Files.copy(Path.of(Assistant.DATASETS_FILE), root.resolve(Assistant.DATASETS_FILE));
        runs = root.resolve("out/verify");
        ws = new Workspace("CardDemo 배치", List.of(CD.resolve("cbl/CBEXPORT.cbl"), CD.resolve("cbl/CBTRN01C.cbl")),
                List.of(CD.resolve("cpy")), runs);
        String java = ws.source("CBTRN01C").java();
        run("CBTRN01C", "edge", "test-data/edge-trn", java, true, null);
        run("CBTRN01C", "missing-custfile", "test-data/trn-one", java + "// 예전 변환본\n", true, "CUSTFILE");

        fake = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        fake.createContext("/v1/messages", ex -> {
            bodies.add((Map<String, Object>) Json.parse(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            ex.getResponseHeaders().set("content-type", "text/event-stream");
            ex.sendResponseHeaders(200, 0);
            try (OutputStream os = ex.getResponseBody()) {
                os.write((AssistantTest.sse("message_start", Map.of("type", "message_start", "message",
                        Map.of("id", "msg_1", "model", "claude-sonnet-5-5", "usage", Map.of("input_tokens", 10, "output_tokens", 1))))
                        + AssistantTest.sse("content_block_delta", Map.of("type", "content_block_delta", "index", 0,
                        "delta", Map.of("type", "text_delta", "text", "## 요약\n- 검토")))
                        + AssistantTest.sse("message_delta", Map.of("type", "message_delta", "delta", Map.of("stop_reason", "end_turn"),
                        "usage", Map.of("output_tokens", 3)))
                        + AssistantTest.sse("message_stop", Map.of("type", "message_stop"))).getBytes(StandardCharsets.UTF_8));
            }
        });
        fake.start();
        client = new ClaudeClient("http://127.0.0.1:" + fake.getAddress().getPort(), "sk-ant-test-0000", HttpClient.newHttpClient());
    }

    @AfterAll
    static void stop() {
        fake.stop(0);
    }

    @BeforeEach
    void reset() {
        bodies.clear();
    }

    /** scripts/verify.sh 가 남기는 것과 같은 모양의 검증 기록 하나. */
    static void run(String program, String dataset, String inputDir, String java, boolean same, String missing) throws IOException {
        Path d = runs.resolve(program).resolve(dataset);
        Files.createDirectories(d.resolve("input"));
        Files.createDirectories(d.resolve("cobol"));
        Files.createDirectories(d.resolve("java/src/carddemo/batch"));
        Files.writeString(d.resolve("report.json"), Json.write(Map.of("name", program + "/" + dataset, "generatedAt", "2026-12-06T00:00:00Z",
                "allSame", same, "artifacts", List.of(
                        Map.of("file", "SYSOUT.txt", "records", 1703L, "javaRecords", 1703L, "same", same, "diffRecord", same ? -1L : 12L),
                        Map.of("file", "rc.txt", "records", 1L, "javaRecords", 1L, "same", true, "diffRecord", -1L)))));
        Files.writeString(d.resolve("files.tsv"), "XREF-FILE\tXREFFILE\tINDEXED\tRANDOM\t50\t0:16\t-\tINPUT\tNOUSING\n"
                + "DALYTRAN-FILE\tDALYTRAN\tSEQUENTIAL\tSEQUENTIAL\t350\t-\t-\tINPUT\tNOUSING\n");
        Files.writeString(d.resolve("input-dir.txt"), inputDir + "\n");
        Files.writeString(d.resolve("input/DALYTRAN.txt"), SECRET + " 홍길동 -123.45\n");
        Files.writeString(d.resolve("cobol/rc.txt"), missing != null ? "16\n" : "0\n");
        if (missing != null) {
            Files.writeString(d.resolve("missing.txt"), missing + "\n");
        }
        Files.writeString(d.resolve("java/src/carddemo/batch/Cbtrn01c.java"), java);
    }

    Assistant assistant() {
        return new Assistant(ws, client, tmp.resolve("assist"), root);
    }

    // ---------------------------------------------------------------- 단위: 보낼 내용

    @Test
    @SuppressWarnings("unchecked")
    void reviewRequestCarriesRulesThenVerificationThenSources() throws Exception {
        Assistant.Prepared p = assistant().prepare("CBTRN01C");
        String u = p.user();
        int rules = u.indexOf("<runtime_rules file=\"docs/runtime-rules.md\">");
        int ver = u.indexOf("<verification program=\"CBTRN01C\">");
        int cobol = u.indexOf("<cobol file=");
        assertTrue(rules == 0 && rules < ver && ver < cobol, "long reference material first, task last");
        assertTrue(u.contains("RT-17") && u.contains("RT-27"), "the whole rules document is sent");
        assertTrue(u.indexOf("## 이미 확인된 영역") > u.indexOf("<java file="), "instructions stay at the end");

        String v = u.substring(ver, u.indexOf("</verification>"));
        assertTrue(v.contains("### 데이터셋 edge"), v);
        assertTrue(v.contains("test-data/edge-trn — harness/make_trn_edge.py"), "dataset note from test-data/datasets.tsv");
        assertTrue(v.contains("SYSOUT.txt: 1703레코드, 일치"), v);
        assertTrue(v.contains("반환 코드 0"), v);
        assertTrue(v.contains("파일 XREF-FILE (DD XREFFILE): INDEXED, ACCESS RANDOM, 레코드 50B, 주 키 0:16, OPEN INPUT"), v);
        assertTrue(v.contains("입력 파일: DALYTRAN.txt "), v);
        assertTrue(v.contains("### 데이터셋 missing-custfile"), v);
        assertTrue(v.contains("실행 전에 지운 파일(DD): CUSTFILE") && v.contains("반환 코드 16"), v);
        // 데이터셋은 이름 순 (edge → missing-custfile)
        String edge = v.substring(v.indexOf("### 데이터셋 edge"), v.indexOf("### 데이터셋 missing-custfile"));
        assertTrue(edge.contains("실행한 Java: 지금 변환본과 같음"), edge);
        String miss = v.substring(v.indexOf("### 데이터셋 missing-custfile"));
        assertTrue(miss.contains("지금 변환본과 다름"), "a run of an older conversion is marked as such");
        assertFalse(u.contains(SECRET) || u.contains("홍길동"), "input data contents are never sent");

        List<Map<String, Object>> files = p.files();
        assertEquals("docs/runtime-rules.md", files.get(0).get("name"));
        assertEquals("rules", files.get(0).get("kind"));
        assertEquals((long) Files.readString(root.resolve(Assistant.RULES_FILE)).replace("\r", "").getBytes(StandardCharsets.UTF_8).length,
                files.get(0).get("bytes"));
        assertEquals("검증 기록 요약 (CBTRN01C, 2건)", files.get(1).get("name"));
        assertEquals("verification", files.get(1).get("kind"));
        assertEquals("CBTRN01C.cbl", files.get(2).get("name"));
        assertEquals(AuditLog.sha256(Assistant.SYSTEM + "\0" + u), p.sha256(), "the hash covers exactly what is sent");
        Map<String, Object> pay = assistant().payload("CBTRN01C");
        assertEquals(p.sha256(), pay.get("sha256"));
        assertEquals(p.files(), pay.get("files"));
    }

    @Test
    void systemPromptTellsHowToUseRulesAndRecords() {
        assertTrue(Assistant.SYSTEM.contains("<runtime_rules>") && Assistant.SYSTEM.contains("<verification>"));
        assertTrue(Assistant.SYSTEM.contains("규칙에 적힌 동작은 \"확인 필요\"로 남기지 않습니다"));
    }

    @Test
    void programWithoutRunsSaysSoAndBlockedProgramsGetNoRecord() throws Exception {
        Workspace bare = new Workspace("x", List.of(CD.resolve("cbl/CBTRN01C.cbl"), CD.resolve("cbl/CBEXPORT.cbl")),
                List.of(CD.resolve("cpy")), tmp.resolve("no-runs"));
        Assistant a = new Assistant(bare, client, tmp.resolve("assist-bare"), root);
        String u = a.prepare("CBTRN01C").user();
        assertTrue(u.contains("이 프로그램은 아직 원본과 실행 비교를 하지 않았습니다."), u.substring(0, 300));
        assertEquals("검증 기록 요약 (CBTRN01C, 0건)", a.prepare("CBTRN01C").files().get(1).get("name"));

        Assistant.Prepared blocked = a.prepare("CBEXPORT");
        assertTrue(blocked.user().startsWith("<runtime_rules"), "rules help explain blockers too");
        assertFalse(blocked.user().contains("<verification"));
        assertEquals(List.of("rules", "cobol"), blocked.files().stream().map(f -> f.get("kind")).distinct().limit(2).toList());
    }

    @Test
    void withoutAProjectRootOnlySourcesAreSent() throws Exception {
        Assistant a = new Assistant(ws, client, tmp.resolve("assist-noroot"));
        Assistant.Prepared p = a.prepare("CBTRN01C");
        assertFalse(p.user().contains("<runtime_rules"));
        assertTrue(p.user().contains("<verification program=\"CBTRN01C\">"), "records come from the workspace");
        assertFalse(p.user().contains("make_trn_edge.py"), "no dataset notes without the project root");
    }

    @Test
    void hashChangesWhenTheRulesDocumentChanges() throws Exception {
        Path r2 = tmp.resolve("project2");
        Files.createDirectories(r2.resolve("docs"));
        Files.createDirectories(r2.resolve("test-data"));
        Files.copy(root.resolve(Assistant.RULES_FILE), r2.resolve(Assistant.RULES_FILE));
        Files.copy(root.resolve(Assistant.DATASETS_FILE), r2.resolve(Assistant.DATASETS_FILE));
        Assistant a = new Assistant(ws, client, tmp.resolve("assist2"), r2);
        String before = a.prepare("CBTRN01C").sha256();
        Files.writeString(r2.resolve(Assistant.RULES_FILE), "\n- **RT-99 추가 규칙.**\n", java.nio.file.StandardOpenOption.APPEND);
        String afterRules = a.prepare("CBTRN01C").sha256();
        assertNotEquals(before, afterRules);
        assertTrue(a.prepare("CBTRN01C").user().contains("RT-99"));
    }

    /** 규칙 문서가 근거로 든 테스트 이름이 실제로 있는지. 이름이 바뀌면 문서도 고쳐야 한다. */
    @Test
    void rulesDocumentCitesTestsThatExist() throws Exception {
        String doc = Files.readString(Path.of(Assistant.RULES_FILE));
        StringBuilder tests = new StringBuilder();
        try (Stream<Path> st = Files.walk(Path.of("tests/src/test/java"))) {
            for (Path f : st.filter(x -> x.toString().endsWith(".java")).toList()) {
                tests.append(Files.readString(f));
            }
        }
        Matcher m = Pattern.compile("`([A-Za-z][A-Za-z0-9]+)`").matcher(doc);
        TreeSet<String> cited = new TreeSet<>();
        while (m.find()) {
            String t = m.group(1);
            // 테스트 클래스(…Test)와 메서드(긴 camelCase). 날짜 형식 문자열(yyyyMMdd…)은 제외
            if (t.endsWith("Test") || (Character.isLowerCase(t.charAt(0)) && t.length() > 12 && !t.equals(t.toLowerCase()) && !t.startsWith("yyyy"))) {
                cited.add(t);
            }
        }
        assertTrue(cited.size() >= 15, "the document cites its tests: " + cited);
        List<String> missing = new ArrayList<>();
        for (String t : cited) {
            boolean found = t.endsWith("Test") ? tests.indexOf("class " + t) >= 0 : tests.indexOf("void " + t + "(") >= 0;
            if (!found) {
                missing.add(t);
            }
        }
        assertEquals(List.of(), missing);
        Matcher ids = Pattern.compile("\\*\\*RT-(\\d\\d) ").matcher(doc);
        int expect = 1;
        while (ids.find()) {
            assertEquals(expect++, Integer.parseInt(ids.group(1)), "rule ids are sequential");
        }
        assertTrue(expect > 30);
    }

    // ---------------------------------------------------------------- 통합: 콘솔 API → 게이트웨이(가짜) 전송 본문

    @Test
    @SuppressWarnings("unchecked")
    void consoleSendsWhatThePreviewShowedAndRefusesAfterTheRecordsChange() throws Exception {
        Governance gov = GovKit.gov(tmp.resolve("gov"), java.time.Clock.systemUTC(), "{\"mode\":\"gateway\",\"url\":\"http://127.0.0.1:"
                + fake.getAddress().getPort() + "\",\"models\":[\"claude-sonnet-5-5\"],\"daily\":50}");
        Path project3 = tmp.resolve("project3");
        Path runs3 = project3.resolve("out/verify");
        copyTree(root, project3);
        Workspace ws3 = new Workspace("CardDemo 배치", List.of(CD.resolve("cbl/CBTRN01C.cbl")), List.of(CD.resolve("cpy")), runs3);
        Server server = GovKit.server(ws3, new Assistant(ws3, client, tmp.resolve("assist3"), project3), gov);
        try {
            GovKit.User dev = GovKit.login(server.port(), "dy.kim");
            Map<String, Object> pv = dev.json("/api/assist/CBTRN01C/preview");
            List<Map<String, Object>> files = (List<Map<String, Object>>) pv.get("files");
            assertEquals(List.of("docs/runtime-rules.md", "검증 기록 요약 (CBTRN01C, 2건)", "CBTRN01C.cbl"),
                    files.stream().limit(3).map(f -> f.get("name")).toList());
            String sha = (String) pv.get("sha256");

            HttpResponse<String> r = dev.post("/api/assist/CBTRN01C", Map.of("model", "claude-sonnet-5-5", "sha256", sha));
            assertEquals(200, r.statusCode(), r.body());
            assertTrue(r.body().contains("\"type\":\"done\""), r.body());
            assertEquals(1, bodies.size());
            Map<String, Object> msg = (Map<String, Object>) ((List<Object>) bodies.get(0).get("messages")).get(0);
            String sent = (String) msg.get("content");
            assertEquals(sha, AuditLog.sha256(bodies.get(0).get("system") + "\0" + sent), "the gateway receives exactly the previewed content");
            assertTrue(sent.startsWith("<runtime_rules file=\"docs/runtime-rules.md\">"));
            assertTrue(sent.contains("### 데이터셋 edge") && sent.contains("### 데이터셋 missing-custfile"));
            assertFalse(sent.contains(SECRET));

            Map<String, Object> saved = (Map<String, Object>) Json.parse(Files.readString(tmp.resolve("assist3/CBTRN01C/review.json")));
            assertEquals(sha, saved.get("requestSha256"));
            assertEquals("docs/runtime-rules.md", ((List<Object>) saved.get("sentFiles")).get(0));
            Map<String, Object> audit = gov.audit.all().stream().filter(x -> "AI_SENT".equals(x.get("action"))).reduce((a, b) -> b).orElseThrow();
            assertEquals((long) files.size(), ((Map<String, Object>) audit.get("detail")).get("files"));

            // 확인한 뒤 새 검증 기록이 생기면 보낼 내용이 달라지므로 다시 확인해야 한다
            Path d = runs3.resolve("CBTRN01C/trn-bytes");
            copyTree(runs3.resolve("CBTRN01C/edge"), d);
            Files.writeString(d.resolve("input-dir.txt"), "test-data/trn-bytes\n");
            HttpResponse<String> stale = dev.post("/api/assist/CBTRN01C", Map.of("model", "claude-sonnet-5-5", "sha256", sha));
            assertEquals(409, stale.statusCode(), stale.body());
            assertEquals(1, bodies.size(), "nothing was sent");
            Map<String, Object> pv2 = dev.json("/api/assist/CBTRN01C/preview");
            assertNotEquals(sha, pv2.get("sha256"));
            assertEquals("검증 기록 요약 (CBTRN01C, 3건)", ((List<Map<String, Object>>) pv2.get("files")).get(1).get("name"));
        } finally {
            server.stop();
        }
    }

    static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> st = Files.walk(from)) {
            for (Path p : st.toList()) {
                Path t = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(t);
                } else {
                    Files.copy(p, t);
                }
            }
        }
    }
}
