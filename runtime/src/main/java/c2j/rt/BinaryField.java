package c2j.rt;

import java.math.BigDecimal;
import java.math.BigInteger;

/** USAGE BINARY / COMP / COMP-4. 빅엔디언, PIC 자릿수로 잘림 (GnuCOBOL 기본 binary-truncate). */
public final class BinaryField extends NumericField {

    public BinaryField(String cobolName, Area area, int off, int digits, int scale, boolean signed) {
        super(cobolName, area, off, byteSize(digits), digits, scale, signed);
    }

    public static int byteSize(int digits) {
        if (digits <= 4) {
            return 2;
        }
        if (digits <= 9) {
            return 4;
        }
        return 8;
    }

    @Override
    public BigDecimal get() {
        long v = 0;
        for (int i = 0; i < len; i++) {
            v = (v << 8) | (area.bytes[off + i] & 0xFF);
        }
        if (signed && len < 8 && (area.bytes[off] & 0x80) != 0) {
            v -= 1L << (8 * len);
        }
        BigInteger u = signed ? BigInteger.valueOf(v) : new BigInteger(Long.toUnsignedString(v));
        return new BigDecimal(u, scale);
    }

    @Override
    protected void storeUnscaled(BigInteger unscaled, boolean negative) {
        long v = unscaled.longValue();
        if (negative) {
            v = -v;
        }
        for (int i = len - 1; i >= 0; i--) {
            area.bytes[off + i] = (byte) (v & 0xFF);
            v >>= 8;
        }
    }

    @Override
    public boolean isValidNumeric() {
        return true;
    }
}
