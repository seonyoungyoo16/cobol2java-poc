package c2j.harness;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 원본(GnuCOBOL)과 변환본(Java) 산출물을 바이트 단위로 비교해 Markdown 리포트를 쓴다.
 * 사용법: Compare &lt;데이터셋 이름&gt; &lt;cobol 폴더&gt; &lt;java 폴더&gt; &lt;report.md&gt; 파일:레코드길이(0=줄 단위) ...
 * 종료 코드: 모두 같으면 0, 다른 곳이 모두 의도한 차이 규칙(IntendedDiff)으로 설명되면 4, 그 밖에 하나라도 다르면 3.
 * (2 는 스크립트들이 입력 오류로 쓴다.)
 * 컴파일 옵션은 report.md 옆 options.txt(verify.sh 가 쓴다)에서 읽는다. 바이트 비교 결과(allSame·same)는 규칙과 상관없이 그대로 남긴다.
 */
public final class Compare {

    /** 실행 판정: 모두 같음 · 다른 곳이 모두 의도한 차이 · 설명되지 않는 차이 있음. */
    public enum Verdict { SAME, INTENDED, DIFF }

    public static Verdict verdict(List<Result> results, Map<String, IntendedDiff.Explanation> intended) {
        if (results.stream().allMatch(Result::same)) {
            return Verdict.SAME;
        }
        return results.stream().allMatch(r -> r.same() || intended.containsKey(r.file())) ? Verdict.INTENDED : Verdict.DIFF;
    }

    public record Result(String file, int recLen, long cobolBytes, long javaBytes, int records, int javaRecords, String cobolHash,
                  String javaHash, boolean same, String detail, long diffOffset, int diffRecord, int diffOffsetInRecord,
                  RecordDiff.Summary summary) {
        Result withSummary(RecordDiff.Summary s) {
            return new Result(file, recLen, cobolBytes, javaBytes, records, javaRecords, cobolHash, javaHash, same, detail, diffOffset,
                    diffRecord, diffOffsetInRecord, s);
        }
    }

    /** 실행 폴더의 layout/<DD>.layout.tsv (verify.sh 가 변환기 layout 명령으로 만든다). 없으면 null. */
    public static List<FieldDiff.Field> layoutFor(Path layoutDir, String file) throws IOException {
        if (layoutDir == null) {
            return null;
        }
        int dot = file.lastIndexOf('.');
        Path f = layoutDir.resolve((dot > 0 ? file.substring(0, dot) : file) + ".layout.tsv");
        return Files.isRegularFile(f) ? FieldDiff.parse(Files.readString(f, StandardCharsets.UTF_8)) : null;
    }

    public static void main(String[] args) throws IOException {
        String name = args[0];
        Path cobolDir = Path.of(args[1]);
        Path javaDir = Path.of(args[2]);
        Path report = Path.of(args[3]);
        Path optionsTxt = report.resolveSibling("options.txt");
        String options = Files.isRegularFile(optionsTxt) ? IntendedDiff.optionsOf(Files.readString(optionsTxt, StandardCharsets.UTF_8)) : "";
        List<Result> results = new ArrayList<>();
        Map<String, IntendedDiff.Explanation> intended = new LinkedHashMap<>();
        for (int i = 4; i < args.length; i++) {
            String[] spec = args[i].split(":");
            Result r = compare(cobolDir.resolve(spec[0]), javaDir.resolve(spec[0]), Integer.parseInt(spec[1]));
            if (!r.same() && !spec[0].equals("rc.txt")) {
                byte[] x = Files.exists(cobolDir.resolve(spec[0])) ? Files.readAllBytes(cobolDir.resolve(spec[0])) : new byte[0];
                byte[] y = Files.exists(javaDir.resolve(spec[0])) ? Files.readAllBytes(javaDir.resolve(spec[0])) : new byte[0];
                r = r.withSummary(RecordDiff.summarize(spec[0], x, y, r.recLen(), layoutFor(report.resolveSibling("layout"), spec[0]),
                        RecordDiff.Allow.NONE));
                if (Files.exists(cobolDir.resolve(spec[0])) && Files.exists(javaDir.resolve(spec[0]))) {
                    IntendedDiff.Explanation e = IntendedDiff.explain(options, spec[0], x, y);
                    if (e != null) {
                        intended.put(spec[0], e);
                    }
                }
            }
            results.add(r);
        }
        boolean allSame = results.stream().allMatch(Result::same);
        Verdict verdict = verdict(results, intended);
        StringBuilder sb = new StringBuilder();
        sb.append("# 동등성 검증 리포트 — ").append(name).append("\n\n");
        sb.append("- 결과: **").append(verdict == Verdict.SAME ? "일치" : verdict == Verdict.INTENDED ? "의도한 차이" : "불일치").append("** (산출물 ")
                .append(results.stream().filter(Result::same).count()).append("/").append(results.size()).append(" 일치)\n");
        if (!options.isEmpty()) {
            sb.append("- 컴파일 옵션: `").append(options).append("`\n");
        }
        sb.append("- 원본: GnuCOBOL 3.1.2 (`-fsign=EBCDIC`), 변환본: c2j 생성 Java + c2j 런타임\n\n");
        sb.append("| 산출물 | 원본 바이트 | 변환본 바이트 | 레코드 | 원본 SHA-256 | 변환본 SHA-256 | 결과 |\n");
        sb.append("|---|---:|---:|---:|---|---|---|\n");
        for (Result r : results) {
            sb.append("| ").append(r.file()).append(" | ").append(r.cobolBytes()).append(" | ").append(r.javaBytes())
                    .append(" | ").append(r.records()).append(" | `").append(r.cobolHash(), 0, 12).append("…` | `")
                    .append(r.javaHash(), 0, 12).append("…` | ").append(r.same() ? "일치" : intended.containsKey(r.file()) ? "의도한 차이" : "불일치").append(" |\n");
        }
        for (Result r : results) {
            if (!r.same()) {
                sb.append("\n## ").append(r.file()).append(" 첫 차이\n\n```\n").append(r.detail()).append("\n```\n");
                IntendedDiff.Explanation e = intended.get(r.file());
                if (e != null) {
                    sb.append("\n의도한 차이: 다른 ").append(e.lines()).append("줄이 모두 규칙 ").append(e.rule()).append(" ").append(e.title())
                            .append("(").append(e.doc()).append(")으로 설명된다.\n");
                }
                RecordDiff.Summary m = r.summary();
                if (m != null) {
                    sb.append("\n레코드 분류: 완전 일치 ").append(m.same()).append(" · 부분 일치 ").append(m.partial()).append(" · 원본에만 ")
                            .append(m.cobolOnly()).append(" · 변환본에만 ").append(m.javaOnly()).append("\n\n| 필드 | 다른 레코드 | 처음 | 원본 | 변환본 |\n|---|---:|---:|---|---|\n");
                    for (RecordDiff.FieldStat f : m.fields().subList(0, Math.min(20, m.fields().size()))) {
                        sb.append("| ").append(f.field()).append(" | ").append(f.count()).append(" | ").append(f.firstRecord()).append(" | `")
                                .append(f.first().cobol()).append("` | `").append(f.first().java()).append("` |\n");
                    }
                }
            }
        }
        Files.writeString(report, sb.toString(), StandardCharsets.UTF_8);
        Files.writeString(report.resolveSibling("report.json"), json(name, allSame, results, intended, options), StandardCharsets.UTF_8);
        for (Result r : results) {
            IntendedDiff.Explanation e = intended.get(r.file());
            System.out.printf("  %-14s %s  (%d records)%n", r.file(), r.same() ? "SAME" : e != null ? "INTENDED" : "DIFF", r.records());
            if (e != null) {
                System.out.println("    " + e.rule() + " " + e.title() + ": " + e.lines() + " lines explained");
            }
            if (!r.same()) {
                System.out.println(r.detail().indent(4));
            }
        }
        System.exit(verdict == Verdict.SAME ? 0 : verdict == Verdict.INTENDED ? 4 : 3);
    }

    public static Result compare(Path a, Path b, int recLen) throws IOException {
        byte[] x = Files.exists(a) ? Files.readAllBytes(a) : new byte[0];
        byte[] y = Files.exists(b) ? Files.readAllBytes(b) : new byte[0];
        // 양쪽 모두 파일을 만들지 않았으면(예: OPEN 하는 서브프로그램이 한 번도 불리지 않음) 같은 결과다
        boolean neither = !Files.exists(a) && !Files.exists(b);
        boolean same = neither || Files.exists(a) && Files.exists(b) && java.util.Arrays.equals(x, y);
        int records = recLen > 0 ? x.length / recLen : count(x, (byte) '\n');
        String detail = neither ? "not created on either side" : "";
        long diffOffset = -1;
        int diffRecord = -1;
        int diffInRecord = -1;
        if (!same) {
            if (!Files.exists(a) || !Files.exists(b)) {
                detail = "missing file: " + (!Files.exists(a) ? a : b);
            } else {
                int n = Math.min(x.length, y.length);
                int i = 0;
                while (i < n && x[i] == y[i]) {
                    i++;
                }
                int rec;
                int recStart;
                if (recLen > 0) {
                    rec = i / recLen;
                    recStart = rec * recLen;
                } else {
                    rec = count(java.util.Arrays.copyOf(x, i), (byte) '\n');
                    recStart = lastIndexOf(x, (byte) '\n', i - 1) + 1;
                }
                diffOffset = i;
                diffRecord = rec + 1;
                diffInRecord = i - recStart;
                detail = "record " + (rec + 1) + ", byte offset in record " + (i - recStart) + " (file offset " + i + ")\n"
                        + "cobol: " + show(x, recStart, recLen > 0 ? recLen : lineLen(x, recStart)) + "\n"
                        + "java : " + show(y, recStart, recLen > 0 ? recLen : lineLen(y, recStart));
            }
        }
        int javaRecords = recLen > 0 ? y.length / recLen : count(y, (byte) '\n');
        return new Result(a.getFileName().toString(), recLen, x.length, y.length, records, javaRecords, sha(x), sha(y), same,
                detail, diffOffset, diffRecord, diffInRecord, null);
    }

    /** 콘솔 화면이 읽는 기계용 리포트. */
    public static String json(String name, boolean allSame, List<Result> results) {
        return json(name, allSame, results, Map.of(), "");
    }

    /** verdict: SAME·INTENDED·DIFF. allSame·same 는 바이트 비교 그대로, intended 는 규칙으로 설명된 산출물에만 붙는다. */
    public static String json(String name, boolean allSame, List<Result> results, Map<String, IntendedDiff.Explanation> intended,
                              String options) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"name\":").append(q(name)).append(",\"generatedAt\":").append(q(java.time.Instant.now().toString()))
                .append(",\"allSame\":").append(allSame).append(",\"verdict\":").append(q(verdict(results, intended).name()));
        if (options != null && !options.isEmpty()) {
            sb.append(",\"options\":").append(q(options));
        }
        sb.append(",\"artifacts\":[");
        for (int k = 0; k < results.size(); k++) {
            Result r = results.get(k);
            sb.append(k == 0 ? "" : ",").append("{\"file\":").append(q(r.file())).append(",\"recLen\":").append(r.recLen())
                    .append(",\"cobolBytes\":").append(r.cobolBytes()).append(",\"javaBytes\":").append(r.javaBytes())
                    .append(",\"records\":").append(r.records()).append(",\"javaRecords\":").append(r.javaRecords())
                    .append(",\"cobolSha256\":").append(q(r.cobolHash())).append(",\"javaSha256\":").append(q(r.javaHash()))
                    .append(",\"same\":").append(r.same()).append(",\"diffRecord\":").append(r.diffRecord())
                    .append(",\"diffOffsetInRecord\":").append(r.diffOffsetInRecord()).append(",\"diffFileOffset\":")
                    .append(r.diffOffset()).append(",\"detail\":").append(q(r.detail()));
            IntendedDiff.Explanation e = intended.get(r.file());
            if (e != null && !r.same()) {
                sb.append(",\"intended\":{\"rule\":").append(q(e.rule())).append(",\"title\":").append(q(e.title()))
                        .append(",\"doc\":").append(q(e.doc())).append(",\"lines\":").append(e.lines()).append(",\"firstLine\":")
                        .append(e.firstLine()).append(",\"cobol\":").append(q(clip(e.cobol()))).append(",\"java\":").append(q(clip(e.java())))
                        .append('}');
            }
            RecordDiff.Summary m = r.summary();
            if (m != null) {
                sb.append(",\"classes\":{\"same\":").append(m.same()).append(",\"partial\":").append(m.partial()).append(",\"allowed\":")
                        .append(m.allowed()).append(",\"cobolOnly\":").append(m.cobolOnly()).append(",\"javaOnly\":").append(m.javaOnly())
                        .append("},\"fields\":[");
                List<RecordDiff.FieldStat> fs = m.fields().subList(0, Math.min(20, m.fields().size()));
                for (int i = 0; i < fs.size(); i++) {
                    RecordDiff.FieldStat f = fs.get(i);
                    sb.append(i == 0 ? "" : ",").append("{\"field\":").append(q(f.field())).append(",\"count\":").append(f.count())
                            .append(",\"firstRecord\":").append(f.firstRecord()).append(",\"cobol\":").append(q(f.first().cobol()))
                            .append(",\"java\":").append(q(f.first().java())).append('}');
                }
                sb.append(']');
            }
            sb.append('}');
        }
        return sb.append("]}\n").toString();
    }

    private static String clip(String s) {
        return s.length() > 200 ? s.substring(0, 200) + "…" : s;
    }

    static String q(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }

    private static int count(byte[] b, byte c) {
        int n = 0;
        for (byte v : b) {
            if (v == c) {
                n++;
            }
        }
        return n;
    }

    private static int lastIndexOf(byte[] b, byte c, int from) {
        for (int i = from; i >= 0; i--) {
            if (b[i] == c) {
                return i;
            }
        }
        return -1;
    }

    private static int lineLen(byte[] b, int start) {
        int i = start;
        while (i < b.length && b[i] != '\n') {
            i++;
        }
        return i - start;
    }

    private static String show(byte[] b, int start, int len) {
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < Math.min(b.length, start + len); i++) {
            int c = b[i] & 0xFF;
            sb.append(c >= 32 && c < 127 ? String.valueOf((char) c) : String.format("\\x%02X", c));
        }
        return sb.toString();
    }

    private static String sha(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
