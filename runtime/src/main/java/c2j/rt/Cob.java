package c2j.rt;

import java.io.BufferedOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/** 생성된 Java 코드가 호출하는 COBOL 문장 의미 모음. */
public final class Cob {
    private Cob() {
    }

    /** SYSOUT. 바이트를 그대로 내보내기 위해 ISO-8859-1. */
    public static PrintStream out = sysout();

    private static PrintStream sysout() {
        try {
            return new PrintStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 1 << 16), false,
                    StandardCharsets.ISO_8859_1.name());
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e); // ISO-8859-1 은 모든 JVM 이 지원한다
        }
    }

    /** 나눗셈 중간 결과 정밀도. GnuCOBOL의 십진 연산처럼 결과 저장 전 절사에 충분한 자릿수. */
    private static final int DIV_SCALE = 38;

    public static BigDecimal n(String literal) {
        return new BigDecimal(literal);
    }

    // ---------------------------------------------------------------- MOVE

    public static void move(Field src, Field... targets) {
        for (Field dst : targets) {
            moveOne(src, dst);
        }
    }

    private static void moveOne(Field src, Field dst) {
        if (dst instanceof EditedField && src instanceof NumericField && !src.isGroup()) {
            NumericField ns = (NumericField) src;
            ((EditedField) dst).edit(ns.get(), ns.negativeForMove()); // RT-37 편집
            return;
        }
        ZonedField zs = src instanceof ZonedField ? (ZonedField) src : null;
        ZonedField zd = dst instanceof ZonedField ? (ZonedField) dst : null;
        if (src.isGroup() || dst.isGroup()) {
            dst.setRawBytes(src.rawBytes());
        } else if (zs != null && zd != null && zs.digits == zd.digits && zs.scale == zd.scale
                && zs.signed == zd.signed) {
            // RT-42: 자릿수·소수 자릿수·부호가 같은 DISPLAY 숫자끼리는 GnuCOBOL 이 바이트를 그대로 복사한다
            // (부호 없는 형태로 저장된 부호 필드도 그대로, 원본도 정규화하지 않음: harness/probes/batch/MOVESAME)
            dst.setRawBytes(src.rawBytes());
        } else if (dst instanceof NumericField) {
            NumericField nd = (NumericField) dst;
            if (zs != null && zd != null && invalidInteger(zs) && zd.scale == 0) {
                zd.moveInvalidFrom(zs);
            } else if (src instanceof NumericField) {
                NumericField ns = (NumericField) src;
                nd.setByMove(ns.get(), ns.negativeForMove()); // RT-33: 음수 0 부호 유지
            } else {
                nd.set(alphaAsInteger(src.raw()));
            }
        } else if (zs != null && invalidInteger(zs)) {
            dst.setRaw(zs.raw()); // GnuCOBOL: 숫자가 아닌 바이트도 그대로 옮긴다
        } else if (src instanceof NumericField) {
            dst.setRaw(((NumericField) src).unsignedDigits());
        } else {
            dst.setRaw(src.raw());
        }
    }

    /** 숫자가 아닌 바이트가 든 부호 없는 정수 존드 필드인가. 이때만 바이트 단위 MOVE 규칙을 쓴다. */
    private static boolean invalidInteger(ZonedField z) {
        return !z.signed && z.scale == 0 && z.hasNonDigit();
    }

    public static void move(String literal, Field... targets) {
        for (Field dst : targets) {
            if (dst instanceof NumericField && !dst.isGroup()) {
                ((NumericField) dst).set(alphaAsInteger(literal));
            } else {
                dst.setRaw(literal);
            }
        }
    }

    public static void move(BigDecimal literal, Field... targets) {
        for (Field dst : targets) {
            if (dst instanceof EditedField) {
                ((EditedField) dst).edit(literal, literal.signum() < 0);
            } else if (dst instanceof NumericField) {
                ((NumericField) dst).setByMove(literal, literal.signum() < 0); // RT-33: MOVE -0.004 → -0.00
            } else {
                dst.setRaw(literal.abs().toPlainString().replace(".", ""));
            }
        }
    }

    public static void move(Figurative f, Field... targets) {
        for (Field dst : targets) {
            if (f == Figurative.ZERO && dst instanceof NumericField) {
                ((NumericField) dst).set(BigDecimal.ZERO);
            } else if (f == Figurative.ZERO && dst instanceof EditedField) {
                ((EditedField) dst).edit(BigDecimal.ZERO, false);
            } else {
                dst.fill(f.fill);
            }
        }
    }

    /** MOVE ALL '문자열' (RT-34): 받는 항목 길이만큼 반복. 숫자 항목은 자릿수만큼 반복한 문자열을 정수로 옮긴다. */
    public static void move(AllLiteral a, Field... targets) {
        for (Field dst : targets) {
            if (dst instanceof NumericField && !dst.isGroup()) {
                NumericField nd = (NumericField) dst;
                nd.set(alphaAsInteger(a.repeatTo(nd.digits)));
            } else {
                dst.setRawBytes(a.repeatTo(dst.length()).getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            }
        }
    }

    private static BigDecimal alphaAsInteger(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            sb.append(c >= '0' && c <= '9' ? c : (char) ('0' + (c & 0x0F) % 10));
        }
        return sb.length() == 0 ? BigDecimal.ZERO : new BigDecimal(sb.toString());
    }

    // ---------------------------------------------------------------- 표 (OCCURS)

    /**
     * 첨자 하나를 검사하고 0부터 세는 위치로 바꾼다 (docs/spec/occurs.md "원본과 다르게 동작하는 부분" 2).
     * 원본(NOSSRANGE)은 표 밖을 그대로 읽고 쓰지만, 변환본은 1 ≤ 첨자 ≤ 횟수 를 첨자마다 검사해 멈춘다.
     */
    public static int sub(int subscript, int occurs, String item) {
        if (subscript < 1 || subscript > occurs) {
            throw new CobolRuntimeException("subscript out of range: " + item + " subscript " + subscript
                    + " (allowed 1.." + occurs + ")");
        }
        return subscript - 1;
    }

    /**
     * SSRANGE=NO (원본 NOSSRANGE): 첨자를 검사하지 않고 주소대로 쓴다. 원소가 01 영역 밖으로 나가면 원본은 다른 저장 영역을
     * 읽고 쓰지만 변환본은 재현할 수 없으므로 멈춘다.
     */
    public static int within(int offset, int length, Area area, String item) {
        if (offset < 0 || offset + length > area.size()) {
            throw new CobolRuntimeException("subscript outside the record: " + item + " at offset " + offset
                    + " (record length " + area.size() + ")");
        }
        return offset;
    }

    // ---------------------------------------------------------------- 산술

    /** 산술식에서 항목 값. */
    public static BigDecimal v(Field f) {
        if (f instanceof NumericField) {
            return ((NumericField) f).get();
        }
        return alphaAsInteger(f.raw());
    }

    /** 0으로 나누기. ON SIZE ERROR 가 있는 문장에서는 SIZE ERROR 로 처리된다 (RT-44). */
    public static final class DivideByZero extends CobolRuntimeException {
        public DivideByZero() {
            super("divide by zero");
        }
    }

    public static BigDecimal div(BigDecimal a, BigDecimal b) {
        if (b.signum() == 0) {
            throw new DivideByZero();
        }
        return a.divide(b, DIV_SCALE, RoundingMode.DOWN);
    }

    public static BigDecimal pow(BigDecimal a, BigDecimal b) {
        if (b.scale() <= 0 || b.stripTrailingZeros().scale() <= 0) {
            return a.pow(b.intValueExact(), MathContext.DECIMAL128);
        }
        return BigDecimal.valueOf(Math.pow(a.doubleValue(), b.doubleValue()));
    }

    public static void compute(NumericField target, BigDecimal value, boolean rounded) {
        if (rounded) {
            target.setRounded(value);
        } else {
            target.set(value);
        }
    }

    /** ROUNDED MODE 가 있는 산술 저장 (RT-43). mode 가 null 이면 절사. */
    public static void compute(NumericField target, BigDecimal value, RoundingMode mode) {
        target.set(value, mode);
    }

    /** ON SIZE ERROR 가 있는 문장의 식 계산: 0으로 나누면 null(= SIZE ERROR). */
    public static BigDecimal sized(java.util.function.Supplier<BigDecimal> expr) {
        try {
            return expr.get();
        } catch (DivideByZero e) {
            return null;
        }
    }

    /**
     * ON SIZE ERROR 가 있는 문장의 저장 (RT-44, harness/probes/arith/SIZEERR.cbl): SIZE ERROR 면 받는 항목을 바꾸지 않고
     * true. 받는 항목이 여럿이면 항목마다 따로 판정한다(넘치지 않는 항목은 저장된다).
     */
    public static boolean sizeCompute(NumericField target, BigDecimal value, RoundingMode mode) {
        if (value == null || target.overflows(value, mode)) {
            return true;
        }
        target.set(value, mode);
        return false;
    }

    public static void add(BigDecimal value, NumericField target, boolean rounded) {
        compute(target, target.get().add(value), rounded);
    }

    public static void subtract(BigDecimal value, NumericField target, boolean rounded) {
        compute(target, target.get().subtract(value), rounded);
    }

    /**
     * FUNCTION MOD(a, b) (RT-36): a - b × FUNCTION INTEGER(a / b), INTEGER 는 내림. 결과 부호는 b 를 따른다.
     * b 가 0 이면 GnuCOBOL 처럼 0 (harness/probes/batch/FUNC.cbl).
     */
    public static BigDecimal mod(BigDecimal a, BigDecimal b) {
        if (b.signum() == 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal q = a.divide(b, 0, java.math.RoundingMode.FLOOR);
        return a.subtract(b.multiply(q));
    }

    /**
     * FUNCTION UPPER-CASE (RT-38): 영문 소문자 a-z 만 대문자로. 다른 바이트(숫자·기호·한글 UTF-8 바이트)는 그대로
     * (GnuCOBOL 3.1.2 는 C 로캘 toupper, samples/signon 검증).
     */
    public static String upperCase(Object x) {
        char[] c = text(x).toCharArray();
        for (int i = 0; i < c.length; i++) {
            if (c[i] >= 'a' && c[i] <= 'z') {
                c[i] = (char) (c[i] - 32);
            }
        }
        return new String(c);
    }

    /** FUNCTION ORD (RT-45): 첫 바이트의 서수(바이트 값 + 1). 팩드·EBCDIC 바이트를 확인할 때 쓴다. */
    public static BigDecimal ord(Object x) {
        String t = text(x);
        return BigDecimal.valueOf(t.isEmpty() ? 1 : (t.charAt(0) & 0xFF) + 1);
    }

    /** FUNCTION LOWER-CASE (RT-38): 영문 대문자 A-Z 만 소문자로. */
    public static String lowerCase(Object x) {
        char[] c = text(x).toCharArray();
        for (int i = 0; i < c.length; i++) {
            if (c[i] >= 'A' && c[i] <= 'Z') {
                c[i] = (char) (c[i] + 32);
            }
        }
        return new String(c);
    }

    private static String text(Object x) {
        if (x instanceof Field) {
            return ((Field) x).raw();
        }
        if (x instanceof BigDecimal) {
            return ((BigDecimal) x).toPlainString();
        }
        return x.toString();
    }

    private static final java.time.LocalDate DAY_ONE = java.time.LocalDate.of(1600, 12, 31);

    /**
     * FUNCTION INTEGER-OF-DATE(YYYYMMDD) (RT-38): 1601-01-01 을 1 로 하는 날 수. 1601~9999 년의 실제 날짜가 아니면 0
     * (GnuCOBOL 은 EC-ARGUMENT-FUNCTION 을 세우고 0 을 돌려준다).
     */
    public static BigDecimal integerOfDate(BigDecimal ymd) {
        long v = ymd.longValue();
        int y = (int) (v / 10000);
        int m = (int) (v / 100 % 100);
        int d = (int) (v % 100);
        if (v < 0 || y < 1601 || y > 9999) {
            return BigDecimal.ZERO;
        }
        try {
            return BigDecimal.valueOf(java.time.temporal.ChronoUnit.DAYS.between(DAY_ONE, java.time.LocalDate.of(y, m, d)));
        } catch (java.time.DateTimeException e) {
            return BigDecimal.ZERO;
        }
    }

    // ---------------------------------------------------------------- 비교

    /** COBOL 비교. 둘 다 숫자면 값 비교, 아니면 공백 채움 영숫자 비교. */
    public static int cmp(Object a, Object b) {
        if (isNumericOperand(a, b) && isNumericOperand(b, a)) {
            return numValue(a).compareTo(numValue(b));
        }
        String sa = alphaValue(a, b);
        String sb = alphaValue(b, a);
        CobOptions o = CobOptions.current();
        int n = Math.max(sa.length(), sb.length());
        for (int i = 0; i < n; i++) {
            char ca = i < sa.length() ? sa.charAt(i) : ' ';
            char cb = i < sb.length() ? sb.charAt(i) : ' ';
            if (ca != cb) {
                // 비교 순서: ASCII 는 바이트 값, COLLATE=EBCDIC 은 cp037 코드 순서 (docs/spec/compile-options.md)
                return o.weight(ca) < o.weight(cb) ? -1 : 1;
            }
        }
        return 0;
    }

    public static boolean eq(Object a, Object b) {
        return cmp(a, b) == 0;
    }

    private static boolean isNumericOperand(Object x, Object other) {
        if (x instanceof Field) {
            Field f = (Field) x;
            return f.isNumericCategory() && !f.isGroup();
        }
        if (x instanceof BigDecimal) {
            return true;
        }
        if (x == Figurative.ZERO) {
            return !(other instanceof Field) || ((Field) other).isNumericCategory();
        }
        return false;
    }

    private static BigDecimal numValue(Object x) {
        if (x instanceof NumericField) {
            return ((NumericField) x).get();
        }
        if (x instanceof BigDecimal) {
            return (BigDecimal) x;
        }
        return BigDecimal.ZERO;
    }

    private static String alphaValue(Object x, Object other) {
        if (x instanceof ZonedField && ((ZonedField) x).signed && !CobOptions.current().zwb) {
            return ((ZonedField) x).raw(); // NOZWB: 부호 있는 존드 숫자를 영숫자와 비교할 때 부호(오버펀치)를 떼지 않는다
        }
        if (x instanceof NumericField && !((NumericField) x).isGroup()) {
            return ((NumericField) x).unsignedDigits();
        }
        if (x instanceof Field) {
            return ((Field) x).raw();
        }
        if (x instanceof BigDecimal) {
            return ((BigDecimal) x).abs().toPlainString();
        }
        if (x instanceof Figurative) {
            int n = other instanceof Field ? ((Field) other).length() : other.toString().length();
            return Text.repeat((char) (((Figurative) x).fill & 0xFF), Math.max(1, n));
        }
        if (x instanceof AllLiteral) {
            AllLiteral al = (AllLiteral) x;
            // ALL 리터럴은 상대 항목 길이만큼 반복하고 넘치면 자른다 (GnuCOBOL 3.1.2 실측: ALL "12" = X(1) "1" 은 참, NIST NC250A)
            if (other instanceof Field) {
                return al.repeatTo(((Field) other).length());
            }
            return al.repeatTo(Math.max(al.text().length(), other.toString().length()));
        }
        return x.toString();
    }

    public static boolean isNumeric(Field f) {
        if (f instanceof NumericField) {
            return ((NumericField) f).isValidNumeric();
        }
        String s = f.raw();
        if (s.isEmpty()) {
            return false;
        }
        for (char c : s.toCharArray()) {
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    public static boolean isAlphabetic(Field f) {
        for (char c : f.raw().toCharArray()) {
            if (!(c == ' ' || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z'))) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- DISPLAY

    public static void display(Object... items) {
        StringBuilder sb = new StringBuilder();
        for (Object o : items) {
            if (o instanceof Field) {
                sb.append(((Field) o).displayText());
            } else if (o instanceof BigDecimal) {
                sb.append(((BigDecimal) o).toPlainString());
            } else if (o instanceof Figurative) {
                sb.append((char) (((Figurative) o).fill & 0xFF));
            } else {
                sb.append(o);
            }
        }
        out.print(sb);
        out.print('\n');
    }

    // ---------------------------------------------------------------- STRING

    /** STRING 원본 하나. delimiter가 null이면 DELIMITED BY SIZE. */
    public static final class StrPart {
        private final Object source;
        private final Object delimiter;

        public StrPart(Object source, Object delimiter) {
            this.source = source;
            this.delimiter = delimiter;
        }

        public Object source() {
            return source;
        }

        public Object delimiter() {
            return delimiter;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof StrPart)) {
                return false;
            }
            StrPart p = (StrPart) o;
            return java.util.Objects.equals(source, p.source) && java.util.Objects.equals(delimiter, p.delimiter);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(source, delimiter);
        }

        @Override
        public String toString() {
            return "StrPart[source=" + source + ", delimiter=" + delimiter + "]";
        }
    }

    public static StrPart part(Object source, Object delimiter) {
        return new StrPart(source, delimiter);
    }

    /** STRING ... INTO target. 채운 만큼만 바꾸고 나머지는 그대로 둔다. 넘치면 true(OVERFLOW). */
    public static boolean string(Field into, StrPart... parts) {
        int pos = 0;
        byte[] buf = into.area().bytes;
        for (StrPart p : parts) {
            Object src = p.source();
            String s = src instanceof Field ? ((Field) src).raw()
                    : src instanceof BigDecimal ? ((BigDecimal) src).toPlainString() : src.toString();
            Object del = p.delimiter();
            if (del != null) {
                String d = del instanceof Field ? ((Field) del).raw()
                        : del instanceof Figurative ? String.valueOf((char) (((Figurative) del).fill & 0xFF)) : del.toString();
                int i = s.indexOf(d);
                if (i >= 0) {
                    s = s.substring(0, i);
                }
            }
            for (char c : s.toCharArray()) {
                if (pos >= into.length()) {
                    return true;
                }
                buf[into.offset() + pos++] = (byte) c;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- FUNCTION

    private static final DateTimeFormatter CD = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    /**
     * FUNCTION CURRENT-DATE (21자). 환경변수 C2J_FIXED_TIME="yyyy-MM-dd HH:mm:ss" 가 있으면 그 시각으로 고정한다
     * (원본 쪽 libfaketime 고정과 같은 조건으로 비교하기 위함).
     */
    public static String currentDate() {
        String fixed = System.getProperty("c2j.fixedTime", System.getenv("C2J_FIXED_TIME"));
        ZoneId zone = ZoneId.systemDefault();
        ZonedDateTime now;
        if (fixed != null && !Text.isBlank(fixed)) {
            now = LocalDateTime.parse(fixed.trim().replace(' ', 'T')).atZone(zone);
        } else {
            now = ZonedDateTime.now(zone);
        }
        int hundredths = now.getNano() / 10_000_000;
        int offsetMin = now.getOffset().getTotalSeconds() / 60;
        char sign = offsetMin < 0 ? '-' : '+';
        offsetMin = Math.abs(offsetMin);
        return now.format(CD) + String.format("%02d%c%02d%02d", hundredths, sign, offsetMin / 60, offsetMin % 60);
    }

    // ---------------------------------------------------------------- CALL

    /** 실행 단위에 올라온 피호출 프로그램 (프로그램 이름 → 인스턴스). */
    private static final java.util.Map<String, CobolProgram> RUN_UNIT = new java.util.HashMap<>();

    /** 피호출 프로그램을 직접 등록한다 (테스트·다른 패키지의 프로그램). */
    public static void register(String program, CobolProgram instance) {
        RUN_UNIT.put(program, instance);
    }

    /** 실행 단위를 비운다 (CANCEL 전체에 해당, 테스트용). */
    public static void resetRunUnit() {
        RUN_UNIT.clear();
        EXTERNAL_AREAS.clear();
        EXTERNAL_INIT.clear();
        EXTERNAL_FILES.clear();
    }

    // ---------------------------------------------------------------- EXTERNAL (RT-41)

    private static final java.util.Map<String, Area> EXTERNAL_AREAS = new java.util.HashMap<>();
    private static final java.util.Set<String> EXTERNAL_INIT = new java.util.HashSet<>();
    private static final java.util.Map<String, CobolFile> EXTERNAL_FILES = new java.util.HashMap<>();

    /** EXTERNAL 항목·EXTERNAL 파일 레코드의 영역. 같은 이름은 실행 단위에서 하나이고 길이가 같아야 한다. */
    public static Area externalArea(String name, int size) {
        Area a = EXTERNAL_AREAS.computeIfAbsent(name, k -> new Area(size));
        if (a.size() != size) {
            throw new CobolRuntimeException("EXTERNAL " + name + ": size " + size + " differs from " + a.size());
        }
        return a;
    }

    /** 이 EXTERNAL 항목을 처음 쓰는 프로그램이면 true (그 프로그램만 VALUE 로 초기화한다). */
    public static boolean externalFirstUse(String name) {
        return EXTERNAL_INIT.add(name);
    }

    /** EXTERNAL 파일 연결. 처음 부른 프로그램이 만들고 이후 프로그램은 같은 연결을 쓴다. */
    @SuppressWarnings("unchecked")
    public static <T extends CobolFile> T externalFile(String name, java.util.function.Supplier<T> create) {
        return (T) EXTERNAL_FILES.computeIfAbsent(name, k -> create.get());
    }

    /** 특수 레지스터 RETURN-CODE (RT-32): 실행 단위가 나눠 쓰는 S9(9) BINARY 4바이트. 객체는 하나만 두고 값만 지운다. */
    private static final Area RETURN_CODE = new Area(4);

    public static Area returnCodeArea() {
        return RETURN_CODE;
    }

    /** 지금 RETURN-CODE 값. 실행 단위가 끝나면 프로세스 종료 코드가 된다. */
    public static int returnCode() {
        return new BinaryField("RETURN-CODE", RETURN_CODE, 0, 9, 0, true).get().intValue();
    }

    /** 새 실행 단위를 시작할 때 RETURN-CODE 를 0으로 되돌린다. */
    static void resetReturnCode() {
        java.util.Arrays.fill(RETURN_CODE.bytes, (byte) 0);
    }

    /** 실행 단위에서 만든 파일들. 끝날 때 열린 채로 남은 파일을 닫는다. */
    private static final java.util.List<CobolFile> FILES = new java.util.ArrayList<>();

    static synchronized void registerFile(CobolFile f) {
        FILES.add(f);
    }

    /**
     * 실행 단위가 끝날 때(GOBACK·STOP RUN·ABEND) 닫지 않은 파일을 닫는다.
     * CLOSE 없이 끝나는 프로그램(CardDemo CBACT01C 의 출력 파일 3개)도 원본처럼 쓴 레코드가 남는다.
     */
    public static synchronized void closeOpenFiles() {
        for (CobolFile f : FILES) {
            if (f.isOpen()) {
                f.close();
            }
        }
        FILES.clear();
    }

    /**
     * 피호출 프로그램을 찾는다: 등록된 인스턴스, 없으면 호출자와 같은 패키지의 변환 클래스
     * (프로그램 이름 CBSTM03B → 클래스 Cbstm03b, 변환기의 이름 규칙과 같다).
     */
    static CobolProgram subprogram(String program, Class<?> caller) {
        CobolProgram p = findSubprogram(program, caller);
        if (p == null) {
            throw new CobolRuntimeException("CALL '" + program + "' is not available (" + packageOf(caller) + "." + className(program) + ")");
        }
        return p;
    }

    /** 피호출 프로그램을 찾는다. 변환된 클래스가 없으면 null (CALL ON EXCEPTION). */
    static CobolProgram findSubprogram(String program, Class<?> caller) {
        CobolProgram p = RUN_UNIT.get(program);
        if (p != null) {
            return p;
        }
        String cls = packageOf(caller) + "." + className(program);
        try {
            p = (CobolProgram) Class.forName(cls, true, caller.getClassLoader()).getDeclaredConstructor().newInstance();
        } catch (ClassNotFoundException e) {
            return null;
        } catch (ReflectiveOperationException | ClassCastException e) {
            throw new CobolRuntimeException("CALL '" + program + "' is not available (" + cls + ")");
        }
        RUN_UNIT.put(program, p);
        return p;
    }

    /** 변환기 JavaGenerator.upperCamel 과 같은 규칙. */
    /** 클래스의 패키지 이름. Class.getPackageName(Java 9)과 같다. */
    static String packageOf(Class<?> c) {
        String n = c.getName();
        int i = n.lastIndexOf('.');
        return i < 0 ? "" : n.substring(0, i);
    }

    static String className(String program) {
        StringBuilder sb = new StringBuilder();
        for (String part : program.toLowerCase(java.util.Locale.ROOT).split("[-_]+")) {
            if (!part.isEmpty()) {
                sb.append(sb.length() == 0 ? part : Character.toUpperCase(part.charAt(0)) + part.substring(1));
            }
        }
        String s = sb.toString();
        if (s.isEmpty() || Character.isDigit(s.charAt(0))) {
            s = "p" + s;
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** LE 서비스 호출. CEE3ABD(비정상 종료)만 지원한다. 변환 프로그램 사이의 CALL 은 CobolProgram.callProgram. */
    public static void call(String program, Field... args) {
        if (program.equals("CEE3ABD")) {
            int code = args.length > 0 && args[0] instanceof NumericField ? ((NumericField) args[0]).get().intValue() : 0;
            throw new Abend(code);
        }
        throw new CobolRuntimeException("CALL '" + program + "' is not available");
    }
}
