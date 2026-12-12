package c2j.rt;

import c2j.rt.tools.CodePage;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** RT-46 EBCDIC ↔ ASCII 레코드 변환 규칙. */
class CodePageTest {
    static final Charset IBM037 = Charset.forName("IBM037");
    static final CodePage.Field X = new CodePage.Field("X", 0, 256, 'X', false);

    @Test
    void alphanumericRoundTripsAll256BytesLosslessly() {
        byte[] ebc = new byte[256];
        for (int i = 0; i < 256; i++) {
            ebc[i] = (byte) i;
        }
        byte[] asc = new byte[256];
        assertEquals(List.of(), CodePage.convert(true, List.of(X), IBM037, ebc, asc).issues());
        assertEquals((byte) 'A', asc[0xC1]);
        assertEquals((byte) ' ', asc[0x40]);
        assertEquals((byte) 0xA2, asc[0x4A]); // ¢
        byte[] back = new byte[256];
        assertEquals(List.of(), CodePage.convert(false, List.of(X), IBM037, asc, back).issues());
        assertArrayEquals(ebc, back);
    }

    /** 독립 오라클: glibc iconv -f IBM037 -t ISO-8859-1 로 256바이트를 바꾼 결과 (c2j-gnucobol:3 컨테이너, Debian bookworm). */
    @Test
    void alphanumericTableMatchesGlibcIconv() throws Exception {
        byte[] ebc = new byte[256];
        for (int i = 0; i < 256; i++) {
            ebc[i] = (byte) i;
        }
        byte[] asc = new byte[256];
        CodePage.convert(true, List.of(X), IBM037, ebc, asc);
        assertArrayEquals(java.nio.file.Files.readAllBytes(java.nio.file.Path.of("test-data/codepage/ibm037-glibc-iconv.latin1")), asc);
        assertEquals((byte) 0x85, asc[0x15]); // NL
        assertEquals((byte) 0x0A, asc[0x25]); // LF
    }

    @Test
    void zonedSignBecomesGnuCobolEbcdicOverpunch() {
        List<CodePage.Field> l = List.of(new CodePage.Field("S", 0, 3, 'Z', true), new CodePage.Field("U", 3, 2, 'Z', false));
        byte[] ebc = {(byte) 0xF1, (byte) 0xF2, (byte) 0xD3, (byte) 0xF4, (byte) 0xF5};
        byte[] asc = new byte[5];
        assertEquals(List.of(), CodePage.convert(true, l, IBM037, ebc, asc).issues());
        assertEquals("12L45", new String(asc, java.nio.charset.StandardCharsets.ISO_8859_1));
        byte[] pos = {(byte) 0xF0, (byte) 0xF0, (byte) 0xC0, (byte) 0xF0, (byte) 0xF0};
        CodePage.convert(true, l, IBM037, pos, asc);
        assertEquals("00{00", new String(asc, java.nio.charset.StandardCharsets.ISO_8859_1));
    }

    @Test
    void packedAndBinaryBytesAreKeptAndBadNibblesReported() {
        List<CodePage.Field> l = List.of(new CodePage.Field("P", 0, 3, 'P', true), new CodePage.Field("B", 3, 2, 'B', true));
        byte[] good = {0x12, 0x34, 0x5D, 0x0A, 0x0D};
        byte[] out = new byte[5];
        assertEquals(List.of(), CodePage.convert(true, l, IBM037, good, out).issues());
        assertArrayEquals(good, out);
        byte[] bad = {0x1A, 0x34, 0x5C, 0x00, 0x00};
        CodePage.Result r = CodePage.convert(true, l, IBM037, bad, out);
        assertEquals(1, r.issues().size());
        assertTrue(r.issues().get(0).contains("record 1 P @0 [1a345c]"), r.issues().get(0));
    }

    @Test
    void spacesInZonedFieldAreReportedNotSilentlyFixed() {
        List<CodePage.Field> l = List.of(new CodePage.Field("D", 0, 3, 'Z', false));
        byte[] ebc = {0x40, (byte) 0xF1, (byte) 0xF2};
        byte[] asc = new byte[3];
        CodePage.Result r = CodePage.convert(true, l, IBM037, ebc, asc);
        assertEquals(1, r.issues().size());
        assertEquals(" 12", new String(asc, java.nio.charset.StandardCharsets.ISO_8859_1));
    }

    @Test
    void fileSizeMustBeMultipleOfRecordLength() {
        List<CodePage.Field> l = List.of(new CodePage.Field("D", 0, 3, 'Z', false));
        assertThrows(IllegalArgumentException.class, () -> CodePage.convert(true, l, IBM037, new byte[4], new byte[4]));
    }
}
