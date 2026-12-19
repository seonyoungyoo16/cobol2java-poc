package c2j.conv;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** NIST COBOL85 회귀: 묶음 나누기(EXEC85 기본 설정), 변환본 변환·컴파일·실행, 변환기 보강(PICTURE IS·키 표기 진단). */
class NistTest {
    @TempDir
    Path tmp;

    /** 고정 형식 한 줄: 1-6 일련번호, 7 표시, 8-72 본문, 73-80 식별. */
    static String fixed(String seq, char ind, String body) {
        String s = seq + ind + body;
        return String.format("%-72s", s) + "NIST4.2 ";
    }

    @Test
    void lineFollowsExec85Defaults() {
        assertEquals(' ', Nist.line(fixed("000100", 'Y', "    DISPLAY 'A'.")).charAt(6), "선택 문자 Y 는 넣는다");
        assertEquals('*', Nist.line(fixed("000100", 'P', "    DISPLAY 'A'.")).charAt(6), "선택하지 않은 문자 P 는 주석");
        assertEquals('D', Nist.line(fixed("000100", 'D', "    DISPLAY 'A'.")).charAt(6), "디버그 줄은 그대로");
        String sc = Nist.line(fixed("003600", ' ', "    XXXXX082."));
        assertTrue(sc.startsWith("003600     IBM-370 ."), sc);
        assertEquals(80, sc.length(), "열 위치를 지킨다");
        assertTrue(Nist.line(fixed("004200", ' ', "    XXXXX055.")).contains("XXXXX055"), "파일 이름 자리는 그대로");
    }

    @Test
    void splitReadsHeadersRolesCopybooksAndData() throws Exception {
        String val = String.join("\n",
                "CCVS85  VERSION 4.0",
                "*HEADER,COBOL,EXEC85",
                fixed("000100", ' ', "IDENTIFICATION DIVISION."),
                "*END-OF,EXEC85",
                "*HEADER,CLBRY,KP001",
                fixed("000100", ' ', "    05 KP-A PIC X."),
                "*END-OF,KP001",
                "*HEADER,COBOL,IC901A",
                fixed("000100", ' ', "IDENTIFICATION DIVISION."),
                fixed("000200", 'P', "    SELECT RAW-DATA ASSIGN TO XXXXX062."),
                "*END-OF,IC901A",
                "*HEADER,COBOL,IC901A,SUBRTN,IC902A",
                fixed("000100", ' ', "IDENTIFICATION DIVISION."),
                "*END-OF,IC902A",
                "*HEADER,COBOL,SQ901A                                                  TES00010",
                fixed("000100", ' ', "IDENTIFICATION DIVISION."),
                "*END-OF,SQ901A",
                "*HEADER,COBOL,SQ901A,SUBPRG,SQ902A",
                fixed("000100", ' ', "IDENTIFICATION DIVISION."),
                "*END-OF,SQ902A",
                "*HEADER,DATA*,SQ901A",
                "ABC   ",
                "*END-OF,SQ901A",
                "");
        Path f = tmp.resolve("newcob.val");
        Files.writeString(f, val, StandardCharsets.ISO_8859_1);
        List<Nist.Prog> ps = Nist.split(f, tmp.resolve("src"));
        assertEquals(List.of(
                new Nist.Prog("IC901A", "IC", "MAIN", "IC901A", false),
                new Nist.Prog("IC902A", "IC", "SUB", "IC901A", false),
                new Nist.Prog("SQ901A", "SQ", "MAIN", "SQ901A", true),
                new Nist.Prog("SQ902A", "SQ", "STEP", "SQ901A", false)), ps, "EXEC85 는 빼고 헤더로 역할을 정한다");
        assertTrue(Files.exists(tmp.resolve("src/copy/KP001.cpy")));
        assertEquals("ABC\n", Files.readString(tmp.resolve("src/data/SQ901A.txt"), StandardCharsets.ISO_8859_1),
                "입력 데이터는 80열 채움 공백만 지운다 (ACCEPT 가 다시 채운다)");
        String ic = Files.readString(tmp.resolve("src/IC/IC901A.cbl"), StandardCharsets.ISO_8859_1);
        assertTrue(ic.contains("000200*    SELECT RAW-DATA"), ic);
        assertEquals(ps, Nist.readPrograms(tmp.resolve("src")), "programs.tsv 로 다시 읽는다");
    }

    static final String PROG = """
                   IDENTIFICATION DIVISION.
                   PROGRAM-ID. %s.
                   ENVIRONMENT DIVISION.
                   INPUT-OUTPUT SECTION.
                   FILE-CONTROL.
                       SELECT PRINT-FILE ASSIGN TO XXXXX055.
                   DATA DIVISION.
                   FILE SECTION.
                   FD  PRINT-FILE.
                   01  PRINT-REC PICTURE IS X(20).
                   WORKING-STORAGE SECTION.
                   01  MULT1 PICTURE IS 999V99 VALUE IS 80.12.
                   01  MULT3 PICTURE IS $$99.99.
                   PROCEDURE DIVISION.
                   P1.
                       OPEN OUTPUT PRINT-FILE
                       MOVE MULT1 TO MULT3
                       MOVE MULT3 TO PRINT-REC
                       %s
                       CLOSE PRINT-FILE
                       STOP RUN.
            """;

    @Test
    void pictureIsAndCurrencyAreParsed() throws Exception {
        Path f = tmp.resolve("NC901A.cbl");
        Files.writeString(f, PROG.formatted("NC901A", "WRITE PRINT-REC"));
        Lexer lx = new Lexer(List.of());
        lx.lexFile(f);
        CobolProgramModel m = Parser.parse(lx, "NC901A.cbl", CompileOptions.DEFAULT);
        JavaGenerator.Result r = new JavaGenerator(m, "nist.nc").generate();
        assertTrue(r.ok(), String.valueOf(r.errors()));
    }

    @Test
    void unreadableRecordKeyIsDiagnosedNotCrashed() throws Exception {
        Path f = tmp.resolve("IX901A.cbl");
        Files.writeString(f, """
                       IDENTIFICATION DIVISION.
                       PROGRAM-ID. IX901A.
                       ENVIRONMENT DIVISION.
                       INPUT-OUTPUT SECTION.
                       FILE-CONTROL.
                           SELECT IX-FS2 ASSIGN TO XXXXX025
                               ORGANIZATION IS INDEXED
                               ACCESS SEQUENTIAL
                               RECORD  IX-FS2-KEY.
                       DATA DIVISION.
                       FILE SECTION.
                       FD  IX-FS2.
                       01  IX-REC.
                           05 IX-FS2-KEY PIC X(4).
                           05 FILLER     PIC X(6).
                       PROCEDURE DIVISION.
                       P1.
                           STOP RUN.
                """);
        Lexer lx = new Lexer(List.of());
        lx.lexFile(f);
        CobolProgramModel m = Parser.parse(lx, "IX901A.cbl", CompileOptions.DEFAULT);
        JavaGenerator.Result r = new JavaGenerator(m, "nist.ix").generate();
        assertFalse(r.ok());
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("RECORD KEY of file IX-FS2")), String.valueOf(r.errors()));
    }

    /** 통합: 나눈 묶음 → 변환·컴파일·실행. 거부되는 프로그램은 진단을, 실행된 프로그램은 인쇄 파일·종료 코드를 남긴다. */
    @Test
    void runJavaConvertsCompilesAndRunsAJob() throws Exception {
        Path src = tmp.resolve("src");
        Files.createDirectories(src.resolve("NC"));
        Files.createDirectories(src.resolve("copy"));
        Files.writeString(src.resolve("NC/NC901A.cbl"), PROG.formatted("NC901A", "WRITE PRINT-REC"));
        Files.writeString(src.resolve("NC/NC902A.cbl"), PROG.formatted("NC902A", "WRITE PRINT-REC AFTER ADVANCING 1 LINE"));
        Files.writeString(src.resolve("NC/NC903A.cbl"), PROG.formatted("NC903A", "DISPLAY PRINT-REC WITH NO ADVANCING"));
        Files.writeString(src.resolve("programs.tsv"), "program\tmodule\trole\tparent\tdata\n"
                + "NC901A\tNC\tMAIN\tNC901A\t-\nNC902A\tNC\tMAIN\tNC902A\t-\nNC903A\tNC\tMAIN\tNC903A\t-\n");
        Path out = tmp.resolve("java");
        assertEquals(0, Nist.runJava(src, out, Path.of("build/runtime"), Set.of("NC"), "2026-12-05 09:30:15", 2));
        assertEquals("RAN", Files.readString(out.resolve("NC/NC901A/status.txt")).trim());
        assertEquals("0", Files.readString(out.resolve("NC/NC901A/run/NC901A.rc")).trim());
        assertTrue(Files.readString(out.resolve("NC/NC901A/run/NC901A.prt"), StandardCharsets.ISO_8859_1).contains("$80.12"),
                "인쇄 파일을 단계 이름으로 옮겨 둔다");
        // AFTER ADVANCING 1 LINE: LF + 레코드 20바이트, CLOSE 가 줄을 끝내는 LF (GnuCOBOL 3.1.2 와 같은 바이트)
        assertEquals("RAN", Files.readString(out.resolve("NC/NC902A/status.txt")).trim());
        assertEquals("\n $80.12             \n",
                Files.readString(out.resolve("NC/NC902A/run/NC902A.prt"), StandardCharsets.ISO_8859_1));
        assertEquals("REJECTED", Files.readString(out.resolve("NC/NC903A/status.txt")).trim());
        assertTrue(Files.readString(out.resolve("NC/NC903A/convert.txt")).contains("NO ADVANCING"));
    }
}
