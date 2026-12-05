package c2j.console;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/** 비밀번호 저장: PBKDF2-HMAC-SHA256, 사용자별 16바이트 salt. 저장 형식 {@code pbkdf2-sha256$반복$salt$hash}. */
final class Passwords {
    static final int DEFAULT_ITERATIONS = 310_000;
    private static final SecureRandom RND = new SecureRandom();

    private Passwords() {
    }

    static String hash(String password, int iterations) {
        byte[] salt = new byte[16];
        RND.nextBytes(salt);
        return "pbkdf2-sha256$" + iterations + "$" + b64(salt) + "$" + b64(derive(password, salt, iterations));
    }

    static boolean verify(String password, String stored) {
        if (password == null || stored == null) {
            return false;
        }
        String[] p = stored.split("\\$");
        if (p.length != 4 || !p[0].equals("pbkdf2-sha256")) {
            return false;
        }
        byte[] salt = Base64.getDecoder().decode(p[2]);
        byte[] want = Base64.getDecoder().decode(p[3]);
        return MessageDigest.isEqual(want, derive(password, salt, Integer.parseInt(p[1])));
    }

    /** 10자 이상, 영문 대문자·소문자·숫자·특수문자 중 3종류 이상. 맞으면 null, 아니면 이유. */
    static String ruleViolation(String pw) {
        if (pw == null || pw.length() < 10) {
            return "비밀번호는 10자 이상이어야 합니다.";
        }
        int kinds = 0;
        kinds += pw.chars().anyMatch(Character::isUpperCase) ? 1 : 0;
        kinds += pw.chars().anyMatch(Character::isLowerCase) ? 1 : 0;
        kinds += pw.chars().anyMatch(Character::isDigit) ? 1 : 0;
        kinds += pw.chars().anyMatch(c -> !Character.isLetterOrDigit(c)) ? 1 : 0;
        return kinds >= 3 ? null : "영문 대문자·소문자·숫자·특수문자 중 3종류 이상을 섞어 주세요.";
    }

    static String temporary() {
        String abc = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder("T");
        for (int i = 0; i < 9; i++) {
            sb.append(abc.charAt(RND.nextInt(abc.length())));
        }
        return sb.append("#").append(RND.nextInt(10)).toString();
    }

    static String token(int bytes) {
        byte[] b = new byte[bytes];
        RND.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static byte[] derive(String password, byte[] salt, int iterations) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String b64(byte[] b) {
        return Base64.getEncoder().encodeToString(b);
    }
}
