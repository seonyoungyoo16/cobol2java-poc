package c2j.conv;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 분기 경계 입력 생성 (가벼운 자체 풀이, 외부 SMT 풀이기 없음).
 * <p>
 * 1) 순차 입력 파일 레코드의 각 바이트 위치가 MOVE·READ INTO 로 어느 항목까지 흘러가는지 따라간다.<br>
 * 2) IF·EVALUATE·PERFORM UNTIL 조건 중 그 항목을 상수·88 값·클래스와 비교하는 것을 모은다.<br>
 * 3) 비교 상수와 그 바로 옆 값(±최소 단위), 88 범위 양 끝과 바깥, PIC 최댓값·0, 숫자 아닌 값을 후보로 만든다.<br>
 * 4) 입력에서 흘러간 값이 인덱스 파일 키가 되는 READ 에는 "없는 키"를 후보로 만든다 (INVALID KEY 갈래).<br>
 * 5) 기준 레코드(입력 파일 첫 레코드)에서 그 필드만 바꾼 레코드를 만든다. 다른 필드는 그대로라 앞 단계 점검을 통과한다.
 * <p>
 * 여러 필드를 함께 바꿔야 하는 조건, 인덱스 파일 쪽 데이터를 바꿔야 하는 갈래, 계산 결과에 대한 조건은 풀지 않는다.
 */
public final class BoundaryGen {
    /** 입력 레코드 안의 위치. */
    public record Pos(String file, int offset, int length) {
    }

    /** 만들 레코드 하나. */
    public record Case(String file, String field, int offset, int length, String value, String reason, String source, int line) {
    }

    private final CobolProgramModel m;
    private final Map<DataItem, Pos> origin = new HashMap<>();
    private final Map<DataItem, String> originName = new HashMap<>();
    private final List<Case> cases = new ArrayList<>();
    private final Set<String> seen = new LinkedHashSet<>();
    private Ast.Stmt current;

    private BoundaryGen(CobolProgramModel m) {
        this.m = m;
    }

    /**
     * @param inputs 바꿀 순차 입력 파일의 ASSIGN 이름 (예: DALYTRAN)
     */
    public static List<Case> generate(CobolProgramModel m, Set<String> inputs) {
        BoundaryGen g = new BoundaryGen(m);
        g.seed(inputs);
        for (int pass = 0; pass < 4; pass++) {
            g.flow(m.mainBody);
            for (Ast.Paragraph p : m.paragraphs) {
                g.flow(p.body());
            }
        }
        g.walk(m.mainBody);
        for (Ast.Paragraph p : m.paragraphs) {
            g.walk(p.body());
        }
        return g.cases;
    }

    // ------------------------------------------------------------------ 위치 따라가기

    private void seed(Set<String> inputs) {
        for (CobolProgramModel.FileDef f : m.files.values()) {
            if (f.assign == null || !inputs.contains(f.assign)) {
                continue;
            }
            for (DataItem r : f.records) {
                mark(r, f.assign, r.offset);
            }
        }
    }

    private void mark(DataItem d, String file, int base) {
        if (d.isCondition()) {
            return;
        }
        if (d.isElementary()) {
            if (!origin.containsKey(d) && d.usage == DataItem.Usage.DISPLAY && !d.isTabled()) {
                origin.put(d, new Pos(file, d.offset - base, d.length));
                originName.put(d, d.displayName());
            }
            return;
        }
        for (DataItem c : d.children) {
            mark(c, file, base);
        }
    }

    /** READ INTO·MOVE 로 위치가 다른 항목에 옮겨 가는 것을 따라간다. */
    private void flow(List<Ast.Stmt> list) {
        if (list == null) {
            return;
        }
        for (Ast.Stmt s : list) {
            if (s instanceof Ast.Read r && r.into() != null && r.into().item() != null) {
                CobolProgramModel.FileDef f = m.files.get(r.file());
                if (f != null && !f.records.isEmpty()) {
                    // INTO 영역의 각 기본 항목 = 레코드의 같은 상대 위치
                    copyGroup(f.records.get(0), r.into().item());
                }
            } else if (s instanceof Ast.Write w && w.from() instanceof Ast.Ref fr && fr.item() != null && w.record() != null) {
                copyOrMove(fr.item(), w.record());
            } else if (s instanceof Ast.Rewrite w && w.from() instanceof Ast.Ref fr && fr.item() != null && w.record() != null) {
                copyOrMove(fr.item(), w.record());
            } else if (s instanceof Ast.Move mv && mv.source() instanceof Ast.Ref src && src.item() != null && src.refStart() == null) {
                for (Ast.Ref t : mv.targets()) {
                    if (t.item() == null || t.refStart() != null) {
                        continue;
                    }
                    if (src.item().isGroup() && t.item().isGroup()) {
                        copyGroup(src.item(), t.item());
                    } else if (src.item().isElementary() && t.item().isElementary() && origin.containsKey(src.item())
                            && !origin.containsKey(t.item()) && t.item().length == src.item().length) {
                        origin.put(t.item(), origin.get(src.item()));
                        originName.put(t.item(), originName.get(src.item()));
                    }
                }
            }
            for (List<Ast.Stmt> sub : children(s)) {
                flow(sub);
            }
        }
    }

    private void copyOrMove(DataItem from, DataItem to) {
        if (from.isGroup() || to.isGroup()) {
            copyGroup(from, to);
        } else if (origin.containsKey(from) && !origin.containsKey(to) && from.length == to.length) {
            origin.put(to, origin.get(from));
            originName.put(to, originName.get(from));
        }
    }

    /**
     * 그룹 대 그룹 복사(READ INTO·그룹 MOVE): 받는 쪽 기본 항목의 상대 바이트 범위를 덮는 보내는 쪽 기본 항목을 찾아
     * 그 원천 위치의 같은 부분을 잇는다 (FD 레코드가 X(334) 한 덩어리여도 INTO 영역의 세부 필드까지 따라간다).
     */
    private void copyGroup(DataItem from, DataItem to) {
        List<DataItem> src = new ArrayList<>();
        leaves(from, src);
        List<DataItem> dest = new ArrayList<>();
        leaves(to, dest);
        for (DataItem d : dest) {
            if (origin.containsKey(d) || d.usage != DataItem.Usage.DISPLAY) {
                continue;
            }
            int o = d.offset - to.offset;
            for (DataItem sItem : src) {
                Pos sp = origin.get(sItem);
                int so = sItem.offset - from.offset;
                if (sp != null && so <= o && o + d.length <= so + sItem.length) {
                    origin.put(d, new Pos(sp.file(), sp.offset() + (o - so), d.length));
                    originName.put(d, d.displayName());
                    break;
                }
            }
        }
    }

    private static void leaves(DataItem d, List<DataItem> out) {
        if (d.isCondition()) {
            return;
        }
        if (d.isElementary()) {
            if (!d.isTabled()) {
                out.add(d);
            }
            return;
        }
        for (DataItem c : d.children) {
            leaves(c, out);
        }
    }

    // ------------------------------------------------------------------ 조건 모으기

    private void walk(List<Ast.Stmt> list) {
        if (list == null) {
            return;
        }
        for (Ast.Stmt s : list) {
            Ast.Stmt saved = current;
            current = s;
            switch (s) {
                case Ast.If i -> cond(i.cond());
                case Ast.Perform p -> {
                    if (p.until() != null) {
                        cond(p.until());
                    }
                }
                case Ast.Evaluate e -> evaluate(e);
                case Ast.Read r -> missingKey(r);
                default -> {
                }
            }
            for (List<Ast.Stmt> sub : children(s)) {
                walk(sub);
            }
            current = saved;
        }
    }

    private void cond(Ast.Cond c) {
        switch (c) {
            case Ast.And a -> {
                cond(a.left());
                cond(a.right());
            }
            case Ast.Or o -> {
                cond(o.left());
                cond(o.right());
            }
            case Ast.Not n -> cond(n.inner());
            case Ast.Rel r -> {
                if (r.left() instanceof Ast.Ref ref && tracked(ref)) {
                    compare(ref.item(), r.op(), r.right());
                } else if (r.right() instanceof Ast.Ref ref && tracked(ref)) {
                    compare(ref.item(), r.op(), r.left());
                }
            }
            case Ast.CondName cn -> {
                DataItem owner = cn.cond().parent;
                if (owner != null && origin.containsKey(owner)) {
                    conditionValues(owner);
                }
            }
            case Ast.ClassTest t -> {
                if (t.subject() instanceof Ast.Ref ref && tracked(ref)) {
                    DataItem d = ref.item();
                    add(d, nonNumeric(d), "클래스 조건 " + t.kind() + " 의 반대 (숫자 아닌 바이트)");
                    if (d.isNumeric()) {
                        add(d, encode(d, BigDecimal.ZERO), "클래스 조건 " + t.kind() + " (0)");
                    }
                }
            }
            case Ast.SignTest t -> {
                if (t.subject() instanceof Ast.Ref ref && tracked(ref) && ref.item().isNumeric()) {
                    DataItem d = ref.item();
                    BigDecimal ulp = ulp(d);
                    add(d, encode(d, BigDecimal.ZERO), "부호 조건: 0");
                    add(d, encode(d, ulp), "부호 조건: 양수 최소");
                    if (d.pic.signed()) {
                        add(d, encode(d, ulp.negate()), "부호 조건: 음수 최소");
                    }
                }
            }
        }
    }

    private void evaluate(Ast.Evaluate e) {
        for (int k = 0; k < e.subjects().size(); k++) {
            if (!(e.subjects().get(k) instanceof Ast.Ref ref) || !tracked(ref)) {
                continue;
            }
            List<String> used = new ArrayList<>();
            for (Ast.When w : e.whens()) {
                for (List<Object> match : w.matches()) {
                    if (k >= match.size()) {
                        continue;
                    }
                    Object v = match.get(k);
                    if (v instanceof Ast.Range rg) {
                        range(ref.item(), rg.lo(), rg.hi(), "EVALUATE WHEN 범위");
                    } else if (v instanceof Ast.Expr ex) {
                        String enc = literal(ref.item(), ex);
                        if (enc != null) {
                            used.add(enc);
                            add(ref.item(), enc, "EVALUATE WHEN 값");
                        }
                    }
                }
            }
            String other = outside(ref.item(), used);
            if (other != null) {
                add(ref.item(), other, "EVALUATE WHEN OTHER (어느 WHEN 에도 안 맞는 값)");
            }
        }
    }

    /** 입력에서 흘러간 값이 인덱스 파일 키가 되는 READ: 없는 키로 INVALID KEY 갈래를 연다. */
    private void missingKey(Ast.Read r) {
        CobolProgramModel.FileDef f = m.files.get(r.file());
        if (f == null || !"INDEXED".equals(f.organization) || r.next()) {
            return;
        }
        DataItem key = r.key() != null ? r.key().item() : null;
        if (key == null && f.recordKey != null) {
            for (DataItem rec : f.records) {
                key = find(rec, f.recordKey);
                if (key != null) {
                    break;
                }
            }
        }
        if (key == null || !origin.containsKey(key)) {
            return;
        }
        String v = key.isNumeric() ? "9".repeat(key.length) : "Z".repeat(key.length);
        add(key, v, "READ " + r.file() + " 에 없는 키 (INVALID KEY)");
    }

    private static DataItem find(DataItem d, String name) {
        if (name.equalsIgnoreCase(d.name)) {
            return d;
        }
        for (DataItem c : d.children) {
            DataItem x = find(c, name);
            if (x != null) {
                return x;
            }
        }
        return null;
    }

    private boolean tracked(Ast.Ref ref) {
        return ref.item() != null && ref.refStart() == null && ref.subscripts().isEmpty() && origin.containsKey(ref.item());
    }

    private void compare(DataItem d, String op, Ast.Expr other) {
        if (other instanceof Ast.Fig f) {
            String n = f.name().toUpperCase(Locale.ROOT);
            if (n.startsWith("ZERO")) {
                add(d, d.isNumeric() ? encode(d, BigDecimal.ZERO) : "0".repeat(d.length), "비교 " + op + " ZERO");
                add(d, d.isNumeric() ? encode(d, ulp(d)) : "1".repeat(d.length), "비교 " + op + " ZERO 의 반대");
            } else if (n.startsWith("SPACE")) {
                add(d, " ".repeat(d.length), "비교 " + op + " SPACES");
                add(d, pad("X", d.length), "비교 " + op + " SPACES 의 반대");
            } else if (n.startsWith("HIGH") || n.startsWith("LOW")) {
                add(d, (n.startsWith("HIGH") ? "ÿ" : "\u0000").repeat(d.length), "비교 " + op + " " + n);
            }
            return;
        }
        if (d.isNumeric() && other instanceof Ast.NumLit lit) {
            BigDecimal c = new BigDecimal(lit.text());
            BigDecimal u = ulp(d);
            add(d, encode(d, c), "비교 " + op + " " + lit.text() + " (같은 값)");
            add(d, encode(d, c.subtract(u)), "비교 " + op + " " + lit.text() + " (바로 아래)");
            add(d, encode(d, c.add(u)), "비교 " + op + " " + lit.text() + " (바로 위)");
            return;
        }
        String enc = literal(d, other);
        if (enc != null) {
            add(d, enc, "비교 " + op + " " + shown(other) + " (같은 값)");
            String o = outside(d, List.of(enc));
            if (o != null) {
                add(d, o, "비교 " + op + " " + shown(other) + " (다른 값)");
            }
        }
    }

    private void conditionValues(DataItem owner) {
        List<String> used = new ArrayList<>();
        for (DataItem c : owner.conditions) {
            for (Object[] v : c.conditionValues) {
                if (v[1] != null && owner.isNumeric()) {
                    BigDecimal lo = num(v[0]);
                    BigDecimal hi = num(v[1]);
                    if (lo != null && hi != null) {
                        BigDecimal u = ulp(owner);
                        add(owner, encode(owner, lo), "88 " + c.displayName() + " 범위 아래 끝");
                        add(owner, encode(owner, hi), "88 " + c.displayName() + " 범위 위 끝");
                        add(owner, encode(owner, lo.subtract(u)), "88 " + c.displayName() + " 범위 바로 아래");
                        add(owner, encode(owner, hi.add(u)), "88 " + c.displayName() + " 범위 바로 위");
                        used.add(encode(owner, lo));
                    }
                    continue;
                }
                String enc = encodeValue(owner, v[0]);
                if (enc != null) {
                    used.add(enc);
                    add(owner, enc, "88 " + c.displayName() + " 값");
                }
            }
        }
        String o = outside(owner, used);
        if (o != null) {
            add(owner, o, "88 조건 어디에도 안 맞는 값");
        }
    }

    private void range(DataItem d, Ast.Expr lo, Ast.Expr hi, String why) {
        if (!d.isNumeric() || !(lo instanceof Ast.NumLit l) || !(hi instanceof Ast.NumLit h)) {
            return;
        }
        BigDecimal a = new BigDecimal(l.text());
        BigDecimal b = new BigDecimal(h.text());
        BigDecimal u = ulp(d);
        add(d, encode(d, a), why + " 아래 끝");
        add(d, encode(d, b), why + " 위 끝");
        add(d, encode(d, a.subtract(u)), why + " 바로 아래");
        add(d, encode(d, b.add(u)), why + " 바로 위");
    }

    // ------------------------------------------------------------------ 값 만들기

    private static BigDecimal num(Object v) {
        if (v instanceof Ast.NumLit l) {
            return new BigDecimal(l.text());
        }
        if (v instanceof Ast.Neg n && n.inner() instanceof Ast.NumLit l) {
            return new BigDecimal(l.text()).negate();
        }
        if (v instanceof String s) {
            try {
                return new BigDecimal(s.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private String encodeValue(DataItem d, Object v) {
        if (v instanceof Ast.Expr e) {
            return literal(d, e);
        }
        if (v instanceof String s) {
            if (d.isNumeric()) {
                BigDecimal n = num(s);
                return n == null ? null : encode(d, n);
            }
            return pad(s, d.length);
        }
        return null;
    }

    /** 상수를 그 항목의 표시 형식 바이트로. 만들 수 없으면 null. */
    private String literal(DataItem d, Ast.Expr e) {
        if (e instanceof Ast.StrLit s) {
            return d.isNumeric() ? null : pad(s.text(), d.length);
        }
        BigDecimal n = num(e);
        if (n != null) {
            return d.isNumeric() ? encode(d, n) : pad(n.toPlainString(), d.length);
        }
        if (e instanceof Ast.Fig f && f.name().toUpperCase(Locale.ROOT).startsWith("SPACE")) {
            return " ".repeat(d.length);
        }
        if (e instanceof Ast.Fig f && f.name().toUpperCase(Locale.ROOT).startsWith("ZERO")) {
            return d.isNumeric() ? encode(d, BigDecimal.ZERO) : "0".repeat(d.length);
        }
        return null;
    }

    /** 이미 쓴 값들과 다른 값: 숫자는 PIC 최댓값, 문자는 공백(공백을 쓰면 'X'). */
    private String outside(DataItem d, List<String> used) {
        String cand = d.isNumeric() ? encode(d, max(d)) : " ".repeat(d.length);
        if (used.contains(cand)) {
            cand = d.isNumeric() ? encode(d, BigDecimal.ZERO) : pad("X", d.length);
        }
        return used.contains(cand) ? null : cand;
    }

    static BigDecimal ulp(DataItem d) {
        return BigDecimal.ONE.movePointLeft(d.pic.scale());
    }

    static BigDecimal max(DataItem d) {
        return new BigDecimal("9".repeat(Math.max(1, d.pic.digits()))).movePointLeft(d.pic.scale());
    }

    /**
     * 존 십진 표시 바이트 (ASCII 데이터셋 규약): 부호 있으면 마지막 자리에 EBCDIC 부호 겹침({,A-I / },J-R).
     * PIC 범위를 벗어나는 값은 끝 값으로 맞춘다 (경계 밖 값은 PIC 가 담을 수 없으므로).
     */
    static String encode(DataItem d, BigDecimal v) {
        Pic p = d.pic;
        if (p == null || p.category() != Pic.Category.NUMERIC || d.signSeparate) {
            return pad(v.toPlainString(), d.length);
        }
        BigDecimal mx = max(d);
        if (v.compareTo(mx) > 0) {
            v = mx;
        }
        if (!p.signed() && v.signum() < 0) {
            v = v.abs();
        }
        if (v.compareTo(mx.negate()) < 0) {
            v = mx.negate();
        }
        boolean neg = v.signum() < 0;
        String digits = v.abs().setScale(p.scale(), RoundingMode.DOWN).unscaledValue().toString();
        if (digits.length() < p.digits()) {
            digits = "0".repeat(p.digits() - digits.length()) + digits;
        }
        if (!p.signed()) {
            return digits;
        }
        int last = digits.charAt(digits.length() - 1) - '0';
        char over = neg ? (last == 0 ? '}' : (char) ('J' + last - 1)) : (last == 0 ? '{' : (char) ('A' + last - 1));
        return digits.substring(0, digits.length() - 1) + over;
    }

    private static String nonNumeric(DataItem d) {
        return pad("A", d.length);
    }

    private static String pad(String s, int len) {
        if (s.length() >= len) {
            return s.substring(0, len);
        }
        return s + " ".repeat(len - s.length());
    }

    private static String shown(Ast.Expr e) {
        if (e instanceof Ast.StrLit s) {
            return "'" + s.text() + "'";
        }
        if (e instanceof Ast.NumLit n) {
            return n.text();
        }
        return e.getClass().getSimpleName();
    }

    private void add(DataItem d, String value, String reason) {
        Pos p = origin.get(d);
        if (p == null || value == null || value.length() != p.length() || value.getBytes(StandardCharsets.ISO_8859_1).length != p.length()) {
            return;
        }
        if (!seen.add(p.file() + ":" + p.offset() + ":" + value)) {
            return;
        }
        Token at = current == null ? null : current.at();
        cases.add(new Case(p.file(), originName.get(d), p.offset(), p.length(), value, reason,
                at == null ? m.sourceFile : at.file(), at == null ? 0 : at.line()));
    }

    /** 문장 안의 하위 문장 목록 (IF 갈래, 인라인 PERFORM, AT END 등). */
    @SuppressWarnings("unchecked")
    private static List<List<Ast.Stmt>> children(Ast.Stmt s) {
        List<List<Ast.Stmt>> out = new ArrayList<>();
        for (RecordComponent rc : s.getClass().getRecordComponents()) {
            Object v;
            try {
                v = rc.getAccessor().invoke(s);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            if (v instanceof Ast.SizeError se) {
                out.add(se.onError());
                out.add(se.notOnError());
            } else if (v instanceof List<?> l && !l.isEmpty()) {
                if (l.get(0) instanceof Ast.Stmt) {
                    out.add((List<Ast.Stmt>) l);
                } else if (l.get(0) instanceof Ast.When) {
                    for (Ast.When w : (List<Ast.When>) l) {
                        out.add(w.body());
                    }
                }
            }
        }
        return out;
    }

    /**
     * 입력 위치 중 쓰기 파일(OUTPUT·I-O 인덱스 파일) 레코드 키로 흘러가는 것. 만든 레코드마다 이 위치를 서로 다른 값으로 바꿔야
     * 기준 레코드의 키를 그대로 복사해 "중복 키"로 끝나지 않는다.
     */
    public static List<Pos> uniqueKeys(CobolProgramModel m, Set<String> inputs) {
        BoundaryGen g = new BoundaryGen(m);
        g.seed(inputs);
        for (int pass = 0; pass < 4; pass++) {
            g.flow(m.mainBody);
            for (Ast.Paragraph p : m.paragraphs) {
                g.flow(p.body());
            }
        }
        Set<String> written = new java.util.HashSet<>();
        g.openModes(m.mainBody, written);
        for (Ast.Paragraph p : m.paragraphs) {
            g.openModes(p.body(), written);
        }
        List<Pos> out = new ArrayList<>();
        for (CobolProgramModel.FileDef f : m.files.values()) {
            // 읽기만 하는 인덱스 파일의 키는 조회 키라 바꾸면 안 된다 (조회가 모두 실패한다)
            if (!"INDEXED".equals(f.organization) || f.recordKey == null || inputs.contains(f.assign) || !written.contains(f.name)) {
                continue;
            }
            for (DataItem rec : f.records) {
                DataItem k = find(rec, f.recordKey);
                if (k != null && g.origin.containsKey(k) && !out.contains(g.origin.get(k))) {
                    out.add(g.origin.get(k));
                }
            }
        }
        return out;
    }

    /** OUTPUT·I-O·EXTEND 로 여는 파일 (FD 이름). */
    private void openModes(List<Ast.Stmt> list, Set<String> written) {
        if (list == null) {
            return;
        }
        for (Ast.Stmt s : list) {
            if (s instanceof Ast.Open o) {
                for (Ast.OpenItem it : o.items()) {
                    if (!it.mode().equalsIgnoreCase("INPUT")) {
                        written.add(it.file());
                    }
                }
            }
            for (List<Ast.Stmt> sub : children(s)) {
                openModes(sub, written);
            }
        }
    }

    /** k 번째 만든 레코드의 키 값: 기준 값의 앞을 9 로 채우고 끝에 순번 (기존 키와 겹치지 않게). */
    public static String uniqueValue(int length, int k) {
        String n = Integer.toString(k);
        if (n.length() >= length) {
            return n.substring(n.length() - length);
        }
        return "9".repeat(length - n.length()) + n;
    }

    /** 사람이 읽을 요약 (boundary.json). */
    public static Map<String, Object> view(Case c) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("file", c.file());
        v.put("field", c.field());
        v.put("offset", c.offset());
        v.put("length", c.length());
        v.put("value", c.value());
        v.put("reason", c.reason());
        v.put("source", c.source());
        v.put("line", c.line());
        return v;
    }
}
