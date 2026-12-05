package c2j.console;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 추가만 되는 감사 기록. 한 줄에 JSON 하나, 월별 파일 {@code audit-YYYYMM.jsonl}.
 * 각 기록의 hash = SHA-256(hash 를 뺀 기록의 JSON). 그 JSON 에 앞 기록의 hash(prevHash)가 들어가므로 체인이 된다.
 * 수정·삭제 메서드는 없다.
 */
final class AuditLog {
    static final String GENESIS = "0".repeat(64);
    static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final Path dir;
    private final Clock clock;
    private final List<Map<String, Object>> records = new ArrayList<>();

    AuditLog(Path dir, Clock clock) {
        this.dir = dir;
        this.clock = clock;
        try {
            Files.createDirectories(dir);
            for (Path f : files()) {
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    if (!line.isBlank()) {
                        records.add(parse(line));
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private List<Path> files() throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> p.getFileName().toString().matches("audit-\\d{6}\\.jsonl")).sorted().toList();
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parse(String line) {
        return (Map<String, Object>) Json.parse(line);
    }

    String now() {
        return OffsetDateTime.now(clock.withZone(ZONE)).truncatedTo(ChronoUnit.MILLIS).toString();
    }

    /** 기록을 덧붙이고 돌려준다. 파일 쓰기가 실패하면 예외 — 호출한 쪽은 상태를 바꾸지 않아야 한다. */
    synchronized Map<String, Object> append(String actor, String role, String ip, String action, String target, String result,
                                            Map<String, Object> detail) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("seq", (long) records.size() + 1);
        r.put("at", now());
        r.put("actor", actor == null ? "" : actor);
        r.put("role", role == null ? "" : role);
        r.put("ip", ip == null ? "" : ip);
        r.put("action", action);
        r.put("target", target == null ? "" : target);
        r.put("result", result);
        r.put("detail", detail == null ? Map.of() : new LinkedHashMap<>(detail));
        r.put("prevHash", records.isEmpty() ? GENESIS : (String) records.get(records.size() - 1).get("hash"));
        r.put("hash", sha256(Json.write(r)));
        String month = OffsetDateTime.parse((String) r.get("at")).format(MONTH);
        try {
            Files.writeString(dir.resolve("audit-" + month + ".jsonl"), Json.write(r) + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND, StandardOpenOption.WRITE, StandardOpenOption.SYNC);
        } catch (IOException e) {
            throw new UncheckedIOException("감사 기록을 쓰지 못했습니다", e);
        }
        Map<String, Object> stored = parse(Json.write(r));
        records.add(stored);
        return stored;
    }

    synchronized List<Map<String, Object>> all() {
        return List.copyOf(records);
    }

    synchronized int size() {
        return records.size();
    }

    /** 디스크의 파일을 처음부터 다시 읽어 체인을 확인한다. */
    synchronized Map<String, Object> verify() throws IOException {
        String prev = GENESIS;
        long n = 0;
        Map<String, Object> out = new LinkedHashMap<>();
        for (Path f : files()) {
            int lineNo = 0;
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                lineNo++;
                if (line.isBlank()) {
                    continue;
                }
                n++;
                Map<String, Object> r;
                try {
                    r = parse(line);
                } catch (RuntimeException e) {
                    return broken(out, n, "기록을 읽을 수 없음", f, lineNo);
                }
                if (!(r.get("seq") instanceof Number s) || s.longValue() != n) {
                    return broken(out, n, "번호가 이어지지 않음", f, lineNo);
                }
                if (!prev.equals(r.get("prevHash"))) {
                    return broken(out, n, "앞 기록과 연결이 끊김", f, lineNo);
                }
                String h = (String) r.remove("hash");
                if (!sha256(Json.write(r)).equals(h)) {
                    return broken(out, n, "기록 내용이 바뀜", f, lineNo);
                }
                prev = h;
            }
        }
        out.put("ok", true);
        out.put("count", n);
        out.put("lastHash", prev);
        return out;
    }

    private static Map<String, Object> broken(Map<String, Object> out, long seq, String why, Path f, int line) {
        out.put("ok", false);
        out.put("brokenAt", seq);
        out.put("why", why);
        out.put("file", f.getFileName().toString() + ":" + line);
        return out;
    }

    static String sha256(String s) {
        return sha256(s.getBytes(StandardCharsets.UTF_8));
    }

    static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
