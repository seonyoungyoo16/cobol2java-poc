package c2j.console;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 은행 통제: 계정·역할·세션·AI 외부 전송 정책·감사 기록. 상태는 {@code out/governance/} 아래 파일에 둔다.
 * <ul>
 *   <li>users.json — 비밀번호는 PBKDF2 해시만</li>
 *   <li>audit/audit-YYYYMM.jsonl — {@link AuditLog}</li>
 *   <li>ai-policy.json — 없으면 차단</li>
 *   <li>governance.properties — 세션·잠금·보존 기간·허용 호스트</li>
 * </ul>
 */
public final class Governance {

    public enum Role {
        dev("전환 개발자"), qa("검토자"), approver("승인자"), sec("보안관리자");
        public final String label;

        Role(String label) {
            this.label = label;
        }
    }

    /** API 거부: HTTP 상태와 화면에 보일 문구. */
    public static final class Denied extends RuntimeException {
        public final int status;
        public final Map<String, Object> extra;

        public Denied(int status, String message) {
            this(status, message, Map.of());
        }

        public Denied(int status, String message, Map<String, Object> extra) {
            super(message);
            this.status = status;
            this.extra = extra;
        }
    }

    static final class User {
        String id;
        String name;
        Role role;
        String dept;
        String password;
        long fails;
        boolean locked;
        boolean mustChange;
        String lastLogin;

        Map<String, Object> view() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("name", name);
            m.put("role", role.name());
            m.put("roleLabel", role.label);
            m.put("dept", dept);
            m.put("fails", fails);
            m.put("locked", locked);
            m.put("mustChange", mustChange);
            m.put("lastLogin", lastLogin);
            return m;
        }
    }

    static final class Session {
        final String sid;
        final String userId;
        final String csrf;
        final String ip;
        volatile long lastActive;

        Session(String sid, String userId, String csrf, String ip, long now) {
            this.sid = sid;
            this.userId = userId;
            this.csrf = csrf;
            this.ip = ip;
            this.lastActive = now;
        }
    }

    record Config(int idleMinutes, int maxFails, int retentionYears, List<String> aiHosts, int iterations, boolean secureCookie) {
    }

    /** 초기 구축·교육용 계정 (--seed-accounts). 운영에서는 쓰지 않는다. */
    static final String SEED_PASSWORD = "C2j#2026!";
    static final List<String[]> SEED = List.of(
            new String[]{"dy.kim", "김도윤", "dev", "카드계 전환팀"},
            new String[]{"sy.lee", "이서연", "dev", "카드계 전환팀"},
            new String[]{"jh.park", "박지훈", "qa", "품질검증팀"},
            new String[]{"jh.oh", "오지현", "qa", "품질검증팀"},
            new String[]{"yj.choi", "최유진", "approver", "카드업무부"},
            new String[]{"mh.jung", "정민호", "sec", "정보보호부"});

    final Path dir;
    final Clock clock;
    final AuditLog audit;
    final Config config;
    /** AI 서버 형식·모델 목록(ai-server.properties). 보낼 주소와 허용 여부는 policy 가 정한다. */
    final AiServer ai;
    final boolean seedMode;
    private final Map<String, User> users = new LinkedHashMap<>();
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private Map<String, Object> policy;

    /**
     * @param seedAccounts users.json 이 없을 때 교육용 계정 6개를 만들고 로그인 화면에 미리 채울 값을 내준다.
     *                     false 면 보안관리자 admin 하나를 임시 비밀번호로 만들고 콘솔에 한 번 출력한다.
     */
    public Governance(Path dir, Clock clock, boolean seedAccounts) {
        this.dir = dir;
        this.clock = clock;
        this.seedMode = seedAccounts;
        try {
            Files.createDirectories(dir);
            this.config = loadConfig();
            this.ai = AiServer.load(dir);
            this.audit = new AuditLog(dir.resolve("audit"), clock);
            loadUsers();
            loadPolicy();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Config loadConfig() throws IOException {
        Path f = dir.resolve("governance.properties");
        if (!Files.exists(f)) {
            Files.writeString(f, """
                    # 은행 내규에 맞춰 바꾼 뒤 콘솔 서버를 다시 시작한다.
                    # 유휴 세션 만료(분)
                    idle.minutes=15
                    # 비밀번호 연속 실패 시 잠금 횟수
                    lock.failures=5
                    # 감사 기록 보존 기간(년) - 화면 안내용. 파일은 지우지 않는다.
                    audit.retention.years=5
                    # AI 외부 전송을 허용할 수 있는 호스트(쉼표 구분). 이 목록 밖으로는 정책으로도 보낼 수 없다.
                    ai.hosts=llm-gw.corp.internal
                    # PBKDF2 반복 횟수
                    password.iterations=310000
                    # TLS 리버스 프록시 뒤에서 운영하면 true (쿠키 Secure)
                    cookie.secure=false
                    """, StandardCharsets.UTF_8);
        }
        Properties p = new Properties();
        try (var r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            p.load(r);
        }
        return new Config(Integer.parseInt(p.getProperty("idle.minutes", "15").trim()),
                Integer.parseInt(p.getProperty("lock.failures", "5").trim()),
                Integer.parseInt(p.getProperty("audit.retention.years", "5").trim()),
                Arrays.stream(p.getProperty("ai.hosts", "").split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList(),
                Integer.parseInt(p.getProperty("password.iterations", String.valueOf(Passwords.DEFAULT_ITERATIONS)).trim()),
                Boolean.parseBoolean(p.getProperty("cookie.secure", "false").trim()));
    }

    // ---------------------------------------------------------------- 계정

    @SuppressWarnings("unchecked")
    private void loadUsers() throws IOException {
        Path f = dir.resolve("users.json");
        if (Files.exists(f)) {
            for (Object o : (List<Object>) Json.parse(Files.readString(f, StandardCharsets.UTF_8))) {
                Map<String, Object> m = (Map<String, Object>) o;
                User u = new User();
                u.id = (String) m.get("id");
                u.name = (String) m.get("name");
                u.role = Role.valueOf((String) m.get("role"));
                u.dept = (String) m.get("dept");
                u.password = (String) m.get("password");
                u.fails = ((Number) m.get("fails")).longValue();
                u.locked = Boolean.TRUE.equals(m.get("locked"));
                u.mustChange = Boolean.TRUE.equals(m.get("mustChange"));
                u.lastLogin = (String) m.get("lastLogin");
                users.put(u.id, u);
            }
            return;
        }
        if (seedMode) {
            for (String[] s : SEED) {
                addUser(s[0], s[1], Role.valueOf(s[2]), s[3], SEED_PASSWORD, false);
            }
        } else {
            String temp = Passwords.temporary();
            addUser("admin", "보안관리자", Role.sec, "정보보호부", temp, true);
            System.out.println("초기 보안관리자 계정 admin 의 임시 비밀번호: " + temp + "  (첫 로그인 때 바꿔야 합니다)");
        }
        saveUsers();
    }

    private User addUser(String id, String name, Role role, String dept, String password, boolean mustChange) {
        User u = new User();
        u.id = id;
        u.name = name;
        u.role = role;
        u.dept = dept;
        u.password = Passwords.hash(password, config.iterations());
        u.mustChange = mustChange;
        users.put(id, u);
        return u;
    }

    private synchronized void saveUsers() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (User u : users.values()) {
            Map<String, Object> m = u.view();
            m.remove("roleLabel");
            m.put("password", u.password);
            out.add(m);
        }
        writeAtomic(dir.resolve("users.json"), Json.write(out));
    }

    void writeAtomic(Path f, String text) {
        try {
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    synchronized User user(String id) {
        return users.get(id);
    }

    synchronized List<Map<String, Object>> users() {
        return users.values().stream().map(User::view).toList();
    }

    String nameOf(String id) {
        if ("system".equals(id)) {
            return "시스템";
        }
        User u = user(id);
        return u == null ? id : u.name;
    }

    /** 로그인 화면이 미리 채울 계정. 교육용 계정 모드에서만 값이 있다. */
    List<Map<String, Object>> hint() {
        if (!seedMode) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (String[] s : SEED) {
            User u = user(s[0]);
            if (u != null && Passwords.verify(SEED_PASSWORD, u.password)) {
                out.add(Map.of("id", u.id, "name", u.name, "role", u.role.name(), "roleLabel", u.role.label,
                        "dept", u.dept == null ? "" : u.dept, "password", SEED_PASSWORD));
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- 로그인·세션

    record Login(Session session, User user) {
    }

    synchronized Login login(String id, String password, String ip) {
        User u = id == null ? null : users.get(id);
        if (u == null) {
            audit.append(id, "", ip, "LOGIN_FAIL", "", "fail", Map.of("reason", "없는 아이디"));
            throw new Denied(401, "아이디 또는 비밀번호가 맞지 않습니다.");
        }
        if (u.locked) {
            audit.append(u.id, u.role.name(), ip, "LOGIN_FAIL", "", "denied", Map.of("reason", "잠긴 계정"));
            throw new Denied(423, "계정이 잠겼습니다. 비밀번호를 " + config.maxFails() + "회 잘못 입력했습니다. 정보보호부 보안관리자에게 잠금 해제를 요청하세요.");
        }
        if (!Passwords.verify(password, u.password)) {
            failed(u, ip, "LOGIN_FAIL", "");
            throw new Denied(401, "아이디 또는 비밀번호가 맞지 않습니다.",
                    Map.of("fails", u.fails, "maxFails", (long) config.maxFails()));
        }
        u.fails = 0;
        u.lastLogin = audit.now();
        saveUsers();
        Session s = new Session(Passwords.token(32), u.id, Passwords.token(24), ip, clock.millis());
        sessions.put(s.sid, s);
        audit.append(u.id, u.role.name(), ip, "LOGIN_OK", "", "ok", Map.of());
        return new Login(s, u);
    }

    /** 비밀번호 실패 처리. 한도에 닿으면 잠그고 그 사용자의 세션을 모두 끊는다. 잠겼으면 423. */
    private void failed(User u, String ip, String action, String target) {
        u.fails++;
        audit.append(u.id, u.role.name(), ip, action, target, "fail", Map.of("reason", "비밀번호 불일치", "fails", u.fails));
        if (u.fails >= config.maxFails()) {
            u.locked = true;
            sessions.values().removeIf(s -> s.userId.equals(u.id));
            audit.append(u.id, u.role.name(), ip, "ACCOUNT_LOCKED", u.id, "ok", Map.of("fails", u.fails));
            saveUsers();
            throw new Denied(423, "계정이 잠겼습니다. 비밀번호를 " + config.maxFails() + "회 잘못 입력했습니다. 정보보호부 보안관리자에게 잠금 해제를 요청하세요.");
        }
        saveUsers();
    }

    /** 처리 직전 본인 확인. 틀리면 실패 횟수에 더한다. */
    synchronized void reauth(Session s, String password, String target) {
        User u = users.get(s.userId);
        if (!Passwords.verify(password, u.password)) {
            failed(u, s.ip, "REAUTH_FAIL", target);
            throw new Denied(403, "비밀번호가 맞지 않습니다. (" + u.fails + "/" + config.maxFails() + "회 실패)", Map.of("reauth", true));
        }
        u.fails = 0;
        saveUsers();
    }

    /** 세션을 찾는다. 없으면 null. 만료됐으면 기록하고 Denied(401). */
    Session session(String sid) {
        if (sid == null) {
            return null;
        }
        Session s = sessions.get(sid);
        if (s == null) {
            return null;
        }
        if (clock.millis() - s.lastActive > idleMillis()) {
            sessions.remove(sid);
            User u = user(s.userId);
            audit.append(s.userId, u == null ? "" : u.role.name(), s.ip, "SESSION_EXPIRED", "", "ok", Map.of());
            throw new Denied(401, config.idleMinutes() + "분 동안 사용이 없어 로그아웃했습니다. 다시 로그인해 주세요.", Map.of("expired", true));
        }
        User u = user(s.userId);
        if (u == null || u.locked) {
            sessions.remove(sid);
            return null;
        }
        return s;
    }

    long idleMillis() {
        return config.idleMinutes() * 60_000L;
    }

    void touch(Session s) {
        s.lastActive = clock.millis();
    }

    void logout(Session s) {
        sessions.remove(s.sid);
        audit.append(s.userId, user(s.userId).role.name(), s.ip, "LOGOUT", "", "ok", Map.of());
    }

    synchronized void changePassword(Session s, String current, String next) {
        User u = users.get(s.userId);
        if (!Passwords.verify(current, u.password)) {
            failed(u, s.ip, "REAUTH_FAIL", "비밀번호 변경");
            throw new Denied(403, "현재 비밀번호가 맞지 않습니다.", Map.of("reauth", true));
        }
        String bad = Passwords.ruleViolation(next);
        if (bad != null) {
            throw new Denied(400, bad);
        }
        if (Passwords.verify(next, u.password)) {
            throw new Denied(400, "지금과 다른 비밀번호를 쓰세요.");
        }
        u.password = Passwords.hash(next, config.iterations());
        u.mustChange = false;
        u.fails = 0;
        saveUsers();
        audit.append(u.id, u.role.name(), s.ip, "PASSWORD_CHANGED", u.id, "ok", Map.of());
    }

    /** 이 기록을 남기고 Denied(403). */
    Denied deny(Session s, String target, String reason) {
        User u = user(s.userId);
        audit.append(s.userId, u.role.name(), s.ip, "DENIED", target, "denied", Map.of("reason", reason));
        return new Denied(403, reason);
    }

    Map<String, Object> record(Session s, String action, String target, Map<String, Object> detail) {
        User u = user(s.userId);
        return audit.append(s.userId, u.role.name(), s.ip, action, target, "ok", detail);
    }

    Map<String, Object> me(Session s) {
        Map<String, Object> m = user(s.userId).view();
        m.put("csrf", s.csrf);
        m.put("idleSeconds", idleMillis() / 1000);
        m.put("remainingSeconds", Math.max(0, (idleMillis() - (clock.millis() - s.lastActive)) / 1000));
        m.put("retentionYears", config.retentionYears());
        return m;
    }

    // ---------------------------------------------------------------- 사용자 관리 (보안관리자)

    synchronized Map<String, Object> createUser(Session s, Map<String, Object> req) {
        String id = str(req, "id");
        String name = str(req, "name");
        String dept = str(req, "dept");
        if (id.isEmpty() || name.isEmpty() || dept.isEmpty()) {
            throw new Denied(400, "이름, 아이디, 부서를 모두 입력하세요.");
        }
        if (!id.matches("[a-z0-9.]{3,20}")) {
            throw new Denied(400, "아이디는 영문 소문자·숫자·점 3~20자입니다.");
        }
        if (users.containsKey(id)) {
            throw new Denied(409, "이미 있는 아이디입니다.");
        }
        Role role = role(str(req, "role"));
        reauth(s, str(req, "password"), "사용자 추가");
        String temp = Passwords.temporary();
        addUser(id, name, role, dept, temp, true);
        saveUsers();
        record(s, "USER_CREATED", id, Map.of("role", role.label, "dept", dept));
        Map<String, Object> out = new LinkedHashMap<>(user(id).view());
        out.put("temporaryPassword", temp);
        return out;
    }

    synchronized void unlock(Session s, String id, Map<String, Object> req) {
        User u = need(id);
        String reason = str(req, "reason");
        if (reason.isEmpty()) {
            throw new Denied(400, "해제 사유를 적어 주세요.");
        }
        reauth(s, str(req, "password"), id);
        u.locked = false;
        u.fails = 0;
        saveUsers();
        record(s, "ACCOUNT_UNLOCKED", id, Map.of("reason", reason));
    }

    synchronized void changeRole(Session s, String id, Map<String, Object> req) {
        User u = need(id);
        if (u.id.equals(s.userId)) {
            throw new Denied(400, "자기 역할은 바꿀 수 없습니다.");
        }
        Role next = role(str(req, "role"));
        String reason = str(req, "reason");
        if (next == u.role) {
            throw new Denied(400, "현재와 같은 역할입니다.");
        }
        if (reason.isEmpty()) {
            throw new Denied(400, "변경 사유를 적어 주세요.");
        }
        reauth(s, str(req, "password"), id);
        String before = u.role.label;
        u.role = next;
        saveUsers();
        sessions.values().removeIf(x -> x.userId.equals(id)); // 권한이 바뀌면 다시 로그인
        record(s, "ROLE_CHANGED", id, Map.of("before", before, "after", next.label, "reason", reason));
    }

    private User need(String id) {
        User u = users.get(id);
        if (u == null) {
            throw new Denied(404, "없는 사용자입니다: " + id);
        }
        return u;
    }

    private static Role role(String r) {
        try {
            return Role.valueOf(r);
        } catch (IllegalArgumentException e) {
            throw new Denied(400, "알 수 없는 역할입니다: " + r);
        }
    }

    static String str(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v instanceof String s ? s.trim() : "";
    }

    // ---------------------------------------------------------------- AI 외부 전송 정책

    @SuppressWarnings("unchecked")
    private void loadPolicy() throws IOException {
        Path f = dir.resolve("ai-policy.json");
        policy = Files.exists(f) ? (Map<String, Object>) Json.parse(Files.readString(f, StandardCharsets.UTF_8)) : null;
    }

    /** 정책 파일이 없으면 차단. */
    synchronized Map<String, Object> policy() {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("mode", "block");
        p.put("url", config.aiHosts().isEmpty() ? "" : ai.defaultUrl(config.aiHosts().get(0)));
        p.put("models", ai.modelIds());
        p.put("daily", 20L);
        p.put("changedAt", null);
        p.put("changedBy", null);
        if (policy != null) {
            p.putAll(policy);
        }
        // AI 서버 설정에서 빠진 모델은 전에 허용했더라도 허용 목록에서 뺀다
        p.put("models", ((List<?>) p.get("models")).stream().filter(ai.modelIds()::contains).toList());
        p.put("hosts", config.aiHosts());
        p.put("today", sentToday());
        return p;
    }

    long sentToday() {
        String today = LocalDate.now(clock.withZone(AuditLog.ZONE)).toString();
        // 본문이 이 PC 밖으로 나가지 않은 실패(주소 풀이·연결 실패 등)는 한도에서 뺀다
        long sent = 0;
        for (Map<String, Object> r : audit.all()) {
            if (!((String) r.get("at")).startsWith(today)) {
                continue;
            }
            if ("AI_SENT".equals(r.get("action"))) {
                sent++;
            } else if ("AI_FAILED".equals(r.get("action")) && r.get("detail") instanceof Map<?, ?> d && Boolean.FALSE.equals(d.get("transmitted"))) {
                sent--;
            }
        }
        return Math.max(0, sent);
    }

    /** 같은 PC 안의 주소. 이 주소로 가는 요청은 네트워크로 나가지 않으므로 http 를 허용한다. */
    static boolean loopback(String host) {
        return host.equals("127.0.0.1") || host.equals("localhost") || host.equals("[::1]");
    }

    static String describe(Map<String, Object> p) {
        if (!"gateway".equals(p.get("mode"))) {
            return "차단";
        }
        return "사내 게이트웨이 허용 (" + URI.create((String) p.get("url")).getHost() + ")";
    }

    /** AI 로 보낼 수 있는 주소인지: https(같은 PC 는 http 도), ai.hosts 에 등록된 호스트. */
    void checkUrl(String url) {
        URI u;
        try {
            u = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new Denied(400, "게이트웨이 주소 형식이 올바르지 않습니다.");
        }
        if (u.getHost() == null || !("https".equals(u.getScheme()) || "http".equals(u.getScheme()) && loopback(u.getHost()))) {
            throw new Denied(400, "게이트웨이 주소는 https만 쓸 수 있습니다. 같은 PC의 게이트웨이(127.0.0.1)만 http를 쓸 수 있습니다.");
        }
        if (u.getUserInfo() != null || u.getQuery() != null || u.getFragment() != null) {
            // 주소는 감사 기록에 남으므로 계정·키가 섞이지 않게 한다
            throw new Denied(400, "주소에는 계정 정보나 ? 뒤의 값을 넣을 수 없습니다.");
        }
        if (!config.aiHosts().contains(u.getHost())) {
            throw new Denied(400, "등록되지 않은 호스트입니다: " + u.getHost() + ". 등록 호스트: " + String.join(", ", config.aiHosts()));
        }
    }

    /**
     * AI 서버 연결 시험. 고정 문장만 보내므로 전송이 차단된 상태에서도 할 수 있지만, 주소 제한은 정책과 똑같이 적용한다.
     * url·model 을 비우면 지금 정책의 주소와 설정의 첫 모델을 쓴다. 하루 한도에는 넣지 않고 AI_TESTED 로 남긴다.
     */
    Map<String, Object> testAi(Session s, Map<String, Object> req) throws InterruptedException {
        String url = str(req, "url").isEmpty() ? (String) policy().get("url") : str(req, "url");
        String model = str(req, "model").isEmpty() ? ai.modelIds().get(0) : str(req, "model");
        checkUrl(url);
        if (!ai.modelIds().contains(model)) {
            throw new Denied(400, "AI 서버 설정에 없는 모델입니다: " + model);
        }
        LlmClient c = ai.client(System::getenv, AiCheck.WAIT);
        if (c == null) {
            throw new Denied(503, ai.unavailableReason());
        }
        Map<String, Object> r = AiCheck.run(c.withBaseUrl(url), model);
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("host", URI.create(url).getHost());
        d.put("model", model);
        d.put("ms", r.get("ms"));
        if (r.get("reason") != null) {
            d.put("reason", r.get("reason"));
        }
        audit.append(s.userId, user(s.userId).role.name(), s.ip, "AI_TESTED", "AI 외부 전송", Boolean.TRUE.equals(r.get("ok")) ? "ok" : "fail", d);
        return r;
    }

    @SuppressWarnings("unchecked")
    synchronized Map<String, Object> setPolicy(Session s, Map<String, Object> req) {
        String mode = str(req, "mode");
        if (!mode.equals("block") && !mode.equals("gateway")) {
            throw new Denied(400, "전송 방식은 차단 또는 사내 게이트웨이입니다.");
        }
        Map<String, Object> cur = policy();
        Map<String, Object> next = new LinkedHashMap<>();
        next.put("mode", mode);
        String url = str(req, "url");
        List<String> models = req.get("models") instanceof List<?> l ? (List<String>) l : List.of();
        long daily = req.get("daily") instanceof Number n ? n.longValue() : -1;
        if (mode.equals("gateway")) {
            checkUrl(url);
            if (models.isEmpty() || !ai.modelIds().containsAll(models)) {
                throw new Denied(400, "허용할 모델을 하나 이상 고르세요.");
            }
            if (daily < 1 || daily > 200) {
                throw new Denied(400, "하루 전송 한도는 1~200건입니다.");
            }
        } else {
            url = (String) cur.get("url");
            models = (List<String>) cur.get("models");
            daily = ((Number) cur.get("daily")).longValue();
        }
        next.put("url", url);
        next.put("models", models);
        next.put("daily", daily);
        String reason = str(req, "reason");
        if (reason.isEmpty()) {
            throw new Denied(400, "변경 사유를 적어 주세요.");
        }
        if (describe(next).equals(describe(cur)) && url.equals(cur.get("url")) && next.get("models").equals(cur.get("models")) && daily == ((Number) cur.get("daily")).longValue()) {
            throw new Denied(400, "바뀐 설정이 없습니다.");
        }
        reauth(s, str(req, "password"), "AI 외부 전송");
        next.put("changedAt", audit.now());
        next.put("changedBy", s.userId);
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("before", describe(cur));
        d.put("after", describe(next));
        d.put("url", url);
        d.put("models", String.join(",", models));
        d.put("daily", daily);
        d.put("reason", reason);
        record(s, "AI_POLICY_CHANGED", "AI 외부 전송", d);
        writeAtomic(dir.resolve("ai-policy.json"), Json.write(next));
        policy = next;
        return policy();
    }

    static boolean isToday(String at, Clock clock) {
        return OffsetDateTime.parse(at).atZoneSameInstant(AuditLog.ZONE).toLocalDate().equals(LocalDate.now(clock.withZone(AuditLog.ZONE)));
    }
}
