package c2j.conv;

import c2j.rt.Cob;
import c2j.rt.CobOptions;
import c2j.rt.CobolProgram;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 컴파일 옵션 (docs/spec/compile-options.md CO-02). harness/probes/options/variants.tsv 의 (프로브, 변형, 옵션) 마다
 * 같은 옵션으로 변환한 Java 출력이 그 옵션에 해당하는 GnuCOBOL 플래그로 컴파일한 원본 출력과 바이트 단위로 같다.
 * 정답: scripts/probe-options.sh
 */
class OptionsProbeTest {
    static final Path PROBES = Path.of("harness/probes/options");
    static final Path GOLDEN = Path.of("test-data/golden/probes/options");
    private final PrintStream original = Cob.out;

    @AfterEach
    void restore() {
        Cob.out = original;
        CobOptions.use(CobOptions.GNUCOBOL);
    }

    static String run(String source, String fileName, String options) throws Exception {
        Path tmp = Files.createTempDirectory("opt");
        Path cbl = tmp.resolve(fileName);
        Files.writeString(cbl, source, StandardCharsets.UTF_8);
        Lexer lx = new Lexer(List.of(tmp));
        lx.lexFile(cbl);
        CompileOptions o = CompileOptions.parse(options);
        JavaGenerator.Result r = new JavaGenerator(Parser.parse(lx, fileName, o), "gen").generate();
        assertTrue(r.ok(), r.errors().toString());
        CobolProgram p = (CobolProgram) InMemoryJava.compile("gen." + r.className(), r.source())
                .getDeclaredConstructor().newInstance();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        Cob.out = new PrintStream(bos, true, StandardCharsets.ISO_8859_1);
        try {
            p.call(p.parmAreas(null));
        } finally {
            CobOptions.use(CobOptions.GNUCOBOL);
        }
        Cob.out.flush();
        return bos.toString(StandardCharsets.ISO_8859_1);
    }

    record Variant(String probe, String variant, String options) {
    }

    static List<Variant> variants() throws Exception {
        List<Variant> v = new ArrayList<>();
        for (String line : Files.readAllLines(PROBES.resolve("variants.tsv"), StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] f = line.split("\t", -1);
            v.add(new Variant(f[0], f[1], f.length > 2 ? f[2] : ""));
        }
        return v;
    }

    @TestFactory
    Stream<DynamicTest> probesMatchGnuCobolWithSameOptions() throws Exception {
        List<Variant> vs = variants();
        assertTrue(vs.size() >= 10, "variants.tsv");
        return vs.stream().map(v -> DynamicTest.dynamicTest(v.probe() + "." + v.variant() + " [" + v.options() + "]", () -> {
            String expected = Files.readString(GOLDEN.resolve(v.probe() + "." + v.variant() + ".txt"), StandardCharsets.ISO_8859_1);
            String src = Files.readString(PROBES.resolve(v.probe() + ".cbl"), StandardCharsets.UTF_8);
            assertEquals(expected, run(src, v.probe() + ".cbl", v.options()));
        }));
    }

    /** COLLATE=EBCDIC 옵션 = 소스의 PROGRAM COLLATING SEQUENCE IS <EBCDIC 알파벳> (같은 원본 정답). */
    @Test
    void collateOptionEqualsSourceClause() throws Exception {
        String expected = Files.readString(GOLDEN.resolve("COLL.source.txt"), StandardCharsets.ISO_8859_1);
        String src = Files.readString(PROBES.resolve("COLL.cbl"), StandardCharsets.UTF_8);
        String noClause = src.replaceAll("(?m)^.*(COLLATING SEQUENCE|ALPHABET EB).*\\R", "");
        assertFalse(noClause.contains("COLLATING"));
        assertEquals(expected, run(noClause, "COLL.cbl", "COLLATE=EBCDIC"));
        assertNotEquals(expected, run(noClause, "COLL.cbl", ""), "without the option the order is ASCII");
    }
}
