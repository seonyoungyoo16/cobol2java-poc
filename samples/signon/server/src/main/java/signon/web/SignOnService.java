package signon.web;

import c2j.rt.CobolProgram;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/**
 * 변환된 AUTHSVC(COBOL → Java)를 부르는 얇은 층. 업무 규칙(잠금·만료·비밀번호 규칙·감사)은 모두 AUTHSVC 안에 있고
 * 여기서는 호출 영역을 채우고 결과를 읽기만 한다. COBOL 런타임은 실행 단위 상태(열린 파일 등)를 공유하므로 한 번에 한 건씩 부른다.
 * 요청마다 새 인스턴스를 만든다 (CICS 처럼 호출마다 새 WORKING-STORAGE).
 */
public final class SignOnService {
    public static final int USR_LEN = 80;

    private final Path usrsec;
    private final Path auditLog;
    private final Supplier<CobolProgram> authsvc;
    private final Supplier<LocalDateTime> clock;

    public SignOnService(Path dataDir, Supplier<CobolProgram> authsvc, Supplier<LocalDateTime> clock) {
        this.usrsec = dataDir.resolve("USRSEC.ksds");
        this.auditLog = dataDir.resolve("AUDITLOG.txt");
        this.authsvc = authsvc;
        this.clock = clock;
    }

    /** 생성된 클래스 이름으로 AUTHSVC 를 만든다 (scripts/signon.sh 가 변환·컴파일한 signon.cobol.Authsvc). */
    public static Supplier<CobolProgram> byClassName(String className) {
        return () -> {
            try {
                return (CobolProgram) Class.forName(className).getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("converted program not found: " + className, e);
            }
        };
    }

    public Path usrsecPath() {
        return usrsec;
    }

    public synchronized AuthCommarea call(char function, String user, String pw, String newPw, String target) {
        LocalDateTime now = clock.get();
        long date = now.getYear() * 10000L + now.getMonthValue() * 100L + now.getDayOfMonth();
        long time = now.getHour() * 10000L + now.getMinute() * 100L + now.getSecond();
        AuthCommarea c = new AuthCommarea().request(function, user, pw, newPw, target, date, time);
        String oldUsr = System.getProperty("dd.USRSEC");
        String oldAud = System.getProperty("dd.AUDITLOG");
        System.setProperty("dd.USRSEC", usrsec.toString());
        System.setProperty("dd.AUDITLOG", auditLog.toString());
        try {
            authsvc.get().call(c.area);
        } finally {
            restore("dd.USRSEC", oldUsr);
            restore("dd.AUDITLOG", oldAud);
        }
        return c;
    }

    private static void restore(String key, String old) {
        if (old == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, old);
        }
    }

    public AuthCommarea signOn(String user, String pw) {
        return call('L', user, pw, "", "");
    }

    public AuthCommarea changePassword(String user, String pw, String newPw) {
        return call('C', user, pw, newPw, "");
    }

    public AuthCommarea unlock(String admin, String adminPw, String target) {
        return call('U', admin, adminPw, "", target);
    }

    /** 사용자 보안 파일의 레코드 (USRSEC.cpy). 비밀번호 해시·솔트는 내보내지 않는다. */
    public record User(String id, String name, String type, String status, String pwChanged, int failCount, String lastLogin) {
    }

    public synchronized List<User> users() throws IOException {
        List<User> r = new ArrayList<>();
        if (!Files.exists(usrsec)) {
            return r;
        }
        byte[] all = Files.readAllBytes(usrsec);
        for (int off = 0; off + USR_LEN <= all.length; off += USR_LEN) {
            String rec = new String(all, off, USR_LEN, StandardCharsets.ISO_8859_1);
            r.add(new User(rec.substring(0, 8).strip(), AuthCommarea.utf8(rec.substring(8, 33)), rec.substring(33, 34),
                    rec.substring(34, 35), rec.substring(49, 57), rec.charAt(57) - '0', rec.substring(58, 72).strip()));
        }
        return r;
    }

    /** 감사 로그 한 줄 (AUTHSVC 9000-AUDIT). */
    public record Audit(String at, String function, String user, String target, int rc, String event, int fails) {
    }

    public synchronized List<Audit> audit(int limit) throws IOException {
        List<Audit> r = new ArrayList<>();
        if (!Files.exists(auditLog)) {
            return r;
        }
        for (String line : Files.readAllLines(auditLog, StandardCharsets.ISO_8859_1)) {
            if (line.length() < 51) {
                continue;
            }
            r.add(new Audit(line.substring(0, 14), line.substring(15, 16), line.substring(17, 25).strip(),
                    line.substring(26, 34).strip(), Integer.parseInt(line.substring(35, 37)), line.substring(38, 50).strip(),
                    line.charAt(51) - '0'));
        }
        Collections.reverse(r);
        return r.size() > limit ? r.subList(0, limit) : r;
    }
}
