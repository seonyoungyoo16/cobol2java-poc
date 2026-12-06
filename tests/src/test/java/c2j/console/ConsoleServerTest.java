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
    static Workspace ws;
    static final String NL = "\n";
    static final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    static void start() throws Exception {
        makeRun("CBACT02C", "carddemo", "START\nLINE A\nEND\n", "START\nLINE A\nEND\n");
        makeRun("CBTRN01C", "edge", "START\nCOULD NOT\nEND\n", "START\nCOULD N0T\n");
        List<Path> src = List.of(CD.resolve("cbl/CBEXPORT.cbl"), CD.resolve("cbl/CBACT02C.cbl"), CD.resolve("cbl/CBTRN01C.cbl"));
        makeRun("CBACT02C", "call", "OPEN" + NL, "OPEN" + NL);
        // CALL 드라이버로 검증한 실행: 드라이버와 대상 프로그램의 Java 가 함께 남는다
        Path call = runs.resolve("CBACT02C/call");
        Files.writeString(call.resolve("driver.txt"), "harness/drivers/DRV02C.cbl" + NL);
        Files.createDirectories(call.resolve("java/src/carddemo/batch"));
        Files.writeString(call.resolve("java/src/carddemo/batch/Cbact02c.java"), "class Cbact02c {}");
        Files.writeString(call.resolve("java/src/carddemo/batch/Drv02c.java"), "class Drv02c {}");
        ws = new Workspace("CardDemo 배치", src, List.of(CD.resolve("cpy")), runs);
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
        assertEquals(Map.of("CBEXPORT", "blocked", "CBACT02C", "verified", "CBTRN01C", "mismatch"), status);
        Map<String, Object> top = (Map<String, Object>) ((List<Object>) o.get("features")).get(0);
        assertEquals("ACCEPT 문", top.get("summary"));
        Map<String, Object> export = (Map<String, Object>) ((List<Object>) o.get("programs")).stream()
                .filter(x -> "CBEXPORT".equals(((Map<String, Object>) x).get("id"))).findFirst().orElseThrow();
        assertEquals("DEFECT", export.get("blockerType"), "blocker type (F-07)");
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
        Map<String, Object> p = json("/api/programs/CBEXPORT");
        assertNull(p.get("java"));
        List<Object> b = (List<Object>) p.get("blockers");
        assertEquals(3, b.size());
        Map<String, Object> first = (Map<String, Object>) b.get(0);
        assertEquals(175L, first.get("line"));
        assertEquals(Boolean.TRUE, first.get("inSource"));
        assertEquals("UNSUPPORTED", first.get("type"));
        Map<String, Object> defect = (Map<String, Object>) b.get(2);
        assertEquals(65L, defect.get("line"));
        assertEquals("DEFECT", defect.get("type"));
        assertEquals("레코드 밖 RECORD KEY (원본 결함)", defect.get("summary"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void blockerInsideACopybookIsMarkedOutsideTheSource() throws Exception {
        Workspace online = new Workspace("CardDemo 온라인", List.of(CD.resolve("cbl/COACTVWC.cbl")), List.of(CD.resolve("cpy")),
                runs.resolve("none"));
        List<Map<String, Object>> b = (List<Map<String, Object>>) online.program("COACTVWC").get("blockers");
        Map<String, Object> inCopy = b.stream().filter(x -> "CSSTRPFY.cpy".equals(x.get("file"))).findFirst().orElseThrow();
        assertEquals(Boolean.FALSE, inCopy.get("inSource"), "blocker is in copybook CSSTRPFY");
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

    /** CALL 드라이버 실행: 상세에 드라이버가 나오고, 변환본 해시는 드라이버가 아닌 대상 프로그램 Java 로 계산한다. */
    @Test
    void driverRunShowsTheDriverAndHashesTheTargetProgramJava() throws Exception {
        Map<String, Object> r = json("/api/runs/CBACT02C/call");
        assertEquals("harness/drivers/DRV02C.cbl", r.get("driver"));
        assertNull(json("/api/runs/CBACT02C/carddemo").get("driver"));
        assertEquals(AuditLog.sha256("class Cbact02c {}".getBytes(StandardCharsets.UTF_8)), ws.runJavaSha("CBACT02C", "call"));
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
        assertTrue(index.body().contains("<title>Paritas</title>"));
        for (String f : List.of("/core.js", "/inventory.js", "/code.js", "/runs.js", "/ai.js", "/app.css", "/gov.js", "/approvals.js", "/admin.js", "/gov.css")) {
            assertEquals(200, get(f).statusCode(), f);
        }
        // 파비콘이 없으면 브라우저 콘솔에 404 가 남는다: index.html 이 가리키는 아이콘 파일이 모두 맞는 형식으로 나와야 한다
        for (String[] f : List.of(new String[]{"/favicon.ico", "image/x-icon"}, new String[]{"/favicon.svg", "image/svg+xml"},
                new String[]{"/apple-touch-icon.png", "image/png"})) {
            assertTrue(index.body().contains("href=\"" + f[0] + "\""), f[0] + " linked from index.html");
            HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + f[0])).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, r.statusCode(), f[0]);
            assertEquals(f[1], r.headers().firstValue("Content-Type").orElse(""), f[0]);
            assertTrue(r.body().length > 100, f[0]);
        }
        byte[] ico = Files.readAllBytes(Path.of("console/web/favicon.ico"));
        assertEquals(3, (ico[4] & 0xff) | (ico[5] & 0xff) << 8, "favicon.ico holds 16, 32 and 48 px images");
    }
}
