package c2j.conv;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;

/**
 * 커버리지 지도: 원본 COBOL 의 문단·문장·분기 목록 (TSV). 하네스(c2j.harness.Coverage)가 GnuCOBOL 실행 추적과 맞춰
 * "이 데이터셋이 원본 코드의 몇 %를 실제로 지나갔는가"를 계산한다.
 * <pre>
 * # program  PROGRAM-ID
 * P  문단이름  파일  줄
 * S  파일  줄  동사  [산출물]   (DISPLAY → SYSOUT, WRITE·REWRITE → 파일 ASSIGN 이름: 차이 레코드를 쓴 문장을 찾는 데 쓴다)
 * B  결정ID  고리파일  고리줄  고리동사  갈래이름  첫문장파일  첫문장줄  첫문장동사    (빈 갈래는 첫 문장 칸이 -)
 * </pre>
 * 분기(결정)는 IF 참/거짓, EVALUATE 의 WHEN 갈래와 WHEN OTHER, AT END·INVALID KEY·SIZE ERROR·OVERFLOW·EXCEPTION 의 두 갈래다.
 * ELSE·WHEN OTHER 가 없어도 "그냥 지나감" 갈래를 센다 (빈 갈래는 실행 횟수 차이로 판정한다).
 */
public final class CoverageMap {
    private final StringBuilder sb = new StringBuilder();
    private final CobolProgramModel m;
    private int decisions;

    private CoverageMap(CobolProgramModel m) {
        this.m = m;
    }

    public static String build(CobolProgramModel m) {
        CoverageMap c = new CoverageMap(m);
        c.sb.append("# program\t").append(m.programId == null ? "" : m.programId).append('\n');
        for (Ast.Paragraph p : m.paragraphs) {
            c.sb.append("P\t").append(p.name()).append('\t').append(p.at().file()).append('\t').append(p.at().line()).append('\n');
        }
        c.walk(m.mainBody);
        for (Ast.Paragraph p : m.paragraphs) {
            c.walk(p.body());
        }
        return c.sb.toString();
    }

    private void walk(List<Ast.Stmt> list) {
        if (list == null) {
            return;
        }
        for (Ast.Stmt s : list) {
            if (s instanceof Ast.Sentence st) {
                walk(st.body());
                continue;
            }
            sb.append("S\t").append(s.at().file()).append('\t').append(s.at().line()).append('\t').append(verb(s));
            String target = target(s);
            if (target != null) {
                sb.append('\t').append(target);
            }
            sb.append('\n');
            branches(s);
            children(s);
        }
    }

    private void branches(Ast.Stmt s) {
        switch (s) {
            case Ast.If i -> decision(s, List.of("참", "거짓"), List.of(i.then(), nz(i.otherwise())));
            case Ast.Evaluate e -> {
                List<String> labels = new ArrayList<>();
                List<List<Ast.Stmt>> arms = new ArrayList<>();
                for (int k = 0; k < e.whens().size(); k++) {
                    labels.add("WHEN " + (k + 1));
                    arms.add(e.whens().get(k).body());
                }
                labels.add("WHEN OTHER");
                arms.add(nz(e.other()));
                decision(s, labels, arms);
            }
            case Ast.Read r -> {
                if (!nz(r.atEnd()).isEmpty() || !nz(r.notAtEnd()).isEmpty()) {
                    decision(s, List.of("AT END", "NOT AT END"), List.of(nz(r.atEnd()), nz(r.notAtEnd())));
                }
                if (!nz(r.invalid()).isEmpty() || !nz(r.notInvalid()).isEmpty()) {
                    decision(s, List.of("INVALID KEY", "NOT INVALID KEY"), List.of(nz(r.invalid()), nz(r.notInvalid())));
                }
            }
            case Ast.Write w -> invalid(s, w.invalid(), w.notInvalid());
            case Ast.Rewrite w -> invalid(s, w.invalid(), w.notInvalid());
            case Ast.Compute c -> size(s, c.size());
            case Ast.Arith a -> size(s, a.size());
            case Ast.StringStmt t -> {
                if (!nz(t.overflow()).isEmpty() || !nz(t.notOverflow()).isEmpty()) {
                    decision(s, List.of("ON OVERFLOW", "NOT ON OVERFLOW"), List.of(nz(t.overflow()), nz(t.notOverflow())));
                }
            }
            case Ast.Call c -> {
                if (!nz(c.onException()).isEmpty() || !nz(c.notOnException()).isEmpty()) {
                    decision(s, List.of("ON EXCEPTION", "NOT ON EXCEPTION"), List.of(nz(c.onException()), nz(c.notOnException())));
                }
            }
            default -> {
            }
        }
    }

    private void invalid(Ast.Stmt s, List<Ast.Stmt> inv, List<Ast.Stmt> not) {
        if (!nz(inv).isEmpty() || !nz(not).isEmpty()) {
            decision(s, List.of("INVALID KEY", "NOT INVALID KEY"), List.of(nz(inv), nz(not)));
        }
    }

    private void size(Ast.Stmt s, Ast.SizeError e) {
        if (e != null && (!nz(e.onError()).isEmpty() || !nz(e.notOnError()).isEmpty())) {
            decision(s, List.of("SIZE ERROR", "NOT SIZE ERROR"), List.of(nz(e.onError()), nz(e.notOnError())));
        }
    }

    private void decision(Ast.Stmt s, List<String> labels, List<List<Ast.Stmt>> arms) {
        String id = "D" + (++decisions);
        for (int k = 0; k < labels.size(); k++) {
            Ast.Stmt first = first(arms.get(k));
            sb.append("B\t").append(id).append('\t').append(s.at().file()).append('\t').append(s.at().line()).append('\t').append(verb(s))
                    .append('\t').append(labels.get(k)).append('\t');
            if (first == null) {
                sb.append("-\t-\t-");
            } else {
                sb.append(first.at().file()).append('\t').append(first.at().line()).append('\t').append(verb(first));
            }
            sb.append('\n');
        }
    }

    private static Ast.Stmt first(List<Ast.Stmt> arm) {
        for (Ast.Stmt s : arm) {
            if (s instanceof Ast.Sentence st) {
                Ast.Stmt f = first(st.body());
                if (f != null) {
                    return f;
                }
                continue;
            }
            return s;
        }
        return null;
    }

    /** 문장 안의 문장 목록(IF 갈래, 인라인 PERFORM, AT END 등)을 모두 따라간다. */
    @SuppressWarnings("unchecked")
    private void children(Ast.Stmt s) {
        for (RecordComponent rc : s.getClass().getRecordComponents()) {
            Object v;
            try {
                v = rc.getAccessor().invoke(s);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            if (v instanceof Ast.SizeError se) {
                walk(se.onError());
                walk(se.notOnError());
            } else if (v instanceof List<?> l && !l.isEmpty()) {
                if (l.get(0) instanceof Ast.Stmt) {
                    walk((List<Ast.Stmt>) l);
                } else if (l.get(0) instanceof Ast.When) {
                    for (Ast.When w : (List<Ast.When>) l) {
                        walk(w.body());
                    }
                }
            }
        }
    }

    /** 이 문장이 쓰는 산출물 (비교 파일 이름의 앞부분). */
    private String target(Ast.Stmt s) {
        DataItem rec = switch (s) {
            case Ast.Display d -> null;
            case Ast.Write w -> w.record();
            case Ast.Rewrite w -> w.record();
            default -> null;
        };
        if (s instanceof Ast.Display d) {
            return d.noAdvancing() ? "SYSOUT+" : "SYSOUT";
        }
        if (rec == null) {
            return null;
        }
        DataItem root = rec;
        while (root.parent != null) {
            root = root.parent;
        }
        for (CobolProgramModel.FileDef f : m.files.values()) {
            if (f.records.contains(root) && f.assign != null) {
                return f.assign;
            }
        }
        return null;
    }

    private static <T> List<T> nz(List<T> l) {
        return l == null ? List.of() : l;
    }

    /** GnuCOBOL 추적의 문장 이름 첫 단어와 맞춘다 (STOP RUN → STOP, GO TO → GO). */
    static String verb(Ast.Stmt s) {
        return s.at().text().toUpperCase(java.util.Locale.ROOT);
    }
}
