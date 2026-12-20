package c2j.conv;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 분기 경계 입력: 입력 위치를 따라가 조건 상수·88 값·없는 키·쓰기 파일 키를 찾는다. */
class BoundaryGenTest {
    static final String SRC = """
                   IDENTIFICATION DIVISION.
                   PROGRAM-ID. BND.
                   ENVIRONMENT DIVISION.
                   INPUT-OUTPUT SECTION.
                   FILE-CONTROL.
                       SELECT IN-FILE ASSIGN TO INFILE
                           ORGANIZATION IS SEQUENTIAL.
                       SELECT MST-FILE ASSIGN TO MSTFILE
                           ORGANIZATION IS INDEXED ACCESS IS RANDOM
                           RECORD KEY IS MST-KEY FILE STATUS IS ST.
                       SELECT OUT-FILE ASSIGN TO OUTFILE
                           ORGANIZATION IS INDEXED ACCESS IS RANDOM
                           RECORD KEY IS OUT-KEY FILE STATUS IS ST.
                   DATA DIVISION.
                   FILE SECTION.
                   FD IN-FILE.
                   01 IN-RAW PIC X(20).
                   FD MST-FILE.
                   01 MST-REC.
                      05 MST-KEY  PIC X(4).
                      05 MST-DATA PIC X(6).
                   FD OUT-FILE.
                   01 OUT-REC.
                      05 OUT-KEY  PIC X(4).
                      05 OUT-AMT  PIC S9(5)V99.
                   WORKING-STORAGE SECTION.
                   01 ST PIC XX.
                   01 WS-IN.
                      05 WS-ID    PIC X(4).
                      05 WS-CARD  PIC X(4).
                      05 WS-AMT   PIC S9(5)V99.
                      05 WS-TYPE  PIC X(2).
                         88 TYPE-SALE   VALUE 'SA'.
                         88 TYPE-REFUND VALUE 'RF'.
                      05 FILLER   PIC X(3).
                   01 LOOKUP-KEY PIC X(4).
                   01 OUT-WS.
                      05 OW-KEY PIC X(4).
                      05 OW-AMT PIC S9(5)V99.
                   PROCEDURE DIVISION.
                   MAIN-PARA.
                       OPEN INPUT IN-FILE MST-FILE OUTPUT OUT-FILE
                       READ IN-FILE INTO WS-IN
                       MOVE WS-CARD TO LOOKUP-KEY
                       MOVE LOOKUP-KEY TO MST-KEY
                       READ MST-FILE INVALID KEY DISPLAY 'NO CARD' END-READ
                       IF WS-AMT > 100
                          DISPLAY 'BIG'
                       END-IF
                       IF TYPE-SALE
                          DISPLAY 'SALE'
                       END-IF
                       MOVE WS-ID TO OW-KEY
                       MOVE WS-AMT TO OW-AMT
                       WRITE OUT-REC FROM OUT-WS
                       STOP RUN.
            """;

    @TempDir
    Path tmp;

    CobolProgramModel model() throws Exception {
        Path f = tmp.resolve("BND.cbl");
        Files.writeString(f, SRC);
        Lexer lx = new Lexer(List.of());
        lx.lexFile(f);
        CobolProgramModel m = Parser.parse(lx, "BND.cbl", CompileOptions.DEFAULT);
        assertTrue(m.diagnostics.isEmpty(), m.diagnostics.toString());
        return m;
    }

    @Test
    void followsReadIntoAndMovesToConditionsAndKeys() throws Exception {
        List<BoundaryGen.Case> cs = BoundaryGen.generate(model(), Set.of("INFILE"));
        // WS-AMT(8..14) > 100 → 100.00 / 99.99 / 100.01, 부호 겹침 표기
        assertTrue(cs.contains(new BoundaryGen.Case("INFILE", "WS-AMT", 8, 7, "001000{", "비교 > 100 (같은 값)", "BND.cbl", 47)), cs.toString());
        assertTrue(cs.stream().anyMatch(c -> c.value().equals("000999I")), "99.99 just below");
        assertTrue(cs.stream().anyMatch(c -> c.value().equals("001000A")), "100.01 just above");
        // 88 TYPE-SALE / TYPE-REFUND 값과 어디에도 안 맞는 값
        assertEquals(List.of("SA", "RF", "  "), cs.stream().filter(c -> c.field().equals("WS-TYPE")).map(BoundaryGen.Case::value).toList());
        // WS-CARD → LOOKUP-KEY → MST-KEY: 없는 키
        BoundaryGen.Case key = cs.stream().filter(c -> c.reason().contains("없는 키")).findFirst().orElseThrow();
        assertEquals(4, key.offset());
        assertEquals("ZZZZ", key.value());
    }

    @Test
    void keysOfWrittenFilesAreMadeUnique() throws Exception {
        List<BoundaryGen.Pos> u = BoundaryGen.uniqueKeys(model(), Set.of("INFILE"));
        assertEquals(List.of(new BoundaryGen.Pos("INFILE", 0, 4)), u, "WS-ID → OW-KEY → WRITE FROM → OUT-KEY");
        assertEquals("9997", BoundaryGen.uniqueValue(4, 7));
        assertEquals("12", BoundaryGen.uniqueValue(2, 512));
    }

    @Test
    void zonedEncodingClampsToThePicture() throws Exception {
        CobolProgramModel m = model();
        DataItem amt = m.roots.stream().filter(d -> "WS-IN".equals(d.name)).findFirst().orElseThrow().children.get(2);
        assertEquals("000123M", BoundaryGen.encode(amt, new BigDecimal("-12.340")));
        assertEquals("999999I", BoundaryGen.encode(amt, new BigDecimal("123456789")), "above the PIC maximum → maximum");
        assertEquals(7, BoundaryGen.encode(amt, BigDecimal.ONE).getBytes(StandardCharsets.ISO_8859_1).length);
    }

    @Test
    void commandWritesAugmentedInputAndReasons() throws Exception {
        Path src = tmp.resolve("BND.cbl");
        Files.writeString(src, SRC);
        Path in = tmp.resolve("in.txt");
        Files.writeString(in, "A001C0010000500SA   \nA002C0020001000RF   \n");
        Path out = tmp.resolve("out");
        assertEquals(0, Main.boundary(src, List.of(), out, CompileOptions.DEFAULT, java.util.Map.of("INFILE", in)));
        List<String> lines = Files.readAllLines(out.resolve("in.txt"), StandardCharsets.ISO_8859_1);
        assertEquals("A001C0010000500SA   ", lines.get(0));
        assertTrue(lines.size() > 2);
        assertTrue(lines.subList(2, lines.size()).stream().allMatch(l -> l.length() == 20 && l.startsWith("999")), lines.toString());
        assertEquals(lines.size() - 2, lines.subList(2, lines.size()).stream().map(l -> l.substring(0, 4)).distinct().count(), "unique keys");
        String json = Files.readString(out.resolve("boundary.json"));
        assertTrue(json.contains("\"field\":\"WS-AMT\"") && json.contains("\"record\":3"), json);
    }
}
