package c2j.rt;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * 실행 추적: 변환기 --trace 로 만든 Java 가 원본 문장마다 부른다. 환경 변수 C2J_TRACE 가 가리키는 파일에
 * "파일\t줄\t동사" 를 한 줄씩 쓴다. 검증 하네스가 GnuCOBOL 추적과 맞춰 처음 갈라진 곳을 찾는 데만 쓴다.
 */
public final class Trace {
    private static final BufferedWriter OUT = open();

    private Trace() {
    }

    private static BufferedWriter open() {
        String f = System.getenv("C2J_TRACE");
        if (f == null || Text.isBlank(f)) {
            return null;
        }
        try {
            BufferedWriter w = Files.newBufferedWriter(Paths.get(f), StandardCharsets.UTF_8);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    w.flush();
                } catch (IOException ignored) {
                    // 종료 중: 남길 곳이 없다
                }
            }));
            return w;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void at(String file, int line, String verb) {
        if (OUT == null) {
            return;
        }
        try {
            OUT.write(file);
            OUT.write('\t');
            OUT.write(Integer.toString(line));
            OUT.write('\t');
            OUT.write(verb);
            OUT.write('\n');
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
