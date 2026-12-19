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
 *
 * <p>WRITE … BEFORE/AFTER ADVANCING 은 GnuCOBOL 3.1.2 (fileio.c cob_file_write_opt) 와 같은 바이트를 쓴다
 * (docs/spec/write-advancing.md): n 줄 → LF n개, 0 줄 → CR 하나, PAGE → FF 하나. AFTER 는 레코드 앞, BEFORE 는 뒤.
 * AFTER 로 쓴 뒤 BEFORE 없이 CLOSE 하면 LF 하나를 더 쓴다. 옵션 값은 cobc 가 만드는 cob_write 옵션과 같은 정수
 * (AFTER/BEFORE + LINES + n) 이므로 음수·65535 초과 n 도 GnuCOBOL 과 같은 비트로 해석된다.
 */
public class SequentialFile extends CobolFile {
    /** cob_write 옵션 비트 (libcob common.h COB_WRITE_*). */
    public static final int MASK = 0x0000FFFF;
    public static final int LINES = 0x00010000;
    public static final int PAGE = 0x00020000;
    public static final int AFTER = 0x00100000;
    public static final int BEFORE = 0x00200000;
    /** WRITE … AFTER ADVANCING n LINES 의 옵션은 AFTER_LINES + n (cobc 와 같은 덧셈). */
    public static final int AFTER_LINES = AFTER | LINES;
    public static final int BEFORE_LINES = BEFORE | LINES;
    public static final int AFTER_PAGE = AFTER | PAGE;
    public static final int BEFORE_PAGE = BEFORE | PAGE;

    protected final int recordLength;
    /** AFTER ADVANCING 으로 쓴 뒤 줄이 아직 끝나지 않음: CLOSE 때 LF 를 쓴다 (GnuCOBOL flag_needs_nl). */
    protected boolean needsNewline;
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
            needsNewline = false;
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
                if (needsNewline) {
                    out.write('\n');
                }
                out.close();
            }
            setStatus("00");
        } catch (IOException e) {
            setStatus("30");
        } finally {
            in = null;
            out = null;
            mode = null;
            needsNewline = false;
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
        write(0);
    }

    /** WRITE … ADVANCING. opt 는 AFTER_LINES + n, BEFORE_LINES + n, AFTER_PAGE, BEFORE_PAGE 중 하나 (0 은 ADVANCING 없음). */
    public void write(int opt) {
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
            if ((opt & AFTER) != 0) {
                advance(opt);
                needsNewline = true;
            }
            writeRecord(out, record.bytes, opt);
            if ((opt & BEFORE) != 0) {
                advance(opt);
                needsNewline = false;
            }
            setStatus("00");
        } catch (IOException e) {
            setStatus("30");
        }
    }

    /** opt 는 이 WRITE 의 ADVANCING 옵션 (줄 순차 파일이 줄 끝을 정할 때 쓴다). */
    protected void writeRecord(OutputStream os, byte[] rec, int opt) throws IOException {
        os.write(rec, 0, recordLength);
    }

    /** cob_file_write_opt: LINES 비트가 있으면 n 줄(0 이면 CR), 아니고 PAGE 비트가 있으면 FF, 둘 다 없으면 아무것도 쓰지 않는다. */
    private void advance(int opt) throws IOException {
        if ((opt & LINES) != 0) {
            int n = opt & MASK;
            if (n == 0) {
                out.write('\r');
            } else {
                for (int i = 0; i < n; i++) {
                    out.write('\n');
                }
            }
        } else if ((opt & PAGE) != 0) {
            out.write('\f');
        }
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
