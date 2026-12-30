package c2j.console;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AI 서버 연결 시험. 고정된 짧은 문장 하나만 보내고 답이 오는지 본다. 원본 소스·검증 기록은 보내지 않는다.
 * 콘솔 API(POST /api/admin/ai-policy/test)와 명령(scripts/ai-check.sh)이 같이 쓴다.
 */
final class AiCheck {
    static final String SYSTEM = "연결 확인용 요청입니다. 짧게 답합니다.";
    static final String USER = "\"확인\"이라고만 답해 주세요.";
    /** 모델을 처음 메모리에 올리는 시간을 포함해 기다린다. */
    static final Duration WAIT = Duration.ofMinutes(2);
    private static final int MAX_TOKENS = 256;

    private AiCheck() {
    }

    /** ok, url, model, ms 와 성공이면 answeredModel·토큰 수, 실패면 reason·message. */
    static Map<String, Object> run(LlmClient client, String model) throws InterruptedException {
        Map<String, Object> out = new LinkedHashMap<>();
        long t0 = System.nanoTime();
        out.put("ok", false);
        out.put("url", client.baseUrl());
        out.put("model", model);
        try {
            LlmClient.Result r = client.stream(new LlmClient.Request(model, SYSTEM, USER, MAX_TOKENS, "low"), t -> { });
            out.put("ok", true);
            out.put("answeredModel", r.model());
            out.put("inputTokens", r.inputTokens());
            out.put("outputTokens", r.outputTokens());
        } catch (LlmClient.ApiError e) {
            out.put("reason", "api_" + e.type);
            out.put("message", e.getMessage());
        } catch (IOException e) {
            Assistant.Failure f = Assistant.failure(e, URI.create(client.baseUrl()).getHost());
            out.put("reason", f.reason());
            out.put("message", f.message());
        }
        out.put("ms", (System.nanoTime() - t0) / 1_000_000);
        return out;
    }

    /** java c2j.console.AiCheck --url 주소 [--gov 설정폴더] [--model 모델ID]. 종료 코드: 0 연결됨, 1 실패, 2 설정·입력 오류. */
    public static void main(String[] args) throws Exception {
        Path gov = Path.of("out/governance");
        String url = null;
        String model = null;
        for (int i = 0; i < args.length; i++) {
            if (i + 1 >= args.length) {
                usage("값이 없는 옵션: " + args[i]);
            }
            switch (args[i]) {
                case "--gov" -> gov = Path.of(args[++i]);
                case "--url" -> url = args[++i];
                case "--model" -> model = args[++i];
                default -> usage("모르는 옵션: " + args[i]);
            }
        }
        if (url == null) {
            usage("--url 이 필요합니다.");
        }
        AiServer ai = null;
        LlmClient c = null;
        try {
            if (URI.create(url).getHost() == null) {
                usage("주소 형식이 올바르지 않습니다: " + url);
            }
            ai = Files.exists(gov.resolve(AiServer.FILE)) ? AiServer.load(gov) : AiServer.defaults();
            c = ai.client(System::getenv, WAIT);
        } catch (IllegalArgumentException e) {
            usage(e.getMessage());
        }
        if (c == null) {
            usage(ai.unavailableReason());
        }
        Map<String, Object> r = run(c.withBaseUrl(url), model != null ? model : ai.models().get(0).id());
        System.out.println("주소: " + r.get("url") + "\n형식: " + ai.format() + "\n모델: " + r.get("model"));
        if (Boolean.TRUE.equals(r.get("ok"))) {
            System.out.println("결과: 연결됨 (" + r.get("ms") + "ms, 답한 모델 " + r.get("answeredModel") + ")");
            return;
        }
        System.out.println("결과: 실패 (" + r.get("reason") + ")\n" + r.get("message"));
        System.exit(1);
    }

    private static void usage(String message) {
        System.err.println(message);
        System.err.println("사용법: scripts/ai-check.sh --url 주소 [--gov 설정폴더] [--model 모델ID]");
        System.exit(2);
    }
}
