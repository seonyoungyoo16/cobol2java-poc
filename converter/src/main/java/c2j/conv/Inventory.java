package c2j.conv;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 여러 프로그램을 파싱·변환 시도해 인벤토리 리포트(Markdown)를 만든다. */
public final class Inventory {
    /** 진단 기능 이름: 메인프레임 전용 메모리·제어 블록 접근. 변환기 보강으로 풀리지 않는다. */
    public static final String PLATFORM = "PLATFORM";
    /** 진단 기능 이름: 원본 소스 자체의 결함(원본 컴파일러도 거부). 원본 담당자 확인이 필요하다. */
    public static final String DEFECT = "DEFECT";

    /** 막힘 유형. 프로그램 상태는 가장 무거운 유형(원본 결함 > 플랫폼 종속 > 미지원 구문)을 따른다. */
    public enum Blocker {
        UNSUPPORTED("미지원 구문", "변환기 보강으로 풀 수 있다"),
        PLATFORM("플랫폼 종속", "메인프레임 기준 비교가 필요하다. GnuCOBOL 기준으로는 검증할 수 없다"),
        DEFECT("원본 결함", "원본이 컴파일되지 않는다. 원본 담당자 확인이 필요하다");

        public final String label;
        public final String meaning;

        Blocker(String label, String meaning) {
            this.label = label;
            this.meaning = meaning;
        }
    }

    public record Entry(String file, CobolProgramModel model, List<String> convertErrors, String fatal) {
        public boolean convertible() {
            return fatal == null && convertErrors.isEmpty();
        }

        /** 가장 무거운 막힘 유형. 막는 항목이 없으면 null. */
        public Blocker blocker() {
            Blocker worst = null;
            for (String err : convertErrors) {
                Blocker b = classify(err);
                if (worst == null || b.ordinal() > worst.ordinal()) {
                    worst = b;
                }
            }
            return worst;
        }

        /** 상태 문구: 변환 가능 / 보완 필요(미지원 구문) / 플랫폼 종속 / 원본 결함. */
        public String status() {
            Blocker b = blocker();
            if (b == null) {
                return "변환 가능";
            }
            return b == Blocker.UNSUPPORTED ? "보완 필요" : b.label;
        }
    }

    /** 변환 오류 한 줄("파일:줄 [기능] 메시지")의 막힘 유형. */
    public static Blocker classify(String err) {
        if (err.contains("[" + PLATFORM + "]")) {
            return Blocker.PLATFORM;
        }
        if (err.contains("[" + DEFECT + "]")) {
            return Blocker.DEFECT;
        }
        return Blocker.UNSUPPORTED;
    }

    public static Entry analyze(Path source, List<Path> copyDirs) {
        return analyze(source, copyDirs, CompileOptions.DEFAULT);
    }

    public static Entry analyze(Path source, List<Path> copyDirs, CompileOptions opts) {
        try {
            Lexer lx = new Lexer(copyDirs);
            lx.lexFile(source);
            CobolProgramModel model = Parser.parse(lx, source.getFileName().toString(), opts);
            JavaGenerator.Result r = new JavaGenerator(model, "x").generate();
            return new Entry(source.getFileName().toString(), model, r.errors(), null);
        } catch (Exception e) {
            return new Entry(source.getFileName().toString(), null, List.of(), e.toString());
        }
    }

    public static String report(List<Entry> entries) {
        StringBuilder sb = new StringBuilder();
        sb.append("# 인벤토리 분석 리포트\n\n");
        int convertible = 0;
        int totalLines = 0;
        int totalStmts = 0;
        for (Entry e : entries) {
            if (e.convertible()) {
                convertible++;
            }
            if (e.model() != null) {
                totalLines += e.model().sourceLines;
                totalStmts += e.model().statementCount();
            }
        }
        sb.append("- 분석 프로그램: ").append(entries.size()).append("개, 코드 ").append(totalLines)
                .append("줄, 문장 ").append(totalStmts).append("개\n");
        sb.append("- 지금 변환기로 바로 변환 가능: ").append(convertible).append("개\n");
        for (Blocker b : Blocker.values()) {
            long n = entries.stream().filter(e -> e.blocker() == b).count();
            sb.append("- ").append(b == Blocker.UNSUPPORTED ? "보완 필요(미지원 구문)" : b.label).append(": ").append(n)
                    .append("개 — ").append(b.meaning).append('\n');
        }
        sb.append("- '변환 가능'은 변환기가 막는 구문을 찾지 못했다는 뜻이다. 원본과 실행 결과가 같은지는 프로그램별 동등성 검증으로 따로 확인해야 한다.\n");
        sb.append("- 한 프로그램에 여러 유형이 섞이면 상태는 가장 무거운 유형(원본 결함 > 플랫폼 종속 > 미지원 구문)을 따른다.\n\n");
        sb.append("| 프로그램 | 코드 줄 | 문장 | 문단 | 파일 | COPY | CALL | 변환 막는 항목 | 상태 |\n");
        sb.append("|---|---:|---:|---:|---|---|---|---:|---|\n");
        for (Entry e : entries) {
            CobolProgramModel m = e.model();
            if (m == null) {
                sb.append("| ").append(e.file()).append(" | - | - | - | - | - | - | - | 파싱 실패: ")
                        .append(e.fatal().replace("|", "/")).append(" |\n");
                continue;
            }
            List<String> files = new ArrayList<>();
            for (CobolProgramModel.FileDef f : m.files.values()) {
                files.add(f.name + " (" + abbrev(f.organization) + "/" + f.access.charAt(0) + ")");
            }
            sb.append("| ").append(m.programId).append(" | ").append(m.sourceLines).append(" | ")
                    .append(m.statementCount()).append(" | ").append(m.paragraphs.size()).append(" | ")
                    .append(String.join("<br>", files)).append(" | ").append(String.join(", ", m.copybooks))
                    .append(" | ").append(String.join(", ", m.calls)).append(" | ").append(e.convertErrors().size())
                    .append(" | ").append(e.status()).append(" |\n");
        }
        // 미지원 기능 빈도: 다음에 무엇을 만들지 우선순위
        Map<String, Integer> features = new TreeMap<>();
        Map<String, List<String>> featurePrograms = new LinkedHashMap<>();
        for (Entry e : entries) {
            for (String err : e.convertErrors()) {
                String feature = err.contains("[") ? err.substring(err.indexOf('[') + 1, err.indexOf(']')) : "기타";
                String msg = err.contains("] ") ? err.substring(err.indexOf("] ") + 2) : err;
                String key = classify(err).label + " · " + feature + " — " + msg.replaceAll(": .*", "");
                features.merge(key, 1, Integer::sum);
                List<String> progs = featurePrograms.computeIfAbsent(key, k -> new ArrayList<>());
                String p = e.model() == null ? e.file() : e.model().programId;
                if (!progs.contains(p)) {
                    progs.add(p);
                }
            }
        }
        sb.append("\n## 변환을 막는 기능 (많이 나온 순)\n\n");
        if (features.isEmpty()) {
            sb.append("없음\n");
        } else {
            sb.append("| 기능 | 건수 | 프로그램 |\n|---|---:|---|\n");
            features.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).forEach(en ->
                    sb.append("| ").append(en.getKey().replace("|", "/")).append(" | ").append(en.getValue()).append(" | ")
                            .append(String.join(", ", featurePrograms.get(en.getKey()))).append(" |\n"));
        }
        sb.append("\n## 프로그램별 상세\n");
        for (Entry e : entries) {
            CobolProgramModel m = e.model();
            if (m == null) {
                continue;
            }
            sb.append("\n### ").append(m.programId).append(" (").append(e.file()).append(")\n\n");
            sb.append("- 문장 종류: ");
            List<String> verbs = new ArrayList<>();
            m.verbCounts.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue())
                    .forEach(v -> verbs.add(v.getKey() + " " + v.getValue()));
            sb.append(String.join(", ", verbs)).append('\n');
            if (m.hasExecSql || m.hasExecCics) {
                sb.append("- 내장 구문: ").append(m.hasExecSql ? "EXEC SQL " : "").append(m.hasExecCics ? "EXEC CICS" : "").append('\n');
            }
            if (!e.convertErrors().isEmpty()) {
                sb.append("- 변환 막는 항목:\n");
                int n = 0;
                for (String err : e.convertErrors()) {
                    if (n++ >= 15) {
                        sb.append("  - … 외 ").append(e.convertErrors().size() - 15).append("건\n");
                        break;
                    }
                    sb.append("  - `").append(err).append("`\n");
                }
            }
        }
        return sb.toString();
    }

    private static String abbrev(String org) {
        return switch (org) {
            case "INDEXED" -> "KSDS";
            case "LINE SEQUENTIAL" -> "LSEQ";
            case "SEQUENTIAL" -> "SEQ";
            default -> org;
        };
    }
}
