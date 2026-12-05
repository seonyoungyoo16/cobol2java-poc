package c2j.console;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 통제 테스트 도구: 빠른 설정의 Governance, 로그인한 HTTP 사용자, 돌릴 수 있는 시계. */
final class GovKit {
    static final String PW = "C2j#2026!";
    static final HttpClient HTTP = HttpClient.newHttpClient();

    private GovKit() {
    }

    /** 반복 횟수를 낮춘 설정으로 통제 폴더를 만든다(테스트 속도). policyJson 이 있으면 정책 파일도 쓴다. */
    static Governance gov(Path dir, Clock clock, String policyJson) throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("governance.properties"), """
                idle.minutes=15
                lock.failures=5
                audit.retention.years=5
                ai.hosts=llm-gw.corp.internal
                password.iterations=1000
                cookie.secure=false
                """, StandardCharsets.UTF_8);
        if (policyJson != null) {
            Files.writeString(dir.resolve("ai-policy.json"), policyJson, StandardCharsets.UTF_8);
        }
        return new Governance(dir, clock, true);
    }

    static Server server(Workspace ws, Assistant a, Governance g) throws IOException {
        Server s = new Server(ws, Path.of("console/web"), 0, a, g);
        s.start();
        return s;
    }

    /** 로그인한 사용자(쿠키·CSRF 토큰). */
    static final class User {
        final int port;
        final String id;
        String cookie;
        String csrf;

        User(int port, String id) {
            this.port = port;
            this.id = id;
        }

        HttpResponse<String> get(String path) throws Exception {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
            if (cookie != null) {
                b.header("Cookie", cookie);
            }
            return HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }

        HttpResponse<byte[]> getBytes(String path) throws Exception {
            return HTTP.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header("Cookie", cookie).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
        }

        HttpResponse<String> post(String path, Object body) throws Exception {
            return post(path, body, true);
        }

        HttpResponse<String> post(String path, Object body, boolean withCsrf) throws Exception {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body instanceof String s ? s : Json.write(body)));
            if (cookie != null) {
                b.header("Cookie", cookie);
            }
            if (withCsrf && csrf != null) {
                b.header("X-C2J-CSRF", csrf);
            }
            return HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> json(String path) throws Exception {
            HttpResponse<String> r = get(path);
            assertEquals(200, r.statusCode(), path + " -> " + r.body());
            return (Map<String, Object>) Json.parse(r.body());
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> ok(String path, Object body) throws Exception {
            HttpResponse<String> r = post(path, body);
            assertEquals(200, r.statusCode(), path + " -> " + r.body());
            return (Map<String, Object>) Json.parse(r.body());
        }
    }

    static HttpResponse<String> login(int port, String id, String pw) throws Exception {
        return new User(port, id).post("/api/auth/login", Map.of("id", id, "password", pw), false);
    }

    @SuppressWarnings("unchecked")
    static User login(int port, String id) throws Exception {
        HttpResponse<String> r = login(port, id, PW);
        assertEquals(200, r.statusCode(), r.body());
        User u = new User(port, id);
        String set = r.headers().firstValue("Set-Cookie").orElseThrow();
        u.cookie = set.substring(0, set.indexOf(';'));
        u.csrf = (String) ((Map<String, Object>) Json.parse(r.body())).get("csrf");
        return u;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> body(HttpResponse<String> r) {
        return (Map<String, Object>) Json.parse(r.body());
    }

    /** 앞으로 돌릴 수 있는 시계. */
    static final class TestClock extends Clock {
        volatile Instant now = Instant.parse("2026-12-07T00:40:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            TestClock self = this;
            return new Clock() {
                @Override
                public ZoneId getZone() {
                    return zone;
                }

                @Override
                public Clock withZone(ZoneId z) {
                    return self.withZone(z);
                }

                @Override
                public Instant instant() {
                    return self.now;
                }
            };
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
