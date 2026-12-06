package signon.web;

import c2j.conv.ConvertedPrograms;
import c2j.rt.CobolProgram;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.io.InputStream;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Properties;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 업무 포털 로그인 통합 테스트: HTTP API(실제 진입점) → 변환된 AUTHSVC(변환기로 바로 변환한 Java) → 사용자 보안 파일·감사 로그.
 * 기준 시각은 2026-12-07 09:00 으로 고정한다 (samples/signon/tools/make_data.py 의 초기 데이터 기준일).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SignOnServerTest {
    private Path data;
    private SignOnService svc;
    private SignOnServer server;
    private Properties accounts;
    private String base;

    @BeforeAll
    void start() throws Exception {
        data = Files.createTempDirectory("signon");
        SignOnServer.resetData(Path.of("samples/signon/data/ASCII/usrsec.txt"), data);
        Supplier<CobolProgram> authsvc = ConvertedPrograms.compile(Path.of("samples/signon/cbl/AUTHSVC.cbl"),
                Path.of("samples/signon/cpy"), "signon.cobol");
        svc = new SignOnService(data, authsvc, () -> LocalDateTime.of(2026, 12, 7, 9, 0, 0));
        accounts = new Properties();
        try (InputStream in = Files.newInputStream(Path.of("samples/signon/data/seed-accounts.properties"))) {
            accounts.load(in);
        }
        server = new SignOnServer(svc, Path.of("samples/signon/web"),
                SignOnServer.loadSeedAccount(Path.of("samples/signon/data/seed-accounts.properties")));
        server.start(0);
        base = "http://127.0.0.1:" + server.port();
    }

    @AfterAll
    void stop() {
        server.stop();
    }

    private static HttpClient client() {
        return HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    }

    private HttpResponse<String> get(HttpClient c, String path) throws Exception {
        return c.send(HttpRequest.newBuilder(URI.create(base + path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(HttpClient c, String path, String json) throws Exception {
        return c.send(HttpRequest.newBuilder(URI.create(base + path)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private String pw(String id) {
        return accounts.getProperty(id);
    }

    private static String signOn(String id, String pw) {
        return "{\"userId\":" + Json.str(id) + ",\"password\":" + Json.str(pw) + "}";
    }

    private SignOnService.User user(String id) throws Exception {
        return svc.users().stream().filter(u -> u.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void signOnSessionAndRoles() throws Exception {
        HttpClient c = client();
        assertEquals(401, get(c, "/api/me").statusCode());
        HttpResponse<String> r = post(c, "/api/signon", signOn("user0001", pw("USER0001")));
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("\"code\":\"OK\""), r.body());
        assertTrue(r.body().contains("\"userId\":\"USER0001\""), "user ID is upper-cased by AUTHSVC: " + r.body());
        assertTrue(r.headers().firstValue("Set-Cookie").orElse("").contains("HttpOnly"));
        HttpResponse<String> me = get(c, "/api/me");
        assertEquals(200, me.statusCode());
        assertTrue(me.body().contains("김서연"), me.body());
        assertEquals(403, get(c, "/api/admin/users").statusCode(), "general user cannot use admin API");
        assertTrue(get(c, "/api/me/activity").body().contains("SIGNON-OK"));
        assertEquals("20261207090000", user("USER0001").lastLogin());
        assertEquals(200, post(c, "/api/signout", "{}").statusCode());
        assertEquals(401, get(c, "/api/me").statusCode());
    }

    @Test
    void wrongPasswordCountsAndLocksThenAdminUnlocks() throws Exception {
        HttpClient c = client();
        HttpResponse<String> r = post(c, "/api/signon", signOn("USER0005", "Wrong#0001"));
        assertTrue(r.body().contains("\"code\":\"INVALID\"") && r.body().contains("\"remaining\":1"), r.body());
        r = post(c, "/api/signon", signOn("USER0005", "Wrong#0002"));
        assertTrue(r.body().contains("\"code\":\"LOCKED\""), r.body());
        assertEquals("L", user("USER0005").status());
        r = post(c, "/api/signon", signOn("USER0005", pw("USER0005")));
        assertTrue(r.body().contains("\"code\":\"LOCKED\""), "locked even with the right password: " + r.body());
        assertEquals(401, get(c, "/api/me").statusCode());

        HttpClient admin = client();
        assertTrue(post(admin, "/api/signon", signOn("ADMIN01", pw("ADMIN01"))).body().contains("\"code\":\"OK\""));
        assertTrue(get(admin, "/api/admin/users").body().contains("\"status\":\"L\""));
        r = post(admin, "/api/admin/unlock", "{\"password\":\"Wrong#Admin1\",\"targetId\":\"USER0005\"}");
        assertTrue(r.body().contains("\"code\":\"INVALID\""), r.body());
        r = post(admin, "/api/admin/unlock", "{\"password\":" + Json.str(pw("ADMIN01")) + ",\"targetId\":\"USER0005\"}");
        assertTrue(r.body().contains("\"code\":\"OK\""), r.body());
        assertEquals("A", user("USER0005").status());
        assertEquals(0, user("USER0005").failCount());
        assertTrue(post(c, "/api/signon", signOn("USER0005", pw("USER0005"))).body().contains("\"code\":\"OK\""));
        String audit = get(admin, "/api/admin/audit").body();
        assertTrue(audit.indexOf("UNLOCKED") < audit.indexOf("LOCKED-NOW"), "newest first: " + audit);
        assertFalse(audit.contains(pw("USER0005")), "passwords never reach the audit log");
    }

    @Test
    void expiredPasswordMustBeChanged() throws Exception {
        HttpClient c = client();
        HttpResponse<String> r = post(c, "/api/signon", signOn("USER0002", pw("USER0002")));
        assertTrue(r.body().contains("\"code\":\"EXPIRED\"") && r.body().contains("\"daysLeft\":-10"), r.body());
        assertEquals(401, get(c, "/api/me").statusCode(), "no session until the password is changed");
        String base = "{\"userId\":\"USER0002\",\"password\":" + Json.str(pw("USER0002")) + ",\"newPassword\":";
        r = post(c, "/api/password", base + "\"NoDigits#\"}");
        assertTrue(r.body().contains("\"code\":\"POLICY\"") && r.body().contains("LETTER, DIGIT AND SYMBOL"), r.body());
        r = post(c, "/api/password", base + "\"Jihoon$2027\"}");
        assertTrue(r.body().contains("\"code\":\"OK\"") && r.body().contains("\"daysLeft\":90"), r.body());
        assertEquals(200, get(c, "/api/me").statusCode());
        assertEquals("20261207", user("USER0002").pwChanged());
        HttpClient again = client();
        assertTrue(post(again, "/api/signon", signOn("USER0002", pw("USER0002"))).body().contains("\"code\":\"INVALID\""));
        assertTrue(post(again, "/api/signon", signOn("USER0002", "Jihoon$2027")).body().contains("\"code\":\"OK\""));
    }

    @Test
    void requestValidationAndStaticFiles() throws Exception {
        HttpClient c = client();
        HttpResponse<String> cfg = get(c, "/api/config");
        assertTrue(cfg.body().contains("\"userId\":\"ADMIN01\""), cfg.body());
        HttpResponse<String> plain = c.send(HttpRequest.newBuilder(URI.create(base + "/api/signon"))
                .POST(HttpRequest.BodyPublishers.ofString("userId=x")).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(415, plain.statusCode());
        assertEquals(400, post(c, "/api/signon", "{\"userId\":\"X\"}").statusCode());
        assertEquals(400, post(c, "/api/signon", "not json").statusCode());
        assertEquals(400, post(c, "/api/signon", signOn("TOOLONGID", "x")).statusCode());
        HttpResponse<String> idx = get(c, "/");
        assertEquals(200, idx.statusCode());
        assertTrue(idx.headers().firstValue("Content-Type").orElse("").startsWith("text/html"));
        assertTrue(idx.body().contains("카드업무 포털"));
        assertEquals(404, get(c, "/../build.sh").statusCode());
        assertEquals(404, get(c, "/api/unknown").statusCode());
        assertTrue(post(c, "/api/signon", signOn("ADMIN01", pw("ADMIN01"))).body().contains("\"code\":\"OK\""));
        String raw = new String(Files.readAllBytes(data.resolve("AUDITLOG.txt")), StandardCharsets.ISO_8859_1);
        for (String id : List.of("ADMIN01", "USER0001", "USER0005")) {
            assertFalse(raw.contains(pw(id)), "audit log must not contain passwords");
        }
    }
}
