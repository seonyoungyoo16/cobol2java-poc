package c2j.console;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 콘솔 NIST 회귀: 아직 돌리지 않았으면 실행 명령을, 돌렸으면 모듈 집계와 거부·다름 프로그램만 넘긴다. */
class NistServerTest {
    static final Path CD = Path.of("vendor/carddemo/app");

    @TempDir
    Path tmp;
    Server server;
    int port;

    @BeforeEach
    void start() throws Exception {
        Path src = Files.createDirectories(tmp.resolve("cbl"));
        Files.copy(CD.resolve("cbl/CBACT02C.cbl"), src.resolve("CBACT02C.cbl"));
        Workspace ws = new Workspace("CardDemo 배치", List.of(src.resolve("CBACT02C.cbl")), List.of(CD.resolve("cpy")),
                tmp.resolve("out/verify"));
        Governance gov = GovKit.gov(tmp.resolve("gov"), new GovKit.TestClock(), null);
        server = GovKit.server(ws, new Assistant(ws, null, null), gov);
        port = server.port();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    @SuppressWarnings("unchecked")
    void showsTheCommandThenTheMetric() throws Exception {
        GovKit.User dev = GovKit.login(port, "dy.kim");
        Map<String, Object> none = dev.json("/api/nist");
        assertEquals(false, none.get("available"));
        assertEquals("scripts/nist.sh", none.get("command"));

        Files.createDirectories(tmp.resolve("out/nist"));
        Files.writeString(tmp.resolve("out/nist/nist.json"), """
                {"generatedAt":"2026-12-17T00:00:00Z","suite":{"name":"NIST CCVS85 4.2 (newcob.val)","sha256":"e451","programs":3},
                 "commit":"abc1234","total":{"module":"ALL","programs":3,"excluded":1,"rejected":1,"compileFail":0,"mismatch":0,"same":1,"samePct":50.0},
                 "modules":[{"module":"NC","name":"핵심 기능","programs":3,"excluded":1,"rejected":1,"compileFail":0,"mismatch":0,"same":1,"samePct":50.0}],
                 "rejectReasons":[{"category":"WRITE ADVANCING is not supported","programs":1}],
                 "programs":[{"program":"NC101A","module":"NC","role":"MAIN","verdict":"REJECTED","reason":"x"},
                             {"program":"NC102A","module":"NC","role":"MAIN","verdict":"SAME","reason":null},
                             {"program":"NC103A","module":"NC","role":"MAIN","verdict":"EXCLUDED","reason":"y"}]}
                """);
        Map<String, Object> d = dev.json("/api/nist");
        assertEquals(true, d.get("available"));
        assertEquals(1, ((List<Object>) d.get("modules")).size());
        List<Map<String, Object>> progs = (List<Map<String, Object>>) d.get("programs");
        assertEquals(List.of("NC101A"), progs.stream().map(p -> p.get("program")).toList(), "같음·제외는 개수로만");
        assertEquals(50.0, ((Number) ((Map<String, Object>) d.get("total")).get("samePct")).doubleValue());
    }
}
