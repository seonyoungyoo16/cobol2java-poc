package c2j.console;

import c2j.harness.Evidence;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 검증 실행의 증거 스냅샷(evidence.json, scripts/verify.sh 가 씀)을 지금 파일과 다시 맞춰 본다.
 * <ul>
 *   <li>fresh — 판정이 기대는 원본·카피북·데이터셋·런타임이 실행 때와 같다</li>
 *   <li>stale — 원본·카피북·데이터셋 파일이나 c2j 런타임 소스가 바뀌었다. 다시 실행해야 이 판정을 쓸 수 있다</li>
 *   <li>tampered — 실행 기록(입력·생성 Java·산출물·report.json)이나 증거 파일 자체가 실행 뒤에 바뀌었다</li>
 *   <li>none — 증거 스냅샷이 없는 이전 형식의 실행</li>
 * </ul>
 * 파일 해시는 (경로, 크기, 수정 시각)으로 캐시한다.
 */
final class RunEvidence {

    private record Stamp(long size, FileTime mtime, String sha) {
    }

    private final Map<Path, Stamp> cache = new ConcurrentHashMap<>();
    private final Map<Path, String[]> treeCache = new ConcurrentHashMap<>();

    /** runDir 는 <루트>/out/verify/<프로그램>/<데이터셋>. root 는 원본 경로를 푸는 프로젝트 폴더. */
    @SuppressWarnings("unchecked")
    Map<String, Object> check(Path runDir, Path root) throws IOException {
        Map<String, Object> out = new LinkedHashMap<>();
        Path ef = runDir.resolve("evidence.json");
        List<Map<String, Object>> reasons = new ArrayList<>();
        out.put("reasons", reasons);
        if (!Files.isRegularFile(ef)) {
            out.put("state", "none");
            return out;
        }
        String text = Files.readString(ef, StandardCharsets.UTF_8);
        Map<String, Object> ev;
        try {
            ev = (Map<String, Object>) Json.parse(text);
        } catch (RuntimeException e) {
            out.put("state", "tampered");
            reasons.add(reason("tampered", "evidence", "evidence.json", "증거 파일을 읽을 수 없습니다"));
            return out;
        }
        boolean sealOk = Evidence.sealOk(text);
        out.put("schema", ev.get("schema"));
        out.put("createdAt", ev.get("createdAt"));
        out.put("seal", ev.get("seal"));
        out.put("sealOk", sealOk);
        if (!sealOk) {
            reasons.add(reason("tampered", "evidence", "evidence.json", "증거 파일이 봉인 뒤에 바뀌었습니다"));
        }
        int sources = 0;
        int copybooks = 0;
        for (Map<String, Object> s : list(ev.get("sources"))) {
            String role = (String) s.get("role");
            if ("copybook".equals(role)) {
                copybooks++;
            } else {
                sources++;
            }
            compare(root.resolve((String) s.get("path")), s, "stale", role, reasons);
        }
        List<Map<String, Object>> ds = list(ev.get("datasetFiles"));
        for (Map<String, Object> s : ds) {
            compare(root.resolve((String) s.get("path")), s, "stale", "dataset", reasons);
        }
        List<Map<String, Object>> inputs = list(ev.get("inputs"));
        for (Map<String, Object> s : inputs) {
            compare(runDir.resolve((String) s.get("path")), s, "tampered", "input", reasons);
        }
        List<Map<String, Object>> java = list(ev.get("java"));
        for (Map<String, Object> s : java) {
            compare(runDir.resolve((String) s.get("path")), s, "tampered", "java", reasons);
        }
        Path rep = runDir.resolve("report.json");
        String repSha = Files.isRegularFile(rep) ? sha(rep) : "";
        if (!repSha.equals(ev.get("reportSha256"))) {
            reasons.add(reason("tampered", "report", "report.json", "판정 기록(report.json)이 실행 뒤에 바뀌었습니다"));
        } else if (Files.isRegularFile(rep)) {
            // 판정 기록이 그대로면, 그 기록이 말하는 산출물 해시와 지금 산출물 파일도 맞아야 한다
            Map<String, Object> r = (Map<String, Object>) Json.parse(Files.readString(rep, StandardCharsets.UTF_8));
            for (Map<String, Object> a : list(r.get("artifacts"))) {
                String f = (String) a.get("file");
                for (String side : List.of("cobol", "java")) {
                    Path p = runDir.resolve(side).resolve(f);
                    String want = (String) a.get(side + "Sha256");
                    String got = Files.isRegularFile(p) ? sha(p) : Evidence.sha(new byte[0]);
                    if (!got.equals(want)) {
                        reasons.add(reason("tampered", "artifact", side + "/" + f, (side.equals("cobol") ? "원본" : "변환본") + " 산출물이 판정 뒤에 바뀌었습니다"));
                    }
                }
            }
        }
        Map<String, Object> tc = (Map<String, Object>) ev.getOrDefault("toolchain", Map.of());
        Map<String, Object> tools = new LinkedHashMap<>();
        for (String t : Evidence.TOOLCHAIN) {
            String was = (String) tc.get(t);
            String now = treeSha(root.resolve(t));
            boolean same = was != null && was.equals(now);
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("recorded", was);
            x.put("current", now);
            x.put("same", same);
            tools.put(t, x);
            if (!same && t.startsWith("runtime")) {
                reasons.add(reason("stale", "runtime", t, "c2j 런타임 소스가 실행 뒤에 바뀌었습니다"));
            }
        }
        out.put("toolchain", tools);
        out.put("gnucobolImage", tc.get("gnucobolImage"));
        out.put("options", tc.get("options"));
        out.put("javaVersion", tc.get("javaVersion"));
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("sources", sources);
        counts.put("copybooks", copybooks);
        counts.put("datasetFiles", ds.size());
        counts.put("inputs", inputs.size());
        counts.put("java", java.size());
        out.put("counts", counts);
        out.put("items", ev.get("sources"));
        out.put("datasetFiles", ds);
        boolean tampered = reasons.stream().anyMatch(x -> "tampered".equals(x.get("severity")));
        out.put("state", tampered ? "tampered" : reasons.isEmpty() ? "fresh" : "stale");
        return out;
    }

    private void compare(Path file, Map<String, Object> rec, String severity, String kind, List<Map<String, Object>> reasons)
            throws IOException {
        String want = (String) rec.get("sha256");
        String path = (String) rec.get("path");
        if (!Files.isRegularFile(file)) {
            if (want != null && !want.isEmpty()) {
                reasons.add(reason(severity, kind, path, label(kind) + " 파일이 없습니다"));
            }
            return;
        }
        if (!sha(file).equals(want)) {
            reasons.add(reason(severity, kind, path, label(kind) + " 파일이 실행 뒤에 바뀌었습니다"));
        }
    }

    static String label(String kind) {
        return switch (kind) {
            case "program" -> "원본 COBOL";
            case "subprogram" -> "서브프로그램";
            case "driver" -> "호출 드라이버";
            case "copybook" -> "카피북";
            case "stub" -> "스텁";
            case "harness" -> "하네스";
            case "dataset" -> "데이터셋";
            case "input" -> "실행 입력";
            case "java" -> "생성 Java";
            default -> kind;
        };
    }

    private static Map<String, Object> reason(String severity, String kind, String path, String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("severity", severity);
        m.put("kind", kind);
        m.put("path", path);
        m.put("text", text);
        return m;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object o) {
        return o instanceof List<?> l ? (List<Map<String, Object>>) l : List.of();
    }

    String sha(Path p) throws IOException {
        Path k = p.toAbsolutePath().normalize();
        long size = Files.size(k);
        FileTime mt = Files.getLastModifiedTime(k);
        Stamp s = cache.get(k);
        // 방금(2초 안) 바뀐 파일은 수정 시각 해상도 안에서 다시 바뀔 수 있어 캐시를 믿지 않는다 (git 의 racy-clean 과 같은 이유)
        boolean racy = System.currentTimeMillis() - mt.toMillis() < 2000;
        if (s != null && !racy && s.size() == size && s.mtime().equals(mt)) {
            return s.sha();
        }
        String sha = Evidence.sha(Files.readAllBytes(k));
        cache.put(k, new Stamp(size, mt, sha));
        return sha;
    }

    /** 소스 트리 해시. 1초 안에 다시 물으면 앞 값을 쓴다 (목록 화면이 실행마다 묻는다). */
    String treeSha(Path dir) throws IOException {
        Path k = dir.toAbsolutePath().normalize();
        String[] c = treeCache.get(k);
        long now = System.currentTimeMillis();
        if (c != null && now - Long.parseLong(c[0]) < 1000) {
            return c[1];
        }
        String v = Evidence.treeSha(k);
        treeCache.put(k, new String[]{Long.toString(now), v});
        return v;
    }
}
