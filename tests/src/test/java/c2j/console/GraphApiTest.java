package c2j.console;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 콘솔 통합: 한글 설명 카탈로그가 인벤토리·코드 비교에 붙고, /api/graph 가 CardDemo JCL·COBOL 지도를 돌려주며,
 * Neo4j 내보내기는 파일로 내려가고 감사 기록(GRAPH_EXPORTED)에 해시와 함께 남는다.
 */
class GraphApiTest {
    static final Path CD = Path.of("vendor/carddemo/app");
    @TempDir
    static Path runs;
    @TempDir
    static Path govDir;
    static Server server;
    static Governance gov;
    static GovKit.User dev;

    @BeforeAll
    static void start() throws Exception {
        Path db2 = CD.resolve("app-transaction-type-db2");
        Workspace ws = new Workspace("CardDemo 배치", List.of(CD.resolve("cbl/CBACT04C.cbl"), CD.resolve("cbl/CBSTM03A.CBL"),
                CD.resolve("cbl/CBSTM03B.CBL"), CD.resolve("cbl/CSUTLDTC.cbl")), List.of(CD.resolve("cpy")), runs)
                .withCatalog(Path.of("console/catalog.ko.tsv"))
                .withGraphScope(new Workspace.GraphScope(List.of(CD.resolve("cbl"), db2.resolve("cbl")),
                        List.of(CD.resolve("jcl"), CD.resolve("proc"), db2.resolve("jcl")),
                        List.of(CD.resolve("cpy"), CD.resolve("cpy-bms"), db2.resolve("cpy"), db2.resolve("dcl"))));
        gov = GovKit.gov(govDir, Clock.systemUTC(), null);
        server = GovKit.server(ws, new Assistant(ws, null, null), gov);
        dev = GovKit.login(server.port(), "dy.kim");
    }

    @AfterAll
    static void stop() {
        server.stop();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> json(String path) throws Exception {
        HttpResponse<String> r = dev.get(path);
        assertEquals(200, r.statusCode(), r.body());
        return (Map<String, Object>) Json.parse(r.body());
    }

    @Test
    @SuppressWarnings("unchecked")
    void inventoryAndCodeViewCarryTheKoreanDescription() throws Exception {
        List<Map<String, Object>> progs = (List<Map<String, Object>>) json("/api/overview").get("programs");
        Map<String, Object> p = progs.stream().filter(x -> "CBACT04C".equals(x.get("id"))).findFirst().orElseThrow();
        assertEquals("월 이자 계산", p.get("title"));
        assertTrue(((String) p.get("summary")).contains("이자"));
        assertEquals("This is a interest calculator program.", p.get("origin"), "source header kept as the original text");
        Map<String, Object> code = json("/api/programs/CSUTLDTC");
        assertEquals("날짜 검증 유틸리티", code.get("title"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void graphApiReturnsTheMapWithConversionStatus() throws Exception {
        Map<String, Object> g = json("/api/graph");
        List<Map<String, Object>> nodes = (List<Map<String, Object>>) g.get("nodes");
        List<Map<String, Object>> edges = (List<Map<String, Object>>) g.get("edges");
        Map<String, Object> cbact04c = nodes.stream().filter(n -> "pgm:CBACT04C".equals(n.get("id"))).findFirst().orElseThrow();
        assertEquals("unverified", cbact04c.get("status"), "programs the console converts carry their inventory status");
        assertEquals("월 이자 계산", cbact04c.get("title"));
        Map<String, Object> online = nodes.stream().filter(n -> "pgm:COSGN00C".equals(n.get("id"))).findFirst().orElseThrow();
        assertNull(online.get("status"), "outside the console's conversion scope");
        assertEquals(true, online.get("online"));
        assertTrue(edges.stream().anyMatch(e -> "step:INTCALC.STEP15".equals(e.get("from")) && "EXECUTES".equals(e.get("type"))
                && "pgm:CBACT04C".equals(e.get("to"))));
        Map<String, Object> a = (Map<String, Object>) g.get("analysis");
        List<Map<String, Object>> waves = (List<Map<String, Object>>) a.get("waves");
        assertEquals(34, waves.size());
        assertEquals("unverified", waves.stream().filter(w -> "CBSTM03B".equals(w.get("program"))).findFirst().orElseThrow().get("status"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void exportsAreFilesAndAudited() throws Exception {
        HttpResponse<byte[]> cy = dev.getBytes("/api/graph/export?format=cypher");
        assertEquals(200, cy.statusCode());
        assertTrue(cy.headers().firstValue("Content-Disposition").orElse("").contains("paritas-graph.cypher"));
        String text = new String(cy.body(), StandardCharsets.UTF_8);
        assertTrue(text.contains("n:Job;") && text.contains("[e:EXECUTES {key: r.key}]"));

        HttpResponse<byte[]> zip = dev.getBytes("/api/graph/export?format=zip");
        assertEquals(200, zip.statusCode());
        List<String> names = new ArrayList<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip.body()), StandardCharsets.UTF_8)) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                names.add(e.getName());
            }
        }
        assertEquals(List.of("nodes.csv", "relationships.csv", "load-csv.cypher", "graph.cypher"), names);
        assertEquals(404, dev.get("/api/graph/export?format=xml").statusCode());

        List<Map<String, Object>> rec = gov.audit.all().stream().filter(r -> "GRAPH_EXPORTED".equals(r.get("action"))).toList();
        assertEquals(2, rec.size());
        assertEquals("dy.kim", rec.get(1).get("actor"));
        assertEquals(AuditLog.sha256(zip.body()), ((Map<String, Object>) rec.get(1).get("detail")).get("sha256"));
    }
}
