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

/**
 * NIST CCVS85 가 드러낸 데이터 정의 오변환 (docs/spec/verification-depth.md 8절): 77 레벨 REDEFINES 와 PICTURE 스케일 기호 P.
 * 기댓값은 같은 프로그램을 c2j-gnucobol:3 (GnuCOBOL 3.1.2, -fsign=EBCDIC -fassign-clause=external) 에서 실행한 표준 출력이다.
 */
class ScaledPictureTest {
    @TempDir
    Path dir;
    private final PrintStream original = Cob.out;

    @AfterEach
    void restore() {
        Cob.out = original;
    }

    private static final String[] PROGRAM = {
            "IDENTIFICATION DIVISION.",
            "PROGRAM-ID. PSCALE.",
            "DATA DIVISION.",
            "WORKING-STORAGE SECTION.",
            "77  A77 PIC 9(4) VALUE 1234.",
            "77  B77 REDEFINES A77 PIC X(4).",
            "77  C77 PIC S9(3)V9(3) VALUE -1.5.",
            "77  D77 REDEFINES C77 PIC S9(6).",
            "77  N1 PIC 9(3)P(4).",
            "77  N2 PIC PP99 VALUE .0012.",
            "77  N3 PIC SP(8)9 VALUE .000000001.",
            "77  N4 PIC S99P VALUE +990.",
            "77  N6 PIC P(4)9 VALUE .00001.",
            "77  N8 PIC 9(2)P(2) COMP VALUE 4500.",
            "77  N9 PIC SVPP9 VALUE -.003.",
            "77  D18 PIC 9(9)V9(9).",
            "77  E1 PIC Z(8)9.9(9).",
            "77  R PIC S9(9)V9(9).",
            "01  G.",
            "    05 GP PIC 9(3)P(4).",
            "    05 GQ PIC PP99.",
            "77  B1 PIC 9(2)P(7) COMP.",
            "PROCEDURE DIVISION.",
            "    DISPLAY \"C77=\" C77 \" D77=\" D77.",
            "    DISPLAY \"A77=\" A77 \" B77=\" B77.",
            "    MOVE \"ABCD\" TO B77.",
            "    DISPLAY \"A77=\" A77 \" B77=\" B77.",
            "    MOVE -123456 TO D77.",
            "    DISPLAY \"C77=\" C77 \" D77=\" D77.",
            "    DISPLAY \"N2=\" N2 \" N3=\" N3 \" N6=\" N6 \" N9=\" N9.",
            "    MOVE N4 TO D18. DISPLAY \"N4=\" D18.",
            "    MOVE N8 TO D18. DISPLAY \"N8=\" D18.",
            "    MOVE 8880000 TO N1.",
            "    MOVE N1 TO D18. DISPLAY \"N1=\" D18.",
            "    MOVE N2 TO D18. DISPLAY \"N2=\" D18.",
            "    MOVE N3 TO D18. DISPLAY \"N3=\" D18.",
            "    MOVE N1 TO E1. DISPLAY \"N1E=\" E1.",
            "    MOVE N2 TO E1. DISPLAY \"N2E=\" E1.",
            "    MOVE \"123\" TO N1. MOVE N1 TO D18. DISPLAY \"XN1=\" D18.",
            "    MOVE \"45\" TO N2. DISPLAY \"XN2=\" N2.",
            "    MOVE 1234567 TO N1. MOVE N1 TO D18. DISPLAY \"N1=\" D18.",
            "    MOVE 0.12345 TO N2. DISPLAY \"N2=\" N2.",
            "    MOVE 0.0098 TO N2. DISPLAY \"N2=\" N2.",
            "    ADD 1 TO N1. MOVE N1 TO D18. DISPLAY \"N1+1=\" D18.",
            "    COMPUTE R = N1 * N2. DISPLAY \"N1*N2=\" R.",
            "    COMPUTE N1 ROUNDED = 8885000.",
            "    MOVE N1 TO D18. DISPLAY \"RND=\" D18.",
            "    COMPUTE N1 = 99999999 ON SIZE ERROR DISPLAY \"SIZE\"",
            "       NOT ON SIZE ERROR DISPLAY \"NOSIZE\".",
            "    MOVE N1 TO D18. DISPLAY \"N1=\" D18.",
            "    IF N2 POSITIVE DISPLAY \"N2 POS\".",
            "    IF N2 = 0.0098 DISPLAY \"N2 EQ\".",
            "    IF N1 = 8890000 DISPLAY \"N1 EQ\".",
            "    IF N1 > 8880001 DISPLAY \"N1 GT\".",
            "    MOVE 8880000 TO GP. MOVE .0012 TO GQ. MOVE 990000000 TO B1.",
            "    DISPLAY \"G=[\" G \"]\".",
            "    MOVE B1 TO D18. DISPLAY \"B1=\" D18.",
            "    STOP RUN."
    };

    private CobolProgramModel parse(String... lines) throws Exception {
        Path f = dir.resolve("T.cbl");
        Files.writeString(f, fixed(lines));
        Lexer lx = new Lexer(List.of(dir));
        lx.lexFile(f);
        return Parser.parse(lx, "T.cbl");
    }

    private String run(CobolProgramModel m) throws Exception {
        JavaGenerator.Result r = new JavaGenerator(m, "gen").generate();
        assertTrue(r.ok(), r.errors().toString());
        CobolProgram p = (CobolProgram) InMemoryJava.compile("gen." + r.className(), r.source()).getDeclaredConstructor().newInstance();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        Cob.out = new PrintStream(bos, true, StandardCharsets.ISO_8859_1);
        try {
            p.call(p.parmAreas(null));
        } finally {
            Cob.out.flush();
        }
        return bos.toString(StandardCharsets.ISO_8859_1);
    }

    @Test
    void picturePAndLevel77RedefinesMatchGnuCobol() throws Exception {
        CobolProgramModel m = parse(PROGRAM);
        assertTrue(m.diagnostics.isEmpty(), m.diagnostics.toString());
        // GnuCOBOL FUNCTION LENGTH: G 5, B1 1 (BINARY 크기는 P 를 뺀 자릿수로 정한다)
        assertEquals(5, m.roots.stream().filter(d -> "G".equals(d.name)).findFirst().orElseThrow().length);
        assertEquals(1, m.roots.stream().filter(d -> "B1".equals(d.name)).findFirst().orElseThrow().length);
        assertEquals(
                "C77=-001.500 D77=-001500\n" +
                "A77=1234 B77=1234\n" +
                "A77=A CD B77=ABCD\n" +
                "C77=-123.456 D77=-123456\n" +
                "N2=.0012 N3=+.000000001 N6=.00001 N9=-.003\n" +
                "N4=000000990.000000000\n" +
                "N8=000004500.000000000\n" +
                "N1=008880000.000000000\n" +
                "N2=000000000.001200000\n" +
                "N3=000000000.000000001\n" +
                "N1E=  8880000.000000000\n" +
                "N2E=        0.001200000\n" +
                "XN1=000000000.000000000\n" +
                "XN2=.0000\n" +
                "N1=001230000.000000000\n" +
                "N2=.0034\n" +
                "N2=.0098\n" +
                "N1+1=001230000.000000000\n" +
                "N1*N2=+000012054.000000000\n" +
                "RND=008890000.000000000\n" +
                "SIZE\n" +
                "N1=008890000.000000000\n" +
                "N2 POS\n" +
                "N2 EQ\n" +
                "N1 EQ\n" +
                "N1 GT\n" +
                "G=[88812]\n" +
                "B1=990000000.000000000\n",
                run(m));
    }

    /** NIST NC250A IF--TEST-106: ALL 리터럴은 상대 항목 길이로 반복·자른 뒤 비교한다 (GnuCOBOL 3.1.2 실측). */
    @Test
    void allLiteralComparesAtTheOtherOperandsLength() throws Exception {
        CobolProgramModel m = parse("IDENTIFICATION DIVISION.", "PROGRAM-ID. PALL.", "DATA DIVISION.", "WORKING-STORAGE SECTION.", "01  D1 PIC 9 VALUE 0.", "01  X1 PIC X VALUE \"1\".", "01  X3 PIC X(3) VALUE \"ABA\".", "01  X5 PIC X(5) VALUE \"ABAB \".", "PROCEDURE DIVISION.", "    IF ALL \"00\" NOT > D1 DISPLAY \"T1 Y\" ELSE DISPLAY \"T1 N\".", "    IF ALL \"00\" = D1 DISPLAY \"T2 Y\" ELSE DISPLAY \"T2 N\".", "    IF ALL \"12\" = X1 DISPLAY \"T3 Y\" ELSE DISPLAY \"T3 N\".", "    IF X3 = ALL \"AB\" DISPLAY \"T4 Y\" ELSE DISPLAY \"T4 N\".", "    IF X5 = ALL \"AB\" DISPLAY \"T5 Y\" ELSE DISPLAY \"T5 N\".", "    IF X5 < ALL \"AB\" DISPLAY \"T6 Y\" ELSE DISPLAY \"T6 N\".", "    IF ALL \"13\" > X1 DISPLAY \"T7 Y\" ELSE DISPLAY \"T7 N\".", "    STOP RUN.");
        assertEquals("T1 Y\nT2 Y\nT3 Y\nT4 Y\nT5 N\nT6 Y\nT7 N\n", run(m));
    }

    @Test
    void scaleOfP() {
        assertEquals(-4, Pic.parse("9(3)P(4)").scale());
        assertEquals(3, Pic.parse("9(3)P(4)").digits());
        assertEquals(4, Pic.parse("PP99").scale());
        assertEquals(9, Pic.parse("SP(8)9").scale());
        assertEquals(1, Pic.parse("SP(8)9").digits());
        assertEquals(3, Pic.parse("SVPP9").scale());
        assertEquals(2, Pic.parse("S99P").displayLength(), "P 는 저장 자리가 없다");
        assertEquals(Pic.Category.NUMERIC, Pic.parse("99P(6)").category());
        assertTrue(Pic.parse("99P(6)").scaled());
        assertFalse(Pic.parse("S9(4)V99").scaled());
    }

    @Test
    void level77RedefinesSharesStorage() throws Exception {
        CobolProgramModel m = parse("IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "77 A PIC 9(4) VALUE 1234.", "77 B REDEFINES A PIC X(4).", "PROCEDURE DIVISION.", "    STOP RUN.");
        DataItem a = m.roots.stream().filter(d -> "A".equals(d.name)).findFirst().orElseThrow();
        DataItem b = m.roots.stream().filter(d -> "B".equals(d.name)).findFirst().orElseThrow();
        assertSame(a, b.redefines);
        assertSame(a, b.storageRoot);
    }

    /** GnuCOBOL 3.1.2 가 틀린 바이트를 내거나 컴파일하지 않는 P 용법은 변환을 거부한다 (조용히 다르게 동작하지 않게). */
    @Test
    void unsupportedUsesOfPAreRejected() throws Exception {
        String[] head = {"IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "77 N PIC 9(3)P(2).", "77 Q PIC PP99.", "77 K PIC S9(3)P(2) COMP-3.", "77 X PIC X(5).", "PROCEDURE DIVISION."};
        assertRejected(parse(concat(head, "    DISPLAY N.", "    STOP RUN.")), "DISPLAY of N");
        assertRejected(parse(concat(head, "    MOVE Q TO X.", "    STOP RUN.")), "to alphanumeric X");
        assertRejected(parse(concat(head, "    STOP RUN.")), "PACKED-DECIMAL");
    }

    private static void assertRejected(CobolProgramModel m, String message) {
        JavaGenerator.Result r = new JavaGenerator(m, "gen").generate();
        assertFalse(r.ok());
        assertTrue(r.errors().toString().contains(message), r.errors().toString());
    }

    private static String[] concat(String[] head, String... tail) {
        String[] all = new String[head.length + tail.length];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(tail, 0, all, head.length, tail.length);
        return all;
    }
}
