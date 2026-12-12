package c2j.conv;

import c2j.rt.Cob;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 은행 계산 규칙 프로브 (RT-03 보강, RT-43 ROUNDED MODE, RT-44 ON SIZE ERROR).
 * 변환 Java 출력이 GnuCOBOL 3.1.2 출력(scripts/probe.sh arith)과 바이트 단위로 같다.
 */
class ArithProbeTest {
    static final Path PROBES = Path.of("harness/probes/arith");
    static final Path GOLDEN = Path.of("test-data/golden/probes/arith");
    private final PrintStream original = Cob.out;

    @AfterEach
    void restore() {
        Cob.out = original;
    }

    @TestFactory
    Stream<DynamicTest> probesMatchGnuCobol() throws Exception {
        List<Path> probes;
        try (Stream<Path> s = Files.list(PROBES)) {
            probes = s.filter(p -> p.toString().endsWith(".cbl")).sorted().toList();
        }
        assertEquals(3, probes.size());
        return probes.stream().map(p -> DynamicTest.dynamicTest(p.getFileName().toString(), () -> {
            String name = p.getFileName().toString().replace(".cbl", ".txt");
            String expected = Files.readString(GOLDEN.resolve(name), StandardCharsets.ISO_8859_1);
            assertEquals(expected, BatchProbeTest.run(p));
        }));
    }
}
