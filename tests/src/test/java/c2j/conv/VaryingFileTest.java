package c2j.conv;

import c2j.rt.CobolProgram;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static c2j.conv.ParserTest.fixed;
import static org.junit.jupiter.api.Assertions.*;

/**
 * FD 의 RECORD IS VARYING ... DEPENDING ON (CardDemo CBACT01C 의 VBRCFILE).
 * COBOL 소스 → 변환 → 실행 → 파일 바이트까지 확인한다. 바이트 형식은 GnuCOBOL 3.1.2 출력과 같다
 * (scripts/verify.sh CBACT01C 의 VBRCFILE.dat 비교).
 */
class VaryingFileTest {
    @TempDir
    Path dir;

    @AfterEach
    void clear() {
        System.clearProperty("dd.VOUT");
    }

    private JavaGenerator.Result convert(String organization) throws Exception {
        String src = fixed(
                "IDENTIFICATION DIVISION.", "PROGRAM-ID. V.",
                "ENVIRONMENT DIVISION.", "INPUT-OUTPUT SECTION.", "FILE-CONTROL.",
                "    SELECT VFILE ASSIGN TO VOUT", "        ORGANIZATION IS " + organization,
                "        FILE STATUS IS WS-ST.",
                "DATA DIVISION.", "FILE SECTION.",
                "FD  VFILE RECORDING MODE IS V",
                "    RECORD IS VARYING IN SIZE FROM 2 TO 6",
                "    DEPENDING ON WS-LEN.",
                "01  VREC PIC X(06).",
                "WORKING-STORAGE SECTION.",
                "01  WS-ST PIC XX.", "01  WS-LEN PIC 9(04) COMP.",
                "PROCEDURE DIVISION.",
                "    OPEN OUTPUT VFILE.",
                "    MOVE 'ABCDEF' TO VREC.", "    MOVE 2 TO WS-LEN.", "    WRITE VREC.",
                "    MOVE 6 TO WS-LEN.", "    WRITE VREC.",
                "    MOVE 7 TO WS-LEN.", "    WRITE VREC.",
                "    DISPLAY WS-ST.",
                "    GOBACK.");
        Path f = dir.resolve("V.cbl");
        Files.writeString(f, src);
        Lexer lx = new Lexer(List.of(dir));
        lx.lexFile(f);
        return new JavaGenerator(Parser.parse(lx, "V.cbl"), "gen").generate();
    }

    /** 레코드마다 길이 머리 + 그 길이만큼 쓰고, 레코드보다 긴 길이는 레코드 길이로 줄인다. CLOSE 가 없어도 내용이 남는다. */
    @Test
    void writesLengthPrefixedRecords() throws Exception {
        JavaGenerator.Result r = convert("SEQUENTIAL");
        assertTrue(r.ok(), r.errors().toString());
        assertTrue(r.source().contains(".varying(2, 6, "), r.source());
        Path out = dir.resolve("v.dat");
        System.setProperty("dd.VOUT", out.toString());
        CobolProgram p = (CobolProgram) InMemoryJava.compile("gen." + r.className(), r.source())
                .getDeclaredConstructor().newInstance();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        java.io.PrintStream original = c2j.rt.Cob.out;
        c2j.rt.Cob.out = new java.io.PrintStream(bos, true);
        try {
            p.call(p.parmAreas(null));
        } finally {
            c2j.rt.Cob.out = original;
        }
        // GnuCOBOL 3.1.2 실측: DEPENDING 값 7 은 레코드 길이 6 으로 줄여 쓰고 상태 00 (최소보다 짧을 때만 44)
        assertEquals("00", bos.toString().trim());
        byte[] expected = {0, 2, 0, 0, 'A', 'B', 0, 6, 0, 0, 'A', 'B', 'C', 'D', 'E', 'F', 0, 6, 0, 0, 'A', 'B', 'C', 'D', 'E', 'F'};
        assertArrayEquals(expected, Files.readAllBytes(out));
    }

    @Test
    void varyingLineSequentialIsNotConverted() throws Exception {
        JavaGenerator.Result r = convert("LINE SEQUENTIAL");
        assertFalse(r.ok());
        assertTrue(r.errors().stream().anyMatch(e -> e.contains("DEPENDING ON is supported only for ORGANIZATION SEQUENTIAL")), r.errors().toString());
    }
}
