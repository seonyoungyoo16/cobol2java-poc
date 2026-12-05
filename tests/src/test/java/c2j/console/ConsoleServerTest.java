package c2j.console;

import c2j.harness.Compare;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 콘솔 통합 테스트: 실제 CardDemo 소스를 분석하는 서버를 띄우고 HTTP로 API와 화면 파일을 확인한다.
 * 검증 기록은 임시 폴더에 일치 1건·불일치 1건을 Compare로 만들어 쓴다.
 */
class ConsoleServerTest {
    static final Path CD = Path.of("vendor/carddemo/app");
    @TempDir
    static Path runs;
    @TempDir
    static Path govDir;
    static Server server;
    static GovKit.User dev;
    static final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    static void start() throws Exception {
        makeRun("CBACT02C", "carddemo", "START\nLINE A\nEND\n", "START\nLINE A\nEND\n");
        makeRun("CBTRN01C", "edge", "START\nCOULD NOT\nEND\n", "START\nCOULD N0T\n");
        List<Path> src = List.of(CD.resolve("cbl/CBACT01C.cbl"), CD.resolve("cbl/CBACT02C.cbl"), CD.resolve("cbl/CBTRN01C.cbl"));
        Workspace ws = new Workspace("CardDemo 배치", src, List.of(CD.resolve("cpy")), runs);
        server = GovKit.server(ws, new Assistant(ws, null, null), GovKit.gov(govDir, java.time.Clock.systemUTC(), null));
        dev = GovKit.login(server.port(), "dy.kim");
    }

    @AfterAll
    static void stop() {
        server.stop();
    }

    static void makeRun(String prog, String ds, String cobol, String java) throws IOException {
        Path d = runs.resolve(prog).resolve(ds);
        Files.createDirectories(d.resolve("cobol"));
        Files.createDirectories(d.resolve("java"));
        Files.writeString(d.resolve("cobol/SYSOUT.txt"), cobol);
        Files.writeString(d.resolve("java/SYSOUT.txt"), java);
        Files.writeString(d.resolve("cobol/rc.txt"), "0\n");
        Files.writeString(d.resolve("java/rc.txt"), "0\n");
        List<Compare.Result> rs = List.of(Compare.compare(d.resolve("cobol/SYSOUT.txt"), d.resolve("java/SYSOUT.txt"), 0),
                Compare.compare(d.resolve("cobol/rc.txt"), d.resolve("java/rc.txt"), 0));
        Files.writeString(d.resolve("report.json"), Compare.json(prog + "/" + ds, rs.stream().allMatch(Compare.Result::same), rs));
        Files.writeString(d.resolve("files.tsv"), "CARDFILE-FILE\tCARDFILE\tINDEXED\tSEQUENTIAL\t150\t0:16\t-\tINPUT\tNOUSING\n");
    }

    static HttpResponse<String> get(String path) throws Exception {
        return path.startsWith("/api/") ? dev.get(path) : http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + path)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> json(String path) throws Exception {
        HttpResponse<String> r = get(path);
        assertEquals(200, r.statusCode(), path + " -> " + r.body());
        return (Map<String, Object>) Json.parse(r.body());
    }

    @Test
    @SuppressWarnings("unchecked")
    void overviewClassifiesProgramsFromRealSourcesAndRuns() throws Exception {
        Map<String, Object> o = json("/api/overview");
        Map<String, Object> t = (Map<String, Object>) o.get("totals");
        assertEquals(3L, t.get("programs"));
        assertEquals(2L, t.get("convertible"));
        assertEquals(1L, t.get("verified"));
        Map<String, String> status = new java.util.HashMap<>();
        for (Object p : (List<Object>) o.get("programs")) {
            Map<String, Object> m = (Map<String, Object>) p;
            status.put((String) m.get("id"), (String) m.get("status"));
        }
        assertEquals(Map.of("CBACT01C", "blocked", "CBACT02C", "verified", "CBTRN01C", "mismatch"), status);
        Map<String, Object> top = (Map<String, Object>) ((List<Object>) o.get("features")).get(0);
        assertEquals("표(OCCURS) 참조", top.get("summary"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void programMapsCobolStatementsToGeneratedJavaLines() throws Exception {
        Map<String, Object> p = json("/api/programs/CBTRN01C");
        List<Object> java = (List<Object>) p.get("java");
        List<Object> map = (List<Object>) p.get("javaToCobol");
        assertEquals(java.size(), map.size());
        int marker = -1;
        for (int i = 0; i < java.size(); i++) {
            if (((String) java.get(i)).trim().equals("// CBTRN01C.cbl:172 PERFORM")) {
                marker = i;
            }
        }
        assertTrue(marker > 0, "marker comment for COBOL line 172");
        assertEquals(172L, map.get(marker));
        assertEquals("p2000LookupXref();", ((String) java.get(marker + 1)).trim());
        assertEquals(172L, map.get(marker + 1), "statement line belongs to its marker");
        assertTrue(((String) ((List<Object>) p.get("cobol")).get(171)).contains("PERFORM 2000-LOOKUP-XREF"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void blockedProgramReturnsBlockersInsteadOfJava() throws Exception {
        Map<String, Object> p = json("/api/programs/CBACT01C");
        assertNull(p.get("java"));
        List<Object> b = (List<Object>) p.get("blockers");
        assertEquals(6, b.size());
        Map<String, Object> first = (Map<String, Object>) b.get(0);
        assertEquals(255L, first.get("line"));
        assertEquals(Boolean.TRUE, first.get("inSource"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void runDetailAndRecordsShowFirstDifference() throws Exception {
        Map<String, Object> r = json("/api/runs/CBTRN01C/edge");
        assertEquals(Boolean.FALSE, r.get("allSame"));
        Map<String, Object> sys = (Map<String, Object>) ((List<Object>) r.get("artifactDetails")).get(0);
        assertEquals(2L, sys.get("diffRecord"));
        assertEquals(7L, sys.get("diffOffsetInRecord"));
        Map<String, Object> rec = json("/api/runs/CBTRN01C/edge/records?file=SYSOUT.txt&onlyDiff=true");
        assertEquals(3L, rec.get("total"));
        assertEquals(2L, rec.get("diffCount"));
        List<Object> rows = (List<Object>) rec.get("rows");
        assertEquals(2L, ((Map<String, Object>) rows.get(0)).get("n"));
        assertEquals(7L, ((Map<String, Object>) rows.get(0)).get("diffAt"));
        assertNull(((Map<String, Object>) rows.get(1)).get("java"), "missing record on the Java side");
        Map<String, Object> ok = json("/api/runs/CBACT02C/carddemo");
        assertEquals(Boolean.TRUE, ok.get("allSame"));
        assertEquals(1, ((List<Object>) ok.get("files")).size());
    }

    @Test
    void errorsAndPathTraversalAreRejected() throws Exception {
        assertEquals(404, get("/api/programs/NOPE").statusCode());
        assertTrue(get("/api/programs/NOPE").body().contains("프로그램을 찾을 수 없습니다"));
        assertEquals(404, get("/api/runs/..%2F..%2Fetc/x").statusCode());
        assertEquals(404, get("/api/runs/CBTRN01C/edge/records?file=..%2F..%2Freport.json").statusCode());
        assertEquals(404, get("/api/nothing").statusCode());
        assertEquals(400, get("/api/runs/CBTRN01C/edge/records?file=SYSOUT.txt&from=x").statusCode());
        HttpResponse<String> trav = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/../../README.md")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertFalse(trav.statusCode() == 200 && trav.body().contains("# cobol2java-poc"), "files outside the web folder must not be served");
    }

    @Test
    void servesScreensFromTheWebFolder() throws Exception {
        HttpResponse<String> index = get("/");
        assertEquals(200, index.statusCode());
        assertTrue(index.headers().firstValue("Content-Type").orElse("").startsWith("text/html"));
        assertTrue(index.body().contains("레거시 전환 콘솔"));
        for (String f : List.of("/core.js", "/inventory.js", "/code.js", "/runs.js", "/ai.js", "/app.css", "/gov.js", "/approvals.js", "/admin.js", "/gov.css")) {
            assertEquals(200, get(f).statusCode(), f);
        }
    }
}
