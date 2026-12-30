package c2j.console;

import c2j.console.Governance.Denied;
import c2j.console.Governance.Role;
import c2j.console.Governance.Session;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 통제 API: 로그인·승인·증적·감사 기록·관리. Server 가 세션 확인 뒤 넘긴다. */
final class GovApi {
    static final Object SENT = new Object();
    private final Governance gov;
    private final Approvals approvals;
    private final Evidence evidence;
    private final CompareRules rules;

    GovApi(Governance gov, Approvals approvals, Evidence evidence, CompareRules rules) {
        this.gov = gov;
        this.approvals = approvals;
        this.evidence = evidence;
        this.rules = rules;
    }

    // ---------------------------------------------------------------- 로그인 (세션 없이)

    Object auth(HttpExchange ex, String method, String[] seg, String ip, Session cur) throws IOException {
        String what = seg.length > 1 ? seg[1] : "";
        if (method.equals("GET") && what.equals("hint")) {
            return Map.of("accounts", gov.hint());
        }
        if (method.equals("POST") && what.equals("login")) {
            Map<String, Object> req = Server.readJson(ex);
            Governance.Login l = gov.login(Governance.str(req, "id"), req.get("password") instanceof String p ? p : "", ip);
            ex.getResponseHeaders().add("Set-Cookie", "c2j_sid=" + l.session().sid + "; Path=/; HttpOnly; SameSite=Strict"
                    + (gov.config.secureCookie() ? "; Secure" : ""));
            return gov.me(l.session());
        }
        if (cur == null) {
            throw new Denied(401, "로그인이 필요합니다.", Map.of("login", true));
        }
        if (method.equals("GET") && what.equals("me")) {
            gov.touch(cur);
            return gov.me(cur);
        }
        Server.checkCsrf(ex, cur);
        if (method.equals("POST") && what.equals("logout")) {
            gov.logout(cur);
            ex.getResponseHeaders().add("Set-Cookie", "c2j_sid=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");
            return Map.of("ok", true);
        }
        if (method.equals("POST") && what.equals("password")) {
            Map<String, Object> req = Server.readJson(ex);
            gov.changePassword(cur, req.get("current") instanceof String c ? c : "", req.get("next") instanceof String n ? n : "");
            return gov.me(cur);
        }
        throw new Workspace.NotFound("없는 API입니다");
    }

    // ---------------------------------------------------------------- 세션 확인 뒤

    /** 처리했으면 응답 본문(또는 SENT), 아니면 null. */
    Object handle(HttpExchange ex, Session s, String method, String[] seg, Map<String, String> q) throws IOException, InterruptedException {
        switch (seg[0]) {
            case "approvals" -> {
                if (method.equals("GET") && seg.length == 1) {
                    return approvals.list(s);
                }
                if (method.equals("GET") && seg.length == 2) {
                    return approvals.detail(s, seg[1]);
                }
                if (method.equals("POST") && seg.length == 3) {
                    return approvals.act(s, seg[1], seg[2], Server.readJson(ex));
                }
            }
            case "rules" -> {
                if (method.equals("GET") && seg.length == 1) {
                    return rules.list(s);
                }
                if (method.equals("POST") && seg.length == 1) {
                    return rules.propose(s, Server.readJson(ex));
                }
                if (method.equals("POST") && seg.length == 3) {
                    return rules.act(s, seg[1], seg[2], Server.readJson(ex));
                }
            }
            case "reports" -> {
                if (method.equals("GET") && seg.length == 2) {
                    return evidence.report(s, seg[1]);
                }
                if (method.equals("GET") && seg.length == 3 && seg[2].equals("package.zip")) {
                    Evidence.Zip z = evidence.zip(s, seg[1]);
                    ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + z.name() + "\"");
                    Server.send(ex, 200, "application/zip", z.bytes());
                    return SENT;
                }
            }
            case "audit" -> {
                need(s, "감사 기록", Role.sec, Role.approver);
                if (method.equals("GET") && seg.length == 1) {
                    return auditList(q);
                }
                need(s, "감사 기록 관리", Role.sec);
                if (method.equals("POST") && seg.length == 2 && seg[1].equals("verify")) {
                    Map<String, Object> r = gov.audit.verify();
                    Map<String, Object> d = new LinkedHashMap<>(r);
                    gov.audit.append(s.userId, gov.user(s.userId).role.name(), s.ip, "AUDIT_VERIFIED",
                            "감사 기록 1~" + gov.audit.size() + "번", Boolean.TRUE.equals(r.get("ok")) ? "ok" : "fail", d);
                    return r;
                }
                if (method.equals("GET") && seg.length == 2 && seg[1].equals("export.csv")) {
                    List<Map<String, Object>> rows = filtered(q);
                    String name = "audit-" + LocalDate.now(gov.clock.withZone(AuditLog.ZONE)).toString().replace("-", "") + ".csv";
                    byte[] csv = csv(rows).getBytes(StandardCharsets.UTF_8);
                    Map<String, Object> d = new LinkedHashMap<>();
                    d.put("rows", (long) rows.size());
                    d.put("filter", new LinkedHashMap<>(q));
                    d.put("sha256", AuditLog.sha256(csv));
                    gov.record(s, "AUDIT_EXPORTED", name, d);
                    ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + name + "\"");
                    Server.send(ex, 200, "text/csv; charset=utf-8", csv);
                    return SENT;
                }
            }
            case "admin" -> {
                need(s, "관리", Role.sec);
                if (seg.length >= 2 && seg[1].equals("users")) {
                    if (method.equals("GET") && seg.length == 2) {
                        return Map.of("users", gov.users());
                    }
                    if (method.equals("POST") && seg.length == 2) {
                        return gov.createUser(s, Server.readJson(ex));
                    }
                    if (method.equals("POST") && seg.length == 4 && seg[3].equals("unlock")) {
                        gov.unlock(s, seg[2], Server.readJson(ex));
                        return Map.of("users", gov.users());
                    }
                    if (method.equals("POST") && seg.length == 4 && seg[3].equals("role")) {
                        gov.changeRole(s, seg[2], Server.readJson(ex));
                        return Map.of("users", gov.users());
                    }
                }
                if (seg.length == 3 && seg[1].equals("ai-policy") && seg[2].equals("test") && method.equals("POST")) {
                    return gov.testAi(s, Server.readJson(ex));
                }
                if (seg.length == 2 && seg[1].equals("ai-policy")) {
                    if (method.equals("GET")) {
                        return policyView();
                    }
                    if (method.equals("POST")) {
                        gov.setPolicy(s, Server.readJson(ex));
                        return policyView();
                    }
                }
            }
            default -> {
                return null;
            }
        }
        return null;
    }

    void need(Session s, String target, Role... roles) {
        Role r = gov.user(s.userId).role;
        if (!Arrays.asList(roles).contains(r)) {
            throw gov.deny(s, target, "역할 권한 없음");
        }
    }

    Map<String, Object> policyView() {
        Map<String, Object> p = new LinkedHashMap<>(gov.policy());
        if (p.get("changedBy") instanceof String by) {
            p.put("changedByName", gov.nameOf(by));
        }
        p.put("catalog", gov.ai.models().stream().map(m -> Map.of("id", m.id(), "label", m.label(), "note", m.note())).toList());
        List<Map<String, Object>> log = new ArrayList<>();
        for (Map<String, Object> r : gov.audit.all()) {
            if (List.of("AI_SENT", "AI_FAILED", "AI_BLOCKED", "AI_POLICY_CHANGED").contains(r.get("action"))) {
                Map<String, Object> x = new LinkedHashMap<>(r);
                x.put("actorName", gov.nameOf((String) r.get("actor")));
                log.add(0, x);
            }
        }
        p.put("log", log.size() > 50 ? log.subList(0, 50) : log);
        return p;
    }

    // ---------------------------------------------------------------- 감사 기록 조회

    List<Map<String, Object>> filtered(Map<String, String> q) {
        String period = q.getOrDefault("period", "all");
        String actor = q.getOrDefault("actor", "");
        String action = q.getOrDefault("action", "");
        String result = q.getOrDefault("result", "");
        String text = q.getOrDefault("q", "").toLowerCase();
        OffsetDateTime now = OffsetDateTime.now(gov.clock.withZone(AuditLog.ZONE));
        OffsetDateTime since = switch (period) {
            case "today" -> now.toLocalDate().atStartOfDay(AuditLog.ZONE).toOffsetDateTime();
            case "week" -> now.minusDays(7);
            default -> null;
        };
        List<Map<String, Object>> out = new ArrayList<>();
        List<Map<String, Object>> all = gov.audit.all();
        for (int i = all.size() - 1; i >= 0; i--) {
            Map<String, Object> r = all.get(i);
            if (since != null && OffsetDateTime.parse((String) r.get("at")).isBefore(since)) {
                continue;
            }
            if (!actor.isEmpty() && !actor.equals(r.get("actor"))) {
                continue;
            }
            if (!action.isEmpty() && !action.equals(r.get("action"))) {
                continue;
            }
            if (!result.isEmpty() && !result.equals(r.get("result"))) {
                continue;
            }
            if (!text.isEmpty() && !(r.get("target") + " " + Json.write(r.get("detail"))).toLowerCase().contains(text)) {
                continue;
            }
            out.add(r);
        }
        return out;
    }

    Map<String, Object> auditList(Map<String, String> q) {
        List<Map<String, Object>> rows = filtered(q);
        int size = Math.max(1, Math.min(100, Server.intParam(q, "size", 20)));
        int pages = Math.max(1, (rows.size() + size - 1) / size);
        int page = Math.max(0, Math.min(pages - 1, Server.intParam(q, "page", 0)));
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> r : rows.subList(Math.min(rows.size(), page * size), Math.min(rows.size(), page * size + size))) {
            Map<String, Object> x = new LinkedHashMap<>(r);
            x.put("actorName", gov.nameOf((String) r.get("actor")));
            items.add(x);
        }
        List<Map<String, Object>> all = gov.audit.all();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("total", (long) rows.size());
        out.put("page", (long) page);
        out.put("pages", (long) pages);
        out.put("count", (long) all.size());
        out.put("lastHash", all.isEmpty() ? AuditLog.GENESIS : all.get(all.size() - 1).get("hash"));
        Map<String, Object> lastCheck = null;
        for (int i = all.size() - 1; i >= 0; i--) {
            if ("AUDIT_VERIFIED".equals(all.get(i).get("action"))) {
                lastCheck = new LinkedHashMap<>(all.get(i));
                lastCheck.put("actorName", gov.nameOf((String) lastCheck.get("actor")));
                break;
            }
        }
        out.put("lastCheck", lastCheck);
        out.put("retentionYears", (long) gov.config.retentionYears());
        out.put("users", gov.users().stream().map(u -> Map.of("id", u.get("id"), "name", u.get("name"))).toList());
        return out;
    }

    static String csv(List<Map<String, Object>> rows) {
        List<String> cols = List.of("seq", "at", "actor", "role", "ip", "action", "target", "result", "detail", "prevHash", "hash");
        StringBuilder sb = new StringBuilder("﻿").append(String.join(",", cols)).append("\r\n");
        for (int i = rows.size() - 1; i >= 0; i--) {
            Map<String, Object> r = rows.get(i);
            List<String> v = new ArrayList<>();
            for (String c : cols) {
                Object o = c.equals("detail") ? Json.write(r.get("detail")) : r.get(c);
                String t = String.valueOf(o == null ? "" : o);
                if (!t.isEmpty() && "=+-@".indexOf(t.charAt(0)) >= 0 && !c.equals("seq")) {
                    t = "'" + t; // 표 계산기 수식 주입 방지
                }
                v.add("\"" + t.replace("\"", "\"\"") + "\"");
            }
            sb.append(String.join(",", v)).append("\r\n");
        }
        return sb.toString();
    }
}
