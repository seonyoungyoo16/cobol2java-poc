package c2j.conv;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 정적 위험 규칙: 변환은 되지만 원본과 결과가 갈라지기 쉬운 구문을 찾는다. 인벤토리 위험 점수와 승인 검토 확인 항목에 쓴다.
 * 규칙 목록은 docs/spec/risk-rules.md. 점수 = 규칙마다 min(건수, 5) × 가중치(높음 10, 보통 4, 낮음 1).
 */
public final class RiskRules {
    public enum Severity { high, medium, low }

    public record Rule(String id, Severity severity, String title, String why) {
    }

    public record Finding(String rule, Severity severity, String file, int line, String message) {
    }

    public static final List<Rule> RULES = List.of(
            new Rule("CF-01", Severity.medium, "GO TO 흐름 이동", "구조화되지 않은 이동은 변환본에서 문단 번호 실행으로 바뀌어 흐름을 따라가기 어렵습니다."),
            new Rule("CF-02", Severity.high, "GO TO DEPENDING ON", "값 범위를 벗어나면 다음 문장으로 넘어가는 규칙을 양쪽이 같게 처리하는지 확인해야 합니다."),
            new Rule("CF-03", Severity.medium, "PERFORM THRU 범위", "범위 안 문단 순서·GO TO 탈출에 따라 실행 범위가 달라집니다."),
            new Rule("CF-04", Severity.low, "NEXT SENTENCE", "마침표까지 건너뛰는 동작이 END-IF 와 섞이면 의도와 다르게 읽힙니다."),
            new Rule("CF-05", Severity.low, "참조되지 않는 문단", "PERFORM·GO TO 가 가리키지 않는 문단은 순차 진행으로만 실행되거나 실행되지 않습니다."),
            new Rule("DM-01", Severity.medium, "문자 MOVE 잘림", "보내는 항목이 받는 항목보다 길어 뒤쪽이 잘립니다."),
            new Rule("DM-02", Severity.high, "숫자 MOVE 정수부 잘림", "받는 항목의 정수 자릿수가 작아 앞자리가 버려집니다."),
            new Rule("DM-03", Severity.medium, "숫자 MOVE 소수부 버림", "받는 항목의 소수 자릿수가 작아 끝자리가 버려집니다 (반올림 아님)."),
            new Rule("DM-04", Severity.medium, "문자 → 숫자 MOVE", "숫자가 아닌 바이트가 숫자 항목에 들어가면 컴파일러마다 해석이 다릅니다."),
            new Rule("DM-05", Severity.medium, "부호 버림", "부호 있는 값을 부호 없는 항목에 넣으면 음수가 양수로 바뀝니다."),
            new Rule("DM-06", Severity.low, "그룹 MOVE", "그룹 MOVE 는 바이트 복사라 안의 숫자 항목 형식을 바꾸지 않습니다."),
            new Rule("DM-07", Severity.low, "편집 PIC 로 MOVE", "Z·부동 기호·BLANK WHEN ZERO 편집 결과가 같은지 확인해야 합니다."),
            new Rule("DM-08", Severity.medium, "숫자 항목 참조 수정", "숫자 항목을 바이트 단위로 잘라 읽으면 부호 바이트·팩 형식이 그대로 드러납니다."),
            new Rule("AR-01", Severity.medium, "나눗셈에 SIZE ERROR 없음", "0으로 나누면 원본은 결과를 바꾸지 않고 넘어가거나 비정상 종료합니다."),
            new Rule("AR-02", Severity.low, "나눗셈 결과 버림", "ROUNDED 가 없으면 소수부가 잘립니다. 중간 결과 자릿수 차이가 끝자리에 드러납니다."),
            new Rule("AR-03", Severity.medium, "산술 자릿수 넘침 가능", "결과 항목이 피연산자보다 작고 ON SIZE ERROR 가 없어 앞자리가 버려질 수 있습니다."),
            new Rule("AR-04", Severity.medium, "2진(COMP) 숫자 항목", "TRUNC·BINSIZE 컴파일 옵션에 따라 담기는 값이 달라집니다."),
            new Rule("AR-05", Severity.high, "부동소수(COMP-1·COMP-2)", "IBM 16진 부동소수와 IEEE 754 의 정밀도가 다릅니다."),
            new Rule("DL-01", Severity.medium, "REDEFINES", "같은 바이트를 다른 형식으로 읽습니다. 형식이 섞이면 값 해석이 갈라집니다."),
            new Rule("DL-02", Severity.medium, "OCCURS DEPENDING ON", "가변 길이 표의 길이·위치 계산이 실행 중 값에 따라 바뀝니다."),
            new Rule("DL-03", Severity.low, "VALUE 없는 작업 영역 숫자", "초기값이 INIT 컴파일 옵션(공백·LOW-VALUE·0)에 따라 달라집니다."),
            new Rule("FL-01", Severity.medium, "FILE STATUS 없음", "파일 오류를 프로그램이 점검하지 않아 실패가 다음 처리로 번집니다."),
            new Rule("FL-02", Severity.high, "READ 결과를 점검하지 않음", "AT END·INVALID KEY 도 FILE STATUS 도 없어 파일 끝·키 없음을 처리하지 않습니다."),
            new Rule("EN-01", Severity.medium, "실행 시각 사용", "CURRENT-DATE·WHEN-COMPILED 결과는 실행할 때마다 다릅니다. 비교 때 시각을 고정해야 합니다."),
            new Rule("EN-02", Severity.medium, "동적 CALL", "부를 프로그램 이름이 실행 중 값으로 정해져 의존성을 정적으로 알 수 없습니다."),
            new Rule("EN-03", Severity.high, "EXEC SQL·CICS", "DB·온라인 처리는 바이트 비교 범위 밖이라 별도 검증이 필요합니다."));

    static final Map<String, Rule> BY_ID = new LinkedHashMap<>();

    static {
        for (Rule r : RULES) {
            BY_ID.put(r.id(), r);
        }
    }

    private final CobolProgramModel m;
    private final List<Finding> out = new ArrayList<>();
    private final Set<String> referenced = new HashSet<>();
    private Ast.Stmt current;

    private RiskRules(CobolProgramModel m) {
        this.m = m;
    }

    public static List<Finding> check(CobolProgramModel m) {
        RiskRules r = new RiskRules(m);
        r.run();
        return r.out;
    }

    /** 위험 점수와 등급 요약 (인벤토리·승인 화면용). */
    public static Map<String, Object> summary(List<Finding> fs) {
        Map<String, Integer> perRule = new LinkedHashMap<>();
        int high = 0;
        int medium = 0;
        int low = 0;
        for (Finding f : fs) {
            perRule.merge(f.rule(), 1, Integer::sum);
            switch (f.severity()) {
                case high -> high++;
                case medium -> medium++;
                case low -> low++;
            }
        }
        int score = 0;
        for (Map.Entry<String, Integer> e : perRule.entrySet()) {
            score += Math.min(e.getValue(), 5) * weight(BY_ID.get(e.getKey()).severity());
        }
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("score", score);
        s.put("grade", score >= 40 ? "high" : score >= 15 ? "medium" : "low");
        s.put("high", high);
        s.put("medium", medium);
        s.put("low", low);
        s.put("rules", perRule.size());
        return s;
    }

    static int weight(Severity s) {
        return switch (s) {
            case high -> 10;
            case medium -> 4;
            case low -> 1;
        };
    }

    private void add(String rule, Token at, String message) {
        Token t = at != null ? at : current != null ? current.at() : null;
        out.add(new Finding(rule, BY_ID.get(rule).severity(), t == null ? m.sourceFile : t.file(), t == null ? 0 : t.line(), message));
    }

    private void run() {
        if (m.hasExecSql || m.hasExecCics) {
            add("EN-03", null, m.hasExecSql && m.hasExecCics ? "EXEC SQL 과 EXEC CICS 가 있습니다" : m.hasExecSql ? "EXEC SQL 이 있습니다" : "EXEC CICS 가 있습니다");
        }
        for (DataItem r : m.roots) {
            data(r);
        }
        for (CobolProgramModel.FileDef f : m.files.values()) {
            if (f.status == null) {
                add("FL-01", f.at, "파일 " + f.name + " 에 FILE STATUS 가 없습니다");
            }
        }
        walk(m.mainBody);
        for (Ast.Paragraph p : m.paragraphs) {
            walk(p.body());
        }
        // 첫 문단은 PROCEDURE DIVISION 에서 바로 이어 들어가므로 참조가 없어도 정상
        boolean first = m.mainBody.isEmpty();
        for (Ast.Paragraph p : m.paragraphs) {
            if (first) {
                first = false;
                continue;
            }
            if (!referenced.contains(p.name().toUpperCase(Locale.ROOT))
                    && (p.section() == null || !referenced.contains(p.section().toUpperCase(Locale.ROOT)))) {
                add("CF-05", p.at(), "문단 " + p.name() + " 을 가리키는 PERFORM·GO TO 가 없습니다");
            }
        }
        out.sort((a, b) -> a.file().equals(b.file()) ? Integer.compare(a.line(), b.line()) : a.file().compareTo(b.file()));
    }

    private void data(DataItem d) {
        if (d.isCondition() || d.special) {
            return;
        }
        if (d.redefines != null) {
            add("DL-01", d.at, d.displayName() + " REDEFINES " + d.redefines.displayName());
        }
        if (d.occursDepending) {
            add("DL-02", d.at, d.displayName() + " OCCURS DEPENDING ON");
        }
        if (d.isElementary()) {
            if (d.usage == DataItem.Usage.BINARY && d.pic != null) {
                add("AR-04", d.at, d.displayName() + " PIC " + d.pic.text() + " COMP");
            }
            if (d.usage == DataItem.Usage.FLOAT) {
                add("AR-05", d.at, d.displayName() + " 부동소수");
            }
            if (d.section == DataItem.Section.WORKING && d.value == null && d.isNumeric() && d.redefines == null && !hasValueAbove(d)) {
                add("DL-03", d.at, d.displayName() + " 에 VALUE 가 없습니다");
            }
        }
        for (DataItem c : d.children) {
            data(c);
        }
    }

    private static boolean hasValueAbove(DataItem d) {
        for (DataItem p = d.parent; p != null; p = p.parent) {
            if (p.value != null || p.redefines != null) {
                return true;
            }
        }
        return false;
    }

    private void walk(List<Ast.Stmt> list) {
        if (list == null) {
            return;
        }
        for (Ast.Stmt s : list) {
            Ast.Stmt saved = current;
            current = s;
            stmt(s);
            deep(s);
            current = saved;
        }
    }

    private void stmt(Ast.Stmt s) {
        switch (s) {
            case Ast.GoTo g -> {
                referenced.addAll(g.targets().stream().map(t -> t.toUpperCase(Locale.ROOT)).toList());
                add(g.depending() != null ? "CF-02" : "CF-01", s.at(), "GO TO " + String.join(", ", g.targets()));
            }
            case Ast.Perform p -> {
                if (p.procFrom() != null) {
                    referenced.add(p.procFrom().toUpperCase(Locale.ROOT));
                }
                if (p.procThru() != null) {
                    referenced.add(p.procThru().toUpperCase(Locale.ROOT));
                    add("CF-03", s.at(), "PERFORM " + p.procFrom() + " THRU " + p.procThru());
                    markRange(p.procFrom(), p.procThru());
                }
            }
            case Ast.NextSentence n -> add("CF-04", s.at(), "NEXT SENTENCE");
            case Ast.Move mv -> {
                for (Ast.Ref t : mv.targets()) {
                    move(mv.source(), t);
                }
            }
            case Ast.Compute c -> {
                boolean div = hasDivide(c.value());
                if (div && c.size() == null) {
                    add("AR-01", s.at(), "COMPUTE 에 나눗셈이 있고 ON SIZE ERROR 가 없습니다");
                }
                int srcInt = maxInt(c.value());
                for (Ast.Target t : c.targets()) {
                    if (div && !t.rounded() && scaleOf(t.ref()) >= 0) {
                        add("AR-02", s.at(), "COMPUTE " + name(t.ref()) + " 에 ROUNDED 가 없습니다");
                    }
                    overflow(t.ref(), srcInt, c.size());
                    signLoss(t.ref(), c.value());
                }
            }
            case Ast.Arith a -> arith(a);
            case Ast.Read r -> {
                boolean handled = !nz(r.atEnd()).isEmpty() || !nz(r.notAtEnd()).isEmpty() || !nz(r.invalid()).isEmpty() || !nz(r.notInvalid()).isEmpty();
                CobolProgramModel.FileDef fd = m.files.get(r.file());
                if (!handled && (fd == null || fd.status == null)) {
                    add("FL-02", s.at(), "READ " + r.file() + " (FILE STATUS 도 없음)");
                }
            }
            case Ast.Call c -> {
                if (!(c.program() instanceof Ast.StrLit)) {
                    add("EN-02", s.at(), "CALL 대상이 변수입니다");
                }
            }
            default -> {
            }
        }
    }

    /** PERFORM a THRU b 범위 안 문단은 순차 진행으로 실행되므로 참조된 것으로 본다. */
    private void markRange(String from, String thru) {
        boolean in = false;
        for (Ast.Paragraph p : m.paragraphs) {
            if (p.name().equalsIgnoreCase(from)) {
                in = true;
            }
            if (in) {
                referenced.add(p.name().toUpperCase(Locale.ROOT));
            }
            if (p.name().equalsIgnoreCase(thru)) {
                break;
            }
        }
    }

    private void arith(Ast.Arith a) {
        boolean div = a.verb().equalsIgnoreCase("DIVIDE");
        List<Ast.Target> dest = !a.giving().isEmpty() ? a.giving() : a.targets();
        if (div && a.size() == null) {
            add("AR-01", a.at(), "DIVIDE 에 ON SIZE ERROR 가 없습니다");
        }
        int srcInt = 0;
        for (Ast.Expr e : a.operands()) {
            srcInt = a.verb().equalsIgnoreCase("MULTIPLY") ? srcInt + Math.max(0, maxInt(e)) : Math.max(srcInt, maxInt(e));
        }
        if (a.byOrInto() != null) {
            srcInt = a.verb().equalsIgnoreCase("MULTIPLY") ? srcInt + Math.max(0, maxInt(a.byOrInto())) : Math.max(srcInt, maxInt(a.byOrInto()));
        }
        for (Ast.Target t : dest) {
            if (div && !t.rounded() && scaleOf(t.ref()) >= 0) {
                add("AR-02", a.at(), "DIVIDE 결과 " + name(t.ref()) + " 에 ROUNDED 가 없습니다");
            }
            overflow(t.ref(), srcInt, a.size());
            if (a.verb().equalsIgnoreCase("SUBTRACT") && isNum(t.ref()) && !t.ref().item().pic.signed()) {
                add("DM-05", a.at(), "SUBTRACT 결과 " + name(t.ref()) + " 이 부호 없는 항목입니다");
            }
        }
    }

    private void overflow(Ast.Ref target, int srcInt, Ast.SizeError size) {
        if (size != null || !isNum(target) || srcInt <= 0) {
            return;
        }
        Pic p = target.item().pic;
        int tInt = p.digits() - p.scale();
        if (tInt < srcInt) {
            add("AR-03", null, name(target) + " 정수 " + tInt + "자리 < 피연산자 정수 " + srcInt + "자리");
        }
    }

    private void signLoss(Ast.Ref target, Ast.Expr src) {
        if (isNum(target) && !target.item().pic.signed() && (src instanceof Ast.Ref r && isNum(r) && r.item().pic.signed() || src instanceof Ast.Neg)) {
            add("DM-05", null, name(target) + " 은 부호 없는 항목입니다");
        }
    }

    private void move(Ast.Expr src, Ast.Ref t) {
        DataItem ti = t.item();
        if (ti == null) {
            return;
        }
        if (src instanceof Ast.Ref sr && sr.item() != null) {
            DataItem si = sr.item();
            boolean refmod = sr.refStart() != null || t.refStart() != null;
            if (si.isGroup() || ti.isGroup()) {
                if (!refmod && (containsNumeric(si) || containsNumeric(ti)) && si.length != ti.length) {
                    add("DM-06", null, "MOVE " + name(sr) + " → " + name(t) + " (그룹, " + si.length + " → " + ti.length + "바이트)");
                }
                return;
            }
            if (refmod) {
                return;
            }
            if (ti.pic == null || si.pic == null) {
                return;
            }
            Pic sp = si.pic;
            Pic tp = ti.pic;
            if (sp.isNumeric() && tp.category() == Pic.Category.NUMERIC) {
                int sInt = sp.digits() - sp.scale();
                int tInt = tp.digits() - tp.scale();
                if (tInt < sInt) {
                    add("DM-02", null, "MOVE " + name(sr) + " (정수 " + sInt + "자리) → " + name(t) + " (정수 " + tInt + "자리)");
                }
                if (tp.scale() < sp.scale()) {
                    add("DM-03", null, "MOVE " + name(sr) + " (소수 " + sp.scale() + "자리) → " + name(t) + " (소수 " + tp.scale() + "자리)");
                }
                if (sp.signed() && !tp.signed()) {
                    add("DM-05", null, "MOVE " + name(sr) + " → " + name(t) + " (부호 없음)");
                }
            } else if (!sp.isNumeric() && tp.category() == Pic.Category.NUMERIC) {
                add("DM-04", null, "MOVE " + name(sr) + " (문자) → " + name(t) + " (숫자)");
            } else if (!sp.isNumeric() && !tp.isNumeric() && tp.category() != Pic.Category.NUMERIC_EDITED && si.length > ti.length) {
                add("DM-01", null, "MOVE " + name(sr) + " (" + si.length + "바이트) → " + name(t) + " (" + ti.length + "바이트)");
            }
            if (tp.category() == Pic.Category.NUMERIC_EDITED) {
                add("DM-07", null, "MOVE " + name(sr) + " → " + name(t) + " PIC " + tp.text());
            }
        } else if (src instanceof Ast.StrLit lit && ti.pic != null && ti.pic.category() == Pic.Category.NUMERIC) {
            add("DM-04", null, "MOVE 문자 상수 → " + name(t) + " (숫자)");
        } else if (src instanceof Ast.NumLit lit && ti.pic != null && ti.pic.category() == Pic.Category.NUMERIC) {
            BigDecimal v = new BigDecimal(lit.text());
            int lInt = Math.max(0, v.precision() - v.scale());
            if (lInt > ti.pic.digits() - ti.pic.scale()) {
                add("DM-02", null, "MOVE " + lit.text() + " → " + name(t) + " (정수 " + (ti.pic.digits() - ti.pic.scale()) + "자리)");
            }
        }
    }

    /** 문장 안의 식과 하위 문장을 모두 훑는다 (참조 수정·CURRENT-DATE). 하위 문장은 walk 로 규칙을 적용한다. */
    @SuppressWarnings("unchecked")
    private void deep(Object o) {
        if (o == null || o instanceof Token || o instanceof DataItem || o instanceof String) {
            return;
        }
        if (o instanceof List<?> l) {
            if (!l.isEmpty() && l.get(0) instanceof Ast.Stmt) {
                walk((List<Ast.Stmt>) l);
                return;
            }
            for (Object x : l) {
                deep(x);
            }
            return;
        }
        if (o instanceof Ast.Func f) {
            String n = f.name().toUpperCase(Locale.ROOT);
            if (n.equals("CURRENT-DATE") || n.equals("WHEN-COMPILED")) {
                add("EN-01", null, "FUNCTION " + n);
            }
        }
        if (o instanceof Ast.Ref r && r.refStart() != null && r.item() != null && r.item().isNumeric()) {
            add("DM-08", null, name(r) + " (시작:길이) 참조 수정");
        }
        if (!o.getClass().isRecord()) {
            return;
        }
        for (RecordComponent rc : o.getClass().getRecordComponents()) {
            try {
                deep(rc.getAccessor().invoke(o));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static boolean hasDivide(Ast.Expr e) {
        if (e instanceof Ast.Bin b) {
            return b.op().equals("/") || hasDivide(b.left()) || hasDivide(b.right());
        }
        if (e instanceof Ast.Neg n) {
            return hasDivide(n.inner());
        }
        return false;
    }

    /** 식에 나오는 숫자 항목·상수의 가장 큰 정수 자릿수 (곱셈은 더한다). */
    private static int maxInt(Ast.Expr e) {
        return switch (e) {
            case Ast.Ref r -> isNum(r) ? r.item().pic.digits() - r.item().pic.scale() : 0;
            case Ast.NumLit l -> {
                BigDecimal v = new BigDecimal(l.text());
                yield Math.max(0, v.precision() - v.scale());
            }
            case Ast.Bin b -> b.op().equals("*") ? maxInt(b.left()) + maxInt(b.right())
                    : b.op().equals("/") ? maxInt(b.left()) : Math.max(maxInt(b.left()), maxInt(b.right()));
            case Ast.Neg n -> maxInt(n.inner());
            default -> 0;
        };
    }

    private static boolean isNum(Ast.Ref r) {
        return r != null && r.item() != null && r.item().pic != null && r.item().pic.category() == Pic.Category.NUMERIC;
    }

    private static int scaleOf(Ast.Ref r) {
        return isNum(r) ? r.item().pic.scale() : -1;
    }

    private static boolean containsNumeric(DataItem d) {
        if (d.isElementary()) {
            return d.isNumeric();
        }
        for (DataItem c : d.children) {
            if (containsNumeric(c)) {
                return true;
            }
        }
        return false;
    }

    private static String name(Ast.Ref r) {
        return r.item() == null ? "?" : r.item().displayName();
    }

    private static <T> List<T> nz(List<T> l) {
        return l == null ? List.of() : l;
    }
}
