package c2j.rt;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/**
 * Java 8에 없는 문자열·바이트 도우미. 런타임은 JDK 8에서 돌아야 한다 (docs/architecture/jdk-version.md).
 * tools 패키지도 쓰므로 공개한다.
 */
public final class Text {
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private Text() {
    }

    /** 문자 c를 n번 이은 문자열. n이 음수면 String.repeat처럼 IllegalArgumentException. */
    public static String repeat(char c, int n) {
        if (n < 0) {
            throw new IllegalArgumentException("count is negative: " + n);
        }
        char[] a = new char[n];
        Arrays.fill(a, c);
        return new String(a);
    }

    /** 공백 문자(Character.isWhitespace)만 있거나 빈 문자열이면 true. String.isBlank와 같다. */
    public static boolean isBlank(String s) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (!Character.isWhitespace(cp)) {
                return false;
            }
            i += Character.charCount(cp);
        }
        return true;
    }

    /** 뒤쪽 공백 문자(Character.isWhitespace)를 뗀다. String.stripTrailing과 같다. */
    public static String stripTrailing(String s) {
        int end = s.length();
        while (end > 0) {
            int cp = s.codePointBefore(end);
            if (!Character.isWhitespace(cp)) {
                break;
            }
            end -= Character.charCount(cp);
        }
        return s.substring(0, end);
    }

    /** b[from..to) 를 소문자 16진 문자열로. HexFormat.of().formatHex 와 같다. */
    public static String hex(byte[] b, int from, int to) {
        char[] c = new char[(to - from) * 2];
        for (int i = from, j = 0; i < to; i++) {
            c[j++] = HEX[(b[i] >> 4) & 0xF];
            c[j++] = HEX[b[i] & 0xF];
        }
        return new String(c);
    }

    public static String hex(byte[] b) {
        return hex(b, 0, b.length);
    }

    /** 스트림에서 n 바이트까지 읽는다(끝에 닿으면 더 짧다). InputStream.readNBytes(int) 와 같다. */
    public static byte[] readNBytes(InputStream in, int n) throws IOException {
        byte[] b = new byte[n];
        int got = 0;
        while (got < n) {
            int r = in.read(b, got, n - got);
            if (r < 0) {
                break;
            }
            got += r;
        }
        return got == n ? b : Arrays.copyOf(b, got);
    }
}
