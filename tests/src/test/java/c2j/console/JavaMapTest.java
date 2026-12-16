package c2j.console;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 콘솔 Java 지도: /api/javamap 요약, /javamap/ 정적 파일(로그인·경로 제한), 다시 만들기(전환 개발자만, 한 번에 하나,
 * 진행 단계, 실패 시 오류 문장과 이전 지도 유지)와 감사 기록.
 */
class JavaMapTest {
    @TempDir
    Path tmp;
    Server server;
    Governance gov;
    Path map;

    static final String SUMMARY = """
            {"programs":[{"prog":"INTCALC","cls":"bank.batch.Intcalc","file":"batch/bank/src/bank/batch/Intcalc.java","node":"bank",
              "name":"수신·여신 이자 계산","desc":"이자를 계산합니다.","status":"원본 대조됨",
              "runs":[{"dataset":"korean","same":true,"at":"2026-12-12"}],"via":"","viaRuns":[],"golden":["korean"],"paragraphs":5}],
             "counts":{"programs":1,"ok":1,"bad":0,"none":0,"datasets":2,"dataEdges":2,"callEdges":0}}
            """;

    void start(List<String> command) throws Exception {
        map = tmp.resolve("map");
        Files.createDirectories(map.resolve(".cache"));
        Files.writeString(map.resolve("index.html"), "<!doctype html><title>map</title>", StandardCharsets.UTF_8);
        Files.writeString(map.resolve("c2j-programs.json"), SUMMARY, StandardCharsets.UTF_8);
        Files.writeString(map.resolve(".cache/scan.json"), "{}", StandardCharsets.UTF_8);
        Files.writeString(map.resolve("serve.mjs"), "// server", StandardCharsets.UTF_8);
        Files.writeString(tmp.resolve("secret.txt"), "outside", StandardCharsets.UTF_8);
        Workspace ws = new Workspace("이자", List.of(Path.of("samples/bankint/cbl/INTCALC.cbl")), List.of(Path.of("samples/bankint/cpy")), tmp.resolve("runs"));
        gov = GovKit.gov(tmp.resolve("gov"), Clock.systemUTC(), null);
        server = GovKit.server(ws, new Assistant(ws, null, null), gov);
        server.withJavaMap(new JavaMap(map, command, tmp, Map.of()));
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop();
        }
    }

    HttpResponse<String> raw(String rawPath, String cookie) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + rawPath));
        if (cookie != null) {
            b.header("Cookie", cookie);
        }
        return GovKit.HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    List<Map<String, Object>> audit(String action) {
        return gov.audit.all().stream().filter(r -> action.equals(r.get("action"))).toList();
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> waitDone(GovKit.User u) throws Exception {
        for (int i = 0; i < 200; i++) {
            Map<String, Object> st = u.json("/api/javamap/status");
            if (!"running".equals(st.get("state"))) {
                return st;
            }
            Thread.sleep(50);
        }
        fail("다시 만들기가 끝나지 않음");
        return null;
    }

    @Test
    @SuppressWarnings("unchecked")
    void summaryNeedsLoginAndIsAudited() throws Exception {
        start(null);
        assertEquals(401, raw("/api/javamap", null).statusCode());
        GovKit.User qa = GovKit.login(server.port(), "jh.park");
        Map<String, Object> d = qa.json("/api/javamap");
        assertEquals(true, d.get("available"));
        assertEquals(false, d.get("canRebuild"));
        assertEquals("/javamap/", d.get("url"));
        assertNotNull(d.get("builtAt"));
        Map<String, Object> c = (Map<String, Object>) d.get("counts");
        assertEquals(1L, ((Number) c.get("programs")).longValue());
        List<Map<String, Object>> ps = (List<Map<String, Object>>) d.get("programs");
        assertEquals("INTCALC", ps.get(0).get("prog"));
        assertEquals(1, audit("JAVAMAP_VIEWED").size());
        assertEquals("jh.park", audit("JAVAMAP_VIEWED").get(0).get("actor"));
    }

    @Test
    void mapFilesOnlyForSignedInUsersAndOnlyInsideTheMap() throws Exception {
        start(null);
        assertEquals(401, raw("/javamap/", null).statusCode());
        GovKit.User dev = GovKit.login(server.port(), "dy.kim");
        HttpResponse<String> ok = raw("/javamap/", dev.cookie);
        assertEquals(200, ok.statusCode());
        assertTrue(ok.body().contains("<title>map</title>"));
        assertEquals("SAMEORIGIN", ok.headers().firstValue("X-Frame-Options").orElse(""));
        assertEquals(200, raw("/javamap/c2j-programs.json", dev.cookie).statusCode());
        assertEquals(404, raw("/javamap/%2e%2e/secret.txt", dev.cookie).statusCode(), "지도 폴더 밖");
        assertEquals(404, raw("/javamap/..%2fsecret.txt", dev.cookie).statusCode(), "지도 폴더 밖");
        assertEquals(404, raw("/javamap/.cache/scan.json", dev.cookie).statusCode(), "숨은 폴더");
        assertEquals(404, raw("/javamap/serve.mjs", dev.cookie).statusCode(), "Floorplan 서버 스크립트");
    }

    @Test
    void noMapYet() throws Exception {
        start(null);
        Files.delete(map.resolve("index.html"));
        GovKit.User dev = GovKit.login(server.port(), "dy.kim");
        Map<String, Object> d = dev.json("/api/javamap");
        assertEquals(false, d.get("available"));
        assertNull(d.get("programs"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rebuildIsForDevelopersOneAtATimeAndAudited() throws Exception {
        start(List.of("bash", "-c", "echo 'STEP 1/5 a'; sleep 1; echo 'STEP 4/5 b'; sleep 1; echo done"));
        GovKit.User qa = GovKit.login(server.port(), "jh.park");
        HttpResponse<String> denied = qa.post("/api/javamap/rebuild", Map.of());
        assertEquals(403, denied.statusCode(), denied.body());
        assertEquals(1, audit("DENIED").stream().filter(r -> "java-map".equals(r.get("target"))).count());

        GovKit.User dev = GovKit.login(server.port(), "dy.kim");
        assertEquals(403, dev.post("/api/javamap/rebuild", Map.of(), false).statusCode(), "CSRF 없음");
        Map<String, Object> st = dev.ok("/api/javamap/rebuild", Map.of());
        assertEquals("running", st.get("state"));
        assertEquals("dy.kim", st.get("startedBy"));
        HttpResponse<String> again = dev.post("/api/javamap/rebuild", Map.of());
        assertEquals(409, again.statusCode(), "동시에 두 번");
        boolean sawStep = false;
        for (int i = 0; i < 60 && !sawStep; i++) {
            Map<String, Object> s2 = dev.json("/api/javamap/status");
            sawStep = ((Number) s2.get("step")).intValue() >= 3;
            Thread.sleep(50);
        }
        assertTrue(sawStep, "STEP 4/5 줄을 진행 단계로 읽음");
        Map<String, Object> end = waitDone(dev);
        assertEquals("done", end.get("state"));
        assertEquals(1, audit("JAVAMAP_REBUILD_REQUESTED").size());
        List<Map<String, Object>> done = audit("JAVAMAP_REBUILT");
        assertEquals(1, done.size());
        assertEquals("ok", done.get(0).get("result"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void failedRebuildReportsTheReasonAndKeepsTheOldMap() throws Exception {
        start(List.of("bash", "-c", "echo 'STEP 4/5 지도 빌드'; echo 'make-map: labels.json 의 datasets 에 USRSEC 가 없습니다' >&2; exit 1"));
        GovKit.User dev = GovKit.login(server.port(), "dy.kim");
        dev.ok("/api/javamap/rebuild", Map.of());
        Map<String, Object> end = waitDone(dev);
        assertEquals("failed", end.get("state"));
        assertEquals("labels.json 의 datasets 에 USRSEC 가 없습니다", end.get("error"));
        Map<String, Object> d = dev.json("/api/javamap");
        assertEquals(true, d.get("available"), "이전 지도 유지");
        assertEquals("failed", ((Map<String, Object>) d.get("rebuild")).get("state"));
        Map<String, Object> rec = audit("JAVAMAP_REBUILT").get(0);
        assertEquals("fail", rec.get("result"));
        assertEquals("labels.json 의 datasets 에 USRSEC 가 없습니다", ((Map<String, Object>) rec.get("detail")).get("error"));
    }
}
