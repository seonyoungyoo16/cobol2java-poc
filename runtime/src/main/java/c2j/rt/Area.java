package c2j.rt;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** 01 레벨 레코드 하나가 차지하는 바이트 영역. REDEFINES 항목은 같은 Area를 공유한다. */
public final class Area {
    public final byte[] bytes;

    public Area(int size) {
        this.bytes = new byte[size];
        Arrays.fill(bytes, (byte) ' ');
    }

    /** 영역 전체를 한 바이트로 채운다 (INIT=LOW: VALUE 없는 항목은 X'00'). */
    public void fill(byte b) {
        Arrays.fill(bytes, b);
    }

    public int size() {
        return bytes.length;
    }

    public String text() {
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }

    public void load(byte[] src) {
        int n = Math.min(src.length, bytes.length);
        System.arraycopy(src, 0, bytes, 0, n);
        Arrays.fill(bytes, n, bytes.length, (byte) ' ');
    }
}
