package c2j.rt.tools;

import c2j.harness.Compare;
import c2j.harness.ThreeWay;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 운영 스냅샷 들여오기(EBCDIC → 검증 폴더 형식)와 운영·원본·변환본 3자 판정. */
class ZosImportTest {
    @TempDir
    Path tmp;

    static final String LAYOUT = "# name\toffset\tlength\tkind\tdigits\tscale\tsigned\nK\t0\t4\tX\t0\t0\tU\nAMT\t4\t5\tZ\t5\t2\tS\nP\t9\t3\tP\t5\t0\tS\n";

    /** ASCII 레코드(존드 부호 겹침 포함) + 팩드 바이트 → EBCDIC. */
    byte[] ebcdic(String... recs) throws Exception {
        List<CodePage.Field> layout = CodePage.readLayout(Files.writeString(tmp.resolve("l.tsv"), LAYOUT));
        java.io.ByteArrayOutputStream a = new java.io.ByteArrayOutputStream();
        for (String r : recs) {
            a.write(r.getBytes(StandardCharsets.ISO_8859_1));
            a.write(new byte[]{0x12, 0x34, 0x5C});
        }
        byte[] in = a.toByteArray();
        byte[] out = new byte[in.length];
        assertEquals(List.of(), CodePage.convert(false, layout, Charset.forName("IBM037"), in, out).issues());
        return out;
    }

    Path capture() throws Exception {
        Path cap = Files.createDirectories(tmp.resolve("cap"));
        Files.createDirectories(cap.resolve("pre"));
        Files.createDirectories(cap.resolve("post"));
        Files.createDirectories(cap.resolve("layout"));
        Files.writeString(cap.resolve("layout/MST.layout.tsv"), LAYOUT);
        Files.writeString(cap.resolve("capture.tsv"), "# dd\torganization\trole\trecordLength\tpreFile\tpostFile\n"
                + "MST\tINDEXED\tIO\t12\tpre/MST.ebc\tpost/MST.ebc\nRPT\tLINE_SEQUENTIAL\tOUTPUT\t12\t-\tpost/RPT.ebc\n# codepage\tIBM037\n");
        Files.write(cap.resolve("pre/MST.ebc"), ebcdic("A0010012{", "A0020001}"));
        Files.write(cap.resolve("post/MST.ebc"), ebcdic("A0010013{", "A0020001}"));
        Files.writeString(cap.resolve("SYSOUT.txt"), "DONE\r\n");
        return cap;
    }

    @Test
    void importsSnapshotsFieldByFieldAndRecordsHashes() throws Exception {
        Path cap = capture();
        Path out = tmp.resolve("out");
        assertEquals(0, ZosImport.run(cap, out, null));
        // 팩드 바이트가 줄바꿈 없이 그대로라 한 줄 한 레코드, 존드는 GnuCOBOL 부호 겹침
        byte[] mst = Files.readAllBytes(out.resolve("expected/MST.dat"));
        assertEquals(24, mst.length);
        assertEquals("A0010013{", new String(mst, 0, 9, StandardCharsets.ISO_8859_1));
        assertEquals((byte) 0x5C, mst[11], "COMP-3 bytes are kept");
        assertTrue(Files.isRegularFile(out.resolve("input/MST.txt")));
        assertEquals("DONE\n", Files.readString(out.resolve("expected/SYSOUT.txt")));
        String j = Files.readString(out.resolve("zos-import.json"));
        assertTrue(j.contains("\"phase\":\"pre\"") && j.contains("\"sha256\":\"" + ZosImport.sha(Files.readAllBytes(cap.resolve("pre/MST.ebc"))) + "\""), j);
        assertTrue(j.contains("\"missing\":[\"post/RPT.ebc\"]"), j);

        Files.write(cap.resolve("post/MST.ebc"), new byte[13]);
        assertEquals(2, ZosImport.run(cap, tmp.resolve("out2"), null), "a non-binary transfer changes the length");
    }

    @Test
    void threeWayTellsWhichSideDiffers() throws Exception {
        Path run = Files.createDirectories(tmp.resolve("run"));
        Path zos = Files.createDirectories(tmp.resolve("zos"));
        Files.createDirectories(run.resolve("cobol"));
        Files.createDirectories(run.resolve("java"));
        String[][] files = {{"A.dat", "AAAA", "AAAA", "AAAA"}, {"B.dat", "BBBB", "BBBB", "BBBX"}, {"C.dat", "CCCC", "CCCX", "CCCX"},
                {"D.dat", "DDDD", "DDDX", "DDDD"}, {"E.dat", null, "EEEE", "EEEE"}};
        List<Compare.Result> rs = new java.util.ArrayList<>();
        for (String[] f : files) {
            if (f[1] != null) {
                Files.writeString(zos.resolve(f[0]), f[1]);
            }
            Files.writeString(run.resolve("cobol").resolve(f[0]), f[2]);
            Files.writeString(run.resolve("java").resolve(f[0]), f[3]);
            rs.add(Compare.compare(run.resolve("cobol").resolve(f[0]), run.resolve("java").resolve(f[0]), 4));
        }
        Files.writeString(run.resolve("report.json"), Compare.json("P/zos", false, rs));
        List<String> v = ThreeWay.compute(run, zos).stream().map(ThreeWay.Row::verdict).toList();
        assertEquals(List.of("ALL_SAME", "JAVA_DIFFERS", "ZOS_DIFFERS", "COBOL_DIFFERS", "NO_ZOS"), v);
    }
}
