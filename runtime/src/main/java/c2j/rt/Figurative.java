package c2j.rt;

/** 표의 상수 (SPACES, ZEROS 등). */
public enum Figurative {
    SPACE((byte) ' '),
    ZERO((byte) '0'),
    HIGH_VALUE((byte) 0xFF),
    LOW_VALUE((byte) 0x00),
    QUOTE((byte) '"');

    public final byte fill;

    Figurative(byte fill) {
        this.fill = fill;
    }
}
