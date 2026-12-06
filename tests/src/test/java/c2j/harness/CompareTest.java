package c2j.harness;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 산출물 비교: 파일이 한쪽에만 없으면 DIFF, 양쪽 모두 없으면 같은 결과. */
class CompareTest {
    @TempDir
    Path dir;

    @Test
    void absentOnBothSidesIsSameButOneSideIsDiff() throws Exception {
        Path a = dir.resolve("cobol.dat");
        Path b = dir.resolve("java.dat");
        Compare.Result both = Compare.compare(a, b, 0);
        assertTrue(both.same());
        Files.writeString(b, "");
        Compare.Result one = Compare.compare(a, b, 0);
        assertFalse(one.same(), "created only on the Java side");
        Files.writeString(a, "");
        assertTrue(Compare.compare(a, b, 0).same());
        Files.writeString(a, "x\n");
        assertFalse(Compare.compare(a, b, 0).same());
    }
}
