package signon.web;

import c2j.rt.AlphaField;
import c2j.rt.Area;
import c2j.rt.ZonedField;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

/**
 * AUTHCOMM 호출 영역 (samples/signon/cpy/AUTHCOMM.cpy, 160바이트). 위치는 카피북과 같고 AuthCommareaTest 가
 * 변환기로 카피북을 파싱해 위치·길이가 같은지 확인한다. 문자열은 바이트 그대로(ISO-8859-1 한 글자 = 한 바이트) 다루고
 * 한글 이름처럼 UTF-8 로 저장된 값은 읽을 때 UTF-8 로 푼다.
 */
public final class AuthCommarea {
    public static final int LENGTH = 160;

    public final Area area = new Area(LENGTH);
    final AlphaField func = new AlphaField("AUTH-FUNC", area, 0, 1);
    final AlphaField userId = new AlphaField("AUTH-USER-ID", area, 1, 8);
    final AlphaField password = new AlphaField("AUTH-PASSWORD", area, 9, 16);
    final AlphaField newPassword = new AlphaField("AUTH-NEW-PASSWORD", area, 25, 16);
    final AlphaField targetId = new AlphaField("AUTH-TARGET-ID", area, 41, 8);
    final ZonedField nowDate = new ZonedField("AUTH-NOW-DATE", area, 49, 8, 0, false);
    final ZonedField nowTime = new ZonedField("AUTH-NOW-TIME", area, 57, 6, 0, false);
    final ZonedField rc = new ZonedField("AUTH-RC", area, 63, 2, 0, false);
    final AlphaField msg = new AlphaField("AUTH-MSG", area, 65, 50);
    final AlphaField userName = new AlphaField("AUTH-USER-NAME", area, 115, 25);
    final AlphaField userType = new AlphaField("AUTH-USER-TYPE", area, 140, 1);
    final ZonedField failCount = new ZonedField("AUTH-FAIL-COUNT", area, 141, 1, 0, false);
    final ZonedField remaining = new ZonedField("AUTH-REMAINING", area, 142, 1, 0, false);
    final ZonedField daysLeft = new ZonedField("AUTH-PW-DAYS-LEFT", area, 143, 3, 0, true);
    final AlphaField lastLogin = new AlphaField("AUTH-LAST-LOGIN", area, 146, 14);

    /** 요청을 채운다. 값은 바이트 단위 길이를 넘지 않아야 한다 (넘으면 IllegalArgumentException). */
    public AuthCommarea request(char function, String user, String pw, String newPw, String target, long yyyymmdd, long hhmmss) {
        func.setRaw(String.valueOf(function));
        userId.setRaw(bytes(user, 8, "user ID"));
        password.setRaw(bytes(pw, 16, "password"));
        newPassword.setRaw(bytes(newPw, 16, "new password"));
        targetId.setRaw(bytes(target, 8, "target user ID"));
        nowDate.set(BigDecimal.valueOf(yyyymmdd));
        nowTime.set(BigDecimal.valueOf(hhmmss));
        return this;
    }

    /** UTF-8 바이트를 한 바이트 한 글자 문자열로 (COBOL 영역에 그대로 들어가게). */
    static String bytes(String s, int max, String what) {
        byte[] b = (s == null ? "" : s).getBytes(StandardCharsets.UTF_8);
        if (b.length > max) {
            throw new IllegalArgumentException(what + " is longer than " + max + " bytes");
        }
        return new String(b, StandardCharsets.ISO_8859_1);
    }

    static String utf8(String raw) {
        return new String(raw.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8).strip();
    }

    public int rc() {
        return rc.get().intValue();
    }

    public String message() {
        return msg.raw().strip();
    }

    public String userId() {
        return userId.raw().strip();
    }

    public String userName() {
        return utf8(userName.raw());
    }

    public String userType() {
        return userType.raw().strip();
    }

    public int failCount() {
        return failCount.get().intValue();
    }

    public int remaining() {
        return remaining.get().intValue();
    }

    public int daysLeft() {
        return daysLeft.get().intValue();
    }

    public String lastLogin() {
        return lastLogin.raw().strip();
    }
}
