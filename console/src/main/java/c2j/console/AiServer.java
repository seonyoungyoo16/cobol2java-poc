package c2j.console;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.function.UnaryOperator;

/**
 * AI 서버 설정(ai-server.properties): 서버 형식, 키를 읽을 환경변수, 사내 인증서, 모델 목록.
 * 어디로 보낼지(주소)와 보내도 되는지는 여기서 정하지 않는다. 그것은 보안관리자의 AI 정책(Governance)이 정한다.
 */
public record AiServer(String format, String provider, String keyEnv, Path caFile, int maxTokens, Duration timeout,
                       List<Assistant.Model> models) {
    static final String FILE = "ai-server.properties";
    static final String ANTHROPIC = "anthropic";
    static final String OPENAI = "openai";
    private static final int OPENAI_MAX_TOKENS = 8192;

    static final String TEMPLATE = """
            # AI 서버 연결. 바꾼 뒤 콘솔 서버를 다시 시작한다. 설명: docs/ai-server.md
            # 보낼 주소와 허용 여부는 여기가 아니라 AI 정책(보안관리자)과 governance.properties 의 ai.hosts 가 정한다.

            # 서버 형식: anthropic = /v1/messages, openai = /v1/chat/completions (vLLM, Ollama, 사내 LLM 게이트웨이)
            format=anthropic
            # 화면에 보일 제공처 이름
            provider=Anthropic
            # 키를 읽을 환경변수의 이름. 키 값을 적지 않는다. 키가 필요 없는 서버면 비워 둔다.
            key.env=ANTHROPIC_API_KEY
            # 사내 인증기관 인증서(PEM) 경로. 폴더 구분은 / 로 쓴다. 비우면 Java 기본 신뢰 목록만 쓴다.
            ca.file=
            # 답변 최대 길이(토큰)와 답변이 시작될 때까지 기다리는 시간(분)
            max.tokens=64000
            timeout.minutes=10
            # 모델: 모델 ID | 화면 이름 | 설명. 1번이 기본값이다.
            model.1=claude-opus-5-5 | Claude Opus 5.5 | 정확도 우선
            model.2=claude-sonnet-5-5 | Claude Sonnet 5.5 | 빠른 응답
            """;

    /** 설정 파일이 없을 때와 같은 값: Claude, ANTHROPIC_API_KEY. */
    static AiServer defaults() {
        return new AiServer(ANTHROPIC, "Anthropic", "ANTHROPIC_API_KEY", null, Assistant.MAX_TOKENS, Duration.ofMinutes(10), Assistant.MODELS);
    }

    /** dir 의 설정을 읽는다. 없으면 기본값으로 만들어 둔다. 잘못된 설정이면 무엇을 고칠지 적은 IllegalArgumentException. */
    static AiServer load(Path dir) throws IOException {
        Path f = dir.resolve(FILE);
        if (!Files.exists(f)) {
            Files.writeString(f, TEMPLATE, StandardCharsets.UTF_8);
        }
        Properties p = new Properties();
        try (var r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            p.load(r);
        }
        return parse(p);
    }

    static AiServer parse(Properties p) {
        String format = get(p, "format", ANTHROPIC);
        if (!format.equals(ANTHROPIC) && !format.equals(OPENAI)) {
            throw bad("format 은 anthropic 또는 openai 입니다: " + format);
        }
        boolean openai = format.equals(OPENAI);
        String keyEnv = get(p, "key.env", "");
        if (!keyEnv.isEmpty() && !keyEnv.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            // 키 값을 잘못 적었을 수 있으므로 적힌 내용은 메시지에 넣지 않는다
            throw bad("key.env 에는 키 값이 아니라 환경변수 이름을 적습니다.");
        }
        String ca = get(p, "ca.file", "");
        Path caFile = ca.isEmpty() ? null : Path.of(ca);
        if (caFile != null && !Files.isRegularFile(caFile)) {
            throw bad("ca.file 을 찾을 수 없습니다: " + ca + " (폴더 구분은 / 로 씁니다)");
        }
        List<Assistant.Model> models = new ArrayList<>();
        HashSet<String> ids = new HashSet<>();
        String provider = get(p, "provider", openai ? "사내 AI 서버" : "Anthropic");
        for (int i = 1; !get(p, "model." + i, "").isEmpty(); i++) {
            String[] c = get(p, "model." + i, "").split("\\|", -1);
            String id = c[0].trim();
            if (id.isEmpty() || !ids.add(id)) {
                throw bad("model." + i + " 의 모델 ID 가 비었거나 앞에서 이미 쓴 이름입니다.");
            }
            models.add(new Assistant.Model(id, c.length > 1 && !c[1].isBlank() ? c[1].trim() : id, provider,
                    c.length > 2 ? c[2].trim() : "", "high"));
        }
        if (models.isEmpty()) {
            throw bad("model.1 에 쓸 모델을 적어 주세요. 예: model.1=모델ID | 화면 이름 | 설명");
        }
        return new AiServer(format, provider, keyEnv.isEmpty() ? null : keyEnv, caFile,
                positive(p, "max.tokens", openai ? OPENAI_MAX_TOKENS : Assistant.MAX_TOKENS),
                Duration.ofMinutes(positive(p, "timeout.minutes", 10)), List.copyOf(models));
    }

    private static String get(Properties p, String k, String def) {
        return p.getProperty(k, def).trim();
    }

    private static int positive(Properties p, String k, int def) {
        String v = get(p, k, "");
        try {
            int n = v.isEmpty() ? def : Integer.parseInt(v);
            if (n > 0) {
                return n;
            }
        } catch (NumberFormatException ignored) {
            // 아래에서 알린다
        }
        throw bad(k + " 는 1 이상의 숫자입니다: " + v);
    }

    private static IllegalArgumentException bad(String message) {
        return new IllegalArgumentException(FILE + ": " + message);
    }

    List<String> modelIds() {
        return models.stream().map(Assistant.Model::id).toList();
    }

    /** 정책을 처음 열 때 채워 둘 주소. */
    String defaultUrl(String host) {
        return "https://" + host + (format.equals(ANTHROPIC) ? "/anthropic" : "/v1");
    }

    /** 키를 읽지 못해 쓸 수 없을 때 화면에 보일 안내. */
    String unavailableReason() {
        return keyEnv + " 환경변수가 없어 AI 서버(" + provider + ")를 쓸 수 없습니다. 환경변수를 설정한 뒤 콘솔 서버를 다시 시작해 주세요.";
    }

    /** 키가 필요한데 환경변수가 없으면 null. 보낼 주소는 호출할 때 정책의 주소로 바꾼다(withBaseUrl). */
    LlmClient client(UnaryOperator<String> env) {
        return client(env, timeout);
    }

    LlmClient client(UnaryOperator<String> env, Duration wait) {
        String key = keyEnv == null ? null : env.apply(keyEnv);
        if (keyEnv != null && (key == null || key.isBlank())) {
            return null;
        }
        key = key == null ? null : key.trim();
        HttpClient.Builder b = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15));
        if (caFile != null) {
            b.sslContext(trusting(caFile));
        }
        return format.equals(OPENAI) ? new OpenAiClient("", key, b.build(), wait) : new ClaudeClient("", key, b.build(), wait);
    }

    /** Java 기본 신뢰 목록에 사내 인증기관을 더한다. 인증서 검증을 끄는 설정은 두지 않는다. */
    private static SSLContext trusting(Path pem) {
        try (InputStream in = Files.newInputStream(pem)) {
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            int n = 0;
            TrustManagerFactory base = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            base.init((KeyStore) null);
            for (TrustManager t : base.getTrustManagers()) {
                if (t instanceof X509TrustManager x) {
                    for (X509Certificate c : x.getAcceptedIssuers()) {
                        ks.setCertificateEntry("base-" + n++, c);
                    }
                }
            }
            int before = n;
            for (Certificate c : CertificateFactory.getInstance("X.509").generateCertificates(in)) {
                ks.setCertificateEntry("corp-" + n++, c);
            }
            if (n == before) {
                throw bad("ca.file 에 인증서가 없습니다: " + pem);
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, tmf.getTrustManagers(), null);
            return ctx;
        } catch (IOException | GeneralSecurityException e) {
            throw bad("ca.file 을 PEM 인증서로 읽지 못했습니다: " + pem);
        }
    }
}
