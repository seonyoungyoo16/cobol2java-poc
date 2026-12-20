package c2j.rt;

import java.util.Arrays;

/** Java 8에 없는 문자열 도우미. 런타임은 JDK 8에서 돌아야 한다 (docs/architecture/jdk-version.md). */
final class Text {
    private Text() {
    }

    /** 문자 c를 n번 이은 문자열. n이 음수면 String.repeat처럼 IllegalArgumentException. */
    static String repeat(char c, int n) {
        if (n < 0) {
            throw new IllegalArgumentException("count is negative: " + n);
        }
        char[] a = new char[n];
        Arrays.fill(a, c);
        return new String(a);
    }

    /** 공백 문자(Character.isWhitespace)만 있거나 빈 문자열이면 true. String.isBlank와 같다. */
    static boolean isBlank(String s) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (!Character.isWhitespace(cp)) {
                return false;
            }
            i += Character.charCount(cp);
        }
        return true;
    }
}
