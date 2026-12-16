package c2j.console;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

/** 콘솔 운영 데이터 수집: Job JCL 찾기 → 수집 계획 → 수집 폴더 zip 내려받기(감사 기록). */
class ZosCaptureServerTest {
    static final Path CD = Path.of("vendor/carddemo/app");

    @TempDir
    Path tmp;
    Governance gov;
    Server server;
    int port;

    @BeforeEach
    void start() throws Exception {
        Path src = Files.createDirectories(tmp.resolve("cbl"));
        Files.copy(CD.resolve("cbl/CBTRN02C.cbl"), src.resolve("CBTRN02C.cbl"));
        Files.copy(CD.resolve("cbl/CBACT02C.cbl"), src.resolve("CBACT02C.cbl"));
        Path jcl = Files.createDirectories(tmp.resolve("jcl"));
        Files.copy(CD.resolve("jcl/POSTTRAN.jcl"), jcl.resolve("POSTTRAN.jcl"));
        Workspace ws = new Workspace("CardDemo 배치", List.of(src.resolve("CBTRN02C.cbl"), src.resolve("CBACT02C.cbl")),
                List.of(CD.resolve("cpy")), tmp.resolve("runs"));
        ws.withGraphScope(new Workspace.GraphScope(List.of(src), List.of(jcl), List.of(CD.resolve("cpy"))));
        gov = GovKit.gov(tmp.resolve("gov"), new GovKit.TestClock(), null);
        server = GovKit.server(ws, new Assistant(ws, null, null), gov);
        port = server.port();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    @SuppressWarnings("unchecked")
    void planAndDownloadTheCaptureFolder() throws Exception {
        GovKit.User qa = GovKit.login(port, "jh.park");
        Map<String, Object> c = qa.json("/api/programs/CBTRN02C/capture?hlq=prd.paritas");
        assertEquals("POSTTRAN.jcl", c.get("member"));
        assertEquals("STEP15", c.get("step"));
        assertEquals("PRD.PARITAS", c.get("hlq"));
        assertEquals(6, ((List<Object>) c.get("dds")).size());
        assertTrue(((Map<String, String>) c.get("files")).get("pre.jcl").contains("DSN=PRD.PARITAS.POSTTRAN.STEP15.ACCTFILE.PRE"));

        assertEquals(400, qa.get("/api/programs/CBTRN02C/capture?hlq=VERYLONGQUALIFIER").statusCode());
        assertEquals(List.of(), qa.json("/api/programs/CBACT02C/capture").get("jobs"), "no job runs this program in the scope");
        assertEquals(401, GovKit.HTTP.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + port
                + "/api/programs/CBTRN02C/capture")).build(), java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());

        var zip = qa.getBytes("/api/programs/CBTRN02C/capture.zip?member=POSTTRAN.jcl&step=STEP15");
        assertEquals(200, zip.statusCode());
        List<String> names = new ArrayList<>();
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip.body()))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                names.add(e.getName());
            }
        }
        assertTrue(names.containsAll(List.of("pre.jcl", "post.jcl", "ftp.txt", "capture.json", "capture.tsv", "layout/ACCTFILE.layout.tsv")), names.toString());
        Map<String, Object> rec = gov.audit.all().stream().filter(r -> "CAPTURE_JCL_DOWNLOADED".equals(r.get("action"))).findFirst().orElseThrow();
        assertEquals("CBTRN02C", rec.get("target"));
        assertEquals(64, ((String) ((Map<String, Object>) rec.get("detail")).get("sha256")).length());
    }
}
