package c2j.conv;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** 정적 위험 규칙: 각 규칙이 걸리는 구문과 걸리지 않는 구문, 점수 계산. */
class RiskRulesTest {
    static final String SRC = """
                   IDENTIFICATION DIVISION.
                   PROGRAM-ID. RISKY.
                   ENVIRONMENT DIVISION.
                   INPUT-OUTPUT SECTION.
                   FILE-CONTROL.
                       SELECT IN-FILE ASSIGN TO INFILE
                           ORGANIZATION IS SEQUENTIAL.
                   DATA DIVISION.
                   FILE SECTION.
                   FD IN-FILE.
                   01 IN-REC PIC X(10).
                   WORKING-STORAGE SECTION.
                   01 BIG        PIC S9(7)V99 VALUE 0.
                   01 SMALL      PIC 9(3)V9   VALUE 0.
                   01 SAME-SIZE  PIC S9(7)V99 VALUE 0.
                   01 LONG-TEXT  PIC X(20)    VALUE SPACES.
                   01 SHORT-TEXT PIC X(5)     VALUE SPACES.
                   01 BIN        PIC S9(4) COMP VALUE 0.
                   01 NOVAL      PIC 9(3).
                   01 AMT-ED     PIC ZZZ9.99.
                   01 ALT REDEFINES LONG-TEXT PIC 9(18).
                   01 STAMP      PIC X(21) VALUE SPACES.
                   01 K          PIC 9 VALUE 1.
                   PROCEDURE DIVISION.
                   MAIN-PARA.
                       MOVE BIG TO SMALL
                       MOVE BIG TO SAME-SIZE
                       MOVE LONG-TEXT TO SHORT-TEXT
                       MOVE SHORT-TEXT TO LONG-TEXT
                       MOVE LONG-TEXT TO BIG
                       MOVE BIG TO AMT-ED
                       COMPUTE SMALL = BIG / 3
                       COMPUTE SAME-SIZE ROUNDED = BIG / 3
                           ON SIZE ERROR MOVE 0 TO SAME-SIZE
                       END-COMPUTE
                       MOVE FUNCTION CURRENT-DATE TO STAMP
                       OPEN INPUT IN-FILE
                       READ IN-FILE
                       CLOSE IN-FILE
                       PERFORM P1 THRU P2
                       GO TO P3 P4 DEPENDING ON K
                       STOP RUN.
                   P1.
                       ADD 1 TO BIN.
                   P2.
                       EXIT.
                   P3.
                       STOP RUN.
                   P4.
                       STOP RUN.
                   P9.
                       DISPLAY 'NEVER'.
            """;

    @TempDir
    Path tmp;

    List<RiskRules.Finding> findings() throws Exception {
        Path f = tmp.resolve("RISKY.cbl");
        Files.writeString(f, SRC);
        Lexer lx = new Lexer(List.of());
        lx.lexFile(f);
        CobolProgramModel m = Parser.parse(lx, "RISKY.cbl", CompileOptions.DEFAULT);
        assertTrue(m.diagnostics.isEmpty(), m.diagnostics.toString());
        return RiskRules.check(m);
    }

    @Test
    void flagsTheConstructsThatDivergeAndOnlyThem() throws Exception {
        List<RiskRules.Finding> fs = findings();
        Set<String> rules = fs.stream().map(RiskRules.Finding::rule).collect(Collectors.toCollection(TreeSet::new));
        assertEquals(new TreeSet<>(List.of("AR-01", "AR-02", "AR-03", "AR-04", "CF-02", "CF-03", "CF-05", "DL-01", "DL-03",
                "DM-01", "DM-02", "DM-03", "DM-04", "DM-05", "DM-07", "EN-01", "FL-01", "FL-02")), rules, fs.toString());

        // MOVE BIG TO SMALL: 정수부 잘림·소수부 버림·부호 버림이 26행에 같이 걸린다
        assertEquals(Set.of("DM-02", "DM-03", "DM-05"), fs.stream().filter(x -> x.line() == 26).map(RiskRules.Finding::rule).collect(Collectors.toSet()));
        assertTrue(fs.stream().noneMatch(x -> x.line() == 27), "same-size MOVE is not a risk");
        assertTrue(fs.stream().noneMatch(x -> x.line() == 29), "short → long text pads, it does not truncate");
        // ON SIZE ERROR·ROUNDED 가 있는 COMPUTE 는 나눗셈 규칙에 걸리지 않는다
        assertTrue(fs.stream().noneMatch(x -> x.line() == 33), fs.toString());
        // P1·P2 는 THRU 범위, P3·P4 는 GO TO 대상, P9 만 참조가 없다
        assertEquals(List.of("문단 P9 을 가리키는 PERFORM·GO TO 가 없습니다"),
                fs.stream().filter(x -> x.rule().equals("CF-05")).map(RiskRules.Finding::message).toList());
    }

    @Test
    void scoreCapsEachRuleAndGradesTheProgram() throws Exception {
        Map<String, Object> s = RiskRules.summary(findings());
        assertEquals("high", s.get("grade"));
        assertTrue(((Number) s.get("high")).intValue() >= 3, s.toString());

        List<RiskRules.Finding> many = java.util.Collections.nCopies(9,
                new RiskRules.Finding("DL-03", RiskRules.Severity.low, "X.cbl", 1, "x"));
        assertEquals(5, RiskRules.summary(many).get("score"), "one rule adds at most 5 findings to the score");
        assertEquals("low", RiskRules.summary(many).get("grade"));
        assertEquals(0, RiskRules.summary(List.of()).get("score"));
    }

    @Test
    void catalogHasUniqueIdsAndExplanations() {
        assertTrue(RiskRules.RULES.size() >= 20, "20~30 rules as planned");
        assertEquals(RiskRules.RULES.size(), RiskRules.RULES.stream().map(RiskRules.Rule::id).distinct().count());
        assertTrue(RiskRules.RULES.stream().allMatch(r -> !r.title().isBlank() && r.why().length() > 10));
    }
}
