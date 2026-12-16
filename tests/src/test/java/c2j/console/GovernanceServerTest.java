package c2j.console;

import c2j.harness.Compare;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 통제 통합 테스트: 실제 CardDemo 소스로 서버를 띄우고 HTTP 로 로그인·권한·CSRF·승인 흐름·증적 패키지·
 * 해시 변경 무효화·감사 기록 점검을 끝까지 확인한다. 검증 실행 기록은 변환본 Java 를 그대로 담아 임시 폴더에 만든다.
 */
class GovernanceServerTest {
    static final Path CD = Path.of("vendor/carddemo/app");
    static final List<String> CHECKS_OK = List.of();

    @TempDir
    Path tmp;
    GovKit.TestClock clock;
    Workspace ws;
    Governance gov;
    Server server;
    int port;

    @BeforeEach
    void start() throws Exception {
        Path src = Files.createDirectories(tmp.resolve("cbl"));
        for (String f : List.of("CBEXPORT.cbl", "CBACT02C.cbl", "CBTRN01C.cbl")) {
            Files.copy(CD.resolve("cbl").resolve(f), src.resolve(f));
        }
        Path runs = tmp.resolve("runs");
        ws = new Workspace("CardDemo 배치", List.of(src.resolve("CBEXPORT.cbl"), src.resolve("CBACT02C.cbl"), src.resolve("CBTRN01C.cbl")),
                List.of(CD.resolve("cpy")), runs);
        makeRun(runs, "CBTRN01C", "carddemo", true);
        makeRun(runs, "CBTRN01C", "edge", true);
        makeRun(runs, "CBACT02C", "carddemo", false);
        clock = new GovKit.TestClock();
        gov = GovKit.gov(tmp.resolve("gov"), clock, null);
        server = GovKit.server(ws, new Assistant(ws, null, null), gov);
        port = server.port();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    /** 검증 실행 하나. 변환본은 지금 Workspace 가 만든 Java 그대로 둔다(승인 조건: 현재 변환본으로 실행). */
    void makeRun(Path runs, String prog, String ds, boolean same) throws IOException {
        Path d = runs.resolve(prog).resolve(ds);
        Files.createDirectories(d.resolve("cobol"));
        Files.createDirectories(d.resolve("java/src/carddemo/batch"));
        Workspace.Source s = ws.source(prog);
        Files.writeString(d.resolve("java/src/carddemo/batch").resolve(s.javaFile()), s.java(), StandardCharsets.UTF_8);
        Files.writeString(d.resolve("cobol/SYSOUT.txt"), "START\nLINE A\nEND\n");
        Files.writeString(d.resolve("java/SYSOUT.txt"), same ? "START\nLINE A\nEND\n" : "START\nLINE B\nEND\n");
        Files.writeString(d.resolve("cobol/rc.txt"), "0\n");
        Files.writeString(d.resolve("java/rc.txt"), "0\n");
        List<Compare.Result> rs = List.of(Compare.compare(d.resolve("cobol/SYSOUT.txt"), d.resolve("java/SYSOUT.txt"), 0),
                Compare.compare(d.resolve("cobol/rc.txt"), d.resolve("java/rc.txt"), 0));
        Files.writeString(d.resolve("report.json"), Compare.json(prog + "/" + ds, rs.stream().allMatch(Compare.Result::same), rs));
        Files.writeString(d.resolve("files.tsv"), "");
    }

    static Map<String, Object> act(String comment, boolean checks) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("comment", comment);
        m.put("password", GovKit.PW);
        m.put("checks", checks ? List.of(true, true, true, true) : List.of());
        return m;
    }

    List<String> actions() {
        return gov.audit.all().stream().map(r -> (String) r.get("action")).toList();
    }

    // ---------------------------------------------------------------- 접근 통제

    @Test
    void everyApiNeedsASessionButTheLoginScreenLoads() throws Exception {
        GovKit.User anon = new GovKit.User(port, null);
        assertEquals(401, anon.get("/api/overview").statusCode());
        assertEquals(Boolean.TRUE, GovKit.body(anon.get("/api/programs/CBTRN01C")).get("login"));
        assertEquals(401, anon.post("/api/reload", "{}").statusCode());
        assertEquals(200, anon.get("/").statusCode());
        assertEquals(200, anon.get("/api/auth/hint").statusCode(), "seed mode shows the training accounts");
        HttpResponse<String> ok = GovKit.login(port, "dy.kim", GovKit.PW);
        String cookie = ok.headers().firstValue("Set-Cookie").orElseThrow();
        assertTrue(cookie.contains("HttpOnly") && cookie.contains("SameSite=Strict"), cookie);
        assertFalse(ok.body().contains("pbkdf2"), "no password hash leaves the server");
    }

    @Test
    @SuppressWarnings("unchecked")
    void loginScreenListsAccountsStillOnTheFirstPasswordOnlyInSeedMode() throws Exception {
        GovKit.User anon = new GovKit.User(port, null);
        List<Map<String, Object>> acc = (List<Map<String, Object>>) GovKit.body(anon.get("/api/auth/hint")).get("accounts");
        assertEquals(6, acc.size());
        Map<String, Object> qa = acc.stream().filter(a -> "jh.park".equals(a.get("id"))).findFirst().orElseThrow();
        assertEquals("박지훈", qa.get("name"));
        assertEquals("qa", qa.get("role"));
        assertEquals("검토자", qa.get("roleLabel"));
        assertEquals("품질검증팀", qa.get("dept"));
        assertEquals(GovKit.PW, qa.get("password"));
        assertFalse(GovKit.body(anon.get("/api/auth/hint")).toString().contains("pbkdf2"), "no hash");

        GovKit.User u = GovKit.login(port, "jh.oh");
        u.ok("/api/auth/password", Map.of("current", GovKit.PW, "next", "Hanbit#2027x"));
        acc = (List<Map<String, Object>>) GovKit.body(anon.get("/api/auth/hint")).get("accounts");
        assertEquals(5, acc.size(), "a changed password leaves the list");
        assertTrue(acc.stream().noneMatch(a -> "jh.oh".equals(a.get("id"))));

        Governance real = new Governance(tmp.resolve("gov-real"), Clock.systemUTC(), false);
        assertEquals(List.of(), real.hint(), "without --seed-accounts nothing is shown");
    }

    @Test
    void wrongPasswordsCountAndLockTheAccountUntilUnlocked() throws Exception {
        for (int i = 1; i <= 4; i++) {
            HttpResponse<String> r = GovKit.login(port, "jh.oh", "nope");
            assertEquals(401, r.statusCode());
            assertEquals((long) i, GovKit.body(r).get("fails"));
        }
        assertEquals(423, GovKit.login(port, "jh.oh", "nope").statusCode());
        assertEquals(423, GovKit.login(port, "jh.oh", GovKit.PW).statusCode());
        assertTrue(actions().contains("ACCOUNT_LOCKED"));

        GovKit.User sec = GovKit.login(port, "mh.jung");
        assertEquals(400, sec.post("/api/admin/users/jh.oh/unlock", Map.of("reason", "", "password", GovKit.PW)).statusCode());
        sec.ok("/api/admin/users/jh.oh/unlock", Map.of("reason", "본인 전화 확인", "password", GovKit.PW));
        assertEquals(200, GovKit.login(port, "jh.oh", GovKit.PW).statusCode());
        assertTrue(actions().contains("ACCOUNT_UNLOCKED"));
    }

    @Test
    void stateChangesNeedTheCsrfTokenAndRolesAreEnforced() throws Exception {
        GovKit.User dev = GovKit.login(port, "dy.kim");
        assertEquals(403, dev.post("/api/reload", "{}", false).statusCode(), "no CSRF header");
        assertEquals(200, dev.post("/api/reload", "{}").statusCode());

        assertEquals(403, dev.get("/api/audit").statusCode());
        assertEquals(403, dev.get("/api/admin/users").statusCode());
        assertEquals(403, dev.post("/api/admin/ai-policy", Map.of("mode", "gateway")).statusCode());
        long denied = gov.audit.all().stream().filter(r -> "DENIED".equals(r.get("action")) && "dy.kim".equals(r.get("actor"))).count();
        assertEquals(3, denied, "each refusal is recorded");
        assertEquals(200, GovKit.login(port, "yj.choi").get("/api/audit").statusCode(), "approver can read the audit log");
        GovKit.User ap = GovKit.login(port, "yj.choi");
        assertEquals(403, ap.post("/api/audit/verify", "{}").statusCode(), "only the security admin verifies");
    }

    @Test
    void idleSessionIsLoggedOutAndRecorded() throws Exception {
        GovKit.User dev = GovKit.login(port, "dy.kim");
        assertEquals(200, dev.get("/api/overview").statusCode());
        clock.advance(Duration.ofMinutes(16));
        HttpResponse<String> r = dev.get("/api/overview");
        assertEquals(401, r.statusCode());
        assertEquals(Boolean.TRUE, GovKit.body(r).get("expired"));
        assertTrue(actions().contains("SESSION_EXPIRED"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void newUserMustChangeTheTemporaryPasswordFirst() throws Exception {
        GovKit.User sec = GovKit.login(port, "mh.jung");
        Map<String, Object> made = sec.ok("/api/admin/users", Map.of("id", "hj.kang", "name", "강하준", "dept", "카드계 전환팀", "role", "dev", "password", GovKit.PW));
        String temp = (String) made.get("temporaryPassword");
        assertNotNull(temp);
        assertEquals(409, sec.post("/api/admin/users", Map.of("id", "hj.kang", "name", "x", "dept", "y", "role", "dev", "password", GovKit.PW)).statusCode());
        assertFalse(Files.readString(tmp.resolve("gov/users.json")).contains(temp), "only the hash is stored");

        HttpResponse<String> l = GovKit.login(port, "hj.kang", temp);
        assertEquals(200, l.statusCode());
        assertEquals(Boolean.TRUE, GovKit.body(l).get("mustChange"));
        GovKit.User u = new GovKit.User(port, "hj.kang");
        u.cookie = l.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
        u.csrf = (String) GovKit.body(l).get("csrf");
        HttpResponse<String> blocked = u.get("/api/overview");
        assertEquals(403, blocked.statusCode());
        assertEquals(Boolean.TRUE, GovKit.body(blocked).get("mustChange"));
        assertEquals(400, u.post("/api/auth/password", Map.of("current", temp, "next", "short")).statusCode());
        assertEquals(403, u.post("/api/auth/password", Map.of("current", "wrong", "next", "Hanbit#2027x")).statusCode());
        u.ok("/api/auth/password", Map.of("current", temp, "next", "Hanbit#2027x"));
        assertEquals(200, u.get("/api/overview").statusCode());
        assertTrue(actions().contains("PASSWORD_CHANGED"));
        assertTrue(actions().contains("USER_CREATED"));
    }

    // ---------------------------------------------------------------- 승인 흐름과 증적

    @Test
    @SuppressWarnings("unchecked")
    void requestReviewApproveThenEvidencePackageVerifies() throws Exception {
        GovKit.User dev = GovKit.login(port, "dy.kim");
        GovKit.User qa = GovKit.login(port, "jh.park");
        GovKit.User ap = GovKit.login(port, "yj.choi");

        Map<String, Object> d = dev.json("/api/approvals/CBTRN01C");
        assertEquals("none", d.get("state"));
        assertTrue(((List<Map<String, Object>>) d.get("conditions")).stream().allMatch(c -> Boolean.TRUE.equals(c.get("ok"))), String.valueOf(d.get("conditions")));
        assertEquals(List.of("request"), ((Map<String, Object>) d.get("can")).get("actions"));

        // 조건 미달(불일치 실행) 프로그램은 요청할 수 없다
        assertEquals(409, dev.post("/api/approvals/CBACT02C/request", act("요청", false)).statusCode());
        // 막힌 프로그램은 대상이 아니다
        assertEquals("blocked", dev.json("/api/approvals/CBEXPORT").get("state"));

        // 순서를 건너뛸 수 없다
        assertEquals(403, qa.post("/api/approvals/CBTRN01C/review", act("검토", true)).statusCode());
        HttpResponse<String> badPw = dev.post("/api/approvals/CBTRN01C/request", Map.of("comment", "요청합니다", "password", "nope", "checks", CHECKS_OK));
        assertEquals(403, badPw.statusCode());
        assertEquals("none", dev.json("/api/approvals/CBTRN01C").get("state"), "wrong password changes nothing");

        assertEquals("requested", dev.ok("/api/approvals/CBTRN01C/request", act("기본·경계 2건 같음", false)).get("state"));
        assertEquals(1L, qa.json("/api/approvals").get("myTurn"));
        assertEquals(403, dev.post("/api/approvals/CBTRN01C/review", act("셀프 검토", true)).statusCode(), "developer cannot review");
        assertEquals(400, qa.post("/api/approvals/CBTRN01C/review", act("체크 없이", false)).statusCode(), "checklist is required");
        // CBTRN01C 에는 높음 위험 규칙(정수부 잘림 MOVE)이 있어 기본 세 항목만으로는 검토를 마칠 수 없다
        assertTrue(((Number) ((Map<String, Object>) qa.json("/api/approvals/CBTRN01C").get("risk")).get("high")).intValue() > 0);
        Map<String, Object> three = act("세 항목만", true);
        three.put("checks", List.of(true, true, true));
        assertEquals(400, qa.post("/api/approvals/CBTRN01C/review", three).statusCode(), "high-risk findings need the 4th check");
        assertEquals("reviewed", qa.ok("/api/approvals/CBTRN01C/review", act("정상·경계 경로 확인", true)).get("state"));
        assertEquals(403, qa.post("/api/approvals/CBTRN01C/approve", act("승인", false)).statusCode(), "reviewer cannot approve");
        assertEquals(400, ap.post("/api/approvals/CBTRN01C/reject", act("짧음", false)).statusCode(), "reject reason is 10+ chars");
        Map<String, Object> done = ap.ok("/api/approvals/CBTRN01C/approve", act("이관 승인합니다", false));
        assertEquals("approved", done.get("state"));
        List<Map<String, Object>> hist = (List<Map<String, Object>>) done.get("history");
        assertEquals(List.of("dy.kim", "jh.park", "yj.choi"), hist.stream().map(h -> h.get("actor")).toList());
        assertTrue(Files.isRegularFile(tmp.resolve("gov/approvals/CBTRN01C.json")));

        // 증적 보고서와 패키지
        Map<String, Object> rep = dev.json("/api/reports/CBTRN01C");
        String docNo = (String) rep.get("docNo");
        assertTrue(docNo.matches("EVD-\\d{8}-CBTRN01C"), docNo);
        assertEquals(2, ((List<Object>) rep.get("runs")).size());
        assertEquals(3, ((List<Object>) rep.get("signatures")).size());
        HttpResponse<byte[]> z = ap.getBytes("/api/reports/CBTRN01C/package.zip");
        assertEquals(200, z.statusCode());
        assertTrue(z.headers().firstValue("Content-Disposition").orElse("").contains(docNo + ".zip"));
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(z.body()), StandardCharsets.UTF_8)) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                files.put(e.getName(), in.readAllBytes());
            }
        }
        assertEquals(List.of("target.json", "approvals.json", "runs.json", "audit-excerpt.jsonl", "compare-rules.json", "evidence.html", "manifest.sha256"), List.copyOf(files.keySet()));
        String manifest = new String(files.get("manifest.sha256"), StandardCharsets.UTF_8);
        for (String line : manifest.strip().split("\n")) {
            String[] p = line.split("  ");
            assertEquals(p[0], AuditLog.sha256(files.get(p[1])), "manifest entry " + p[1]);
        }
        Map<String, Object> target = (Map<String, Object>) Json.parse(new String(files.get("target.json"), StandardCharsets.UTF_8));
        assertEquals(((Map<String, Object>) d.get("current")).get("javaSha"), target.get("javaSha"));
        assertTrue(new String(files.get("evidence.html"), StandardCharsets.UTF_8).contains(docNo));
        Map<String, Object> exp = gov.audit.all().stream().filter(r -> "EVIDENCE_EXPORTED".equals(r.get("action"))).reduce((a, b) -> b).orElseThrow();
        assertEquals("yj.choi", exp.get("actor"));
        assertEquals(AuditLog.sha256(z.body()), ((Map<String, Object>) exp.get("detail")).get("sha256"), "audit keeps the package hash");
        assertTrue(actions().containsAll(List.of("APPROVAL_REQUESTED", "APPROVAL_REVIEWED", "APPROVAL_APPROVED", "REPORT_VIEWED")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void changingTheSourceInvalidatesTheApprovalAndTheReport() throws Exception {
        GovKit.User dev = GovKit.login(port, "dy.kim");
        GovKit.User qa = GovKit.login(port, "jh.park");
        GovKit.User ap = GovKit.login(port, "yj.choi");
        dev.ok("/api/approvals/CBTRN01C/request", act("요청합니다", false));
        qa.ok("/api/approvals/CBTRN01C/review", act("검토했습니다", true));
        ap.ok("/api/approvals/CBTRN01C/approve", act("승인합니다", false));
        assertEquals(200, dev.get("/api/reports/CBTRN01C").statusCode());

        Path cbl = tmp.resolve("cbl/CBTRN01C.cbl");
        Files.writeString(cbl, Files.readString(cbl, StandardCharsets.ISO_8859_1) + "      * CHANGED AFTER APPROVAL\n", StandardCharsets.ISO_8859_1);
        dev.ok("/api/reload", Map.of());
        Map<String, Object> d = dev.json("/api/approvals/CBTRN01C");
        assertEquals("invalid", d.get("state"));
        assertEquals(409, dev.get("/api/reports/CBTRN01C").statusCode(), "no evidence for a version nobody approved");
        Map<String, Object> inv = gov.audit.all().stream().filter(r -> "APPROVAL_INVALIDATED".equals(r.get("action"))).findFirst().orElseThrow();
        assertEquals("system", inv.get("actor"));
        assertEquals("approved", ((Map<String, Object>) inv.get("detail")).get("beforeState"));
    }

    @Test
    void separationHoldsEvenAfterARoleChange() throws Exception {
        GovKit.User dev = GovKit.login(port, "dy.kim");
        dev.ok("/api/approvals/CBTRN01C/request", act("요청합니다", false));
        GovKit.User sec = GovKit.login(port, "mh.jung");
        sec.ok("/api/admin/users/dy.kim/role", Map.of("role", "qa", "reason", "검토 인력 보강", "password", GovKit.PW));
        assertEquals(401, dev.get("/api/overview").statusCode(), "role change ends the old session");
        GovKit.User asQa = GovKit.login(port, "dy.kim");
        HttpResponse<String> r = asQa.post("/api/approvals/CBTRN01C/review", act("내가 검토", true));
        assertEquals(403, r.statusCode());
        assertTrue(r.body().contains("직접 요청한 건"), r.body());
        assertTrue(gov.audit.all().stream().anyMatch(x -> "DENIED".equals(x.get("action")) && "dy.kim".equals(x.get("actor"))));
        assertTrue(actions().contains("ROLE_CHANGED"));
        assertEquals(400, sec.post("/api/admin/users/mh.jung/role", Map.of("role", "dev", "reason", "x", "password", GovKit.PW)).statusCode(), "no self role change");
    }

    // ---------------------------------------------------------------- 감사 기록

    @Test
    @SuppressWarnings("unchecked")
    void securityAdminVerifiesExportsAndDetectsTampering() throws Exception {
        GovKit.User dev = GovKit.login(port, "dy.kim");
        dev.get("/api/programs/CBTRN01C");
        dev.get("/api/runs/CBTRN01C/carddemo");
        assertEquals(200, dev.post("/api/programs/CBTRN01C/download", "{}").statusCode());
        List<String> acts = actions();
        assertTrue(acts.containsAll(List.of("SOURCE_VIEWED", "RUN_VIEWED", "JAVA_DOWNLOADED")), acts.toString());

        GovKit.User sec = GovKit.login(port, "mh.jung");
        Map<String, Object> list = sec.json("/api/audit?actor=dy.kim&size=5");
        assertTrue(((List<Map<String, Object>>) list.get("items")).stream().allMatch(r -> "dy.kim".equals(r.get("actor"))));
        assertEquals(Boolean.TRUE, sec.ok("/api/audit/verify", Map.of()).get("ok"));
        HttpResponse<String> csv = sec.get("/api/audit/export.csv?action=SOURCE_VIEWED");
        assertEquals(200, csv.statusCode());
        assertTrue(csv.body().startsWith("﻿seq,at,actor"));
        assertEquals(2, csv.body().strip().split("\r\n").length , "header + one matching row");
        assertTrue(actions().contains("AUDIT_EXPORTED"));

        Path f;
        try (var st = Files.list(tmp.resolve("gov/audit"))) {
            f = st.filter(p -> p.toString().endsWith(".jsonl")).findFirst().orElseThrow();
        }
        List<String> lines = new java.util.ArrayList<>(Files.readAllLines(f, StandardCharsets.UTF_8));
        lines.set(2, lines.get(2).replace("dy.kim", "sy.lee"));
        Files.write(f, lines, StandardCharsets.UTF_8);
        Map<String, Object> v = sec.ok("/api/audit/verify", Map.of());
        assertEquals(Boolean.FALSE, v.get("ok"));
        assertEquals(3L, ((Number) v.get("brokenAt")).longValue());
    }

    @Test
    void blockedPolicyRefusesAiAndRecordsIt() throws Exception {
        GovKit.User dev = GovKit.login(port, "dy.kim");
        assertEquals("block", ((Map<?, ?>) dev.json("/api/assist/CBTRN01C").get("policy")).get("mode"));
        assertEquals(403, dev.get("/api/assist/CBTRN01C/preview").statusCode());
        HttpResponse<String> r = dev.post("/api/assist/CBTRN01C", Map.of("model", "claude-opus-5-5", "sha256", "x"));
        assertEquals(403, r.statusCode());
        assertTrue(r.body().contains("꺼져 있습니다"));
        assertEquals(2, actions().stream().filter("AI_BLOCKED"::equals).count());
        assertFalse(actions().contains("AI_SENT"));
    }
}
