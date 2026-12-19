package c2j.conv;

import c2j.rt.CobolProgram;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static c2j.conv.ParserTest.fixed;
import static org.junit.jupiter.api.Assertions.*;

/**
 * WRITE … BEFORE/AFTER ADVANCING (docs/spec/write-advancing.md).
 * 기댓값은 c2j-gnucobol:3 (GnuCOBOL 3.1.2, -fsign=EBCDIC -fassign-clause=external) 로 같은 프로그램을 실행해 얻은 파일 바이트다.
 */
class WriteAdvancingTest {
    @TempDir
    Path dir;

    @AfterEach
    void clear() {
        System.clearProperty("dd.SEQOUT");
        System.clearProperty("dd.LSOUT");
    }

    /** SEQF(ORGANIZATION SEQUENTIAL) 와 LSF(LINE SEQUENTIAL) 에 같은 WRITE 를 차례로 하고 닫는다. 레코드는 PIC X(len). */
    private JavaGenerator.Result convert(int len, String... body) throws Exception {
        List<String> src = new ArrayList<>(List.of(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. ADV.",
                "ENVIRONMENT DIVISION.", "CONFIGURATION SECTION.", "SPECIAL-NAMES.",
                "    C01 IS TOP-OF-PAGE", "    C02 IS CHANNEL-2.",
                "INPUT-OUTPUT SECTION.", "FILE-CONTROL.",
                "    SELECT SEQF ASSIGN TO SEQOUT.",
                "    SELECT LSF ASSIGN TO LSOUT ORGANIZATION LINE SEQUENTIAL.",
                "DATA DIVISION.", "FILE SECTION.",
                "FD  SEQF.", "01  SREC PIC X(" + len + ").",
                "FD  LSF.", "01  LREC PIC X(" + len + ").",
                "WORKING-STORAGE SECTION.",
                "01  N PIC S99 VALUE 3.", "01  Z PIC 9 VALUE 0.", "01  NEG PIC S99 VALUE -2.",
                "PROCEDURE DIVISION.",
                "    OPEN OUTPUT SEQF LSF."));
        src.addAll(List.of(body));
        src.addAll(List.of("    CLOSE SEQF LSF.", "    GOBACK."));
        Path f = dir.resolve("ADV.cbl");
        Files.writeString(f, fixed(src.toArray(String[]::new)));
        Lexer lx = new Lexer(List.of(dir));
        lx.lexFile(f);
        return new JavaGenerator(Parser.parse(lx, "ADV.cbl"), "gen").generate();
    }

    /** 값 v 를 두 파일에 같은 ADVANCING 으로 쓰는 COBOL 문장들. */
    private static String[] w(String v, String adv) {
        return new String[]{"    MOVE \"" + v + "\" TO SREC LREC.", "    WRITE SREC " + adv + ".", "    WRITE LREC " + adv + "."};
    }

    private static String[] concat(String[]... parts) {
        List<String> all = new ArrayList<>();
        for (String[] p : parts) {
            all.addAll(List.of(p));
        }
        return all.toArray(String[]::new);
    }

    /** 변환·컴파일·실행하고 {순차 파일 바이트, 줄 순차 파일 바이트}. */
    private String[] run(int len, String[]... writes) throws Exception {
        JavaGenerator.Result r = convert(len, concat(writes));
        assertTrue(r.ok(), r.errors().toString());
        Path seq = dir.resolve("seq.out");
        Path ls = dir.resolve("ls.out");
        System.setProperty("dd.SEQOUT", seq.toString());
        System.setProperty("dd.LSOUT", ls.toString());
        CobolProgram p = (CobolProgram) InMemoryJava.compile("gen." + r.className(), r.source())
                .getDeclaredConstructor().newInstance();
        p.call(p.parmAreas(null));
        return new String[]{Files.readString(seq, StandardCharsets.ISO_8859_1), Files.readString(ls, StandardCharsets.ISO_8859_1)};
    }

    /** AFTER/BEFORE × n LINES(리터럴·식별자·0)·PAGE·C01 니모닉, ADVANCING 없는 WRITE 와 섞기, LINES 생략. */
    @Test
    void linesAndPageMatchGnuCobol() throws Exception {
        String[] out = run(8,
                w("A1", "AFTER ADVANCING 1 LINE"),
                w("A2", "AFTER ADVANCING 2 LINES"),
                w("P", "AFTER ADVANCING PAGE"),
                w("B1", "BEFORE ADVANCING 1 LINE"),
                w("B0", "BEFORE ADVANCING 0 LINES"),
                w("BN", "BEFORE ADVANCING N LINES"),
                w("BP", "BEFORE ADVANCING PAGE"),
                w("A0", "AFTER ADVANCING Z LINES"),
                w("TP", "AFTER ADVANCING TOP-OF-PAGE"),
                w("PL", ""),
                w("AL", "AFTER 1"));
        assertEquals("\nA1      " + "\n\nA2      " + "\fP       " + "B1      \n" + "B0      \r" + "BN      \n\n\n"
                + "BP      \f" + "\rA0      " + "\fTP      " + "PL      " + "\nAL      " + "\n", out[0]);
        assertEquals("\nA1" + "\n\nA2" + "\fP" + "B1\n" + "B0\r" + "BN\n\n\n" + "BP\f" + "\rA0" + "\fTP" + "PL\n" + "\nAL" + "\n",
                out[1]);
    }

    /** CLOSE 는 AFTER 로 쓴 줄이 BEFORE 로 끝나지 않았을 때만 LF 를 더한다. 줄 순차의 ADVANCING 없는 WRITE 는 줄을 끝낸다. */
    @Test
    void closeEndsLineLeftOpenByAfter() throws Exception {
        String[] afterThenPlain = run(4, w("X", "AFTER 1"), w("Y", ""));
        assertEquals("\nX   Y   \n", afterThenPlain[0]);
        assertEquals("\nXY\n", afterThenPlain[1]);

        String[] beforeOnly = run(4, w("X", "BEFORE 1"));
        assertEquals("X   \n", beforeOnly[0]);
        assertEquals("X\n", beforeOnly[1]);

        String[] mixed = run(4, w("X", ""), w("Y", "AFTER 1"), w("Z", "BEFORE 1"), w("Q", ""));
        assertEquals("X   \nY   Z   \nQ   ", mixed[0]);
        assertEquals("X\n\nYZ\nQ\n", mixed[1]);
    }

    /** 음수 줄 수: cobc 가 AFTER_LINES + n 으로 더해 LINES 비트가 꺼진다 → 아무것도 쓰지 않지만 AFTER/BEFORE 효과는 남는다. */
    @Test
    void negativeCountFollowsCobWriteBits() throws Exception {
        String[] out = run(4, w("X", "AFTER NEG"), w("Y", "BEFORE NEG"));
        assertEquals("X   Y   ", out[0]);
        assertEquals("XY", out[1]);
    }

    /** OPEN 은 남은 줄 상태를 지운다: CLOSE 후 EXTEND 로 다시 열어도 CLOSE 마다 한 번만 LF. */
    @Test
    void reopenStartsClean() throws Exception {
        String[] out = run(4, w("X", "AFTER 1"),
                new String[]{"    CLOSE SEQF LSF.", "    OPEN EXTEND SEQF LSF."},
                w("Y", "AFTER 1"));
        assertEquals("\nX   \n\nY   \n", out[0]);
        assertEquals("\nX\n\nY\n", out[1]);
    }

    /** GnuCOBOL 이 z/OS 와 다르게 처리하는 C02~C12·CSP 니모닉은 조용히 바꾸지 않고 거부한다. */
    @Test
    void channelOtherThanC01IsRejected() throws Exception {
        JavaGenerator.Result r = convert(4, w("X", "AFTER ADVANCING CHANNEL-2"));
        assertFalse(r.ok());
        assertTrue(r.errors().toString().contains("only C01"), r.errors().toString());
    }

    @Test
    void linageAndEndOfPageAreRejected() throws Exception {
        Path f = dir.resolve("LIN.cbl");
        Files.writeString(f, fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. LIN.",
                "ENVIRONMENT DIVISION.", "INPUT-OUTPUT SECTION.", "FILE-CONTROL.",
                "    SELECT PF ASSIGN TO PRT.",
                "DATA DIVISION.", "FILE SECTION.",
                "FD  PF LINAGE IS 10 LINES.", "01  PREC PIC X(4).",
                "PROCEDURE DIVISION.",
                "    OPEN OUTPUT PF.",
                "    WRITE PREC AFTER ADVANCING 1 LINE",
                "        AT END-OF-PAGE DISPLAY 'EOP'",
                "    END-WRITE.",
                "    CLOSE PF.", "    GOBACK."));
        Lexer lx = new Lexer(List.of(dir));
        lx.lexFile(f);
        CobolProgramModel m = Parser.parse(lx, "LIN.cbl");
        List<String> features = m.diagnostics.stream().map(CobolProgramModel.Diagnostic::feature).toList();
        assertTrue(features.contains("LINAGE"), m.diagnostics.toString());
        assertTrue(m.diagnostics.stream().anyMatch(d -> d.message().contains("END-OF-PAGE")), m.diagnostics.toString());
    }

    @Test
    void generatedCallAddsCountLikeCobc() throws Exception {
        JavaGenerator.Result r = convert(4, concat(w("X", "BEFORE ADVANCING N LINES"), w("Y", "AFTER PAGE")));
        assertTrue(r.ok(), r.errors().toString());
        assertTrue(r.source().contains(".write(SequentialFile.BEFORE_LINES + ("), r.source());
        assertTrue(r.source().contains(".write(SequentialFile.AFTER_PAGE)"), r.source());
    }
}
