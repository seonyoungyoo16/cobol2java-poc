package c2j.harness;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 의도한 차이 규칙 ID-01 (TRUNC=BIN 숫자 표시 형식).
 * 원본 줄은 GnuCOBOL 3.1.2 를 -fsign=EBCDIC -fnotrunc 로 컴파일해 실제로 찍은 값, 변환본 줄은 같은 프로그램을 기본 컴파일했을 때의 값이다
 * (프로브 DISPFMT: S9(3)V99·9(3)V99·S9(5)·9(5)·S9(5)V99 COMP-3·SIGN LEADING SEPARATE·SV99, 2026-12-20).
 */
class IntendedDiffTest {
    static final String OPT = "BINSIZE=2-4-8,TRUNC=BIN,INIT=LOW";

    static final String PRETTY = String.join("\n",
            "A1 +012.34 A2 -012.34 A3 012.34",
            "A4 +00123 A5 -00123 A6 00123",
            "A7 -00045.60 A9 -001.50",
            "B1 -.25 B2 +000.00",
            "+012.34-012.34",
            "ACCT-CURR-BAL           :+0000000194.00",
            "");
    static final String NOTRUNC = String.join("\n",
            "A1 01234+ A2 01234- A3 01234",
            "A4 00123+ A5 00123- A6 00123",
            "A7 -0004560 A9 -00150",
            "B1 25- B2 00000+",
            "01234+01234-",
            "ACCT-CURR-BAL           :000000019400+",
            "");

    static byte[] b(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    @Test
    void gnuCobolNotruncDisplayIsExplainedLineByLine() {
        IntendedDiff.Explanation e = IntendedDiff.explain(OPT, "SYSOUT.txt", b(NOTRUNC), b(PRETTY));
        assertNotNull(e);
        assertEquals("ID-01", e.rule());
        assertEquals(6, e.lines(), "every differing line is counted");
        assertEquals(1, e.firstLine());
        assertEquals("A1 01234+ A2 01234- A3 01234", e.cobol());
        assertEquals("A1 +012.34 A2 -012.34 A3 012.34", e.java());
        assertEquals("docs/spec/compile-options.md", e.doc());
    }

    @Test
    void identicalLinesAroundTheDifferencesAreLeftAlone() {
        String c = "START\nCOUNT 00123\n" + NOTRUNC + "END\n";
        String j = "START\nCOUNT 00123\n" + PRETTY + "END\n";
        IntendedDiff.Explanation e = IntendedDiff.explain(OPT, "SYSOUT.txt", b(c), b(j));
        assertNotNull(e);
        assertEquals(6, e.lines());
        assertEquals(3, e.firstLine());
    }

    @Test
    void anyChangeBeyondTheDisplayFormatIsNotExplained() {
        // 숫자가 다르다 (값 차이)
        assertNull(IntendedDiff.explain(OPT, "SYSOUT.txt", b("BAL 000000019401+\n"), b("BAL +0000000194.00\n")));
        // 부호가 다르다
        assertNull(IntendedDiff.explain(OPT, "SYSOUT.txt", b("BAL 000000019400-\n"), b("BAL +0000000194.00\n")));
        // 숫자 밖의 글자가 다르다
        assertNull(IntendedDiff.explain(OPT, "SYSOUT.txt", b("BAI 000000019400+\n"), b("BAL +0000000194.00\n")));
        // 자릿수가 다르다 (BINARY 용량 자릿수 차이는 이 규칙이 아니다: -0077 → -00077)
        assertNull(IntendedDiff.explain(OPT, "SYSOUT.txt", b("A8 -00077\n"), b("A8 -0077\n")));
        // 줄 수가 다르다
        assertNull(IntendedDiff.explain(OPT, "SYSOUT.txt", b("A 01234+\nEXTRA\n"), b("A +012.34\n")));
        // 한 줄이라도 설명되지 않으면 전체를 설명하지 않는다
        assertNull(IntendedDiff.explain(OPT, "SYSOUT.txt", b(NOTRUNC + "X 1\n"), b(PRETTY + "X 2\n")));
    }

    @Test
    void appliesOnlyToTruncBinRunsAndTheDisplayOutput() {
        assertNull(IntendedDiff.explain("BINSIZE=2-4-8,INIT=LOW", "SYSOUT.txt", b(NOTRUNC), b(PRETTY)));
        assertNull(IntendedDiff.explain("", "SYSOUT.txt", b(NOTRUNC), b(PRETTY)));
        assertNull(IntendedDiff.explain(OPT, "OUTFILE.dat", b(NOTRUNC), b(PRETTY)), "data files must stay byte-identical");
        assertNull(IntendedDiff.explain(OPT, "rc.txt", b("0001+\n"), b("+0001\n")));
        assertNotNull(IntendedDiff.explain("ibm, trunc=bin", "SYSOUT.txt", b(NOTRUNC), b(PRETTY)), "case and spaces in the option list");
        assertNull(IntendedDiff.explain(OPT, "SYSOUT.txt", b(PRETTY), b(PRETTY)), "nothing to explain when equal");
    }

    @Test
    void optionsAreReadFromTheRunsOptionsFile() {
        assertEquals(OPT, IntendedDiff.optionsOf("options: " + OPT + "\ngnucobol: -fnotrunc -fbinary-size=2-4-8 -fdefaultbyte=0\n"));
        assertEquals("", IntendedDiff.optionsOf(""));
    }

    @TempDir
    Path dir;

    @Test
    void reportCarriesTheVerdictNextToTheStrictByteResult() throws Exception {
        Path c = Files.createDirectories(dir.resolve("cobol"));
        Path j = Files.createDirectories(dir.resolve("java"));
        Files.writeString(c.resolve("SYSOUT.txt"), NOTRUNC, StandardCharsets.ISO_8859_1);
        Files.writeString(j.resolve("SYSOUT.txt"), PRETTY, StandardCharsets.ISO_8859_1);
        Files.writeString(c.resolve("rc.txt"), "0\n");
        Files.writeString(j.resolve("rc.txt"), "0\n");
        List<Compare.Result> rs = List.of(Compare.compare(c.resolve("SYSOUT.txt"), j.resolve("SYSOUT.txt"), 0),
                Compare.compare(c.resolve("rc.txt"), j.resolve("rc.txt"), 0));
        IntendedDiff.Explanation e = IntendedDiff.explain(OPT, "SYSOUT.txt", b(NOTRUNC), b(PRETTY));
        Map<String, IntendedDiff.Explanation> intended = Map.of("SYSOUT.txt", e);
        assertEquals(Compare.Verdict.INTENDED, Compare.verdict(rs, intended));
        assertEquals(Compare.Verdict.DIFF, Compare.verdict(rs, Map.of()));
        String json = Compare.json("P/opt", false, rs, intended, OPT);
        assertTrue(json.contains("\"allSame\":false,\"verdict\":\"INTENDED\",\"options\":\"" + OPT + "\""), json);
        assertTrue(json.contains("\"same\":false"), "the byte result is kept");
        assertTrue(json.contains("\"intended\":{\"rule\":\"ID-01\",\"title\":\"TRUNC=BIN 숫자 표시 형식\""), json);
        assertTrue(json.contains("\"lines\":6,\"firstLine\":1"), json);
        // 종료 코드 차이는 어떤 규칙으로도 설명하지 않는다
        Files.writeString(j.resolve("rc.txt"), "4\n");
        List<Compare.Result> rc = List.of(rs.get(0), Compare.compare(c.resolve("rc.txt"), j.resolve("rc.txt"), 0));
        assertEquals(Compare.Verdict.DIFF, Compare.verdict(rc, intended));
        // 예전 호출(규칙 없음)은 SAME·DIFF 만 쓴다
        assertTrue(Compare.json("P/old", false, rs).contains("\"verdict\":\"DIFF\""));
    }
}
