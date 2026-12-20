package c2j.rt;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * ORGANIZATION INDEXED (VSAM KSDS 대응). 데이터셋은 주 키 순으로 정렬된 고정 길이 레코드 파일로 저장한다.
 * OPEN 때 전체를 메모리에 올리고, OUTPUT/I-O로 열었다면 CLOSE 때 다시 쓴다.
 */
public final class IndexedFile extends CobolFile {
    public enum Access { SEQUENTIAL, RANDOM, DYNAMIC }

    /** 레코드 안 키 위치. */
    public static final class KeySpec {
        private final int offset;
        private final int length;
        private final boolean duplicates;

        public KeySpec(int offset, int length, boolean duplicates) {
            this.offset = offset;
            this.length = length;
            this.duplicates = duplicates;
        }

        public int offset() {
            return offset;
        }

        public int length() {
            return length;
        }

        public boolean duplicates() {
            return duplicates;
        }

        String of(byte[] rec) {
            return new String(rec, offset, length, StandardCharsets.ISO_8859_1);
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof KeySpec)) {
                return false;
            }
            KeySpec k = (KeySpec) o;
            return offset == k.offset && length == k.length && duplicates == k.duplicates;
        }

        @Override
        public int hashCode() {
            return (offset * 31 + length) * 31 + (duplicates ? 1 : 0);
        }

        @Override
        public String toString() {
            return "KeySpec[offset=" + offset + ", length=" + length + ", duplicates=" + duplicates + "]";
        }
    }

    private final int recordLength;
    private final Access access;
    private final KeySpec primary;
    private final KeySpec[] alternates;
    private TreeMap<String, byte[]> data;
    private List<TreeMap<String, String>> altIndex;
    private String position;
    private boolean dirty;
    /** 레코드 길이가 여럿인 파일: 레코드마다 실제 길이를 두고, 데이터셋에는 [길이 2바이트 + 00 00] 머리를 붙여 쓴다. */
    private boolean variable;
    private int minLength;
    private int maxLength;
    /**
     * 현재 레코드 길이 (GnuCOBOL 3.1.2 BDB 실측): READ 하면 읽은 길이, WRITE 하면 쓴 01 의 길이가 되고,
     * REWRITE 는 REWRITE 에 쓴 01 이 아니라 이 길이만큼 저장한다. 처음에는 최대 길이.
     */
    private int currentSize;

    public IndexedFile(String name, String assign, Area record, Field statusField, int recordLength,
                       Access access, KeySpec primary, KeySpec... alternates) {
        super(name, assign, record, statusField);
        this.recordLength = recordLength;
        this.access = access;
        this.primary = primary;
        this.alternates = alternates;
    }

    /** 레코드 길이가 여럿인 파일 (FD 의 01 길이가 다르거나 RECORD CONTAINS m TO n). WRITE·REWRITE 길이는 쓴 01 의 길이다. */
    public IndexedFile variable(int min, int max) {
        this.variable = true;
        this.minLength = min;
        this.maxLength = max;
        this.currentSize = max;
        return this;
    }

    @Override
    public void open(Mode m) {
        if (openRefused()) {
            return;
        }
        String st = "00";
        data = new TreeMap<>(keyOrder());
        altIndex = new ArrayList<>();
        for (int i = 0; i < alternates.length; i++) {
            altIndex.add(new TreeMap<>(keyOrder()));
        }
        Path p = path();
        boolean create = m == Mode.OUTPUT;
        if (m != Mode.OUTPUT && !Files.exists(p)) {
            if (!optional) {
                setStatus("35");
                return;
            }
            // SELECT OPTIONAL (GnuCOBOL 3.1.2 실측): 05. INPUT 은 빈 파일처럼 읽고, I-O·EXTEND 는 파일을 만든다
            st = "05";
            create = m != Mode.INPUT;
        } else if (m != Mode.OUTPUT) {
            try {
                byte[] all = Files.readAllBytes(p);
                if (variable) {
                    for (int pos = 0; pos + 4 <= all.length; ) {
                        int len = (all[pos] & 0xFF) << 8 | all[pos + 1] & 0xFF;
                        insert(Arrays.copyOfRange(all, pos + 4, pos + 4 + len));
                        pos += 4 + len;
                    }
                } else {
                    for (int pos = 0; pos + recordLength <= all.length; pos += recordLength) {
                        insert(Arrays.copyOfRange(all, pos, pos + recordLength));
                    }
                }
            } catch (IOException e) {
                setStatus("30");
                return;
            }
        }
        mode = m;
        position = null;
        dirty = create;
        setStatus(st);
    }

    private boolean insert(byte[] rec) {
        String key = primary.of(rec);
        if (data.containsKey(key)) {
            return false;
        }
        for (int i = 0; i < alternates.length; i++) {
            KeySpec a = alternates[i];
            if (!a.duplicates() && altIndex.get(i).containsKey(a.of(rec))) {
                return false;
            }
        }
        data.put(key, rec);
        for (int i = 0; i < alternates.length; i++) {
            altIndex.get(i).putIfAbsent(alternates[i].of(rec), key);
        }
        return true;
    }

    @Override
    public void close() {
        if (!isOpen()) {
            closeNotOpen();
            return;
        }
        try {
            if (dirty) {
                try (OutputStream os = Files.newOutputStream(path())) {
                    for (byte[] rec : data.values()) {
                        if (variable) {
                            os.write(new byte[]{(byte) (rec.length >> 8), (byte) rec.length, 0, 0});
                        }
                        os.write(rec);
                    }
                }
            }
            setStatus("00");
        } catch (IOException e) {
            setStatus("30");
        } finally {
            mode = null;
            data = null;
            altIndex = null;
        }
    }

    @Override
    public void read() {
        if (mode != Mode.INPUT && mode != Mode.IO) {
            setStatus("47");
            return;
        }
        if (access == Access.RANDOM) {
            readKey(0);
            return;
        }
        Map.Entry<String, byte[]> e = position == null ? data.firstEntry() : data.higherEntry(position);
        if (e == null) {
            setStatus("10");
            return;
        }
        position = e.getKey();
        load(e.getValue());
        setStatus("00");
    }

    @Override
    public void readKey(int keyIndex) {
        if (mode != Mode.INPUT && mode != Mode.IO) {
            setStatus("47");
            return;
        }
        String primaryKey;
        if (keyIndex == 0) {
            primaryKey = primary.of(record.bytes);
        } else {
            primaryKey = altIndex.get(keyIndex - 1).get(alternates[keyIndex - 1].of(record.bytes));
        }
        byte[] rec = primaryKey == null ? null : data.get(primaryKey);
        if (rec == null) {
            setStatus("23");
            return;
        }
        position = primaryKey;
        load(rec);
        setStatus("00");
    }

    /** 읽은 레코드를 영역에 놓는다. 가변 길이 파일의 짧은 레코드는 나머지 영역을 그대로 둔다 (GnuCOBOL 3.1.2 실측). */
    private void load(byte[] rec) {
        if (variable) {
            System.arraycopy(rec, 0, record.bytes, 0, Math.min(rec.length, record.bytes.length));
            currentSize = rec.length;
        } else {
            record.load(rec);
        }
    }

    /** 이번 WRITE·REWRITE 의 레코드 바이트. 길이가 범위를 벗어나면 상태 44 를 쓰고 null. */
    private byte[] recordBytes(int size) {
        int len = variable ? size : recordLength;
        if (variable && (len < minLength || len > maxLength)) {
            setStatus("44");
            return null;
        }
        return Arrays.copyOf(record.bytes, len);
    }

    @Override
    public void write() {
        write(recordLength);
    }

    /** size 는 WRITE 에 쓴 01 레코드의 길이 (레코드 길이가 여럿인 파일). EXTEND 로 연 파일에도 쓸 수 있다. */
    public void write(int size) {
        if (mode != Mode.OUTPUT && mode != Mode.IO && mode != Mode.EXTEND) {
            setStatus("48");
            return;
        }
        byte[] bytes = recordBytes(size);
        if (bytes == null) {
            return;
        }
        if (variable) {
            currentSize = bytes.length;
        }
        if (!insert(bytes)) {
            setStatus("22");
            return;
        }
        dirty = true;
        setStatus("00");
    }

    @Override
    public void rewrite() {
        rewrite(variable ? currentSize : recordLength);
    }

    private void rewrite(int size) {
        if (mode != Mode.IO) {
            setStatus("49");
            return;
        }
        String key = primary.of(record.bytes);
        byte[] old = data.get(key);
        if (old == null) {
            setStatus("23");
            return;
        }
        byte[] rec = recordBytes(size);
        if (rec == null) {
            return;
        }
        for (int i = 0; i < alternates.length; i++) {
            altIndex.get(i).remove(alternates[i].of(old), key);
            altIndex.get(i).putIfAbsent(alternates[i].of(rec), key);
        }
        data.put(key, rec);
        dirty = true;
        setStatus("00");
    }

    /** 키 순서: 바이트 값(ASCII) 또는 COLLATE=EBCDIC 이면 cp037 코드 순서 (메인프레임 KSDS 와 같은 순서). */
    private static java.util.Comparator<String> keyOrder() {
        CobOptions o = CobOptions.current();
        return o.collate == CobOptions.Collate.EBCDIC ? o::compareChars : java.util.Comparator.naturalOrder();
    }

    /** EXTERNAL 파일: 이 I/O 문장의 FILE STATUS 항목 (RT-41). */
    public IndexedFile statusTo(Field f) {
        useStatus(f);
        return this;
    }
}
