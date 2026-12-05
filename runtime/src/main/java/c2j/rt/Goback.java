package c2j.rt;

/** GOBACK / STOP RUN. 수행 중인 PERFORM 깊이와 상관없이 프로그램을 끝낸다. */
public final class Goback extends RuntimeException {
    public final boolean stopRun;

    public Goback(boolean stopRun) {
        super(null, null, false, false);
        this.stopRun = stopRun;
    }
}
