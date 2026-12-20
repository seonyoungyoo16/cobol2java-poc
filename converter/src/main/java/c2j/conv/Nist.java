package c2j.conv;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * NIST COBOL85 검증 묶음(CCVS85, newcob.val) 회귀 실행기의 변환본 쪽.
 * <ul>
 *   <li>{@link #split}: newcob.val 을 프로그램·카피북(CLBRY)·입력 데이터(DATA*)로 나눈다.
 *       EXEC85 기본 설정과 같이 7열의 선택 문자 A·E·H·L·Y·T 줄은 넣고, 나머지 선택 문자 줄은 주석으로 바꾼다.
 *       X-카드는 컴퓨터 이름(X-82·X-83)과 LABEL(X-84)만 치환하고, 파일 이름 자리(XXXXXnnn)는 ASSIGN 이름 그대로 둔다.</li>
 *   <li>{@link #runJava}: 모듈별로 변환 → Java 컴파일 → (주 프로그램만) 실행하고 결과를 남긴다.</li>
 * </ul>
 * 원본(GnuCOBOL) 실행은 scripts/nist.sh, 비교·집계는 c2j.harness.NistReport 가 한다.
 */
public final class Nist {
    private Nist() {
    }

    /** EXEC85 B10-1-INIT-OPTION-SWITCHES 의 기본 선택 문자. */
    static final String SELECTED = "AEHLYT";
    /** 치환하는 X-카드 (나머지는 파일 이름 자리라 그대로 둔다). */
    static final Map<String, String> X_CARDS = Map.of(
            "XXXXX082", "IBM-370", "XXXXX083", "IBM-370", "XXXXX084", "OMITTED");

    /**
     * 나눈 프로그램 하나. role: MAIN(실행 단위의 첫 단계), STEP(같은 실행 폴더에서 parent 뒤에 이어 실행, 헤더의 SUBPRG),
     * SUB(CALL 로 불리는 프로그램, 헤더의 SUBRTN). data: 표준 입력으로 줄 DATA* 가 있음.
     */
    record Prog(String name, String module, String role, String parent, boolean data) {
    }

    /** 원본 한 줄을 EXEC85 기본 설정처럼 바꾼다. */
    static String line(String raw) {
        String l = raw.length() > 80 ? raw.substring(0, 80) : raw;
        if (l.length() >= 7) {
            char c = l.charAt(6);
            if (c != 'D' && Character.isLetter(c)) {
                l = l.substring(0, 6) + (SELECTED.indexOf(c) >= 0 ? ' ' : '*') + l.substring(7);
            }
        }
        for (Map.Entry<String, String> x : X_CARDS.entrySet()) {
            int i = l.indexOf(x.getKey());
            if (i >= 0) {
                String v = String.format("%-" + x.getKey().length() + "s", x.getValue());
                l = l.substring(0, i) + v + l.substring(i + x.getKey().length());
            }
        }
        return l;
    }

    /** newcob.val → outDir/{MOD}/{PROG}.cbl, outDir/copy/{NAME}.cpy, outDir/data/{PROG}.txt, outDir/programs.tsv. */
    static List<Prog> split(Path val, Path outDir) throws IOException {
        List<String> lines = Files.readAllLines(val, StandardCharsets.ISO_8859_1);
        Map<String, List<String>> data = new LinkedHashMap<>();
        List<String[]> cobol = new ArrayList<>();
        List<String> cur = null;
        String kind = null;
        String name = null;
        String role = null;
        String parent = null;
        for (String raw : lines) {
            if (raw.startsWith("*HEADER,")) {
                flush(outDir, kind, name, role, parent, cur, cobol, data);
                // 73열 뒤에 식별 문자열이 붙은 헤더가 있다 (*HEADER,COBOL,ST140A ... TES00010)
                String[] h = raw.substring(0, Math.min(72, raw.length())).trim().split(",");
                for (int k = 0; k < h.length; k++) {
                    h[k] = h[k].trim().split("\\s+")[0];
                }
                kind = h[1];
                parent = h.length > 2 ? h[2] : "";
                name = h.length > 4 ? h[4] : parent;
                role = h.length > 4 ? (h[3].equals("SUBRTN") ? "SUB" : "STEP") : "MAIN";
                cur = new ArrayList<>();
            } else if (raw.startsWith("*END-OF,")) {
                flush(outDir, kind, name, role, parent, cur, cobol, data);
                kind = null;
                cur = null;
            } else if (cur != null) {
                cur.add(kind.equals("DATA*") ? stripRight(raw) : stripRight(line(raw)));
            }
        }
        flush(outDir, kind, name, role, parent, cur, cobol, data);
        List<Prog> progs = new ArrayList<>();
        for (String[] c : cobol) {
            progs.add(new Prog(c[0], c[1], c[2], c[3], data.containsKey(c[0])));
        }
        StringBuilder tsv = new StringBuilder("program\tmodule\trole\tparent\tdata\n");
        for (Prog p : progs) {
            tsv.append(p.name()).append('\t').append(p.module()).append('\t').append(p.role()).append('\t').append(p.parent())
                    .append('\t').append(p.data() ? "Y" : "-").append('\n');
        }
        Files.writeString(outDir.resolve("programs.tsv"), tsv.toString(), StandardCharsets.UTF_8);
        return progs;
    }

    private static void flush(Path outDir, String kind, String name, String role, String parent, List<String> cur, List<String[]> cobol,
                              Map<String, List<String>> data) throws IOException {
        if (kind == null || cur == null || name == null || name.isEmpty()) {
            return;
        }
        String body = String.join("\n", cur) + "\n";
        switch (kind) {
            case "COBOL" -> {
                if (name.equals("EXEC85")) {
                    return;
                }
                String mod = name.substring(0, 2);
                Path f = outDir.resolve(mod).resolve(name + ".cbl");
                Files.createDirectories(f.getParent());
                Files.writeString(f, body, StandardCharsets.ISO_8859_1);
                cobol.add(new String[]{name, mod, role, parent});
            }
            case "CLBRY" -> {
                Path f = outDir.resolve("copy").resolve(name + ".cpy");
                Files.createDirectories(f.getParent());
                Files.writeString(f, body, StandardCharsets.ISO_8859_1);
            }
            case "DATA*" -> {
                Path f = outDir.resolve("data").resolve(name + ".txt");
                Files.createDirectories(f.getParent());
                Files.writeString(f, body, StandardCharsets.ISO_8859_1);
                data.put(name, cur);
            }
            default -> {
            }
        }
    }

    private static String stripRight(String s) {
        int e = s.length();
        while (e > 0 && s.charAt(e - 1) == ' ') {
            e--;
        }
        return s.substring(0, e);
    }

    static List<Prog> readPrograms(Path srcDir) throws IOException {
        List<Prog> out = new ArrayList<>();
        List<String> rows = Files.readAllLines(srcDir.resolve("programs.tsv"), StandardCharsets.UTF_8);
        for (String r : rows.subList(1, rows.size())) {
            String[] c = r.split("\t");
            out.add(new Prog(c[0], c[1], c[2], c[3], c[4].equals("Y")));
        }
        return out;
    }

    /**
     * 모듈마다 변환 → 컴파일 → 실행. 결과는 outDir/{MOD}/{PROG}/ 에 convert.txt·status.txt, 실행 폴더 run/ (rc.txt·SYSOUT.txt·인쇄 파일).
     * status: REJECTED(변환 거부) · COMPILE_FAIL(Java 컴파일 실패) · RAN(실행함) · CONVERTED(보조 프로그램, 실행 안 함).
     */
    static int runJava(Path srcDir, Path outDir, Path runtime, Set<String> modules, String fixedTime, int threads)
            throws IOException, InterruptedException {
        List<Prog> progs = readPrograms(srcDir);
        javax.tools.JavaCompiler jc = javax.tools.ToolProvider.getSystemJavaCompiler();
        if (jc == null) {
            System.err.println("nist-java: JDK compiler is not available");
            return 1;
        }
        List<Path> copy = List.of(srcDir.resolve("copy"));
        List<Prog> runnable = new ArrayList<>();
        int rejected = 0;
        int compileFail = 0;
        for (Prog p : progs) {
            if (!modules.isEmpty() && !modules.contains(p.module())) {
                continue;
            }
            Path dir = outDir.resolve(p.module()).resolve(p.name());
            deleteTree(dir);
            Files.createDirectories(dir);
            String pkg = "nist." + p.module().toLowerCase(Locale.ROOT);
            Path srcOut = outDir.resolve(p.module()).resolve("src");
            Path classes = outDir.resolve(p.module()).resolve("classes");
            Files.createDirectories(classes);
            String cls;
            try {
                Lexer lx = new Lexer(copy);
                lx.lexFile(srcDir.resolve(p.module()).resolve(p.name() + ".cbl"));
                CobolProgramModel model = Parser.parse(lx, p.name() + ".cbl", CompileOptions.DEFAULT);
                JavaGenerator.Result r = new JavaGenerator(model, pkg).generate();
                if (!r.ok()) {
                    Files.writeString(dir.resolve("convert.txt"), String.join("\n", r.errors()) + "\n", StandardCharsets.UTF_8);
                    Files.writeString(dir.resolve("status.txt"), "REJECTED\n");
                    rejected++;
                    continue;
                }
                cls = r.className();
                Path f = srcOut.resolve(pkg.replace('.', '/')).resolve(cls + ".java");
                Files.createDirectories(f.getParent());
                Files.writeString(f, r.source(), StandardCharsets.UTF_8);
                StringWriter err = new StringWriter();
                int rc = jc.run(null, null, new java.io.OutputStream() {
                    @Override
                    public void write(int b) {
                        err.write(b);
                    }
                }, "-encoding", "UTF-8", "-nowarn", "-cp", runtime.toString() + java.io.File.pathSeparator + classes,
                        "-d", classes.toString(), f.toString());
                if (rc != 0) {
                    Files.writeString(dir.resolve("convert.txt"), err.toString(), StandardCharsets.UTF_8);
                    Files.writeString(dir.resolve("status.txt"), "COMPILE_FAIL\n");
                    compileFail++;
                    continue;
                }
            } catch (RuntimeException | StackOverflowError e) {
                StringWriter sw = new StringWriter();
                sw.write(e.getClass().getSimpleName() + ": " + e.getMessage() + "\n");
                e.printStackTrace(new PrintWriter(sw));
                Files.writeString(dir.resolve("convert.txt"), sw.toString(), StandardCharsets.UTF_8);
                Files.writeString(dir.resolve("status.txt"), "REJECTED\n");
                rejected++;
                continue;
            }
            Files.writeString(dir.resolve("class.txt"), pkg + "." + cls + "\n");
            Files.writeString(dir.resolve("status.txt"), "CONVERTED\n");
            if (p.role().equals("MAIN")) {
                runnable.add(p);
            }
        }
        // 실행: 프로그램마다 새 JVM (STOP RUN 이 JVM 을 끝내므로). 모듈 classes 를 같이 올려 CALL 이 같은 모듈의 서브프로그램을 찾는다
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, threads));
        List<Future<?>> fs = new ArrayList<>();
        String javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        for (Prog p : runnable) {
            List<Prog> steps = new ArrayList<>(List.of(p));
            for (Prog q : progs) {
                if (q.role().equals("STEP") && q.parent().equals(p.name())) {
                    steps.add(q);
                }
            }
            fs.add(pool.submit(() -> {
                runJob(p, steps, srcDir, outDir, runtime, javaBin, fixedTime);
                return null;
            }));
        }
        for (Future<?> f : fs) {
            try {
                f.get();
            } catch (java.util.concurrent.ExecutionException e) {
                System.err.println("nist-java: " + e.getCause());
            }
        }
        pool.shutdown();
        System.out.println("nist-java: " + runnable.size() + " ran, " + rejected + " rejected, " + compileFail + " compile failures");
        return 0;
    }

    /**
     * 실행 단위 하나: 첫 단계(MAIN)와 이어지는 단계(STEP)를 같은 폴더 run/ 에서 차례로 실행한다.
     * 단계마다 인쇄 파일(XXXXX055)을 {단계}.prt 로, 종료 코드를 {단계}.rc 로 옮겨 둔다. 변환·컴파일이 안 된 단계에서 멈춘다.
     */
    private static void runJob(Prog main, List<Prog> steps, Path srcDir, Path outDir, Path runtime, String javaBin, String fixedTime)
            throws IOException, InterruptedException {
        Path run = outDir.resolve(main.module()).resolve(main.name()).resolve("run");
        Files.createDirectories(run);
        Path classes = outDir.resolve(main.module()).resolve("classes").toAbsolutePath();
        for (Prog p : steps) {
            Path cf = outDir.resolve(p.module()).resolve(p.name()).resolve("class.txt");
            if (!Files.exists(cf)) {
                Files.writeString(run.resolve(p.name() + ".rc"), "not-run\n");
                break;
            }
            String cls = Files.readString(cf).trim();
            ProcessBuilder pb = new ProcessBuilder(javaBin, "-Duser.timezone=UTC", "-Xss16m",
                    "-cp", runtime.toAbsolutePath() + java.io.File.pathSeparator + classes, cls);
            pb.directory(run.toFile());
            pb.environment().put("C2J_FIXED_TIME", fixedTime);
            pb.redirectOutput(run.resolve(p.name() + ".out").toFile());
            pb.redirectError(run.resolve(p.name() + ".err").toFile());
            Path data = srcDir.resolve("data").resolve(p.name() + ".txt");
            pb.redirectInput(Files.exists(data) ? data.toFile() : emptyFile(outDir));
            Process pr = pb.start();
            String rc;
            if (pr.waitFor(60, TimeUnit.SECONDS)) {
                rc = String.valueOf(pr.exitValue());
            } else {
                pr.destroyForcibly();
                pr.waitFor(10, TimeUnit.SECONDS);
                rc = "timeout";
            }
            Files.writeString(run.resolve(p.name() + ".rc"), rc + "\n");
            Path prt = run.resolve("XXXXX055");
            if (Files.exists(prt)) {
                Files.move(prt, run.resolve(p.name() + ".prt"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            Files.writeString(outDir.resolve(p.module()).resolve(p.name()).resolve("status.txt"), "RAN\n");
        }
    }

    private static synchronized java.io.File emptyFile(Path outDir) throws IOException {
        Path e = outDir.resolve("empty.txt");
        if (!Files.exists(e)) {
            Files.createDirectories(outDir);
            Files.writeString(e, "");
        }
        return e.toFile();
    }

    private static void deleteTree(Path p) throws IOException {
        if (!Files.exists(p)) {
            return;
        }
        try (var s = Files.walk(p)) {
            for (Path x : s.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.delete(x);
            }
        }
    }
}
