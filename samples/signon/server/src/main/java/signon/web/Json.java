package signon.web;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** 이 서버에 필요한 만큼의 JSON: 쓰기(맵·목록·문자열·숫자·null), 읽기(문자열 값만 있는 평평한 객체). */
final class Json {
    private Json() {
    }

    static String obj(String key, String value) {
        return "{" + str(key) + ":" + str(value) + "}";
    }

    static String write(Object v) {
        StringBuilder sb = new StringBuilder();
        write(sb, v);
        return sb.toString();
    }

    private static void write(StringBuilder sb, Object v) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof Number || v instanceof Boolean) {
            sb.append(v);
        } else if (v instanceof Map<?, ?> m) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append(str(String.valueOf(e.getKey()))).append(':');
                write(sb, e.getValue());
            }
            sb.append('}');
        } else if (v instanceof Collection<?> c) {
            sb.append('[');
            boolean first = true;
            for (Object o : c) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                write(sb, o);
            }
            sb.append(']');
        } else {
            sb.append(str(v.toString()));
        }
    }

    static String str(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '<' -> sb.append("\\u003c");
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

    /** {"a":"b","c":"d"} 형태만 읽는다. 다른 형태면 IllegalArgumentException. */
    static Map<String, String> parseFlat(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        int[] i = {skip(s, 0)};
        expect(s, i, '{');
        i[0] = skip(s, i[0]);
        if (i[0] < s.length() && s.charAt(i[0]) == '}') {
            return m;
        }
        while (true) {
            i[0] = skip(s, i[0]);
            String k = string(s, i);
            i[0] = skip(s, i[0]);
            expect(s, i, ':');
            i[0] = skip(s, i[0]);
            m.put(k, string(s, i));
            i[0] = skip(s, i[0]);
            if (i[0] < s.length() && s.charAt(i[0]) == ',') {
                i[0]++;
                continue;
            }
            expect(s, i, '}');
            return m;
        }
    }

    private static int skip(String s, int i) {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
        return i;
    }

    private static void expect(String s, int[] i, char c) {
        if (i[0] >= s.length() || s.charAt(i[0]) != c) {
            throw new IllegalArgumentException("invalid JSON: expected '" + c + "'");
        }
        i[0]++;
    }

    private static String string(String s, int[] i) {
        expect(s, i, '"');
        StringBuilder sb = new StringBuilder();
        while (i[0] < s.length()) {
            char c = s.charAt(i[0]++);
            if (c == '"') {
                return sb.toString();
            }
            if (c == '\\') {
                if (i[0] >= s.length()) {
                    break;
                }
                char e = s.charAt(i[0]++);
                switch (e) {
                    case 'n' -> sb.append('\n');
                    case 't' -> sb.append('\t');
                    case 'r' -> sb.append('\r');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'u' -> {
                        if (i[0] + 4 > s.length()) {
                            throw new IllegalArgumentException("invalid JSON escape");
                        }
                        sb.append((char) Integer.parseInt(s.substring(i[0], i[0] + 4), 16));
                        i[0] += 4;
                    }
                    default -> sb.append(e);
                }
            } else {
                sb.append(c);
            }
        }
        throw new IllegalArgumentException("invalid JSON: unterminated string");
    }
}
