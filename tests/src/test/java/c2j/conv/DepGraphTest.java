package c2j.conv;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 의존성 그래프 (docs/spec/dependency-graph.md): COBOL 스캔(COPY·CALL·파일·SQL·CICS), JCL 해석(단계·PROC·DD·DSN RUN),
 * 노드·관계 조립, 전환 순서 분석, Neo4j 내보내기. 마지막 테스트들은 실제 CardDemo 소스 전체로 확인한다.
 */
class DepGraphTest {
    static final Path CD = Path.of("vendor/carddemo/app");

    /** 고정 형식 COBOL 한 줄: 7열 표시자 다음 8열부터. */
    static String c(String body) {
        return "       " + body;
    }

    static List<String> cobol(String... body) {
        for (String b : body) {
            assertTrue(c(b).length() <= 72, "test source line must fit in columns 8-72: " + b);
        }
        return java.util.Arrays.stream(body).map(DepGraphTest::c).toList();
    }

    @Test
    void scansCopyCallFilesAndOpenModes() {
        List<String> src = new java.util.ArrayList<>(List.of(
                "      * Program     : DEMO01",
                "      * Function    : Post daily records to the master",
                "      *               and print a summary.",
                "      ******************************************"));
        src.addAll(cobol(
                "IDENTIFICATION DIVISION.",
                "PROGRAM-ID. DEMO01.",
                "ENVIRONMENT DIVISION.",
                "FILE-CONTROL.",
                "    SELECT IN-FILE ASSIGN TO INDD",
                "           ORGANIZATION IS SEQUENTIAL.",
                "    SELECT OPTIONAL MAST-FILE ASSIGN TO UT-S-MASTDD.",
                "    SELECT OUT-FILE ASSIGN TO OUTDD.",
                "    SELECT NEVER-OPENED ASSIGN TO NODD.",
                "DATA DIVISION.",
                "WORKING-STORAGE SECTION.",
                "COPY CVACT01Y.",
                "COPY 'CVTRA05Y'.",
                "01 WS-PGM PIC X(08) VALUE 'SUBPGM1'.",
                "01 WS-OTHER PIC X(08).",
                "PROCEDURE DIVISION.",
                "    OPEN INPUT IN-FILE",
                "         I-O MAST-FILE",
                "    OPEN EXTEND OUT-FILE.",
                "    CALL 'SUBSTAT' USING WS-OTHER.",
                "    CALL 'SUBSTAT' USING WS-OTHER.",
                "    MOVE 'SUBPGM2' TO WS-PGM",
                "    CALL WS-PGM USING WS-OTHER.",
                "    CALL WS-OTHER.",
                "    GOBACK."));
        src.add("      *    CALL 'COMMENTED' must not count");
        DepGraph.ProgramScan s = DepGraph.scanCobol("DEMO01.cbl", src);
        assertEquals("DEMO01", s.id);
        assertEquals("Post daily records to the master and print a summary.", s.header);
        assertEquals(List.of("CVACT01Y", "CVTRA05Y"), List.copyOf(s.copybooks));
        assertEquals("INDD", s.files.get("IN-FILE").dd);
        assertEquals("MASTDD", s.files.get("MAST-FILE").dd, "UT-S- prefix is stripped");
        assertEquals(Set.of("INPUT"), s.files.get("IN-FILE").modes);
        assertEquals(Set.of("I-O"), s.files.get("MAST-FILE").modes);
        assertEquals(Set.of("EXTEND"), s.files.get("OUT-FILE").modes);
        assertTrue(s.files.get("NEVER-OPENED").modes.isEmpty());
        List<DepGraph.Call> calls = s.calls;
        assertEquals(4, calls.size(), "two static (same target twice), two dynamic");
        assertEquals("SUBSTAT", calls.get(0).target());
        assertEquals("static", calls.get(0).kind());
        DepGraph.Call dyn = calls.get(2);
        assertEquals("dynamic", dyn.kind());
        assertEquals("WS-PGM", dyn.via());
        assertEquals(Set.of("SUBPGM1", "SUBPGM2"), dyn.candidates(), "VALUE and MOVE literals become candidates");
        assertTrue(calls.get(3).candidates().isEmpty(), "a variable with no literal value has no candidates");
    }

    @Test
    void scansEmbeddedSqlTablesAndCics() {
        DepGraph.ProgramScan s = DepGraph.scanCobol("DB2PGM.cbl", cobol(
                "PROGRAM-ID. DB2PGM.",
                "DATA DIVISION.",
                "WORKING-STORAGE SECTION.",
                "    EXEC SQL INCLUDE SQLCA END-EXEC.",
                "    EXEC SQL INCLUDE DCLACCT END-EXEC.",
                "    EXEC SQL DECLARE BANK.ACCOUNT TABLE (ID CHAR(11)) END-EXEC.",
                "01 WS-FILE PIC X(8) VALUE 'ACCTDAT '.",
                "01 WS-NEXT PIC X(8).",
                "PROCEDURE DIVISION.",
                "    EXEC SQL DECLARE C1 CURSOR FOR",
                "      SELECT A.ID, B.NAME FROM BANK.ACCOUNT A, BANK.CUSTOMER B",
                "      JOIN BANK.BRANCH R ON R.ID = B.BR WHERE A.ID = :WS-ID",
                "    END-EXEC.",
                "    EXEC SQL SELECT X INTO :WS-X FROM BANK.RATE",
                "             WHERE Y = 1 END-EXEC.",
                "    EXEC SQL INSERT INTO BANK.HISTORY (A)",
                "             VALUES (:WS-A) END-EXEC.",
                "    EXEC SQL UPDATE BANK.ACCOUNT SET BAL = 0",
                "             WHERE ID = :WS-ID END-EXEC.",
                "    EXEC SQL DELETE FROM BANK.HISTORY WHERE A = 1",
                "    END-EXEC.",
                "    EXEC CICS READ DATASET(WS-FILE) INTO(WS-REC)",
                "              RIDFLD(WS-KEY) END-EXEC.",
                "    EXEC CICS WRITE FILE('USRSEC') FROM(WS-REC)",
                "    END-EXEC.",
                "    EXEC CICS LINK PROGRAM('CSUTLDTC') COMMAREA(WS-C)",
                "    END-EXEC.",
                "    MOVE 'COMEN01C' TO WS-NEXT",
                "    EXEC CICS XCTL PROGRAM(WS-NEXT) COMMAREA(WS-C)",
                "    END-EXEC."));
        assertTrue(s.sql);
        assertTrue(s.cics);
        assertEquals(List.of("DCLACCT"), List.copyOf(s.copybooks), "SQLCA is not a business copybook");
        assertEquals(Map.of(
                "BANK.ACCOUNT", Set.of("SELECT", "UPDATE"),
                "BANK.CUSTOMER", Set.of("SELECT"),
                "BANK.BRANCH", Set.of("SELECT"),
                "BANK.RATE", Set.of("SELECT"),
                "BANK.HISTORY", Set.of("INSERT", "DELETE")), s.tables, "DECLARE TABLE is a declaration, not a use");
        assertEquals(Set.of("READ"), s.cicsFiles.get("ACCTDAT"), "variable file name is resolved through its VALUE");
        assertEquals(Set.of("WRITE"), s.cicsFiles.get("USRSEC"));
        assertEquals("CSUTLDTC", s.calls.get(0).target());
        assertEquals("cics-link", s.calls.get(0).kind());
        assertEquals("cics-xctl", s.calls.get(1).kind());
        assertEquals(Set.of("COMEN01C"), s.calls.get(1).candidates());
    }

    @Test
    void parsesJclContinuationProcOverrideAndInstreamData() {
        List<DepGraph.Jcl.Stmt> st = DepGraph.Jcl.parse(List.of(
                "//NIGHTLY JOB 'NIGHTLY POSTING',CLASS=A,",
                "//   MSGCLASS=0",
                "//* comment line",
                "//STEP01  EXEC PGM=DEMO01,PARM='2026'     comment text",
                "//INDD    DD DISP=SHR,",
                "//           DSN=BANK.DAILY.INPUT",
                "//MASTDD  DD DISP=OLD,DSN=BANK.MASTER.KSDS",
                "//OUTDD   DD DISP=(NEW,CATLG,DELETE),DSN=BANK.REPORT(+1)",
                "//SYSOUT  DD SYSOUT=*",
                "//SYSIN   DD *",
                "  DATA LINE",
                "/*"));
        assertEquals(List.of("JOB", "EXEC", "DD", "DD", "DD", "DD", "DD"), st.stream().map(s -> s.op).toList());
        assertEquals("NIGHTLY POSTING", DepGraph.Jcl.firstQuoted(st.get(0).operands));
        assertEquals("DEMO01", DepGraph.Jcl.keywords(st.get(1).operands).get("PGM"));
        DepGraph.Jcl.Dd in = DepGraph.Jcl.dd(st.get(2));
        assertEquals("BANK.DAILY.INPUT", in.dsn(), "continued operands are joined");
        assertEquals("SHR", in.disp());
        DepGraph.Jcl.Dd out = DepGraph.Jcl.dd(st.get(4));
        assertEquals("BANK.REPORT", out.dsn());
        assertEquals("+1", out.gen());
        assertEquals("NEW", out.disp());
        assertNull(DepGraph.Jcl.dd(st.get(5)).dsn());
        assertEquals("  DATA LINE\n", st.get(6).instream);
    }

    @Test
    void buildsJobToDatasetPathBindsSubprogramFilesAndAnalyses(@TempDir Path tmp) throws Exception {
        Path cbl = Files.createDirectories(tmp.resolve("cbl"));
        Path jcl = Files.createDirectories(tmp.resolve("jcl"));
        Path proc = Files.createDirectories(tmp.resolve("proc"));
        Path cpy = Files.createDirectories(tmp.resolve("cpy"));
        Files.writeString(cpy.resolve("ACCTREC.cpy"), c("05 ACCT-ID PIC 9(11).") + "\n");
        Files.write(cbl.resolve("MAINPGM.cbl"), cobol(
                "PROGRAM-ID. MAINPGM.",
                "FILE-CONTROL.",
                "    SELECT IN-FILE ASSIGN TO INDD.",
                "    SELECT LOST-FILE ASSIGN TO LOSTDD.",
                "DATA DIVISION.",
                "WORKING-STORAGE SECTION.",
                "COPY ACCTREC.",
                "PROCEDURE DIVISION.",
                "    OPEN INPUT IN-FILE LOST-FILE",
                "    CALL 'SUBPGM'",
                "    CALL 'CEE3ABD'",
                "    GOBACK."));
        Files.write(cbl.resolve("SUBPGM.cbl"), cobol(
                "PROGRAM-ID. SUBPGM.",
                "FILE-CONTROL.",
                "    SELECT MAST-FILE ASSIGN TO MASTDD.",
                "DATA DIVISION.",
                "WORKING-STORAGE SECTION.",
                "COPY ACCTREC.",
                "COPY MISSING1.",
                "PROCEDURE DIVISION.",
                "    OPEN I-O MAST-FILE",
                "    GOBACK."));
        Files.write(cbl.resolve("LONEPGM.cbl"), cobol("PROGRAM-ID. LONEPGM.", "PROCEDURE DIVISION.", "    GOBACK."));
        Files.write(proc.resolve("SORTPRC.prc"), List.of(
                "//SORTPRC PROC",
                "//PSORT   EXEC PGM=SORT",
                "//SORTIN  DD DISP=SHR,DSN=BANK.DAILY.RAW",
                "//SORTOUT DD DISP=SHR,DSN=BANK.DAILY.DEFAULT"));
        Files.write(jcl.resolve("NIGHTLY.jcl"), List.of(
                "//NIGHTLY JOB 'NIGHTLY POSTING',CLASS=A",
                "//PREP    EXEC SORTPRC",
                "//PSORT.SORTOUT DD DISP=(NEW,CATLG),DSN=BANK.DAILY.INPUT",
                "//POST    EXEC PGM=MAINPGM",
                "//INDD    DD DISP=SHR,DSN=BANK.DAILY.INPUT",
                "//MASTDD  DD DISP=OLD,DSN=BANK.MASTER.KSDS"));
        Catalog cat = Catalog.parse(List.of("# 주석", "PROGRAM\tMAINPGM\t야간 반영\t일일 입력을 마스터에 반영한다.", "JOB\tNIGHTLY\t야간 배치\t"));
        DepGraph g = DepGraph.build(List.of(cbl), List.of(jcl, proc), List.of(cpy), cat);

        Set<String> e = g.edges().stream().map(x -> x.from() + " " + x.type() + " " + x.to()).collect(Collectors.toSet());
        assertTrue(e.contains("job:NIGHTLY CONTAINS step:NIGHTLY.PREP.PSORT"), "PROC step is expanded");
        assertTrue(e.contains("step:NIGHTLY.PREP.PSORT EXECUTES pgm:SORT"));
        assertTrue(e.contains("step:NIGHTLY.PREP.PSORT USES ds:BANK.DAILY.INPUT"), "PSORT.SORTOUT override replaces the PROC DD");
        assertFalse(e.contains("step:NIGHTLY.PREP.PSORT USES ds:BANK.DAILY.DEFAULT"));
        assertTrue(e.contains("step:NIGHTLY.POST EXECUTES pgm:MAINPGM"));
        assertTrue(e.contains("pgm:MAINPGM READS ds:BANK.DAILY.INPUT"), "program file joined to the DSN through the step DD");
        assertTrue(e.contains("pgm:SUBPGM UPDATES ds:BANK.MASTER.KSDS"), "called subprogram files bind through the caller's step");
        assertTrue(e.contains("pgm:MAINPGM READS file:LOSTDD"), "a DD the JCL does not define stays a DD-name node");
        assertTrue(e.contains("pgm:MAINPGM CALLS pgm:SUBPGM"));
        assertTrue(e.contains("pgm:MAINPGM INCLUDES cpy:ACCTREC"));
        assertEquals(DepGraph.Kind.UTILITY, g.node("pgm:SORT").kind);
        assertEquals(Boolean.TRUE, g.node("pgm:CEE3ABD").props.get("missing"));
        assertNull(g.node("pgm:SUBPGM").props.get("missing"), "a callee read after its caller still has its source");
        assertEquals("야간 반영", g.node("pgm:MAINPGM").title);
        assertEquals("야간 배치", g.node("job:NIGHTLY").title);
        assertEquals("NIGHTLY POSTING", g.node("job:NIGHTLY").props.get("description"));
        assertEquals(Boolean.TRUE, g.node("cpy:ACCTREC").props.get("found"));
        assertEquals(Boolean.FALSE, g.node("cpy:MISSING1").props.get("found"));

        Map<String, Object> a = g.analysis();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> waves = (List<Map<String, Object>>) a.get("waves");
        Map<String, Integer> wave = waves.stream().collect(Collectors.toMap(w -> (String) w.get("program"), w -> (Integer) w.get("wave")));
        assertEquals(Map.of("SUBPGM", 1, "LONEPGM", 1, "MAINPGM", 2), wave, "leaf first, caller after its callee");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> groups = (List<Map<String, Object>>) a.get("groups");
        assertEquals(List.of("MAINPGM", "SUBPGM"), groups.get(0).get("programs"), "CALL and a shared copybook make one group");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> unresolved = (List<Map<String, Object>>) a.get("unresolvedCalls");
        assertEquals("CEE3ABD", unresolved.get(0).get("target"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> unbound = (List<Map<String, Object>>) a.get("unboundFiles");
        assertEquals(List.of("LOSTDD"), unbound.stream().map(u -> u.get("dd")).toList());

        // Neo4j 내보내기: 종류별 라벨, 관계 종류, CSV 머리글
        String cy = g.cypher();
        assertTrue(cy.contains("CREATE CONSTRAINT paritas_node_id IF NOT EXISTS FOR (n:Node) REQUIRE n.id IS UNIQUE;"));
        assertTrue(cy.contains("MERGE (n:Node {id: r.id}) SET n += r, n:Program;"));
        assertTrue(cy.contains("MERGE (a)-[e:CALLS {key: r.key}]->(b) SET e += r.p;"));
        assertTrue(cy.contains("title: '야간 반영'"));
        assertTrue(g.nodesCsv().startsWith("id,kind,label,name,title,summary,"));
        assertEquals(g.nodes().size() + 1, g.nodesCsv().split("\n").length);
        assertEquals(g.edges().size() + 1, g.edgesCsv().split("\n").length);
        assertTrue(DepGraph.loadCsvCypher().contains("LOAD CSV WITH HEADERS FROM 'file:///relationships.csv' AS r"));
    }

    @Test
    void cypherStringsAreEscaped() {
        assertEquals("'it\\'s \\\\ ok\\n'", DepGraph.cypherValue("it's \\ ok\n"));
        assertEquals("\"a,b\"", DepGraph.csv("a,b"));
        assertEquals("\"say \"\"hi\"\"\"", DepGraph.csv("say \"hi\""));
    }

    // ---------------------------------------------------------------- 실제 CardDemo 소스

    static DepGraph cardDemo() throws Exception {
        Path db2 = CD.resolve("app-transaction-type-db2");
        return DepGraph.build(List.of(CD.resolve("cbl"), db2.resolve("cbl")),
                List.of(CD.resolve("jcl"), CD.resolve("proc"), db2.resolve("jcl")),
                List.of(CD.resolve("cpy"), CD.resolve("cpy-bms"), db2.resolve("cpy"), db2.resolve("dcl")),
                Catalog.load(Path.of("console/catalog.ko.tsv")));
    }

    @Test
    void cardDemoJobsRunEndToEndToTheirData() throws Exception {
        DepGraph g = cardDemo();
        Set<String> e = g.edges().stream().map(x -> x.from() + " " + x.type() + " " + x.to()).collect(Collectors.toSet());
        // INTCALC: Job → 단계 → CBACT04C → VSAM 파일·새 GDG 세대
        assertTrue(e.contains("job:INTCALC CONTAINS step:INTCALC.STEP15"));
        assertTrue(e.contains("step:INTCALC.STEP15 EXECUTES pgm:CBACT04C"));
        assertTrue(e.contains("pgm:CBACT04C UPDATES ds:AWS.M2.CARDDEMO.ACCTDATA.VSAM.KSDS"));
        assertTrue(e.contains("pgm:CBACT04C WRITES ds:AWS.M2.CARDDEMO.SYSTRAN"));
        // CREASTMT: CBSTM03A 가 CALL 하는 CBSTM03B 의 파일도 같은 단계 DD 로 이어진다
        assertTrue(e.contains("pgm:CBSTM03A CALLS pgm:CBSTM03B"));
        assertTrue(e.contains("pgm:CBSTM03B READS ds:AWS.M2.CARDDEMO.TRXFL.VSAM.KSDS"));
        // DB2: MNTTRDB2 의 TSO 배치가 DSN RUN 으로 COBTUPDT 를 실행하고 COBTUPDT 가 테이블을 바꾼다
        assertTrue(e.contains("step:MNTTRDB2.STEP1 EXECUTES pgm:COBTUPDT"));
        assertTrue(e.contains("pgm:COBTUPDT WRITES tbl:CARDDEMO.TRANSACTION_TYPE"));
        assertTrue(e.contains("pgm:COBTUPDT UPDATES tbl:CARDDEMO.TRANSACTION_TYPE"));
        assertTrue(e.contains("pgm:COBTUPDT INCLUDES cpy:DCLTRTYP"));
        // 온라인: 사인온 화면이 메뉴로 XCTL, CICS 파일 이름은 VALUE 로 푼다
        assertTrue(e.contains("pgm:COSGN00C CALLS pgm:COMEN01C"));
        assertTrue(e.contains("pgm:COSGN00C READS file:USRSEC"));
        assertEquals("로그인(사인온) 화면", g.node("pgm:COSGN00C").title);
        // DEFCUST 는 STEP05 를 두 번 쓴다(삭제 → 정의). 합치지 않고 두 단계로 둔다
        assertTrue(e.contains("job:DEFCUST CONTAINS step:DEFCUST.STEP05"));
        assertTrue(e.contains("job:DEFCUST CONTAINS step:DEFCUST.STEP05#2"));
        assertEquals("STEP05", g.node("step:DEFCUST.STEP05#2").name);
        assertEquals(1, g.edges().stream().filter(x -> x.type().equals("CONTAINS") && x.to().equals("step:DEFCUST.STEP05")).count());
        // 모든 COBOL 소스(31 + DB2 3)가 지도에 있다
        assertEquals(34, g.sourcePrograms().size());
        assertEquals(34, g.nodes().stream().filter(x -> x.kind == DepGraph.Kind.PROGRAM && x.props.get("missing") == null).count(),
                "every source program is marked as having its source");
    }

    @Test
    void cardDemoConversionOrderIgnoresScreenNavigation() throws Exception {
        Map<String, Object> a = cardDemo().analysis();
        @SuppressWarnings("unchecked")
        Map<String, Integer> wave = ((List<Map<String, Object>>) a.get("waves")).stream()
                .collect(Collectors.toMap(w -> (String) w.get("program"), w -> (Integer) w.get("wave")));
        assertEquals(1, wave.get("CBSTM03B"));
        assertEquals(2, wave.get("CBSTM03A"), "the statement driver follows its subprogram");
        assertEquals(1, wave.get("COSGN00C"), "XCTL to menus is navigation, not a conversion dependency");
        assertEquals(2, wave.get("CORPT00C"), "CORPT00C CALLs CSUTLDTC");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> dyn = (List<Map<String, Object>>) a.get("dynamicCalls");
        assertTrue(dyn.stream().anyMatch(d -> "COMEN01C".equals(d.get("program")) && "CDEMO-TO-PROGRAM".equals(d.get("variable"))
                && ((List<?>) d.get("candidates")).contains("COSGN00C")), "menu returns to sign-on through a variable");
    }
}
