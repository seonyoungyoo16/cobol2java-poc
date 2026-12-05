package c2j.conv;

import c2j.rt.Abend;
import c2j.rt.Cob;
import c2j.rt.CobolProgram;
import c2j.rt.tools.Repro;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 통합 테스트: 읽기 전용 CardDemo 배치 4개(CBACT02C·CBACT03C·CBCUS01C·CBTRN01C)를 변환·컴파일·실행해
 * 원본 COBOL(GnuCOBOL) 골든 SYSOUT과 바이트 비교한다. 골든과 입력, 파일 명세(files.tsv)는 scripts/verify.sh 산출물이다.
 */
class ReadOnlyBatchGoldenTest {
    static final Path CD = Path.of("vendor/carddemo/app");
    static final Path GOLDEN = Path.of("test-data/golden");

    @TempDir
    Path work;
    private final PrintStream original = Cob.out;
    private final List<String> ddProps = new ArrayList<>();
    private TimeZone savedTz;
    private boolean abended;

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
        ddProps.forEach(System::clearProperty);
    }

    static String convertedSource(String program) throws Exception {
        Lexer lx = new Lexer(List.of(CD.resolve("cpy")));
        lx.lexFile(CD.resolve("cbl/" + program + ".cbl"));
        CobolProgramModel m = Parser.parse(lx, program + ".cbl");
        JavaGenerator.Result r = new JavaGenerator(m, "carddemo.batch").generate();
        assertTrue(r.ok(), r.errors().toString());
        return r.source();
    }

    /** files.tsv대로 입력 파일을 준비하고 변환본을 실행해 SYSOUT 바이트를 돌려준다. */
    byte[] runConverted(String program, String source, String dataset) throws Exception {
        Path g = GOLDEN.resolve(program).resolve(dataset);
        Path missingFile = g.resolve("missing.txt");
        List<String> missing = Files.exists(missingFile) ? List.of(Files.readString(missingFile).trim().split("\\s+")) : List.of();
        for (String line : Files.readAllLines(g.resolve("files.tsv"))) {
            if (line.isBlank()) {
                continue;
            }
            String[] f = line.split("\t");
            String assign = f[1];
            String org = f[2];
            Path target;
            if (missing.contains(assign)) {
                target = work.resolve(assign + ".missing"); // 실행 직전에 지운 파일: 열면 상태 35
            } else if (org.equals("INDEXED")) {
                target = work.resolve(assign + ".ksds");
                List<String> args = new ArrayList<>(List.of(g.resolve("input/" + assign + ".txt").toString(),
                        target.toString(), f[4], f[5].split(":")[0], f[5].split(":")[1]));
                if (!f[6].equals("-")) {
                    args.addAll(Arrays.asList(f[6].split(",")));
                }
                Repro.main(args.toArray(String[]::new));
            } else {
                target = g.resolve("input/" + assign + ".dat");
            }
            System.setProperty("dd." + assign, target.toString());
            ddProps.add("dd." + assign);
        }
        Class<?> c = InMemoryJava.compile("carddemo.batch." + JavaGenerator.upperCamel(program), source);
        ByteArrayOutputStream sysout = new ByteArrayOutputStream();
        Cob.out = new PrintStream(sysout, true, StandardCharsets.ISO_8859_1);
        CobolProgram p = (CobolProgram) c.getDeclaredConstructor().newInstance();
        try {
            p.call();
        } catch (Abend a) {
            abended = true;
        }
        return sysout.toByteArray();
    }

    @ParameterizedTest(name = "{0} / {1}")
    @CsvSource({"CBACT02C, carddemo", "CBACT03C, carddemo", "CBACT03C, edge", "CBCUS01C, carddemo",
            "CBTRN01C, carddemo", "CBTRN01C, edge", "CBTRN01C, trn-empty", "CBTRN01C, trn-one", "CBTRN01C, trn-bytes",
            "CBTRN01C, missing-custfile"})
    void convertedProgramReproducesOriginalSysoutByteForByte(String program, String dataset) throws Exception {
        byte[] got = runConverted(program, convertedSource(program), dataset);
        Path g = GOLDEN.resolve(program).resolve(dataset);
        String rc = Files.readString(g.resolve("rc.txt")).trim();
        assertTrue(rc.equals("0") || rc.equals("16"), "original return code " + rc);
        assertEquals(rc.equals("16"), abended, "ABEND (return code 16) must match the original");
        assertArrayEquals(Files.readAllBytes(g.resolve("SYSOUT.txt")), got, "SYSOUT differs");
    }

    /** 대조 실험: 교차참조 조회 실패 표시(MOVE 4)를 지운 변환본은 경계 데이터 골든과 달라야 한다. */
    @Test
    void comparisonDetectsLostInvalidKeyHandling() throws Exception {
        String src = convertedSource("CBTRN01C");
        String mutated = src.replace("Cob.move(N_4, wsXrefReadStatus);", "Cob.move(N_0, wsXrefReadStatus);");
        assertNotEquals(src, mutated, "mutation point not found in generated code");
        byte[] got = runConverted("CBTRN01C", mutated, "edge");
        assertFalse(Arrays.equals(Files.readAllBytes(GOLDEN.resolve("CBTRN01C/edge/SYSOUT.txt")), got),
                "skipping the INVALID KEY status must change SYSOUT");
    }
}
