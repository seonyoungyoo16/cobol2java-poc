package c2j.console;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Iterator;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * AI 서버 연결. 콘솔은 이 인터페이스만 쓰고, 어떤 형식의 서버인지는 {@link AiServer} 설정이 정한다.
 * 구현: {@link ClaudeClient}(Anthropic Messages), {@link OpenAiClient}(OpenAI 호환: vLLM·Ollama·사내 게이트웨이).
 */
public interface LlmClient {
    int MAX_RETRIES = 2;

    /** AI 서버가 요청을 받고 거절하거나 실패했다. message 는 화면에 그대로 보여 줄 수 있는 한국어 문장이다. */
    final class ApiError extends RuntimeException {
        public final int status;
        public final String type;

        ApiError(int status, String type, String message) {
            super(message);
            this.status = status;
            this.type = type;
        }
    }

    /** 요청 한 건. effort 는 Anthropic 형식에서만 쓴다. */
    record Request(String model, String system, String user, int maxTokens, String effort) {
    }

    /** 응답 요약. text 는 답변 본문만 이어 붙인 것. stopReason 은 end_turn·max_tokens·refusal 로 맞춘다. */
    record Result(String model, String text, String stopReason, String refusalCategory,
                  long inputTokens, long outputTokens, long cacheReadTokens) {
    }

    /**
     * 스트리밍으로 부르고 text 조각이 올 때마다 onText 를 부른다.
     * onText 가 UncheckedIOException 을 던지면(화면 연결 끊김) 즉시 멈춘다. AI 서버와의 연결 문제는 IOException 이다.
     */
    Result stream(Request r, Consumer<String> onText) throws IOException, InterruptedException;

    String baseUrl();

    /** 같은 설정으로 다른 주소(정책이 정한 주소)에 보내는 클라이언트. */
    LlmClient withBaseUrl(String url);

    /** 화면 연결이 끊겼을 때 스트림을 멈추는 데 쓴다. */
    static UncheckedIOException closed(IOException e) {
        return new UncheckedIOException(e);
    }

    static String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /** 200 응답의 줄 스트림. 답변 전 실패(429·5xx·529)는 최대 2번 다시 시도한다. */
    static Stream<String> open(HttpClient http, HttpRequest req, BiFunction<Integer, String, ApiError> error)
            throws IOException, InterruptedException {
        for (int attempt = 0; ; attempt++) {
            HttpResponse<Stream<String>> res = http.send(req, HttpResponse.BodyHandlers.ofLines());
            int sc = res.statusCode();
            if (sc == 200) {
                return res.body();
            }
            String body;
            try (Stream<String> lines = res.body()) {
                body = String.join("\n", lines.toList());
            } catch (UncheckedIOException e) {
                throw e.getCause();
            }
            boolean retryable = sc == 429 || sc == 500 || sc == 502 || sc == 503 || sc == 504 || sc == 529;
            if (!retryable || attempt >= MAX_RETRIES) {
                throw error.apply(sc, body);
            }
            long wait = res.headers().firstValue("retry-after").map(LlmClient::seconds).orElse(1L << attempt);
            Thread.sleep(Math.min(wait, 20) * 1000L);
        }
    }

    private static long seconds(String v) {
        try {
            return Math.max(1, Long.parseLong(v.trim()));
        } catch (NumberFormatException e) {
            return 2;
        }
    }

    /**
     * SSE 의 data 줄을 JSON 으로 풀어 하나씩 넘긴다. 읽는 도중 서버와의 연결이 끊기면 IOException 으로 바꿔 던져,
     * 화면 쪽 연결이 끊긴 것(onText 의 UncheckedIOException)과 구분한다.
     */
    @SuppressWarnings("unchecked")
    static void events(Stream<String> lines, Consumer<Map<String, Object>> onEvent) throws IOException {
        try (lines) {
            Iterator<String> it = lines.iterator();
            while (true) {
                String line;
                try {
                    if (!it.hasNext()) {
                        return;
                    }
                    line = it.next();
                } catch (UncheckedIOException e) {
                    throw e.getCause();
                }
                if (!line.startsWith("data:")) {
                    continue;
                }
                String data = line.substring(5).trim();
                if (!data.isEmpty() && !data.equals("[DONE]")) {
                    onEvent.accept((Map<String, Object>) Json.parse(data));
                }
            }
        }
    }

    static long num(Object o) {
        return o instanceof Number n ? n.longValue() : 0;
    }
}
