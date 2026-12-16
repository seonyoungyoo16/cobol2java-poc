package c2j.console;

import c2j.harness.Compare;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 프로그램 원본 커버리지: 데이터셋별 coverage.json 을 합쳐 한 데이터셋이라도 지난 곳은 지난 것으로 센다. */
class CoverageUnionTest {
    static final Path CD = Path.of("vendor/carddemo/app");

    @TempDir
    Path tmp;

    static String cov(String missedPara, int missedLine, boolean trueHit, boolean falseHit) {
        return """
                {"schema":"c2j-coverage/1","program":"CBACT02C","traceLines":10,
                 "paragraphs":{"total":2,"hit":1,"pct":50.0,"missed":["%s"]},
                 "statements":{"total":3,"hit":2,"pct":66.7,"missed":[{"file":"CBACT02C.cbl","line":%d,"verb":"DISPLAY"}]},
                 "branches":{"total":2,"hit":1,"pct":50.0,"decisionsTotal":1,"decisionsFull":0,"decisions":[
                   {"id":"D1","file":"CBACT02C.cbl","line":75,"verb":"IF","reached":1,"arms":[
                     {"label":"참","hit":%s,"count":%d,"line":76},{"label":"거짓","hit":%s,"count":%d}]}]}}
                """.formatted(missedPara, missedLine, trueHit, trueHit ? 1 : 0, falseHit, falseHit ? 1 : 0);
    }

    void run(Workspace ws, Path runs, String ds, String coverage) throws Exception {
        Path d = runs.resolve("CBACT02C").resolve(ds);
        Files.createDirectories(d.resolve("cobol"));
        Files.createDirectories(d.resolve("java/src/carddemo/batch"));
        Workspace.Source s = ws.source("CBACT02C");
        Files.writeString(d.resolve("java/src/carddemo/batch").resolve(s.javaFile()), s.java(), StandardCharsets.UTF_8);
        Files.writeString(d.resolve("cobol/SYSOUT.txt"), "A\n");
        Files.createDirectories(d.resolve("java"));
        Files.writeString(d.resolve("java/SYSOUT.txt"), "A\n");
        List<Compare.Result> rs = List.of(Compare.compare(d.resolve("cobol/SYSOUT.txt"), d.resolve("java/SYSOUT.txt"), 0));
        Files.writeString(d.resolve("report.json"), Compare.json("CBACT02C/" + ds, true, rs));
        Files.writeString(d.resolve("files.tsv"), "");
        if (coverage != null) {
            Files.writeString(d.resolve("coverage.json"), coverage);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void datasetsAddUpAndRunsWithoutTracesAreLeftOut() throws Exception {
        Path src = Files.createDirectories(tmp.resolve("cbl"));
        Files.copy(CD.resolve("cbl/CBACT02C.cbl"), src.resolve("CBACT02C.cbl"));
        Path runs = tmp.resolve("runs");
        Workspace ws = new Workspace("CardDemo 배치", List.of(src.resolve("CBACT02C.cbl")), List.of(CD.resolve("cpy")), runs);
        assertNull(ws.coverageUnion("CBACT02C"));

        run(ws, runs, "carddemo", cov("9999-ABEND-PROGRAM", 110, true, false));
        run(ws, runs, "edge", cov("9999-ABEND-PROGRAM", 182, false, true));
        run(ws, runs, "old", null);
        ws.reload();

        Map<String, Object> u = ws.coverageUnion("CBACT02C");
        assertEquals(List.of("carddemo", "edge"), u.get("datasets"));
        Map<String, Object> b = (Map<String, Object>) u.get("branches");
        assertEquals(2, ((Number) b.get("hit")).intValue(), "each dataset takes a different arm");
        assertEquals(List.of(), b.get("notTaken"));
        Map<String, Object> st = (Map<String, Object>) u.get("statements");
        assertEquals(3, ((Number) st.get("hit")).intValue(), "a line missed by one dataset but hit by the other counts as hit");
        assertEquals(List.of("9999-ABEND-PROGRAM"), ((Map<String, Object>) u.get("paragraphs")).get("missed"));

        Map<String, Object> runCov = (Map<String, Object>) ws.run("CBACT02C", "edge").get("coverage");
        List<Map<String, Object>> missed = (List<Map<String, Object>>) ((Map<String, Object>) runCov.get("statements")).get("missed");
        assertEquals(182, ((Number) missed.get(0).get("line")).intValue(), "a run detail shows its own dataset only");
        assertNull(ws.run("CBACT02C", "old").get("coverage"));
        assertNotNull(ws.program("CBACT02C").get("coverage"));
    }
}
