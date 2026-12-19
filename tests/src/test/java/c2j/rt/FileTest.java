package c2j.rt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class FileTest {
    @TempDir
    Path dir;

    private IndexedFile indexed(Area rec, AlphaField status, String assign, IndexedFile.Access access) {
        // 레코드 10바이트: 키 0..4, 보조키 4..7
        return new IndexedFile("F", assign, rec, status, 10, access,
                new IndexedFile.KeySpec(0, 4, false), new IndexedFile.KeySpec(4, 3, false));
    }

    @Test
    void indexedSequentialRandomAlternateAndRewrite() throws IOException {
        Path data = dir.resolve("f.ksds");
        Files.writeString(data, "0003CCCxyz0001AAAxyz0002BBBxyz", StandardCharsets.ISO_8859_1);
        System.setProperty("dd.IDX", data.toString());
        Area rec = new Area(10);
        AlphaField status = new AlphaField("ST", new Area(2), 0, 2);
        AlphaField all = new AlphaField("R", rec, 0, 10);
        AlphaField key = new AlphaField("K", rec, 0, 4);
        AlphaField alt = new AlphaField("A", rec, 4, 3);

        IndexedFile seq = indexed(rec, status, "IDX", IndexedFile.Access.SEQUENTIAL);
        seq.open(CobolFile.Mode.INPUT);
        assertEquals("00", status.raw());
        seq.read();
        assertEquals("0001AAAxyz", all.raw(), "sequential read follows key order");
        seq.read();
        seq.read();
        assertEquals("0003CCCxyz", all.raw());
        seq.read();
        assertEquals("10", status.raw());
        assertTrue(seq.atEnd());
        seq.close();

        IndexedFile rnd = indexed(rec, status, "IDX", IndexedFile.Access.RANDOM);
        rnd.open(CobolFile.Mode.IO);
        key.setRaw("0002");
        rnd.read();
        assertEquals("0002BBBxyz", all.raw());
        key.setRaw("0009");
        rnd.read();
        assertEquals("23", status.raw());
        assertTrue(rnd.invalidKey());
        alt.setRaw("CCC");
        rnd.readKey(1);
        assertEquals("0003CCCxyz", all.raw());
        new AlphaField("D", rec, 7, 3).setRaw("NEW");
        rnd.rewrite();
        assertEquals("00", status.raw());
        all.setRaw("0001AAAdup");
        rnd.write();
        assertEquals("22", status.raw(), "duplicate primary key");
        rnd.close();
        assertEquals("0001AAAxyz0002BBBxyz0003CCCNEW", Files.readString(data, StandardCharsets.ISO_8859_1),
                "dataset is written back sorted by primary key");
        System.clearProperty("dd.IDX");
    }

    /** RECORD VARYING: 레코드마다 [길이 2바이트 빅엔디언 + 00 00] 머리와 그 길이만큼의 데이터 (GnuCOBOL 형식). */
    @Test
    void variableLengthWriteUsesLengthHeaderAndRejectsOutOfRange() throws IOException {
        Path data = dir.resolve("v.dat");
        System.setProperty("dd.VAR", data.toString());
        Area rec = new Area(8);
        AlphaField status = new AlphaField("ST", new Area(2), 0, 2);
        AlphaField all = new AlphaField("R", rec, 0, 8);
        ZonedField len = new ZonedField("L", new Area(4), 0, 4, 0, false);
        SequentialFile f = new SequentialFile("F", "VAR", rec, status, 8).varying(2, 8, len);
        f.open(CobolFile.Mode.OUTPUT);
        all.setRaw("ABCDEFGH");
        Cob.move(java.math.BigDecimal.valueOf(3), len);
        f.write();
        assertEquals("00", status.raw());
        Cob.move(java.math.BigDecimal.valueOf(8), len);
        f.write();
        Cob.move(java.math.BigDecimal.valueOf(9), len);
        f.write();
        // GnuCOBOL 3.1.2 실측: 레코드(8)보다 긴 DEPENDING 값은 레코드 길이로 줄여 쓰고 00
        assertEquals("00", status.raw(), "length above the record size is cut to the record size");
        Cob.move(java.math.BigDecimal.valueOf(1), len);
        f.write();
        assertEquals("44", status.raw(), "length below the VARYING minimum");
        f.close();
        byte[] expected = {0, 3, 0, 0, (byte) 'A', (byte) 'B', (byte) 'C', 0, 8, 0, 0, (byte) 'A', (byte) 'B', (byte) 'C', (byte) 'D', (byte) 'E', (byte) 'F', (byte) 'G', (byte) 'H',
                0, 8, 0, 0, (byte) 'A', (byte) 'B', (byte) 'C', (byte) 'D', (byte) 'E', (byte) 'F', (byte) 'G', (byte) 'H'};
        assertArrayEquals(expected, Files.readAllBytes(data));

        // READ: 읽은 길이를 DEPENDING 항목에 넣고, 짧은 레코드면 영역의 나머지는 그대로 둔다
        f.open(CobolFile.Mode.INPUT);
        all.setRaw("ZZZZZZZZ");
        f.read();
        assertEquals("00", status.raw());
        assertEquals("ABCZZZZZ", all.raw());
        assertEquals("0003", len.raw());
        f.read();
        assertEquals("0008", len.raw());
        f.read();
        f.read();
        assertEquals("10", status.raw());
        f.close();
        System.clearProperty("dd.VAR");
    }

    /** 원본처럼 프로그램이 CLOSE 하지 않고 끝나도 런 유닛 종료 때 열린 파일을 닫아 내용을 남긴다. */
    @Test
    void openFilesAreClosedAtRunUnitEnd() throws IOException {
        Path data = dir.resolve("o.dat");
        System.setProperty("dd.OPENF", data.toString());
        Area rec = new Area(3);
        AlphaField status = new AlphaField("ST", new Area(2), 0, 2);
        SequentialFile f = new SequentialFile("F", "OPENF", rec, status, 3);
        CobolProgram p = new CobolProgram() {
            @Override
            protected void procedureDivision() {
                f.open(CobolFile.Mode.OUTPUT);
                new AlphaField("R", rec, 0, 3).setRaw("XYZ");
                f.write();
            }
        };
        p.call(p.parmAreas(null));
        assertFalse(f.isOpen());
        assertEquals("XYZ", Files.readString(data, StandardCharsets.ISO_8859_1));
        System.clearProperty("dd.OPENF");
    }

    @Test
    void missingInputFileGivesStatus35() {
        System.setProperty("dd.NOFILE", dir.resolve("none").toString());
        AlphaField status = new AlphaField("ST", new Area(2), 0, 2);
        SequentialFile f = new SequentialFile("F", "NOFILE", new Area(5), status, 5);
        f.open(CobolFile.Mode.INPUT);
        assertEquals("35", status.raw());
        System.clearProperty("dd.NOFILE");
    }

    @Test
    void sequentialFixedAndLineSequential() throws IOException {
        Path out = dir.resolve("seq.dat");
        System.setProperty("dd.SEQ", out.toString());
        Area rec = new Area(5);
        AlphaField all = new AlphaField("R", rec, 0, 5);
        SequentialFile w = new SequentialFile("F", "SEQ", rec, null, 5);
        w.open(CobolFile.Mode.OUTPUT);
        all.setRaw("AB");
        w.write();
        all.setRaw("CDEFG");
        w.write();
        w.close();
        assertEquals("AB   CDEFG", Files.readString(out, StandardCharsets.ISO_8859_1));

        Path txt = dir.resolve("l.txt");
        Files.writeString(txt, "XY\nLONGER-THAN-FIVE\n", StandardCharsets.ISO_8859_1);
        System.setProperty("dd.LSEQ", txt.toString());
        LineSequentialFile l = new LineSequentialFile("L", "LSEQ", rec, null, 5);
        l.open(CobolFile.Mode.INPUT);
        l.read();
        assertEquals("XY   ", all.raw(), "short lines are padded with spaces");
        l.read();
        assertEquals("LONGE", all.raw());
        l.read();
        assertTrue(l.atEnd());
        l.close();
        System.clearProperty("dd.SEQ");
        System.clearProperty("dd.LSEQ");
    }
}
