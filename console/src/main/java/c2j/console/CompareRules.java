package c2j.console;

import c2j.console.Governance.Denied;
import c2j.console.Governance.Role;
import c2j.console.Governance.Session;
import c2j.harness.FieldDiff;
import c2j.harness.RecordDiff;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 비교 예외 규칙과 마스킹 규칙.
 * <p>
 * 기본 판정은 언제나 바이트 비교다. 예외 규칙(무시·허용 오차·뒤 공백·패턴)은 "왜 이 차이를 받아들이는가"를 적어
 * 전환 개발자·검토자가 제안하고, 제안자가 아닌 승인자가 비밀번호를 다시 확인한 뒤 승인해야 적용된다.
 * 마스킹 규칙은 검증 결과 화면(차이 요약·레코드)에서 필드 값을 가리며 보안관리자가 승인한다.
 * 모든 처리는 감사 기록에 남는다. 승인된 예외 규칙을 폐기하면 그 프로그램의 진행 중·확정 승인을 무효로 돌린다.
 */
final class CompareRules {
    static final Set<String> TYPES = Set.of("ignore", "tolerance", "trim", "pattern", "mask");
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,40}");
    private static final Pattern FILE = Pattern.compile("[A-Za-z0-9_.-]{1,60}");

    private final Governance gov;
    private final Path file;
    private Approvals approvals;

    CompareRules(Governance gov) {
        this.gov = gov;
        this.file = gov.dir.resolve("compare-rules.json");
    }

    void withApprovals(Approvals a) {
        this.approvals = a;
    }

    @SuppressWarnings("unchecked")
    synchronized List<Map<String, Object>> all() {
        if (!Files.isRegularFile(file)) {
            return new ArrayList<>();
        }
        try {
            Object o = Json.parse(Files.readString(file, StandardCharsets.UTF_8));
            return o instanceof List<?> l ? new ArrayList<>((List<Map<String, Object>>) l) : new ArrayList<>();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void save(List<Map<String, Object>> rules) {
        gov.writeAtomic(file, Json.write(rules));
    }

    /** 이 프로그램에 적용되는 승인된 규칙. */
    List<Map<String, Object>> approved(String program) {
        return all().stream().filter(r -> "approved".equals(r.get("state")) && program.equals(r.get("program"))).toList();
    }

    // ---------------------------------------------------------------- 적용

    /** 승인된 예외 규칙으로 다른 필드를 받아들일 수 있는지. 마스킹 규칙은 판정에 쓰지 않는다. */
    static RecordDiff.Allow allow(List<Map<String, Object>> rules) {
        if (rules.isEmpty()) {
            return RecordDiff.Allow.NONE;
        }
        return (file, c, a, b) -> {
            for (Map<String, Object> r : rules) {
                if (matches(r, file, c.field()) && accepts(r, c)) {
                    return (String) r.get("id");
                }
            }
            return null;
        };
    }

    static boolean matches(Map<String, Object> r, String file, String field) {
        String f = (String) r.get("field");
        return file.equals(r.get("file")) && ("*".equals(f) || field.equals(f));
    }

    static boolean accepts(Map<String, Object> r, FieldDiff.Change c) {
        String v = r.get("value") instanceof String s ? s : "";
        return switch ((String) r.get("type")) {
            case "ignore" -> true;
            case "tolerance" -> {
                BigDecimal d = c.delta();
                try {
                    yield d != null && d.abs().compareTo(new BigDecimal(v)) <= 0;
                } catch (NumberFormatException e) {
                    yield false;
                }
            }
            case "trim" -> c.cobol().stripTrailing().equals(c.java().stripTrailing());
            case "pattern" -> {
                try {
                    Pattern p = Pattern.compile(v);
                    yield p.matcher(c.cobol()).find() && p.matcher(c.java()).find();
                } catch (PatternSyntaxException e) {
                    yield false;
                }
            }
            default -> false;
        };
    }

    /** 이 산출물에서 가릴 필드 이름 ("*" 이면 전체). */
    static Set<String> masked(List<Map<String, Object>> rules, String file) {
        Set<String> out = new java.util.LinkedHashSet<>();
        for (Map<String, Object> r : rules) {
            if ("mask".equals(r.get("type")) && file.equals(r.get("file"))) {
                out.add((String) r.get("field"));
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- 처리 (제안·승인·반려·폐기)

    Map<String, Object> list(Session s) {
        Role role = gov.user(s.userId).role;
        List<Map<String, Object>> rules = all();
        List<Map<String, Object>> view = new ArrayList<>();
        for (int i = rules.size() - 1; i >= 0; i--) {
            Map<String, Object> r = new LinkedHashMap<>(rules.get(i));
            r.put("proposedByName", gov.nameOf((String) r.get("proposedBy")));
            if (r.get("decidedBy") != null) {
                r.put("decidedByName", gov.nameOf((String) r.get("decidedBy")));
            }
            r.put("actions", actions(s, role, r));
            view.add(r);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rules", view);
        out.put("canPropose", role == Role.dev || role == Role.qa);
        return out;
    }

    private static List<String> actions(Session s, Role role, Map<String, Object> r) {
        List<String> a = new ArrayList<>();
        String st = (String) r.get("state");
        boolean mask = "mask".equals(r.get("type"));
        boolean decider = mask ? role == Role.sec : role == Role.approver || role == Role.sec;
        if ("proposed".equals(st) && decider && !s.userId.equals(r.get("proposedBy"))) {
            a.add("approve");
            a.add("reject");
        }
        if ("approved".equals(st) && decider) {
            a.add("retire");
        }
        return a;
    }

    synchronized Map<String, Object> propose(Session s, Map<String, Object> req) {
        Role role = gov.user(s.userId).role;
        if (role != Role.dev && role != Role.qa) {
            throw gov.deny(s, "비교 규칙", "역할 권한 없음");
        }
        String program = Governance.str(req, "program");
        String fileName = Governance.str(req, "file");
        String field = Governance.str(req, "field");
        String type = Governance.str(req, "type");
        String value = Governance.str(req, "value");
        String reason = Governance.str(req, "reason");
        if (!ID.matcher(program).matches()) {
            throw new Denied(400, "프로그램 이름이 올바르지 않습니다.");
        }
        if (!FILE.matcher(fileName).matches()) {
            throw new Denied(400, "산출물 파일 이름이 올바르지 않습니다.");
        }
        if (field.isEmpty() || field.length() > 80) {
            throw new Denied(400, "필드를 고르세요.");
        }
        if (!TYPES.contains(type)) {
            throw new Denied(400, "규칙 종류가 올바르지 않습니다.");
        }
        if (type.equals("tolerance")) {
            try {
                if (new BigDecimal(value).signum() <= 0) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException e) {
                throw new Denied(400, "허용 오차는 0보다 큰 숫자로 적어 주세요. 예) 0.01");
            }
        }
        if (type.equals("pattern")) {
            try {
                Pattern.compile(value);
            } catch (PatternSyntaxException e) {
                throw new Denied(400, "패턴을 읽을 수 없습니다: " + e.getDescription());
            }
            if (value.isEmpty()) {
                throw new Denied(400, "패턴을 적어 주세요.");
            }
        }
        if (!type.equals("tolerance") && !type.equals("pattern")) {
            value = "";
        }
        if (reason.length() < 10) {
            throw new Denied(400, "이 차이를 받아들이는 이유를 10자 이상 적어 주세요.");
        }
        List<Map<String, Object>> rules = all();
        for (Map<String, Object> r : rules) {
            if (List.of("proposed", "approved").contains(r.get("state")) && program.equals(r.get("program")) && fileName.equals(r.get("file"))
                    && field.equals(r.get("field")) && type.equals(r.get("type"))) {
                throw new Denied(409, "같은 필드에 같은 종류의 규칙이 이미 " + ("approved".equals(r.get("state")) ? "적용 중" : "승인 대기") + "입니다: " + r.get("id"));
            }
        }
        String id = String.format("R-%04d", rules.size() + 1);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", id);
        r.put("program", program);
        r.put("file", fileName);
        r.put("field", field);
        r.put("type", type);
        r.put("value", value);
        r.put("reason", reason);
        r.put("state", "proposed");
        r.put("proposedBy", s.userId);
        r.put("proposedAt", gov.audit.now());
        List<Map<String, Object>> h = new ArrayList<>();
        h.add(step(s, "propose", reason));
        r.put("history", h);
        rules.add(r);
        save(rules);
        gov.record(s, "COMPARE_RULE_PROPOSED", program + "/" + id, detail(r));
        return list(s);
    }

    @SuppressWarnings("unchecked")
    synchronized Map<String, Object> act(Session s, String id, String action, Map<String, Object> req) throws IOException {
        if (!List.of("approve", "reject", "retire").contains(action)) {
            throw new Denied(404, "없는 처리입니다: " + action);
        }
        List<Map<String, Object>> rules = all();
        Map<String, Object> r = rules.stream().filter(x -> id.equals(x.get("id"))).findFirst()
                .orElseThrow(() -> new Workspace.NotFound("규칙이 없습니다: " + id));
        Role role = gov.user(s.userId).role;
        if (!actions(s, role, r).contains(action)) {
            if (s.userId.equals(r.get("proposedBy")) && "proposed".equals(r.get("state"))) {
                throw gov.deny(s, r.get("program") + "/" + id, "직무 분리: 제안자는 자기 규칙을 승인·반려할 수 없음");
            }
            if (!List.of("proposed", "approved").contains(r.get("state"))) {
                throw new Denied(409, "이미 처리된 규칙입니다. 화면을 새로 고쳐 주세요.");
            }
            throw gov.deny(s, r.get("program") + "/" + id, "역할 권한 없음");
        }
        String comment = Governance.str(req, "comment");
        if (!action.equals("approve") && comment.length() < 10) {
            throw new Denied(400, (action.equals("reject") ? "반려" : "폐기") + " 사유를 10자 이상 적어 주세요.");
        }
        gov.reauth(s, Governance.str(req, "password"), r.get("program") + "/" + id);
        r.put("state", switch (action) {
            case "approve" -> "approved";
            case "reject" -> "rejected";
            default -> "retired";
        });
        r.put("decidedBy", s.userId);
        r.put("decidedAt", gov.audit.now());
        ((List<Map<String, Object>>) r.get("history")).add(step(s, action, comment));
        save(rules);
        Map<String, Object> d = detail(r);
        if (!comment.isEmpty()) {
            d.put("comment", comment);
        }
        gov.record(s, switch (action) {
            case "approve" -> "COMPARE_RULE_APPROVED";
            case "reject" -> "COMPARE_RULE_REJECTED";
            default -> "COMPARE_RULE_RETIRED";
        }, r.get("program") + "/" + id, d);
        if (action.equals("retire") && !"mask".equals(r.get("type")) && approvals != null) {
            approvals.invalidate((String) r.get("program"), "비교 예외 규칙 " + id + "을 폐기해 이 프로그램의 승인을 무효로 했습니다. 다시 검토·승인을 받아야 합니다.");
        }
        return list(s);
    }

    private Map<String, Object> step(Session s, String action, String comment) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("at", gov.audit.now());
        h.put("actor", s.userId);
        h.put("action", action);
        h.put("comment", comment);
        return h;
    }

    private static Map<String, Object> detail(Map<String, Object> r) {
        Map<String, Object> d = new LinkedHashMap<>();
        for (String k : List.of("file", "field", "type", "value", "reason")) {
            d.put(k, r.get(k));
        }
        return d;
    }
}
