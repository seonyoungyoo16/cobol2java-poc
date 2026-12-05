package c2j.rt;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

/** PIC 9 계열 항목의 공통 의미: 자릿수, 소수 자릿수, 부호, 잘림. */
public abstract class NumericField extends Field {
    public final int digits;
    public final int scale;
    public final boolean signed;

    protected NumericField(String cobolName, Area area, int off, int len, int digits, int scale, boolean signed) {
        super(cobolName, area, off, len);
        this.digits = digits;
        this.scale = scale;
        this.signed = signed;
    }

    @Override
    public final boolean isNumericCategory() {
        return true;
    }

    /** 값을 읽는다. 구현에 따라 GnuCOBOL처럼 부호 바이트를 정규화하는 부수효과가 있다. */
    public abstract BigDecimal get();

    /** 이미 PIC에 맞춰진 비율 없는 정수(unscaled)를 저장한다. */
    protected abstract void storeUnscaled(BigInteger unscaled, boolean negative);

    /** COBOL 저장 규칙: 소수 아래는 0 방향 절사, 정수 상위 자리는 잘림, 부호 없는 필드는 절댓값. */
    public void set(BigDecimal v) {
        BigDecimal scaled = v.setScale(scale, RoundingMode.DOWN);
        BigInteger unscaled = scaled.unscaledValue();
        boolean negative = unscaled.signum() < 0;
        unscaled = unscaled.abs().mod(BigInteger.TEN.pow(digits));
        if (!signed || unscaled.signum() == 0) {
            negative = false;
        }
        storeUnscaled(unscaled, negative);
    }

    /** ROUNDED: 절사 대신 반올림(0에서 먼 쪽). */
    public void setRounded(BigDecimal v) {
        set(v.setScale(scale, RoundingMode.HALF_UP));
    }

    public void set(long v) {
        set(BigDecimal.valueOf(v));
    }

    /** 부호 없는 자릿수 문자열 (숫자 → 영숫자 MOVE에서 사용). */
    public String unsignedDigits() {
        BigInteger u = get().abs().movePointRight(scale).toBigInteger().mod(BigInteger.TEN.pow(digits));
        String s = u.toString();
        return "0".repeat(Math.max(0, digits - s.length())) + s;
    }

    /** GnuCOBOL pretty-display 형식. */
    @Override
    public String displayText() {
        BigDecimal v = get();
        String d = unsignedDigits();
        StringBuilder sb = new StringBuilder();
        if (signed) {
            sb.append(v.signum() < 0 ? '-' : '+');
        }
        if (scale > 0) {
            sb.append(d, 0, digits - scale).append('.').append(d.substring(digits - scale));
        } else {
            sb.append(d);
        }
        return sb.toString();
    }

    /** 클래스 조건 NUMERIC. */
    public abstract boolean isValidNumeric();
}
