package c2j.rt;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** COBOL 데이터 항목 하나. Area 위의 (offset, length) 구간을 가리킨다. */
public abstract class Field {
    protected final Area area;
    protected final int off;
    protected final int len;
    public final String cobolName;

    protected Field(String cobolName, Area area, int off, int len) {
        if (off < 0 || len < 0 || off + len > area.size()) {
            throw new IllegalArgumentException(cobolName + ": out of area " + off + "+" + len + " > " + area.size());
        }
        this.cobolName = cobolName;
        this.area = area;
        this.off = off;
        this.len = len;
    }

    public int length() {
        return len;
    }

    public Area area() {
        return area;
    }

    public int offset() {
        return off;
    }

    /** 숫자 범주 여부 (PIC 9 계열). 그룹과 X는 false. */
    public abstract boolean isNumericCategory();

    /** 그룹 항목 여부. 그룹 MOVE는 바이트 복사다. */
    public boolean isGroup() {
        return false;
    }

    /** 저장된 원시 바이트를 ISO-8859-1 문자열로. */
    public String raw() {
        return new String(area.bytes, off, len, StandardCharsets.ISO_8859_1);
    }

    public byte[] rawBytes() {
        return Arrays.copyOfRange(area.bytes, off, off + len);
    }

    /** 왼쪽 정렬, 남는 자리는 공백, 넘치면 오른쪽을 자름. */
    public void setRaw(String s) {
        byte[] src = s.getBytes(StandardCharsets.ISO_8859_1);
        int n = Math.min(src.length, len);
        System.arraycopy(src, 0, area.bytes, off, n);
        Arrays.fill(area.bytes, off + n, off + len, (byte) ' ');
    }

    public void setRawBytes(byte[] src) {
        int n = Math.min(src.length, len);
        System.arraycopy(src, 0, area.bytes, off, n);
        Arrays.fill(area.bytes, off + n, off + len, (byte) ' ');
    }

    public void fill(byte b) {
        Arrays.fill(area.bytes, off, off + len, b);
    }

    /** 참조 수정 X(start:length), start는 1부터. */
    public Field refMod(int start, Integer length) {
        int l = length == null ? len - (start - 1) : length;
        return new AlphaField(cobolName + "(" + start + ":" + l + ")", area, off + start - 1, l);
    }

    /** DISPLAY 문에서 보이는 문자열. */
    public String displayText() {
        return raw();
    }

    @Override
    public String toString() {
        return cobolName + "[" + raw() + "]";
    }
}
