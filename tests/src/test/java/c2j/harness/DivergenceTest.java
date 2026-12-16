package c2j.harness;

import c2j.conv.CobolProgramModel;
import c2j.conv.CompileOptions;
import c2j.conv.CoverageMap;
import c2j.conv.JavaGenerator;
import c2j.conv.Lexer;
import c2j.conv.Parser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 처음 갈라진 곳: 원본·변환본이 실행한 원본 문장 순서를 맞춘다. */
class DivergenceTest {
    @TempDir
    Path tmp;

    CobolProgramModel model() throws Exception {
        Path f = tmp.resolve("T.cbl");
        Files.writeString(f, CoverageTest.SRC);
        Lexer lx = new Lexer(List.of());
        lx.lexFile(f);
        return Parser.parse(lx, "T.cbl", CompileOptions.DEFAULT);
    }

    static String java(String... steps) {
        StringBuilder sb = new StringBuilder();
        for (String s : steps) {
            String[] p = s.split(":");
            sb.append("T.cbl\t").append(p[0]).append('\t').append(p[1]).append('\n');
        }
        return sb.toString();
    }

    @Test
    @SuppressWarnings("unchecked")
    void findsTheFirstStatementWhereThePathsSplit() throws Exception {
        Coverage.Map_ m = Coverage.parseMap(CoverageMap.build(model()));
        List<Divergence.Step> cobol = Divergence.cobolSteps(new BufferedReader(new StringReader(CoverageTest.TRACE)), "T", "T.cbl");
        // 변환본은 IF N > 5 를 참으로 판정해 10행 DISPLAY 로 갔다
        List<Divergence.Step> java = Divergence.javaSteps(new BufferedReader(new StringReader(
                java("8:PERFORM", "24:ADD", "24:ADD", "9:IF", "10:DISPLAY", "14:EVALUATE", "16:DISPLAY", "19:IF", "20:CONTINUE", "22:STOP"))));
        Map<String, Object> d = Divergence.compute(m, cobol, java, null);
        assertEquals(false, d.get("pathSame"));
        assertEquals(5, d.get("index"));
        assertEquals(12, ((Map<String, Object>) d.get("cobol")).get("line"));
        assertEquals(10, ((Map<String, Object>) d.get("java")).get("line"));
        assertEquals(9, ((Map<String, Object>) d.get("last")).get("line"));
        assertEquals("MAIN-PARA", d.get("paragraph"));
        assertEquals(4, ((List<?>) d.get("context")).size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void samePathPointsAtTheStatementThatWroteTheFirstDifferentRecord() throws Exception {
        Coverage.Map_ m = Coverage.parseMap(CoverageMap.build(model()));
        List<Divergence.Step> cobol = Divergence.cobolSteps(new BufferedReader(new StringReader(CoverageTest.TRACE)), "T", "T.cbl");
        List<Divergence.Step> java = Divergence.javaSteps(new BufferedReader(new StringReader(
                java("8:PERFORM", "24:ADD", "24:ADD", "9:IF", "12:DISPLAY", "14:EVALUATE", "16:DISPLAY", "19:IF", "20:CONTINUE", "22:STOP"))));
        Map<String, Object> first = Divergence.firstDiff("""
                {"artifacts":[{"file":"rc.txt","same":false,"diffRecord":1},{"file":"SYSOUT.txt","recLen":0,"same":false,"diffRecord":2,"detail":"x"}]}""");
        Map<String, Object> d = Divergence.compute(m, cobol, java, first);
        assertEquals(true, d.get("pathSame"));
        Map<String, Object> p = (Map<String, Object>) d.get("producer");
        assertEquals(16, p.get("line"), "the 2nd line of SYSOUT comes from the 2nd DISPLAY executed");
        assertEquals("MAIN-PARA", p.get("paragraph"));
    }

    @Test
    void javaRunThatStopsEarlyIsReportedAtItsEnd() throws Exception {
        Coverage.Map_ m = Coverage.parseMap(CoverageMap.build(model()));
        List<Divergence.Step> cobol = Divergence.cobolSteps(new BufferedReader(new StringReader(CoverageTest.TRACE)), "T", "T.cbl");
        Map<String, Object> d = Divergence.compute(m, cobol, Divergence.javaSteps(new BufferedReader(new StringReader(java("8:PERFORM", "24:ADD")))), null);
        assertEquals(3, d.get("index"));
        assertNull(d.get("java"));
    }

    @Test
    void traceCallsAreOnlyInTheTracedBuild() throws Exception {
        CobolProgramModel m = model();
        String plain = new JavaGenerator(m, "p").generate().source();
        String traced = new JavaGenerator(model(), "p").traced(true).generate().source();
        assertFalse(plain.contains("Trace.at("), "delivered Java has no trace calls");
        assertTrue(traced.contains("Trace.at(\"T.cbl\", 9, \"IF\");"), traced);
    }
}
