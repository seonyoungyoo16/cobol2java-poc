package c2j.rt;

import java.nio.file.Path;

/** SELECT/FD 하나. 파일 상태 코드를 FILE STATUS 항목에 써 준다. */
public abstract class CobolFile {
    public enum Mode { INPUT, OUTPUT, IO, EXTEND }

    protected final String name;
    protected final String assign;
    protected final Area record;
    protected Field statusField;
    protected Mode mode;
    protected String status = "00";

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
        return Path.of(p == null ? assign : p);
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
