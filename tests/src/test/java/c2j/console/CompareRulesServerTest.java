package c2j.console;

import c2j.harness.Compare;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 비교 예외·마스킹 규칙: 제안 → 다른 담당자 승인(비밀번호 재확인) → 판정·화면 반영, 모든 처리 감사 기록,
 * 폐기하면 그 프로그램 승인을 무효로.
 */
class CompareRulesServerTest {
    static final Path CD = Path.of("vendor/carddemo/app");

    @TempDir
    Path tmp;
    Workspace ws;
    Governance gov;
    Server server;
    int port;

    @BeforeEach
    void start() throws Exception {
        Path src = Files.createDirectories(tmp.resolve("cbl"));
        Files.copy(CD.resolve("cbl/CBACT02C.cbl"), src.resolve("CBACT02C.cbl"));
        Path runs = tmp.resolve("runs");
        ws = new Workspace("CardDemo 배치", List.of(src.resolve("CBACT02C.cbl")), List.of(CD.resolve("cpy")), runs);
        Path d = runs.resolve("CBACT02C/carddemo");
        Files.createDirectories(d.resolve("cobol"));
        Files.createDirectories(d.resolve("java/src/carddemo/batch"));
        Workspace.Source s = ws.source("CBACT02C");
        Files.writeString(d.resolve("java/src/carddemo/batch").resolve(s.javaFile()), s.java(), StandardCharsets.UTF_8);
        Files.writeString(d.resolve("cobol/SYSOUT.txt"), "START\nRUN 09:30:15 CARD 4111\nEND\n");
        Files.writeString(d.resolve("java/SYSOUT.txt"), "START\nRUN 09:30:16 CARD 4111\nEND\n");
        Files.writeString(d.resolve("cobol/rc.txt"), "0\n");
        Files.writeString(d.resolve("java/rc.txt"), "0\n");
        List<Compare.Result> rs = List.of(Compare.compare(d.resolve("cobol/SYSOUT.txt"), d.resolve("java/SYSOUT.txt"), 0),
                Compare.compare(d.resolve("cobol/rc.txt"), d.resolve("java/rc.txt"), 0));
        Files.writeString(d.resolve("report.json"), Compare.json("CBACT02C/carddemo", false, rs));
        Files.writeString(d.resolve("files.tsv"), "");
        gov = GovKit.gov(tmp.resolve("gov"), new GovKit.TestClock(), null);
        server = GovKit.server(ws, new Assistant(ws, null, null), gov);
        port = server.port();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    static Map<String, Object> rule(String type, String value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("program", "CBACT02C");
        m.put("file", "SYSOUT.txt");
        m.put("field", "줄");
        m.put("type", type);
        m.put("value", value);
        m.put("reason", "실행 시각이 초 단위로 달라지는 줄이라 받아들입니다");
        return m;
    }

    static Map<String, Object> decide(String comment, String pw) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("comment", comment);
        m.put("password", pw);
        return m;
    }

    List<String> actions() {
        return gov.audit.all().stream().map(r -> (String) r.get("action")).toList();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> sysout(Map<String, Object> run) {
        return ((List<Map<String, Object>>) run.get("artifactDetails")).stream().filter(a -> "SYSOUT.txt".equals(a.get("file"))).findFirst().orElseThrow();
    }

    @Test
    @SuppressWarnings("unchecked")
    void exceptionNeedsAnotherPersonsApprovalAndIsShownApartFromTheStrictVerdict() throws Exception {
        GovKit.User dev = GovKit.login(port, "dy.kim");
        Map<String, Object> before = dev.json("/api/runs/CBACT02C/carddemo");
        Map<String, Object> so = sysout(before);
        assertEquals(1, ((Number) ((Map<String, Object>) so.get("classes")).get("partial")).intValue());
        assertEquals("줄", ((List<Map<String, Object>>) so.get("fields")).get(0).get("field"));
        assertEquals(false, before.get("coveredByRules"));

        assertEquals(400, dev.post("/api/rules", rule("pattern", "([")).statusCode(), "a broken pattern is refused");
        Map<String, Object> short_ = rule("ignore", "");
        short_.put("reason", "짧음");
        assertEquals(400, dev.post("/api/rules", short_).statusCode(), "a reason is required");
        Map<String, Object> list = dev.ok("/api/rules", rule("pattern", "^RUN \\d{2}:\\d{2}:\\d{2} CARD 4111$"));
        Map<String, Object> r1 = ((List<Map<String, Object>>) list.get("rules")).get(0);
        assertEquals("R-0001", r1.get("id"));
        assertEquals("proposed", r1.get("state"));
        assertEquals(List.of(), r1.get("actions"), "the proposer cannot decide");
        assertEquals(409, GovKit.login(port, "jh.park").post("/api/rules", rule("pattern", "x")).statusCode(), "one open rule per field and type");

        assertEquals(403, dev.post("/api/rules/R-0001/approve", decide("", GovKit.PW)).statusCode());
        GovKit.User approver = GovKit.login(port, "yj.choi");
        assertEquals(403, approver.post("/api/rules/R-0001/approve", decide("", "wrong-password")).statusCode());
        assertEquals(400, approver.post("/api/rules/R-0001/reject", decide("짧음", GovKit.PW)).statusCode());
        approver.ok("/api/rules/R-0001/approve", decide("시각 줄만 해당함을 확인", GovKit.PW));
        assertTrue(actions().containsAll(List.of("COMPARE_RULE_PROPOSED", "COMPARE_RULE_APPROVED", "DENIED", "REAUTH_FAIL")), actions().toString());

        Map<String, Object> after = dev.json("/api/runs/CBACT02C/carddemo");
        assertEquals(false, after.get("allSame"), "the strict byte verdict does not change");
        assertEquals(true, after.get("coveredByRules"));
        assertEquals(1, ((Number) ((Map<String, Object>) sysout(after).get("classes")).get("allowed")).intValue());
        Map<String, Object> recs = dev.json("/api/runs/CBACT02C/carddemo/records?file=SYSOUT.txt&from=0&limit=50&onlyDiff=true");
        Map<String, Object> row = ((List<Map<String, Object>>) recs.get("rows")).get(0);
        assertEquals("allowed", row.get("cls"));
        assertEquals("R-0001", ((List<Map<String, Object>>) row.get("fields")).get(0).get("allowedBy"));

        String detail = approver.get("/api/approvals/CBACT02C").body();
        assertTrue(detail.contains("승인된 비교 예외로 통과 1건"), detail);
    }

    @Test
    @SuppressWarnings("unchecked")
    void maskRulesAreForTheSecurityOfficerAndHideValuesEverywhere() throws Exception {
        GovKit.User dev = GovKit.login(port, "dy.kim");
        Map<String, Object> m = rule("mask", "");
        m.put("field", "*");
        dev.ok("/api/rules", m);
        GovKit.User approver = GovKit.login(port, "yj.choi");
        assertEquals(403, approver.post("/api/rules/R-0001/approve", decide("", GovKit.PW)).statusCode(), "masks are for the security officer");
        GovKit.User sec = GovKit.login(port, "mh.jung");
        sec.ok("/api/rules/R-0001/approve", decide("카드번호가 찍히는 줄이라 가림", GovKit.PW));

        Map<String, Object> run = dev.json("/api/runs/CBACT02C/carddemo");
        assertEquals(false, run.get("coveredByRules"), "a mask never accepts a difference");
        assertFalse(String.valueOf(sysout(run).get("detail")).contains("4111"));
        assertFalse(Json.write(sysout(run).get("fields")).contains("4111"));
        Map<String, Object> recs = dev.json("/api/runs/CBACT02C/carddemo/records?file=SYSOUT.txt&from=0&limit=50&onlyDiff=false");
        assertFalse(Json.write(recs.get("rows")).contains("4111"), Json.write(recs.get("rows")));
        assertEquals(List.of("*"), recs.get("masked"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void retiringAnExceptionInvalidatesTheProgramsApproval() throws Exception {
        GovKit.User dev = GovKit.login(port, "dy.kim");
        dev.ok("/api/rules", rule("ignore", ""));
        GovKit.User approver = GovKit.login(port, "yj.choi");
        approver.ok("/api/rules/R-0001/approve", decide("", GovKit.PW));

        // 확정된 승인 하나 (대상 해시는 지금 그대로)
        Approvals ap = new Approvals(gov, ws);
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("program", "CBACT02C");
        a.put("state", "approved");
        a.put("target", ap.current("CBACT02C").map());
        a.put("history", new ArrayList<>());
        Files.writeString(gov.dir.resolve("approvals/CBACT02C.json"), Json.write(a));

        assertEquals(400, approver.post("/api/rules/R-0001/retire", decide("짧음", GovKit.PW)).statusCode());
        Map<String, Object> l = approver.ok("/api/rules/R-0001/retire", decide("시각 줄을 고정해 예외가 필요 없어짐", GovKit.PW));
        assertEquals("retired", ((List<Map<String, Object>>) l.get("rules")).get(0).get("state"));
        assertEquals("invalid", ap.load("CBACT02C").get("state"));
        assertTrue(actions().containsAll(List.of("COMPARE_RULE_RETIRED", "APPROVAL_INVALIDATED")));
        assertEquals(false, dev.json("/api/runs/CBACT02C/carddemo").get("coveredByRules"), "a retired rule no longer applies");
    }
}
