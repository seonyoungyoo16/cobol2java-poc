package c2j.console;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 같은 PC 의 AI 게이트웨이. Anthropic 대신 같은 SSE 형식으로 답하는 가짜 상류 서버를 두고
 * 콘솔의 ClaudeClient → 게이트웨이 → 상류 경로, 키 교체, 모델·크기 제한, 요청 기록을 확인한다.
 */
class AiGatewayTest {
    static final String CONSOLE_KEY = "sk-ant-console-0000";
    static final String GATEWAY_KEY = "sk-ant-gateway-1111";

    @TempDir
    Path tmp;
    HttpServer upstream;
    AiGateway gw;
    final List<Map<String, String>> seen = new CopyOnWriteArrayList<>();
    final List<Integer> received = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() throws Exception {
        upstream = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        upstream.createContext("/v1/messages", ex -> {
            received.add(ex.getRequestBody().readAllBytes().length);
            seen.add(Map.of("key", String.valueOf(ex.getRequestHeaders().getFirst("x-api-key")),
                    "version", String.valueOf(ex.getRequestHeaders().getFirst("anthropic-version")),
                    "beta", String.valueOf(ex.getRequestHeaders().getFirst("anthropic-beta"))));
            ex.getResponseHeaders().set("content-type", "text/event-stream");
            ex.getResponseHeaders().set("request-id", "req_test_1");
            ex.sendResponseHeaders(200, 0);
            try (OutputStream os = ex.getResponseBody()) {
                os.write((AssistantTest.sse("message_start", Map.of("type", "message_start", "message",
                        Map.of("id", "msg_1", "model", "claude-sonnet-5-5", "usage", Map.of("input_tokens", 10, "output_tokens", 1))))
                        + AssistantTest.sse("content_block_delta", Map.of("type", "content_block_delta", "index", 0,
                        "delta", Map.of("type", "text_delta", "text", "게이트웨이 통과")))
                        + AssistantTest.sse("message_delta", Map.of("type", "message_delta", "delta", Map.of("stop_reason", "end_turn"),
                        "usage", Map.of("output_tokens", 3)))
                        + AssistantTest.sse("message_stop", Map.of("type", "message_stop"))).getBytes(StandardCharsets.UTF_8));
            }
        });
        upstream.start();
        gw = new AiGateway(0, "http://127.0.0.1:" + upstream.getAddress().getPort(), GATEWAY_KEY, List.of("claude-sonnet-5-5"),
                tmp.resolve("gw-log"), HttpClient.newHttpClient());
        gw.start();
    }

    @AfterEach
    void stop() {
        gw.stop();
        upstream.stop(0);
    }

    String base() {
        return "http://127.0.0.1:" + gw.port() + AiGateway.PREFIX;
    }

    List<Map<String, Object>> log() throws Exception {
        return log(1);
    }

    /** 게이트웨이는 응답을 다 보낸 뒤(걸린 시간 포함) 기록을 쓴다. 클라이언트가 먼저 끝날 수 있어 잠깐 기다린다. */
    List<Map<String, Object>> log(int atLeast) throws Exception {
        List<String> lines = List.of();
        for (int i = 0; i < 100 && lines.size() < atLeast; i++) {
            try (var s = Files.list(tmp.resolve("gw-log"))) {
                Path f = s.findFirst().orElse(null);
                lines = f == null ? List.of() : Files.readAllLines(f);
            }
            if (lines.size() < atLeast) {
                Thread.sleep(50);
            }
        }
        return lines.stream().map(l -> {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) Json.parse(l);
            return m;
        }).toList();
    }

    @Test
    void forwardsTheStreamWithTheGatewayKeyAndLogsWithoutContent() throws Exception {
        ClaudeClient c = new ClaudeClient(base(), CONSOLE_KEY, HttpClient.newHttpClient());
        StringBuilder got = new StringBuilder();
        ClaudeClient.Result r = c.stream(new ClaudeClient.Request("claude-sonnet-5-5", "system", "user", 100, "low"), got::append);
        assertEquals("게이트웨이 통과", r.text());
        assertEquals("게이트웨이 통과", got.toString());
        assertEquals(1, seen.size());
        assertEquals(GATEWAY_KEY, seen.get(0).get("key"), "the console's key never reaches Anthropic");
        assertEquals(ClaudeClient.API_VERSION, seen.get(0).get("version"));
        assertEquals(ClaudeClient.FALLBACK_BETA, seen.get(0).get("beta"));

        Map<String, Object> rec = log().get(0);
        assertEquals("claude-sonnet-5-5", rec.get("model"));
        assertEquals(200L, ((Number) rec.get("status")).longValue());
        assertEquals("req_test_1", rec.get("requestId"));
        assertEquals(64, String.valueOf(rec.get("sha256")).length());
        assertTrue(((Number) rec.get("bytesOut")).longValue() > 0);
        String raw = Files.readString(Files.list(tmp.resolve("gw-log")).findFirst().orElseThrow());
        assertFalse(raw.contains(GATEWAY_KEY) || raw.contains(CONSOLE_KEY), "keys are never logged");
        assertFalse(raw.contains("system") || raw.contains("\"user\""), "prompt content is never logged");
    }

    /** 실제 검토 요청(수십~수백 KB)도 잘리지 않고 그대로 넘어간다. */
    @Test
    void largeBodiesPassThroughWhole() throws Exception {
        ClaudeClient c = new ClaudeClient(base(), CONSOLE_KEY, HttpClient.newHttpClient());
        String big = "      * 원본 COBOL 한 줄\n".repeat(12_000);
        c.stream(new ClaudeClient.Request("claude-sonnet-5-5", "system", big, 100, "low"), t -> { });
        int sent = Json.write(ClaudeClient.body(new ClaudeClient.Request("claude-sonnet-5-5", "system", big, 100, "low")))
                .getBytes(StandardCharsets.UTF_8).length;
        assertTrue(sent > 300_000, "body is large: " + sent);
        assertEquals(sent, received.get(0));
        assertEquals((long) sent, ((Number) log().get(0).get("bytesIn")).longValue());
    }

    @Test
    void refusesModelsOutsideTheListWithoutCallingAnthropic() {
        ClaudeClient c = new ClaudeClient(base(), CONSOLE_KEY, HttpClient.newHttpClient());
        ClaudeClient.ApiError e = assertThrows(ClaudeClient.ApiError.class,
                () -> c.stream(new ClaudeClient.Request("claude-opus-5-5", "s", "u", 100, "low"), t -> { }));
        assertEquals(403, e.status);
        assertEquals("permission_error", e.type);
        assertEquals(0, seen.size());
    }

    @Test
    void acceptsOnlyPostToTheMessagesPathAndLimitsSize() throws Exception {
        HttpClient h = HttpClient.newHttpClient();
        HttpResponse<String> other = h.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + gw.port() + "/v1/models")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(404, other.statusCode());
        HttpResponse<String> get = h.send(HttpRequest.newBuilder(URI.create(base() + "/v1/messages")).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(405, get.statusCode());
        byte[] big = new byte[AiGateway.MAX_BODY + 10];
        java.util.Arrays.fill(big, (byte) 'a');
        HttpResponse<String> large = h.send(HttpRequest.newBuilder(URI.create(base() + "/v1/messages"))
                .POST(HttpRequest.BodyPublishers.ofByteArray(big)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(413, large.statusCode());
        assertEquals(0, seen.size());
        assertEquals(3, log(3).size(), "rejected requests are logged too");
    }
}
