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
    void callingAnUnknownProgramWithoutOnExceptionFails() throws Exception {
        CobolProgram unknown = load(main("    CALL 'NOSUCH' USING WS-AREA."));
        CobolRuntimeException e = assertThrows(CobolRuntimeException.class, () -> run(unknown));
        assertTrue(e.getMessage().contains("NOSUCH"), e.getMessage());
    }

    /**
     * RT-40: ON EXCEPTION 은 피호출 프로그램을 찾지 못했을 때, NOT ON EXCEPTION 은 부른 뒤에 실행한다 (IBM 규칙).
     * GnuCOBOL 3.1.2 는 NOT ON EXCEPTION 을 실패 쪽에서 실행하고 성공 쪽에서 빠뜨려 이 부분은 원본과 비교하지 않는다.
     */
    @Test
    void onExceptionRunsOnlyWhenTheProgramIsMissing() throws Exception {
        String[] call = {"    CALL 'NOSUCH' USING WS-AREA", "        ON EXCEPTION DISPLAY 'MISSING'",
                "        NOT ON EXCEPTION DISPLAY 'CALLED ' WS-OUT", "    END-CALL."};
        assertEquals("MISSING\nMAIN END\n", run(load(main(call))));
        Cob.register("SUBP", load(SUB));
        bos.reset();
        call[0] = "    CALL 'SUBP' USING WS-AREA";
        String[] withOp = new String[call.length + 1];
        withOp[0] = "    MOVE 'X' TO WS-OP.";
        System.arraycopy(call, 0, withOp, 1, call.length);
        assertEquals("CALLED 01\nMAIN END\n", run(load(main(withOp))));
    }

    private static final String SUB2 = fixed(
            "IDENTIFICATION DIVISION.", "PROGRAM-ID. SUB2.", "DATA DIVISION.",
            "LINKAGE SECTION.", "01  LK-N PIC 9(02).", "01  LK-C PIC X(01).",
            "PROCEDURE DIVISION USING LK-N LK-C.",
            "    DISPLAY 'IN ' LK-N LK-C.",
            "    ADD 5 TO LK-N.",
            "    MOVE 'Z' TO LK-C.",
            "    GOBACK.");

    /** RT-40: 하위 항목은 같은 길이로 복사해 넘기고 돌아온 뒤 되돌려 쓴다 (BY REFERENCE 와 같은 결과). 겹치는 인수는 거부. */
    @Test
    void subordinateItemsArePassedByReference() throws Exception {
        Cob.register("SUB2", load(SUB2));
        String out = run(load(main(
                "    MOVE 'A' TO WS-OP. MOVE 7 TO WS-OUT.",
                "    CALL 'SUB2' USING WS-OUT WS-OP.",
                "    DISPLAY 'OUT ' WS-AREA.")));
        assertEquals("IN 07A\nOUT Z12\nMAIN END\n", out);
        CobolProgram overlap = load(main("    CALL 'SUB2' USING WS-AREA WS-OP."));
        CobolRuntimeException e = assertThrows(CobolRuntimeException.class, () -> run(overlap));
        assertTrue(e.getMessage().contains("overlapping"), e.getMessage());
    }

    /** RT-41: 01 EXTERNAL 은 실행 단위에서 하나이고, 처음 만든 프로그램만 초기화한다. */
    @Test
    void externalItemsAreSharedAndInitializedOnce() throws Exception {
        String sub = fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. SUBE.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "01  SHARED PIC X(05) EXTERNAL.", "01  CNT PIC 9(03) EXTERNAL.", "01  OWN PIC X(05) VALUE 'OWN'.",
                "PROCEDURE DIVISION.",
                "    DISPLAY 'SUB ' SHARED ' ' CNT ' ' OWN.",
                "    ADD 1 TO CNT.",
                "    MOVE 'BYE' TO SHARED.",
                "    GOBACK.");
        Cob.register("SUBE", load(sub));
        String out = run(load(fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. MAINE.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "01  SHARED PIC X(05) EXTERNAL.", "01  CNT PIC 9(03) EXTERNAL.", "01  OWN PIC X(05).",
                "PROCEDURE DIVISION.",
                "    MOVE 'HELLO' TO SHARED. ADD 1 TO CNT.",
                "    CALL 'SUBE'.",
                "    DISPLAY 'MAIN ' SHARED ' ' CNT '[' OWN ']'.",
                "    STOP RUN.")));
        assertEquals("SUB HELLO 001 OWN  \nMAIN BYE   002[     ]\n", out);
    }

    private static String[] fileProgram(String id, String status, String... body) {
        String[] head = {"IDENTIFICATION DIVISION.", "PROGRAM-ID. " + id + ".",
                "ENVIRONMENT DIVISION.", "INPUT-OUTPUT SECTION.", "FILE-CONTROL.",
                "    SELECT EXTF ASSIGN TO EXTF", "        ORGANIZATION LINE SEQUENTIAL", "        FILE STATUS " + status + ".",
                "DATA DIVISION.", "FILE SECTION.", "FD  EXTF EXTERNAL.", "01  EXT-REC PIC X(10).",
                "WORKING-STORAGE SECTION.", "01  " + status + " PIC XX.", "PROCEDURE DIVISION."};
        String[] all = new String[head.length + body.length];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(body, 0, all, head.length, body.length);
        return all;
    }

    /** RT-41: FD EXTERNAL 은 파일 연결을 나눠 쓴다. 호출자가 연 파일에 피호출 프로그램이 쓰고, 상태는 각자의 FILE STATUS 로 받는다. */
    @Test
    void externalFileIsOpenedByOneProgramAndWrittenByAnother() throws Exception {
        Path f = dir.resolve("ext.txt");
        System.setProperty("dd.EXTF", f.toString());
        try {
            Cob.register("SUBW", load(fixed(fileProgram("SUBW", "SUB-FS",
                    "    MOVE 'FROM SUB' TO EXT-REC. WRITE EXT-REC.", "    DISPLAY 'SUB ' SUB-FS.", "    GOBACK."))));
            String out = run(load(fixed(fileProgram("MAINW", "MAIN-FS",
                    "    OPEN OUTPUT EXTF.", "    MOVE 'FROM MAIN' TO EXT-REC. WRITE EXT-REC.",
                    "    CALL 'SUBW'.", "    CLOSE EXTF.", "    DISPLAY 'MAIN ' MAIN-FS.", "    STOP RUN."))));
            assertEquals("SUB 00\nMAIN 00\n", out);
            assertEquals("FROM MAIN\nFROM SUB\n", Files.readString(f).replace("\r", ""));
        } finally {
            System.clearProperty("dd.EXTF");
        }
    }
}
