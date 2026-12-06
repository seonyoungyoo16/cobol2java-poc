package c2j.rt;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * GnuCOBOL 로 실행 비교할 수 없는 옵션 값 (docs/spec/compile-options.md CO-03). 기대값은 IBM Enterprise COBOL 6.4 문서
 * (DISPSIGN·ZWB 항목, Programming Guide NUMPROC) 의 표와 설명이다. 실행 비교가 아니다.
 */
class CobOptionsTest {
    @TempDir
    Path dir;

    @AfterEach
    void reset() {
        CobOptions.use(CobOptions.GNUCOBOL);
    }

    private static ZonedField zoned(String pic, int digits, int scale, boolean signed, String value) {
        ZonedField z = new ZonedField(pic, new Area(digits), 0, digits, scale, signed);
        z.set(new BigDecimal(value));
        return z;
    }

    /** IBM DISPSIGN 표: COMPAT 는 음수 마지막 자리 오버펀치, 양수는 숫자만(존드는 저장 바이트 그대로), SEP 는 앞 부호. */
    @Test
    void dispsignFollowsIbmTable() {
        BinaryField b = new BinaryField("B", new Area(2), 0, 3, 0, true);
        PackedField p = new PackedField("P", new Area(2), 0, 3, 0, true);
        ZonedField zs = zoned("Z", 3, 0, true, "333");
        ZonedField zu = zoned("U", 3, 0, false, "333");

        CobOptions.use(CobOptions.parse("DISPSIGN=COMPAT"));
        b.set(-111);
        assertEquals("11J", b.displayText());
        b.set(111);
        assertEquals("111", b.displayText());
        p.set(-111);
        assertEquals("11J", p.displayText());
        assertEquals("33C", zs.displayText(), "zoned positive: stored overpunch byte");
        zs.set(-333);
        assertEquals("33L", zs.displayText());
        assertEquals("333", zu.displayText());

        CobOptions.use(CobOptions.parse("DISPSIGN=SEP"));
        b.set(-111);
        assertEquals("-111", b.displayText());
        b.set(111);
        assertEquals("+111", b.displayText());
        zs.set(333);
        assertEquals("+333", zs.displayText());
        assertEquals("333", zu.displayText(), "unsigned: digits only");

        CobOptions.use(CobOptions.GNUCOBOL);
        b.set(-111);
        assertEquals("-111", b.displayText(), "GnuCOBOL pretty-display (unchanged default)");
        assertEquals("+333", zs.displayText());
    }

    /** ZWB: YES 는 부호를 떼고 비교, NO 는 저장 바이트 그대로. */
    @Test
    void zwbControlsSignedZonedVersusAlphanumeric() {
        ZonedField zn = zoned("ZN", 3, 0, true, "-5");
        AlphaField ac = new AlphaField("AC", new Area(3), 0, 3);
        ac.setRaw("005");
        assertTrue(Cob.eq(zn, ac));
        CobOptions.use(CobOptions.parse("ZWB=NO"));
        assertFalse(Cob.eq(zn, ac), "00N is not 005");
        ac.setRaw("00N");
        assertTrue(Cob.eq(zn, ac));
    }

    /** NUMPROC: NOPFD 는 부호 없는 형태로 저장된 부호 필드를 읽을 때 양수 부호로 고친다, PFD 는 고치지 않는다. */
    @Test
    void numprocPfdLeavesSignAsStored() {
        Area a = new Area(3);
        ZonedField z = new ZonedField("Z", a, 0, 3, 0, true);
        a.bytes[0] = '1';
        a.bytes[1] = '2';
        a.bytes[2] = '3';
        CobOptions.use(CobOptions.parse("NUMPROC=PFD"));
        assertEquals(new BigDecimal(123), z.get());
        assertEquals('3', (char) a.bytes[2]);
        CobOptions.use(CobOptions.GNUCOBOL);
        assertEquals(new BigDecimal(123), z.get());
        assertEquals('C', (char) a.bytes[2], "NOPFD repairs to positive overpunch");
    }

    /** COLLATE=EBCDIC: 영숫자 비교와 KSDS 순차 읽기 순서가 cp037 (소문자 < 대문자 < 숫자). */
    @Test
    void ebcdicCollationForCompareAndIndexedOrder() throws Exception {
        AlphaField a = new AlphaField("A", new Area(1), 0, 1);
        AlphaField b = new AlphaField("B", new Area(1), 0, 1);
        a.setRaw("a");
        b.setRaw("A");
        assertTrue(Cob.cmp(a, b) > 0, "ASCII: a > A");
        CobOptions.use(CobOptions.parse("COLLATE=EBCDIC"));
        assertTrue(Cob.cmp(a, b) < 0, "EBCDIC: a(0x81) < A(0xC1)");
        b.setRaw("1");
        a.setRaw("Z");
        assertTrue(Cob.cmp(a, b) < 0, "EBCDIC: Z(0xE9) < 1(0xF1)");

        Path data = dir.resolve("k.ksds");
        Files.writeString(data, "1xxxAxxxaxxx", StandardCharsets.ISO_8859_1);
        System.setProperty("dd.KORD", data.toString());
        Area rec = new Area(4);
        AlphaField status = new AlphaField("ST", new Area(2), 0, 2);
        IndexedFile f = new IndexedFile("F", "KORD", rec, status, 4, IndexedFile.Access.SEQUENTIAL,
                new IndexedFile.KeySpec(0, 1, false));
        f.open(CobolFile.Mode.INPUT);
        StringBuilder order = new StringBuilder();
        for (int i = 0; i < 3; i++) {
            f.read();
            order.append((char) rec.bytes[0]);
        }
        f.close();
        assertEquals("aA1", order.toString());
    }
}
