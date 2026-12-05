package c2j.rt;

/** 그룹 항목. 영숫자처럼 다루되 MOVE는 바이트 복사다. */
public final class GroupField extends AlphaField {
    public GroupField(String cobolName, Area area, int off, int len) {
        super(cobolName, area, off, len);
    }

    @Override
    public boolean isGroup() {
        return true;
    }
}
