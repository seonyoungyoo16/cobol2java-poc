package c2j.rt;

import java.util.Objects;

/** ALL '문자열' (RT-34): 받는 항목·비교 상대의 길이만큼 문자열을 반복한다. */
public final class AllLiteral {
    private final String text;

    public AllLiteral(String text) {
        this.text = text;
    }

    public String text() {
        return text;
    }

    /** n 글자로 반복해 자른다. */
    public String repeatTo(int n) {
        StringBuilder sb = new StringBuilder(n);
        while (sb.length() < n) {
            sb.append(text);
        }
        sb.setLength(n);
        return sb.toString();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AllLiteral && Objects.equals(text, ((AllLiteral) o).text);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(text);
    }

    @Override
    public String toString() {
        return "AllLiteral[text=" + text + "]";
    }
}
