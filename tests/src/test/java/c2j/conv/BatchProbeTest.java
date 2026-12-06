package c2j.conv;

import c2j.rt.Cob;
import c2j.rt.CobolProgram;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R-01 배치 보강 구문 (docs/runtime-rules.md RT-32 이후). 프로브마다 변환 Java 출력이 GnuCOBOL 3.1.2 출력과 바이트 단위로 같다.
 * 정답은 harness/probes/batch/*.cbl 을 원본으로 실행한 출력 (scripts/probe.sh batch).
 */
class BatchProbeTest {
    static final Path PROBES = Path.of("harness/probes/batch");
    static final Path GOLDEN = Path.of("test-data/golden/probes/batch");
    private final PrintStream original = Cob.out;

    @AfterEach
    void restore() {
        Cob.out = original;
    }

    static String run(Path cbl) throws Exception {
        Lexer lx = new Lexer(List.of(cbl.getParent()));
        lx.lexFile(cbl);
        JavaGenerator.Result r = new JavaGenerator(Parser.parse(lx, cbl.getFileName().toString()), "gen").generate();
        assertTrue(r.ok(), r.errors().toString());
        CobolProgram p = (CobolProgram) InMemoryJava.compile("gen." + r.className(), r.source())
                .getDeclaredConstructor().newInstance();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        Cob.out = new PrintStream(bos, true, StandardCharsets.ISO_8859_1);
        p.call(p.parmAreas(null));
        Cob.out.flush();
        return bos.toString(StandardCharsets.ISO_8859_1);
    }

    @TestFactory
    Stream<DynamicTest> probesMatchGnuCobol() throws Exception {
        List<Path> probes;
        try (Stream<Path> s = Files.list(PROBES)) {
            probes = s.filter(p -> p.toString().endsWith(".cbl")).sorted().toList();
        }
        assertFalse(probes.isEmpty());
        return probes.stream().map(p -> DynamicTest.dynamicTest(p.getFileName().toString(), () -> {
            String name = p.getFileName().toString().replace(".cbl", ".txt");
            String expected = Files.readString(GOLDEN.resolve(name), StandardCharsets.ISO_8859_1);
            assertEquals(expected, run(p));
        }));
    }
}
