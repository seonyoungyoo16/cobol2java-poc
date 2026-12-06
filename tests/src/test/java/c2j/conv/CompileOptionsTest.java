package c2j.conv;

import c2j.rt.CobOptions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 컴파일 옵션 표기·변환기 쪽 규칙 (docs/spec/compile-options.md CO-01·CO-03·CO-04). */
class CompileOptionsTest {

    @Test
    void converterAndRuntimeReadTheSameSpec() {
        for (String spec : List.of("", "gnucobol", "ibm", "TRUNC=BIN", "ibm,TRUNC=BIN,INIT=LOW", "DISPSIGN=SEP,ZWB=N",
                "NUMPROC=PFD,ARITH=EXTEND,COLLATE=EBCDIC", "BINSIZE=2-4-8", "ibm,gnucobol")) {
            assertEquals(CobOptions.parse(spec).spec(), CompileOptions.parse(spec).spec(), spec);
        }
        assertEquals(CobOptions.GNUCOBOL.spec(), CompileOptions.DEFAULT.spec());
        assertEquals(CobOptions.IBM.spec(), CompileOptions.parse("ibm").spec());
        assertTrue(CompileOptions.parse("gnucobol").isDefault());
        assertFalse(CompileOptions.parse("ibm").isDefault());
    }

    @Test
    void invalidOptionsAreRejectedWithReason() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> CompileOptions.parse("TRUNK=BIN"));
        assertTrue(e.getMessage().contains("unknown option: TRUNK"), e.getMessage());
        e = assertThrows(IllegalArgumentException.class, () -> CompileOptions.parse("TRUNC=FULL"));
        assertTrue(e.getMessage().contains("TRUNC must be one of STD, OPT, BIN"), e.getMessage());
        e = assertThrows(IllegalArgumentException.class, () -> CompileOptions.parse("zos"));
        assertTrue(e.getMessage().contains("unknown preset"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> CobOptions.parse("BINSIZE=4"));
        assertThrows(IllegalArgumentException.class, () -> CobOptions.parse("DISPSIGN=X"));
    }

    @Test
    void gnuCobolFlagsAndUnverifiableNotes() {
        assertEquals("-fbinary-size=1-2-4-8", CompileOptions.DEFAULT.gnuCobolFlags());
        assertEquals("-fnotrunc -fbinary-size=2-4-8 -fdefaultbyte=0", CompileOptions.parse("BINSIZE=2-4-8,TRUNC=BIN,INIT=LOW").gnuCobolFlags());
        assertTrue(CompileOptions.DEFAULT.unverifiable().isEmpty());
        List<String> ibm = CompileOptions.parse("ibm").unverifiable();
        assertEquals(2, ibm.size(), ibm.toString()); // DISPSIGN=COMPAT, COLLATE=EBCDIC(KSDS)
        assertEquals(1, CompileOptions.parse("TRUNC=OPT").unverifiable().size());
    }

    private static CobolProgramModel parse(String body, String options) throws Exception {
        Path dir = Files.createTempDirectory("co");
        Path f = dir.resolve("P.cbl");
        Files.writeString(f, """
                       IDENTIFICATION DIVISION.
                       PROGRAM-ID. P.
                       DATA DIVISION.
                       WORKING-STORAGE SECTION.
                """ + body, StandardCharsets.UTF_8);
        Lexer lx = new Lexer(List.of(dir));
        lx.lexFile(f);
        return Parser.parse(lx, "P.cbl", CompileOptions.parse(options));
    }

    /** ARITH: COMPAT 는 18자리, EXTEND 는 31자리까지 (IBM Programming Guide). 넘으면 변환 거부. */
    @Test
    void arithLimitsPictureAndLiteralDigits() throws Exception {
        String body = """
                       01  BIG                 PIC S9(20) COMP-3.
                       PROCEDURE DIVISION.
                           MOVE 1234567890123456789012 TO BIG
                           STOP RUN.
                """;
        CobolProgramModel compat = parse(body, "");
        assertEquals(2, compat.diagnostics.stream().filter(d -> d.feature().equals("ARITH")).count(), compat.diagnostics.toString());
        assertFalse(new JavaGenerator(compat, "gen").generate().ok());
        CobolProgramModel extend = parse(body, "ARITH=EXTEND");
        assertTrue(extend.diagnostics.isEmpty(), extend.diagnostics.toString());
        assertTrue(new JavaGenerator(extend, "gen").generate().ok());
    }

    /** BINSIZE: 1~2자리 BINARY 크기와 뒤 항목 위치. */
    @Test
    void binsizeChangesLayout() throws Exception {
        String body = """
                       01  G.
                           05  B2              PIC 99 COMP.
                           05  T               PIC X.
                       PROCEDURE DIVISION.
                           STOP RUN.
                """;
        assertEquals(2, parse(body, "").roots.get(0).length);
        assertEquals(3, parse(body, "BINSIZE=2-4-8").roots.get(0).length);
        String gen = new JavaGenerator(parse(body, ""), "gen").generate().source();
        assertTrue(gen.contains("new BinaryField(\"B2\", "), gen);
        assertTrue(gen.contains(", 1, 2, 0, false)"), "explicit 1-byte length: " + gen);
    }

    /** 기본 옵션이면 생성 코드에 옵션 줄이 없다 (CO-01: 기존 변환 결과 그대로). */
    @Test
    void defaultOptionsEmitNothing() throws Exception {
        String body = """
                       01  A                   PIC X.
                       PROCEDURE DIVISION.
                           STOP RUN.
                """;
        assertFalse(new JavaGenerator(parse(body, ""), "gen").generate().source().contains("CobOptions"));
        String ibm = new JavaGenerator(parse(body, "ibm,TRUNC=BIN"), "gen").generate().source();
        assertTrue(ibm.contains("CobOptions.use(CobOptions.parse(\"TRUNC=BIN,BINSIZE=2-4-8,DISPSIGN=COMPAT"), ibm);
    }
}
