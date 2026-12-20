package c2j.rt;

import c2j.rt.tools.CodePage;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.HexFormat;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 런타임을 JDK 8 에서 돌리려고 바꾼 대체 구현이 원래 쓰던 Java 9 이상 API 와 같은 결과를 내는지
 * (docs/architecture/jdk-version.md). 이 테스트는 JDK 21 에서 돌아 원래 API 와 직접 비교한다.
 */
class Java8CompatTest {
    @Test
    void repeatMatchesStringRepeat() {
        for (int n : new int[] {0, 1, 7, 300}) {
            assertEquals("0".repeat(n), Text.repeat('0', n));
        }
        assertThrows(IllegalArgumentException.class, () -> Text.repeat(' ', -1));
    }

    @Test
    void isBlankAndStripTrailingMatchStringMethods() {
        for (String s : new String[] {"", " ", "\t\n ", "\u3000", " a ", "가 \u2003", "abc", "a\u00a0"}) {
            assertEquals(s.isBlank(), Text.isBlank(s), "isBlank [" + s + "]");
            assertEquals(s.stripTrailing(), Text.stripTrailing(s), "stripTrailing [" + s + "]");
        }
    }

    @Test
    void hexMatchesHexFormat() {
        byte[] all = new byte[256];
        for (int i = 0; i < 256; i++) {
            all[i] = (byte) i;
        }
        assertEquals(HexFormat.of().formatHex(all), Text.hex(all));
        assertEquals(HexFormat.of().formatHex(all, 250, 256), Text.hex(all, 250, 256));
        assertEquals("", Text.hex(all, 3, 3));
    }

    @Test
    void readNBytesMatchesInputStreamAndStopsAtEnd() throws Exception {
        byte[] data = "ABCDEFGHIJ".getBytes();
        InputStream mine = new ByteArrayInputStream(data);
        InputStream jdk = new ByteArrayInputStream(data);
        for (int n : new int[] {4, 4, 4, 4}) {
            assertArrayEquals(jdk.readNBytes(n), Text.readNBytes(mine, n));
        }
        // 한 번에 조금씩만 주는 스트림에서도 n 바이트를 채운다
        InputStream trickle = new ByteArrayInputStream(data) {
            @Override
            public synchronized int read(byte[] b, int off, int len) {
                return super.read(b, off, Math.min(len, 1));
            }
        };
        assertArrayEquals("ABCDEFG".getBytes(), Text.readNBytes(trickle, 7));
    }

    @Test
    void packageOfMatchesGetPackageName() {
        for (Class<?> c : new Class<?>[] {Cob.class, CodePage.Field.class, Map.Entry.class, String.class}) {
            assertEquals(c.getPackageName(), Cob.packageOf(c), c.getName());
        }
    }

    @Test
    void recordLikeClassesKeepValueEquality() {
        assertEquals(new CodePage.Field("A", 1, 2, 'Z', true), new CodePage.Field("A", 1, 2, 'Z', true));
        assertNotEquals(new CodePage.Field("A", 1, 2, 'Z', true), new CodePage.Field("A", 1, 2, 'Z', false));
        assertEquals(new CodePage.Field("A", 1, 2, 'Z', true).hashCode(), new CodePage.Field("A", 1, 2, 'Z', true).hashCode());
        assertEquals(Cob.part("X", null), Cob.part("X", null));
        assertEquals("Field[name=A, offset=1, length=2, kind=Z, signed=true]", new CodePage.Field("A", 1, 2, 'Z', true).toString());
    }
}
