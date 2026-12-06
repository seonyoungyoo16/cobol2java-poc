package c2j.rt;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;

/**
 * ORGANIZATION SEQUENTIAL. 고정 길이 레코드(RECFM=F)는 줄바꿈 없이 레코드 바이트만 이어 쓴다.
 * 가변 길이(RECORD VARYING ... DEPENDING ON, RECFM=V)는 GnuCOBOL 기본 형식처럼 레코드마다
 * [길이 2바이트(빅엔디언) + 00 00] 머리 뒤에 그 길이만큼 쓴다.
 */
public class SequentialFile extends CobolFile {
    protected final int recordLength;
    private InputStream in;
    private OutputStream out;

    private Field lengthField;
    private int minLength;
    private int maxLength;

    public SequentialFile(String name, String assign, Area record, Field statusField, int recordLength) {
        super(name, assign, record, statusField);
        this.recordLength = recordLength;
    }

    /** 가변 길이 레코드로 쓴다. WRITE 때 lengthField 값이 레코드 길이다. */
    public SequentialFile varying(int min, int max, Field lengthField) {
        this.minLength = min;
        this.maxLength = max;
        this.lengthField = lengthField;
        return this;
    }

    @Override
    public void open(Mode m) {
        if (isOpen()) {
            setStatus("41");
            return;
        }
        try {
            switch (m) {
                case INPUT -> {
                    if (!Files.exists(path())) {
                        setStatus("35");
                        return;
                    }
                    in = new BufferedInputStream(Files.newInputStream(path()), 1 << 16);
                }
                case OUTPUT -> out = new BufferedOutputStream(Files.newOutputStream(path()), 1 << 16);
                case EXTEND -> out = new BufferedOutputStream(Files.newOutputStream(path(),
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND), 1 << 16);
                case IO -> {
                    setStatus("37");
                    return;
                }
            }
            mode = m;
            setStatus("00");
        } catch (IOException e) {
            setStatus("30");
        }
    }

    @Override
    public void close() {
        if (!isOpen()) {
            setStatus("42");
            return;
        }
        try {
            if (in != null) {
                in.close();
            }
            if (out != null) {
                out.close();
            }
            setStatus("00");
        } catch (IOException e) {
            setStatus("30");
        } finally {
            in = null;
            out = null;
            mode = null;
        }
    }

    @Override
    public void read() {
        if (mode != Mode.INPUT) {
            setStatus("47");
            return;
        }
        try {
            byte[] buf = readRecord();
            if (buf == null) {
                setStatus("10");
                return;
            }
            record.load(buf);
            setStatus("00");
        } catch (IOException e) {
            setStatus("30");
        }
    }

    protected byte[] readRecord() throws IOException {
        if (lengthField != null) {
            throw new CobolRuntimeException(name + ": READ of a variable-length (RECORD VARYING) file is not supported yet");
        }
        byte[] buf = in.readNBytes(recordLength);
        return buf.length == 0 ? null : buf;
    }

    @Override
    public void write() {
        if (mode != Mode.OUTPUT && mode != Mode.EXTEND) {
            setStatus("48");
            return;
        }
        try {
            if (lengthField != null) {
                int len = Cob.v(lengthField).intValue();
                if (len < minLength || len > maxLength) {
                    setStatus("44"); // 레코드 길이가 VARYING 범위를 벗어남
                    return;
                }
                out.write(new byte[]{(byte) (len >> 8), (byte) len, 0, 0});
                out.write(record.bytes, 0, len);
                setStatus("00");
                return;
            }
            writeRecord(out, record.bytes);
            setStatus("00");
        } catch (IOException e) {
            setStatus("30");
        }
    }

    protected void writeRecord(OutputStream os, byte[] rec) throws IOException {
        os.write(rec, 0, recordLength);
    }

    protected InputStream input() {
        return in;
    }

    /** EXTERNAL 파일: 이 I/O 문장의 FILE STATUS 항목 (RT-41). */
    public SequentialFile statusTo(Field f) {
        useStatus(f);
        return this;
    }
}
