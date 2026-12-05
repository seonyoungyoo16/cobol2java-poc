package c2j.conv;

import c2j.rt.Cob;
import c2j.rt.CobolProgram;
import c2j.rt.tools.Repro;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 통합 테스트: 실제 CardDemo CBACT04C 소스 → 변환기 → 컴파일 → 실행 → 원본 COBOL(GnuCOBOL) 골든 산출물과 바이트 비교.
 * 골든 파일은 scripts/equivalence.sh 로 원본을 Docker에서 실행해 만든 것이다 (test-data/golden/README.md).
 */
class Cbact04cGoldenTest {
    static final Path CD = Path.of("vendor/carddemo/app");
    static final Path GOLDEN = Path.of("test-data/golden");

    @TempDir
    Path work;
    private final PrintStream original = Cob.out;
    private TimeZone savedTz;

    @BeforeEach
    void setUp() {
        savedTz = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        System.setProperty("c2j.fixedTime", "2026-12-05 09:30:15");
    }

    @AfterEach
    void tearDown() {
        Cob.out = original;
        TimeZone.setDefault(savedTz);
        System.clearProperty("c2j.fixedTime");
        for (String dd : List.of("TCATBALF", "XREFFILE", "DISCGRP", "ACCTFILE", "TRANSACT")) {
            System.clearProperty("dd." + dd);
        }
    }

    static String convertedSource() throws Exception {
        Lexer lx = new Lexer(List.of(CD.resolve("cpy")));
        lx.lexFile(CD.resolve("cbl/CBACT04C.cbl"));
        CobolProgramModel m = Parser.parse(lx, "CBACT04C.cbl");
        JavaGenerator.Result r = new JavaGenerator(m, "carddemo.batch").generate();
        assertTrue(r.ok(), r.errors().toString());
        return r.source();
    }

    /** 변환본을 실행하고 {SYSOUT, TRANSACT, ACCTFILE} 바이트를 돌려준다. */
    byte[][] runConverted(String source, String dataset) throws Exception {
        Class<?> c = InMemoryJava.compile("carddemo.batch.Cbact04c", source);
        Path in = GOLDEN.resolve(dataset).resolve("input");
        Repro.main(new String[]{in.resolve("tcatbal.txt").toString(), work.resolve("tcatbal.ksds").toString(), "50", "0", "17"});
        Repro.main(new String[]{in.resolve("cardxref.txt").toString(), work.resolve("xref.ksds").toString(), "50", "0", "16", "25:11"});
        Repro.main(new String[]{in.resolve("discgrp.txt").toString(), work.resolve("discgrp.ksds").toString(), "50", "0", "16"});
        Repro.main(new String[]{in.resolve("acctdata.txt").toString(), work.resolve("acct.ksds").toString(), "300", "0", "11"});
        System.setProperty("dd.TCATBALF", work.resolve("tcatbal.ksds").toString());
        System.setProperty("dd.XREFFILE", work.resolve("xref.ksds").toString());
        System.setProperty("dd.DISCGRP", work.resolve("discgrp.ksds").toString());
        System.setProperty("dd.ACCTFILE", work.resolve("acct.ksds").toString());
        System.setProperty("dd.TRANSACT", work.resolve("TRANSACT.dat").toString());
        ByteArrayOutputStream sysout = new ByteArrayOutputStream();
        Cob.out = new PrintStream(sysout, true, StandardCharsets.ISO_8859_1);
        CobolProgram p = (CobolProgram) c.getDeclaredConstructor().newInstance();
        p.call(p.parmAreas("2022071800"));
        return new byte[][]{sysout.toByteArray(), Files.readAllBytes(work.resolve("TRANSACT.dat")),
                Files.readAllBytes(work.resolve("acct.ksds"))};
    }

    @ParameterizedTest
    @ValueSource(strings = {"carddemo", "edge"})
    void convertedProgramReproducesOriginalCobolOutputByteForByte(String dataset) throws Exception {
        byte[][] got = runConverted(convertedSource(), dataset);
        Path g = GOLDEN.resolve(dataset);
        assertArrayEquals(Files.readAllBytes(g.resolve("SYSOUT.txt")), got[0], "SYSOUT differs");
        assertArrayEquals(Files.readAllBytes(g.resolve("TRANSACT.dat")), got[1], "TRANSACT differs");
        assertArrayEquals(Files.readAllBytes(g.resolve("ACCTFILE.dat")), got[2], "ACCTFILE differs");
    }

    /** 대조 실험: 이자 계산을 반올림(ROUNDED)으로 바꾼 변환본은 골든과 달라야 한다 → 비교가 의미 있는 차이를 잡는다는 증거. */
    @Test
    void comparisonDetectsASemanticChange() throws Exception {
        String src = convertedSource();
        String mutated = src.replace("Cob.compute(wsMonthlyInt, Cob.div(Cob.v(tranCatBal).multiply(Cob.v(disIntRate)), N_1200), false);",
                "Cob.compute(wsMonthlyInt, Cob.div(Cob.v(tranCatBal).multiply(Cob.v(disIntRate)), N_1200), true);");
        assertNotEquals(src, mutated, "mutation point not found in generated code");
        byte[][] got = runConverted(mutated, "edge");
        assertFalse(Arrays.equals(Files.readAllBytes(GOLDEN.resolve("edge/TRANSACT.dat")), got[1]),
                "a rounding change must be visible in TRANSACT");
    }
}
