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
 * Anthropic Messages API 호출(스트리밍). 프로젝트가 빌드 도구·외부 라이브러리 없이 JDK만 쓰므로
 * 공식 SDK 대신 java.net.http 로 POST /v1/messages 를 직접 부른다.
 * 키는 환경변수에서만 읽고({@link AiServer}), 로그·응답·예외 메시지에 넣지 않는다. 키가 없으면(null) 헤더를 보내지 않는다.
 */
public final class ClaudeClient implements LlmClient {
    static final String API_VERSION = "2026-10-21";
    static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";

    private final String baseUrl;
    private final String apiKey;
    private final HttpClient http;
    private final Duration timeout;

    public ClaudeClient(String baseUrl, String apiKey, HttpClient http) {
        this(baseUrl, apiKey, http, Duration.ofMinutes(10));
    }

    public ClaudeClient(String baseUrl, String apiKey, HttpClient http, Duration timeout) {
        this.baseUrl = LlmClient.trimSlash(baseUrl);
        this.apiKey = apiKey;
        this.http = http;
        this.timeout = timeout;
    }

    /** 같은 키로 다른 주소(사내 게이트웨이)에 보내는 클라이언트. */
    @Override
    public ClaudeClient withBaseUrl(String url) {
        return new ClaudeClient(url, apiKey, http, timeout);
    }

    @Override
    public String baseUrl() {
        return baseUrl;
    }

    /** 요청 본문. 적응형 사고 + 노력 수준, 서버 측 대체 모델(거절 시), 자동 프롬프트 캐시. */
    static Map<String, Object> body(Request r) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("model", r.model());
        b.put("max_tokens", r.maxTokens());
        b.put("stream", true);
        b.put("thinking", Map.of("type", "adaptive"));
        b.put("output_config", Map.of("effort", r.effort()));
        b.put("fallbacks", "default");
        b.put("cache_control", Map.of("type", "ephemeral"));
        b.put("system", r.system());
        b.put("messages", List.of(Map.of("role", "user", "content", r.user())));
        return b;
    }

    HttpRequest httpRequest(Request r) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(baseUrl + "/v1/messages"))
                .timeout(timeout)
                .header("content-type", "application/json")
                .header("anthropic-version", API_VERSION)
                .header("anthropic-beta", FALLBACK_BETA)
                .POST(HttpRequest.BodyPublishers.ofString(Json.write(body(r)), StandardCharsets.UTF_8));
        if (apiKey != null) {
            b.header("x-api-key", apiKey);
        }
        return b.build();
    }

    @Override
    public Result stream(Request r, Consumer<String> onText) throws IOException, InterruptedException {
        return parse(LlmClient.open(http, httpRequest(r), ClaudeClient::error), onText);
    }

    /** SSE 줄을 읽어 Result 로 만든다. */
    @SuppressWarnings("unchecked")
    static Result parse(Stream<String> lines, Consumer<String> onText) throws IOException {
        State s = new State();
        LlmClient.events(lines, ev -> {
            switch (String.valueOf(ev.get("type"))) {
                case "message_start" -> {
                    Map<String, Object> msg = (Map<String, Object>) ev.get("message");
                    s.model = (String) msg.get("model");
                    Map<String, Object> u = (Map<String, Object>) msg.get("usage");
                    if (u != null) {
                        s.cacheRead = LlmClient.num(u.get("cache_read_input_tokens"));
                        s.in = LlmClient.num(u.get("input_tokens")) + LlmClient.num(u.get("cache_creation_input_tokens")) + s.cacheRead;
                        s.out = LlmClient.num(u.get("output_tokens"));
                    }
                }
                case "content_block_delta" -> {
                    Map<String, Object> d = (Map<String, Object>) ev.get("delta");
                    if ("text_delta".equals(d.get("type"))) {
                        String t = (String) d.get("text");
                        s.text.append(t);
                        onText.accept(t);
                    }
                }
                case "message_delta" -> {
                    Map<String, Object> d = (Map<String, Object>) ev.get("delta");
                    if (d != null && d.get("stop_reason") != null) {
                        s.stop = (String) d.get("stop_reason");
                        Object sd = d.get("stop_details");
                        if (sd instanceof Map<?, ?> sdm && sdm.get("category") != null) {
                            s.category = String.valueOf(sdm.get("category"));
                        }
                    }
                    Map<String, Object> u = (Map<String, Object>) ev.get("usage");
                    if (u != null && u.get("output_tokens") != null) {
                        s.out = LlmClient.num(u.get("output_tokens"));
                    }
                }
                case "error" -> {
                    Map<String, Object> e = (Map<String, Object>) ev.get("error");
                    String et = e == null ? "api_error" : String.valueOf(e.get("type"));
                    throw new ApiError(et.equals("overloaded_error") ? 529 : 500, et, describe(et, 0));
                }
                default -> {
                    // ping, content_block_start/stop, message_stop, thinking 블록 등은 쓰지 않는다
                }
            }
        });
        if (s.stop == null) {
            throw new ApiError(502, "incomplete", "Claude 응답이 중간에 끊겼습니다. 다시 시도해 주세요.");
        }
        return new Result(s.model, s.text.toString(), s.stop, s.category, s.in, s.out, s.cacheRead);
    }

    private static final class State {
        final StringBuilder text = new StringBuilder();
        String model;
        String stop;
        String category;
        long in;
        long out;
        long cacheRead;
    }

    @SuppressWarnings("unchecked")
    static ApiError error(int status, String body) {
        String type = "http_" + status;
        String detail = null;
        try {
            Map<String, Object> m = (Map<String, Object>) Json.parse(body);
            Map<String, Object> e = (Map<String, Object>) m.get("error");
            if (e != null && e.get("type") != null) {
                type = String.valueOf(e.get("type"));
                detail = e.get("message") == null ? null : String.valueOf(e.get("message"));
            }
        } catch (RuntimeException ignored) {
            // 본문이 JSON 이 아니면 상태 코드로만 설명한다
        }
        String msg = describe(type, status);
        if (type.equals("invalid_request_error") && detail != null) {
            msg += " (" + detail + ")";
        }
        return new ApiError(status, type, msg);
    }

    static String describe(String type, int status) {
        return switch (type) {
            case "authentication_error" -> "API 키가 올바르지 않습니다. ANTHROPIC_API_KEY 환경변수를 확인해 주세요.";
            case "permission_error" -> "이 API 키로는 선택한 모델을 쓸 수 없습니다.";
            case "not_found_error" -> "선택한 모델을 찾을 수 없습니다.";
            case "rate_limit_error" -> "요청 한도를 넘었습니다. 잠시 후 다시 시도해 주세요.";
            case "overloaded_error" -> "Claude 서버가 혼잡합니다. 잠시 후 다시 시도해 주세요.";
            case "request_too_large" -> "보낼 내용이 너무 큽니다.";
            case "billing_error" -> "API 사용 한도 또는 결제 설정을 확인해 주세요.";
            case "invalid_request_error" -> "Claude가 요청 형식을 받아들이지 않았습니다.";
            default -> status >= 500 || status == 0 ? "Claude 서버에서 오류가 났습니다. 잠시 후 다시 시도해 주세요."
                    : "Claude 호출에 실패했습니다 (" + status + ").";
        };
    }
}
