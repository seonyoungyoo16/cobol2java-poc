package c2j.console;

import c2j.harness.Compare;
import c2j.harness.IntendedDiff;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 의도한 차이 판정이 콘솔 끝까지 이어지는지: 실행 목록·상세, 인벤토리 상태, 승인 조건.
 * 현재 변환본(실제 CBACT02C 변환 결과)으로 TRUNC=BIN 실행 기록을 만들고, 화면 출력이 숫자 표시 형식만 다른 경우와
 * 한 줄이 더 다른 경우를 비교한다.
 */
class IntendedDiffServerTest {
    static final Path CD = Path.of("vendor/carddemo/app");
    static final String OPT = "BINSIZE=2-4-8,TRUNC=BIN,INIT=LOW";
    @TempDir
    Path tmp;
    Workspace ws;
    Server server;
    int port;

    void start(String cobolSysout, String javaSysout) throws Exception {
        Path src = Files.createDirectories(tmp.resolve("cbl"));
        Files.copy(CD.resolve("cbl/CBACT02C.cbl"), src.resolve("CBACT02C.cbl"));
        Path runs = tmp.resolve("runs");
        ws = new Workspace("CardDemo 배치", List.of(src.resolve("CBACT02C.cbl")), List.of(CD.resolve("cpy")), runs);
        Path d = runs.resolve("CBACT02C/opt-bin-low");
        Files.createDirectories(d.resolve("cobol"));
        Files.createDirectories(d.resolve("java/src/carddemo/batch"));
        Workspace.Source s = ws.source("CBACT02C");
        Files.writeString(d.resolve("java/src/carddemo/batch").resolve(s.javaFile()), s.java(), StandardCharsets.UTF_8);
        Files.writeString(d.resolve("cobol/SYSOUT.txt"), cobolSysout);
        Files.writeString(d.resolve("java/SYSOUT.txt"), javaSysout);
        Files.writeString(d.resolve("cobol/rc.txt"), "0\n");
        Files.writeString(d.resolve("java/rc.txt"), "0\n");
        // 예전 기록처럼 report.json 에는 옵션을 넣지 않고 options.txt 로만 남긴다 (콘솔이 options.txt 에서 읽는지 함께 본다)
        Files.writeString(d.resolve("options.txt"), "options: " + OPT + "\ngnucobol: -fnotrunc -fbinary-size=2-4-8 -fdefaultbyte=0\n");
        List<Compare.Result> rs = List.of(Compare.compare(d.resolve("cobol/SYSOUT.txt"), d.resolve("java/SYSOUT.txt"), 0),
                Compare.compare(d.resolve("cobol/rc.txt"), d.resolve("java/rc.txt"), 0));
        IntendedDiff.Explanation e = IntendedDiff.explain(OPT, "SYSOUT.txt", cobolSysout.getBytes(StandardCharsets.ISO_8859_1),
                javaSysout.getBytes(StandardCharsets.ISO_8859_1));
        Map<String, IntendedDiff.Explanation> intended = e == null ? Map.of() : Map.of("SYSOUT.txt", e);
        Files.writeString(d.resolve("report.json"), Compare.json("CBACT02C/opt-bin-low", false, rs, intended, ""));
        Files.writeString(d.resolve("files.tsv"), "");
        server = GovKit.server(ws, new Assistant(ws, null, null), GovKit.gov(tmp.resolve("gov"), new GovKit.TestClock(), null));
        port = server.port();
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop();
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> program(Map<String, Object> overview, String id) {
        return ((List<Map<String, Object>>) overview.get("programs")).stream().filter(p -> id.equals(p.get("id"))).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> cond(Map<String, Object> approval, String label) {
        return ((List<Map<String, Object>>) approval.get("conditions")).stream().filter(c -> label.equals(c.get("label"))).findFirst().orElseThrow();
    }

    @Test
    @SuppressWarnings("unchecked")
    void displayFormatOnlyRunIsAnIntendedDifferenceAndPassesTheApprovalCondition() throws Exception {
        start("START\nACCT-CURR-BAL :000000019400+\nCOUNT 00050\nEND\n", "START\nACCT-CURR-BAL :+0000000194.00\nCOUNT 00050\nEND\n");
        GovKit.User dev = GovKit.login(port, "dy.kim");

        Map<String, Object> run = ((List<Map<String, Object>>) Json.parse(dev.get("/api/runs").body())).get(0);
        assertEquals(false, run.get("allSame"), "the strict byte result stays");
        assertEquals("INTENDED", run.get("verdict"));
        assertEquals(OPT, run.get("options"), "options come from options.txt for older reports");

        Map<String, Object> det = dev.json("/api/runs/CBACT02C/opt-bin-low");
        Map<String, Object> sysout = ((List<Map<String, Object>>) det.get("artifactDetails")).stream()
                .filter(a -> "SYSOUT.txt".equals(a.get("file"))).findFirst().orElseThrow();
        Map<String, Object> i = (Map<String, Object>) sysout.get("intended");
        assertEquals("ID-01", i.get("rule"));
        assertEquals(1, ((Number) i.get("lines")).intValue());
        assertEquals(2, ((Number) i.get("firstLine")).intValue());
        assertEquals("ACCT-CURR-BAL :000000019400+", i.get("cobol"));

        Map<String, Object> p = program(dev.json("/api/overview"), "CBACT02C");
        assertEquals("verified", p.get("status"), "an intended difference does not make the program a mismatch");
        assertEquals(1, ((Number) p.get("intendedRuns")).intValue());

        Map<String, Object> c = cond(dev.json("/api/approvals/CBACT02C"), "모든 실행의 산출물이 원본과 같음");
        assertEquals(true, c.get("ok"), c.toString());
        assertEquals("0/1건 같음, 의도한 차이 1건 (규칙 ID-01)", c.get("sub"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void oneUnexplainedLineKeepsTheRunAMismatch() throws Exception {
        start("START\nACCT-CURR-BAL :000000019400+\nCOUNT 00050\nEND\n", "START\nACCT-CURR-BAL :+0000000194.00\nCOUNT 00051\nEND\n");
        GovKit.User dev = GovKit.login(port, "dy.kim");

        Map<String, Object> run = ((List<Map<String, Object>>) Json.parse(dev.get("/api/runs").body())).get(0);
        assertEquals("DIFF", run.get("verdict"));
        Map<String, Object> det = dev.json("/api/runs/CBACT02C/opt-bin-low");
        for (Map<String, Object> a : (List<Map<String, Object>>) det.get("artifactDetails")) {
            assertNull(a.get("intended"), a.toString());
        }
        Map<String, Object> o = dev.json("/api/overview");
        assertEquals("mismatch", program(o, "CBACT02C").get("status"));
        Map<String, Object> c = cond(dev.json("/api/approvals/CBACT02C"), "모든 실행의 산출물이 원본과 같음");
        assertEquals(false, c.get("ok"));
        assertEquals(0, ((Number) program(o, "CBACT02C").get("intendedRuns")).intValue());
    }
}
