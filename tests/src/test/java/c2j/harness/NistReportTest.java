package c2j.harness;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** NIST 회귀 집계: 원본 제외·변환 거부·결과 다름·같음 판정과 모듈별 수, 거부 사유 묶음, NIST 자체 판정 읽기. */
class NistReportTest {
    @TempDir
    Path root;

    static final String FOOTER = """
                                                        093 OF 093  TESTS WERE EXECUTED SUCCESSFULLY
                                                        NO  TEST(S) FAILED
            """;

    void file(String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text, StandardCharsets.ISO_8859_1);
    }

    /** 원본·변환본 실행 결과를 둔다. java 가 null 이면 변환본은 status 만. */
    void ran(String mod, String prog, String cobolPrt, String javaPrt, String javaRc) throws Exception {
        file("cobol/" + mod + "/" + prog + "/compile.rc", "0\n");
        file("cobol/" + mod + "/" + prog + "/run/" + prog + ".rc", "0\n");
        file("cobol/" + mod + "/" + prog + "/run/" + prog + ".prt", cobolPrt);
        file("java/" + mod + "/" + prog + "/status.txt", "RAN\n");
        file("java/" + mod + "/" + prog + "/run/" + prog + ".rc", javaRc + "\n");
        file("java/" + mod + "/" + prog + "/run/" + prog + ".prt", javaPrt);
    }

    @Test
    @SuppressWarnings("unchecked")
    void judgesProgramsAndCountsModules() throws Exception {
        file("src/programs.tsv", "program\tmodule\trole\tparent\tdata\n"
                + "NC901A\tNC\tMAIN\tNC901A\t-\n"
                + "NC902A\tNC\tMAIN\tNC902A\t-\n"
                + "NC903A\tNC\tMAIN\tNC903A\t-\n"
                + "NC904A\tNC\tMAIN\tNC904A\t-\n"
                + "IC901A\tIC\tMAIN\tIC901A\t-\n"
                + "IC902A\tIC\tSUB\tIC901A\t-\n");
        ran("NC", "NC901A", "HEAD\n" + FOOTER, "HEAD\n" + FOOTER, "0");
        ran("NC", "NC902A", "HEAD\nLINE A\n" + FOOTER, "HEAD\nLINE B\n" + FOOTER, "0");
        file("cobol/NC/NC903A/compile.rc", "0\n");
        file("java/NC/NC903A/status.txt", "REJECTED\n");
        file("java/NC/NC903A/convert.txt", "NC903A.cbl:120 [WRITE] WRITE ADVANCING is not supported\n");
        file("cobol/NC/NC904A/compile.rc", "1\n");
        file("cobol/NC/NC904A/compile.txt", "/proj/out/nist/src/NC/NC904A.cbl:37: error: invalid system-name 'XXXXX051'\n");
        file("java/NC/NC904A/status.txt", "REJECTED\n");
        // 피호출 프로그램이 거부되면 실행 단위도 거부: 원본은 성공, 변환본은 CALL 실패로 끝났어도 "결과 다름"으로 세지 않는다
        ran("IC", "IC901A", "OK\n", "", "1");
        file("cobol/IC/IC902A/compile.rc", "0\n");
        file("java/IC/IC902A/status.txt", "REJECTED\n");
        file("java/IC/IC902A/convert.txt", "IC902A.cbl:40 [CANCEL] CANCEL is not supported yet\n");

        Map<String, Object> d = NistReport.compute(root, "abc", "c0ffee");
        Map<String, Map<String, Object>> by = new java.util.HashMap<>();
        for (Object o : (List<Object>) d.get("programs")) {
            Map<String, Object> p = (Map<String, Object>) o;
            by.put((String) p.get("program"), p);
        }
        assertEquals("SAME", by.get("NC901A").get("verdict"));
        assertEquals(Map.of("passed", 93, "tests", 93, "failed", 0), by.get("NC901A").get("javaNist"));
        assertEquals("MISMATCH", by.get("NC902A").get("verdict"));
        assertEquals("NC902A: 인쇄 결과 2번째 줄부터 다름", by.get("NC902A").get("reason"));
        assertEquals("REJECTED", by.get("NC903A").get("verdict"));
        assertEquals("WRITE ADVANCING is not supported", by.get("NC903A").get("category"));
        assertEquals("EXCLUDED", by.get("NC904A").get("verdict"), "원본이 컴파일하지 못하면 변환본과 상관없이 제외");
        assertEquals("REJECTED", by.get("IC901A").get("verdict"));
        assertEquals("피호출 프로그램 IC902A이(가) 변환 거부됨", by.get("IC901A").get("reason"));
        assertEquals("REJECTED", by.get("IC902A").get("verdict"));

        List<Map<String, Object>> mods = (List<Map<String, Object>>) d.get("modules");
        assertEquals(List.of("NC", "IC"), mods.stream().map(m -> m.get("module")).toList(), "NIST 모듈 순서");
        Map<String, Object> nc = mods.get(0);
        assertEquals(4, nc.get("programs"));
        assertEquals(1, nc.get("excluded"));
        assertEquals(1, nc.get("rejected"));
        assertEquals(1, nc.get("mismatch"));
        assertEquals(1, nc.get("same"));
        assertEquals(33.3, nc.get("samePct"), "분모는 원본 제외를 뺀 3개");
        Map<String, Object> total = (Map<String, Object>) d.get("total");
        assertEquals(6, total.get("programs"));
        assertEquals(3, total.get("rejected"));
        List<Map<String, Object>> reasons = (List<Map<String, Object>>) d.get("rejectReasons");
        assertEquals(List.of("WRITE ADVANCING is not supported", "CANCEL is not supported yet"),
                reasons.stream().map(r -> r.get("category")).toList(), "실행 단위로 따라온 거부는 사유에 다시 세지 않는다");
    }

    @Test
    void categoryGroupsSimilarDiagnostics() {
        assertEquals("numeric literal has N digits; ARITH=COMPAT allows N",
                NistReport.category("NC105A.cbl:301 [ARITH] numeric literal has 19 digits; ARITH=COMPAT allows 18"));
        assertEquals("PROGRAM COLLATING SEQUENCE <이름> (only EBCDIC alphabets are supported)",
                NistReport.category("NC218A.cbl:40 [COLLATE] PROGRAM COLLATING SEQUENCE THE-WILD-ONE (only EBCDIC alphabets are supported)"));
    }
}
