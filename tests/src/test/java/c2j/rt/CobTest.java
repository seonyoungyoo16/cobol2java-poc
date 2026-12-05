package c2j.rt;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.*;

class CobTest {
    private final PrintStream original = Cob.out;

    @AfterEach
    void restore() {
        Cob.out = original;
        System.clearProperty("c2j.fixedTime");
    }

    @Test
    void numericToAlphanumericMovesUnsignedDigits() {
        Area a = new Area(22);
        ZonedField n = new ZonedField("N", a, 0, 11, 0, false);
        n.set(42);
        AlphaField x = new AlphaField("X", a, 11, 11);
        Cob.move(n, x);
        assertEquals("00000000042", x.raw());
    }

    @Test
    void numericToGroupCopiesRawBytesIncludingSign() {
        Area a = new Area(11);
        ZonedField w = new ZonedField("W", a, 0, 11, 2, true);
        w.set(new BigDecimal("-2.14"));
        Area g = new Area(23);
        GroupField rec = new GroupField("REC", g, 0, 23);
        Cob.move(w, rec);
        assertEquals("0000000021M            ", rec.raw());
    }

    @Test
    void alphaMovePadsAndTruncates() {
        Area a = new Area(10);
        AlphaField x = new AlphaField("X", a, 0, 10);
        Cob.move("DEFAULT", x);
        assertEquals("DEFAULT   ", x.raw());
        Cob.move("ABCDEFGHIJKLMN", x);
        assertEquals("ABCDEFGHIJ", x.raw());
        Cob.move(Figurative.ZERO, x);
        assertEquals("0000000000", x.raw());
    }

    @Test
    void comparisonRules() {
        Area a = new Area(30);
        ZonedField n = new ZonedField("N", a, 0, 11, 0, false);
        n.set(1);
        AlphaField x = new AlphaField("X", a, 11, 11);
        x.setRaw("");
        assertNotEquals(0, Cob.cmp(n, x), "numeric vs spaces compares as characters");
        x.setRaw("00000000001");
        assertEquals(0, Cob.cmp(n, x));
        AlphaField s = new AlphaField("S", a, 22, 2);
        s.setRaw("00");
        assertTrue(Cob.eq(s, "00"));
        assertTrue(Cob.eq(s, "00   "), "shorter operand is padded with spaces");
        ZonedField r = new ZonedField("R", a, 24, 6, 2, true);
        r.setRaw("00000{");
        assertTrue(Cob.eq(r, BigDecimal.ZERO));
        assertTrue(Cob.eq(r, Figurative.ZERO));
    }

    @Test
    void stringOverwritesOnlyWhatItFillsAndReportsOverflow() {
        Area a = new Area(11);
        AlphaField x = new AlphaField("X", a, 0, 11);
        x.setRaw("ABCD");
        ZonedField n = new ZonedField("N", new Area(11), 0, 11, 0, false);
        n.set(42);
        boolean overflow = Cob.string(x, Cob.part("Z", null), Cob.part(n, null));
        assertEquals("Z0000000004", x.raw());
        assertTrue(overflow);
        x.setRaw("ABCDEFGH");
        assertFalse(Cob.string(x, Cob.part("12", null)));
        assertEquals("12CDEFGH   ", x.raw());
        x.setRaw("");
        Cob.string(x, Cob.part("HELLO WORLD", " "), Cob.part("!", null));
        assertEquals("HELLO!     ", x.raw());
    }

    @Test
    void displayWritesPrettyNumbersAndRawGroups() {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        Cob.out = new PrintStream(bos, true, StandardCharsets.ISO_8859_1);
        Area a = new Area(11);
        ZonedField w = new ZonedField("W", a, 0, 11, 2, true);
        w.set(new BigDecimal("-0.29"));
        Cob.display("INT[", w, "]");
        Cob.display(new GroupField("G", a, 0, 11));
        assertEquals("INT[-000000000.29]\n0000000002R\n", bos.toString(StandardCharsets.ISO_8859_1));
    }

    @Test
    void currentDateUsesFixedTimeAndOffset() {
        TimeZone saved = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            System.setProperty("c2j.fixedTime", "2026-12-05 09:30:15");
            assertEquals("2026120509301500+0000", Cob.currentDate());
        } finally {
            TimeZone.setDefault(saved);
        }
    }

    @Test
    void divisionKeepsEnoughPrecisionForTruncation() {
        BigDecimal v = Cob.div(new BigDecimal("-234.5000").multiply(new BigDecimal("1.50")), new BigDecimal("1200"));
        Area a = new Area(11);
        ZonedField w = new ZonedField("W", a, 0, 11, 2, true);
        Cob.compute(w, v, false);
        assertEquals(new BigDecimal("-0.29"), w.get());
        Cob.compute(w, v, true);
        assertEquals(new BigDecimal("-0.29"), w.get());
        Cob.compute(w, new BigDecimal("2.345"), true);
        assertEquals(new BigDecimal("2.35"), w.get());
    }

    @Test
    void cee3abdAbends() {
        Area a = new Area(4);
        BinaryField code = new BinaryField("ABCODE", a, 0, 9, 0, true);
        code.set(999);
        Abend e = assertThrows(Abend.class, () -> Cob.call("CEE3ABD", code));
        assertEquals(999, e.code);
        assertThrows(CobolRuntimeException.class, () -> Cob.call("NOSUCH"));
    }
}
