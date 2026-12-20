package c2j.rt;

import java.math.BigDecimal;
import java.math.BigInteger;

/**
 * USAGE BINARY / COMP / COMP-4. 빅엔디언. TRUNC=STD 면 PIC 자릿수로, TRUNC=BIN 이면 2·4·8바이트 경계로만 잘린다
 * (docs/spec/compile-options.md, GnuCOBOL -fnotrunc 와 비교).
 */
public final class BinaryField extends NumericField {

    public BinaryField(String cobolName, Area area, int off, int digits, int scale, boolean signed) {
        super(cobolName, area, off, byteSize(digits), digits, scale, signed);
    }

    /** 크기를 정해 만든다 (BINSIZE=1-2-4-8 이면 1~2자리가 1바이트). */
    public BinaryField(String cobolName, Area area, int off, int len, int digits, int scale, boolean signed) {
        super(cobolName, area, off, len, digits, scale, signed);
    }

    /** BINSIZE=1-2-4-8 (GnuCOBOL 기본) 의 크기. */
    public static int byteSizeGnu(int digits) {
        return digits <= 2 ? 1 : byteSize(digits);
    }

    private static boolean truncBin() {
        return CobOptions.current().trunc == CobOptions.Trunc.BIN;
    }

    /** TRUNC=BIN: 바이트 용량을 넘는 상위 비트만 버린다. 부호 없는 필드는 절댓값. */
    private void setBin(BigDecimal v) {
        BigInteger u = v.setScale(scale, java.math.RoundingMode.DOWN).unscaledValue();
        if (!signed) {
            u = u.abs();
        }
        long x = u.longValue(); // 하위 64비트, 아래에서 len 바이트만 쓴다
        for (int i = len - 1; i >= 0; i--) {
            area.bytes[off + i] = (byte) (x & 0xFF);
            x >>= 8;
        }
    }

    @Override
    public void set(BigDecimal v) {
        if (truncBin()) {
            setBin(v);
            return;
        }
        super.set(v);
    }

    /** TRUNC=BIN 이면 바이트 용량 기준, 아니면 PIC 자릿수 기준 (RT-44). */
    @Override
    public boolean overflows(BigDecimal v, java.math.RoundingMode mode) {
        if (!truncBin()) {
            return super.overflows(v, mode);
        }
        BigInteger u = v.setScale(scale, mode == null ? java.math.RoundingMode.DOWN : mode).unscaledValue();
        int bits = len * 8;
        if (!signed) {
            return u.abs().bitLength() > bits;
        }
        return u.compareTo(BigInteger.ONE.shiftLeft(bits - 1)) >= 0
                || u.compareTo(BigInteger.ONE.shiftLeft(bits - 1).negate()) < 0;
    }

    @Override
    public void setByMove(BigDecimal v, boolean negative) {
        if (truncBin()) {
            setBin(negative && v.signum() > 0 ? v.negate() : v);
            return;
        }
        super.setByMove(v, negative);
    }

    @Override
    protected int displayDigits() {
        if (!truncBin()) {
            return digits;
        }
        switch (len) {
            case 1:
                return 3;
            case 2:
                return 5;
            case 4:
                return 10;
            default:
                return 20;
        }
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
