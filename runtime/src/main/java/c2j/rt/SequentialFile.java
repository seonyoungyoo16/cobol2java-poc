package c2j.rt;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;

/** ORGANIZATION SEQUENTIAL, 고정 길이 레코드 (RECFM=F). 줄바꿈 없이 레코드 바이트만 이어 쓴다. */
public class SequentialFile extends CobolFile {
    protected final int recordLength;
    private InputStream in;
    private OutputStream out;

    public SequentialFile(String name, String assign, Area record, Field statusField, int recordLength) {
        super(name, assign, record, statusField);
        this.recordLength = recordLength;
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
}
