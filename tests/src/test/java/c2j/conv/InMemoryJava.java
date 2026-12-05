package c2j.conv;

import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.StringWriter;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** 생성된 Java 소스를 테스트 안에서 컴파일하고 로드한다. */
final class InMemoryJava {
    private InMemoryJava() {
    }

    static Class<?> compile(String fqcn, String source) throws IOException, ClassNotFoundException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        Path out = Files.createTempDirectory("c2j-gen");
        JavaFileObject file = new SimpleJavaFileObject(
                URI.create("string:///" + fqcn.replace('.', '/') + ".java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignore) {
                return source;
            }
        };
        StringWriter diag = new StringWriter();
        try (StandardJavaFileManager fm = compiler.getStandardFileManager(null, null, null)) {
            Boolean ok = compiler.getTask(diag, fm, null,
                    List.of("-d", out.toString(), "-cp", runtimeClasspath(), "-encoding", "UTF-8"),
                    null, List.of(file)).call();
            if (!ok) {
                throw new AssertionError("generated code does not compile:\n" + diag);
            }
        }
        URLClassLoader cl = new URLClassLoader(new URL[]{out.toUri().toURL()}, InMemoryJava.class.getClassLoader());
        return cl.loadClass(fqcn);
    }

    /** JUnit 콘솔 런처는 별도 클래스로더를 쓰므로 런타임 클래스 위치를 직접 찾는다. */
    private static String runtimeClasspath() {
        try {
            return Path.of(c2j.rt.Cob.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}
