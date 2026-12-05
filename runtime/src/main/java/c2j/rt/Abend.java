package c2j.rt;

/** 비정상 종료 (CEE3ABD). */
public final class Abend extends RuntimeException {
    public final int code;

    public Abend(int code) {
        super("ABEND U" + String.format("%04d", code));
        this.code = code;
    }
}
