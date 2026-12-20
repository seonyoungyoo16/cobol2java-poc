package c2j.conv;

import c2j.rt.Cob;
import c2j.rt.CobolProgram;
import c2j.rt.tools.CodePage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 통합 테스트: 은행 이자 계산 샘플 samples/bankint/INTCALC (COMP-3·EBCDIC·ROUNDED MODE·ON SIZE ERROR).
 * EBCDIC 원장 → 카피북 레이아웃 → ASCII → 변환 Java 실행 → 원본 COBOL(GnuCOBOL 3.1.2) 골든과 바이트 비교 → EBCDIC 결과 비교.
 * 골든은 scripts/bankint.sh 로 원본을 Docker 에서 실행해 만든 것이다 (test-data/golden/README.md).
 */
class BankIntGoldenTest {
    static final Path APP = Path.of("samples/bankint");
    static final Path GOLDEN = Path.of("test-data/golden/INTCALC");
    static final Charset IBM037 = Charset.forName("IBM037");

    @TempDir
    Path work;
    private final PrintStream original = Cob.out;

    @AfterEach
    void tearDown() {
        Cob.out = original;
        System.clearProperty("dd.ACCTMAST");
        System.clearProperty("dd.INTRSLT");
    }

    static String convertedSource() throws Exception {
        Lexer lx = new Lexer(List.of(APP.resolve("cpy")));
        lx.lexFile(APP.resolve("cbl/INTCALC.cbl"));
        JavaGenerator.Result r = new JavaGenerator(Parser.parse(lx, "INTCALC.cbl"), "bank").generate();
        assertTrue(r.ok(), r.errors().toString());
        return r.source();
    }

    /** 카피북에서 뽑은 레이아웃 (Main layout 과 같은 결과). */
    List<CodePage.Field> layout(String assign) throws Exception {
        Path dir = work.resolve("layout");
        assertEquals(0, Main.layout(APP.resolve("cbl/INTCALC.cbl"), List.of(APP.resolve("cpy")), dir, CompileOptions.DEFAULT));
        return CodePage.readLayout(dir.resolve(assign + ".layout.tsv"));
    }

    /** 데이터셋의 EBCDIC 코드 페이지: codepage 파일(예: "IBM933 MS949")이 없으면 IBM037. */
    static Charset[] codepage(Path ds) throws Exception {
        Path f = ds.resolve("codepage");
        if (!Files.exists(f)) {
            return new Charset[]{IBM037, StandardCharsets.ISO_8859_1};
        }
        String[] c = Files.readString(f).trim().split("\\s+");
        return new Charset[]{Charset.forName(c[0]), Charset.forName(c[1])};
    }

    static byte[] convert(boolean toAscii, List<CodePage.Field> layout, byte[] in) {
        return convert(toAscii, layout, new Charset[]{IBM037, StandardCharsets.ISO_8859_1}, in);
    }

    static byte[] convert(boolean toAscii, List<CodePage.Field> layout, Charset[] cp, byte[] in) {
        byte[] out = new byte[in.length];
        CodePage.Result r = CodePage.convert(toAscii, layout, cp[0], cp[1], in, out);
        assertEquals(List.of(), r.issues());
        return out;
    }

    /** 변환본 실행: {SYSOUT, INTRSLT, rc}. */
    byte[][] run(String source, byte[] asciiInput) throws Exception {
        Path in = work.resolve("ACCTMAST.dat");
        Files.write(in, asciiInput);
        Path out = work.resolve("INTRSLT.dat");
        System.setProperty("dd.ACCTMAST", in.toString());
        System.setProperty("dd.INTRSLT", out.toString());
        Class<?> c = InMemoryJava.compile("bank.Intcalc", source);
        ByteArrayOutputStream sysout = new ByteArrayOutputStream();
        Cob.out = new PrintStream(sysout, true, StandardCharsets.ISO_8859_1);
        CobolProgram p = (CobolProgram) c.getDeclaredConstructor().newInstance();
        p.call(p.parmAreas(null));
        Cob.out.flush();
        return new byte[][]{sysout.toByteArray(), Files.readAllBytes(out),
                String.valueOf(Cob.returnCode()).getBytes(StandardCharsets.US_ASCII)};
    }

    @Test
    void layoutComesFromCopybook() throws Exception {
        List<CodePage.Field> acct = layout("ACCTMAST");
        assertEquals(68, CodePage.recordLength(acct));
        assertEquals(new CodePage.Field("AR-BALANCE", 34, 8, 'P', true), acct.get(3));
        assertEquals(new CodePage.Field("AR-DAYS", 47, 3, 'Z', false), acct.get(5));
        assertEquals(new CodePage.Field("AR-FEE", 50, 7, 'Z', true), acct.get(6));
        assertEquals(64, CodePage.recordLength(layout("INTRSLT")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"boundary", "random", "empty", "korean"})
    void ebcdicLedgerToJavaReproducesOriginalCobolByteForByte(String dataset) throws Exception {
        Path ds = APP.resolve("datasets").resolve(dataset);
        Path g = GOLDEN.resolve(dataset);
        Charset[] cp = codepage(ds);
        // 1) EBCDIC → ASCII 가 독립 구현(Python 코덱·니블 계산, 한국어는 glibc iconv) 기대본과 같고, 되돌리면 원래 원장이다
        byte[] ledger = Files.readAllBytes(ds.resolve("acctmast.ebc"));
        List<CodePage.Field> al = layout("ACCTMAST");
        byte[] ascii = convert(true, al, cp, ledger);
        assertArrayEquals(Files.readAllBytes(ds.resolve("acctmast.expected")), ascii, "EBCDIC → ASCII differs");
        assertArrayEquals(ledger, convert(false, al, cp, ascii), "ledger round trip differs");
        // 2) 변환 Java 의 SYSOUT·결과 파일·rc 가 원본 COBOL 과 같다
        byte[][] got = run(convertedSource(), ascii);
        assertArrayEquals(Files.readAllBytes(g.resolve("SYSOUT.txt")), got[0], "SYSOUT differs");
        assertArrayEquals(Files.readAllBytes(g.resolve("INTRSLT.dat")), got[1], "INTRSLT differs");
        assertEquals(Files.readString(g.resolve("rc.txt")).trim(), new String(got[2], StandardCharsets.US_ASCII));
        // 3) 결과를 EBCDIC 로 바꾸면 원본 결과의 EBCDIC 본과 같고, 다시 ASCII 로 되돌리면 원래 바이트
        List<CodePage.Field> rl = layout("INTRSLT");
        byte[] ebc = convert(false, rl, cp, got[1]);
        assertArrayEquals(Files.readAllBytes(g.resolve("intrslt.ebc")), ebc, "EBCDIC result differs");
        assertArrayEquals(got[1], convert(true, rl, cp, ebc), "round trip differs");
    }

    /** 대조 실험: 은행가 반올림(NEAREST-EVEN)을 사사오입으로 바꾼 변환본은 골든과 달라야 한다. */
    @Test
    void roundingModeMutationIsDetected() throws Exception {
        String src = convertedSource();
        String mutated = src.replace("java.math.RoundingMode.HALF_EVEN", "java.math.RoundingMode.HALF_UP");
        assertNotEquals(src, mutated, "mutation point not found in generated code");
        Path ds = APP.resolve("datasets/boundary");
        byte[] ascii = convert(true, layout("ACCTMAST"), Files.readAllBytes(ds.resolve("acctmast.ebc")));
        byte[][] got = run(mutated, ascii);
        assertFalse(java.util.Arrays.equals(Files.readAllBytes(GOLDEN.resolve("boundary/INTRSLT.dat")), got[1]));
    }

    /** 대조 실험: SIZE ERROR 판정을 끈(항상 저장) 변환본은 골든과 달라야 한다. */
    @Test
    void sizeErrorMutationIsDetected() throws Exception {
        String src = convertedSource();
        String mutated = src.replace("Cob.sizeCompute(", "sizeOff(")
                .replaceFirst("\\{", "{ static boolean sizeOff(c2j.rt.NumericField t, java.math.BigDecimal v, "
                        + "java.math.RoundingMode m) { if (v != null) { c2j.rt.Cob.compute(t, v, m); } return v == null; }");
        assertNotEquals(src, mutated);
        Path ds = APP.resolve("datasets/boundary");
        byte[] ascii = convert(true, layout("ACCTMAST"), Files.readAllBytes(ds.resolve("acctmast.ebc")));
        byte[][] got = run(mutated, ascii);
        assertFalse(java.util.Arrays.equals(Files.readAllBytes(GOLDEN.resolve("boundary/SYSOUT.txt")), got[0]));
    }
}
