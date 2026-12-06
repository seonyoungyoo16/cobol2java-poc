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

/**
 * 공개 운영 코드(DGFiP taxe-fonciere)에서 나온 구문: COPY REPLACING(RT-39), 이름 없는 88, SSRANGE 옵션.
 * GnuCOBOL 과의 실행 결과 비교는 harness/probes/batch/EVALSEL·MOVESAME 과 out/verify/TFBATCH 가 맡고,
 * 여기서는 변환기 단위의 규칙과 경계를 확인한다.
 */
class LegacyConstructsTest {
    @TempDir
    Path dir;
    private final PrintStream original = Cob.out;

    @AfterEach
    void restore() {
        Cob.out = original;
    }

    /** 줄마다 8열부터 (고정 형식 72열 제한 때문에 긴 피연산자는 여러 줄로 준다). */
    private static List<Lexer.Replacement> replacing(String... lines) {
        List<Token> toks = new Lexer(List.of()).lexText(fixed(lines), "t", false);
        return Lexer.parseReplacing(toks);
    }

    @Test
    void replacingLiteralPrefixLeadingAndPseudoText() {
        List<Lexer.Replacement> r = replacing("'X' BY BASEB", "LEADING ==WK== BY ==RA==", "==OLD NAME== BY ==NEW-NAME==");
        assertEquals(3, r.size());
        // 'X'-CLE: 리터럴 바로 뒤의 -CLE 와 이어져 BASEB-CLE 가 된다 (GnuCOBOL 3.1.2 가 받는 원문)
        assertEquals("05 BASEB-CLE PIC 9(4).", Lexer.applyReplacing("05 'X'-CLE PIC 9(4).", r));
        assertEquals("88 BASEB-OK VALUE BASEB 'Y'.", Lexer.applyReplacing("88 'X'-OK VALUE 'X' 'Y'.", r),
                "리터럴 'X' 는 어디서든 같은 리터럴이면 바뀐다 (텍스트 단어 비교)");
        assertEquals("05 RA-FLAG PIC X.", Lexer.applyReplacing("05 WK-FLAG PIC X.", r));
        assertEquals("05 RAX PIC X.", Lexer.applyReplacing("05 WKX PIC X.", r), "LEADING 은 단어 앞부분만 바꾼다");
        assertEquals("05 WK PIC X.", Lexer.applyReplacing("05 WK PIC X.", r), "단어 전체가 같으면 LEADING 대상이 아니다");
        assertEquals("MOVE NEW-NAME TO A", Lexer.applyReplacing("MOVE OLD   NAME TO A", r));
        assertEquals("MOVE 'XX' TO A", Lexer.applyReplacing("MOVE 'XX' TO A", r), "다른 리터럴은 그대로");
    }

    @Test
    void wholeWordsOnlyPicturesStayWholeAndResultIsNotRescanned() {
        List<Lexer.Replacement> r = replacing("==X== BY ==Y== ==ABC== BY ==XYZ== ==Y== BY ==Z==");
        assertEquals("10 Y PIC X(2).", Lexer.applyReplacing("10 X PIC X(2).", r), "PIC 문자열 X(2) 는 한 단어");
        assertEquals("10 Y PIC IS X(3).", Lexer.applyReplacing("10 X PIC IS X(3).", r));
        assertEquals("10 Y PIC Y.", Lexer.applyReplacing("10 X PIC X.", r), "PIC 문자열 X 도 텍스트 단어 X 와 같다 (표준 규칙)");
        assertEquals("05 ABC-D PIC 9.", Lexer.applyReplacing("05 ABC-D PIC 9.", r), "ABC-D 는 ABC 와 다른 단어");
        assertEquals("05 XYZ PIC 9.", Lexer.applyReplacing("05 ABC PIC 9.", r));
        assertEquals("Y Z", Lexer.applyReplacing("X Y", r), "바꾼 결과(Y)는 다시 바꾸지 않는다");
        assertNull(replacing("==A== BY"), "BY 뒤 피연산자가 없으면 이해할 수 없다");
        assertNull(replacing("LEADING ==A B== BY ==C=="), "LEADING 은 단어 하나만");
    }

    @Test
    void copyReplacingEndToEndGivesDistinctRecords() throws Exception {
        Files.writeString(dir.resolve("BOOK.cpy"), fixed(
                "05 'X'-ID   PIC X(3).",
                "05 'X'-AMT  PIC S9(3)V99.",
                "   88 'X'-ZERO VALUE 0."));
        Path src = dir.resolve("P.cbl");
        Files.writeString(src, fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. P.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "01 IN-REC.", "   COPY BOOK REPLACING 'X' BY IN.",
                "01 OUT-REC.", "   COPY BOOK REPLACING 'X' BY OUT.",
                "PROCEDURE DIVISION.",
                "    MOVE 'ABC' TO IN-ID",
                "    MOVE 12.5 TO IN-AMT",
                "    MOVE IN-REC TO OUT-REC",
                "    IF NOT OUT-ZERO DISPLAY OUT-ID ' ' OUT-AMT END-IF",
                "    STOP RUN."));
        Lexer lx = new Lexer(List.of(dir));
        lx.lexFile(src);
        assertTrue(lx.problems().isEmpty(), lx.problems().toString());
        CobolProgramModel m = Parser.parse(lx, "P.cbl");
        assertTrue(m.diagnostics.isEmpty(), m.diagnostics.toString());
        assertEquals("ABC +012.50\n", run(m));
    }

    @Test
    void conditionWithoutANameIsDiagnosedInsteadOfCrashing() throws Exception {
        Path src = dir.resolve("Q.cbl");
        Files.writeString(src, fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. Q.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "01 A PIC X.", "   88 'X'-OK VALUE 'Y'.",
                "PROCEDURE DIVISION.", "    STOP RUN."));
        Lexer lx = new Lexer(List.of(dir));
        lx.lexFile(src);
        CobolProgramModel m = Parser.parse(lx, "Q.cbl");
        assertTrue(m.diagnostics.toString().contains("condition name expected"), m.diagnostics.toString());
        assertDoesNotThrow(() -> new JavaGenerator(m, "gen").generate());
    }

    private static final String[] TABLE = {
            "IDENTIFICATION DIVISION.", "PROGRAM-ID. R.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
            "01 T.", "   05 E PIC 9(2) OCCURS 3.", "   05 AFTER-T PIC 9(2) VALUE 42.",
            "01 I PIC 9(2).",
            "PROCEDURE DIVISION.",
            "    MOVE 4 TO I",
            "    DISPLAY 'E(4)=' E(I)",
            "    MOVE 9 TO I",
            "    DISPLAY 'E(9)=' E(I)",
            "    STOP RUN."};

    private CobolProgramModel parse(String name, String src, CompileOptions opts) throws Exception {
        Path f = dir.resolve(name);
        Files.writeString(f, src);
        Lexer lx = new Lexer(List.of(dir));
        lx.lexFile(f);
        return Parser.parse(lx, name, opts);
    }

    @Test
    void ssrangeNoReadsPastTheTableLikeTheOriginalButNotPastTheRecord() throws Exception {
        CobolProgramModel strict = parse("R.cbl", fixed(TABLE), CompileOptions.DEFAULT);
        CobolRuntimeException e = assertThrows(CobolRuntimeException.class, () -> run(strict));
        assertTrue(e.getMessage().contains("subscript out of range"), e.getMessage());

        CobolProgramModel loose = parse("R.cbl", fixed(TABLE), CompileOptions.parse("SSRANGE=NO"));
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        e = assertThrows(CobolRuntimeException.class, () -> run(loose, bos));
        assertEquals("E(4)=42\n", bos.toString(StandardCharsets.ISO_8859_1), "4번째 원소 자리는 표 뒤의 AFTER-T (원본 NOSSRANGE 와 같음)");
        assertTrue(e.getMessage().contains("outside the record"), e.getMessage());
    }

    @Test
    void ssrangeOptionRoundTripsAndHasNoGnuCobolFlag() {
        assertTrue(CompileOptions.DEFAULT.subscriptCheck());
        assertTrue(CompileOptions.parse("ibm").subscriptCheck(), "두 프리셋 모두 검사 (의도한 차이, docs/spec/occurs.md)");
        CompileOptions no = CompileOptions.parse("SSRANGE=NO");
        assertFalse(no.subscriptCheck());
        assertEquals(CompileOptions.DEFAULT.gnuCobolFlags(), no.gnuCobolFlags(), "GnuCOBOL 기본도 검사하지 않는다");
        assertEquals(no.spec(), c2j.rt.CobOptions.parse(no.spec()).spec());
        assertThrows(IllegalArgumentException.class, () -> CompileOptions.parse("SSRANGE=MAYBE"));
    }

    private String run(CobolProgramModel m) throws Exception {
        return run(m, new ByteArrayOutputStream());
    }

    private String run(CobolProgramModel m, ByteArrayOutputStream bos) throws Exception {
        JavaGenerator.Result r = new JavaGenerator(m, "gen").generate();
        assertTrue(r.ok(), r.errors().toString());
        CobolProgram p = (CobolProgram) InMemoryJava.compile("gen." + r.className(), r.source()).getDeclaredConstructor().newInstance();
        Cob.out = new PrintStream(bos, true, StandardCharsets.ISO_8859_1);
        try {
            p.call(p.parmAreas(null));
        } finally {
            Cob.out.flush();
        }
        return bos.toString(StandardCharsets.ISO_8859_1);
    }
}
