package c2j.console;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** ai-server.properties: 기본값은 지금까지와 같고, 잘못된 설정은 무엇을 고칠지 알려 준다. */
class AiServerTest {
    @TempDir
    Path tmp;

    AiServer load(String text) throws Exception {
        Files.writeString(tmp.resolve(AiServer.FILE), text, StandardCharsets.UTF_8);
        return AiServer.load(tmp);
    }

    String error(String text) {
        return assertThrows(IllegalArgumentException.class, () -> load(text)).getMessage();
    }

    @Test
    void createsAFileThatKeepsTodaysBehaviour() throws Exception {
        AiServer s = AiServer.load(tmp);
        assertTrue(Files.exists(tmp.resolve(AiServer.FILE)));
        assertEquals(AiServer.defaults(), s);
        assertNull(s.client(k -> null), "no key, no client");
        assertInstanceOf(ClaudeClient.class, s.client(k -> k.equals("ANTHROPIC_API_KEY") ? "k" : null));
        assertTrue(s.unavailableReason().contains("ANTHROPIC_API_KEY"));
        assertEquals("https://gw/anthropic", s.defaultUrl("gw"));
    }

    @Test
    void readsAnOpenAiServerWithoutAKey() throws Exception {
        AiServer s = load("format=openai\nmodel.1=Qwen/Qwen3-Coder-30B-A3B-Instruct | Qwen3 Coder | 사내\nmodel.2=qwen3:4b\n");
        assertEquals(List.of("Qwen/Qwen3-Coder-30B-A3B-Instruct", "qwen3:4b"), s.modelIds());
        assertEquals("Qwen3 Coder", s.models().get(0).label());
        assertEquals("qwen3:4b", s.models().get(1).label(), "the id is the label when none is given");
        assertEquals("사내 AI 서버", s.provider());
        assertEquals(8192, s.maxTokens());
        assertEquals(Duration.ofMinutes(10), s.timeout());
        assertInstanceOf(OpenAiClient.class, s.client(k -> null));
        assertEquals("https://gw/v1", s.defaultUrl("gw"));
    }

    @Test
    void refusesBadSettingsWithoutEchoingAPastedKey() {
        assertTrue(error("format=gemini\nmodel.1=a\n").contains("anthropic 또는 openai"));
        assertTrue(error("format=openai\n").contains("model.1"));
        assertTrue(error("model.1=a\nmodel.2=a\n").contains("model.2"));
        assertTrue(error("model.1=a\nmax.tokens=0\n").contains("max.tokens"));
        assertTrue(error("model.1=a\ntimeout.minutes=x\n").contains("timeout.minutes"));
        assertTrue(error("model.1=a\nca.file=no/such.pem\n").contains("no/such.pem"));
        String pasted = error("model.1=a\nkey.env=not-a-name-0000\n");
        assertTrue(pasted.contains("환경변수 이름") && !pasted.contains("0000"), pasted);
    }

    @Test
    void refusesACertificateFileThatIsNotPem() throws Exception {
        Path bad = Files.writeString(tmp.resolve("bad.pem"), "hello");
        AiServer s = load("format=openai\nmodel.1=a\nca.file=" + bad.toString().replace('\\', '/') + "\n");
        assertTrue(assertThrows(IllegalArgumentException.class, () -> s.client(k -> null)).getMessage().contains("ca.file"));
    }
}
