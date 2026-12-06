package signon.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * 업무 포털 로그인 서버. 화면(samples/signon/web)과 JSON API 를 내고, 인증 판단은 변환된 AUTHSVC 에 맡긴다.
 * <pre>
 *   java -cp build/runtime;build/signon/classes signon.web.SignOnServer --data out/signon [--port 8793] [--seed]
 * </pre>
 * --seed: 데이터 폴더를 초기 사용자 파일(samples/signon/data/ASCII/usrsec.txt)로 새로 만들고, 로그인 칸에 초기 계정을 채워 보낸다.
 * 세션은 서버 메모리에만 있고(HttpOnly·SameSite=Strict 쿠키), 30분 동안 요청이 없으면 끝난다.
 */
public final class SignOnServer {
    static final String COOKIE = "portal_sid";
    static final Duration IDLE = Duration.ofMinutes(30);

    record Session(String userId, String name, String type, String previousLogin, Instant created, Instant[] lastSeen) {
    }

    private final SignOnService svc;
    private final Path web;
    private final Map<String, String> seed;
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private HttpServer http;

    public SignOnServer(SignOnService svc, Path web, Map<String, String> seed) {
        this.svc = svc;
        this.web = web;
        this.seed = seed;
    }

    public static void main(String[] args) throws Exception {
        int port = 8793;
        Path data = Path.of("out/signon");
        Path root = Path.of(".");
        boolean seed = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--port" -> port = Integer.parseInt(args[++i]);
                case "--data" -> data = Path.of(args[++i]);
                case "--root" -> root = Path.of(args[++i]);
                case "--seed" -> seed = true;
                default -> {
                    System.err.println("unknown option " + args[i]);
                    System.exit(1);
                }
            }
        }
        Path sample = root.resolve("samples/signon");
        Files.createDirectories(data);
        Map<String, String> prefill = Map.of();
        if (seed) {
            resetData(sample.resolve("data/ASCII/usrsec.txt"), data);
            prefill = loadSeedAccount(sample.resolve("data/seed-accounts.properties"));
        }
        SignOnService svc = new SignOnService(data, SignOnService.byClassName("signon.cobol.Authsvc"), LocalDateTime::now);
        SignOnServer s = new SignOnServer(svc, sample.resolve("web"), prefill);
        s.start(port);
        System.out.println("portal ready: http://127.0.0.1:" + s.port() + "/");
        System.out.println("data: " + data.toAbsolutePath().normalize() + (seed ? " (initial users loaded)" : ""));
    }

    /** 초기 사용자 파일을 KSDS 형식(주 키 순 고정 길이)으로 적재하고 감사 로그를 비운다. */
    static void resetData(Path usrsecTxt, Path data) throws IOException {
        Path ksds = data.resolve("USRSEC.ksds");
        c2j.rt.tools.Repro.main(new String[]{usrsecTxt.toString(), ksds.toString(), String.valueOf(SignOnService.USR_LEN), "0", "8"});
        Files.deleteIfExists(data.resolve("AUDITLOG.txt"));
    }

    static Map<String, String> loadSeedAccount(Path p) throws IOException {
        if (!Files.exists(p)) {
            return Map.of();
        }
        Properties pr = new Properties();
        try (InputStream in = Files.newInputStream(p)) {
            pr.load(in);
        }
        String id = pr.getProperty("prefill");
        if (id == null || pr.getProperty(id) == null) {
            return Map.of();
        }
        Map<String, String> m = new LinkedHashMap<>();
        m.put("userId", id);
        m.put("password", pr.getProperty(id));
        return m;
    }

    public void start(int port) throws IOException {
        http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        http.createContext("/api/", this::api);
        http.createContext("/", this::files);
        http.setExecutor(Executors.newFixedThreadPool(4));
        http.start();
    }

    public int port() {
        return http.getAddress().getPort();
    }

    public void stop() {
        http.stop(0);
    }

    // ---------------------------------------------------------------- API

    private void api(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            if (method.equals("POST") && !String.valueOf(ex.getRequestHeaders().getFirst("Content-Type")).startsWith("application/json")) {
                send(ex, 415, Json.obj("error", "content type must be application/json"));
                return;
            }
            switch (method + " " + path) {
                case "GET /api/config" -> config(ex);
                case "POST /api/signon" -> signOn(ex);
                case "POST /api/password" -> changePassword(ex);
                case "GET /api/me" -> me(ex);
                case "GET /api/me/activity" -> myActivity(ex);
                case "POST /api/signout" -> signOut(ex);
                case "GET /api/admin/users" -> adminUsers(ex);
                case "GET /api/admin/audit" -> adminAudit(ex);
                case "POST /api/admin/unlock" -> adminUnlock(ex);
                default -> send(ex, 404, Json.obj("error", "not found"));
            }
        } catch (IllegalArgumentException e) {
            send(ex, 400, Json.obj("error", e.getMessage()));
        } catch (RuntimeException e) {
            e.printStackTrace();
            send(ex, 500, Json.obj("error", "internal error"));
        }
    }

    private void config(HttpExchange ex) throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("policy", Map.of("minLength", 8, "maxLength", 16, "maxFailures", 5, "lifeDays", 90));
        m.put("prefill", seed.isEmpty() ? null : seed);
        send(ex, 200, Json.write(m));
    }

    private void signOn(HttpExchange ex) throws IOException {
        Map<String, String> in = Json.parseFlat(body(ex));
        AuthCommarea c = svc.signOn(required(in, "userId"), required(in, "password"));
        respondWithSession(ex, c);
    }

    private void changePassword(HttpExchange ex) throws IOException {
        Map<String, String> in = Json.parseFlat(body(ex));
        AuthCommarea c = svc.changePassword(required(in, "userId"), required(in, "password"), required(in, "newPassword"));
        respondWithSession(ex, c);
    }

    private void respondWithSession(HttpExchange ex, AuthCommarea c) throws IOException {
        if (c.rc() == 0) {
            String sid = HexFormat.of().formatHex(token());
            Instant now = Instant.now();
            sessions.put(sid, new Session(c.userId(), c.userName(), c.userType(), c.lastLogin(), now, new Instant[]{now}));
            ex.getResponseHeaders().add("Set-Cookie", COOKIE + "=" + sid + "; Path=/; HttpOnly; SameSite=Strict");
        }
        send(ex, 200, Json.write(result(c)));
    }

    private byte[] token() {
        byte[] b = new byte[24];
        random.nextBytes(b);
        return b;
    }

    static Map<String, Object> result(AuthCommarea c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("rc", c.rc());
        m.put("code", code(c.rc()));
        m.put("message", c.message());
        m.put("userId", c.userId());
        m.put("userName", c.userName());
        m.put("userType", c.userType());
        m.put("failCount", c.failCount());
        m.put("remaining", c.remaining());
        m.put("daysLeft", c.daysLeft());
        m.put("lastLogin", c.lastLogin());
        return m;
    }

    static String code(int rc) {
        return switch (rc) {
            case 0 -> "OK";
            case 4 -> "EXPIRED";
            case 8 -> "INVALID";
            case 12 -> "LOCKED";
            case 16 -> "DISABLED";
            case 20 -> "NO_TARGET";
            case 24 -> "POLICY";
            case 28 -> "FORBIDDEN";
            case 32 -> "BAD_REQUEST";
            default -> "FILE_ERROR";
        };
    }

    private Session session(HttpExchange ex) {
        String cookies = ex.getRequestHeaders().getFirst("Cookie");
        if (cookies == null) {
            return null;
        }
        for (String part : cookies.split(";")) {
            String p = part.trim();
            if (p.startsWith(COOKIE + "=")) {
                String sid = p.substring(COOKIE.length() + 1);
                Session s = sessions.get(sid);
                if (s == null) {
                    return null;
                }
                Instant now = Instant.now();
                if (Duration.between(s.lastSeen()[0], now).compareTo(IDLE) > 0) {
                    sessions.remove(sid);
                    return null;
                }
                s.lastSeen()[0] = now;
                return s;
            }
        }
        return null;
    }

    private void me(HttpExchange ex) throws IOException {
        Session s = session(ex);
        if (s == null) {
            send(ex, 401, Json.obj("error", "not signed on"));
            return;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userId", s.userId());
        m.put("userName", s.name());
        m.put("userType", s.type());
        SignOnService.User u = svc.users().stream().filter(x -> x.id().equals(s.userId())).findFirst().orElse(null);
        if (u != null) {
            m.put("pwChanged", u.pwChanged());
        }
        // 지난 로그인: 이번 로그인 직전 값 (AUTHSVC 가 갱신 전 값을 돌려준다)
        m.put("lastLogin", s.previousLogin());
        send(ex, 200, Json.write(m));
    }

    /** 내 계정의 최근 인증 기록 (감사 로그에서 내 아이디가 요청자인 줄). */
    private void myActivity(HttpExchange ex) throws IOException {
        Session s = session(ex);
        if (s == null) {
            send(ex, 401, Json.obj("error", "not signed on"));
            return;
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (SignOnService.Audit a : svc.audit(Integer.MAX_VALUE)) {
            if (a.user().equals(s.userId()) && list.size() < 10) {
                list.add(auditJson(a));
            }
        }
        send(ex, 200, Json.write(Map.of("audit", list)));
    }

    static Map<String, Object> auditJson(SignOnService.Audit a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("at", a.at());
        m.put("function", a.function());
        m.put("user", a.user());
        m.put("target", a.target());
        m.put("rc", a.rc());
        m.put("event", a.event());
        m.put("fails", a.fails());
        return m;
    }

    private void signOut(HttpExchange ex) throws IOException {
        String cookies = ex.getRequestHeaders().getFirst("Cookie");
        if (cookies != null) {
            for (String part : cookies.split(";")) {
                String p = part.trim();
                if (p.startsWith(COOKIE + "=")) {
                    sessions.remove(p.substring(COOKIE.length() + 1));
                }
            }
        }
        ex.getResponseHeaders().add("Set-Cookie", COOKIE + "=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");
        send(ex, 200, Json.obj("ok", "true"));
    }

    private Session admin(HttpExchange ex) throws IOException {
        Session s = session(ex);
        if (s == null) {
            send(ex, 401, Json.obj("error", "not signed on"));
            return null;
        }
        if (!s.type().equals("A")) {
            send(ex, 403, Json.obj("error", "administrator only"));
            return null;
        }
        return s;
    }

    private void adminUsers(HttpExchange ex) throws IOException {
        if (admin(ex) == null) {
            return;
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (SignOnService.User u : svc.users()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", u.id());
            m.put("name", u.name());
            m.put("type", u.type());
            m.put("status", u.status());
            m.put("pwChanged", u.pwChanged());
            m.put("failCount", u.failCount());
            m.put("lastLogin", u.lastLogin());
            list.add(m);
        }
        send(ex, 200, Json.write(Map.of("users", list)));
    }

    private void adminAudit(HttpExchange ex) throws IOException {
        if (admin(ex) == null) {
            return;
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (SignOnService.Audit a : svc.audit(100)) {
            list.add(auditJson(a));
        }
        send(ex, 200, Json.write(Map.of("audit", list)));
    }

    private void adminUnlock(HttpExchange ex) throws IOException {
        Session s = admin(ex);
        if (s == null) {
            return;
        }
        Map<String, String> in = Json.parseFlat(body(ex));
        AuthCommarea c = svc.unlock(s.userId(), required(in, "password"), required(in, "targetId"));
        send(ex, 200, Json.write(result(c)));
    }

    private static String required(Map<String, String> in, String key) {
        String v = in.get(key);
        if (v == null) {
            throw new IllegalArgumentException("missing field: " + key);
        }
        return v;
    }

    private static String body(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            byte[] b = in.readNBytes(8192);
            return new String(b, StandardCharsets.UTF_8);
        }
    }

    static void send(HttpExchange ex, int status, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
    }

    // ---------------------------------------------------------------- 화면 파일

    private static final Map<String, String> TYPES = Map.of("html", "text/html; charset=utf-8", "css", "text/css; charset=utf-8",
            "js", "text/javascript; charset=utf-8", "svg", "image/svg+xml", "ico", "image/x-icon", "png", "image/png");

    private void files(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        if (path.equals("/")) {
            path = "/index.html";
        }
        Path f = web.resolve(path.substring(1)).normalize();
        if (!f.startsWith(web.normalize()) || !Files.isRegularFile(f)) {
            byte[] b = "not found".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(404, b.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(b);
            }
            return;
        }
        String name = f.getFileName().toString();
        String ext = name.substring(name.lastIndexOf('.') + 1);
        byte[] b = Files.readAllBytes(f);
        ex.getResponseHeaders().set("Content-Type", TYPES.getOrDefault(ext, "application/octet-stream"));
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.getResponseHeaders().set("X-Frame-Options", "DENY");
        ex.getResponseHeaders().set("Content-Security-Policy", "default-src 'self'; img-src 'self' data:; frame-ancestors 'none'");
        ex.sendResponseHeaders(200, b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
    }
}
