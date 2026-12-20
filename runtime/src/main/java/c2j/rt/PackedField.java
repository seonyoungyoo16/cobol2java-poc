package c2j.rt;

import java.math.BigDecimal;
import java.math.BigInteger;

/** USAGE COMP-3 (팩드 십진). 부호 nibble: 양수 C, 음수 D, 부호 없음 F. */
public final class PackedField extends NumericField {

    public PackedField(String cobolName, Area area, int off, int digits, int scale, boolean signed) {
        super(cobolName, area, off, digits / 2 + 1, digits, scale, signed);
    }

    @Override
    public BigDecimal get() {
        StringBuilder sb = new StringBuilder();
        boolean negative = false;
        for (int i = 0; i < len; i++) {
            int b = area.bytes[off + i] & 0xFF;
            int hi = b >> 4;
            int lo = b & 0x0F;
            sb.append((char) ('0' + Math.min(hi, 9)));
            if (i == len - 1) {
                negative = lo == 0x0D || lo == 0x0B;
            } else {
                sb.append((char) ('0' + Math.min(lo, 9)));
            }
        }
        BigInteger u = new BigInteger(sb.toString());
        return new BigDecimal(negative ? u.negate() : u, scale);
    }

    @Override
    protected void storeUnscaled(BigInteger unscaled, boolean negative) {
        int nibbles = len * 2 - 1;
        String s = unscaled.toString();
        s = Text.repeat('0', nibbles - s.length()) + s;
        int sign = !signed ? 0x0F : (negative ? 0x0D : 0x0C);
        for (int i = 0; i < len; i++) {
            int hi = s.charAt(i * 2) - '0';
            int lo = i == len - 1 ? sign : s.charAt(i * 2 + 1) - '0';
            area.bytes[off + i] = (byte) ((hi << 4) | lo);
        }
    }

    @Override
    protected boolean keepsNegativeZero() {
        return true;
    }

    @Override
    public boolean isValidNumeric() {
        for (int i = 0; i < len; i++) {
            int b = area.bytes[off + i] & 0xFF;
            if ((b >> 4) > 9) {
                return false;
            }
            if (i < len - 1 && (b & 0x0F) > 9) {
                return false;
            }
            if (i == len - 1 && (b & 0x0F) < 0x0A) {
                return false;
            }
        }
        return true;
    }
}
