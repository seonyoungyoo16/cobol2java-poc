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
            case "convert" -> System.exit(convert(src.get(0), copy, out, pkg, opts));
            case "files" -> System.exit(files(src.get(0), copy, out, opts));
            default -> {
                usage();
                System.exit(1);
            }
        }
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

    private static void collectOpens(List<Ast.Stmt> list, java.util.Map<String, java.util.Set<String>> modes) {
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
                default -> {
                }
            }
        }
    }

    static int convert(Path source, List<Path> copy, Path outDir, String pkg) throws IOException {
        return convert(source, copy, outDir, pkg, CompileOptions.DEFAULT);
    }

    static int convert(Path source, List<Path> copy, Path outDir, String pkg, CompileOptions opts) throws IOException {
        Lexer lx = new Lexer(copy);
        lx.lexFile(source);
        CobolProgramModel model = Parser.parse(lx, source.getFileName().toString(), opts);
        for (String w : opts.unverifiable()) {
            System.err.println("convert: note: " + w);
        }
        JavaGenerator.Result r = new JavaGenerator(model, pkg).generate();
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
