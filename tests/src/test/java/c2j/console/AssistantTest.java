package c2j.console;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Claude 연동 테스트. 실제 API 대신 같은 SSE 형식으로 답하는 로컬 가짜 엔드포인트를 띄워
 * 요청 헤더·본문, 스트림 해석, 오류·재시도, 콘솔 API(/api/assist)의 스트림·저장까지 확인한다.
 */
class AssistantTest {
    static final Path CD = Path.of("vendor/carddemo/app");
    static final String KEY = "sk-ant-test-0000";

    static HttpServer fake;
    static final List<Map<String, Object>> bodies = new CopyOnWriteArrayList<>();
    static final List<Map<String, String>> headers = new CopyOnWriteArrayList<>();
    /** 다음 응답들의 상태 코드(비면 200 스트림). */
    static final List<Integer> plan = new CopyOnWriteArrayList<>();
    static volatile String reply = "## 요약\n- COBOL 172행 PERFORM 이 Java 287행으로 옮겨졌습니다.";
    static volatile String stopReason = "end_turn";
    static final AtomicInteger calls = new AtomicInteger();

    @TempDir
    static Path tmp;
    static Workspace ws;
    static Server server;
    static ClaudeClient client;
    static GovKit.User dev;
    static Governance gov;
    static final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    @SuppressWarnings("unchecked")
    static void start() throws Exception {
        fake = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        fake.createContext("/v1/messages", ex -> {
            calls.incrementAndGet();
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodies.add((Map<String, Object>) Json.parse(body));
            headers.add(Map.of(
                    "key", String.valueOf(ex.getRequestHeaders().getFirst("x-api-key")),
                    "version", String.valueOf(ex.getRequestHeaders().getFirst("anthropic-version")),
                    "beta", String.valueOf(ex.getRequestHeaders().getFirst("anthropic-beta"))));
            int sc = plan.isEmpty() ? 200 : plan.remove(0);
            if (sc != 200) {
                String type = switch (sc) {
                    case 401 -> "authentication_error";
                    case 529 -> "overloaded_error";
                    default -> "api_error";
                };
                byte[] b = ("{\"type\":\"error\",\"error\":{\"type\":\"" + type + "\",\"message\":\"x\"}}").getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().set("retry-after", "0");
                ex.sendResponseHeaders(sc, b.length);
                ex.getResponseBody().write(b);
                ex.close();
                return;
            }
            ex.getResponseHeaders().set("content-type", "text/event-stream");
            ex.sendResponseHeaders(200, 0);
            try (OutputStream os = ex.getResponseBody()) {
                StringBuilder sb = new StringBuilder();
                sb.append(sse("message_start", Map.of("type", "message_start", "message",
                        Map.of("id", "msg_1", "model", bodies.get(bodies.size() - 1).get("model"),
                                "usage", Map.of("input_tokens", 1200, "cache_read_input_tokens", 300, "output_tokens", 1)))));
                sb.append(sse("content_block_start", Map.of("type", "content_block_start", "index", 0, "content_block", Map.of("type", "thinking", "thinking", ""))));
                sb.append(sse("content_block_delta", Map.of("type", "content_block_delta", "index", 0, "delta", Map.of("type", "thinking_delta", "thinking", ""))));
                sb.append(sse("ping", Map.of("type", "ping")));
                String r = reply;
                int half = r.length() / 2;
                for (String part : List.of(r.substring(0, half), r.substring(half))) {
                    sb.append(sse("content_block_delta", Map.of("type", "content_block_delta", "index", 1, "delta", Map.of("type", "text_delta", "text", part))));
                }
                Map<String, Object> delta = new java.util.LinkedHashMap<>();
                delta.put("stop_reason", stopReason);
                if (stopReason.equals("refusal")) {
                    delta.put("stop_details", Map.of("type", "refusal", "category", "cyber"));
                }
                sb.append(sse("message_delta", Map.of("type", "message_delta", "delta", delta, "usage", Map.of("output_tokens", 345))));
                sb.append(sse("message_stop", Map.of("type", "message_stop")));
                os.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }
        });
        fake.start();
        client = new ClaudeClient("http://127.0.0.1:" + fake.getAddress().getPort(), KEY, HttpClient.newHttpClient());
        List<Path> src = List.of(CD.resolve("cbl/CBEXPORT.cbl"), CD.resolve("cbl/CBTRN01C.cbl"));
        ws = new Workspace("CardDemo 배치", src, List.of(CD.resolve("cpy")), tmp.resolve("runs"));
        // 보안관리자가 게이트웨이를 허용해 둔 상태(가짜 엔드포인트를 게이트웨이로 쓴다)
        gov = GovKit.gov(tmp.resolve("gov"), java.time.Clock.systemUTC(), "{\"mode\":\"gateway\",\"url\":\"http://127.0.0.1:"
                + fake.getAddress().getPort() + "\",\"models\":[\"claude-opus-5-5\",\"claude-sonnet-5-5\"],\"daily\":50}");
        server = GovKit.server(ws, new Assistant(ws, client, tmp.resolve("assist")), gov);
        dev = GovKit.login(server.port(), "dy.kim");
    }

    @AfterAll
    static void stop() {
        server.stop();
        fake.stop(0);
    }

    @BeforeEach
    void reset() {
        plan.clear();
        bodies.clear();
        headers.clear();
        calls.set(0);
        stopReason = "end_turn";
    }

    static String sse(String event, Object data) {
        return "event: " + event + "\ndata: " + Json.write(data) + "\n\n";
    }

    // ---------------------------------------------------------------- 단위: ClaudeClient

    @Test
    @SuppressWarnings("unchecked")
    void sendsDocumentedHeadersAndBodyAndParsesStream() throws Exception {
        List<String> pieces = new ArrayList<>();
        ClaudeClient.Result r = client.stream(new ClaudeClient.Request("claude-opus-5-5", "SYS", "USER", 64000, "high"), pieces::add);
        assertEquals(reply, r.text());
        assertEquals(2, pieces.size(), "text deltas forwarded as they arrive");
        assertEquals("end_turn", r.stopReason());
        assertEquals("claude-opus-5-5", r.model());
        assertEquals(1500, r.inputTokens(), "input + cache read");
        assertEquals(300, r.cacheReadTokens());
        assertEquals(345, r.outputTokens());

        Map<String, String> h = headers.get(0);
        assertEquals(KEY, h.get("key"));
        assertEquals("2026-10-21", h.get("version"));
        assertEquals("server-side-fallback-2026-07-01", h.get("beta"));
        Map<String, Object> b = bodies.get(0);
        assertEquals("claude-opus-5-5", b.get("model"));
        assertEquals(Boolean.TRUE, b.get("stream"));
        assertEquals(64000L, b.get("max_tokens"));
        assertEquals(Map.of("type", "adaptive"), b.get("thinking"));
        assertEquals(Map.of("effort", "high"), b.get("output_config"));
        assertEquals("default", b.get("fallbacks"));
        assertEquals("SYS", b.get("system"));
        assertFalse(b.containsKey("temperature"), "sampling params are rejected on this API version");
        Map<String, Object> m = (Map<String, Object>) ((List<Object>) b.get("messages")).get(0);
        assertEquals("user", m.get("role"));
        assertEquals("USER", m.get("content"));
    }

    @Test
    void retriesOverloadedThenSucceeds() throws Exception {
        plan.addAll(List.of(529, 529));
        ClaudeClient.Result r = client.stream(new ClaudeClient.Request("claude-opus-5-5", "S", "U", 100, "high"), t -> { });
        assertEquals("end_turn", r.stopReason());
        assertEquals(3, calls.get());
    }

    @Test
    void authErrorIsNotRetriedAndHidesTheKey() {
        plan.add(401);
        ClaudeClient.ApiError e = assertThrows(ClaudeClient.ApiError.class,
                () -> client.stream(new ClaudeClient.Request("claude-opus-5-5", "S", "U", 100, "high"), t -> { }));
        assertEquals(401, e.status);
        assertEquals("authentication_error", e.type);
        assertTrue(e.getMessage().contains("ANTHROPIC_API_KEY"));
        assertFalse(e.getMessage().contains(KEY));
        assertEquals(1, calls.get());
    }

    @Test
    void streamWithoutStopReasonIsAnError() {
        String partial = "event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"model\":\"m\",\"usage\":{}}}\n\n"
                + "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"반쯤\"}}\n";
        ClaudeClient.ApiError e = assertThrows(ClaudeClient.ApiError.class, () -> ClaudeClient.parse(partial.lines(), t -> { }));
        assertTrue(e.getMessage().contains("끊겼"));
    }

    // ---------------------------------------------------------------- 단위: 프롬프트

    @Test
    void promptCarriesNumberedSourcesCopybooksAndTask() throws Exception {
        Workspace.Source conv = ws.source("CBTRN01C");
        String p = Assistant.prompt(conv);
        assertEquals("review", Assistant.task(conv));
        assertTrue(p.contains("  172| "), "COBOL lines are numbered like the screen");
        assertTrue(p.contains("<java file=\"" + conv.javaFile() + "\">"));
        assertTrue(p.contains("<copybook file=\"CVTRA06Y.cpy\">"), p.substring(0, 200));
        assertTrue(p.contains("## 동작이 달라질 수 있는 지점"));

        Workspace.Source blocked = ws.source("CBEXPORT");
        assertNull(blocked.java());
        assertEquals("blockers", Assistant.task(blocked));
        String bp = Assistant.prompt(blocked);
        assertTrue(bp.contains("<blockers>"));
        assertTrue(bp.contains("CBEXPORT.cbl:175"));
        assertFalse(bp.contains("<java"));
    }

    // ---------------------------------------------------------------- 통합: 콘솔 API

    @SuppressWarnings("unchecked")
    static Map<String, Object> getJson(String path) throws Exception {
        return dev.json(path);
    }

    static HttpResponse<String> post(String path, String body) throws Exception {
        return dev.post(path, body);
    }

    /** 화면과 같은 순서: 미리보기에서 내용 해시를 받고, 그 해시로 전송한다. */
    static HttpResponse<String> send(String id, String model) throws Exception {
        String sha = (String) dev.json("/api/assist/" + id + "/preview").get("sha256");
        return dev.post("/api/assist/" + id, Map.of("model", model, "sha256", sha));
    }

    @Test
    @SuppressWarnings("unchecked")
    void assistEndpointStreamsSavesAndReloads() throws Exception {
        Map<String, Object> info = getJson("/api/assist/CBTRN01C");
        assertEquals(Boolean.TRUE, info.get("available"));
        assertEquals("review", info.get("task"));
        List<Object> models = (List<Object>) info.get("models");
        assertEquals("claude-opus-5-5", ((Map<String, Object>) models.get(0)).get("id"));
        assertEquals(Boolean.TRUE, ((Map<String, Object>) models.get(0)).get("default"));

        HttpResponse<String> r = send("CBTRN01C", "claude-sonnet-5-5");
        assertEquals(200, r.statusCode(), r.body());
        assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("application/x-ndjson"));
        List<Map<String, Object>> evs = r.body().lines().map(l -> (Map<String, Object>) Json.parse(l)).toList();
        assertEquals("start", evs.get(0).get("type"));
        assertEquals("delta", evs.get(1).get("type"));
        Map<String, Object> done = evs.get(evs.size() - 1);
        assertEquals("done", done.get("type"), r.body());
        Map<String, Object> res = (Map<String, Object>) done.get("result");
        assertEquals(reply, res.get("text"));
        assertEquals("claude-sonnet-5-5", res.get("model"));
        assertEquals(345L, res.get("outputTokens"));
        assertFalse(r.body().contains(KEY));
        assertEquals("claude-sonnet-5-5", bodies.get(0).get("model"));
        assertTrue(String.valueOf(bodies.get(0).get("messages")).contains("CBTRN01C"));

        assertTrue(Files.isRegularFile(tmp.resolve("assist/CBTRN01C/review.json")));
        Map<String, Object> again = getJson("/api/assist/CBTRN01C");
        Map<String, Object> saved = (Map<String, Object>) again.get("saved");
        assertEquals(reply, saved.get("text"));
        assertEquals(Boolean.FALSE, saved.get("stale"));
        assertEquals(1, calls.get(), "reopening does not call the API again");
    }

    @Test
    @SuppressWarnings("unchecked")
    void refusalAndApiErrorsArriveAsStreamErrorsAndAreNotSaved() throws Exception {
        stopReason = "refusal";
        HttpResponse<String> r = send("CBEXPORT", "claude-opus-5-5");
        Map<String, Object> last = (Map<String, Object>) Json.parse(r.body().lines().reduce((a, b) -> b).orElseThrow());
        assertEquals("error", last.get("type"));
        assertTrue(String.valueOf(last.get("message")).contains("답하지 않았습니다"));
        assertFalse(Files.exists(tmp.resolve("assist/CBEXPORT/blockers.json")));

        stopReason = "end_turn";
        plan.add(401);
        r = send("CBEXPORT", "claude-opus-5-5");
        last = (Map<String, Object>) Json.parse(r.body().lines().reduce((a, b) -> b).orElseThrow());
        assertEquals("error", last.get("type"));
        assertTrue(String.valueOf(last.get("message")).contains("API 키"));
    }

    @Test
    void badRequestsAreRejectedBeforeCallingTheApi() throws Exception {
        String sha = (String) dev.json("/api/assist/CBTRN01C/preview").get("sha256");
        assertEquals(400, post("/api/assist/CBTRN01C", Json.write(Map.of("model", "gpt-x", "sha256", sha))).statusCode());
        assertEquals(400, post("/api/assist/CBTRN01C", "{oops").statusCode());
        assertEquals(404, post("/api/assist/NOPE", "{}").statusCode());
        HttpResponse<String> changed = post("/api/assist/CBTRN01C", Json.write(Map.of("model", "claude-opus-5-5", "sha256", "0".repeat(64))));
        assertEquals(409, changed.statusCode(), "content differs from what the user confirmed");
        assertEquals(403, dev.post("/api/assist/CBTRN01C", Map.of("model", "claude-opus-5-5", "sha256", sha), false).statusCode(), "no CSRF token");
        assertEquals(0, calls.get());
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendIsAuditedWithHostModelAndContentHash() throws Exception {
        Map<String, Object> pv = dev.json("/api/assist/CBTRN01C/preview");
        assertEquals(Boolean.TRUE, String.valueOf(pv.get("url")).startsWith("http://127.0.0.1:"));
        List<Map<String, Object>> files = (List<Map<String, Object>>) pv.get("files");
        assertTrue(files.stream().anyMatch(f -> "CBTRN01C.cbl".equals(f.get("name"))));
        assertTrue(files.stream().anyMatch(f -> String.valueOf(f.get("name")).endsWith(".java")));
        assertTrue(files.stream().noneMatch(f -> String.valueOf(f.get("name")).matches("(?i).*\\.(dat|txt|ps)$")), "no data files are sent");
        long before = (Long) pv.get("today");
        assertEquals(200, send("CBTRN01C", "claude-opus-5-5").statusCode());
        Map<String, Object> rec = gov.audit.all().stream().filter(r -> "AI_SENT".equals(r.get("action"))).reduce((a, b) -> b).orElseThrow();
        assertEquals("dy.kim", rec.get("actor"));
        assertEquals("CBTRN01C", rec.get("target"));
        Map<String, Object> d = (Map<String, Object>) rec.get("detail");
        assertEquals("127.0.0.1", d.get("host"));
        assertEquals("claude-opus-5-5", d.get("model"));
        assertEquals(pv.get("sha256"), d.get("sha256"));
        assertEquals((long) files.size(), d.get("files"));
        assertEquals(before + 1, dev.json("/api/assist/CBTRN01C").get("policy") instanceof Map<?, ?> p ? ((Number) p.get("today")).longValue() : -1);
    }

    /** 한글 주석이 있는 UTF-8 원본(로그인 샘플): 콘솔 API → 실제 요청 본문까지 한글이 그대로 간다. */
    @Test
    @SuppressWarnings("unchecked")
    void koreanCommentsReachTheRequestBodyAsWritten() throws Exception {
        Path app = Path.of("samples/signon");
        Workspace sw = new Workspace("업무 포털 인증", List.of(app.resolve("cbl/AUTHSVC.cbl")), List.of(app.resolve("cpy")), tmp.resolve("signon-runs"));
        Server ss = GovKit.server(sw, new Assistant(sw, client, tmp.resolve("signon-assist")), gov);
        try {
            GovKit.User u = GovKit.login(ss.port(), "dy.kim");
            String sha = (String) u.json("/api/assist/AUTHSVC/preview").get("sha256");
            HttpResponse<String> r = u.post("/api/assist/AUTHSVC", Map.of("model", "claude-opus-5-5", "sha256", sha));
            assertEquals(200, r.statusCode(), r.body());
            String sent = String.valueOf(((Map<String, Object>) ((List<Object>) bodies.get(0).get("messages")).get(0)).get("content"));
            assertTrue(sent.contains("사용자 인증 서비스 (호출형)"), "COBOL comment");
            assertTrue(sent.contains("AUTHCOMM: AUTHSVC 호출 영역"), "copybook comment");
            assertFalse(sent.contains(new String("사용자".getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1)), "no Latin-1 mojibake");
        } finally {
            ss.stop();
        }
    }

    @Test
    void approverMayNotSendSourcesOut() throws Exception {
        GovKit.User ap = GovKit.login(server.port(), "yj.choi");
        assertEquals(403, ap.get("/api/assist/CBTRN01C/preview").statusCode());
        assertEquals(Boolean.FALSE, ap.json("/api/assist/CBTRN01C").get("canRequest"));
        assertTrue(gov.audit.all().stream().anyMatch(r -> "DENIED".equals(r.get("action")) && "yj.choi".equals(r.get("actor"))));
        assertEquals(0, calls.get());
    }

    @Test
    @SuppressWarnings("unchecked")
    void withoutKeyTheConsoleExplainsInsteadOfCalling() throws Exception {
        Governance g2 = GovKit.gov(tmp.resolve("gov-nokey"), java.time.Clock.systemUTC(),
                "{\"mode\":\"gateway\",\"url\":\"https://llm-gw.corp.internal/anthropic\",\"models\":[\"claude-opus-5-5\"],\"daily\":5}");
        Server off = GovKit.server(ws, new Assistant(ws, null, null), g2);
        try {
            GovKit.User u = GovKit.login(off.port(), "dy.kim");
            Map<String, Object> info = u.json("/api/assist/CBTRN01C");
            assertEquals(Boolean.FALSE, info.get("available"));
            assertTrue(String.valueOf(info.get("unavailableReason")).contains("ANTHROPIC_API_KEY"));
            assertEquals(503, u.get("/api/assist/CBTRN01C/preview").statusCode());
            assertEquals(503, u.post("/api/assist/CBTRN01C", Map.of("model", "claude-opus-5-5", "sha256", "x")).statusCode());
        } finally {
            off.stop();
        }
        assertEquals(0, calls.get());
    }

    /** 연결 단계 실패는 원인별로 다른 문구를 보여 주고, 본문을 보내기 전 실패인지 구분한다. */
    @Test
    void connectFailuresAreClassifiedByCause() {
        java.net.ConnectException unresolved = new java.net.ConnectException();
        unresolved.initCause(new java.nio.channels.UnresolvedAddressException());
        Assistant.Failure f = Assistant.failure(new java.net.ConnectException() {{ initCause(unresolved); }}, "llm-gw.corp.internal");
        assertEquals("unknown_host", f.reason());
        assertFalse(f.transmitted());
        assertTrue(f.message().contains("llm-gw.corp.internal") && f.message().contains("찾을 수 없습니다"), f.message());

        java.net.ConnectException refused = new java.net.ConnectException();
        refused.initCause(new java.nio.channels.ClosedChannelException());
        f = Assistant.failure(refused, "127.0.0.1");
        assertEquals("connection_refused", f.reason());
        assertFalse(f.transmitted());
        assertTrue(f.message().contains("켜져 있는지"), f.message());

        f = Assistant.failure(new java.net.http.HttpConnectTimeoutException("HTTP connect timed out"), "gw");
        assertEquals("connect_timeout", f.reason());
        assertFalse(f.transmitted());

        f = Assistant.failure(new java.net.http.HttpTimeoutException("request timed out"), "gw");
        assertEquals("timeout", f.reason());
        assertTrue(f.transmitted());

        f = Assistant.failure(new java.io.IOException("stream reset"), "gw");
        assertEquals("connection_lost", f.reason());
        assertTrue(f.transmitted());
    }

    /**
     * 게이트웨이가 꺼져 있으면: 화면 스트림에 원인과 주소를 보여 주고, 감사 기록에 AI_FAILED(외부 전송 없음)를 남기며
     * 하루 전송 한도에서는 빠진다.
     */
    @Test
    @SuppressWarnings("unchecked")
    void gatewayThatIsDownIsExplainedAuditedAndNotCounted() throws Exception {
        int closed;
        try (java.net.ServerSocket ss = new java.net.ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closed = ss.getLocalPort();
        }
        Governance g3 = GovKit.gov(tmp.resolve("gov-down"), java.time.Clock.systemUTC(), "{\"mode\":\"gateway\",\"url\":\"http://127.0.0.1:"
                + closed + "/anthropic\",\"models\":[\"claude-sonnet-5-5\"],\"daily\":5}");
        Server down = GovKit.server(ws, new Assistant(ws, client, tmp.resolve("assist-down")), g3);
        try {
            GovKit.User u = GovKit.login(down.port(), "dy.kim");
            String sha = (String) u.json("/api/assist/CBTRN01C/preview").get("sha256");
            HttpResponse<String> r = u.post("/api/assist/CBTRN01C", Map.of("model", "claude-sonnet-5-5", "sha256", sha));
            assertEquals(200, r.statusCode());
            String last = r.body().strip().lines().reduce((a, b) -> b).orElseThrow();
            Map<String, Object> ev = (Map<String, Object>) Json.parse(last);
            assertEquals("error", ev.get("type"));
            assertEquals("connection_refused", ev.get("reason"));
            assertTrue(String.valueOf(ev.get("message")).contains("127.0.0.1"), String.valueOf(ev.get("message")));

            List<String> actions = g3.audit.all().stream().map(x -> (String) x.get("action")).filter(x -> x.startsWith("AI_")).toList();
            assertEquals(List.of("AI_SENT", "AI_FAILED"), actions);
            Map<String, Object> fail = g3.audit.all().get(g3.audit.size() - 1);
            assertEquals("fail", fail.get("result"));
            Map<String, Object> d = (Map<String, Object>) fail.get("detail");
            assertEquals(Boolean.FALSE, d.get("transmitted"));
            assertEquals("connection_refused", d.get("reason"));
            assertEquals(sha, d.get("sha256"));
            assertEquals(0L, ((Number) g3.policy().get("today")).longValue(), "nothing left this PC, so the daily limit is untouched");
            GovKit.User sec = GovKit.login(down.port(), "mh.jung");
            List<Map<String, Object>> log = (List<Map<String, Object>>) sec.json("/api/admin/ai-policy").get("log");
            assertEquals("AI_FAILED", log.get(0).get("action"), "the security admin sees the failure first");
        } finally {
            down.stop();
        }
        assertEquals(0, calls.get());
    }
}
