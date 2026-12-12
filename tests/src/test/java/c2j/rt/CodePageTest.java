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

    // ---------------------------------------------------------------- IBM933 (RT-47)
    static final Charset IBM933 = Charset.forName("x-IBM933");
    static final Charset MS949 = Charset.forName("x-windows-949");

    /**
     * 독립 오라클: glibc iconv 로 만든 IBM933 표 (harness/codepage/make_ibm933_table.py, c2j-gnucobol:3 컨테이너).
     * 한 바이트 영역 254개와 KS X 1001 두 바이트 문자 8,225개가 모두 같아야 한다.
     */
    @Test
    void ibm933MatchesGlibcIconvTable() throws Exception {
        int sbcs = 0;
        int dbcs = 0;
        for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of("test-data/codepage/ibm933-glibc.tsv"))) {
            String[] c = line.split("\t");
            if (c[0].equals("S")) {
                byte[] b = {(byte) Integer.parseInt(c[1], 16)};
                String got;
                try {
                    String d = CodePage.decodeMixed(b, 0, 1, IBM933);
                    got = d.length() == 1 ? String.format("%04x", (int) d.charAt(0)) : "-";
                } catch (java.nio.charset.CharacterCodingException e) {
                    got = "-";
                }
                assertEquals(c[2], got, "SBCS " + c[1]);
                sbcs++;
            } else {
                String ch = new String(Character.toChars(Integer.parseInt(c[1], 16)));
                if (c[2].equals("-")) {
                    assertThrows(java.nio.charset.CharacterCodingException.class, () -> CodePage.encodeMixed(ch, IBM933),
                            "U+" + c[1]);
                } else {
                    byte[] e = java.util.HexFormat.of().parseHex("0e" + c[2] + "0f");
                    assertArrayEquals(e, CodePage.encodeMixed(ch, IBM933), "U+" + c[1]);
                    assertEquals(ch, CodePage.decodeMixed(e, 0, 4, IBM933), c[2]);
                }
                dbcs++;
            }
        }
        assertEquals(254, sbcs);
        assertEquals(8225, dbcs);
    }

    static final CodePage.Field NAME = new CodePage.Field("NAME", 0, 12, 'X', false);

    static byte[] ebc(String hex) {
        return java.util.HexFormat.of().parseHex(hex);
    }

    @Test
    void ibm933FieldDropsShiftCodesAndPadsWithSpaces() {
        // SO 홍길동 SI 40 C8 (" H") + 40 = 12바이트 → MS949 "홍길동 H" + 공백 4
        byte[] in = ebc("0e" + "d1b7" + "8ba9" + "95b7" + "0f" + "40c8" + "40"); // 표는 ibm933-glibc.tsv
        assertEquals(11, in.length);
        byte[] e = java.util.Arrays.copyOf(in, 12);
        e[11] = 0x40;
        byte[] out = new byte[12];
        assertEquals(List.of(), CodePage.convert(true, List.of(NAME), IBM933, e, out).issues());
        assertEquals("홍길동 H    ", new String(out, MS949));
        byte[] back = new byte[12];
        assertEquals(List.of(), CodePage.convert(false, List.of(NAME), IBM933, out, back).issues());
        assertArrayEquals(e, back);
    }

    @Test
    void ibm933MiddleDotReachesMs949() throws Exception {
        byte[] e = java.util.Arrays.copyOf(ebc("0e41430f"), 12);
        java.util.Arrays.fill(e, 4, 12, (byte) 0x40);
        byte[] out = new byte[12];
        assertEquals(List.of(), CodePage.convert(true, List.of(NAME), IBM933, e, out).issues());
        assertArrayEquals(ebc("a1a4"), java.util.Arrays.copyOf(out, 2)); // KS X 1001 가운뎃점
    }

    @Test
    void ibm933UnclosedShiftOutIsReported() {
        byte[] e = java.util.Arrays.copyOf(ebc("0e8ac5"), 12);
        java.util.Arrays.fill(e, 3, 12, (byte) 0x40);
        CodePage.Result r = CodePage.convert(true, List.of(NAME), IBM933, e, new byte[12]);
        assertEquals(1, r.issues().size(), r.issues().toString());
    }

    @Test
    void ibm933FieldThatNoLongerFitsIsReportedNotTruncated() {
        // MS949 로 12바이트 꽉 찬 한글 6자는 SO/SI 가 붙어 14바이트가 된다
        byte[] in = "가나다라마바".getBytes(MS949);
        byte[] out = new byte[12];
        CodePage.Result r = CodePage.convert(false, List.of(NAME), IBM933, in, out);
        assertEquals(1, r.issues().size());
        assertTrue(r.issues().get(0).contains("needs 14 bytes"), r.issues().get(0));
    }

    /** CP949 확장 한글(KS X 1001 밖, 예: 똠)은 IBM933 에 없다: 다른 글자로 바꾸지 않고 보고한다. */
    @Test
    void ibm933ReportsHangulOutsideKsX1001() {
        byte[] in = java.util.Arrays.copyOf("김똠순".getBytes(MS949), 12);
        java.util.Arrays.fill(in, 6, 12, (byte) 0x20);
        byte[] out = new byte[12];
        CodePage.Result r = CodePage.convert(false, List.of(NAME), IBM933, in, out);
        assertEquals(1, r.issues().size());
        assertTrue(r.issues().get(0).contains("no x-IBM933 mapping"), r.issues().get(0));
        assertArrayEquals(in, out); // 바꾸지 않고 원래 바이트를 둔다
    }
}
