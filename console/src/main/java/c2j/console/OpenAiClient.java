package c2j.console;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * OpenAI 호환 서버 호출(스트리밍): vLLM, Ollama, 사내 LLM 게이트웨이의 POST /v1/chat/completions.
 * 서버마다 받는 항목이 달라서 두 서버가 문서로 지원한다고 밝힌 항목만 보낸다.
 * 키는 없을 수 있고(null), 있으면 Authorization: Bearer 로 보낸다. 로그·응답·예외 메시지에는 넣지 않는다.
 */
public final class OpenAiClient implements LlmClient {
    private static final int MAX_DETAIL = 300;

    private final String baseUrl;
    private final String apiKey;
    private final HttpClient http;
    private final Duration timeout;

    public OpenAiClient(String baseUrl, String apiKey, HttpClient http, Duration timeout) {
        this.baseUrl = LlmClient.trimSlash(baseUrl);
        this.apiKey = apiKey;
        this.http = http;
        this.timeout = timeout;
    }

    @Override
    public OpenAiClient withBaseUrl(String url) {
        return new OpenAiClient(url, apiKey, http, timeout);
    }

    @Override
    public String baseUrl() {
        return baseUrl;
    }

    /** 주소는 /v1 을 붙여 적어도, 빼고 적어도 된다. */
    URI endpoint() {
        return URI.create(baseUrl + (baseUrl.endsWith("/v1") ? "" : "/v1") + "/chat/completions");
    }

    static Map<String, Object> body(Request r) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("model", r.model());
        b.put("max_tokens", r.maxTokens());
        b.put("stream", true);
        b.put("stream_options", Map.of("include_usage", true));
        b.put("messages", List.of(Map.of("role", "system", "content", r.system()), Map.of("role", "user", "content", r.user())));
        return b;
    }

    HttpRequest httpRequest(Request r) {
        HttpRequest.Builder b = HttpRequest.newBuilder(endpoint())
                // 평문 http 에서 JDK 는 HTTP/2 전환 헤더를 붙이는데, 이를 처리하지 못하는 서버가 있어 1.1 로 고정한다
                .version(HttpClient.Version.HTTP_1_1)
                .timeout(timeout)
                .header("content-type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.write(body(r)), StandardCharsets.UTF_8));
        if (apiKey != null) {
            b.header("authorization", "Bearer " + apiKey);
        }
        return b.build();
    }

    @Override
    public Result stream(Request r, Consumer<String> onText) throws IOException, InterruptedException {
        return parse(LlmClient.open(http, httpRequest(r), OpenAiClient::error), onText);
    }

    private static final class State {
        final StringBuilder text = new StringBuilder();
        String model;
        String finish;
        long in;
        long out;
        long cached;
    }

    /** 모델의 생각 과정(delta.reasoning)은 버리고 답변(delta.content)만 모은다. 사용량은 choices 가 빈 마지막 조각에 온다. */
    static Result parse(Stream<String> lines, Consumer<String> onText) throws IOException {
        State s = new State();
        LlmClient.events(lines, ev -> {
            if (ev.get("error") != null) {
                throw error(500, Json.write(ev));
            }
            if (ev.get("model") instanceof String m) {
                s.model = m;
            }
            if (ev.get("choices") instanceof List<?> l && !l.isEmpty() && l.get(0) instanceof Map<?, ?> c) {
                if (c.get("delta") instanceof Map<?, ?> d && d.get("content") instanceof String t && !t.isEmpty()) {
                    s.text.append(t);
                    onText.accept(t);
                }
                if (c.get("finish_reason") instanceof String f) {
                    s.finish = f;
                }
            }
            if (ev.get("usage") instanceof Map<?, ?> u) {
                s.in = LlmClient.num(u.get("prompt_tokens"));
                s.out = LlmClient.num(u.get("completion_tokens"));
                s.cached = u.get("prompt_tokens_details") instanceof Map<?, ?> p ? LlmClient.num(p.get("cached_tokens")) : 0;
            }
        });
        if (s.finish == null) {
            throw new ApiError(502, "incomplete", "AI 서버의 응답이 중간에 끊겼습니다. 다시 시도해 주세요.");
        }
        String stop = switch (s.finish) {
            case "length" -> "max_tokens";
            case "content_filter" -> "refusal";
            default -> "end_turn";
        };
        return new Result(s.model, s.text.toString(), stop, null, s.in, s.out, s.cached);
    }

    /** 오류 본문은 {"error":{"message","type"}} 또는 {"message","type"} 두 모양이 쓰인다. */
    static ApiError error(int status, String body) {
        String detail = null;
        try {
            if (Json.parse(body) instanceof Map<?, ?> m) {
                Map<?, ?> e = m.get("error") instanceof Map<?, ?> in ? in : m;
                detail = e.get("message") instanceof String s ? s : null;
            }
        } catch (RuntimeException ignored) {
            // 본문이 JSON 이 아니면 상태 코드로만 설명한다
        }
        if ((status == 400 || status == 413) && detail != null && detail.toLowerCase().contains("context")) {
            return new ApiError(status, "context_too_long",
                    "보낼 내용이 이 모델이 한 번에 읽을 수 있는 길이를 넘었습니다. 컨텍스트가 더 긴 모델을 고르거나 AI 서버의 컨텍스트 길이를 늘려 주세요."
                            + shorten(detail));
        }
        return switch (status) {
            case 400, 422 -> new ApiError(status, "invalid_request_error", "AI 서버가 요청 형식을 받아들이지 않았습니다." + shorten(detail));
            case 401 -> new ApiError(status, "authentication_error", "AI 서버가 키를 받아들이지 않았습니다. ai-server.properties 의 key.env 가 가리키는 환경변수를 확인해 주세요.");
            case 403 -> new ApiError(status, "permission_error", "이 키로는 선택한 모델을 쓸 수 없습니다.");
            case 404 -> new ApiError(status, "not_found_error", "선택한 모델이나 주소를 AI 서버에서 찾을 수 없습니다. 모델 이름과 주소를 확인해 주세요.");
            case 413 -> new ApiError(status, "request_too_large", "보낼 내용이 너무 큽니다.");
            case 429 -> new ApiError(status, "rate_limit_error", "AI 서버의 요청 한도를 넘었습니다. 잠시 후 다시 시도해 주세요.");
            default -> new ApiError(status, status >= 500 ? "api_error" : "http_" + status,
                    status >= 500 ? "AI 서버에서 오류가 났습니다. 잠시 후 다시 시도해 주세요." : "AI 서버 호출에 실패했습니다 (" + status + ").");
        };
    }

    private static String shorten(String detail) {
        return detail == null ? "" : " (" + (detail.length() > MAX_DETAIL ? detail.substring(0, MAX_DETAIL) + "…" : detail) + ")";
    }
}
