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

    /**
     * MOVE 로 저장 (RT-33, harness/probes/batch/NEG0.cbl). 산술 결과(set)와 달리 보내는 쪽 부호를 그대로 쓴다:
     * 받는 쪽이 부호 있는 존드·팩드면 잘린 결과가 0이어도 음수 부호(-0)를 남긴다. 바이너리는 -0 이 없다.
     */
    public void setByMove(BigDecimal v, boolean negative) {
        BigInteger unscaled = v.setScale(scale, RoundingMode.DOWN).unscaledValue().abs().mod(BigInteger.TEN.pow(digits));
        storeUnscaled(unscaled, signed && negative && (unscaled.signum() != 0 || keepsNegativeZero()));
    }

    /** MOVE 에서 보내는 쪽이 음수인가. 기본은 값의 부호 (팩드 -0 은 양수로 읽힌다). */
    public boolean negativeForMove() {
        return get().signum() < 0;
    }

    /** 부호 바이트·니블로 -0 을 표현하는 형식인가 (존드·팩드). */
    protected boolean keepsNegativeZero() {
        return false;
    }

    /** ROUNDED: 절사 대신 반올림(0에서 먼 쪽). */
    public void setRounded(BigDecimal v) {
        set(v.setScale(scale, RoundingMode.HALF_UP));
    }

    /** ROUNDED MODE (RT-43). mode 가 null 이면 ROUNDED 없음(소수 아래 0 방향 절사). */
    public void set(BigDecimal v, RoundingMode mode) {
        set(mode == null ? v : v.setScale(scale, mode));
    }

    /**
     * SIZE ERROR 판정 (RT-44): 소수 자리를 맞춘(반올림 포함) 값의 정수 상위 자리가 PIC 자릿수를 넘는가.
     * 부호 없는 항목에 음수를 넣는 것은 SIZE ERROR 가 아니다(절댓값 저장).
     */
    public boolean overflows(BigDecimal v, RoundingMode mode) {
        BigInteger u = v.setScale(scale, mode == null ? RoundingMode.DOWN : mode).unscaledValue().abs();
        return u.compareTo(BigInteger.TEN.pow(digits)) >= 0;
    }

    public void set(long v) {
        set(BigDecimal.valueOf(v));
    }

    /** 부호 없는 자릿수 문자열 (숫자 → 영숫자 MOVE에서 사용). */
    public String unsignedDigits() {
        BigInteger u = get().abs().movePointRight(scale).toBigInteger().mod(BigInteger.TEN.pow(digits));
        String s = u.toString();
        return Text.repeat('0', Math.max(0, digits - s.length())) + s;
    }

    /** DISPLAY 형식. 기본은 GnuCOBOL pretty-display, DISPSIGN=COMPAT·SEP 는 IBM 형식. */
    @Override
    public String displayText() {
        if (CobOptions.current().dispSign != CobOptions.DispSign.GNU) {
            return ibmDisplayText(CobOptions.current().dispSign);
        }
        BigDecimal v = get();
        int n = displayDigits();
        String d = n == digits ? unsignedDigits() : digitsOf(v, n);
        StringBuilder sb = new StringBuilder();
        if (signed) {
            sb.append(v.signum() < 0 ? '-' : '+');
        }
        if (scale > n) {
            // 앞쪽 스케일 기호 P (PIC PP99 = .00dd): GnuCOBOL 은 P 자리를 0 으로 채워 보인다 (.0012)
            sb.append('.').append(Text.repeat('0', scale - n)).append(d);
        } else if (scale > 0) {
            sb.append(d, 0, n - scale).append('.').append(d.substring(n - scale));
        } else {
            sb.append(d);
        }
        return sb.toString();
    }

    private String digitsOf(BigDecimal v, int n) {
        String d = v.abs().movePointRight(scale).toBigInteger().mod(BigInteger.TEN.pow(n)).toString();
        return Text.repeat('0', Math.max(0, n - d.length())) + d;
    }

    /** DISPLAY 에 보일 자릿수. TRUNC=BIN 의 BINARY 는 바이트 용량만큼 늘어난다. */
    protected int displayDigits() {
        return digits;
    }

    /**
     * IBM DISPSIGN 형식 (IBM Enterprise COBOL 6.4 DISPSIGN 표): 소수점 없이 자릿수만 쓴다(소수점 생략은 가정, 문서 표에 V 예시 없음).
     * COMPAT: 음수면 마지막 자리를 음수 오버펀치로(11J), 양수·부호 없음은 숫자 그대로. 존드는 저장된 바이트 그대로(33C, 33L).
     * SEP: 부호 있는 항목은 앞에 +/-, 부호 없는 항목은 숫자만.
     */
    protected String ibmDisplayText(CobOptions.DispSign mode) {
        BigDecimal v = get();
        int n = displayDigits();
        String d = digitsOf(v, n);
        boolean neg = v.signum() < 0;
        if (!signed) {
            return d;
        }
        if (mode == CobOptions.DispSign.SEP) {
            return (neg ? '-' : '+') + d;
        }
        if (!neg) {
            return d;
        }
        return d.substring(0, n - 1) + ZonedField.NEG.charAt(d.charAt(n - 1) - '0');
    }

    /** 클래스 조건 NUMERIC. */
    public abstract boolean isValidNumeric();
}
