package c2j.harness;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 검증 실행 하나의 증거 스냅샷(evidence.json)을 쓴다.
 * <p>
 * 원본 COBOL·서브프로그램·카피북, 데이터셋 원본 파일, 실제로 넣은 입력, 생성 Java, 산출물 해시와
 * 런타임·변환기·하네스 소스 트리 해시를 한 파일에 묶고, 내용 전체의 SHA-256(seal)을 끝에 붙인다.
 * 콘솔은 이 파일로 "이 판정이 지금 소스·런타임에도 유효한가"를 다시 계산한다.
 * <p>
 * 사용법: Evidence &lt;실행 폴더&gt; &lt;프로그램&gt; &lt;데이터셋&gt; [OPTIONS] [GnuCOBOL 이미지 ID]
 * 실행 폴더의 evidence-sources.tsv(역할\t경로)와 dataset-files.txt(경로)를 읽는다. 경로는 프로젝트 루트(현재 폴더) 기준.
 */
public final class Evidence {

    public static final String SCHEMA = "c2j-evidence/1";
    /** 소스 트리 해시를 내는 폴더. 런타임이 바뀌면 같은 Java 도 다르게 돌 수 있으므로 판정을 다시 확인해야 한다. */
    public static final List<String> TOOLCHAIN = List.of("runtime/src/main/java", "converter/src/main/java", "harness/src/main/java");

    private Evidence() {
    }

    public static void main(String[] args) throws IOException {
        Path run = Path.of(args[0]);
        String program = args[1];
        String dataset = args[2];
        String options = args.length > 3 ? args[3] : "";
        String image = args.length > 4 ? args[4] : "";
        Files.writeString(run.resolve("evidence.json"), build(Path.of("."), run, program, dataset, options, image), StandardCharsets.UTF_8);
        System.out.println("evidence: " + run.resolve("evidence.json"));
    }

    public static String build(Path root, Path run, String program, String dataset, String options, String image) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"schema\":").append(Compare.q(SCHEMA)).append(",\"createdAt\":").append(Compare.q(Instant.now().toString()))
                .append(",\"program\":").append(Compare.q(program)).append(",\"dataset\":").append(Compare.q(dataset));

        sb.append(",\"sources\":[");
        Set<String> seen = new LinkedHashSet<>();
        boolean first = true;
        Path tsv = run.resolve("evidence-sources.tsv");
        if (Files.isRegularFile(tsv)) {
            for (String line : Files.readAllLines(tsv, StandardCharsets.UTF_8)) {
                String[] f = line.split("\t", 2);
                if (f.length < 2 || f[1].isBlank() || !seen.add(f[1].trim())) {
                    continue;
                }
                String rel = f[1].trim();
                sb.append(first ? "" : ",").append(fileEntry(f[0], rel, root.resolve(rel)));
                first = false;
            }
        }
        sb.append(']');

        sb.append(",\"datasetFiles\":[");
        first = true;
        seen.clear();
        Path dsf = run.resolve("dataset-files.txt");
        if (Files.isRegularFile(dsf)) {
            for (String rel : Files.readAllLines(dsf, StandardCharsets.UTF_8)) {
                rel = rel.trim();
                if (rel.isEmpty() || !seen.add(rel)) {
                    continue;
                }
                sb.append(first ? "" : ",").append(fileEntry("dataset", rel, root.resolve(rel)));
                first = false;
            }
        }
        sb.append(']');

        sb.append(",\"inputs\":").append(treeEntries(run, "input"));
        sb.append(",\"java\":").append(treeEntries(run, "java/src"));

        Path rep = run.resolve("report.json");
        sb.append(",\"reportSha256\":").append(Compare.q(Files.isRegularFile(rep) ? sha(Files.readAllBytes(rep)) : ""));

        sb.append(",\"toolchain\":{");
        for (int i = 0; i < TOOLCHAIN.size(); i++) {
            String t = TOOLCHAIN.get(i);
            sb.append(i == 0 ? "" : ",").append(Compare.q(t)).append(':').append(Compare.q(treeSha(root.resolve(t))));
        }
        sb.append(",\"gnucobolImage\":").append(Compare.q(image)).append(",\"options\":").append(Compare.q(options))
                .append(",\"javaVersion\":").append(Compare.q(System.getProperty("java.version"))).append('}');
        return seal(sb.toString());
    }

    /** 본문 뒤에 ,"seal":"본문 SHA-256"} 을 붙인다. 검사는 마지막 ,"seal": 앞까지를 다시 해시한다. */
    public static String seal(String body) {
        return body + ",\"seal\":" + Compare.q(sha(body.getBytes(StandardCharsets.UTF_8))) + "}\n";
    }

    /** seal 이 본문과 맞는지. 파일을 손으로 고치면 false. */
    public static boolean sealOk(String text) {
        int at = text.lastIndexOf(",\"seal\":\"");
        if (at < 0) {
            return false;
        }
        int end = text.indexOf('"', at + 9);
        return end > 0 && text.substring(at + 9, end).equals(sha(text.substring(0, at).getBytes(StandardCharsets.UTF_8)));
    }

    private static String fileEntry(String role, String rel, Path file) throws IOException {
        boolean exists = Files.isRegularFile(file);
        return "{\"role\":" + Compare.q(role) + ",\"path\":" + Compare.q(rel.replace('\\', '/')) + ",\"sha256\":"
                + Compare.q(exists ? sha(Files.readAllBytes(file)) : "") + ",\"bytes\":" + (exists ? Files.size(file) : -1) + "}";
    }

    private static String treeEntries(Path run, String sub) throws IOException {
        Path dir = run.resolve(sub);
        StringBuilder sb = new StringBuilder("[");
        if (Files.isDirectory(dir)) {
            boolean first = true;
            for (Path f : files(dir)) {
                String rel = run.relativize(f).toString().replace('\\', '/');
                sb.append(first ? "" : ",").append(fileEntry(sub.startsWith("java") ? "java" : "input", rel, f));
                first = false;
            }
        }
        return sb.append(']').toString();
    }

    private static List<Path> files(Path dir) throws IOException {
        try (Stream<Path> st = Files.walk(dir)) {
            return st.filter(Files::isRegularFile).sorted((a, b) -> a.toString().replace('\\', '/').compareTo(b.toString().replace('\\', '/'))).toList();
        }
    }

    /**
     * 폴더 안 파일 전체의 해시: "상대경로\0파일SHA-256\n" 을 경로 순으로 이어 붙여 해시한다.
     * 줄바꿈(CRLF/LF) 차이로 체크아웃마다 값이 달라지지 않도록 .java 는 CR 을 뺀 내용으로 해시한다. 폴더가 없으면 빈 문자열.
     */
    public static String treeSha(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Path f : files(dir)) {
            byte[] b = Files.readAllBytes(f);
            if (f.toString().endsWith(".java")) {
                b = stripCr(b);
            }
            sb.append(dir.relativize(f).toString().replace('\\', '/')).append('\0').append(sha(b)).append('\n');
        }
        return sha(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] stripCr(byte[] b) {
        int n = 0;
        byte[] out = new byte[b.length];
        for (byte v : b) {
            if (v != '\r') {
                out[n++] = v;
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }

    public static String sha(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 테스트·콘솔용: 실행 폴더 기준 파일 목록. */
    public static List<String> relFiles(Path run, String sub) throws IOException {
        List<String> out = new ArrayList<>();
        Path dir = run.resolve(sub);
        if (Files.isDirectory(dir)) {
            for (Path f : files(dir)) {
                out.add(run.relativize(f).toString().replace('\\', '/'));
            }
        }
        return out;
    }
}
