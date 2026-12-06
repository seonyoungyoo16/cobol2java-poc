package c2j.conv;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ParserTest {
    @TempDir
    Path dir;

    /** 8열부터 코드를 쓰는 고정 형식 소스를 만든다. "*"로 시작하는 줄은 7열 주석. */
    static String fixed(String... lines) {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            if (l.startsWith("*") || l.startsWith("-")) {
                sb.append("      ").append(l).append('\n');
            } else {
                sb.append("       ").append(l).append('\n');
            }
        }
        return sb.toString();
    }

    CobolProgramModel parse(String src) throws IOException {
        Path f = dir.resolve("T.cbl");
        Files.writeString(f, src);
        Lexer lx = new Lexer(List.of(dir));
        lx.lexFile(f);
        return Parser.parse(lx, "T.cbl");
    }

    @Test
    void lexerHandlesFixedFormatPicPeriodAndContinuation() {
        Lexer lx = new Lexer(List.of());
        List<Token> toks = lx.lexText(fixed(
                "01  A  PIC S9(09)V99.",
                "* comment line",
                "    MOVE 'ABC",
                "-       'DEF' TO X.") + "000100 " + String.format("%-65s", "    01  B PIC X(4).") + "IGNORED73", "T", true);
        assertEquals(Token.Kind.PIC, toks.get(3).kind());
        assertEquals("S9(09)V99", toks.get(3).text());
        assertEquals(Token.Kind.PERIOD, toks.get(4).kind());
        Token lit = toks.stream().filter(t -> t.kind() == Token.Kind.STRING).findFirst().orElseThrow();
        assertTrue(lit.text().startsWith("ABC") && lit.text().endsWith("DEF"), lit.text());
        assertTrue(toks.stream().noneMatch(t -> t.text().contains("IGNORED")), "columns 73+ are ignored");
    }

    @Test
    void copyIsExpandedFromCopybookDir() throws IOException {
        Files.writeString(dir.resolve("REC.cpy"), fixed("01  REC.", "    05 R-ID PIC 9(4).", "    05 R-NAME PIC X(10)."));
        CobolProgramModel m = parse(fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "COPY REC.", "PROCEDURE DIVISION.", "    MOVE 1 TO R-ID.", "    GOBACK."));
        assertTrue(m.copybooks.contains("REC"));
        DataItem rec = m.roots.get(0);
        assertEquals(14, rec.length);
        assertEquals(4, rec.children.get(1).offset);
        assertTrue(m.diagnostics.isEmpty(), m.diagnostics.toString());
    }

    @Test
    void layoutHandlesRedefinesBinaryAndPacked() throws IOException {
        CobolProgramModel m = parse(fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "01  TS PIC X(26).",
                "01  FILLER REDEFINES TS.",
                "    06 YYYY PIC X(4).",
                "    06 SEP  PIC X.",
                "01  B2 PIC 9(4) BINARY.",
                "01  B4 PIC S9(9) COMP.",
                "01  P  PIC S9(7)V99 COMP-3.",
                "01  STAT PIC S9(9) COMP.",
                "    88 OK VALUE 0.",
                "    88 BAD VALUES 12 THRU 16.",
                "PROCEDURE DIVISION.", "    GOBACK."));
        DataItem filler = m.roots.get(1);
        assertSame(m.roots.get(0), filler.redefines);
        assertSame(m.roots.get(0), filler.storageRoot);
        assertEquals(4, filler.children.get(1).offset);
        assertEquals(2, m.roots.get(2).length);
        assertEquals(4, m.roots.get(3).length);
        assertEquals(5, m.roots.get(4).length);
        assertEquals(2, m.roots.get(5).conditions.size());
        assertNotNull(m.roots.get(5).conditions.get(1).conditionValues.get(0)[1], "THRU range kept");
    }

    @Test
    void abbreviatedConditionsAndNotEqual() throws IOException {
        CobolProgramModel m = parse(fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "01  S PIC XX.", "01  N PIC 9(4).",
                "PROCEDURE DIVISION.",
                "    IF S = '00' OR '23' DISPLAY 'A' END-IF",
                "    IF N NOT= 0 AND > 5 DISPLAY 'B' END-IF",
                "    IF S NOT NUMERIC OR N IS GREATER THAN OR EQUAL TO 7 CONTINUE END-IF",
                "    GOBACK."));
        Ast.If first = (Ast.If) m.mainBody.get(0);
        Ast.Or or = assertInstanceOf(Ast.Or.class, first.cond());
        Ast.Rel right = assertInstanceOf(Ast.Rel.class, or.right());
        assertEquals("=", right.op());
        assertEquals("S", ((Ast.Ref) right.left()).item().name);
        assertEquals("23", ((Ast.StrLit) right.right()).text());

        Ast.If second = (Ast.If) m.mainBody.get(1);
        Ast.And and = assertInstanceOf(Ast.And.class, second.cond());
        assertEquals("<>", ((Ast.Rel) and.left()).op());
        Ast.Rel gt = (Ast.Rel) and.right();
        assertEquals(">", gt.op());
        assertEquals("N", ((Ast.Ref) gt.left()).item().name);

        Ast.If third = (Ast.If) m.mainBody.get(2);
        Ast.Or o3 = (Ast.Or) third.cond();
        assertInstanceOf(Ast.Not.class, o3.left());
        assertEquals(">=", ((Ast.Rel) o3.right()).op());
    }

    @Test
    void referenceModificationAndQualification() throws IOException {
        CobolProgramModel m = parse(fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "01  A.", "    05 X PIC X(4).", "01  B.", "    05 X PIC X(4).",
                "PROCEDURE DIVISION.",
                "    MOVE 'Z' TO X OF B(3:1).",
                "    GOBACK."));
        Ast.Move mv = (Ast.Move) m.mainBody.get(0);
        Ast.Ref r = mv.targets().get(0);
        assertEquals("B", r.item().parent.name);
        assertEquals("3", ((Ast.NumLit) r.refStart()).text());
        assertEquals("1", ((Ast.NumLit) r.refLen()).text());
    }

    @Test
    void unsupportedStatementsAreReportedNotDropped() throws IOException {
        CobolProgramModel m = parse(fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "01  A PIC X(4).",
                "PROCEDURE DIVISION.",
                "MAIN-PARA.",
                "    INSPECT A TALLYING A FOR ALL 'X'",
                "    GO TO END-PARA.",
                "END-PARA.",
                "    GOBACK."));
        assertEquals(2, m.paragraphs.size());
        // GO TO 는 변환 대상이 됐다 (GoToTest). 미지원 INSPECT 는 보고되고 다음 GO TO 도 버려지지 않는다.
        assertTrue(m.diagnostics.stream().noneMatch(d -> d.feature().equals("GO")));
        assertTrue(m.diagnostics.stream().anyMatch(d -> d.feature().equals("INSPECT")));
        assertInstanceOf(Ast.GoTo.class, m.paragraphs.get(0).body().get(1));
        assertEquals(1, m.verbCounts.get("GO"));
    }
}
