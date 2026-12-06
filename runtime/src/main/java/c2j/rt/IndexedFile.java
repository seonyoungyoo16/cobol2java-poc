package c2j.rt;

import java.io.IOException;
import java.io.InputStream;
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
    public record KeySpec(int offset, int length, boolean duplicates) {
        String of(byte[] rec) {
            return new String(rec, offset, length, StandardCharsets.ISO_8859_1);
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

    public IndexedFile(String name, String assign, Area record, Field statusField, int recordLength,
                       Access access, KeySpec primary, KeySpec... alternates) {
        super(name, assign, record, statusField);
        this.recordLength = recordLength;
        this.access = access;
        this.primary = primary;
        this.alternates = alternates;
    }

    @Override
    public void open(Mode m) {
        if (isOpen()) {
            setStatus("41");
            return;
        }
        data = new TreeMap<>(keyOrder());
        altIndex = new ArrayList<>();
        for (int i = 0; i < alternates.length; i++) {
            altIndex.add(new TreeMap<>(keyOrder()));
        }
        Path p = path();
        if (m != Mode.OUTPUT) {
            if (!Files.exists(p)) {
                setStatus("35");
                return;
            }
            try (InputStream in = Files.newInputStream(p)) {
                byte[] all = in.readAllBytes();
                for (int pos = 0; pos + recordLength <= all.length; pos += recordLength) {
                    insert(Arrays.copyOfRange(all, pos, pos + recordLength));
                }
            } catch (IOException e) {
                setStatus("30");
                return;
            }
        }
        mode = m;
        position = null;
        dirty = m == Mode.OUTPUT;
        setStatus("00");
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
            setStatus("42");
            return;
        }
        try {
            if (dirty) {
                try (OutputStream os = Files.newOutputStream(path())) {
                    for (byte[] rec : data.values()) {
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
        record.load(e.getValue());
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
        record.load(rec);
        setStatus("00");
    }

    @Override
    public void write() {
        if (mode != Mode.OUTPUT && mode != Mode.IO) {
            setStatus("48");
            return;
        }
        if (!insert(Arrays.copyOf(record.bytes, recordLength))) {
            setStatus("22");
            return;
        }
        dirty = true;
        setStatus("00");
    }

    @Override
    public void rewrite() {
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
        byte[] rec = Arrays.copyOf(record.bytes, recordLength);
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
