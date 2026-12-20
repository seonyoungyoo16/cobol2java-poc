package c2j.rt;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * ORGANIZATION LINE SEQUENTIAL. 읽을 때 짧은 줄은 공백으로 채우고, 쓸 때 뒤 공백을 지운다 (GnuCOBOL과 같음).
 * ADVANCING 없는 WRITE 만 줄 끝에 LF 를 붙이고, BEFORE/AFTER ADVANCING 이 있으면 줄 바꿈은 ADVANCING 이 쓴다.
 */
public final class LineSequentialFile extends SequentialFile {

    public LineSequentialFile(String name, String assign, Area record, Field statusField, int recordLength) {
        super(name, assign, record, statusField, recordLength);
    }

    @Override
    protected byte[] readRecord() throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream(recordLength);
        int c;
        boolean any = false;
        while ((c = input().read()) != -1) {
            any = true;
            if (c == '\n') {
                break;
            }
            if (line.size() < recordLength) {
                line.write(c);
            }
        }
        return any ? line.toByteArray() : null;
    }

    @Override
    protected boolean supportsIo() {
        return false;
    }

    @Override
    protected void writeRecord(OutputStream os, byte[] rec, int size, int opt) throws IOException {
        int end = size; // WRITE 에 쓴 01 의 길이만큼 (GnuCOBOL 3.1.2 실측)
        while (end > 0 && rec[end - 1] == ' ') {
            end--;
        }
        os.write(rec, 0, end);
        if ((opt & (AFTER | BEFORE)) == 0) {
            os.write('\n');
            needsNewline = false;
        }
    }

    /** EXTERNAL 파일: 이 I/O 문장의 FILE STATUS 항목 (RT-41). */
    public LineSequentialFile statusTo(Field f) {
        useStatus(f);
        return this;
    }
}
