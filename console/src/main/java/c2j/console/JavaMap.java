package c2j.console;

import com.sun.net.httpserver.HttpExchange;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 콘솔 "Java 지도": scripts/java-map.sh 가 만든 Floorplan 지도(out/java-map/app/floorplan)를 로그인한 사용자에게
 * /javamap/ 으로 내주고, 요약(c2j-programs.json)과 다시 만들기 상태를 API 로 낸다.
 * 다시 만들기는 한 번에 하나만 돈다. 스크립트가 "STEP n/m 이름" 줄로 진행을 알린다.
 * 지도는 외부 주소를 부르지 않는다. Floorplan 의 질문 기능(serve.mjs)은 쓰지 않는다.
 */
final class JavaMap {
    static final List<String> STEPS = List.of("변환본 다시 만들기", "서버·화면·런타임 모으기", "동등성 기록 붙이기", "지도 빌드", "지도 점검");
    private static final Pattern STEP = Pattern.compile("^STEP (\\d+)/(\\d+) (.+)$");
    private static final Pattern ERROR = Pattern.compile("^(make-map: .+|\\s*error: .+|.*없습니다.*|.*FAILED.*)$");

    private final Path dir;
    private final List<String> command;
    private final Path workDir;
    private final Map<String, String> env;

    private String state = "idle"; // idle | running | done | failed
    private int step;
    private String error;
    private Instant startedAt;
    private Instant finishedAt;
    private String startedBy;

    /**
     * @param dir     지도 폴더 (index.html, c2j-programs.json 이 있는 곳)
     * @param command 다시 만들기 명령 (null 이면 다시 만들기를 막는다)
     */
    JavaMap(Path dir, List<String> command, Path workDir, Map<String, String> env) {
        this.dir = dir.toAbsolutePath().normalize();
        this.command = command;
        this.workDir = workDir;
        this.env = env;
    }

    Path dir() {
        return dir;
    }

    boolean available() {
        return Files.isRegularFile(dir.resolve("index.html")) && Files.isRegularFile(dir.resolve("c2j-programs.json"));
    }

    /** 화면용 요약: 지도가 있는지, 만든 시각, 프로그램별 판정, 다시 만들기 상태. */
    synchronized Map<String, Object> summary() throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        boolean ok = available();
        m.put("available", ok);
        if (ok) {
            Object s = Json.parse(Files.readString(dir.resolve("c2j-programs.json"), StandardCharsets.UTF_8));
            if (s instanceof Map<?, ?> sm) {
                m.put("project", sm.get("project"));
                m.put("programs", sm.get("programs"));
                m.put("counts", sm.get("counts"));
            }
            m.put("builtAt", Files.getLastModifiedTime(dir.resolve("index.html")).toInstant().toString());
            m.put("url", "/javamap/");
        }
        m.put("canRebuild", command != null);
        m.put("rebuild", status());
        return m;
    }

    synchronized Map<String, Object> status() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("state", state);
        r.put("step", step);
        r.put("steps", STEPS);
        r.put("error", error);
        r.put("startedAt", startedAt == null ? null : startedAt.toString());
        r.put("finishedAt", finishedAt == null ? null : finishedAt.toString());
        r.put("startedBy", startedBy);
        return r;
    }

    /** 끝난 결과: ok, 오류 문장, 걸린 시간(초). */
    record Result(boolean ok, String error, long seconds) {
    }

    /**
     * 다시 만들기를 시작한다. 이미 돌고 있으면 false. 끝나면 done 을 부른다(감사 기록용).
     */
    synchronized boolean start(String userId, Consumer<Result> done) {
        if (command == null) {
            throw new Governance.Denied(409, "이 서버는 지도 다시 만들기 명령이 설정되지 않았습니다.");
        }
        if (state.equals("running")) {
            return false;
        }
        state = "running";
        step = 0;
        error = null;
        startedAt = Instant.now();
        finishedAt = null;
        startedBy = userId;
        Thread t = new Thread(() -> run(done), "java-map-rebuild");
        t.setDaemon(true);
        t.start();
        return true;
    }

    private void run(Consumer<Result> done) {
        Deque<String> tail = new ArrayDeque<>();
        List<String> errors = new ArrayList<>();
        int code;
        try {
            ProcessBuilder pb = new ProcessBuilder(command).directory(workDir.toFile()).redirectErrorStream(true);
            pb.environment().putAll(env);
            Process p = pb.start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = r.readLine()) != null; ) {
                    Matcher m = STEP.matcher(line);
                    if (m.matches()) {
                        synchronized (this) {
                            step = Integer.parseInt(m.group(1)) - 1;
                        }
                    } else if (ERROR.matcher(line).matches()) {
                        errors.add(line.trim());
                    }
                    tail.addLast(line);
                    if (tail.size() > 20) {
                        tail.removeFirst();
                    }
                }
            }
            code = p.waitFor();
        } catch (IOException e) {
            code = -1;
            errors.add("명령을 실행하지 못했습니다: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            code = -1;
            errors.add("중단되었습니다");
        }
        Result res;
        synchronized (this) {
            finishedAt = Instant.now();
            if (code == 0) {
                state = "done";
                step = STEPS.size();
            } else {
                state = "failed";
                error = !errors.isEmpty() ? errors.get(errors.size() - 1).replaceFirst("^make-map: ", "")
                        : tail.isEmpty() ? "종료 코드 " + code : tail.peekLast();
            }
            res = new Result(code == 0, error, java.time.Duration.between(startedAt, finishedAt).toSeconds());
        }
        if (done != null) {
            done.accept(res);
        }
    }

    // ---------------------------------------------------------------- 정적 파일

    private static final Map<String, String> TYPES = Map.of(
            "html", "text/html; charset=utf-8", "json", "application/json; charset=utf-8",
            "js", "text/javascript; charset=utf-8", "mjs", "text/javascript; charset=utf-8",
            "css", "text/css; charset=utf-8", "svg", "image/svg+xml", "png", "image/png", "woff2", "font/woff2");

    /** /javamap/ 아래 파일. 지도 폴더 밖, 숨은 파일(.cache 등)과 Floorplan 의 서버 스크립트는 내주지 않는다. */
    void serve(HttpExchange ex, String rel) throws IOException {
        if (rel.isEmpty() || rel.endsWith("/")) {
            rel = rel + "index.html";
        }
        Path f = dir.resolve(rel).normalize();
        String name = f.getFileName().toString();
        boolean hidden = dir.relativize(f).toString().replace('\\', '/').matches("(^|.*/)\\..*");
        int dot = name.lastIndexOf('.');
        String type = dot < 0 ? null : TYPES.get(name.substring(dot + 1));
        if (!f.startsWith(dir) || hidden || type == null || name.equals("serve.mjs") || name.equals("query.mjs")
                || !Files.isRegularFile(f)) {
            Server.send(ex, 404, "text/plain; charset=utf-8", "not found");
            return;
        }
        ex.getResponseHeaders().set("X-Frame-Options", "SAMEORIGIN");
        Server.send(ex, 200, type, Files.readAllBytes(f));
    }
}
