package c2j.console;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** OpenAI 호환 형식: 요청 본문·주소·키 헤더, 스트림 해석, 오류 안내. 응답 예는 Ollama 0.40·vLLM 문서의 모양이다. */
class OpenAiClientTest {
    static final LlmClient.Request REQ = new LlmClient.Request("qwen3:4b", "SYS", "USER", 100, "high");

    static OpenAiClient client(String url, String key) {
        return new OpenAiClient(url, key, HttpClient.newHttpClient(), Duration.ofSeconds(5));
    }

    static LlmClient.Result parse(StringBuilder got, String... data) throws IOException {
        return OpenAiClient.parse(Stream.of(data).map(d -> "data: " + d), got::append);
    }

    @Test
    void sendsOnlyFieldsBothServersDocument() {
        Map<String, Object> b = OpenAiClient.body(REQ);
        assertEquals(List.of("model", "max_tokens", "stream", "stream_options", "messages"), List.copyOf(b.keySet()),
                "Anthropic-only options (thinking, fallbacks, cache_control) must not be sent");
        assertEquals(List.of(Map.of("role", "system", "content", "SYS"), Map.of("role", "user", "content", "USER")), b.get("messages"));
    }

    @Test
    void acceptsTheAddressWithOrWithoutV1AndSendsAKeyOnlyWhenThereIsOne() {
        for (String u : List.of("http://127.0.0.1:11434", "http://127.0.0.1:11434/", "http://127.0.0.1:11434/v1", "http://127.0.0.1:11434/v1/")) {
            assertEquals("http://127.0.0.1:11434/v1/chat/completions", client(u, null).endpoint().toString());
        }
        assertTrue(client("http://127.0.0.1:1", null).httpRequest(REQ).headers().firstValue("authorization").isEmpty());
        assertEquals("Bearer k", client("http://127.0.0.1:1", "k").httpRequest(REQ).headers().firstValue("authorization").orElseThrow());
    }

    @Test
    void readsAnswerUsageAndSkipsReasoning() throws Exception {
        StringBuilder got = new StringBuilder();
        LlmClient.Result r = parse(got,
                "{\"model\":\"m\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"reasoning\":\"생각\"},\"finish_reason\":null}]}",
                "{\"model\":\"m\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"확\"},\"finish_reason\":null}]}",
                "{\"model\":\"m\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"인\"},\"finish_reason\":null}]}",
                "{\"model\":\"m\",\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"stop\"}]}",
                "{\"model\":\"m\",\"choices\":[],\"usage\":{\"prompt_tokens\":19,\"completion_tokens\":2,\"prompt_tokens_details\":{\"cached_tokens\":3}}}",
                "[DONE]");
        assertEquals("확인", r.text());
        assertEquals("확인", got.toString());
        assertEquals(new LlmClient.Result("m", "확인", "end_turn", null, 19, 2, 3), r);
    }

    @Test
    void mapsFinishReasonsAndReportsCutStreams() throws Exception {
        String fin = "{\"model\":\"m\",\"choices\":[{\"delta\":{\"content\":\"x\"},\"finish_reason\":\"%s\"}]}";
        assertEquals("max_tokens", parse(new StringBuilder(), fin.formatted("length")).stopReason());
        assertEquals("refusal", parse(new StringBuilder(), fin.formatted("content_filter")).stopReason());
        LlmClient.ApiError cut = assertThrows(LlmClient.ApiError.class,
                () -> parse(new StringBuilder(), "{\"model\":\"m\",\"choices\":[{\"delta\":{\"content\":\"x\"},\"finish_reason\":null}]}"));
        assertEquals("incomplete", cut.type);
        assertThrows(LlmClient.ApiError.class, () -> parse(new StringBuilder(), "{\"error\":{\"message\":\"boom\"}}"));
    }

    /** 서버와의 연결이 답변 도중 끊기면 IOException, 화면이 끊긴 것은 UncheckedIOException 그대로다. 두 형식이 같다. */
    @Test
    void separatesALostServerFromAClosedScreen() {
        Stream<String> lost = Stream.of(1).map(i -> {
            throw new UncheckedIOException(new IOException("reset"));
        });
        assertEquals("reset", assertThrows(IOException.class, () -> OpenAiClient.parse(lost, t -> { })).getMessage());
        Stream<String> lost2 = Stream.of(1).map(i -> {
            throw new UncheckedIOException(new IOException("reset"));
        });
        assertThrows(IOException.class, () -> ClaudeClient.parse(lost2, t -> { }));
        assertThrows(UncheckedIOException.class, () -> OpenAiClient.parse(
                Stream.of("data: {\"choices\":[{\"delta\":{\"content\":\"x\"}}]}"), t -> {
                    throw LlmClient.closed(new IOException("screen"));
                }));
    }

    @Test
    void explainsErrorsInKorean() {
        LlmClient.ApiError ctx = OpenAiClient.error(400,
                "{\"error\":{\"message\":\"request (84028 tokens) exceeds the available context size (8192 tokens), try increasing it\",\"type\":\"invalid_request_error\"}}");
        assertEquals("context_too_long", ctx.type);
        assertTrue(ctx.getMessage().contains("한 번에 읽을 수 있는 길이") && ctx.getMessage().contains("8192"), ctx.getMessage());
        assertEquals("invalid_request_error", OpenAiClient.error(400, "{\"object\":\"error\",\"message\":\"bad field\",\"code\":400}").type);
        assertTrue(OpenAiClient.error(400, "{\"object\":\"error\",\"message\":\"bad field\"}").getMessage().contains("bad field"));
        assertTrue(OpenAiClient.error(401, "nope").getMessage().contains("key.env"));
        assertEquals("not_found_error", OpenAiClient.error(404, "<html>").type);
        assertEquals("api_error", OpenAiClient.error(503, "").type);
        assertTrue(OpenAiClient.error(400, "{\"message\":\"" + "가".repeat(5000) + "\"}").getMessage().length() < 500);
    }
}
