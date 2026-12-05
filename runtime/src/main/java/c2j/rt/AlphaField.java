package c2j.rt;

/** PIC X 항목. */
public class AlphaField extends Field {
    public AlphaField(String cobolName, Area area, int off, int len) {
        super(cobolName, area, off, len);
    }

    @Override
    public boolean isNumericCategory() {
        return false;
    }
}
