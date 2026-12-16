package c2j.conv;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 운영 데이터 수집 JCL: 원 Job 의 DD 를 역할(입력·출력·갱신)대로 실행 전·뒤 스냅샷으로 뜬다. */
class ZosCaptureTest {
    static final Path CD = Path.of("vendor/carddemo/app");

    @TempDir
    Path tmp;

    CobolProgramModel model() throws Exception {
        Lexer lx = new Lexer(List.of(CD.resolve("cpy")));
        lx.lexFile(CD.resolve("cbl/CBTRN02C.cbl"));
        return Parser.parse(lx, "CBTRN02C.cbl", CompileOptions.DEFAULT);
    }

    List<String> jcl() throws Exception {
        return Files.readAllLines(CD.resolve("jcl/POSTTRAN.jcl"), StandardCharsets.ISO_8859_1);
    }

    @Test
    void rolesFollowOpenModesAndGdgIsReadBackAsCurrentGeneration() throws Exception {
        ZosCapture.Plan p = ZosCapture.plan(jcl(), model(), null, "C2JCAPT");
        assertEquals("POSTTRAN", p.job());
        assertEquals("STEP15", p.step());
        Map<String, String> roles = new java.util.LinkedHashMap<>();
        p.dds().forEach(d -> roles.put(d.dd(), d.role()));
        assertEquals(Map.of("DALYTRAN", "INPUT", "TRANFILE", "OUTPUT", "XREFFILE", "INPUT", "DALYREJS", "OUTPUT",
                "ACCTFILE", "IO", "TCATBALF", "IO"), roles);
        // 실행 전: 입력·갱신만. 실행 뒤: 출력·갱신만, (+1) 로 만든 세대는 (0) 으로
        assertTrue(p.preJcl().contains("DSN=AWS.M2.CARDDEMO.DALYTRAN.PS"));
        assertFalse(p.preJcl().contains("TRANSACT"), "an output-only file has no before snapshot");
        assertFalse(p.postJcl().contains("DALYTRAN"), "an input-only file has no after snapshot");
        assertTrue(p.postJcl().contains("DSN=AWS.M2.CARDDEMO.DALYREJS(0)"), p.postJcl());
        assertTrue(p.preJcl().contains("REPRO INFILE(I4) OUTFILE(O4)"));
        assertTrue(p.preJcl().contains("LRECL=350"));
        assertEquals(List.of(), p.problems());
    }

    @Test
    void jclStaysInsideColumnsAndNamingRules() throws Exception {
        ZosCapture.Plan p = ZosCapture.plan(jcl(), model(), "STEP15", "PRD.PARITAS");
        for (String jcl : List.of(p.preJcl(), p.postJcl())) {
            for (String line : jcl.split("\n")) {
                assertTrue(line.length() <= 71, "column 72 is the continuation column: " + line);
                assertTrue(line.startsWith("//") || line.startsWith("/*") || line.startsWith("  REPRO"), line);
                assertTrue(line.chars().allMatch(c -> c >= 0x20 && c < 0x7f), "EBCDIC-safe text only: " + line);
            }
            assertTrue(jcl.startsWith("//POSTTRA"), jcl);
        }
        for (ZosCapture.Dd d : p.dds()) {
            assertTrue(d.preDsn().length() <= 44);
            for (String q : d.preDsn().split("\\.")) {
                assertTrue(q.length() <= 8, d.preDsn());
            }
        }
        // 44자를 넘으면 JOB 을 빼고, 그래도 넘거나 8자를 넘는 단위는 거절
        assertEquals("PRD.PARITAS.LONGHLQ1.STEP15.DALYTRAN.PRE", ZosCapture.snapshot("PRD.PARITAS.LONGHLQ1", "POSTTRAN", "STEP15", "DALYTRAN", "PRE"));
        assertThrows(IllegalArgumentException.class, () -> ZosCapture.snapshot("VERYLONGQUALIFIER", "J", "S", "DD", "PRE"));
        assertThrows(IllegalArgumentException.class, () -> ZosCapture.plan(List.of("//J JOB", "//S1 EXEC PGM=OTHER"), model(), null, "X"));
        assertEquals(List.of("STEP15"), ZosCapture.steps(jcl(), "CBTRN02C"));
    }

    @Test
    void commandWritesTheCaptureFolder() throws Exception {
        Path out = tmp.resolve("cap");
        assertEquals(0, Main.captureJcl(CD.resolve("cbl/CBTRN02C.cbl"), List.of(CD.resolve("cpy")), CD.resolve("jcl/POSTTRAN.jcl"),
                null, "C2JCAPT", "IBM037", out, CompileOptions.DEFAULT));
        for (String f : List.of("pre.jcl", "post.jcl", "ftp.txt", "capture.json", "capture.tsv", "layout/TCATBALF.layout.tsv")) {
            assertTrue(Files.isRegularFile(out.resolve(f)), f);
        }
        String tsv = Files.readString(out.resolve("capture.tsv"));
        assertTrue(tsv.contains("ACCTFILE\tINDEXED\tIO\t300\tpre/ACCTFILE.ebc\tpost/ACCTFILE.ebc"), tsv);
        assertTrue(tsv.contains("DALYREJS\tSEQUENTIAL\tOUTPUT\t430\t-\tpost/DALYREJS.ebc"), tsv);
        assertTrue(Files.readString(out.resolve("ftp.txt")).startsWith("binary\n"));
        assertTrue(Files.readString(out.resolve("capture.json")).contains("\"jclMember\":\"POSTTRAN.jcl\""));
    }
}
