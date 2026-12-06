package c2j.console;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 드라이버가 CALL 로 부르는 서브프로그램을 함께 변환·실행한 검증(verify.sh SUBS → subs.txt)은
 * 서브프로그램의 검증으로도 센다. 로그인 샘플: SIGNBAT 이 AUTHSVC 를 부른다.
 */
class SubprogramRunsTest {
    static final Path APP = Path.of("samples/signon");

    @TempDir
    Path tmp;

    private Workspace workspace(Path runs) {
        return new Workspace("업무 포털 인증", List.of(APP.resolve("cbl/AUTHSVC.cbl"), APP.resolve("cbl/SIGNBAT.cbl")),
                List.of(APP.resolve("cpy")), runs);
    }

    /** scripts/verify.sh 가 남기는 모양의 실행 기록. subs 가 null 이면 subs.txt 를 쓰지 않는다. */
    private static void run(Path runs, String dataset, boolean same, String subs, String driverJava, String subJava) throws IOException {
        Path d = runs.resolve("SIGNBAT").resolve(dataset);
        Files.createDirectories(d.resolve("java/src/carddemo/batch"));
        Files.writeString(d.resolve("report.json"), Json.write(Map.of("name", "SIGNBAT/" + dataset, "generatedAt", "2026-12-06T00:00:00Z",
                "allSame", same, "artifacts", List.of(
                        Map.of("file", "SYSOUT.txt", "records", 5L, "javaRecords", 5L, "same", same, "diffRecord", same ? -1L : 2L),
                        Map.of("file", "rc.txt", "records", 1L, "javaRecords", 1L, "same", true, "diffRecord", -1L)))));
        if (subs != null) {
            Files.writeString(d.resolve("subs.txt"), subs + "\n");
        }
        Files.writeString(d.resolve("java/src/carddemo/batch/Signbat.java"), driverJava);
        Files.writeString(d.resolve("java/src/carddemo/batch/Authsvc.java"), subJava);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> program(Workspace ws, String id) throws IOException {
        return ((List<Map<String, Object>>) ws.overview().get("programs")).stream()
                .filter(p -> id.equals(p.get("id"))).findFirst().orElseThrow();
    }

    @Test
    void driverRunCountsForTheSubprogramItCalls() throws Exception {
        Path runs = tmp.resolve("runs");
        Workspace ws = workspace(runs);
        String driver = ws.source("SIGNBAT").java();
        String sub = ws.source("AUTHSVC").java();
        run(runs, "basic", true, "AUTHSVC", driver, sub);

        assertEquals("verified", program(ws, "SIGNBAT").get("status"));
        assertEquals("verified", program(ws, "AUTHSVC").get("status"), "AUTHSVC ran inside the SIGNBAT comparison");
        assertEquals(1, program(ws, "AUTHSVC").get("runs"));
        assertEquals(2, ((Map<String, Object>) ws.overview().get("totals")).get("verified"));

        Map<String, Object> viaDriver = ws.runsOf("AUTHSVC").get(0);
        assertEquals("SIGNBAT", viaDriver.get("program"), "the run keeps its own location for links");
        assertEquals("SIGNBAT", viaDriver.get("calledBy"));
        assertNull(ws.runsOf("SIGNBAT").get(0).get("calledBy"));
        assertEquals(List.of("AUTHSVC"), ws.runs().get(0).get("subprograms"));

        // 실행에 쓴 Java 는 대상 프로그램 것으로 비교한다 (드라이버 것이 아님)
        assertEquals(AuditLog.sha256(sub), ws.runJavaSha("SIGNBAT", "basic", "AUTHSVC"));
        assertEquals(AuditLog.sha256(driver), ws.runJavaSha("SIGNBAT", "basic"));

        Approvals ap = new Approvals(GovKit.gov(tmp.resolve("gov"), Clock.systemUTC(), null), ws);
        List<Map<String, Object>> apRuns = ap.runs("AUTHSVC", ap.current("AUTHSVC"));
        assertEquals(1, apRuns.size());
        assertEquals(true, apRuns.get(0).get("current"), "the subprogram's Java in the run is the current conversion");
        assertTrue(Approvals.conditions(ap.current("AUTHSVC"), apRuns).stream().allMatch(c -> Boolean.TRUE.equals(c.get("ok"))));

        String summary = new Assistant(ws, null, tmp.resolve("assist"), tmp).verification(ws.source("AUTHSVC"));
        assertTrue(summary.contains("호출 프로그램: SIGNBAT"), summary);
        assertTrue(summary.contains("지금 변환본과 같음"), summary);
    }

    @Test
    void mismatchOrOldConversionInTheDriverRunIsNotCredited() throws Exception {
        Path runs = tmp.resolve("runs");
        Workspace ws = workspace(runs);
        String driver = ws.source("SIGNBAT").java();
        run(runs, "basic", true, "AUTHSVC", driver, ws.source("AUTHSVC").java() + "// 예전 변환본\n");
        run(runs, "lockout", false, "AUTHSVC", driver, ws.source("AUTHSVC").java());

        assertEquals("mismatch", program(ws, "AUTHSVC").get("status"));
        Approvals ap = new Approvals(GovKit.gov(tmp.resolve("gov"), Clock.systemUTC(), null), ws);
        List<Map<String, Object>> apRuns = ap.runs("AUTHSVC", ap.current("AUTHSVC"));
        assertEquals(List.of(false, true), apRuns.stream().map(r -> r.get("current")).toList(),
                "a run made with an older AUTHSVC conversion does not count for the current one");
        assertFalse(Approvals.conditions(ap.current("AUTHSVC"), apRuns).get(2).get("ok").equals(true));
    }

    @Test
    void runWithoutSubsTxtStaysTheDriversOnly() throws Exception {
        Path runs = tmp.resolve("runs");
        Workspace ws = workspace(runs);
        run(runs, "basic", true, null, ws.source("SIGNBAT").java(), ws.source("AUTHSVC").java());

        assertEquals("verified", program(ws, "SIGNBAT").get("status"));
        assertEquals("unverified", program(ws, "AUTHSVC").get("status"));
        assertEquals(List.of(), ws.runsOf("AUTHSVC"));
        assertEquals(List.of(), ws.runs().get(0).get("subprograms"));
    }
}
