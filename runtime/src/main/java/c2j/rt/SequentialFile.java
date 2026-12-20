package c2j.rt;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;

/**
 * ORGANIZATION SEQUENTIAL. 고정 길이 레코드(RECFM=F)는 줄바꿈 없이 레코드 바이트만 이어 쓴다.
 * 레코드 길이가 여럿인 파일(RECORD VARYING, RECORD CONTAINS m TO n, 길이가 다른 01)은 GnuCOBOL 기본 형식처럼 레코드마다
 * [길이 2바이트(빅엔디언) + 00 00] 머리 뒤에 그 길이만큼 쓴다. OPEN I-O 는 READ 한 레코드 자리에 REWRITE 한다.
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
    /** OPEN I-O: READ 와 REWRITE 를 같은 파일에서 한다. */
    private RandomAccessFile io;
    /** I-O 에서 마지막으로 READ 한 레코드의 시작 위치(길이 머리 포함)와 길이. REWRITE 하면 지운다 (-1). */
    private long lastReadPos = -1;
    private int lastReadLen;

    /** 가변 길이 형식: 레코드마다 [길이 2바이트(빅엔디언) + 00 00] 머리 뒤에 그 길이만큼 쓴다. */
    private boolean variable;
    private Field lengthField;
    private int minLength;
    private int maxLength;

    public SequentialFile(String name, String assign, Area record, Field statusField, int recordLength) {
        super(name, assign, record, statusField);
        this.recordLength = recordLength;
    }

    /** 가변 길이 레코드로 쓴다. WRITE 때 lengthField 값이 레코드 길이고, READ 하면 읽은 길이를 넣는다. */
    public SequentialFile varying(int min, int max, Field lengthField) {
        variable(min, max);
        this.lengthField = lengthField;
        return this;
    }

    /**
     * 레코드 길이가 여럿인 파일 (FD 의 01 길이가 다르거나 RECORD CONTAINS m TO n, DEPENDING ON 없는 RECORD VARYING).
     * GnuCOBOL 3.1.2 처럼 가변 길이 형식으로 쓰고, WRITE 길이는 WRITE 에 쓴 01 의 길이다.
     */
    public SequentialFile variable(int min, int max) {
        this.variable = true;
        this.minLength = min;
        this.maxLength = max;
        return this;
    }

    /** OPEN I-O 를 할 수 있는 형식인가 (줄 순차 파일은 GnuCOBOL 이 컴파일하지 않는다). */
    protected boolean supportsIo() {
        return true;
    }

    @Override
    public void open(Mode m) {
        if (openRefused()) {
            return;
        }
        String st = "00";
        try {
            boolean exists = Files.exists(path());
            if (m == Mode.IO && !supportsIo()) {
                setStatus("37");
                return;
            }
            if (!exists && m != Mode.OUTPUT) {
                if (!optional) {
                    setStatus("35");
                    return;
                }
                st = "05"; // SELECT OPTIONAL: INPUT 은 빈 파일처럼, I-O·EXTEND 는 파일을 만든다
            }
            switch (m) {
                case INPUT:
                    in = exists ? new BufferedInputStream(Files.newInputStream(path()), 1 << 16)
                            : new ByteArrayInputStream(new byte[0]);
                    break;
                case OUTPUT:
                    out = new BufferedOutputStream(Files.newOutputStream(path()), 1 << 16);
                    break;
                case EXTEND:
                    out = new BufferedOutputStream(Files.newOutputStream(path(),
                            StandardOpenOption.CREATE, StandardOpenOption.APPEND), 1 << 16);
                    break;
                case IO:
                    io = new RandomAccessFile(path().toFile(), "rw");
                    break;
                default:
                    break;
            }
            mode = m;
            needsNewline = false;
            lastReadPos = -1;
            setStatus(st);
        } catch (IOException e) {
            setStatus("30");
        }
    }

    @Override
    public void close() {
        if (!isOpen()) {
            closeNotOpen();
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
            if (io != null) {
                io.close();
            }
            setStatus("00");
        } catch (IOException e) {
            setStatus("30");
        } finally {
            in = null;
            out = null;
            io = null;
            mode = null;
            needsNewline = false;
            lastReadPos = -1;
        }
    }

    @Override
    public void read() {
        if (mode != Mode.INPUT && mode != Mode.IO) {
            setStatus("47");
            return;
        }
        try {
            long pos = io == null ? -1 : io.getFilePointer();
            byte[] buf = variable ? readVariable() : readRecord();
            if (buf == null) {
                lastReadPos = -1;
                setStatus("10");
                return;
            }
            if (variable) {
                // 짧은 레코드를 읽으면 레코드 영역의 나머지는 그대로 둔다 (GnuCOBOL 3.1.2 실측)
                System.arraycopy(buf, 0, record.bytes, 0, Math.min(buf.length, record.bytes.length));
                if (lengthField != null) {
                    Cob.move(java.math.BigDecimal.valueOf(buf.length), lengthField);
                }
            } else {
                record.load(buf);
            }
            lastReadPos = pos;
            lastReadLen = buf.length;
            setStatus("00");
        } catch (IOException e) {
            setStatus("30");
        }
    }

    /** 가변 길이 레코드 하나: 길이 머리 4바이트 + 데이터. 파일 끝이면 null. */
    private byte[] readVariable() throws IOException {
        byte[] head = readBytes(4);
        if (head.length < 4) {
            return null;
        }
        int len = (head[0] & 0xFF) << 8 | head[1] & 0xFF;
        return readBytes(len);
    }

    protected byte[] readRecord() throws IOException {
        byte[] buf = readBytes(recordLength);
        return buf.length == 0 ? null : buf;
    }

    /** n 바이트까지 읽는다 (INPUT 은 스트림, I-O 는 임의 접근 파일). */
    private byte[] readBytes(int n) throws IOException {
        if (io == null) {
            return Text.readNBytes(in, n);
        }
        byte[] b = new byte[n];
        int got = 0;
        while (got < n) {
            int r = io.read(b, got, n - got);
            if (r < 0) {
                break;
            }
            got += r;
        }
        return got == n ? b : java.util.Arrays.copyOf(b, got);
    }

    @Override
    public void write() {
        write(0, recordLength);
    }

    /** WRITE … ADVANCING. opt 는 AFTER_LINES + n, BEFORE_LINES + n, AFTER_PAGE, BEFORE_PAGE 중 하나 (0 은 ADVANCING 없음). */
    public void write(int opt) {
        write(opt, recordLength);
    }

    /** size 는 WRITE 에 쓴 01 레코드의 길이 (레코드 길이가 여럿인 파일). */
    public void write(int opt, int size) {
        if (mode != Mode.OUTPUT && mode != Mode.EXTEND) {
            setStatus("48");
            return;
        }
        try {
            if (variable) {
                int len = recordSize(size);
                if (len < minLength || len > maxLength) {
                    setStatus("44"); // 레코드 길이가 범위를 벗어남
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
            writeRecord(out, record.bytes, size, opt);
            if ((opt & BEFORE) != 0) {
                advance(opt);
                needsNewline = false;
            }
            setStatus("00");
        } catch (IOException e) {
            setStatus("30");
        }
    }

    /**
     * 이번 WRITE·REWRITE 의 레코드 길이 (GnuCOBOL 3.1.2 cob_write 실측): DEPENDING ON 항목 값이 쓴 레코드보다 길면
     * 레코드 길이로 줄인다 (상태 00). 최소보다 짧으면 호출한 쪽이 44 를 낸다.
     */
    private int recordSize(int size) {
        if (lengthField == null) {
            return size;
        }
        return Math.min(Cob.v(lengthField).intValue(), size);
    }

    @Override
    public void rewrite() {
        rewrite(recordLength);
    }

    /**
     * REWRITE (OPEN I-O, GnuCOBOL 3.1.2 실측): 마지막으로 READ 한 레코드 자리에 덮어쓴다. I-O 가 아니면 49,
     * 앞에 성공한 READ 가 없으면 43, 길이가 읽은 레코드와 다르면 44. 성공하든 44 든 READ 한 상태는 지워진다.
     */
    public void rewrite(int size) {
        if (mode != Mode.IO) {
            setStatus("49");
            return;
        }
        if (lastReadPos < 0) {
            setStatus("43");
            return;
        }
        long pos = lastReadPos;
        lastReadPos = -1;
        int len = variable ? recordSize(size) : recordLength;
        if (len != lastReadLen) {
            setStatus("44");
            return;
        }
        try {
            long after = io.getFilePointer();
            io.seek(pos + (variable ? 4 : 0));
            io.write(record.bytes, 0, len);
            io.seek(after);
            setStatus("00");
        } catch (IOException e) {
            setStatus("30");
        }
    }

    /** size 는 쓸 길이, opt 는 이 WRITE 의 ADVANCING 옵션 (줄 순차 파일이 줄 끝을 정할 때 쓴다). */
    protected void writeRecord(OutputStream os, byte[] rec, int size, int opt) throws IOException {
        os.write(rec, 0, size);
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
