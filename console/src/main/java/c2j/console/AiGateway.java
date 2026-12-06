package c2j.console;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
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
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * 같은 PC 에서 도는 AI 게이트웨이. 은행의 사내 LLM 게이트웨이가 하는 일을 작게 재현한다.
 * <ul>
 *   <li>127.0.0.1 에만 열린다. 받는 요청은 {@code POST /anthropic/v1/messages} 하나.</li>
 *   <li>API 키는 게이트웨이만 가진다(ANTHROPIC_API_KEY). 들어온 요청의 키 헤더는 버리고 자기 키로 바꿔 보낸다.</li>
 *   <li>허용 모델 목록 밖의 모델, 너무 큰 요청은 Anthropic 으로 보내지 않고 거절한다.</li>
 *   <li>요청마다 시각·모델·크기·본문 SHA-256·응답 코드·걸린 시간을 기록한다. 본문과 키는 기록하지 않는다.</li>
 *   <li>응답(SSE 스트림)은 받는 대로 그대로 흘려보낸다.</li>
 * </ul>
 * 콘솔의 AI 전송 정책에는 {@code http://127.0.0.1:<port>/anthropic} 으로 등록한다.
 */
public final class AiGateway {
    static final String PREFIX = "/anthropic";
    static final int MAX_BODY = 4 * 1024 * 1024;
    private static final List<String> FORWARD = List.of("content-type", "accept", "anthropic-version", "anthropic-beta");
    private static final List<String> BACK = List.of("content-type", "request-id", "retry-after",
            "anthropic-ratelimit-requests-remaining", "anthropic-ratelimit-tokens-remaining");

    private final HttpServer server;
    private final String upstream;
    private final String apiKey;
    private final List<String> models;
    private final Path logDir;
    private final HttpClient http;

    public AiGateway(int port, String upstream, String apiKey, List<String> models, Path logDir, HttpClient http) throws IOException {
        this.upstream = upstream.endsWith("/") ? upstream.substring(0, upstream.length() - 1) : upstream;
        this.apiKey = apiKey;
        this.models = List.copyOf(models);
        this.logDir = logDir;
        this.http = http;
        Files.createDirectories(logDir);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newFixedThreadPool(8));
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
    }

    public int port() {
        return server.getAddress().getPort();
    }

    private void handle(HttpExchange ex) throws IOException {
        long t0 = System.nanoTime();
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("at", ZonedDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        rec.put("client", ex.getRemoteAddress().getAddress().getHostAddress());
        rec.put("path", ex.getRequestURI().getPath());
        try {
            if (!ex.getRequestURI().getPath().equals(PREFIX + "/v1/messages")) {
                reject(ex, rec, 404, "not_found_error", "게이트웨이는 " + PREFIX + "/v1/messages 만 받습니다.");
                return;
            }
            if (!ex.getRequestMethod().equals("POST")) {
                reject(ex, rec, 405, "invalid_request_error", "POST 만 받습니다.");
                return;
            }
            byte[] body = readLimited(ex.getRequestBody());
            if (body == null) {
                reject(ex, rec, 413, "request_too_large", "요청이 게이트웨이 한도(" + MAX_BODY / 1024 / 1024 + "MB)를 넘었습니다.");
                return;
            }
            rec.put("bytesIn", (long) body.length);
            rec.put("sha256", AuditLog.sha256(new String(body, StandardCharsets.UTF_8)));
            String model = modelOf(body);
            rec.put("model", model);
            if (model == null || !models.contains(model)) {
                reject(ex, rec, 403, "permission_error", "게이트웨이에서 허용하지 않은 모델입니다: " + model);
                return;
            }
            HttpRequest.Builder up = HttpRequest.newBuilder(URI.create(upstream + "/v1/messages"))
                    .timeout(Duration.ofMinutes(10))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    .header("x-api-key", apiKey);
            for (String h : FORWARD) {
                String v = ex.getRequestHeaders().getFirst(h);
                if (v != null) {
                    up.header(h, v);
                }
            }
            HttpResponse<InputStream> res;
            try {
                res = http.send(up.build(), HttpResponse.BodyHandlers.ofInputStream());
            } catch (IOException e) {
                rec.put("upstreamError", e.getClass().getSimpleName());
                reject(ex, rec, 502, "api_error", "게이트웨이가 Anthropic API 에 연결하지 못했습니다.");
                return;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                reject(ex, rec, 503, "api_error", "게이트웨이가 종료 중입니다.");
                return;
            }
            rec.put("status", res.statusCode());
            res.headers().firstValue("request-id").ifPresent(v -> rec.put("requestId", v));
            for (String h : BACK) {
                res.headers().firstValue(h).ifPresent(v -> ex.getResponseHeaders().set(h, v));
            }
            ex.getResponseHeaders().set("x-gateway", "c2j-ai-gateway");
            ex.sendResponseHeaders(res.statusCode(), 0);
            long out = 0;
            try (InputStream in = res.body(); OutputStream os = ex.getResponseBody()) {
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) {
                    os.write(buf, 0, n);
                    os.flush();
                    out += n;
                }
            } catch (IOException e) {
                rec.put("streamError", e.getClass().getSimpleName());
            }
            rec.put("bytesOut", out);
        } finally {
            rec.put("ms", (System.nanoTime() - t0) / 1_000_000);
            log(rec);
            ex.close();
        }
    }

    private void reject(HttpExchange ex, Map<String, Object> rec, int status, String type, String message) throws IOException {
        rec.put("status", status);
        rec.put("rejected", message);
        byte[] b = Json.write(Map.of("type", "error", "error", Map.of("type", type, "message", message))).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("content-type", "application/json");
        ex.getResponseHeaders().set("x-gateway", "c2j-ai-gateway");
        ex.sendResponseHeaders(status, b.length);
        ex.getResponseBody().write(b);
    }

    private static byte[] readLimited(InputStream in) throws IOException {
        byte[] b = in.readNBytes(MAX_BODY + 1);
        return b.length > MAX_BODY ? null : b;
    }

    private static String modelOf(byte[] body) {
        try {
            Object m = ((Map<?, ?>) Json.parse(new String(body, StandardCharsets.UTF_8))).get("model");
            return m instanceof String s ? s : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private synchronized void log(Map<String, Object> rec) {
        String month = ((String) rec.get("at")).substring(0, 7).replace("-", "");
        try {
            Files.writeString(logDir.resolve("requests-" + month + ".jsonl"), Json.write(rec) + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.err.println("gateway log write failed: " + e.getMessage());
        }
    }

    /**
     * java c2j.console.AiGateway [--port 8791] [--models a,b] [--log out/ai-gateway]
     * 키는 ANTHROPIC_API_KEY, 보낼 곳은 ANTHROPIC_BASE_URL(없으면 https://api.anthropic.com).
     */
    public static void main(String[] args) throws IOException {
        int port = 8791;
        List<String> models = Assistant.MODELS.stream().map(Assistant.Model::id).toList();
        Path log = Path.of("out/ai-gateway");
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--port" -> port = Integer.parseInt(args[++i]);
                case "--models" -> models = List.of(args[++i].split(","));
                case "--log" -> log = Path.of(args[++i]);
                default -> {
                    System.err.println("unknown option: " + args[i]);
                    System.exit(2);
                }
            }
        }
        String key = System.getenv("ANTHROPIC_API_KEY");
        if (key == null || key.isBlank()) {
            System.err.println("ANTHROPIC_API_KEY is not set: the gateway needs the API key.");
            System.exit(2);
        }
        String base = System.getenv("ANTHROPIC_BASE_URL");
        String upstream = base == null || base.isBlank() ? "https://api.anthropic.com" : base.trim();
        AiGateway g = new AiGateway(port, upstream, key.trim(), models, log,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
        g.start();
        System.out.println("AI gateway: http://127.0.0.1:" + g.port() + PREFIX + " -> " + upstream);
        System.out.println("models: " + String.join(", ", models) + " | log: " + log.toAbsolutePath());
    }
}
