package c2j.rt;

import java.nio.file.Path;
import java.nio.file.Paths;

/** SELECT/FD 하나. 파일 상태 코드를 FILE STATUS 항목에 써 준다. */
public abstract class CobolFile {
    public enum Mode { INPUT, OUTPUT, IO, EXTEND }

    protected final String name;
    protected final String assign;
    protected final Area record;
    protected Field statusField;
    protected Mode mode;
    protected String status = "00";
    /** SELECT OPTIONAL: 없는 파일을 열면 35 가 아니라 05 (INPUT 은 빈 파일처럼 읽고, I-O·EXTEND 는 파일을 만든다). */
    protected boolean optional;
    /** CLOSE … WITH LOCK 으로 닫힘: 이 실행 단위에서 다시 OPEN 하면 38. */
    protected boolean locked;

    protected CobolFile(String name, String assign, Area record, Field statusField) {
        this.name = name;
        this.assign = assign;
        this.record = record;
        this.statusField = statusField;
        Cob.registerFile(this);
    }

    /** ASSIGN 이름을 실제 경로로: 환경변수 DD_이름 → 시스템 속성 dd.이름 → 환경변수 이름 → 이름 그대로 (GnuCOBOL 규칙과 같음). */
    protected Path path() {
        String p = System.getenv("DD_" + assign);
        if (p == null) {
            p = System.getProperty("dd." + assign);
        }
        if (p == null) {
            p = System.getenv(assign);
        }
        return Paths.get(p == null ? assign : p);
    }

    /** EXTERNAL 파일: I/O 문장을 실행하는 프로그램의 FILE STATUS 항목으로 상태를 돌려준다 (RT-41). */
    protected final void useStatus(Field f) {
        statusField = f;
    }

    protected void setStatus(String s) {
        status = s;
        if (statusField != null) {
            statusField.setRaw(s);
        } else if (s.charAt(0) >= '3') {
            throw new CobolRuntimeException(name + " I/O error, status " + s);
        }
    }

    public String status() {
        return status;
    }

    public boolean ok() {
        return status.charAt(0) == '0';
    }

    public boolean atEnd() {
        return status.equals("10");
    }

    public boolean invalidKey() {
        return status.charAt(0) == '2';
    }

    public abstract void open(Mode mode);

    public abstract void close();

    /** SELECT OPTIONAL 파일로 표시한다 (생성 코드: CobolFile.optional(new SequentialFile(...))). */
    public static <T extends CobolFile> T optional(T f) {
        f.optional = true;
        return f;
    }

    /**
     * CLOSE … WITH LOCK (GnuCOBOL 3.1.2 실측): 닫는 것은 보통 CLOSE 와 같고, 그 뒤 OPEN 은 모드와 상관없이 38 이다.
     * 잠긴 파일을 다시 CLOSE 하면 00 이고 잠금이 풀린다.
     */
    public void closeWithLock() {
        close();
        if (ok()) {
            locked = true;
        }
    }

    /** OPEN 을 할 수 없으면 상태를 쓰고 true: 이미 열림 41, WITH LOCK 으로 닫힘 38. */
    protected boolean openRefused() {
        if (isOpen()) {
            setStatus("41");
            return true;
        }
        if (locked) {
            setStatus("38");
            return true;
        }
        return false;
    }

    /** 열리지 않은 파일의 CLOSE: 42. WITH LOCK 으로 닫힌 파일이면 00 이고 잠금을 푼다 (GnuCOBOL 3.1.2 실측). */
    protected void closeNotOpen() {
        if (locked) {
            locked = false;
            setStatus("00");
        } else {
            setStatus("42");
        }
    }

    /** 순차 READ (NEXT). */
    public abstract void read();

    /** 키 READ. keyIndex 0은 주 키, 1부터는 보조 키. */
    public void readKey(int keyIndex) {
        throw new CobolRuntimeException(name + ": keyed READ not supported for this organization");
    }

    public abstract void write();

    public void rewrite() {
        throw new CobolRuntimeException(name + ": REWRITE not supported for this organization");
    }

    protected boolean isOpen() {
        return mode != null;
    }
}
