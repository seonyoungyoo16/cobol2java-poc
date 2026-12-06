package c2j.rt;

/** ALL '문자열' (RT-34): 받는 항목·비교 상대의 길이만큼 문자열을 반복한다. */
public record AllLiteral(String text) {

    /** n 글자로 반복해 자른다. */
    public String repeatTo(int n) {
        StringBuilder sb = new StringBuilder(n);
        while (sb.length() < n) {
            sb.append(text);
        }
        sb.setLength(n);
        return sb.toString();
    }
}
