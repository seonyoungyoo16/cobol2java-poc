package c2j.console;

import c2j.console.Governance.Denied;
import c2j.console.Governance.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 통제 단위 테스트: 비밀번호, 감사 기록 해시 체인, 승인 상태 판정(직무 분리), 세션·잠금, AI 정책 검증. */
class GovernanceTest {
    @TempDir
    Path tmp;

    // ---------------------------------------------------------------- 비밀번호

    @Test
    void passwordsAreSaltedPbkdf2AndRuleChecked() {
        String h1 = Passwords.hash("C2j#2026!", 1000);
        String h2 = Passwords.hash("C2j#2026!", 1000);
        assertTrue(h1.startsWith("pbkdf2-sha256$1000$"));
        assertNotEquals(h1, h2, "salt differs per hash");
        assertTrue(Passwords.verify("C2j#2026!", h1));
        assertFalse(Passwords.verify("C2j#2026?", h1));
        assertFalse(Passwords.verify("C2j#2026!", "garbage"));
        assertNotNull(Passwords.ruleViolation("short1A!"), "under 10 chars");
        assertNotNull(Passwords.ruleViolation("abcdefghijk"), "one class only");
        assertNull(Passwords.ruleViolation("Abcdefgh12"));
        String t = Passwords.temporary();
        assertNull(Passwords.ruleViolation(t), "temporary passwords satisfy the rule: " + t.length());
    }

    // ---------------------------------------------------------------- 감사 기록

    @Test
    @SuppressWarnings("unchecked")
    void auditChainLinksRecordsAndDetectsTamperingOnDisk() throws Exception {
        Path dir = tmp.resolve("audit");
        AuditLog log = new AuditLog(dir, Clock.systemUTC());
        log.append("dy.kim", "dev", "10.0.0.1", "LOGIN_OK", "", "ok", Map.of());
        log.append("dy.kim", "dev", "10.0.0.1", "APPROVAL_REQUESTED", "CBTRN01C", "ok", Map.of("javaSha", "ab"));
        log.append("jh.park", "qa", "10.0.0.2", "APPROVAL_REVIEWED", "CBTRN01C", "ok", Map.of());
        List<Map<String, Object>> all = log.all();
        assertEquals(AuditLog.GENESIS, all.get(0).get("prevHash"));
        assertEquals(all.get(0).get("hash"), all.get(1).get("prevHash"));
        assertEquals(all.get(1).get("hash"), all.get(2).get("prevHash"));
        assertEquals(3L, all.get(2).get("seq"));
        assertEquals(Boolean.TRUE, log.verify().get("ok"));

        // 다시 열어도 이어서 쓴다
        AuditLog again = new AuditLog(dir, Clock.systemUTC());
        again.append("yj.choi", "approver", "10.0.0.3", "APPROVAL_APPROVED", "CBTRN01C", "ok", Map.of());
        assertEquals(Boolean.TRUE, again.verify().get("ok"));
        assertEquals(4L, again.verify().get("count"));

        // 파일에서 2번 기록의 대상을 바꾸면 2번에서 깨진다
        Path f;
        try (var st = Files.list(dir)) {
            f = st.filter(p -> p.toString().endsWith(".jsonl")).findFirst().orElseThrow();
        }
        List<String> lines = new ArrayList<>(Files.readAllLines(f, StandardCharsets.UTF_8));
        lines.set(1, lines.get(1).replace("CBTRN01C", "CBACT02C"));
        Files.write(f, lines, StandardCharsets.UTF_8);
        Map<String, Object> v = again.verify();
        assertEquals(Boolean.FALSE, v.get("ok"));
        assertEquals(2L, ((Number) v.get("brokenAt")).longValue());

        // 기록을 지워도 뒤 기록의 연결이 끊긴다
        lines = new ArrayList<>(Files.readAllLines(f, StandardCharsets.UTF_8));
        lines.set(1, lines.get(1).replace("CBACT02C", "CBTRN01C"));
        lines.remove(2);
        Files.write(f, lines, StandardCharsets.UTF_8);
        v = again.verify();
        assertEquals(Boolean.FALSE, v.get("ok"));
        assertEquals(3L, ((Number) v.get("brokenAt")).longValue());
    }

    // ---------------------------------------------------------------- 승인 판정

    static Governance.User user(String id, Role r) {
        Governance.User u = new Governance.User();
        u.id = id;
        u.name = id;
        u.role = r;
        return u;
    }

    static Map<String, Object> approval(String state, String... actorActions) {
        List<Map<String, Object>> h = new ArrayList<>();
        for (String aa : actorActions) {
            String[] p = aa.split(":");
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("actor", p[0]);
            e.put("action", p[1]);
            h.add(e);
        }
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("state", state);
        a.put("history", h);
        return a;
    }

    @SuppressWarnings("unchecked")
    static List<String> actions(Governance.User u, String state, Map<String, Object> a, boolean conds) {
        return (List<String>) Approvals.can(u, state, a, conds).get("actions");
    }

    @Test
    void stateMachineEnforcesRolesAndSeparationOfDuties() {
        Governance.User dev = user("dy.kim", Role.dev);
        Governance.User qa = user("jh.park", Role.qa);
        Governance.User ap = user("yj.choi", Role.approver);
        Governance.User sec = user("mh.jung", Role.sec);
        Map<String, Object> none = approval("none");
        assertEquals(List.of("request"), actions(dev, "none", none, true));
        assertEquals(List.of(), actions(dev, "none", none, false), "conditions not met");
        assertEquals(List.of(), actions(qa, "none", none, true));
        assertEquals(List.of(), actions(sec, "none", none, true), "security admin never takes part");
        assertEquals(List.of("request"), actions(dev, "invalid", approval("invalid"), true));
        assertEquals(List.of("request"), actions(dev, "rejected", approval("rejected"), true));

        Map<String, Object> req = approval("requested", "dy.kim:request");
        assertEquals(List.of("review", "reject"), actions(qa, "requested", req, true));
        assertEquals(List.of(), actions(dev, "requested", req, true));
        assertEquals(List.of(), actions(ap, "requested", req, true), "approver waits for the review");
        // 요청자가 나중에 검토자 역할을 받아도 자기 건은 검토할 수 없다
        assertEquals(List.of(), actions(user("dy.kim", Role.qa), "requested", req, true));

        Map<String, Object> rev = approval("reviewed", "dy.kim:request", "jh.park:review");
        assertEquals(List.of("approve", "reject"), actions(ap, "reviewed", rev, true));
        assertEquals(List.of(), actions(qa, "reviewed", rev, true));
        assertEquals(List.of(), actions(user("jh.park", Role.approver), "reviewed", rev, true), "reviewer cannot also approve");
        assertEquals(List.of(), actions(user("dy.kim", Role.approver), "reviewed", rev, true), "requester cannot approve");

        assertEquals(List.of(), actions(ap, "approved", approval("approved"), true));
        assertEquals(List.of(), actions(dev, "blocked", approval("none"), true));
    }

    // ---------------------------------------------------------------- 계정·세션

    @Test
    void lockoutAfterFiveFailuresIncludingReauth() throws Exception {
        GovKit.TestClock clock = new GovKit.TestClock();
        Governance g = GovKit.gov(tmp.resolve("g"), clock, null);
        for (int i = 1; i <= 4; i++) {
            Denied d = assertThrows(Denied.class, () -> g.login("jh.oh", "wrong", "10.0.0.9"));
            assertEquals(401, d.status);
        }
        Governance.Login l = g.login("jh.oh", GovKit.PW, "10.0.0.9");
        assertEquals(0L, g.user("jh.oh").fails, "success resets the counter");
        for (int i = 1; i <= 4; i++) {
            assertEquals(403, assertThrows(Denied.class, () -> g.reauth(l.session(), "wrong", "CBTRN01C")).status);
        }
        assertEquals(423, assertThrows(Denied.class, () -> g.reauth(l.session(), "wrong", "CBTRN01C")).status);
        assertTrue(g.user("jh.oh").locked);
        assertEquals(423, assertThrows(Denied.class, () -> g.login("jh.oh", GovKit.PW, "10.0.0.9")).status, "locked even with the right password");
        assertNull(g.session(l.session().sid), "sessions end when the account locks");
        List<String> acts = g.audit.all().stream().map(r -> (String) r.get("action")).toList();
        assertTrue(acts.contains("REAUTH_FAIL"));
        assertTrue(acts.contains("ACCOUNT_LOCKED"));
    }

    @Test
    void idleSessionExpiresAfterFifteenMinutes() throws Exception {
        GovKit.TestClock clock = new GovKit.TestClock();
        Governance g = GovKit.gov(tmp.resolve("g"), clock, null);
        Governance.Login l = g.login("dy.kim", GovKit.PW, "10.0.0.1");
        clock.advance(Duration.ofMinutes(14));
        g.touch(g.session(l.session().sid));
        clock.advance(Duration.ofMinutes(14));
        assertNotNull(g.session(l.session().sid), "activity extends the session");
        clock.advance(Duration.ofMinutes(16));
        Denied d = assertThrows(Denied.class, () -> g.session(l.session().sid));
        assertEquals(401, d.status);
        assertEquals(Boolean.TRUE, d.extra.get("expired"));
        assertTrue(g.audit.all().stream().anyMatch(r -> "SESSION_EXPIRED".equals(r.get("action"))));
    }

    // ---------------------------------------------------------------- AI 정책

    @Test
    void aiPolicyDefaultsToBlockAndOnlyAllowsRegisteredHttpsHosts() throws Exception {
        Governance g = GovKit.gov(tmp.resolve("g"), Clock.systemUTC(), null);
        assertEquals("block", g.policy().get("mode"), "no policy file means blocked");
        Governance.Session s = g.login("mh.jung", GovKit.PW, "10.0.0.8").session();
        Map<String, Object> base = new LinkedHashMap<>(Map.of("mode", "gateway", "models", List.of("claude-opus-5-5"), "daily", 10L,
                "reason", "시범 적용", "password", GovKit.PW));
        Map<String, Object> http = new LinkedHashMap<>(base);
        http.put("url", "http://llm-gw.corp.internal/anthropic");
        assertEquals(400, assertThrows(Denied.class, () -> g.setPolicy(s, http)).status);
        Map<String, Object> other = new LinkedHashMap<>(base);
        other.put("url", "https://api.anthropic.com");
        assertTrue(assertThrows(Denied.class, () -> g.setPolicy(s, other)).getMessage().contains("등록되지 않은 호스트"));
        Map<String, Object> limit = new LinkedHashMap<>(base);
        limit.put("url", "https://llm-gw.corp.internal/anthropic");
        limit.put("daily", 0L);
        assertEquals(400, assertThrows(Denied.class, () -> g.setPolicy(s, limit)).status);
        Map<String, Object> noReason = new LinkedHashMap<>(limit);
        noReason.put("daily", 10L);
        noReason.put("reason", "");
        assertEquals(400, assertThrows(Denied.class, () -> g.setPolicy(s, noReason)).status);
        Map<String, Object> badPw = new LinkedHashMap<>(noReason);
        badPw.put("reason", "시범 적용");
        badPw.put("password", "nope");
        assertEquals(403, assertThrows(Denied.class, () -> g.setPolicy(s, badPw)).status);
        assertEquals("block", g.policy().get("mode"), "nothing changes on failure");

        Map<String, Object> ok = new LinkedHashMap<>(badPw);
        ok.put("password", GovKit.PW);
        g.setPolicy(s, ok);
        assertEquals("gateway", g.policy().get("mode"));
        Map<String, Object> rec = g.audit.all().get(g.audit.size() - 1);
        assertEquals("AI_POLICY_CHANGED", rec.get("action"));
        assertTrue(String.valueOf(rec.get("detail")).contains("차단"));
        // 다시 열어도 정책이 남는다
        assertEquals("gateway", GovKit.gov(tmp.resolve("g"), Clock.systemUTC(), null).policy().get("mode"));
    }

    /** 같은 PC 게이트웨이(127.0.0.1)는 http 로 등록할 수 있다. 다른 호스트의 http 는 계속 거절한다. */
    @Test
    void samePcGatewayMayUseHttpWhenRegistered() throws Exception {
        Path dir = tmp.resolve("g-local");
        GovKit.gov(dir, Clock.systemUTC(), null);
        String props = Files.readString(dir.resolve("governance.properties")).replace("ai.hosts=llm-gw.corp.internal",
                "ai.hosts=llm-gw.corp.internal,127.0.0.1");
        Files.writeString(dir.resolve("governance.properties"), props);
        Governance g = new Governance(dir, Clock.systemUTC(), true);
        Governance.Session s = g.login("mh.jung", GovKit.PW, "10.0.0.8").session();
        Map<String, Object> req = new LinkedHashMap<>(Map.of("mode", "gateway", "models", List.of("claude-sonnet-5-5"), "daily", 10L,
                "reason", "같은 PC 게이트웨이", "password", GovKit.PW, "url", "http://llm-gw.corp.internal/anthropic"));
        assertTrue(assertThrows(Denied.class, () -> g.setPolicy(s, req)).getMessage().contains("https"));
        req.put("url", "http://127.0.0.1:8791/anthropic");
        g.setPolicy(s, req);
        assertEquals("http://127.0.0.1:8791/anthropic", g.policy().get("url"));
        assertTrue(String.valueOf(g.audit.all().get(g.audit.size() - 1).get("detail")).contains("127.0.0.1"));
    }

    @Test
    void csvExportGuardsAgainstFormulaInjection() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("seq", 1L);
        r.put("at", "2026-12-07T09:00:00.000+09:00");
        r.put("actor", "dy.kim");
        r.put("target", "=HYPERLINK(\"x\")");
        r.put("detail", Map.of());
        String csv = GovApi.csv(List.of(r));
        assertTrue(csv.startsWith("﻿seq,"));
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"x\"\")\""), csv);
    }
}
