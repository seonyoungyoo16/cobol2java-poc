package c2j.conv;

import c2j.rt.CobolProgram;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 다른 패키지 테스트용: COBOL 소스를 변환기로 변환·컴파일해 새 인스턴스를 만드는 공급자를 돌려준다. */
public final class ConvertedPrograms {
    private ConvertedPrograms() {
    }

    public static Supplier<CobolProgram> compile(Path cbl, Path copyDir, String pkg) throws Exception {
        Lexer lx = new Lexer(List.of(copyDir));
        lx.lexFile(cbl);
        JavaGenerator.Result r = new JavaGenerator(Parser.parse(lx, cbl.getFileName().toString()), pkg).generate();
        assertTrue(r.ok(), r.errors().toString());
        Class<?> cls = InMemoryJava.compile(pkg + "." + r.className(), r.source());
        return () -> {
            try {
                return (CobolProgram) cls.getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        };
    }

    /** 카피북을 담은 최소 프로그램을 파싱해 항목 이름 → {오프셋, 길이}. */
    public static java.util.Map<String, int[]> layout(Path copyDir, String copybook) throws Exception {
        Path dir = java.nio.file.Files.createTempDirectory("lay");
        Path f = dir.resolve("L.cbl");
        java.nio.file.Files.writeString(f, String.join("\n",
                "       IDENTIFICATION DIVISION.",
                "       PROGRAM-ID. L.",
                "       DATA DIVISION.",
                "       WORKING-STORAGE SECTION.",
                "       COPY " + copybook + ".",
                "       PROCEDURE DIVISION.",
                "           STOP RUN.", ""));
        Lexer lx = new Lexer(List.of(copyDir));
        lx.lexFile(f);
        CobolProgramModel m = Parser.parse(lx, "L.cbl");
        java.util.Map<String, int[]> out = new java.util.LinkedHashMap<>();
        for (DataItem root : m.roots) {
            collect(root, out);
        }
        return out;
    }

    private static void collect(DataItem d, java.util.Map<String, int[]> out) {
        out.put(d.displayName(), new int[]{d.offset, d.length});
        for (DataItem c : d.children) {
            collect(c, out);
        }
    }
}
