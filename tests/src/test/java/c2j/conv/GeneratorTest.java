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

class GeneratorTest {
    @TempDir
    Path dir;
    private final PrintStream original = Cob.out;

    @AfterEach
    void restore() {
        Cob.out = original;
    }

    private JavaGenerator.Result convert(String src) throws Exception {
        Path f = dir.resolve("T.cbl");
        Files.writeString(f, src);
        Lexer lx = new Lexer(List.of(dir));
        lx.lexFile(f);
        return new JavaGenerator(Parser.parse(lx, "T.cbl"), "gen").generate();
    }

    private String run(JavaGenerator.Result r) throws Exception {
        assertTrue(r.ok(), r.errors().toString());
        Class<?> c = InMemoryJava.compile("gen." + r.className(), r.source());
        CobolProgram p = (CobolProgram) c.getDeclaredConstructor().newInstance();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        Cob.out = new PrintStream(bos, true, StandardCharsets.ISO_8859_1);
        p.call(p.parmAreas(null));
        return bos.toString(StandardCharsets.ISO_8859_1);
    }

    @Test
    void convertsAndRunsArithmeticControlFlowAndStrings() throws Exception {
        String out = run(convert(fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. CALC01.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "01  BAL      PIC S9(09)V99 VALUE -234.50.",
                "01  RATE     PIC S9(04)V99 VALUE 1.50.",
                "01  INT      PIC S9(09)V99.",
                "01  TOT      PIC S9(09)V99 VALUE 0.",
                "01  I        PIC 9(02).",
                "01  CNT      PIC 9(04) COMP VALUE 0.",
                "    88 CNT-DONE VALUE 3.",
                "01  MSG      PIC X(20) VALUE SPACES.",
                "01  GRADE    PIC X.",
                "PROCEDURE DIVISION.",
                "    COMPUTE INT = (BAL * RATE) / 1200",
                "    DISPLAY 'INT=' INT",
                "    PERFORM ADD-ONE VARYING I FROM 1 BY 1 UNTIL I > 3",
                "    DISPLAY 'TOT=' TOT ' CNT=' CNT",
                "    IF CNT-DONE DISPLAY 'DONE' END-IF",
                "    STRING 'A' 'B' DELIMITED BY SIZE INTO MSG",
                "    DISPLAY '[' MSG ']'",
                "    MOVE 'B' TO GRADE",
                "    EVALUATE GRADE",
                "      WHEN 'A' DISPLAY 'TOP'",
                "      WHEN 'B' WHEN 'C' DISPLAY 'MID'",
                "      WHEN OTHER DISPLAY 'LOW'",
                "    END-EVALUATE",
                "    DIVIDE 4 INTO TOT",
                "    MULTIPLY 3 BY TOT",
                "    SUBTRACT 1 FROM TOT",
                "    DISPLAY 'TOT2=' TOT",
                "    GOBACK.",
                "ADD-ONE.",
                "    ADD I TO TOT",
                "    ADD 1 TO CNT.")));
        assertEquals(String.join("\n",
                "INT=-000000000.29",
                "TOT=+000000006.00 CNT=0003",
                "DONE",
                "[AB                  ]",
                "MID",
                "TOT2=+000000003.50",
                ""), out);
    }

    @Test
    void refusesToEmitCodeForUnsupportedConstructs() throws Exception {
        JavaGenerator.Result r = convert(fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.", "WORKING-STORAGE SECTION.",
                "01  T.", "    05 E PIC X OCCURS 5.",
                "01  AMT PIC ZZ,ZZ9.99.",
                "PROCEDURE DIVISION.",
                "MAIN-PARA.",
                "    MOVE 'A' TO E(1)",
                "    MOVE 1 TO AMT",
                "    ALTER MAIN-PARA TO PROCEED TO MAIN-PARA.",
                "    GOBACK."));
        assertFalse(r.ok());
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("[ALTER]")), r.errors().toString());
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("[OCCURS]")), r.errors().toString());
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("AMT")), r.errors().toString());
    }

    @Test
    void cliConvertReturnsExitCode2OnUnsupported() throws Exception {
        Path f = dir.resolve("BAD.cbl");
        Files.writeString(f, fixed("IDENTIFICATION DIVISION.", "PROGRAM-ID. BAD.", "PROCEDURE DIVISION.",
                "P1.", "    ALTER P1 TO PROCEED TO P1."));
        assertEquals(2, Main.convert(f, List.of(dir), dir.resolve("out"), "gen"));
        assertFalse(Files.exists(dir.resolve("out/gen/Bad.java")));
    }

    @Test
    void namesAreJavaFriendlyAndUnique() {
        assertEquals("p0000TcatbalfOpen", JavaGenerator.camel("0000-TCATBALF-OPEN"));
        assertEquals("tranCatBal", JavaGenerator.camel("TRAN-CAT-BAL"));
        assertEquals("Cbact04c", JavaGenerator.upperCamel("CBACT04C"));
        assertEquals("\"a\\\"b\\u00ff\"", JavaGenerator.javaString("a\"bÿ"));
    }

    /**
     * 같은 COBOL 은 언제나 같은 Java 가 된다. 승인 기록은 변환 Java 의 SHA-256 으로 "현재 변환본으로 검증했는지"를 가리므로,
     * 생성 순서가 객체 해시에 따라 바뀌면(88 조건 메서드 순서) 검증 실행이 전부 "이전 변환본"으로 빠진다.
     */
    @Test
    void sameSourceAlwaysGeneratesTheSameJava() throws Exception {
        Path cd = Path.of("vendor/carddemo/app");
        String first = null;
        for (int i = 0; i < 8; i++) {
            Lexer lx = new Lexer(List.of(cd.resolve("cpy")));
            lx.lexFile(cd.resolve("cbl/CBSTM03B.CBL"));
            String src = new JavaGenerator(Parser.parse(lx, "CBSTM03B.CBL"), "carddemo.batch").generate().source();
            if (first == null) {
                first = src;
            } else {
                assertEquals(first, src, "generation " + i + " differs");
            }
        }
    }
}
