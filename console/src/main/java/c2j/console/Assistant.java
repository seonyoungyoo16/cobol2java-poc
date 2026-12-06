package c2j.console;

import java.io.IOException;
import java.net.URI;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * AI 검토: 프로그램 하나의 원본 COBOL·변환 Java(또는 막는 구문)를 LLM에 보내 의견을 받는다.
 * 결과는 참고 의견일 뿐이며 코드에 자동 반영하지 않는다. 반영한 코드는 동등성 검증을 다시 통과해야 한다.
 * 받은 결과는 out/assist/&lt;프로그램&gt;/&lt;작업&gt;.json 에 저장해 다시 열 때 비용 없이 보여 준다.
 */
public final class Assistant {

    /** 고를 수 있는 모델. */
    public record Model(String id, String label, String provider, String note, String effort) {
    }

    static final List<Model> MODELS = List.of(
            new Model("claude-opus-5-5", "Claude Opus 5.5", "Anthropic", "정확도 우선", "high"),
            new Model("claude-sonnet-5-5", "Claude Sonnet 5.5", "Anthropic", "빠른 응답", "high"));
    static final String DEFAULT_MODEL = "claude-opus-5-5";
    static final int MAX_TOKENS = 64000;

    /** 호출 중복·잘못된 입력. HTTP 409/400 으로 바뀐다. */
    public static final class Rejected extends RuntimeException {
        public final int status;

        Rejected(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    private final Workspace ws;
    private final ClaudeClient claude;
    private final Path dir;
    private final Set<String> running = ConcurrentHashMap.newKeySet();

    public Assistant(Workspace ws, ClaudeClient claude, Path dir) {
        this.ws = ws;
        this.claude = claude;
        this.dir = dir;
    }

    ClaudeClient client() {
        return claude;
    }

    public boolean available() {
        return claude != null && dir != null;
    }

    static String task(Workspace.Source s) {
        return s.java() != null ? "review" : "blockers";
    }

    static String taskLabel(String task) {
        return task.equals("review") ? "변환본 검토" : "막는 구문 해설";
    }

    /** 화면이 처음 열 때 보는 정보: 모델 목록, 사용 가능 여부, 저장된 결과. */
    public Map<String, Object> info(String id) throws IOException {
        Workspace.Source s = ws.source(id);
        String task = task(s);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("program", id);
        out.put("task", task);
        out.put("taskLabel", taskLabel(task));
        out.put("available", available());
        if (!available()) {
            out.put("unavailableReason", "ANTHROPIC_API_KEY 환경변수가 없어 Claude를 쓸 수 없습니다. 환경변수를 설정한 뒤 콘솔 서버를 다시 시작해 주세요.");
        }
        List<Map<String, Object>> models = new ArrayList<>();
        for (Model m : MODELS) {
            Map<String, Object> mm = new LinkedHashMap<>();
            mm.put("id", m.id());
            mm.put("label", m.label());
            mm.put("provider", m.provider());
            mm.put("note", m.note());
            mm.put("default", m.id().equals(DEFAULT_MODEL));
            models.add(mm);
        }
        out.put("models", models);
        out.put("running", running.contains(id));
        Map<String, Object> saved = saved(id, task);
        if (saved != null) {
            saved.put("stale", !hash(s).equals(saved.get("sourceHash")));
        }
        out.put("saved", saved);
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> saved(String id, String task) throws IOException {
        if (dir == null) {
            return null;
        }
        Path f = dir.resolve(id).resolve(task + ".json");
        if (!Files.isRegularFile(f)) {
            return null;
        }
        return (Map<String, Object>) Json.parse(Files.readString(f, StandardCharsets.UTF_8));
    }

    /**
     * 검토를 실행하고 진행 상황을 emit 으로 흘려보낸다.
     * {type:start} → {type:delta,text}* → {type:done,result} 또는 {type:error,message}.
     */
    public void run(String id, String modelId, Consumer<Map<String, Object>> emit) throws IOException, InterruptedException {
        run(id, modelId, emit, claude);
    }

    /** 보낼 내용: 파일 목록·크기와 실제 요청 본문(system + user)의 SHA-256. 화면이 전송 전에 보여 주고 같은 값으로 확인한다. */
    public Map<String, Object> payload(String id) throws IOException {
        Workspace.Source s = ws.source(id);
        List<Map<String, Object>> files = new ArrayList<>();
        files.add(Map.of("name", s.file(), "bytes", (long) s.cobol().getBytes(StandardCharsets.ISO_8859_1).length));
        s.copybooks().forEach((k, v) -> files.add(Map.of("name", k, "bytes", (long) v.getBytes(StandardCharsets.ISO_8859_1).length)));
        if (s.java() != null) {
            files.add(Map.of("name", s.javaFile(), "bytes", (long) s.java().getBytes(StandardCharsets.UTF_8).length));
        }
        String body = SYSTEM + "\0" + prompt(s);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("files", files);
        out.put("bytes", (long) body.getBytes(StandardCharsets.UTF_8).length);
        out.put("sha256", AuditLog.sha256(body));
        return out;
    }

    /** 연결 실패의 원인. transmitted=false 면 요청 본문이 이 PC 밖으로 나가지 않았다. */
    record Failure(String reason, String message, boolean transmitted) {
    }

    /** 연결 단계 예외를 화면에 보여 줄 원인으로 바꾼다. 주소 풀이·연결 거부·연결 시간 초과는 본문을 보내기 전이다. */
    static Failure failure(IOException e, String host) {
        String gw = "AI 게이트웨이(" + host + ")";
        if (causedBy(e, java.net.UnknownHostException.class, java.nio.channels.UnresolvedAddressException.class)) {
            return new Failure("unknown_host", gw + " 주소를 찾을 수 없습니다. 이 PC에서 쓸 수 있는 게이트웨이인지 보안관리자에게 확인해 주세요.", false);
        }
        if (causedBy(e, java.net.http.HttpConnectTimeoutException.class)) {
            return new Failure("connect_timeout", gw + "가 응답하지 않아 연결하지 못했습니다.", false);
        }
        if (causedBy(e, javax.net.ssl.SSLException.class)) {
            return new Failure("tls", gw + "와 보안 연결(TLS)을 맺지 못했습니다. 인증서 설정을 확인해 주세요.", false);
        }
        if (causedBy(e, java.net.http.HttpTimeoutException.class)) {
            return new Failure("timeout", gw + "의 응답이 제한 시간을 넘었습니다.", true);
        }
        if (causedBy(e, java.net.ConnectException.class)) {
            return new Failure("connection_refused", gw + "에 연결할 수 없습니다. 게이트웨이가 켜져 있는지 확인해 주세요.", false);
        }
        return new Failure("connection_lost", gw + "와의 연결이 도중에 끊겼습니다. 잠시 후 다시 시도해 주세요.", true);
    }

    @SafeVarargs
    private static boolean causedBy(Throwable e, Class<? extends Throwable>... types) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            for (Class<? extends Throwable> c : types) {
                if (c.isInstance(t)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** client 로 보낸다(정책이 정한 게이트웨이 주소). */
    public void run(String id, String modelId, Consumer<Map<String, Object>> emit, ClaudeClient client) throws IOException, InterruptedException {
        if (!available() || client == null) {
            throw new Rejected(503, "ANTHROPIC_API_KEY 환경변수가 없어 Claude를 쓸 수 없습니다.");
        }
        Model model = MODELS.stream().filter(m -> m.id().equals(modelId)).findFirst()
                .orElseThrow(() -> new Rejected(400, "지원하지 않는 모델입니다: " + modelId));
        Workspace.Source s = ws.source(id);
        if (!running.add(id)) {
            throw new Rejected(409, "이 프로그램의 검토가 이미 진행 중입니다.");
        }
        try {
            String task = task(s);
            emit.accept(Map.of("type", "start", "model", model.id(), "modelLabel", model.label(), "task", task));
            long t0 = System.nanoTime();
            ClaudeClient.Result r;
            try {
                r = client.stream(new ClaudeClient.Request(model.id(), SYSTEM, prompt(s), MAX_TOKENS, model.effort()),
                        t -> emit.accept(Map.of("type", "delta", "text", t)));
            } catch (ClaudeClient.ApiError e) {
                emit.accept(Map.of("type", "error", "message", e.getMessage(), "reason", "api_" + e.type, "transmitted", true));
                return;
            } catch (IOException e) {
                Failure f = failure(e, URI.create(client.baseUrl()).getHost());
                emit.accept(Map.of("type", "error", "message", f.message(), "reason", f.reason(), "transmitted", f.transmitted()));
                return;
            }
            if ("refusal".equals(r.stopReason())) {
                emit.accept(Map.of("type", "error", "message", "Claude가 이 요청에 답하지 않았습니다."
                        + (r.refusalCategory() != null ? " (" + r.refusalCategory() + ")" : "")));
                return;
            }
            Map<String, Object> rec = new LinkedHashMap<>();
            rec.put("program", id);
            rec.put("task", task);
            rec.put("taskLabel", taskLabel(task));
            rec.put("model", r.model() != null ? r.model() : model.id());
            rec.put("modelLabel", model.label());
            rec.put("requestedModel", model.id());
            rec.put("createdAt", Instant.now().toString());
            rec.put("seconds", Math.round((System.nanoTime() - t0) / 1e8) / 10.0);
            rec.put("stopReason", r.stopReason());
            rec.put("truncated", "max_tokens".equals(r.stopReason()));
            rec.put("inputTokens", r.inputTokens());
            rec.put("outputTokens", r.outputTokens());
            rec.put("cacheReadTokens", r.cacheReadTokens());
            rec.put("sourceHash", hash(s));
            rec.put("text", r.text());
            save(id, task, rec);
            Map<String, Object> done = new LinkedHashMap<>(rec);
            done.put("stale", false);
            emit.accept(Map.of("type", "done", "result", done));
        } catch (UncheckedIOException e) {
            // 화면 연결이 끊겼다: 받은 내용은 버린다
        } finally {
            running.remove(id);
        }
    }

    private void save(String id, String task, Map<String, Object> rec) throws IOException {
        Path d = dir.resolve(id);
        Files.createDirectories(d);
        Path tmp = d.resolve(task + ".json.tmp");
        Files.writeString(tmp, Json.write(rec), StandardCharsets.UTF_8);
        Files.move(tmp, d.resolve(task + ".json"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    static String hash(Workspace.Source s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(s.cobol().getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(String.valueOf(s.java()).getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(String.join("\n", s.blockers()).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------- 프롬프트

    static final String SYSTEM = """
            당신은 메인프레임 COBOL 배치를 Java 21로 옮기는 프로젝트의 검토 담당 시니어 엔지니어입니다.
            이 프로젝트의 변환기는 규칙 기반이며, 변환한 Java는 같은 입력 파일로 원본 COBOL(GnuCOBOL)과 함께 실행해
            출력 파일이 바이트 단위로 같을 때만 반영합니다. 당신의 의견은 사람이 검토할 참고 자료이며 자동으로 반영되지 않습니다.

            원칙
            - 동작이 같다고 단정하지 않습니다. 동등성은 실행 비교로만 판단합니다. 당신은 비교 데이터가 놓쳤을 수 있는 경로를 찾습니다.
            - 위치는 제공된 줄 번호로만 가리키고 반드시 "COBOL 123행", "Java 45행" 형식으로 씁니다. 범위는 "COBOL 120~126행"처럼 씁니다.
            - 소스에서 확인할 수 없는 내용은 추측하지 말고 "확인 필요"라고 적습니다.
            - 원본 COBOL의 의미(자릿수, 부호, 반올림/절사, 파일 상태 코드, 문자 집합, 공백 채움)를 기준으로 판단합니다.
            - 한국어로, 짧고 구체적으로 씁니다. 형식은 마크다운의 ## 제목, - 목록, `코드`, ```java 코드 블록```만 씁니다. 표는 쓰지 않습니다.
            """;

    static String prompt(Workspace.Source s) {
        StringBuilder sb = new StringBuilder();
        sb.append("프로그램: ").append(s.id()).append(" (").append(s.file()).append(")\n\n");
        sb.append("<cobol file=\"").append(s.file()).append("\">\n").append(numbered(s.cobol())).append("</cobol>\n\n");
        for (Map.Entry<String, String> c : s.copybooks().entrySet()) {
            sb.append("<copybook file=\"").append(c.getKey()).append("\">\n").append(c.getValue());
            if (!c.getValue().endsWith("\n")) {
                sb.append('\n');
            }
            sb.append("</copybook>\n\n");
        }
        if (s.java() != null) {
            sb.append("<java file=\"").append(s.javaFile()).append("\">\n").append(numbered(s.java())).append("</java>\n\n");
            sb.append("""
                    위 Java는 규칙 기반 변환기가 만든 것입니다. 각 문장 앞의 "// 파일:줄 동사" 주석이 원본 위치입니다.
                    다음 순서로 검토해 주세요.

                    ## 요약
                    프로그램이 하는 일과 변환본의 전반적인 상태를 3줄 이내로.

                    ## 동작이 달라질 수 있는 지점
                    원본과 결과가 달라질 수 있는 곳을 위험이 큰 순서로 최대 7개. 항목마다 원본 위치, Java 위치, 왜 달라질 수 있는지,
                    어떤 입력이면 드러나는지 적습니다. 문제가 없다고 판단한 영역은 한 줄로 묶어 적습니다.

                    ## 읽기 쉬운 코드로 다듬기
                    동작을 바꾸지 않고 이름·구조를 다듬는 제안 최대 5개. 바뀌는 Java 위치와 짧은 코드 예시를 붙입니다.

                    ## 추가하면 좋은 검증 데이터
                    위 위험 지점을 실제 실행 비교로 확인할 수 있는 입력 레코드 조건을 목록으로.
                    """);
        } else {
            sb.append("<blockers>\n");
            for (String b : s.blockers()) {
                sb.append("- ").append(b).append('\n');
            }
            sb.append("</blockers>\n\n");
            sb.append("""
                    변환기가 위 구문 때문에 이 프로그램의 Java 코드를 만들지 않았습니다. 각 항목은 "파일:줄 [구분] 설명" 형식입니다.
                    다음 순서로 정리해 주세요.

                    ## 요약
                    프로그램이 하는 일과 변환을 막는 원인을 3줄 이내로.

                    ## 막는 구문별 해설
                    항목(또는 같은 원인끼리 묶은 항목)마다 원본 위치, 원본 COBOL에서의 의미, Java로 옮길 때의 처리 방법(짧은 코드 예시),
                    변환기에 추가할 규칙, 동등성 검증에서 특히 확인할 점을 적습니다.

                    ## 진행 순서
                    변환기 보완 작업을 효과가 큰 순서로 정리합니다. 다른 프로그램에도 쓰일 법한 규칙이면 그렇게 표시합니다.
                    """);
        }
        return sb.toString();
    }

    private static String numbered(String text) {
        String[] lines = text.replace("\r", "").split("\n", -1);
        int n = lines.length;
        if (n > 0 && lines[n - 1].isEmpty()) {
            n--;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(String.format("%5d| ", i + 1)).append(lines[i]).append('\n');
        }
        return sb.toString();
    }
}
