package c2j.conv;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * 변환기 CLI.
 * <pre>
 *   c2j inventory --src &lt;폴더|파일...&gt; --copy &lt;COPYBOOK 폴더&gt; --out &lt;리포트.md&gt;
 *   c2j convert   --src &lt;파일.cbl&gt;      --copy &lt;COPYBOOK 폴더&gt; --out &lt;출력 폴더&gt; [--package 패키지]
 * </pre>
 * 종료 코드: 0 성공, 2 변환 불가(미지원 구문), 1 사용법·입출력 오류.
 */
public final class Main {
    public static void main(String[] args) throws IOException {
        if (args.length == 0) {
            usage();
            System.exit(1);
        }
        String cmd = args[0];
        List<Path> src = new ArrayList<>();
        List<Path> copy = new ArrayList<>();
        Path out = null;
        String pkg = "c2j.generated";
        CompileOptions opts = CompileOptions.DEFAULT;
        boolean trace = false;
        Path jcl = null;
        String step = null;
        String hlq = "C2JCAPT";
        String codepage = "IBM037";
        java.util.Map<String, Path> inputs = new java.util.LinkedHashMap<>();
        if (cmd.equals("nist-split") || cmd.equals("nist-java")) {
            // NIST COBOL85 회귀 (scripts/nist.sh): 묶음 나누기, 변환본 변환·컴파일·실행
            java.util.Map<String, String> a = new java.util.HashMap<>();
            for (int i = 1; i + 1 < args.length; i += 2) {
                a.put(args[i], args[i + 1]);
            }
            try {
                if (cmd.equals("nist-split")) {
                    List<Nist.Prog> ps = Nist.split(Path.of(a.get("--val")), Path.of(a.get("--out")));
                    System.out.println("nist-split: " + ps.size() + " programs -> " + a.get("--out"));
                    System.exit(0);
                }
                java.util.Set<String> mods = new java.util.LinkedHashSet<>();
                for (String m : a.getOrDefault("--modules", "").split(",")) {
                    if (!m.isBlank()) {
                        mods.add(m.trim().toUpperCase(java.util.Locale.ROOT));
                    }
                }
                System.exit(Nist.runJava(Path.of(a.get("--src")), Path.of(a.get("--out")), Path.of(a.get("--runtime")), mods,
                        a.getOrDefault("--fixed-time", "2026-12-05 09:30:15"), Integer.parseInt(a.getOrDefault("--threads", "4"))));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                System.exit(1);
            }
        }
        if (cmd.equals("options-flags")) {
            // 검증 하네스용: 옵션 표기 → 원본(GnuCOBOL) 컴파일 플래그
            try {
                CompileOptions o = CompileOptions.parse(args.length > 1 ? args[1] : "");
                System.out.println(o.gnuCobolFlags());
                for (String w : o.unverifiable()) {
                    System.err.println("note: " + w);
                }
                System.exit(0);
            } catch (IllegalArgumentException e) {
                System.err.println("options: " + e.getMessage());
                System.exit(1);
            }
        }
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--src" -> {
                    while (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                        src.add(Path.of(args[++i]));
                    }
                }
                case "--copy" -> copy.add(Path.of(args[++i]));
                case "--out" -> out = Path.of(args[++i]);
                case "--package" -> pkg = args[++i];
                case "--trace" -> trace = true;
                case "--jcl" -> jcl = Path.of(args[++i]);
                case "--step" -> step = args[++i];
                case "--hlq" -> hlq = args[++i].toUpperCase(java.util.Locale.ROOT);
                case "--codepage" -> codepage = args[++i];
                case "--input" -> {
                    String[] kv = args[++i].split("=", 2);
                    inputs.put(kv[0], Path.of(kv[1]));
                }
                case "--options" -> {
                    try {
                        opts = CompileOptions.parse(args[++i]);
                    } catch (IllegalArgumentException e) {
                        System.err.println("options: " + e.getMessage());
                        System.exit(1);
                    }
                }
                default -> {
                    System.err.println("unknown option " + args[i]);
                    System.exit(1);
                }
            }
        }
        if (src.isEmpty() || out == null) {
            usage();
            System.exit(1);
        }
        switch (cmd) {
            case "inventory" -> System.exit(inventory(src, copy, out, opts));
            case "convert" -> System.exit(convert(src.get(0), copy, out, pkg, opts, trace));
            case "files" -> System.exit(files(src.get(0), copy, out, opts));
            case "layout" -> System.exit(layout(src.get(0), copy, out, opts));
            case "deps" -> System.exit(deps(src, copy, out));
            case "boundary" -> System.exit(boundary(src.get(0), copy, out, opts, inputs));
            case "capture-jcl" -> System.exit(captureJcl(src.get(0), copy, jcl, step, hlq, codepage, out, opts));
            case "coverage-map" -> {
                Lexer lx = new Lexer(copy);
                lx.lexFile(src.get(0));
                CobolProgramModel m = Parser.parse(lx, src.get(0).getFileName().toString(), opts);
                Files.writeString(out, CoverageMap.build(m), StandardCharsets.UTF_8);
                System.exit(0);
            }
            default -> {
                usage();
                System.exit(1);
            }
        }
    }

    /** 증거 스냅샷용: 원본이 읽는 카피북 파일 경로를 한 줄에 하나씩 (중복 없이) 쓴다. */
    static int deps(List<Path> src, List<Path> copy, Path out) throws IOException {
        java.util.Set<String> paths = new java.util.LinkedHashSet<>();
        for (Path s : src) {
            Lexer lx = new Lexer(copy);
            lx.lexFile(s);
            for (Path p : lx.copybookPaths().values()) {
                paths.add(p.toString().replace('\\', '/'));
            }
        }
        Files.writeString(out, paths.isEmpty() ? "" : String.join("\n", paths) + "\n", StandardCharsets.UTF_8);
        return 0;
    }

    private static void usage() {
        System.err.println("usage: c2j inventory --src <dir|files> --copy <dir> --out <report.md>");
        System.err.println("       c2j convert --src <file.cbl> --copy <dir> --out <dir> [--package name] [--options spec]");
        System.err.println("       c2j options-flags <spec>   (GnuCOBOL flags for the same options)");
        System.err.println("  spec: gnucobol | ibm | NAME=VALUE,...  (docs/spec/compile-options.md)");
    }

    static int inventory(List<Path> src, List<Path> copy, Path out) throws IOException {
        return inventory(src, copy, out, CompileOptions.DEFAULT);
    }

    static int inventory(List<Path> src, List<Path> copy, Path out, CompileOptions opts) throws IOException {
        List<Path> files = new ArrayList<>();
        for (Path s : src) {
            if (Files.isDirectory(s)) {
                try (Stream<Path> st = Files.list(s)) {
                    st.filter(p -> p.getFileName().toString().toLowerCase().matches(".*\\.(cbl|cob)"))
                            .sorted().forEach(files::add);
                }
            } else {
                files.add(s);
            }
        }
        List<Inventory.Entry> entries = new ArrayList<>();
        for (Path f : files) {
            entries.add(Inventory.analyze(f, copy, opts));
        }
        String report = Inventory.report(entries);
        if (out.getParent() != null) {
            Files.createDirectories(out.getParent());
        }
        Files.writeString(out, report, StandardCharsets.UTF_8);
        long ok = entries.stream().filter(Inventory.Entry::convertible).count();
        long failed = entries.stream().filter(e -> e.model() == null).count();
        System.out.println("inventory: " + entries.size() + " programs, convertible " + ok + ", parse failures " + failed + " -> " + out);
        return failed > 0 ? 2 : 0;
    }

    /**
     * 동등성 검증 하네스용 파일 명세 (TSV): 파일 ASSIGN 조직 접근 레코드길이 주키(off:len) 보조키(off:len,..|-) OPEN모드(,) USING여부
     */
    static int files(Path source, List<Path> copy, Path out) throws IOException {
        return files(source, copy, out, CompileOptions.DEFAULT);
    }

    static int files(Path source, List<Path> copy, Path out, CompileOptions opts) throws IOException {
        Lexer lx = new Lexer(copy);
        lx.lexFile(source);
        CobolProgramModel m = Parser.parse(lx, source.getFileName().toString(), opts);
        java.util.Map<String, java.util.Set<String>> modes = new java.util.LinkedHashMap<>();
        java.util.List<Ast.Stmt> all = new ArrayList<>(m.mainBody);
        m.paragraphs.forEach(p -> all.addAll(p.body()));
        collectOpens(all, modes);
        StringBuilder sb = new StringBuilder();
        for (CobolProgramModel.FileDef f : m.files.values()) {
            String key = keyOf(f, f.recordKey);
            List<String> alts = new ArrayList<>();
            for (String a : f.alternateKeys) {
                alts.add(keyOf(f, a));
            }
            sb.append(String.join("\t", f.name, f.assign == null ? f.name : f.assign, f.organization.replace(' ', '_'),
                    f.access, String.valueOf(f.recordLength), key, alts.isEmpty() ? "-" : String.join(",", alts),
                    String.join(",", modes.getOrDefault(f.name, java.util.Set.of("NONE"))),
                    m.using.isEmpty() ? "NOUSING" : "USING")).append('\n');
        }
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
        return 0;
    }

    /**
     * 파일 레코드의 바이트 배치를 카피북에서 뽑는다 (c2j.rt.tools.CodePage 가 EBCDIC ↔ ASCII 변환에 쓴다).
     * out 폴더에 ASSIGN 이름별 &lt;ASSIGN&gt;.layout.tsv: 항목 이름, 시작(0부터), 길이, 종류(X 문자·Z 존드·P 팩드·B 바이너리),
     * 자릿수, 소수 자릿수, 부호. 바이트 해석이 레코드 하나로 정해지지 않는 경우(REDEFINES 가 다른 형식을 겹침, 레코드가 여럿,
     * OCCURS)는 확인이 필요하므로 만들지 않고 실패한다.
     */
    static int layout(Path source, List<Path> copy, Path outDir, CompileOptions opts) throws IOException {
        Lexer lx = new Lexer(copy);
        lx.lexFile(source);
        CobolProgramModel m = Parser.parse(lx, source.getFileName().toString(), opts);
        Files.createDirectories(outDir);
        int bad = 0;
        for (CobolProgramModel.FileDef f : m.files.values()) {
            String assign = f.assign == null ? f.name : f.assign;
            List<String> problems = new ArrayList<>();
            String tsv = layoutTsv(f, problems);
            if (tsv == null) {
                System.err.println(assign + ": layout not generated: " + String.join("; ", problems));
                bad++;
                continue;
            }
            Files.writeString(outDir.resolve(assign + ".layout.tsv"), tsv, StandardCharsets.UTF_8);
            System.out.println(assign + ": " + outDir.resolve(assign + ".layout.tsv") + " (" + f.recordLength + " bytes)");
        }
        return bad == 0 ? 0 : 2;
    }

    /** 파일 하나의 레코드 배치 TSV. 만들 수 없으면(01 여러 개, OCCURS, REDEFINES 등) null 이고 이유를 problems 에. */
    public static String layoutTsv(CobolProgramModel.FileDef f, List<String> problems) {
        StringBuilder sb = new StringBuilder("# name\toffset\tlength\tkind\tdigits\tscale\tsigned\n");
        if (f.records.size() != 1) {
            problems.add(f.records.size() + " records (01 levels) share the file buffer");
        } else {
            layoutItems(f.records.get(0), sb, problems);
        }
        return problems.isEmpty() ? sb.toString() : null;
    }

    /** 프로그램의 파일별(ASSIGN 이름) 레코드 배치. 만들 수 없는 파일은 빠진다. */
    public static java.util.Map<String, String> layouts(CobolProgramModel m) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        for (CobolProgramModel.FileDef f : m.files.values()) {
            String tsv = layoutTsv(f, new ArrayList<>());
            if (tsv != null) {
                out.put(f.assign == null ? f.name : f.assign, tsv);
            }
        }
        return out;
    }

    private static void layoutItems(DataItem d, StringBuilder sb, List<String> problems) {
        if (d.hasOccurs) {
            problems.add("OCCURS at " + d.name);
            return;
        }
        if (d.redefines != null) {
            problems.add("REDEFINES at " + d.name);
            return;
        }
        if (!d.children.isEmpty()) {
            for (DataItem c : d.children) {
                layoutItems(c, sb, problems);
            }
            return;
        }
        String kind;
        int digits = 0;
        int scale = 0;
        boolean signed = false;
        if (d.usage == DataItem.Usage.PACKED) {
            kind = "P";
        } else if (d.usage == DataItem.Usage.BINARY || d.usage == DataItem.Usage.COMP5) {
            kind = "B";
        } else if (d.usage != DataItem.Usage.DISPLAY) {
            problems.add("USAGE " + d.usage + " at " + d.name);
            return;
        } else if (d.pic != null && d.pic.category() == Pic.Category.NUMERIC && !d.signSeparate) {
            kind = "Z";
        } else {
            kind = "X"; // 영숫자·편집·SIGN SEPARATE: 문자로 변환
        }
        if (d.pic != null && d.pic.isNumeric()) {
            digits = d.pic.digits();
            scale = d.pic.scale();
            signed = d.pic.signed();
        }
        sb.append(d.name == null ? "FILLER" : d.name).append('\t').append(d.offset).append('\t').append(d.length)
                .append('\t').append(kind).append('\t').append(digits).append('\t').append(scale).append('\t')
                .append(signed ? "S" : "U").append('\n');
    }

    private static String keyOf(CobolProgramModel.FileDef f, String name) {
        if (name == null) {
            return "-";
        }
        for (DataItem r : f.records) {
            DataItem k = find(r, name);
            if (k != null) {
                return k.offset + ":" + k.length;
            }
        }
        return "?";
    }

    private static DataItem find(DataItem d, String name) {
        if (name.equals(d.name)) {
            return d;
        }
        for (DataItem c : d.children) {
            DataItem x = find(c, name);
            if (x != null) {
                return x;
            }
        }
        return null;
    }

    static void collectOpens(List<Ast.Stmt> list, java.util.Map<String, java.util.Set<String>> modes) {
        if (list == null) {
            return;
        }
        for (Ast.Stmt s : list) {
            switch (s) {
                case Ast.Open o -> o.items().forEach(it ->
                        modes.computeIfAbsent(it.file(), k -> new java.util.LinkedHashSet<>()).add(it.mode()));
                case Ast.If i -> {
                    collectOpens(i.then(), modes);
                    collectOpens(i.otherwise(), modes);
                }
                case Ast.Perform p -> collectOpens(p.body(), modes);
                case Ast.Sentence st -> collectOpens(st.body(), modes);
                case Ast.Read r -> {
                    collectOpens(r.invalid(), modes);
                    collectOpens(r.notInvalid(), modes);
                    collectOpens(r.atEnd(), modes);
                    collectOpens(r.notAtEnd(), modes);
                }
                case Ast.Call c -> {
                    collectOpens(c.onException(), modes);
                    collectOpens(c.notOnException(), modes);
                }
                case Ast.Evaluate e -> {
                    e.whens().forEach(w -> collectOpens(w.body(), modes));
                    collectOpens(e.other(), modes);
                }
                case Ast.Compute c when c.size() != null -> {
                    collectOpens(c.size().onError(), modes);
                    collectOpens(c.size().notOnError(), modes);
                }
                case Ast.Arith a when a.size() != null -> {
                    collectOpens(a.size().onError(), modes);
                    collectOpens(a.size().notOnError(), modes);
                }
                default -> {
                }
            }
        }
    }

    static int convert(Path source, List<Path> copy, Path outDir, String pkg) throws IOException {
        return convert(source, copy, outDir, pkg, CompileOptions.DEFAULT);
    }

    /**
     * 운영(z/OS) 데이터 수집: 원 Job 의 프로그램 단계에서 실행 전·뒤 스냅샷 Job(pre.jcl·post.jcl), 받을 파일 목록(capture.json),
     * FTP 명령(ftp.txt)을 outDir 에 쓴다.
     */
    static int captureJcl(Path source, List<Path> copy, Path jcl, String step, String hlq, String codepage, Path outDir,
                          CompileOptions opts) throws IOException {
        Lexer lx = new Lexer(copy);
        lx.lexFile(source);
        CobolProgramModel m = Parser.parse(lx, source.getFileName().toString(), opts);
        ZosCapture.Plan p = ZosCapture.plan(Files.readAllLines(jcl, StandardCharsets.ISO_8859_1), m, step, hlq);
        for (java.util.Map.Entry<String, String> f : ZosCapture.files(p, codepage, jcl.getFileName().toString()).entrySet()) {
            Path t = outDir.resolve(f.getKey());
            Files.createDirectories(t.getParent());
            Files.writeString(t, f.getValue(), StandardCharsets.UTF_8);
        }
        System.out.println("capture-jcl: " + p.job() + " " + p.step() + " " + p.program() + ", " + p.dds().size() + " datasets -> " + outDir);
        p.problems().forEach(x -> System.out.println("  " + x));
        return 0;
    }

    /**
     * 분기 경계 입력: 입력 파일마다 원본 레코드 뒤에 "첫 레코드에서 한 필드만 바꾼" 레코드를 붙여 outDir 에 쓴다.
     * 만든 근거는 outDir/boundary.json.
     */
    static int boundary(Path source, List<Path> copy, Path outDir, CompileOptions opts, java.util.Map<String, Path> inputs) throws IOException {
        Lexer lx = new Lexer(copy);
        lx.lexFile(source);
        CobolProgramModel m = Parser.parse(lx, source.getFileName().toString(), opts);
        List<BoundaryGen.Case> cases = BoundaryGen.generate(m, inputs.keySet());
        List<BoundaryGen.Pos> uniques = BoundaryGen.uniqueKeys(m, inputs.keySet());
        Files.createDirectories(outDir);
        StringBuilder json = new StringBuilder("{\"program\":\"").append(m.programId).append("\",\"cases\":[");
        int total = 0;
        for (java.util.Map.Entry<String, Path> in : inputs.entrySet()) {
            List<String> lines = Files.exists(in.getValue())
                    ? new ArrayList<>(Files.readAllLines(in.getValue(), StandardCharsets.ISO_8859_1)) : new ArrayList<>();
            lines.removeIf(String::isEmpty);
            if (lines.isEmpty()) {
                continue;
            }
            String template = lines.get(0);
            int n = lines.size();
            for (BoundaryGen.Case c : cases) {
                if (!c.file().equals(in.getKey())) {
                    continue;
                }
                StringBuilder rec = new StringBuilder(template);
                while (rec.length() < c.offset() + c.length()) {
                    rec.append(' ');
                }
                rec.replace(c.offset(), c.offset() + c.length(), c.value());
                // 쓰기 파일 키로 가는 위치는 레코드마다 다른 값 (바꾼 필드와 겹치면 그대로 둔다)
                for (BoundaryGen.Pos u : uniques) {
                    boolean overlaps = u.offset() < c.offset() + c.length() && c.offset() < u.offset() + u.length();
                    if (u.file().equals(c.file()) && !overlaps) {
                        rec.replace(u.offset(), u.offset() + u.length(), BoundaryGen.uniqueValue(u.length(), lines.size() - n + 1));
                    }
                }
                lines.add(rec.toString());
                if (total++ > 0) {
                    json.append(',');
                }
                java.util.Map<String, Object> v = BoundaryGen.view(c);
                v.put("record", lines.size());
                json.append(toJson(v));
            }
            Files.write(outDir.resolve(in.getValue().getFileName().toString()), lines, StandardCharsets.ISO_8859_1);
            System.out.println("boundary: " + in.getKey() + " " + n + " + " + (lines.size() - n) + " records -> " + outDir.resolve(in.getValue().getFileName().toString()));
        }
        json.append("]}\n");
        Files.writeString(outDir.resolve("boundary.json"), json, StandardCharsets.UTF_8);
        return 0;
    }

    private static String toJson(java.util.Map<String, Object> v) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (java.util.Map.Entry<String, Object> e : v.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('"').append(e.getKey()).append("\":");
            if (e.getValue() instanceof Number) {
                sb.append(e.getValue());
            } else {
                sb.append('"');
                for (char c : String.valueOf(e.getValue()).toCharArray()) {
                    if (c == '"' || c == '\\') {
                        sb.append('\\').append(c);
                    } else if (c < 0x20 || c > 0x7e && c < 0xa0 || c == 0xff) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
                sb.append('"');
            }
        }
        return sb.append('}').toString();
    }

    static int convert(Path source, List<Path> copy, Path outDir, String pkg, CompileOptions opts) throws IOException {
        return convert(source, copy, outDir, pkg, opts, false);
    }

    static int convert(Path source, List<Path> copy, Path outDir, String pkg, CompileOptions opts, boolean trace) throws IOException {
        Lexer lx = new Lexer(copy);
        lx.lexFile(source);
        CobolProgramModel model = Parser.parse(lx, source.getFileName().toString(), opts);
        for (String w : opts.unverifiable()) {
            System.err.println("convert: note: " + w);
        }
        JavaGenerator.Result r = new JavaGenerator(model, pkg).traced(trace).generate();
        if (!r.ok()) {
            System.err.println("convert: " + model.programId + " cannot be converted (" + r.errors().size() + " issues)");
            for (String e : r.errors()) {
                System.err.println("  " + e);
            }
            return 2;
        }
        Path dir = outDir.resolve(pkg.replace('.', '/'));
        Files.createDirectories(dir);
        Path file = dir.resolve(r.className() + ".java");
        Files.writeString(file, r.source(), StandardCharsets.UTF_8);
        System.out.println("convert: " + model.programId + " -> " + file + " (" + model.statementCount() + " statements, "
                + model.paragraphs.size() + " paragraphs)");
        return 0;
    }
}
