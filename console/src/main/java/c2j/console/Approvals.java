package c2j.console;

import c2j.console.Governance.Denied;
import c2j.console.Governance.Role;
import c2j.console.Governance.Session;
import c2j.console.Governance.User;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 프로그램 버전 승인: 요청(전환 개발자) → 검토(검토자) → 이관 승인(승인자). 반려는 검토자·승인자.
 * 승인 대상은 원본 COBOL·변환 Java 의 SHA-256 이며, 둘 중 하나라도 바뀌면 진행 중·확정 승인은 무효가 된다.
 * 상태는 {@code approvals/<PROG>.json}.
 */
final class Approvals {
    static final List<String> LIVE = List.of("requested", "reviewed", "approved");
    static final Map<String, String> NEXT = Map.of("request", "requested", "review", "reviewed", "approve", "approved", "reject", "rejected");
    static final Map<String, String> EVENT = Map.of("request", "APPROVAL_REQUESTED", "review", "APPROVAL_REVIEWED",
            "approve", "APPROVAL_APPROVED", "reject", "APPROVAL_REJECTED");

    private final Governance gov;
    final Workspace ws;
    private final Path dir;

    Approvals(Governance gov, Workspace ws) {
        this.gov = gov;
        this.ws = ws;
        this.dir = gov.dir.resolve("approvals");
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 승인 대상. runtimeSha: c2j 런타임 소스 트리 해시 (같은 Java 라도 런타임이 바뀌면 다르게 돈다). */
    record Target(String cobolFile, String cobolSha, String javaFile, String javaSha, String runtimeSha) {
        Map<String, Object> map() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("cobolFile", cobolFile);
            m.put("cobolSha", cobolSha);
            m.put("javaFile", javaFile);
            m.put("javaSha", javaSha);
            m.put("runtimeSha", runtimeSha);
            return m;
        }
    }

    Target current(String id) throws IOException {
        Workspace.Source s = ws.source(id);
        return new Target(s.file(), AuditLog.sha256(s.cobol().getBytes(StandardCharsets.ISO_8859_1)), s.javaFile(),
                s.java() == null ? null : AuditLog.sha256(s.java()), ws.runtimeSha());
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> load(String id) throws IOException {
        Path f = dir.resolve(id + ".json");
        if (Files.exists(f)) {
            return (Map<String, Object>) Json.parse(Files.readString(f, StandardCharsets.UTF_8));
        }
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("program", id);
        a.put("state", "none");
        a.put("target", null);
        a.put("history", new ArrayList<>());
        return a;
    }

    private void save(String id, Map<String, Object> a) {
        gov.writeAtomic(dir.resolve(id + ".json"), Json.write(a));
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> history(Map<String, Object> a) {
        return (List<Map<String, Object>>) a.get("history");
    }

    @SuppressWarnings("unchecked")
    List<String> programIds() throws IOException {
        List<String> ids = new ArrayList<>();
        for (Object o : (List<Object>) ws.overview().get("programs")) {
            ids.add((String) ((Map<String, Object>) o).get("id"));
        }
        return ids;
    }

    /** 해시가 바뀐 승인을 무효로 돌린다. 목록·상세·처리 전에 부른다. */
    @SuppressWarnings("unchecked")
    synchronized void sync() throws IOException {
        for (String id : programIds()) {
            Map<String, Object> a = load(id);
            if (!LIVE.contains(a.get("state"))) {
                continue;
            }
            Map<String, Object> t = (Map<String, Object>) a.get("target");
            Target cur = current(id);
            // 이전 형식의 승인 대상에는 runtimeSha 가 없다: 그때는 런타임 비교를 건너뛴다
            boolean runtimeSame = t == null || t.get("runtimeSha") == null || t.get("runtimeSha").equals(cur.runtimeSha());
            if (t != null && cur.cobolSha().equals(t.get("cobolSha")) && cur.javaSha() != null && cur.javaSha().equals(t.get("javaSha"))
                    && runtimeSame) {
                continue;
            }
            boolean cobolChanged = t == null || !cur.cobolSha().equals(t.get("cobolSha"));
            boolean javaChanged = !cobolChanged && (cur.javaSha() == null || !cur.javaSha().equals(t.get("javaSha")));
            String what = cobolChanged ? "원본 COBOL" : javaChanged ? "변환 Java" : "c2j 런타임";
            String key = cobolChanged ? "cobolSha" : javaChanged ? "javaSha" : "runtimeSha";
            String why = what + " 해시가 바뀌어 " + label((String) a.get("state")) + " 상태의 승인을 무효로 했습니다.";
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("reason", why);
            d.put("beforeState", a.get("state"));
            d.put("before", t == null ? null : t.get(key));
            d.put("after", cobolChanged ? cur.cobolSha() : javaChanged ? cur.javaSha() : cur.runtimeSha());
            gov.audit.append("system", "system", "127.0.0.1", "APPROVAL_INVALIDATED", id, "ok", d);
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("at", gov.audit.now());
            h.put("actor", "system");
            h.put("action", "invalidate");
            h.put("comment", why);
            h.put("target", cur.map());
            h.put("from", t);
            history(a).add(h);
            a.put("state", "invalid");
            a.put("target", cur.map());
            save(id, a);
        }
    }

    /** 진행 중·확정 승인을 사유와 함께 무효로 돌린다 (비교 예외 규칙 폐기 등). 해당 승인이 없으면 아무것도 하지 않는다. */
    @SuppressWarnings("unchecked")
    synchronized void invalidate(String id, String why) throws IOException {
        Map<String, Object> a = load(id);
        if (!LIVE.contains(a.get("state"))) {
            return;
        }
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("reason", why);
        d.put("beforeState", a.get("state"));
        gov.audit.append("system", "system", "127.0.0.1", "APPROVAL_INVALIDATED", id, "ok", d);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("at", gov.audit.now());
        h.put("actor", "system");
        h.put("action", "invalidate");
        h.put("comment", why);
        h.put("target", a.get("target"));
        h.put("from", a.get("target"));
        history(a).add(h);
        a.put("state", "invalid");
        save(id, a);
    }

    static String label(String state) {
        return switch (state) {
            case "requested" -> "검토 대기";
            case "reviewed" -> "승인 대기";
            case "approved" -> "확정";
            case "rejected" -> "반려";
            case "invalid" -> "무효";
            case "blocked" -> "대상 아님";
            default -> "요청 전";
        };
    }

    /** 이 프로그램의 검증 실행과, 각 실행이 지금 변환본으로 돌았는지. */
    List<Map<String, Object>> runs(String id, Target t) throws IOException {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : ws.runsOf(id)) {
            String prog = (String) r.get("program");
            String ds = (String) r.get("dataset");
            Map<String, Object> x = new LinkedHashMap<>(r);
            Map<String, Object> det = ws.run(prog, ds);
            x.put("artifactDetails", det.get("artifactDetails"));
            x.put("coveredByRules", det.get("coveredByRules"));
            x.put("missing", det.get("missing"));
            String js = ws.runJavaSha(prog, ds, id);
            x.put("javaSha", js);
            Object ev = r.get("evidence");
            // 증거 스냅샷이 원본·데이터·런타임 변경(stale)이나 기록 변조(tampered)를 말하면 지금 판정으로 쓰지 않는다
            boolean evidenceOk = !"stale".equals(ev) && !"tampered".equals(ev);
            x.put("current", t.javaSha() != null && t.javaSha().equals(js) && evidenceOk);
            x.put("staleEvidence", !evidenceOk);
            out.add(x);
        }
        return out;
    }

    static List<Map<String, Object>> conditions(Target t, List<Map<String, Object>> runs) {
        List<Map<String, Object>> cur = runs.stream().filter(r -> Boolean.TRUE.equals(r.get("current"))).toList();
        long strict = cur.stream().filter(r -> Boolean.TRUE.equals(r.get("allSame"))).count();
        // 의도한 차이(문서화된 규칙, Compare 가 판정)와 승인된 비교 예외 규칙으로 모든 차이가 설명되는 실행도 통과로 센다 (엄격 판정과 따로 표시)
        long intended = cur.stream().filter(r -> !Boolean.TRUE.equals(r.get("allSame")) && "INTENDED".equals(r.get("verdict"))).count();
        long viaRules = cur.stream().filter(r -> !Boolean.TRUE.equals(r.get("allSame")) && !"INTENDED".equals(r.get("verdict"))
                && Boolean.TRUE.equals(r.get("coveredByRules"))).count();
        long same = strict + intended + viaRules;
        return List.of(
                cond(t.javaSha() != null, "변환을 막는 구문 없음", t.javaSha() != null ? "변환 Java 생성됨" : "변환 Java 없음"),
                cond(!cur.isEmpty(), "현재 변환본으로 검증 실행 1건 이상", cur.size() + "건" + excluded(runs, cur.size())),
                cond(!cur.isEmpty() && same == cur.size(), "모든 실행의 산출물이 원본과 같음",
                        strict + "/" + cur.size() + "건 같음" + (intended > 0 ? ", 의도한 차이 " + intended + "건" + intendedRules(cur) : "")
                                + (viaRules > 0 ? ", 승인된 비교 예외로 통과 " + viaRules + "건" : "")));
    }

    /** 의도한 차이 실행들이 기대는 규칙 ID (예: " (규칙 ID-01)"). */
    @SuppressWarnings("unchecked")
    private static String intendedRules(List<Map<String, Object>> cur) {
        java.util.TreeSet<String> ids = new java.util.TreeSet<>();
        for (Map<String, Object> r : cur) {
            if ("INTENDED".equals(r.get("verdict")) && r.get("artifactDetails") instanceof List<?> arts) {
                for (Object a : arts) {
                    if (a instanceof Map<?, ?> m && m.get("intended") instanceof Map<?, ?> i && i.get("rule") != null) {
                        ids.add(String.valueOf(i.get("rule")));
                    }
                }
            }
        }
        return ids.isEmpty() ? "" : " (규칙 " + String.join(", ", ids) + ")";
    }

    private static String excluded(List<Map<String, Object>> runs, int current) {
        if (runs.size() <= current) {
            return "";
        }
        long stale = runs.stream().filter(r -> Boolean.TRUE.equals(r.get("staleEvidence"))).count();
        long old = runs.size() - current - stale;
        List<String> parts = new ArrayList<>();
        if (old > 0) {
            parts.add("이전 변환본 실행 " + old + "건");
        }
        if (stale > 0) {
            parts.add("다시 확인 필요 " + stale + "건");
        }
        return " (" + String.join(", ", parts) + " 제외)";
    }

    private static Map<String, Object> cond(boolean ok, String label, String sub) {
        return Map.of("ok", ok, "label", label, "sub", sub);
    }

    static String lastActor(Map<String, Object> a, String action) {
        List<Map<String, Object>> h = history(a);
        for (int i = h.size() - 1; i >= 0; i--) {
            if (action.equals(h.get(i).get("action"))) {
                return (String) h.get(i).get("actor");
            }
            if ("request".equals(h.get(i).get("action"))) {
                break; // 이번 요청 회차까지만
            }
        }
        return null;
    }

    /** 지금 사용자가 할 수 있는 처리와, 못 하면 그 이유. */
    static Map<String, Object> can(User u, String state, Map<String, Object> a, boolean condsOk) {
        List<String> actions = new ArrayList<>();
        String why = "";
        String requester = lastActor(a, "request");
        String reviewer = lastActor(a, "review");
        if (state.equals("blocked")) {
            why = "변환을 막는 구문이 남아 있어 승인 대상이 아닙니다.";
        } else if (u.role == Role.sec) {
            why = "보안관리자는 승인 절차에 참여하지 않습니다.";
        } else if (List.of("none", "rejected", "invalid").contains(state)) {
            if (u.role != Role.dev) {
                why = "전환 개발자가 승인을 요청하면 검토할 수 있습니다.";
            } else if (!condsOk) {
                why = "승인 요청 조건을 아직 채우지 못했습니다.";
            } else {
                actions.add("request");
            }
        } else if (state.equals("requested")) {
            if (u.role != Role.qa) {
                why = "검토자의 검토를 기다리고 있습니다.";
            } else if (u.id.equals(requester)) {
                why = "직접 요청한 건은 검토할 수 없습니다.";
            } else {
                actions.addAll(List.of("review", "reject"));
            }
        } else if (state.equals("reviewed")) {
            if (u.role != Role.approver) {
                why = "승인자의 이관 승인을 기다리고 있습니다.";
            } else if (u.id.equals(requester) || u.id.equals(reviewer)) {
                why = "직접 요청하거나 검토한 건은 승인할 수 없습니다.";
            } else {
                actions.addAll(List.of("approve", "reject"));
            }
        } else if (state.equals("approved")) {
            why = "이관 승인이 끝난 버전입니다.";
        }
        return Map.of("actions", actions, "why", why);
    }

    private String state(Map<String, Object> a, Target t) {
        return t.javaSha() == null ? "blocked" : (String) a.get("state");
    }

    /** 목록: 프로그램마다 상태, 마지막 처리, 다음 처리 담당, 내 차례 여부. */
    synchronized Map<String, Object> list(Session s) throws IOException {
        sync();
        User u = gov.user(s.userId);
        List<Map<String, Object>> items = new ArrayList<>();
        long mine = 0;
        for (String id : programIds()) {
            Map<String, Object> a = load(id);
            Target t = current(id);
            String st = state(a, t);
            boolean condsOk = st.equals("blocked") || conditions(t, runs(id, t)).stream().allMatch(c -> Boolean.TRUE.equals(c.get("ok")));
            Map<String, Object> can = can(u, st, a, condsOk);
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("id", id);
            x.put("file", t.cobolFile());
            x.put("javaFile", t.javaFile());
            x.put("javaSha", t.javaSha());
            x.put("state", st);
            x.put("stateLabel", label(st));
            x.put("requester", lastActor(a, "request"));
            x.put("requesterName", lastActor(a, "request") == null ? null : gov.nameOf(lastActor(a, "request")));
            List<Map<String, Object>> h = history(a);
            if (!h.isEmpty()) {
                Map<String, Object> last = new LinkedHashMap<>(h.get(h.size() - 1));
                last.put("actorName", gov.nameOf((String) last.get("actor")));
                Governance.User lu = gov.user((String) last.get("actor"));
                last.put("actorRole", lu == null ? "system" : lu.role.name());
                x.put("last", last);
            }
            x.put("next", switch (st) {
                case "none", "rejected", "invalid" -> "전환 개발자";
                case "requested" -> "검토자";
                case "reviewed" -> "승인자";
                default -> "—";
            });
            boolean turn = !((List<?>) can.get("actions")).isEmpty();
            x.put("myTurn", turn);
            mine += turn ? 1 : 0;
            items.add(x);
        }
        return Map.of("items", items, "myTurn", mine);
    }

    /** 높음 등급 위험 규칙 건수 (분석하지 못한 프로그램은 0). */
    int riskHigh(String id) {
        Map<String, Object> r = ws.risk(id);
        return r == null ? 0 : ((Number) r.get("high")).intValue();
    }

    synchronized Map<String, Object> detail(Session s, String id) throws IOException {
        sync();
        Target t = current(id);
        Map<String, Object> a = load(id);
        String st = state(a, t);
        List<Map<String, Object>> runs = runs(id, t);
        List<Map<String, Object>> conds = conditions(t, runs);
        boolean ok = conds.stream().allMatch(c -> Boolean.TRUE.equals(c.get("ok")));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("state", st);
        out.put("stateLabel", label(st));
        out.put("current", t.map());
        out.put("requestTarget", a.get("target"));
        out.put("conditions", conds);
        out.put("runs", runs);
        out.put("risk", ws.risk(id));
        List<Map<String, Object>> h = new ArrayList<>();
        for (Map<String, Object> e : history(a)) {
            Map<String, Object> x = new LinkedHashMap<>(e);
            x.put("actorName", gov.nameOf((String) e.get("actor")));
            User au = gov.user((String) e.get("actor"));
            x.put("actorRole", au == null ? "system" : au.role.name());
            h.add(x);
        }
        out.put("history", h);
        out.put("can", can(gov.user(s.userId), st, a, ok));
        out.put("converter", "c2j 0.1");
        out.put("runtime", "c2j-rt 0.1");
        out.put("baseline", "GnuCOBOL 3.1.2 -fsign=EBCDIC");
        return out;
    }

    /** 요청·검토·승인·반려. 순서: 권한·조건 확인 → 본인 확인 → 감사 기록 → 상태 파일. */
    synchronized Map<String, Object> act(Session s, String id, String action, Map<String, Object> req) throws IOException {
        if (!NEXT.containsKey(action)) {
            throw new Denied(404, "없는 처리입니다: " + action);
        }
        sync();
        User u = gov.user(s.userId);
        Target t = current(id);
        Map<String, Object> a = load(id);
        String st = state(a, t);
        List<Map<String, Object>> runs = runs(id, t);
        boolean ok = conditions(t, runs).stream().allMatch(c -> Boolean.TRUE.equals(c.get("ok")));
        Map<String, Object> can = can(u, st, a, ok);
        if (!((List<?>) can.get("actions")).contains(action)) {
            String why = (String) can.get("why");
            if (why.isEmpty() || List.of("approved").contains(st)) {
                throw new Denied(409, "이미 처리된 건입니다. 화면을 새로 고쳐 주세요.");
            }
            if (why.startsWith("승인 요청 조건")) {
                throw new Denied(409, why);
            }
            throw gov.deny(s, id, why);
        }
        String comment = Governance.str(req, "comment");
        if (action.equals("reject") && comment.length() < 10) {
            throw new Denied(400, "반려 사유를 10자 이상 적어 주세요.");
        }
        if (comment.isEmpty()) {
            throw new Denied(400, "의견을 적어 주세요.");
        }
        // 높음 위험 규칙이 있으면 "하나씩 확인했다"는 네 번째 확인 항목까지 받아야 한다
        int needChecks = 3 + (riskHigh(id) > 0 ? 1 : 0);
        if (action.equals("review") && !(req.get("checks") instanceof List<?> c && c.size() >= needChecks && c.stream().allMatch(Boolean.TRUE::equals))) {
            throw new Denied(400, "검토 확인 항목을 모두 확인해야 검토를 마칠 수 있습니다.");
        }
        gov.reauth(s, Governance.str(req, "password"), id);
        long curRuns = runs.stream().filter(r -> Boolean.TRUE.equals(r.get("current"))).count();
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("javaSha", t.javaSha());
        d.put("cobolSha", t.cobolSha());
        if (action.equals("request")) {
            d.put("runs", curRuns);
        }
        if (action.equals("review")) {
            d.put("riskHigh", riskHigh(id));
        }
        if (action.equals("reject")) {
            d.put("reason", comment);
        }
        gov.record(s, EVENT.get(action), id, d);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("at", gov.audit.now());
        h.put("actor", u.id);
        h.put("action", action);
        h.put("comment", comment);
        h.put("target", t.map());
        if (action.equals("request")) {
            h.put("runs", curRuns);
        }
        history(a).add(h);
        a.put("state", NEXT.get(action));
        a.put("target", t.map());
        save(id, a);
        return detail(s, id);
    }
}
