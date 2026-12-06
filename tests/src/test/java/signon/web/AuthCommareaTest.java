package signon.web;

import c2j.conv.ConvertedPrograms;
import c2j.rt.Field;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 서버의 호출 영역 위치가 카피북(AUTHCOMM.cpy)과 같다. 카피북을 바꾸면 이 테스트가 먼저 깨진다. */
class AuthCommareaTest {
    @Test
    void offsetsMatchCopybook() throws Exception {
        Map<String, int[]> lay = ConvertedPrograms.layout(Path.of("samples/signon/cpy"), "AUTHCOMM");
        assertEquals(AuthCommarea.LENGTH, lay.get("AUTH-COMMAREA")[1]);
        AuthCommarea c = new AuthCommarea();
        for (Field f : List.of(c.func, c.userId, c.password, c.newPassword, c.targetId, c.nowDate, c.nowTime, c.rc, c.msg,
                c.userName, c.userType, c.failCount, c.remaining, c.daysLeft, c.lastLogin)) {
            int[] want = lay.get(f.cobolName);
            assertNotNull(want, f.cobolName);
            assertArrayEquals(want, new int[]{f.offset(), f.length()}, f.cobolName);
        }
    }

    @Test
    void rejectsValuesLongerThanTheField() {
        AuthCommarea c = new AuthCommarea();
        assertThrows(IllegalArgumentException.class, () -> c.request('L', "TOOLONGID", "x", "", "", 20261207, 90000));
        assertThrows(IllegalArgumentException.class, () -> c.request('L', "USER0001", "비밀번호가너무길다", "", "", 20261207, 90000));
        c.request('L', "user0001", "Pw#12345", "", "", 20261207, 90000);
        assertEquals("user0001", c.userId());
    }
}
