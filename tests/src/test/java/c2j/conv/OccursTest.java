package c2j.conv;

import c2j.rt.Cob;
import c2j.rt.CobolProgram;
import c2j.rt.CobolRuntimeException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static c2j.conv.ParserTest.fixed;
import static org.junit.jupiter.api.Assertions.*;

/**
 * OCCURS (고정 길이 표). 규칙 ID 는 docs/spec/occurs.md 와 같다.
 * 정답은 harness/probes/occurs/*.cbl 을 GnuCOBOL 3.1.2 로 실행한 출력 (scripts/probe.sh occurs).
 */
class OccursTest {
    static final Path PROBES = Path.of("harness/probes/occurs");
    static final Path GOLDEN = Path.of("test-data/golden/probes/occurs");
    @TempDir
    Path dir;
    private final PrintStream original = Cob.out;

    @AfterEach
    void restore() {
        Cob.out = original;
    }

    private static JavaGenerator.Result convert(Path cbl, Path copyDir) throws Exception {
        Lexer lx = new Lexer(List.of(copyDir));
        lx.lexFile(cbl);
        return new JavaGenerator(Parser.parse(lx, cbl.getFileName().toString()), "gen").generate();
    }

    private JavaGenerator.Result convert(String src) throws Exception {
        Path f = dir.resolve("T" + System.nanoTime() + ".cbl");
        Files.writeString(f, src);
        return convert(f, dir);
    }

    private static String run(JavaGenerator.Result r) throws Exception {
        assertTrue(r.ok(), r.errors().toString());
        CobolProgram p = (CobolProgram) InMemoryJava.compile("gen." + r.className(), r.source())
                .getDeclaredConstructor().newInstance();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        Cob.out = new PrintStream(bos, true, StandardCharsets.ISO_8859_1);
        p.call(p.parmAreas(null));
        return bos.toString(StandardCharsets.ISO_8859_1);
    }

    /** OC-03 ~ OC-12: 프로브마다 변환 Java 출력이 GnuCOBOL 출력과 바이트 단위로 같다. */
    @TestFactory
    Stream<DynamicTest> probesMatchGnuCobol() throws Exception {
        List<Path> probes;
        try (Stream<Path> s = Files.list(PROBES)) {
            probes = s.filter(p -> p.toString().endsWith(".cbl")).sorted().toList();
        }
        assertEquals(5, probes.size(), "OCC01..OCC05");
        return probes.stream().map(p -> DynamicTest.dynamicTest(p.getFileName().toString(), () -> {
            String name = p.getFileName().toString().replace(".cbl", ".txt");
            String expected = Files.readString(GOLDEN.resolve(name), StandardCharsets.ISO_8859_1);
            assertEquals(expected, run(convert(p, PROBES)));
        }));
    }

    private static final String HEAD = String.join("\n", "IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "DATA DIVISION.",
            "WORKING-STORAGE SECTION.");

    private static String prog(String... lines) {
        String[] all = new String[lines.length + 1];
        all[0] = HEAD;
        System.arraycopy(lines, 0, all, 1, lines.length);
        return fixed(String.join("\n", all).split("\n"));
    }

    private static void assertError(JavaGenerator.Result r, String text) {
        assertFalse(r.ok(), "must not convert");
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("[OCCURS]") && e.contains(text)), r.errors().toString());
    }

    @Test
    void rejectsOccursOnLevel01() throws Exception {
        assertError(convert(prog("01  T PIC X OCCURS 3.", "PROCEDURE DIVISION.", "    STOP RUN.")), "level 1");
    }

    @Test
    void rejectsZeroOccurs() throws Exception {
        assertError(convert(prog("01  G.", "    05 E PIC X OCCURS 0.", "PROCEDURE DIVISION.", "    STOP RUN.")),
                "greater than zero");
    }

    /** OC-04: 첨자 없는 표 원소 참조, 첨자 수가 차원과 다른 참조, 표가 아닌 항목의 첨자는 변환 오류. */
    @Test
    void requiresOneSubscriptPerDimension() throws Exception {
        String data = String.join("\n", "01  G.", "    05 ROW OCCURS 2.", "        10 CELL PIC X OCCURS 3.", "01  S PIC X.");
        assertError(convert(prog(data, "PROCEDURE DIVISION.", "    MOVE 'A' TO CELL.", "    STOP RUN.")),
                "CELL needs 2 subscript(s), found 0");
        assertError(convert(prog(data, "PROCEDURE DIVISION.", "    MOVE 'A' TO CELL(1).", "    STOP RUN.")),
                "CELL needs 2 subscript(s), found 1");
        assertError(convert(prog(data, "PROCEDURE DIVISION.", "    MOVE 'A' TO ROW.", "    STOP RUN.")),
                "ROW needs 1 subscript(s), found 0");
        assertTrue(convert(prog(data, "PROCEDURE DIVISION.", "    MOVE 'A' TO CELL(2 3).", "    STOP RUN.")).ok());
    }

    /** OCCURS 1 TIMES 도 표다: 첨자가 있어야 한다. */
    @Test
    void occursOnceIsStillATable() throws Exception {
        String data = String.join("\n", "01  G.", "    05 ONE PIC X(02) OCCURS 1 TIMES.");
        assertError(convert(prog(data, "PROCEDURE DIVISION.", "    MOVE 'A' TO ONE.", "    STOP RUN.")), "ONE needs 1");
        assertEquals("AB\n", run(convert(prog(data, "PROCEDURE DIVISION.", "    MOVE 'AB' TO ONE(1).",
                "    DISPLAY ONE(1).", "    STOP RUN."))));
    }

    @Test
    void occursDependingOnIsNotConvertedYet() throws Exception {
        assertError(convert(prog("01  N PIC 9 VALUE 2.", "01  G.", "    05 E PIC X OCCURS 1 TO 5 DEPENDING ON N.",
                "PROCEDURE DIVISION.", "    STOP RUN.")), "OCCURS DEPENDING ON is not supported");
    }

    /**
     * 원본과 다르게 동작하는 부분 2: 첨자가 범위를 벗어나면 다른 원소를 덮어쓰지 않고 멈춘다.
     * 2차원 표의 (2, 0) 은 주소로는 표 안이지만(SSRANGE 는 통과) 첨자가 틀렸으므로 멈춘다.
     */
    @Test
    void outOfRangeSubscriptStopsInsteadOfOverwriting() throws Exception {
        String data = String.join("\n", "01  I PIC 9(02) VALUE 0.", "01  G.", "    05 ROW OCCURS 2.",
                "        10 CELL PIC X OCCURS 3.");
        for (String bad : List.of("MOVE 4 TO I", "MOVE 0 TO I")) {
            JavaGenerator.Result r = convert(prog(data, "PROCEDURE DIVISION.", "    " + bad + ".",
                    "    MOVE 'A' TO CELL(1, I).", "    DISPLAY 'NOT HERE'.", "    STOP RUN."));
            CobolRuntimeException e = assertThrows(CobolRuntimeException.class, () -> run(r));
            assertTrue(e.getMessage().contains("subscript out of range: CELL"), e.getMessage());
        }
        JavaGenerator.Result r = convert(prog(data, "PROCEDURE DIVISION.", "    MOVE 0 TO I.",
                "    MOVE 'A' TO CELL(2, I).", "    STOP RUN."));
        assertThrows(CobolRuntimeException.class, () -> run(r));
    }
}
