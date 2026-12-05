package c2j.rt;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/** GnuCOBOL 프로브(harness/probes/PROBE*.cbl)로 확인한 숫자 규칙을 재현하는지 본다. */
class NumericFieldTest {

    private static ZonedField zoned(String init, int digits, int scale, boolean signed) {
        Area a = new Area(digits);
        ZonedField f = new ZonedField("F", a, 0, digits, scale, signed);
        f.setRaw(init);
        return f;
    }

    @Test
    void positiveSignedStoresBraceOverpunch() {
        ZonedField f = zoned("000000", 6, 2, true);
        f.set(new BigDecimal("1.50"));
        assertEquals("00015{", f.raw());
        f.set(BigDecimal.ZERO);
        assertEquals("00000{", f.raw());
        f.set(new BigDecimal("7"));
        assertEquals("00070{", f.raw());
    }

    @Test
    void negativeSignedStoresJtoROverpunch() {
        ZonedField f = zoned("000000", 6, 2, true);
        f.set(new BigDecimal("-2.14"));
        assertEquals("00021M", f.raw());
        f.set(new BigDecimal("-234.79"));
        assertEquals("02347R", f.raw());
        f.set(new BigDecimal("-1.50"));
        assertEquals("00015}", f.raw());
    }

    @Test
    void decodesOverpunch() {
        assertEquals(new BigDecimal("-234.50"), zoned("00000002345}", 12, 2, true).get());
        assertEquals(new BigDecimal("1.50"), zoned("000150", 6, 2, true).get());
        assertEquals(new BigDecimal("194.00"), zoned("00000001940{", 12, 2, true).get());
    }

    @Test
    void readingUnsignedFormInSignedFieldNormalizesSign() {
        ZonedField f = zoned("000150", 6, 2, true);
        f.get();
        assertEquals("00015{", f.raw(), "GnuCOBOL rewrites the sign nibble when a signed DISPLAY field is read");
        ZonedField u = zoned("0150", 4, 0, false);
        u.get();
        assertEquals("0150", u.raw(), "unsigned fields are never touched");
    }

    @Test
    void truncatesTowardZeroAndDropsHighOrderDigits() {
        ZonedField f = zoned("00000000000", 11, 2, true);
        f.set(new BigDecimal("-0.2958333"));
        assertEquals(new BigDecimal("-0.29"), f.get());
        f.set(new BigDecimal("123456789012.34"));
        assertEquals(new BigDecimal("456789012.34"), f.get());
    }

    @Test
    void unsignedTargetTakesAbsoluteValue() {
        ZonedField u = zoned("0000", 4, 0, false);
        u.set(new BigDecimal("-3"));
        assertEquals("0003", u.raw());
        u.set(new BigDecimal("-0.29"));
        assertEquals("0000", u.raw());
    }

    @Test
    void displayMatchesGnuCobolPrettyDisplay() {
        ZonedField s = zoned("00000000000", 11, 2, true);
        s.set(new BigDecimal("-0.29"));
        assertEquals("-000000000.29", s.displayText());
        s.set(new BigDecimal("7"));
        assertEquals("+000000007.00", s.displayText());
        ZonedField u = zoned("0000", 4, 0, false);
        assertEquals("0000", u.displayText());
    }

    @Test
    void binaryIsBigEndianAndTruncatedToPicDigits() {
        Area a = new Area(4);
        BinaryField b = new BinaryField("B", a, 0, 4, 0, false);
        assertEquals(2, b.length());
        b.set(49);
        assertEquals(0, a.bytes[0]);
        assertEquals(49, a.bytes[1]);
        b.set(123456);
        assertEquals(new BigDecimal("3456"), b.get());
        BinaryField s = new BinaryField("S", a, 0, 9, 0, true);
        s.set(-5);
        assertEquals(new BigDecimal("-5"), s.get());
        BinaryField z = new BinaryField("Z", new Area(4), 0, 9, 0, true);
        z.set(0);
        assertEquals("+000000000", z.displayText());
    }

    @Test
    void packedRoundTripWithSignNibble() {
        Area a = new Area(4);
        PackedField p = new PackedField("P", a, 0, 7, 2, true);
        assertEquals(4, p.length());
        p.set(new BigDecimal("-12345.67"));
        assertEquals(new BigDecimal("-12345.67"), p.get());
        assertEquals(0x7D, a.bytes[3] & 0xFF);
        assertTrue(p.isValidNumeric());
    }

    @Test
    void numericClassTest() {
        assertTrue(zoned("00015{", 6, 2, true).isValidNumeric());
        assertFalse(zoned("00 15{", 6, 2, true).isValidNumeric());
        assertFalse(zoned("0015{0", 6, 2, false).isValidNumeric());
    }
}
