package c2j.rt;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 숫자가 아닌 바이트가 든 PIC 9(n) 필드. 기대값은 GnuCOBOL 3.1.2 -fsign=EBCDIC 실측
 * (harness/probes/PROBENUMX.cbl, PROBENUMB.cbl)과 CBTRN01C/trn-bytes 실행 비교에서 나왔다.
 */
class InvalidZonedDataTest {

    private static ZonedField zoned(Area a, int off, int digits, boolean signed, String raw) {
        ZonedField z = new ZonedField("Z", a, off, digits, 0, signed);
        if (raw != null) {
            System.arraycopy(raw.getBytes(StandardCharsets.ISO_8859_1), 0, a.bytes, off, digits);
        }
        return z;
    }

    private static String raw(Field f) {
        return f.raw();
    }

    @Test
    void displayKeepsBytesExceptB() {
        Area a = new Area(11);
        assertEquals("0000A C1234", zoned(a, 0, 11, false, "0000ABC1234").displayText());
        assertEquals("           ", zoned(a, 0, 11, false, "           ").displayText());
        assertEquals("abc xyz-+.,", zoned(a, 0, 11, false, "abc xyz-+.,").displayText());
        assertEquals("00000012345", zoned(a, 0, 11, false, "00000012345").displayText(), "valid data unchanged");
    }

    @Test
    void sameSizeUnsignedMoveCopiesBytes() {
        Area a = new Area(22);
        ZonedField src = zoned(a, 0, 11, false, "0000ABC1234");
        ZonedField dst = zoned(a, 11, 11, false, null);
        Cob.move(src, dst);
        assertEquals("0000ABC1234", raw(dst));
        assertEquals("0000A C1234", dst.displayText());
        zoned(a, 0, 11, false, "           ");
        Cob.move(src, dst);
        assertEquals("           ", raw(dst), "spaces survive a same-size move");
    }

    @Test
    void otherMovesZeroSpacesAndFixTheSign() {
        Area a = new Area(16);
        ZonedField src = zoned(a, 0, 3, false, "1  ");
        ZonedField u5 = zoned(a, 3, 5, false, null);
        ZonedField s3 = zoned(a, 8, 3, true, null);
        Cob.move(src, u5, s3);
        assertEquals("00100", raw(u5));
        assertEquals("10{", raw(s3));
        zoned(a, 0, 3, false, "1AA");
        Cob.move(src, u5, s3);
        assertEquals("001AA", raw(u5));
        assertEquals("1A{", raw(s3));
        assertEquals("+1A0", s3.displayText());
        zoned(a, 0, 3, false, "1BB");
        Cob.move(src, s3);
        assertEquals("+1 0", s3.displayText());
    }

    @Test
    void moveToAlphanumericKeepsBytes() {
        Area a = new Area(22);
        ZonedField src = zoned(a, 0, 11, false, "0000ABC1234");
        AlphaField x = new AlphaField("X", a, 11, 11);
        Cob.move(src, x);
        assertEquals("0000ABC1234", raw(x));
    }
}
