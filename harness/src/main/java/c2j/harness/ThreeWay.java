package c2j.harness;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 3자 비교: 운영(z/OS) 실행 뒤 스냅샷 · 원본 COBOL(GnuCOBOL) · 변환 Java. 검증 실행 폴더의 report.json 에 있는 산출물 목록
 * (파일·레코드 길이)을 따라 expected/ 의 운영 결과와 cobol/·java/ 를 맞춘다. 운영 결과를 받지 않은 산출물은 "운영 결과 없음".
 * <p>
 * 판정: 셋 다 같음 / 변환본만 다름(원본=운영) / 원본만 다름(변환본=운영, 하네스 환경 차이) / 운영만 다름(원본=변환본: 데이터·실행 조건이
 * 운영과 다름) / 셋 다 다름.
 * <p>
 * 사용법: ThreeWay &lt;실행 폴더&gt; &lt;운영 결과 폴더&gt; — 실행 폴더에 threeway.json 을 쓴다. 종료 코드: 모두 같으면 0, 아니면 3.
 */
public final class ThreeWay {
    /** 산출물 하나의 판정. */
    public record Row(String file, int recLen, boolean zosPresent, String verdict, String zosHash, int zosRecords,
                      Compare.Result zosVsCobol, Compare.Result zosVsJava) {
    }

    private static final Pattern ART = Pattern.compile("\\{\"file\":\"([^\"]+)\",\"recLen\":(\\d+)");

    private ThreeWay() {
    }

    public static void main(String[] args) throws IOException {
        Path run = Path.of(args[0]);
        Path zos = Path.of(args[1]);
        List<Row> rows = compute(run, zos);
        Files.writeString(run.resolve("threeway.json"), json(rows), StandardCharsets.UTF_8);
        for (Row r : rows) {
            System.out.printf("  %-14s %s%n", r.file(), r.verdict());
        }
        System.exit(rows.stream().allMatch(r -> !r.zosPresent() || r.verdict().equals("ALL_SAME")) ? 0 : 3);
    }

    public static List<Row> compute(Path run, Path zos) throws IOException {
        String report = Files.readString(run.resolve("report.json"), StandardCharsets.UTF_8);
        Matcher m = ART.matcher(report);
        List<Row> rows = new ArrayList<>();
        while (m.find()) {
            String file = m.group(1);
            int recLen = Integer.parseInt(m.group(2));
            Path z = zos.resolve(file);
            Path c = run.resolve("cobol").resolve(file);
            Path j = run.resolve("java").resolve(file);
            if (!Files.isRegularFile(z)) {
                rows.add(new Row(file, recLen, false, "NO_ZOS", null, 0, null, null));
                continue;
            }
            Compare.Result zc = Compare.compare(z, c, recLen);
            Compare.Result zj = Compare.compare(z, j, recLen);
            boolean cj = Compare.compare(c, j, recLen).same();
            String verdict;
            if (zc.same() && zj.same()) {
                verdict = "ALL_SAME";
            } else if (zc.same()) {
                verdict = "JAVA_DIFFERS";
            } else if (zj.same()) {
                verdict = "COBOL_DIFFERS";
            } else if (cj) {
                verdict = "ZOS_DIFFERS";
            } else {
                verdict = "ALL_DIFFER";
            }
            rows.add(new Row(file, recLen, true, verdict, zc.cobolHash(), zc.records(), zc, zj));
        }
        return rows;
    }

    static String json(List<Row> rows) {
        StringBuilder sb = new StringBuilder("{\"generatedAt\":\"").append(java.time.Instant.now()).append("\",\"allSame\":")
                .append(rows.stream().anyMatch(Row::zosPresent) && rows.stream().allMatch(r -> !r.zosPresent() || r.verdict().equals("ALL_SAME")))
                .append(",\"received\":").append(rows.stream().filter(Row::zosPresent).count())
                .append(",\"artifacts\":[");
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"file\":").append(q(r.file())).append(",\"recLen\":").append(r.recLen()).append(",\"zosPresent\":").append(r.zosPresent())
                    .append(",\"verdict\":").append(q(r.verdict()));
            if (r.zosPresent()) {
                sb.append(",\"zosSha256\":").append(q(r.zosHash())).append(",\"zosRecords\":").append(r.zosRecords())
                        .append(",\"cobolSame\":").append(r.zosVsCobol().same()).append(",\"javaSame\":").append(r.zosVsJava().same())
                        .append(",\"cobolDiffRecord\":").append(r.zosVsCobol().diffRecord())
                        .append(",\"javaDiffRecord\":").append(r.zosVsJava().diffRecord())
                        .append(",\"javaDiffOffset\":").append(r.zosVsJava().diffOffsetInRecord());
            }
            sb.append('}');
        }
        return sb.append("]}\n").toString();
    }

    private static String q(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
