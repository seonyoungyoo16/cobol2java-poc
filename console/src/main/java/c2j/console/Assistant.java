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

    /** 고를 수 있는 모델. 목록은 AI 서버 설정(AiServer)에서 오고, MODELS 는 설정 파일의 기본값이다. */
    public record Model(String id, String label, String provider, String note, String effort) {
    }

    static final List<Model> MODELS = List.of(
            new Model("claude-opus-5-5", "Claude Opus 5.5", "Anthropic", "정확도 우선", "high"),
            new Model("claude-sonnet-5-5", "Claude Sonnet 5.5", "Anthropic", "빠른 응답", "high"));
    static final int MAX_TOKENS = 64000;

    /** 호출 중복·잘못된 입력. HTTP 409/400 으로 바뀐다. */
    public static final class Rejected extends RuntimeException {
        public final int status;

        Rejected(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    /** 검토 요청에 함께 보내는 런타임 규칙 문서와 검증 입력 설명 (프로젝트 루트 기준). */
    static final String RULES_FILE = "docs/runtime-rules.md";
    static final String DATASETS_FILE = "test-data/datasets.tsv";

    private final Workspace ws;
    private final LlmClient client;
    private final AiServer server;
    private final Path dir;
    private final Path root;
    private final Set<String> running = ConcurrentHashMap.newKeySet();

    /** 런타임 규칙·검증 입력 설명 없이 (소스와 검증 기록만). */
    public Assistant(Workspace ws, LlmClient client, Path dir) {
        this(ws, client, dir, null);
    }

    /** root: 프로젝트 루트. RULES_FILE·DATASETS_FILE 을 여기서 읽는다. */
    public Assistant(Workspace ws, LlmClient client, Path dir, Path root) {
        this(ws, client, dir, root, AiServer.defaults());
    }

    /** server: 모델 목록과 답변 길이. client 가 null 이면 키가 없어 쓸 수 없는 상태다. */
    public Assistant(Workspace ws, LlmClient client, Path dir, Path root, AiServer server) {
        this.ws = ws;
        this.client = client;
        this.server = server;
        this.dir = dir;
        this.root = root;
    }

    LlmClient client() {
        return client;
    }

    public boolean available() {
        return client != null && dir != null;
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
            out.put("unavailableReason", server.unavailableReason());
        }
        List<Map<String, Object>> models = new ArrayList<>();
        for (Model m : server.models()) {
            Map<String, Object> mm = new LinkedHashMap<>();
            mm.put("id", m.id());
            mm.put("label", m.label());
            mm.put("provider", m.provider());
            mm.put("note", m.note());
            mm.put("default", m.id().equals(server.models().get(0).id()));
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
        run(id, modelId, emit, client);
    }

    /**
     * 한 번의 검토 요청에 보낼 내용. 미리보기에 보여 준 해시와 실제 전송 본문이 같은 객체에서 나오므로,
     * 확인한 뒤 검증 기록이나 소스가 바뀌어도 확인한 것과 다른 내용이 나가지 않는다.
     */
    public record Prepared(Workspace.Source source, String user, List<Map<String, Object>> files, long bytes, String sha256) {
    }

    /** 보낼 내용을 만든다: 런타임 규칙 → 검증 기록 → 원본·카피북·변환본 → 작업 지시. */
    public Prepared prepare(String id) throws IOException {
        Workspace.Source s = ws.source(id);
        String rules = rules();
        String verification = verification(s);
        List<Map<String, Object>> files = new ArrayList<>();
        if (rules != null) {
            files.add(file(RULES_FILE, "rules", rules.getBytes(StandardCharsets.UTF_8).length));
        }
        if (verification != null) {
            files.add(file("검증 기록 요약 (" + s.id() + ", " + verificationRuns(s.id()) + "건)", "verification",
                    verification.getBytes(StandardCharsets.UTF_8).length));
        }
        files.add(file(s.file(), "cobol", s.cobol().getBytes(StandardCharsets.ISO_8859_1).length));
        s.copybooks().forEach((k, v) -> files.add(file(k, "copybook", v.getBytes(StandardCharsets.ISO_8859_1).length)));
        if (s.java() != null) {
            files.add(file(s.javaFile(), "java", s.java().getBytes(StandardCharsets.UTF_8).length));
        }
        String user = prompt(s, rules, verification);
        String body = SYSTEM + "\0" + user;
        return new Prepared(s, user, List.copyOf(files), body.getBytes(StandardCharsets.UTF_8).length, AuditLog.sha256(body));
    }

    private static Map<String, Object> file(String name, String kind, long bytes) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("kind", kind);
        m.put("bytes", bytes);
        return m;
    }

    /** 보낼 내용: 파일 목록·크기와 실제 요청 본문(system + user)의 SHA-256. 화면이 전송 전에 보여 주고 같은 값으로 확인한다. */
    public Map<String, Object> payload(String id) throws IOException {
        Prepared p = prepare(id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("files", p.files());
        out.put("bytes", p.bytes());
        out.put("sha256", p.sha256());
        return out;
    }

    /** 런타임 규칙 문서. 루트가 없거나 파일이 없으면 null. */
    String rules() throws IOException {
        if (root == null) {
            return null;
        }
        Path f = root.resolve(RULES_FILE);
        return Files.isRegularFile(f) ? Files.readString(f, StandardCharsets.UTF_8).replace("\r", "") : null;
    }

    /** 검증 입력 폴더 → 설명 (test-data/datasets.tsv). */
    private Map<String, String> datasetNotes() throws IOException {
        Map<String, String> m = new LinkedHashMap<>();
        if (root == null) {
            return m;
        }
        Path f = root.resolve(DATASETS_FILE);
        if (!Files.isRegularFile(f)) {
            return m;
        }
        for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
            int tab = line.indexOf('\t');
            if (!line.startsWith("#") && tab > 0) {
                m.put(line.substring(0, tab).trim(), line.substring(tab + 1).trim());
            }
        }
        return m;
    }

    private long verificationRuns(String id) throws IOException {
        return ws.runsOf(id).size();
    }

    /**
     * 이 프로그램의 동등성 검증 기록 요약. 데이터 내용은 넣지 않는다: 데이터셋 이름과 설명, 입력 파일 이름·크기,
     * 파일 명세, 산출물별 레코드 수·일치 여부, 반환 코드, 실행에 쓴 Java가 지금 변환본과 같은지.
     * 기록이 없으면 그 사실을 적은 문장 하나 (변환본이 없는 프로그램이면 null).
     */
    @SuppressWarnings("unchecked")
    String verification(Workspace.Source s) throws IOException {
        if (s.java() == null) {
            return null;
        }
        Map<String, String> notes = datasetNotes();
        String currentSha = AuditLog.sha256(s.java().getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (Map<String, Object> sum : ws.runsOf(s.id())) {
            String prog = (String) sum.get("program");
            String ds = (String) sum.get("dataset");
            Map<String, Object> run = ws.run(prog, ds);
            n++;
            sb.append("### 데이터셋 ").append(ds).append('\n');
            String dir = (String) run.get("inputDir");
            if (dir != null) {
                sb.append("- 입력: ").append(dir);
                String note = notes.get(dir);
                sb.append(note != null ? " — " + note : "").append('\n');
            }
            if (run.get("missing") != null) {
                sb.append("- 실행 전에 지운 파일(DD): ").append(run.get("missing")).append(" (파일 없음 경로 확인)\n");
            }
            if (sum.get("calledBy") != null) {
                sb.append("- 호출 프로그램: ").append(prog).append(" (이 프로그램을 CALL 로 실행, 같은 변환기로 함께 변환해 원본과 비교)\n");
            }
            if (run.get("driver") != null) {
                sb.append("- 호출 드라이버: ").append(run.get("driver")).append(" (이 프로그램을 CALL 로 실행)\n");
            }
            List<Map<String, Object>> inputs = (List<Map<String, Object>>) run.get("inputs");
            if (!inputs.isEmpty()) {
                sb.append("- 입력 파일: ");
                for (int i = 0; i < inputs.size(); i++) {
                    sb.append(i > 0 ? ", " : "").append(inputs.get(i).get("name")).append(' ').append(inputs.get(i).get("bytes")).append("B");
                }
                sb.append('\n');
            }
            for (Map<String, Object> f : (List<Map<String, Object>>) run.get("files")) {
                sb.append("- 파일 ").append(f.get("name")).append(" (DD ").append(f.get("dd")).append("): ")
                        .append(f.get("organization")).append(", ACCESS ").append(f.get("access"))
                        .append(", 레코드 ").append(f.get("recordLength")).append("B");
                if (!"-".equals(f.get("key"))) {
                    sb.append(", 주 키 ").append(f.get("key"));
                }
                if (!"-".equals(f.get("alternateKeys"))) {
                    sb.append(", 보조 키 ").append(f.get("alternateKeys"));
                }
                sb.append(", OPEN ").append(f.get("open")).append('\n');
            }
            sb.append("- 결과: ").append(Boolean.TRUE.equals(run.get("allSame")) ? "모든 산출물 바이트 일치"
                    : "INTENDED".equals(run.get("verdict")) ? "의도한 차이 (다른 곳이 모두 문서화된 규칙으로 설명됨)" : "불일치 있음");
            if (run.get("rc") != null) {
                sb.append(", 반환 코드 ").append(run.get("rc"));
            }
            sb.append('\n');
            for (Map<String, Object> a : (List<Map<String, Object>>) run.get("artifactDetails")) {
                if ("rc.txt".equals(a.get("file"))) {
                    continue;
                }
                sb.append("  - ").append(a.get("file")).append(": ").append(a.get("records")).append("레코드, ")
                        .append(Boolean.TRUE.equals(a.get("same")) ? "일치" : a.get("intended") instanceof Map<?, ?> i
                                ? "의도한 차이 (규칙 " + i.get("rule") + " " + i.get("title") + ", " + i.get("lines") + "줄)"
                                : "불일치 (레코드 " + a.get("diffRecord") + ")").append('\n');
            }
            String sha = ws.runJavaSha(prog, ds, s.id());
            sb.append("- 실행한 Java: ").append(sha == null ? "확인 불가" : sha.equals(currentSha)
                    ? "지금 변환본과 같음" : "지금 변환본과 다름 (변환본이 바뀐 뒤 다시 실행하지 않음)").append('\n');
            sb.append('\n');
        }
        if (n == 0) {
            return "이 프로그램은 아직 원본과 실행 비교를 하지 않았습니다.\n";
        }
        return "원본 COBOL(GnuCOBOL 3.1.2 -fsign=EBCDIC)과 변환 Java를 같은 입력으로 실행해 SYSOUT·출력 파일·반환 코드를 바이트 단위로 비교한 기록입니다."
                + " 입력 데이터 내용은 보내지 않습니다. 레코드 수는 비교한 산출물 기준입니다. stderr는 비교하지 않습니다.\n\n" + sb;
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
    public void run(String id, String modelId, Consumer<Map<String, Object>> emit, LlmClient client) throws IOException, InterruptedException {
        run(prepare(id), modelId, emit, client);
    }

    /** 미리 만든 내용(prepare)을 그대로 보낸다. 미리보기에서 확인한 해시와 같은 본문이 나간다. */
    public void run(Prepared req, String modelId, Consumer<Map<String, Object>> emit, LlmClient client) throws IOException, InterruptedException {
        if (!available() || client == null) {
            throw new Rejected(503, server.unavailableReason());
        }
        Model model = server.models().stream().filter(m -> m.id().equals(modelId)).findFirst()
                .orElseThrow(() -> new Rejected(400, "지원하지 않는 모델입니다: " + modelId));
        Workspace.Source s = req.source();
        String id = s.id();
        if (!running.add(id)) {
            throw new Rejected(409, "이 프로그램의 검토가 이미 진행 중입니다.");
        }
        try {
            String task = task(s);
            emit.accept(Map.of("type", "start", "model", model.id(), "modelLabel", model.label(), "task", task));
            long t0 = System.nanoTime();
            LlmClient.Result r;
            try {
                r = client.stream(new LlmClient.Request(model.id(), SYSTEM, req.user(), server.maxTokens(), model.effort()),
                        t -> emit.accept(Map.of("type", "delta", "text", t)));
            } catch (LlmClient.ApiError e) {
                emit.accept(Map.of("type", "error", "message", e.getMessage(), "reason", "api_" + e.type, "transmitted", true));
                return;
            } catch (IOException e) {
                Failure f = failure(e, URI.create(client.baseUrl()).getHost());
                emit.accept(Map.of("type", "error", "message", f.message(), "reason", f.reason(), "transmitted", f.transmitted()));
                return;
            }
            if ("refusal".equals(r.stopReason())) {
                emit.accept(Map.of("type", "error", "message", "AI가 이 요청에 답하지 않았습니다."
                        + (r.refusalCategory() != null ? " (" + r.refusalCategory() + ")" : "")));
                return;
            }
            if (r.text().isBlank()) {
                emit.accept(Map.of("type", "error", "message", "AI 서버가 빈 답변을 보냈습니다. 검토 결과로 저장하지 않았습니다."
                        + ("max_tokens".equals(r.stopReason()) ? " 답변 최대 길이(max.tokens)를 늘려 주세요." : ""), "reason", "empty", "transmitted", true));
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
            rec.put("requestSha256", req.sha256());
            rec.put("sentFiles", req.files().stream().map(f -> f.get("name")).toList());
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
            - 원본 COBOL의 의미(자릿수, 부호, 반올림/절사, 파일 상태 코드, 문자 집합, 공백 채움)를 기준으로 판단합니다.
            - 한국어로, 짧고 구체적으로 씁니다. 형식은 마크다운의 ## 제목, - 목록, `코드`, ```java 코드 블록```만 씁니다. 표는 쓰지 않습니다.

            함께 받는 자료
            - <runtime_rules>는 변환된 Java가 쓰는 런타임(c2j.rt)이 실제로 하는 동작과 각 규칙의 확인 상태입니다.
              Java 코드의 Cob.move, NumericField.set, IndexedFile.read 같은 호출이 어떻게 동작하는지는 이 규칙으로 판단하고,
              근거로 규칙 번호(예: RT-17)를 적습니다. 규칙에 적힌 동작은 "확인 필요"로 남기지 않습니다.
            - <verification>은 이 프로그램을 원본과 실제로 실행 비교한 기록입니다. 어떤 입력으로 어떤 경로를 지나 무엇이 일치했는지 보여 줍니다.
            - 규칙의 상태가 "실행 비교"이거나 이 프로그램의 검증 기록이 이미 지난 경로는 위험 지점으로 올리지 않고, 확인된 영역에 근거와 함께 묶어 적습니다.
            - 위험 지점은 규칙이 "의도한 차이"나 "미검증"이고 이 프로그램이 그 경로를 지날 수 있는 곳, 또는 규칙과 검증 기록 어디에도 없는 동작입니다.
            - 규칙·검증 기록·소스 어디에서도 판단할 수 없을 때만 "확인 필요"라고 적고, 무엇을 보면 판단할 수 있는지 함께 적습니다.
            """;

    static String prompt(Workspace.Source s) {
        return prompt(s, null, null);
    }

    /** rules·verification 이 null 이면 그 부분을 넣지 않는다. 긴 자료를 앞에, 작업 지시를 맨 뒤에 둔다. */
    static String prompt(Workspace.Source s, String rules, String verification) {
        StringBuilder sb = new StringBuilder();
        if (rules != null) {
            sb.append("<runtime_rules file=\"").append(RULES_FILE).append("\">\n").append(rules);
            if (!rules.endsWith("\n")) {
                sb.append('\n');
            }
            sb.append("</runtime_rules>\n\n");
        }
        if (verification != null) {
            sb.append("<verification program=\"").append(s.id()).append("\">\n").append(verification);
            if (!verification.endsWith("\n")) {
                sb.append('\n');
            }
            sb.append("</verification>\n\n");
        }
        sb.append("프로그램: ").append(s.id()).append(" (").append(s.file()).append(")\n\n");
        sb.append("<cobol file=\"").append(s.file()).append("\">\n").append(numbered(text(s.cobol()))).append("</cobol>\n\n");
        for (Map.Entry<String, String> c : s.copybooks().entrySet()) {
            String cpy = text(c.getValue());
            sb.append("<copybook file=\"").append(c.getKey()).append("\">\n").append(cpy);
            if (!cpy.endsWith("\n")) {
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
                    원본과 결과가 달라질 수 있는 곳을 위험이 큰 순서로 최대 7개. 항목마다 원본 위치, Java 위치, 관련 규칙 번호,
                    왜 달라질 수 있는지, 어떤 입력이면 드러나는지 적습니다. 검증 기록이 이미 지난 경로는 넣지 않습니다.

                    ## 이미 확인된 영역
                    런타임 규칙이나 검증 기록으로 확인된 동작을 근거(규칙 번호, 데이터셋 이름)와 함께 몇 줄로 묶어 적습니다.

                    ## 읽기 쉬운 코드로 다듬기
                    동작을 바꾸지 않고 이름·구조를 다듬는 제안 최대 5개. 바뀌는 Java 위치와 짧은 코드 예시를 붙입니다.

                    ## 추가하면 좋은 검증 데이터
                    위 위험 지점을 실제 실행 비교로 확인할 수 있는 입력 레코드 조건을 목록으로. 검증 기록에 있는 데이터셋이 이미 다룬 조건은 빼고,
                    파일을 지우거나 비우는 조건처럼 데이터로 만들 수 없는 것은 그렇게 표시합니다.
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

    /**
     * 원본·카피북은 바이트를 그대로 지키려고 ISO-8859-1 로 읽어 둔다. 모델에 보낼 때는 화면과 같이
     * 올바른 UTF-8 이면 풀어서 한글 주석이 깨지지 않게 하고, 아니면 바이트 그대로 둔다.
     */
    static String text(String bytePreserved) {
        return Workspace.displayText(bytePreserved.getBytes(StandardCharsets.ISO_8859_1));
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
