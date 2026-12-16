package c2j.harness;

import c2j.conv.CobolProgramModel;
import c2j.conv.CompileOptions;
import c2j.conv.CoverageMap;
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

/** 원본 커버리지: 변환기 지도(문단·문장·분기)와 GnuCOBOL 추적을 맞춘다. */
class CoverageTest {
    static final String SRC = """
                   IDENTIFICATION DIVISION.
                   PROGRAM-ID. T.
                   DATA DIVISION.
                   WORKING-STORAGE SECTION.
                   01 N PIC 9 VALUE 0.
                   PROCEDURE DIVISION.
                   MAIN-PARA.
                       PERFORM P1 2 TIMES
                       IF N > 5
                          DISPLAY 'BIG'
                       ELSE
                          DISPLAY 'SMALL'
                       END-IF
                       EVALUATE N
                         WHEN 1 DISPLAY 'ONE'
                         WHEN 2 DISPLAY 'TWO'
                         WHEN OTHER DISPLAY 'OTHER'
                       END-EVALUATE
                       IF N = 2
                          CONTINUE
                       END-IF
                       STOP RUN.
                   P1.
                       ADD 1 TO N.
                   P9.
                       DISPLAY 'NEVER'.
            """;

    /** GnuCOBOL 3.1.2 -ftraceall 실측 모양 그대로. */
    static final String TRACE = """
            Source: '/proj/x/T.cbl'
            Program-Id:  T                    Entry: T                               Line:      6
            Program-Id:  T                Paragraph: MAIN-PARA                       Line:      7
            Program-Id:  T                           PERFORM                         Line:      8
            Program-Id:  T                Paragraph: P1                              Line:     23
            Program-Id:  T                           ADD                             Line:     24
            Program-Id:  T                Paragraph: P1                              Line:     23
            Program-Id:  T                           ADD                             Line:     24
            Program-Id:  T                           IF                              Line:      9
            Program-Id:  T                           DISPLAY                         Line:     12
            Program-Id:  T                           EVALUATE                        Line:     14
            Program-Id:  T                           WHEN                            Line:     15
            Program-Id:  T                           WHEN                            Line:     16
            Program-Id:  T                           DISPLAY                         Line:     16
            Program-Id:  T                           IF                              Line:     19
            Program-Id:  T                           CONTINUE                        Line:     20
            Program-Id:  T                           STOP RUN                        Line:     22
            Program-Id:  OTHER                       DISPLAY                         Line:     25
            """;

    @TempDir
    Path tmp;

    String map() throws Exception {
        Path f = tmp.resolve("T.cbl");
        Files.writeString(f, SRC);
        Lexer lx = new Lexer(List.of());
        lx.lexFile(f);
        CobolProgramModel m = Parser.parse(lx, "T.cbl", CompileOptions.DEFAULT);
        return CoverageMap.build(m);
    }

    @Test
    void mapListsParagraphsStatementsAndEveryBranchArm() throws Exception {
        String map = map();
        assertTrue(map.startsWith("# program\tT\n"), map);
        assertTrue(map.contains("P\tP9\tT.cbl\t25\n"), map);
        assertTrue(map.contains("B\tD1\tT.cbl\t9\tIF\t참\tT.cbl\t10\tDISPLAY\n"), map);
        assertTrue(map.contains("B\tD2\tT.cbl\t14\tEVALUATE\tWHEN OTHER\tT.cbl\t17\tDISPLAY\n"), map);
        assertTrue(map.contains("B\tD3\tT.cbl\t19\tIF\t거짓\t-\t-\t-\n"), "an IF without ELSE still has a fall-through arm: " + map);
        assertEquals(13, map.lines().filter(l -> l.startsWith("S\t")).count(), map);
    }

    @Test
    @SuppressWarnings("unchecked")
    void traceMarksTakenArmsIncludingEmptyOnes() throws Exception {
        Coverage.Map_ m = Coverage.parseMap(map());
        Coverage.Trace t = Coverage.parseTrace(new BufferedReader(new StringReader(TRACE)), "T", "T.cbl");
        Map<String, Object> c = Coverage.compute(m, t);
        Map<String, Object> p = (Map<String, Object>) c.get("paragraphs");
        assertEquals(List.of("P9"), p.get("missed"));
        Map<String, Object> s = (Map<String, Object>) c.get("statements");
        // 지나지 않은 문장: DISPLAY BIG(10), DISPLAY ONE(15), DISPLAY OTHER(17), DISPLAY NEVER(26)
        assertEquals(9, ((Number) s.get("hit")).intValue(), Coverage.json(s));
        Map<String, Object> b = (Map<String, Object>) c.get("branches");
        List<Map<String, Object>> ds = (List<Map<String, Object>>) b.get("decisions");
        assertEquals(List.of(false, true), ds.get(0).get("arms") instanceof List<?> l ? l.stream().map(a -> ((Map<String, Object>) a).get("hit")).toList() : null);
        assertEquals(List.of(false, true, false), ((List<Map<String, Object>>) ds.get(1).get("arms")).stream().map(a -> a.get("hit")).toList());
        // IF N = 2 (ELSE 없음): 참 1회, 지나감 0회
        assertEquals(List.of(true, false), ((List<Map<String, Object>>) ds.get(2).get("arms")).stream().map(a -> a.get("hit")).toList());
        assertEquals(3, ((Number) b.get("hit")).intValue());
        assertEquals(7, ((Number) b.get("total")).intValue());
        assertEquals(0, ((Number) b.get("decisionsFull")).intValue());
        assertEquals(16L, c.get("traceLines"), "another program's lines are not counted");
    }

    @Test
    @SuppressWarnings("unchecked")
    void anEmptyArmIsTakenWhenTheDecisionRanMoreOftenThanItsOtherArms() throws Exception {
        Coverage.Map_ m = Coverage.parseMap(map());
        String twice = TRACE.replace("""
                Program-Id:  T                           STOP RUN""", """
                Program-Id:  T                           IF                              Line:     19
                Program-Id:  T                           STOP RUN""");
        Map<String, Object> c = Coverage.compute(m, Coverage.parseTrace(new BufferedReader(new StringReader(twice)), "T", "T.cbl"));
        List<Map<String, Object>> ds = (List<Map<String, Object>>) ((Map<String, Object>) c.get("branches")).get("decisions");
        Map<String, Object> fall = ((List<Map<String, Object>>) ds.get(2).get("arms")).get(1);
        assertEquals(true, fall.get("hit"));
        assertEquals(1L, fall.get("count"));
    }
}
