package c2j.console;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 콘솔에서 OpenAI 호환 AI 서버까지: 설정 파일 → 연결 시험 → 정책 허용 → 검토 전송 → 저장·감사 기록.
 * AI 서버는 같은 형식으로 답하는 대역이다. 실제 Ollama 연결은 scripts/ai-check.sh 로 확인한다.
 */
class AiConnectionServerTest {
    static final Path CD = Path.of("vendor/carddemo/app");
    static final String MODEL = "qwen3:4b";

    @TempDir
    Path tmp;
    HttpServer ai;
    Server console;
    Governance gov;
    final List<Map<String, Object>> bodies = new CopyOnWriteArrayList<>();
    volatile String answer = "## 요약\n- COBOL 172행을 확인했습니다.";
    volatile String finish = "stop";

    @SuppressWarnings("unchecked")
    void reply(HttpExchange ex) throws IOException {
        Map<String, Object> body = (Map<String, Object>) Json.parse(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        bodies.add(body);
        if (!MODEL.equals(body.get("model"))) {
            byte[] b = "{\"error\":{\"message\":\"model not found\",\"type\":\"not_found_error\"}}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(404, b.length);
            ex.getResponseBody().write(b);
            ex.close();
            return;
        }
        ex.getResponseHeaders().set("content-type", "text/event-stream");
        ex.sendResponseHeaders(200, 0);
        try (OutputStream os = ex.getResponseBody()) {
            for (Object o : List.of(
                    Map.of("model", MODEL, "choices", List.of(Map.of("index", 0, "delta", Map.of("content", answer)))),
                    Map.of("model", MODEL, "choices", List.of(Map.of("index", 0, "delta", Map.of(), "finish_reason", finish))),
                    Map.of("model", MODEL, "choices", List.of(), "usage", Map.of("prompt_tokens", 50, "completion_tokens", 7)))) {
                os.write(("data: " + Json.write(o) + "\n\n").getBytes(StandardCharsets.UTF_8));
            }
            os.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
        }
    }

    @BeforeEach
    void start() throws Exception {
        ai = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        ai.createContext("/v1/chat/completions", this::reply);
        ai.start();
        open("format=openai\nmodel.1=" + MODEL + " | Qwen3 4B | 사내\nmodel.2=missing-model\n");
    }

    void open(String aiServer) throws Exception {
        if (console != null) {
            console.stop();
        }
        Path dir = tmp.resolve("gov");
        GovKit.gov(dir, Clock.systemUTC(), null);
        Files.writeString(dir.resolve("governance.properties"),
                Files.readString(dir.resolve("governance.properties")).replace("ai.hosts=llm-gw.corp.internal", "ai.hosts=llm-gw.corp.internal,127.0.0.1"));
        Files.writeString(dir.resolve(AiServer.FILE), aiServer);
        gov = new Governance(dir, Clock.systemUTC(), true);
        Workspace ws = new Workspace("CardDemo 배치", List.of(CD.resolve("cbl/CBTRN01C.cbl")), List.of(CD.resolve("cpy")), tmp.resolve("runs"));
        console = GovKit.server(ws, new Assistant(ws, gov.ai.client(k -> null), tmp.resolve("assist"), null, gov.ai), gov);
    }

    @AfterEach
    void stop() {
        console.stop();
        ai.stop(0);
    }

    String url() {
        return "http://127.0.0.1:" + ai.getAddress().getPort();
    }

    Map<String, Object> lastAudit() {
        return gov.audit.all().get(gov.audit.size() - 1);
    }

    void allow(GovKit.User sec) throws Exception {
        sec.ok("/api/admin/ai-policy", Map.of("mode", "gateway", "url", url(), "models", List.of(MODEL), "daily", 10,
                "reason", "사내 AI 서버 사용", "password", GovKit.PW));
    }

    List<Map<String, Object>> review() throws Exception {
        GovKit.User dev = GovKit.login(console.port(), "dy.kim");
        Map<String, Object> pv = dev.json("/api/assist/CBTRN01C/preview");
        assertEquals(url(), pv.get("url"));
        HttpResponse<String> r = dev.post("/api/assist/CBTRN01C", Map.of("model", MODEL, "sha256", pv.get("sha256")));
        assertEquals(200, r.statusCode(), r.body());
        List<Map<String, Object>> out = new ArrayList<>();
        for (String line : r.body().split("\n")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) Json.parse(line);
            out.add(m);
        }
        return out;
    }

    @Test
    void testsTheConnectionThenReviewsThroughTheSameServer() throws Exception {
        GovKit.User sec = GovKit.login(console.port(), "mh.jung");
        assertTrue(String.valueOf(sec.json("/api/admin/ai-policy").get("catalog")).contains("Qwen3 4B"));

        Map<String, Object> t = sec.ok("/api/admin/ai-policy/test", Map.of("url", url()));
        assertEquals(true, t.get("ok"), t.toString());
        assertEquals(MODEL, t.get("answeredModel"));
        assertFalse(Json.write(bodies.get(0)).contains("PROGRAM-ID"), "the test sends no source");
        assertEquals("AI_TESTED", lastAudit().get("action"));
        assertEquals("block", gov.policy().get("mode"), "testing does not open the policy");
        assertEquals(0L, gov.sentToday(), "a test does not use the daily limit");

        allow(sec);
        List<Map<String, Object>> events = review();
        assertEquals("done", events.get(events.size() - 1).get("type"), events.toString());
        assertEquals(answer, ((Map<?, ?>) events.get(events.size() - 1).get("result")).get("text"));
        Map<String, Object> sent = bodies.get(1);
        assertTrue(Json.write(sent).contains("PROGRAM-ID"));
        assertEquals(8192L, ((Number) sent.get("max_tokens")).longValue());
        assertFalse(sent.containsKey("thinking") || sent.containsKey("fallbacks"));
        assertTrue(Files.readString(tmp.resolve("assist/CBTRN01C/review.json")).contains("Qwen3 4B"));
        assertEquals(1L, gov.sentToday());
    }

    @Test
    void anEmptyAnswerIsReportedAndNotSaved() throws Exception {
        allow(GovKit.login(console.port(), "mh.jung"));
        answer = " ";
        finish = "length";
        List<Map<String, Object>> events = review();
        Map<String, Object> last = events.get(events.size() - 1);
        assertEquals("error", last.get("type"));
        assertTrue(String.valueOf(last.get("message")).contains("max.tokens"), last.toString());
        assertFalse(Files.exists(tmp.resolve("assist/CBTRN01C/review.json")));
    }

    @Test
    void theTestFollowsTheSameLimitsAsThePolicy() throws Exception {
        GovKit.User sec = GovKit.login(console.port(), "mh.jung");
        String path = "/api/admin/ai-policy/test";
        assertEquals(400, sec.post(path, Map.of("url", "https://api.anthropic.com")).statusCode(), "unregistered host");
        assertEquals(400, sec.post(path, Map.of("url", "http://llm-gw.corp.internal")).statusCode(), "plain http to another host");
        assertEquals(400, sec.post(path, Map.of("url", "http://user:pw@127.0.0.1:1")).statusCode(), "credentials in the address");
        assertEquals(400, sec.post(path, Map.of("url", url(), "model", "other")).statusCode(), "model outside the settings");
        assertEquals(403, sec.post(path, Map.of("url", url()), false).statusCode(), "CSRF");
        assertEquals(403, GovKit.login(console.port(), "dy.kim").post(path, Map.of("url", url())).statusCode(), "security officer only");
        assertEquals(0, bodies.size(), "nothing was sent");

        Map<String, Object> missing = sec.ok(path, Map.of("url", url(), "model", "missing-model"));
        assertEquals(false, missing.get("ok"));
        assertEquals("api_not_found_error", missing.get("reason"));
        assertEquals("fail", lastAudit().get("result"));
        ai.stop(0);
        assertEquals("connection_refused", sec.ok(path, Map.of("url", url())).get("reason"));
    }

    /** 같은 호스트에서 포트만 바꾸는 것도 정책 변경이고, 설정에서 빠진 모델은 허용 목록에서도 빠진다. */
    @Test
    void movingToAnotherPortIsAPolicyChangeAndRemovedModelsAreNoLongerAllowed() throws Exception {
        GovKit.User sec = GovKit.login(console.port(), "mh.jung");
        allow(sec);
        sec.ok("/api/admin/ai-policy", Map.of("mode", "gateway", "url", "http://127.0.0.1:9", "models", List.of(MODEL), "daily", 10,
                "reason", "포트 변경", "password", GovKit.PW));
        assertTrue(String.valueOf(lastAudit().get("detail")).contains("127.0.0.1:9"));
        open("format=openai\nmodel.1=new-model\n");
        assertEquals(List.of(), gov.policy().get("models"));
    }

    /** 사내 인증기관이 서명한 https 서버: ca.file 이 없으면 거절하고, 있으면 연결된다. */
    @Test
    void trustsTheCompanyCertificateOnlyWhenConfigured() throws Exception {
        Path ks = tmp.resolve("ai.p12");
        Path pem = tmp.resolve("ca.pem");
        keytool("-genkeypair", "-alias", "ai", "-keyalg", "EC", "-dname", "CN=ai", "-ext", "san=ip:127.0.0.1", "-validity", "2",
                "-storetype", "PKCS12", "-keystore", ks.toString(), "-storepass", "changeit");
        keytool("-exportcert", "-rfc", "-alias", "ai", "-keystore", ks.toString(), "-storepass", "changeit", "-file", pem.toString());
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (var in = Files.newInputStream(ks)) {
            store.load(in, "changeit".toCharArray());
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(store, "changeit".toCharArray());
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        HttpsServer tls = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        tls.setHttpsConfigurator(new HttpsConfigurator(ctx));
        tls.createContext("/v1/chat/completions", this::reply);
        tls.start();
        try {
            String https = "https://127.0.0.1:" + tls.getAddress().getPort();
            GovKit.User sec = GovKit.login(console.port(), "mh.jung");
            Map<String, Object> no = sec.ok("/api/admin/ai-policy/test", Map.of("url", https));
            assertEquals("tls", no.get("reason"), no.toString());
            assertEquals(0, bodies.size());

            open("format=openai\nmodel.1=" + MODEL + "\nca.file=" + pem.toString().replace('\\', '/') + "\n");
            Map<String, Object> yes = GovKit.login(console.port(), "mh.jung").ok("/api/admin/ai-policy/test", Map.of("url", https));
            assertEquals(true, yes.get("ok"), yes.toString());
        } finally {
            tls.stop(0);
        }
    }

    static void keytool(String... args) throws Exception {
        List<String> cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "keytool").toString()));
        cmd.addAll(List.of(args));
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(60, TimeUnit.SECONDS));
        assertEquals(0, p.exitValue(), out);
    }
}
