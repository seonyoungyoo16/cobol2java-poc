package c2j.conv;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 프로그램·JCL 한글 설명 카탈로그(console/catalog.ko.tsv).
 * 형식: 종류 TAB 이름 TAB 업무 기능 TAB 설명. '#'으로 시작하는 줄과 빈 줄은 건너뛴다.
 * 카탈로그에 없으면 소스 머리 주석의 "Function :" 문장을 원문 설명으로 쓴다.
 */
public final class Catalog {
    public record Entry(String kind, String id, String title, String summary) {
    }

    private static final Pattern FUNCTION = Pattern.compile("(?i)\\bFUNCTION\\s*:\\s*(.+)$");

    private final Map<String, Entry> entries;

    private Catalog(Map<String, Entry> entries) {
        this.entries = entries;
    }

    public static Catalog empty() {
        return new Catalog(Map.of());
    }

    public static Catalog load(Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file)) {
            return empty();
        }
        return parse(Files.readAllLines(file, StandardCharsets.UTF_8));
    }

    public static Catalog parse(List<String> lines) {
        Map<String, Entry> m = new LinkedHashMap<>();
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] c = line.split("\t", -1);
            if (c.length < 3) {
                continue;
            }
            String kind = c[0].trim().toUpperCase(Locale.ROOT);
            String id = c[1].trim().toUpperCase(Locale.ROOT);
            m.put(kind + ":" + id, new Entry(kind, id, c[2].trim(), c.length > 3 ? c[3].trim() : ""));
        }
        return new Catalog(m);
    }

    public Entry get(String kind, String id) {
        return id == null ? null : entries.get(kind.toUpperCase(Locale.ROOT) + ":" + id.toUpperCase(Locale.ROOT));
    }

    public int size() {
        return entries.size();
    }

    /**
     * 소스 머리 주석의 기능 설명(영문 원문). 고정 형식 7열이 '*'인 줄 가운데 "Function :" 이 있는 첫 줄과
     * 이어지는 주석 줄(새 항목 이름이 나오기 전까지)을 붙인다. 없으면 null.
     */
    public static String headerFunction(List<String> sourceLines) {
        StringBuilder sb = null;
        int scanned = 0;
        for (String raw : sourceLines) {
            if (++scanned > 80) {
                break;
            }
            if (raw.length() < 7 || (raw.charAt(6) != '*' && raw.charAt(6) != '/')) {
                if (sb != null) {
                    break;
                }
                continue;
            }
            String text = raw.substring(7, Math.min(raw.length(), 72)).replaceAll("[*]+\\s*$", "").trim();
            if (sb == null) {
                Matcher mm = FUNCTION.matcher(text);
                if (mm.find() && !text.toUpperCase(Locale.ROOT).contains("FUNCTION CURRENT")) {
                    sb = new StringBuilder(mm.group(1).trim());
                }
            } else {
                if (text.isEmpty() || text.matches("(?i)^[A-Z][A-Z -]{1,20}:.*") || text.matches("^[-=*]+$")) {
                    break;
                }
                sb.append(' ').append(text);
            }
        }
        return sb == null || sb.length() == 0 ? null : sb.toString().replaceAll("\\s+", " ");
    }
}
