package c2j.console;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Anthropic Messages API 호출(스트리밍). 프로젝트가 빌드 도구·외부 라이브러리 없이 JDK만 쓰므로
 * 공식 SDK 대신 java.net.http 로 POST /v1/messages 를 직접 부른다.
 * 키는 ANTHROPIC_API_KEY 환경변수에서만 읽고, 로그·응답·예외 메시지에 넣지 않는다.
 */
public final class ClaudeClient {
    static final String API_VERSION = "2026-10-21";
    static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";
    private static final int MAX_RETRIES = 2;

    private final String baseUrl;
    private final String apiKey;
    private final HttpClient http;

    /** Claude 호출 실패. message 는 화면에 그대로 보여 줄 수 있는 한국어 문장이다. */
    public static final class ApiError extends RuntimeException {
        public final int status;
        public final String type;

        ApiError(int status, String type, String message) {
            super(message);
            this.status = status;
            this.type = type;
        }
    }

    /** 요청 한 건. */
    public record Request(String model, String system, String user, int maxTokens, String effort) {
    }

    /** 응답 요약. text 는 text 블록만 이어 붙인 것. */
    public record Result(String model, String text, String stopReason, String refusalCategory,
                         long inputTokens, long outputTokens, long cacheReadTokens) {
    }

    public ClaudeClient(String baseUrl, String apiKey, HttpClient http) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.apiKey = apiKey;
        this.http = http;
    }

    /** 같은 키로 다른 주소(사내 게이트웨이)에 보내는 클라이언트. */
    public ClaudeClient withBaseUrl(String url) {
        return new ClaudeClient(url, apiKey, http);
    }

    String baseUrl() {
        return baseUrl;
    }

    /** ANTHROPIC_API_KEY, ANTHROPIC_BASE_URL(없으면 https://api.anthropic.com). 키가 없으면 null. */
    public static ClaudeClient fromEnv() {
        String key = System.getenv("ANTHROPIC_API_KEY");
        if (key == null || key.isBlank()) {
            return null;
        }
        String base = System.getenv("ANTHROPIC_BASE_URL");
        return new ClaudeClient(base == null || base.isBlank() ? "https://api.anthropic.com" : base.trim(), key.trim(),
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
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
        return HttpRequest.newBuilder(URI.create(baseUrl + "/v1/messages"))
                .timeout(Duration.ofMinutes(10))
                .header("content-type", "application/json")
                .header("x-api-key", apiKey)
                .header("anthropic-version", API_VERSION)
                .header("anthropic-beta", FALLBACK_BETA)
                .POST(HttpRequest.BodyPublishers.ofString(Json.write(body(r)), StandardCharsets.UTF_8))
                .build();
    }

    /**
     * 스트리밍으로 부르고 text 조각이 올 때마다 onText 를 부른다.
     * 연결 전 실패(429·5xx·529)는 최대 2번 다시 시도한다. onText 가 UncheckedIOException 을 던지면(화면 연결 끊김) 즉시 멈춘다.
     */
    public Result stream(Request r, Consumer<String> onText) throws IOException, InterruptedException {
        HttpResponse<Stream<String>> res = null;
        for (int attempt = 0; ; attempt++) {
            res = http.send(httpRequest(r), HttpResponse.BodyHandlers.ofLines());
            int sc = res.statusCode();
            if (sc == 200) {
                break;
            }
            String body;
            try (Stream<String> lines = res.body()) {
                body = String.join("\n", lines.toList());
            }
            boolean retryable = sc == 429 || sc == 500 || sc == 502 || sc == 503 || sc == 504 || sc == 529;
            if (!retryable || attempt >= MAX_RETRIES) {
                throw error(sc, body);
            }
            long wait = res.headers().firstValue("retry-after").map(ClaudeClient::seconds).orElse(1L << attempt);
            Thread.sleep(Math.min(wait, 20) * 1000L);
        }
        return parse(res.body(), onText);
    }

    private static long seconds(String v) {
        try {
            return Math.max(1, Long.parseLong(v.trim()));
        } catch (NumberFormatException e) {
            return 2;
        }
    }

    /** SSE 줄을 읽어 Result 로 만든다. */
    @SuppressWarnings("unchecked")
    static Result parse(Stream<String> lines, Consumer<String> onText) {
        StringBuilder text = new StringBuilder();
        String model = null;
        String stop = null;
        String category = null;
        long in = 0;
        long out = 0;
        long cacheRead = 0;
        try (lines) {
            Iterator<String> it = lines.iterator();
            while (it.hasNext()) {
                String line = it.next();
                if (!line.startsWith("data:")) {
                    continue;
                }
                String data = line.substring(5).trim();
                if (data.isEmpty() || data.equals("[DONE]")) {
                    continue;
                }
                Map<String, Object> ev = (Map<String, Object>) Json.parse(data);
                String type = String.valueOf(ev.get("type"));
                switch (type) {
                    case "message_start" -> {
                        Map<String, Object> msg = (Map<String, Object>) ev.get("message");
                        model = (String) msg.get("model");
                        Map<String, Object> u = (Map<String, Object>) msg.get("usage");
                        if (u != null) {
                            in = num(u.get("input_tokens")) + num(u.get("cache_creation_input_tokens"));
                            cacheRead = num(u.get("cache_read_input_tokens"));
                            in += cacheRead;
                            out = num(u.get("output_tokens"));
                        }
                    }
                    case "content_block_delta" -> {
                        Map<String, Object> d = (Map<String, Object>) ev.get("delta");
                        if ("text_delta".equals(d.get("type"))) {
                            String t = (String) d.get("text");
                            text.append(t);
                            onText.accept(t);
                        }
                    }
                    case "message_delta" -> {
                        Map<String, Object> d = (Map<String, Object>) ev.get("delta");
                        if (d != null && d.get("stop_reason") != null) {
                            stop = (String) d.get("stop_reason");
                            Object sd = d.get("stop_details");
                            if (sd instanceof Map<?, ?> sdm && sdm.get("category") != null) {
                                category = String.valueOf(sdm.get("category"));
                            }
                        }
                        Map<String, Object> u = (Map<String, Object>) ev.get("usage");
                        if (u != null && u.get("output_tokens") != null) {
                            out = num(u.get("output_tokens"));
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
            }
        }
        if (stop == null) {
            throw new ApiError(502, "incomplete", "Claude 응답이 중간에 끊겼습니다. 다시 시도해 주세요.");
        }
        return new Result(model, text.toString(), stop, category, in, out, cacheRead);
    }

    private static long num(Object o) {
        return o instanceof Number n ? n.longValue() : 0;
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

    /** 화면 연결이 끊겼을 때 스트림을 멈추는 데 쓴다. */
    static UncheckedIOException closed(IOException e) {
        return new UncheckedIOException(e);
    }
}
