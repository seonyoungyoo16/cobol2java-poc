package c2j.conv;

import java.util.List;

/** PROCEDURE DIVISION 구문 트리. */
public final class Ast {
    private Ast() {
    }

    // ------------------------------------------------------------ 식

    public sealed interface Expr permits Ref, NumLit, StrLit, Fig, Func, Bin, Neg {
    }

    /** 데이터 참조. subscripts는 OCCURS 첨자, refStart/refLen은 참조 수정. */
    public record Ref(DataItem item, List<Expr> subscripts, Expr refStart, Expr refLen, Token at) implements Expr {
    }

    public record NumLit(String text) implements Expr {
    }

    public record StrLit(String text) implements Expr {
    }

    /** SPACE, ZERO, HIGH-VALUE, LOW-VALUE, QUOTE */
    public record Fig(String name) implements Expr {
    }

    public record Func(String name, List<Expr> args) implements Expr {
    }

    public record Bin(String op, Expr left, Expr right) implements Expr {
    }

    public record Neg(Expr inner) implements Expr {
    }

    // ------------------------------------------------------------ 조건

    public sealed interface Cond permits Rel, And, Or, Not, CondName, ClassTest, SignTest {
    }

    /** op: = < > <= >= <> (NOT = 는 <>) */
    public record Rel(Expr left, String op, Expr right) implements Cond {
    }

    public record And(Cond left, Cond right) implements Cond {
    }

    public record Or(Cond left, Cond right) implements Cond {
    }

    public record Not(Cond inner) implements Cond {
    }

    public record CondName(DataItem cond, Ref owner) implements Cond {
    }

    public record ClassTest(Expr subject, String kind) implements Cond {
    }

    public record SignTest(Expr subject, String kind) implements Cond {
    }

    // ------------------------------------------------------------ 문장

    public sealed interface Stmt permits Move, Compute, Arith, If, Perform, Display, Read, Write, Rewrite, Open, Close,
            StringStmt, Continue, Exit, Goback, GoTo, Call, Initialize, SetTrue, Evaluate, Unsupported {
        Token at();
    }

    public record Move(Expr source, List<Ref> targets, Token at) implements Stmt {
    }

    public record Target(Ref ref, boolean rounded) {
    }

    public record Compute(List<Target> targets, Expr value, Token at) implements Stmt {
    }

    /** ADD/SUBTRACT/MULTIPLY/DIVIDE. giving이 비어 있으면 targets에 누적. */
    public record Arith(String verb, List<Expr> operands, List<Target> targets, List<Target> giving, Expr byOrInto,
                        Token at) implements Stmt {
    }

    public record If(Cond cond, List<Stmt> then, List<Stmt> otherwise, Token at) implements Stmt {
    }

    public record Varying(Ref var, Expr from, Expr by) {
    }

    /** procFrom이 null이면 인라인 PERFORM (body 사용). */
    public record Perform(String procFrom, String procThru, List<Stmt> body, Expr times, Cond until, boolean testAfter,
                          Varying varying, Token at) implements Stmt {
    }

    public record Display(List<Expr> items, boolean noAdvancing, Token at) implements Stmt {
    }

    public record Read(String file, boolean next, Ref into, Ref key, List<Stmt> invalid, List<Stmt> notInvalid,
                       List<Stmt> atEnd, List<Stmt> notAtEnd, Token at) implements Stmt {
    }

    public record Write(DataItem record, Expr from, List<Stmt> invalid, List<Stmt> notInvalid, Token at) implements Stmt {
    }

    public record Rewrite(DataItem record, Expr from, List<Stmt> invalid, List<Stmt> notInvalid, Token at) implements Stmt {
    }

    public record OpenItem(String mode, String file) {
    }

    public record Open(List<OpenItem> items, Token at) implements Stmt {
    }

    public record Close(List<String> files, Token at) implements Stmt {
    }

    public record StrPart(Expr source, Expr delimiter) {
    }

    public record StringStmt(List<StrPart> parts, Ref into, List<Stmt> overflow, List<Stmt> notOverflow, Token at) implements Stmt {
    }

    public record Continue(Token at) implements Stmt {
    }

    public record Exit(Token at) implements Stmt {
    }

    /** GO TO 문단 / GO TO 문단... DEPENDING ON 값 (depending 이 null 이면 대상은 하나). */
    public record GoTo(List<String> targets, Expr depending, Token at) implements Stmt {
    }

    public record Goback(boolean stopRun, Token at) implements Stmt {
    }

    public record Call(Expr program, List<Expr> using, Token at) implements Stmt {
    }

    public record Initialize(List<Ref> targets, Token at) implements Stmt {
    }

    public record SetTrue(List<CondName> conds, Token at) implements Stmt {
    }

    /** EVALUATE subject (TRUE 또는 식). whens: 각 WHEN의 값/조건 목록과 문장. */
    public record When(List<Object> matches, List<Stmt> body) {
    }

    public record Evaluate(Object subject, List<When> whens, List<Stmt> other, Token at) implements Stmt {
    }

    /** 변환기가 지원하지 않는 문장. 인벤토리와 변환 거부에 쓰인다. */
    public record Unsupported(String verb, String reason, Token at) implements Stmt {
    }

    /** 문단 (섹션 안 문단이면 section에 이름). */
    public record Paragraph(String name, String section, List<Stmt> body, Token at) {
    }

    /** WHEN 범위 값 (a THRU b). */
    public record Range(Expr lo, Expr hi) {
    }
}
