package c2j.conv;

import c2j.rt.Cob;
import c2j.rt.CobolProgram;
import c2j.rt.CobolRuntimeException;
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

/** CBSTM03B 형태: 마침표로 끝나는 EVALUATE, 변환 프로그램 사이의 CALL (상태 유지·GOBACK·STOP RUN). */
class SubprogramTest {
    @TempDir
    Path dir;
    private final PrintStream original = Cob.out;
    private final ByteArrayOutputStream bos = new ByteArrayOutputStream();

    @AfterEach
    void restore() {
        Cob.out = original;
        Cob.resetRunUnit();
    }

    private CobolProgramModel parse(String src) throws Exception {
        Path f = dir.resolve("T" + System.nanoTime() + ".cbl");
        Files.writeString(f, src);
        Lexer lx = new Lexer(List.of(dir));
        lx.lexFile(f);
        return Parser.parse(lx, f.getFileName().toString());
    }

    private CobolProgram load(String src) throws Exception {
        CobolProgramModel m = parse(src);
        assertTrue(m.diagnostics.isEmpty(), m.diagnostics.toString());
        JavaGenerator.Result r = new JavaGenerator(m, "gen").generate();
        assertTrue(r.ok(), r.errors().toString());
        return (CobolProgram) InMemoryJava.compile("gen." + r.className(), r.source()).getDeclaredConstructor().newInstance();
    }

    private String run(CobolProgram main) {
        Cob.out = new PrintStream(bos, true, StandardCharsets.ISO_8859_1);
        main.call(main.parmAreas(null));
        return bos.toString(StandardCharsets.ISO_8859_1);
    }

    @Test
    void evaluateClosedByPeriodEndsTheSentence() throws Exception {
        CobolProgramModel m = parse(fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "01  D PIC X(04) VALUE 'B'.", "PROCEDURE DIVISION.",
                "A-PARA.",
                "    EVALUATE D",
                "      WHEN 'A' DISPLAY 'IS A'",
                "      WHEN OTHER GO TO B-PARA.",
                "    DISPLAY 'NEXT SENTENCE'.",
                "B-PARA.",
                "    IF D = 'B'",
                "        EVALUATE TRUE WHEN D = 'B' DISPLAY 'IN IF'",
                "    ELSE",
                "        DISPLAY 'ELSE'.",
                "    STOP RUN."));
        assertTrue(m.diagnostics.isEmpty(), m.diagnostics.toString());
        List<Ast.Stmt> a = m.paragraphs.get(0).body();
        assertEquals(2, a.size());
        Ast.Evaluate ev = (Ast.Evaluate) a.get(0);
        assertInstanceOf(Ast.GoTo.class, ev.other().get(0));
        assertInstanceOf(Ast.Display.class, a.get(1));
        Ast.If iff = (Ast.If) m.paragraphs.get(1).body().get(0);
        assertInstanceOf(Ast.Evaluate.class, iff.then().get(0));
        assertEquals(1, iff.otherwise().size(), "바깥 IF 의 ELSE 가 EVALUATE 를 닫는다");
    }

    @Test
    void evaluateWithoutTerminatorFollowedByAnotherWordIsASyntaxError() throws Exception {
        CobolProgramModel m = parse(fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "01  D PIC X(04) VALUE 'B'.", "PROCEDURE DIVISION.",
                "    EVALUATE D WHEN 'A' DISPLAY 'A' D-PARA."));
        assertFalse(m.diagnostics.isEmpty());
        assertTrue(m.diagnostics.toString().contains("END-EVALUATE"), m.diagnostics.toString());
    }

    private static final String SUB = fixed(
            "IDENTIFICATION DIVISION.", "PROGRAM-ID. SUBP.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
            "01  CALLS PIC 9(02) VALUE 0.",
            "LINKAGE SECTION.",
            "01  LK-AREA.",
            "    05  LK-OP  PIC X(01).",
            "    05  LK-OUT PIC 9(02).",
            "PROCEDURE DIVISION USING LK-AREA.",
            "0000-START.",
            "    ADD 1 TO CALLS.",
            "    EVALUATE LK-OP",
            "      WHEN 'S' STOP RUN",
            "      WHEN 'N' PERFORM 1000-NOTE THRU 1999-EXIT",
            "      WHEN OTHER GO TO 9999-GOBACK.",
            "9999-GOBACK.",
            "    MOVE CALLS TO LK-OUT.",
            "    GOBACK.",
            "1000-NOTE.",
            "    DISPLAY 'NOTE ' CALLS.",
            "1999-EXIT.",
            "    EXIT.");

    private static String main(String... calls) {
        String[] head = {"IDENTIFICATION DIVISION.", "PROGRAM-ID. MAINP.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "01  WS-AREA.", "    05  WS-OP  PIC X(01).", "    05  WS-OUT PIC 9(02).", "PROCEDURE DIVISION."};
        String[] tail = {"    DISPLAY 'MAIN END'.", "    STOP RUN."};
        String[] all = new String[head.length + calls.length + tail.length];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(calls, 0, all, head.length, calls.length);
        System.arraycopy(tail, 0, all, head.length + calls.length, tail.length);
        return fixed(all);
    }

    /** 피호출 프로그램의 WORKING-STORAGE 는 호출 사이에 유지되고, GOBACK 은 호출자의 다음 문장으로 돌아간다. */
    @Test
    void calledProgramKeepsItsStorageAndGobackReturnsToTheCaller() throws Exception {
        Cob.register("SUBP", load(SUB));
        String out = run(load(main(
                "    MOVE 'N' TO WS-OP.",
                "    CALL 'SUBP' USING WS-AREA.",
                "    DISPLAY 'OUT ' WS-OUT.",
                "    MOVE 'X' TO WS-OP.",
                "    CALL 'SUBP' USING WS-AREA.",
                "    DISPLAY 'OUT ' WS-OUT.")));
        assertEquals("NOTE 01\nOUT 01\nOUT 02\nMAIN END\n", out);
    }

    /** 피호출 프로그램의 STOP RUN 은 실행 단위 전체를 끝낸다 (호출자의 나머지 문장은 실행되지 않는다). */
    @Test
    void stopRunInsideACalledProgramEndsTheRunUnit() throws Exception {
        Cob.register("SUBP", load(SUB));
        String out = run(load(main(
                "    MOVE 'S' TO WS-OP.",
                "    CALL 'SUBP' USING WS-AREA.",
                "    DISPLAY 'NEVER'.")));
        assertEquals("", out);
    }

    @Test
    void callingAnUnknownProgramOrPassingANon01ItemFails() throws Exception {
        CobolProgram unknown = load(main("    CALL 'NOSUCH' USING WS-AREA."));
        CobolRuntimeException e = assertThrows(CobolRuntimeException.class, () -> run(unknown));
        assertTrue(e.getMessage().contains("NOSUCH"), e.getMessage());

        Cob.register("SUBP", load(SUB));
        CobolProgram sub05 = load(main("    CALL 'SUBP' USING WS-OP."));
        e = assertThrows(CobolRuntimeException.class, () -> run(sub05));
        assertTrue(e.getMessage().contains("01-level"), e.getMessage());
    }
}
