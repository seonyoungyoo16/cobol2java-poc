package c2j.console;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 코드 비교 화면의 원본은 UTF-8 한글 주석이 그대로 보여야 하고(Latin-1 로 풀면 깨진다),
 * 승인 대상 해시는 화면 표시와 상관없이 파일 바이트 그대로 계산해야 한다.
 */
class SourceDisplayTest {
    static final Path APP = Path.of("samples/signon");

    @TempDir
    Path tmp;

    @Test
    @SuppressWarnings("unchecked")
    void utf8KoreanCommentsAreShownAsWritten() throws Exception {
        Path src = APP.resolve("cbl/AUTHSVC.cbl");
        Workspace ws = new Workspace("업무 포털 인증", List.of(src), List.of(APP.resolve("cpy")), tmp.resolve("runs"));

        List<String> lines = (List<String>) ws.program("AUTHSVC").get("cobol");
        assertEquals("      * AUTHSVC  : 사용자 인증 서비스 (호출형)", lines.get(1));
        assertEquals(Files.readAllLines(src, StandardCharsets.UTF_8).size(), lines.size(), "line numbers stay the same");

        Approvals ap = new Approvals(GovKit.gov(tmp.resolve("gov"), Clock.systemUTC(), null), ws);
        assertEquals(AuditLog.sha256(Files.readAllBytes(src)), ap.current("AUTHSVC").cobolSha(),
                "the approval hash is still the hash of the file bytes");
    }

    @Test
    void aiReviewPromptCarriesKoreanCommentsAsWritten() throws Exception {
        Workspace ws = new Workspace("업무 포털 인증", List.of(APP.resolve("cbl/AUTHSVC.cbl")), List.of(APP.resolve("cpy")), tmp.resolve("runs"));
        String p = Assistant.prompt(ws.source("AUTHSVC"));
        assertTrue(p.contains("    2|       * AUTHSVC  : 사용자 인증 서비스 (호출형)\n"), "numbered COBOL line keeps its Korean comment");
        assertTrue(p.contains("      * AUTHCOMM: AUTHSVC 호출 영역\n"), "copybook keeps its Korean comment");
        String garbled = new String("사용자".getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
        assertFalse(p.contains(garbled), "no UTF-8 bytes read back as Latin-1");
    }

    @Test
    void nonUtf8SourceFallsBackToOneCharPerByte() {
        byte[] legacy = {'*', ' ', (byte) 0xB1, (byte) 0xE2, 'A'};   // EUC-KR "기" + A: 올바른 UTF-8 이 아님
        assertEquals(new String(legacy, StandardCharsets.ISO_8859_1), Workspace.displayText(legacy));
        assertEquals(5, Workspace.displayText(legacy).length(), "each byte keeps its own column");
        assertEquals("* 기A", Workspace.displayText("* 기A".getBytes(StandardCharsets.UTF_8)));
    }
}
