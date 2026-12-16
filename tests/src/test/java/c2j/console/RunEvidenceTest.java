package c2j.console;

import c2j.harness.Evidence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 증거 스냅샷(evidence.json): 판정이 기대는 원본·카피북·데이터셋·런타임이 바뀌면 "다시 확인 필요",
 * 실행 기록·증거 파일이 바뀌면 "기록 변경됨"이 되고, 그런 실행은 승인 조건의 현재 실행에서 빠진다.
 */
class RunEvidenceTest {
    static final Path APP = Path.of("samples/signon");

    @TempDir
    Path tmp;

    /** tmp/root 를 프로젝트 루트처럼: 원본·카피북·데이터셋·런타임 소스와 out/verify 실행 기록. */
    private Path root() throws IOException {
        Path root = tmp.resolve("root");
        Files.createDirectories(root.resolve("app/cbl"));
        Files.createDirectories(root.resolve("app/cpy"));
        Files.createDirectories(root.resolve("data"));
        Files.createDirectories(root.resolve("runtime/src/main/java/c2j/rt"));
        Files.writeString(root.resolve("app/cbl/SIGNBAT.cbl"), "       IDENTIFICATION DIVISION.\n");
        Files.writeString(root.resolve("app/cpy/USRSEC.cpy"), "       01 SEC-USER-DATA.\n");
        Files.writeString(root.resolve("data/usrsec.txt"), "ADMIN001\n");
        Files.writeString(root.resolve("runtime/src/main/java/c2j/rt/Cob.java"), "class Cob {}\r\n");
        return root;
    }

    /** scripts/verify.sh 가 남기는 모양의 실행 하나와 그 증거 스냅샷. */
    private static Path run(Path root, String dataset, String driverJava, String subJava) throws IOException {
        Path d = root.resolve("out/verify/SIGNBAT").resolve(dataset);
        Files.createDirectories(d.resolve("java/src/carddemo/batch"));
        Files.createDirectories(d.resolve("cobol"));
        Files.createDirectories(d.resolve("input"));
        Files.writeString(d.resolve("cobol/SYSOUT.txt"), "OK\n");
        Files.writeString(d.resolve("java/SYSOUT.txt"), "OK\n");
        Files.writeString(d.resolve("cobol/rc.txt"), "0\n");
        Files.writeString(d.resolve("java/rc.txt"), "0\n");
        Files.writeString(d.resolve("input/USRSEC.txt"), "ADMIN001\n");
        String okSha = Evidence.sha("OK\n".getBytes(StandardCharsets.UTF_8));
        String rcSha = Evidence.sha("0\n".getBytes(StandardCharsets.UTF_8));
        Files.writeString(d.resolve("report.json"), Json.write(Map.of("name", "SIGNBAT/" + dataset, "generatedAt", "2026-12-16T00:00:00Z",
                "allSame", true, "artifacts", List.of(
                        Map.of("file", "SYSOUT.txt", "records", 1L, "javaRecords", 1L, "same", true, "diffRecord", -1L,
                                "cobolSha256", okSha, "javaSha256", okSha),
                        Map.of("file", "rc.txt", "records", 1L, "javaRecords", 1L, "same", true, "diffRecord", -1L,
                                "cobolSha256", rcSha, "javaSha256", rcSha)))));
        Files.writeString(d.resolve("subs.txt"), "AUTHSVC\n");
        Files.writeString(d.resolve("java/src/carddemo/batch/Signbat.java"), driverJava);
        Files.writeString(d.resolve("java/src/carddemo/batch/Authsvc.java"), subJava);
        Files.writeString(d.resolve("evidence-sources.tsv"), "program\tapp/cbl/SIGNBAT.cbl\ncopybook\tapp/cpy/USRSEC.cpy\n");
        Files.writeString(d.resolve("dataset-files.txt"), "data/usrsec.txt\n");
        Files.writeString(d.resolve("evidence.json"), Evidence.build(root, d, "SIGNBAT", dataset, "", "sha256:eae313ea471c"));
        return d;
    }

    private Workspace workspace(Path root) {
        return new Workspace("업무 포털 인증", List.of(APP.resolve("cbl/AUTHSVC.cbl"), APP.resolve("cbl/SIGNBAT.cbl")),
                List.of(APP.resolve("cpy")), root.resolve("out/verify"));
    }

    @SuppressWarnings("unchecked")
    private static List<String> kinds(Map<String, Object> ev) {
        List<String> out = new ArrayList<>();
        for (Map<String, Object> r : (List<Map<String, Object>>) ev.get("reasons")) {
            out.add(r.get("severity") + ":" + r.get("kind"));
        }
        return out;
    }

    @Test
    void freshUntilASourceCopybookDatasetOrRuntimeChanges() throws Exception {
        Path root = root();
        Workspace ws = workspace(root);
        run(root, "basic", ws.source("SIGNBAT").java(), ws.source("AUTHSVC").java());

        Map<String, Object> ev = ws.evidenceOf("SIGNBAT", "basic");
        assertEquals("fresh", ev.get("state"), () -> String.valueOf(ev.get("reasons")));
        assertEquals(true, ev.get("sealOk"));
        assertEquals(1, ((Map<?, ?>) ev.get("counts")).get("copybooks"));
        assertEquals("fresh", ws.runs().get(0).get("evidence"));

        Path cpy = root.resolve("app/cpy/USRSEC.cpy");
        Files.writeString(cpy, "       01 SEC-USER-DATA. *> changed\n");
        assertEquals("stale", ws.evidenceOf("SIGNBAT", "basic").get("state"));
        assertEquals(List.of("stale:copybook"), kinds(ws.evidenceOf("SIGNBAT", "basic")));
        Files.writeString(cpy, "       01 SEC-USER-DATA.\n");

        Path data = root.resolve("data/usrsec.txt");
        Files.writeString(data, "ADMIN002\n");
        assertEquals(List.of("stale:dataset"), kinds(ws.evidenceOf("SIGNBAT", "basic")));
        Files.writeString(data, "ADMIN001\n");

        // 줄바꿈만 바뀐 런타임 소스(체크아웃 차이)는 같은 것으로 본다
        Path rt = root.resolve("runtime/src/main/java/c2j/rt/Cob.java");
        Files.writeString(rt, "class Cob {}\n");
        Thread.sleep(1100); // 소스 트리 해시 캐시(1초)
        assertEquals("fresh", ws.evidenceOf("SIGNBAT", "basic").get("state"));
        Files.writeString(rt, "class Cob { int changed; }\n");
        Thread.sleep(1100);
        assertEquals(List.of("stale:runtime"), kinds(ws.evidenceOf("SIGNBAT", "basic")));
    }

    @Test
    void editedRunRecordsOrEvidenceAreReportedAsTampered() throws Exception {
        Path root = root();
        Workspace ws = workspace(root);
        Path d = run(root, "basic", ws.source("SIGNBAT").java(), ws.source("AUTHSVC").java());

        Files.writeString(d.resolve("java/SYSOUT.txt"), "OK!\n");
        Map<String, Object> ev = ws.evidenceOf("SIGNBAT", "basic");
        assertEquals("tampered", ev.get("state"));
        assertEquals(List.of("tampered:artifact"), kinds(ev));
        Files.writeString(d.resolve("java/SYSOUT.txt"), "OK\n");

        Files.writeString(d.resolve("input/USRSEC.txt"), "ROOT\n");
        assertEquals(List.of("tampered:input"), kinds(ws.evidenceOf("SIGNBAT", "basic")));
        Files.writeString(d.resolve("input/USRSEC.txt"), "ADMIN001\n");
        assertEquals("fresh", ws.evidenceOf("SIGNBAT", "basic").get("state"));

        Path ef = d.resolve("evidence.json");
        String text = Files.readString(ef);
        Files.writeString(ef, text.replace("data/usrsec.txt", "data/USRSEC.txt"));
        Map<String, Object> broken = ws.evidenceOf("SIGNBAT", "basic");
        assertEquals("tampered", broken.get("state"));
        assertEquals(false, broken.get("sealOk"));
    }

    @Test
    void runWithoutSnapshotIsNoneAndStillCountsByJavaHash() throws Exception {
        Path root = root();
        Workspace ws = workspace(root);
        Path d = run(root, "basic", ws.source("SIGNBAT").java(), ws.source("AUTHSVC").java());
        Files.delete(d.resolve("evidence.json"));
        assertEquals("none", ws.evidenceOf("SIGNBAT", "basic").get("state"));
        Approvals ap = new Approvals(GovKit.gov(tmp.resolve("gov"), Clock.systemUTC(), null), ws);
        assertEquals(true, ap.runs("SIGNBAT", ap.current("SIGNBAT")).get(0).get("current"));
    }

    @Test
    void staleRunsDropOutOfApprovalConditions() throws Exception {
        Path root = root();
        Workspace ws = workspace(root);
        run(root, "basic", ws.source("SIGNBAT").java(), ws.source("AUTHSVC").java());
        Approvals ap = new Approvals(GovKit.gov(tmp.resolve("gov"), Clock.systemUTC(), null), ws);
        List<Map<String, Object>> runs = ap.runs("AUTHSVC", ap.current("AUTHSVC"));
        assertEquals(true, runs.get(0).get("current"));

        Files.writeString(root.resolve("data/usrsec.txt"), "ADMIN002\n");
        runs = ap.runs("AUTHSVC", ap.current("AUTHSVC"));
        assertEquals(false, runs.get(0).get("current"));
        List<Map<String, Object>> cond = Approvals.conditions(ap.current("AUTHSVC"), runs);
        assertEquals(false, cond.get(1).get("ok"));
        assertTrue(((String) cond.get(1).get("sub")).contains("다시 확인 필요 1건"), () -> String.valueOf(cond.get(1)));
    }

    @Test
    void approvalIsInvalidatedWhenTheRuntimeChanges() throws Exception {
        Path root = root();
        Workspace ws = workspace(root);
        Governance gov = GovKit.gov(tmp.resolve("gov"), Clock.systemUTC(), null);
        Approvals ap = new Approvals(gov, ws);
        Map<String, Object> target = ap.current("SIGNBAT").map();
        assertNotNull(target.get("runtimeSha"));
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("program", "SIGNBAT");
        a.put("state", "approved");
        a.put("target", target);
        a.put("history", new ArrayList<>());
        Files.writeString(gov.dir.resolve("approvals/SIGNBAT.json"), Json.write(a));

        ap.sync();
        assertEquals("approved", ap.load("SIGNBAT").get("state"), "nothing changed yet");

        Files.writeString(root.resolve("runtime/src/main/java/c2j/rt/Cob.java"), "class Cob { int changed; }\n");
        Thread.sleep(1100);
        ap.sync();
        Map<String, Object> after = ap.load("SIGNBAT");
        assertEquals("invalid", after.get("state"));
        assertTrue(String.valueOf(Approvals.history(after).get(0).get("comment")).contains("c2j 런타임"));

        // runtimeSha 가 없는 이전 형식의 승인은 런타임 비교를 건너뛴다
        a.put("target", new LinkedHashMap<>(ap.current("SIGNBAT").map()) {{ remove("runtimeSha"); }});
        Files.writeString(gov.dir.resolve("approvals/SIGNBAT.json"), Json.write(a));
        Files.writeString(root.resolve("runtime/src/main/java/c2j/rt/Cob.java"), "class Cob { int again; }\n");
        Thread.sleep(1100);
        ap.sync();
        assertEquals("approved", ap.load("SIGNBAT").get("state"));
    }
}
