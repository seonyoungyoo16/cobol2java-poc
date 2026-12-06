package c2j.conv;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * F-07 인벤토리 막힘 유형: 미지원 구문 / 플랫폼 종속 / 원본 결함.
 * 프로그램 상태는 가장 무거운 유형을 따른다 (원본 결함 > 플랫폼 종속 > 미지원 구문).
 */
class InventoryBlockerTest {
    static final Path CBL = Path.of("vendor/carddemo/app/cbl");
    static final List<Path> CPY = List.of(Path.of("vendor/carddemo/app/cpy"));

    @TempDir
    Path tmp;

    private Inventory.Entry analyze(String name, String procedureAndData) throws Exception {
        Path f = tmp.resolve(name + ".cbl");
        Files.writeString(f, procedureAndData.replace("@ID", name));
        return Inventory.analyze(f, List.of(tmp));
    }

    private static final String HEAD = """
                   IDENTIFICATION DIVISION.
                   PROGRAM-ID. @ID.
            """;

    @Test
    void classifiesErrorLinesByFeatureTag() {
        assertEquals(Inventory.Blocker.PLATFORM, Inventory.classify("A.cbl:1 [PLATFORM] SET ADDRESS OF"));
        assertEquals(Inventory.Blocker.DEFECT, Inventory.classify("A.cbl:1 [DEFECT] RECORD KEY X"));
        assertEquals(Inventory.Blocker.UNSUPPORTED, Inventory.classify("A.cbl:1 [ALTER] ALTER is not supported yet"));
    }

    @Test
    void cleanProgramIsConvertible() throws Exception {
        Inventory.Entry e = analyze("OKPROG", HEAD + """
                   PROCEDURE DIVISION.
                       DISPLAY 'OK'
                       GOBACK.
            """);
        assertNull(e.blocker());
        assertEquals("변환 가능", e.status());
    }

    @Test
    void setAddressOfIsPlatformDependent() throws Exception {
        Inventory.Entry e = analyze("PTRPROG", HEAD + """
                   DATA DIVISION.
                   WORKING-STORAGE SECTION.
                   01  P1                  USAGE POINTER.
                   01  P2                  USAGE POINTER.
                   LINKAGE SECTION.
                   01  BLK                 PIC X(10).
                   PROCEDURE DIVISION.
                       SET ADDRESS OF BLK TO P1
                       SET P2 TO P1
                       GOBACK.
            """);
        assertEquals(2, e.convertErrors().size(), e.convertErrors().toString());
        assertTrue(e.convertErrors().stream().allMatch(x -> x.contains("[PLATFORM]")), e.convertErrors().toString());
        assertEquals(Inventory.Blocker.PLATFORM, e.blocker());
        assertEquals("플랫폼 종속", e.status());
    }

    @Test
    void recordKeyOutsideTheRecordIsSourceDefectAndOutranksOthers() throws Exception {
        Inventory.Entry e = analyze("KEYPROG", HEAD + """
                   ENVIRONMENT DIVISION.
                   INPUT-OUTPUT SECTION.
                   FILE-CONTROL.
                       SELECT KF ASSIGN TO KFILE
                           ORGANIZATION IS INDEXED
                           ACCESS MODE IS SEQUENTIAL
                           RECORD KEY IS WS-KEY.
                   DATA DIVISION.
                   FILE SECTION.
                   FD  KF.
                   01  KF-REC              PIC X(20).
                   WORKING-STORAGE SECTION.
                   01  WS-KEY              PIC X(5).
                   PROCEDURE DIVISION.
                       OPEN INPUT KF
                       ALTER P-A TO PROCEED TO P-B
                       CLOSE KF
                       GOBACK.
                   P-A.
                       GO TO P-B.
                   P-B.
                       EXIT.
            """);
        String defect = e.convertErrors().stream().filter(x -> x.contains("[DEFECT]")).findFirst().orElseThrow();
        assertTrue(defect.contains("RECORD KEY WS-KEY") && defect.contains("WORKING"), defect);
        assertTrue(e.convertErrors().stream().anyMatch(x -> Inventory.classify(x) == Inventory.Blocker.UNSUPPORTED),
                e.convertErrors().toString());
        assertEquals(Inventory.Blocker.DEFECT, e.blocker());
        assertEquals("원본 결함", e.status());
    }

    @Test
    void cardDemoBatchClassification() {
        assertEquals("플랫폼 종속", Inventory.analyze(CBL.resolve("CBSTM03A.cbl"), CPY).status());
        assertEquals("원본 결함", Inventory.analyze(CBL.resolve("CBEXPORT.cbl"), CPY).status());
        assertEquals("원본 결함", Inventory.analyze(CBL.resolve("CBIMPORT.cbl"), CPY).status());
        for (String p : List.of("CBTRN02C", "CBTRN03C")) {
            assertEquals("변환 가능", Inventory.analyze(CBL.resolve(p + ".cbl"), CPY).status(), p);
        }
    }

    @Test
    void reportShowsStatusAndTypeCounts() {
        String md = Inventory.report(List.of(
                Inventory.analyze(CBL.resolve("CBSTM03A.cbl"), CPY),
                Inventory.analyze(CBL.resolve("CBEXPORT.cbl"), CPY),
                Inventory.analyze(CBL.resolve("CBTRN03C.cbl"), CPY)));
        assertTrue(md.contains("- 플랫폼 종속: 1개"), md);
        assertTrue(md.contains("- 원본 결함: 1개"), md);
        assertTrue(md.contains("| 플랫폼 종속 |"), md);
        assertTrue(md.contains("| 원본 결함 |"), md);
        assertTrue(md.contains("| 변환 가능 |"), md);
        assertTrue(md.contains("원본 결함 · DEFECT — RECORD KEY"), md);
    }
}
