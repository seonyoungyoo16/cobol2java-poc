package c2j.conv;

import java.util.ArrayList;
import java.util.List;

/** DATA DIVISION 항목 하나 (그룹·기본 항목·88 조건). */
public final class DataItem {
    public enum Section { FILE, WORKING, LOCAL, LINKAGE }

    public enum Usage { DISPLAY, BINARY, PACKED, COMP5, INDEX, POINTER, FLOAT }

    public final int level;
    public final String name; // FILLER는 null
    public final Token at;
    public final Section section;
    public DataItem parent;
    public final List<DataItem> children = new ArrayList<>();
    public final List<DataItem> conditions = new ArrayList<>();

    public Pic pic;
    public Usage usage = Usage.DISPLAY;
    public String redefinesName;
    public DataItem redefines;
    public int occurs = 1;
    /** OCCURS 절이 있는지 (OCCURS 1 TIMES 도 표다). */
    public boolean hasOccurs;
    public boolean occursDepending;
    public boolean signSeparate;
    public boolean justified;
    /** VALUE 절: Literal 또는 Figurative 이름. 88은 values/thru 목록. */
    public Object value;
    public final List<Object[]> conditionValues = new ArrayList<>(); // {lo, hi(or null)}
    public String fileName; // FD 레코드면 파일 이름
    /** 변환기가 만든 특수 레지스터 (RETURN-CODE). 저장 영역은 런타임이 실행 단위에 하나 둔다. */
    public boolean special;
    /** EXTERNAL (01/77): 실행 단위의 프로그램들이 같은 저장 영역을 쓴다 (RT-41). */
    public boolean external;
    public static final String RETURN_CODE = "RETURN-CODE";

    public int offset;
    public int length;
    /** 이 항목이 놓이는 01 루트 (REDEFINES 01이면 원본 01). */
    public DataItem storageRoot;

    public DataItem(int level, String name, Token at, Section section) {
        this.level = level;
        this.name = name;
        this.at = at;
        this.section = section;
    }

    public boolean isGroup() {
        return level != 88 && !children.isEmpty();
    }

    public boolean isElementary() {
        return level != 88 && children.isEmpty();
    }

    public boolean isCondition() {
        return level == 88;
    }

    public boolean isNumeric() {
        return pic != null && pic.isNumeric() || (pic == null && (usage == Usage.BINARY || usage == Usage.PACKED || usage == Usage.COMP5 || usage == Usage.INDEX));
    }

    public String displayName() {
        return name == null ? "FILLER" : name;
    }

    /** OCCURS가 자신이나 상위에 있는지. */
    public boolean isTabled() {
        for (DataItem d = this; d != null; d = d.parent) {
            if (d.hasOccurs) {
                return true;
            }
        }
        return false;
    }

    public DataItem root() {
        DataItem d = this;
        while (d.parent != null) {
            d = d.parent;
        }
        return d;
    }

    @Override
    public String toString() {
        return level + " " + displayName() + " @" + offset + "+" + length;
    }
}
