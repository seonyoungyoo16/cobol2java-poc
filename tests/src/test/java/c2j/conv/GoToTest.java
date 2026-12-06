package c2j.conv;

import c2j.rt.Cob;
import c2j.rt.CobolProgram;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static c2j.conv.ParserTest.fixed;
import static org.junit.jupiter.api.Assertions.*;

/** GO TO 변환: 파싱 형태, 생성 오류, 그리고 GnuCOBOL 실행 결과와의 대조. */
class GoToTest {
    @TempDir
    Path dir;
    private final PrintStream original = Cob.out;

    @AfterEach
    void restore() {
        Cob.out = original;
    }

    private CobolProgramModel parse(String src) throws Exception {
        Path f = dir.resolve("T.cbl");
        Files.writeString(f, src);
        Lexer lx = new Lexer(List.of(dir));
        lx.lexFile(f);
        return Parser.parse(lx, "T.cbl");
    }

    private String run(Path cbl) throws Exception {
        Lexer lx = new Lexer(List.of(cbl.getParent()));
        lx.lexFile(cbl);
        CobolProgramModel m = Parser.parse(lx, cbl.getFileName().toString());
        assertTrue(m.diagnostics.isEmpty(), m.diagnostics.toString());
        JavaGenerator.Result r = new JavaGenerator(m, "gen").generate();
        assertTrue(r.ok(), r.errors().toString());
        CobolProgram p = (CobolProgram) InMemoryJava.compile("gen." + r.className(), r.source())
                .getDeclaredConstructor().newInstance();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        Cob.out = new PrintStream(bos, true, StandardCharsets.ISO_8859_1);
        p.call(p.parmAreas(null));
        return bos.toString(StandardCharsets.ISO_8859_1);
    }

    private String prog(String... procedure) {
        String[] head = {"IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "01  N PIC 9(02) VALUE 0.", "PROCEDURE DIVISION."};
        String[] all = new String[head.length + procedure.length];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(procedure, 0, all, head.length, procedure.length);
        return fixed(all);
    }

    /** harness/probes/PROBEGOTO.cbl 을 GnuCOBOL 3.1.2(-fsign=EBCDIC)로 실행한 출력과 바이트 단위로 같아야 한다. */
    @Test
    void probeMatchesGnuCobol() throws Exception {
        String expected = Files.readString(Path.of("test-data/golden/probes/PROBEGOTO.txt"), StandardCharsets.ISO_8859_1);
        assertEquals(expected, run(Path.of("harness/probes/PROBEGOTO.cbl")));
    }

    @Test
    void parsesSingleTargetQualifiedTargetAndDependingOn() throws Exception {
        CobolProgramModel m = parse(prog(
                "A-PARA.",
                "    GO TO B-PARA.",
                "B-PARA.",
                "    GO B-PARA OF S1.",
                "    GO TO A-PARA B-PARA DEPENDING ON N.",
                "    DISPLAY 'X'."));
        assertTrue(m.diagnostics.isEmpty(), m.diagnostics.toString());
        assertTrue(m.usesGoTo);
        List<Ast.Stmt> b = m.paragraphs.get(1).body();
        Ast.GoTo q = (Ast.GoTo) b.get(0);
        assertEquals(List.of("B-PARA"), q.targets());
        Ast.GoTo dep = (Ast.GoTo) b.get(1);
        assertEquals(List.of("A-PARA", "B-PARA"), dep.targets());
        assertNotNull(dep.depending());
        assertInstanceOf(Ast.Display.class, b.get(2));
    }

    @Test
    void goToWithoutTargetAndSeveralTargetsWithoutDependingStayUnsupported() throws Exception {
        CobolProgramModel m = parse(prog(
                "A-PARA.",
                "    GO TO.",
                "B-PARA.",
                "    GO TO A-PARA B-PARA."));
        assertEquals(2, m.diagnostics.size(), m.diagnostics.toString());
        assertTrue(m.diagnostics.get(0).message().contains("ALTER"));
        assertTrue(m.diagnostics.get(1).message().contains("DEPENDING"));
    }

    @Test
    void unknownTargetIsAConversionError() throws Exception {
        JavaGenerator.Result r = new JavaGenerator(parse(prog(
                "A-PARA.",
                "    GO TO NO-SUCH-PARA.")), "gen").generate();
        assertFalse(r.ok());
        assertTrue(r.errors().toString().contains("NO-SUCH-PARA"), r.errors().toString());
    }

    @Test
    void programsWithoutGoToKeepDirectParagraphCalls() throws Exception {
        JavaGenerator.Result r = new JavaGenerator(parse(prog(
                "A-PARA.",
                "    PERFORM B-PARA THRU C-PARA.",
                "    STOP RUN.",
                "B-PARA.",
                "    DISPLAY 'B'.",
                "C-PARA.",
                "    DISPLAY 'C'.")), "gen").generate();
        assertTrue(r.ok(), r.errors().toString());
        assertFalse(r.source().contains("performRange"));
        assertTrue(r.source().contains("bPara();"));
    }

    /** 첫 문단 앞 문장에서 GO TO, PERFORM 범위 밖으로 나가 절차부 끝에 닿으면 프로그램이 끝난다. */
    @Test
    void goToFromMainBodyAndFallingOffTheEndInsidePerformEndsTheProgram() throws Exception {
        Path f = dir.resolve("FALL.cbl");
        Files.writeString(f, prog(
                "    DISPLAY 'START'.",
                "    GO TO B-PARA.",
                "A-PARA.",
                "    DISPLAY 'NEVER A'.",
                "B-PARA.",
                "    PERFORM C-PARA.",
                "    DISPLAY 'NEVER AFTER PERFORM'.",
                "C-PARA.",
                "    DISPLAY 'C'.",
                "    GO TO D-PARA.",
                "D-PARA.",
                "    DISPLAY 'D (LAST)'."));
        assertEquals("START\nC\nD (LAST)\n", run(f));
    }
}
