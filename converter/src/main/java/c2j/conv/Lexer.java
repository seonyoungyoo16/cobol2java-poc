package c2j.conv;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 고정 형식(fixed format) COBOL 소스를 토큰으로 바꾼다.
 * 1~6열 일련번호, 7열 표시 영역(*, /, D 주석, - 연속), 8~72열 코드, 73열 이후 무시.
 * COPY 문은 COPYBOOK 토큰으로 펼친다 (REPLACING은 미지원으로 진단).
 */
public final class Lexer {
    private final List<Path> copyDirs;
    private final List<Token> out = new ArrayList<>();
    private final Set<String> copybooks = new LinkedHashSet<>();
    private final List<String> problems = new ArrayList<>();
    private int sourceLines;

    public Lexer(List<Path> copyDirs) {
        this.copyDirs = copyDirs;
    }

    public List<Token> tokens() {
        return out;
    }

    public Set<String> copybooks() {
        return copybooks;
    }

    public List<String> problems() {
        return problems;
    }

    /** 주석·빈 줄을 뺀 코드 줄 수 (본문 파일만). */
    public int sourceLines() {
        return sourceLines;
    }

    public List<Token> lexFile(Path file) throws IOException {
        List<Token> toks = lexText(Files.readString(file, StandardCharsets.ISO_8859_1), file.getFileName().toString(), true);
        out.addAll(expandCopies(toks, 0));
        out.add(new Token(Token.Kind.EOF, "", file.getFileName().toString(), -1));
        return out;
    }

    private List<Token> expandCopies(List<Token> toks, int depth) throws IOException {
        List<Token> out = new ArrayList<>(toks.size());
        for (int i = 0; i < toks.size(); i++) {
            Token t = toks.get(i);
            if (t.is("COPY") && i + 1 < toks.size()) {
                Token nameTok = toks.get(i + 1);
                String name = nameTok.text().toUpperCase(Locale.ROOT);
                int j = i + 2;
                boolean replacing = false;
                while (j < toks.size() && toks.get(j).kind() != Token.Kind.PERIOD) {
                    if (toks.get(j).is("REPLACING")) {
                        replacing = true;
                    }
                    j++;
                }
                if (replacing) {
                    problems.add(t.where() + " COPY " + name + " REPLACING is not supported");
                }
                Path book = findCopybook(name);
                if (book == null) {
                    problems.add(t.where() + " copybook not found: " + name);
                } else if (depth > 10) {
                    problems.add(t.where() + " COPY nesting too deep: " + name);
                } else {
                    copybooks.add(name);
                    List<Token> inner = lexText(Files.readString(book, StandardCharsets.ISO_8859_1), book.getFileName().toString(), false);
                    out.addAll(expandCopies(inner, depth + 1));
                }
                i = j; // COPY ... . 까지 건너뜀
            } else {
                out.add(t);
            }
        }
        return out;
    }

    private Path findCopybook(String name) {
        for (Path dir : copyDirs) {
            for (String cand : new String[]{name + ".cpy", name + ".CPY", name, name.toLowerCase(Locale.ROOT) + ".cpy"}) {
                Path p = dir.resolve(cand);
                if (Files.exists(p)) {
                    return p;
                }
            }
        }
        return null;
    }

    /** 표시 영역을 처리해 논리 줄(파일, 줄번호, 8~72열 텍스트)을 만든 뒤 토큰화. */
    List<Token> lexText(String text, String file, boolean countLines) {
        String[] lines = text.split("\r?\n", -1);
        List<String> codes = new ArrayList<>();
        List<Integer> lineNos = new ArrayList<>();
        for (int n = 0; n < lines.length; n++) {
            String raw = lines[n].replace("\t", "    ");
            if (raw.length() < 7) {
                continue;
            }
            char ind = raw.charAt(6);
            if (ind == '*' || ind == '/' || ind == 'D' || ind == 'd') {
                continue;
            }
            String code = raw.length() > 72 ? raw.substring(7, 72) : raw.substring(7);
            int inline = indexOutsideLiteral(code, "*>");
            if (inline >= 0) {
                code = code.substring(0, inline);
            }
            if (ind == '-' && !codes.isEmpty()) {
                int last = codes.size() - 1;
                String prev = codes.get(last);
                String trimmed = code.stripLeading();
                if (openQuote(prev) != 0 && !trimmed.isEmpty() && (trimmed.charAt(0) == '\'' || trimmed.charAt(0) == '"')) {
                    String padded = prev + " ".repeat(Math.max(0, 65 - prev.length()));
                    codes.set(last, padded + trimmed.substring(1));
                } else {
                    codes.set(last, prev.stripTrailing() + trimmed);
                }
                continue;
            }
            if (code.isBlank()) {
                continue;
            }
            if (countLines) {
                sourceLines++;
            }
            codes.add(code);
            lineNos.add(n + 1);
        }
        List<Token> toks = new ArrayList<>();
        for (int i = 0; i < codes.size(); i++) {
            tokenizeLine(codes.get(i), file, lineNos.get(i), toks);
        }
        return toks;
    }

    private static int indexOutsideLiteral(String s, String needle) {
        char q = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (q != 0) {
                if (c == q) {
                    q = 0;
                }
            } else if (c == '\'' || c == '"') {
                q = c;
            } else if (s.startsWith(needle, i)) {
                return i;
            }
        }
        return -1;
    }

    /** 줄 끝에서 닫히지 않은 따옴표 문자, 없으면 0. */
    private static char openQuote(String s) {
        char q = 0;
        for (char c : s.toCharArray()) {
            if (q != 0) {
                if (c == q) {
                    q = 0;
                }
            } else if (c == '\'' || c == '"') {
                q = c;
            }
        }
        return q;
    }

    private void tokenizeLine(String s, String file, int line, List<Token> toks) {
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == ' ' || c == ',' || c == ';') {
                i++;
                continue;
            }
            // PIC 문자열
            if (isPicContext(toks)) {
                int j = i;
                while (j < n && s.charAt(j) != ' ') {
                    j++;
                }
                String pic = s.substring(i, j);
                boolean period = pic.endsWith(".") && pic.length() > 1;
                if (period) {
                    pic = pic.substring(0, pic.length() - 1);
                }
                toks.add(new Token(Token.Kind.PIC, pic.toUpperCase(Locale.ROOT), file, line));
                if (period) {
                    toks.add(new Token(Token.Kind.PERIOD, ".", file, line));
                }
                i = j;
                continue;
            }
            // 16진 리터럴 X'..'
            if ((c == 'X' || c == 'x') && i + 1 < n && (s.charAt(i + 1) == '\'' || s.charAt(i + 1) == '"')) {
                char q = s.charAt(i + 1);
                int j = s.indexOf(q, i + 2);
                if (j < 0) {
                    j = n;
                }
                String hex = s.substring(i + 2, j);
                StringBuilder sb = new StringBuilder();
                for (int k = 0; k + 1 < hex.length(); k += 2) {
                    sb.append((char) Integer.parseInt(hex.substring(k, k + 2), 16));
                }
                toks.add(new Token(Token.Kind.STRING, sb.toString(), file, line));
                i = Math.min(n, j + 1);
                continue;
            }
            if (c == '\'' || c == '"') {
                StringBuilder sb = new StringBuilder();
                int j = i + 1;
                while (j < n) {
                    char d = s.charAt(j);
                    if (d == c) {
                        if (j + 1 < n && s.charAt(j + 1) == c) {
                            sb.append(c);
                            j += 2;
                            continue;
                        }
                        break;
                    }
                    sb.append(d);
                    j++;
                }
                toks.add(new Token(Token.Kind.STRING, sb.toString(), file, line));
                i = j + 1;
                continue;
            }
            if (c == '.') {
                if (i + 1 < n && Character.isDigit(s.charAt(i + 1))) {
                    int j = i + 1;
                    while (j < n && Character.isDigit(s.charAt(j))) {
                        j++;
                    }
                    toks.add(new Token(Token.Kind.NUMBER, "0" + s.substring(i, j), file, line));
                    i = j;
                    continue;
                }
                toks.add(new Token(Token.Kind.PERIOD, ".", file, line));
                i++;
                continue;
            }
            if (c == '(') {
                toks.add(new Token(Token.Kind.LPAREN, "(", file, line));
                i++;
                continue;
            }
            if (c == ')') {
                toks.add(new Token(Token.Kind.RPAREN, ")", file, line));
                i++;
                continue;
            }
            if (c == ':') {
                toks.add(new Token(Token.Kind.COLON, ":", file, line));
                i++;
                continue;
            }
            if (c == '>' || c == '<') {
                if (i + 1 < n && s.charAt(i + 1) == '=') {
                    toks.add(new Token(Token.Kind.OP, c + "=", file, line));
                    i += 2;
                } else {
                    toks.add(new Token(Token.Kind.OP, String.valueOf(c), file, line));
                    i++;
                }
                continue;
            }
            if (c == '=' || c == '+' || c == '/') {
                toks.add(new Token(Token.Kind.OP, String.valueOf(c), file, line));
                i++;
                continue;
            }
            if (c == '*') {
                if (i + 1 < n && s.charAt(i + 1) == '*') {
                    toks.add(new Token(Token.Kind.OP, "**", file, line));
                    i += 2;
                } else {
                    toks.add(new Token(Token.Kind.OP, "*", file, line));
                    i++;
                }
                continue;
            }
            if (c == '-' && (i + 1 >= n || !isWordChar(s.charAt(i + 1)) || Character.isDigit(s.charAt(i + 1)))) {
                toks.add(new Token(Token.Kind.OP, "-", file, line));
                i++;
                continue;
            }
            if (isWordChar(c)) {
                int j = i;
                while (j < n && isWordChar(s.charAt(j))) {
                    j++;
                }
                // 소수점 숫자 1.5
                String w = s.substring(i, j);
                if (w.chars().allMatch(Character::isDigit) && j + 1 < n && s.charAt(j) == '.' && Character.isDigit(s.charAt(j + 1))) {
                    int k = j + 1;
                    while (k < n && Character.isDigit(s.charAt(k))) {
                        k++;
                    }
                    toks.add(new Token(Token.Kind.NUMBER, s.substring(i, k), file, line));
                    i = k;
                    continue;
                }
                if (w.chars().allMatch(Character::isDigit)) {
                    toks.add(new Token(Token.Kind.NUMBER, w, file, line));
                } else {
                    toks.add(new Token(Token.Kind.WORD, w.toUpperCase(Locale.ROOT), file, line));
                }
                i = j;
                continue;
            }
            problems.add(file + ":" + line + " unexpected character '" + c + "'");
            i++;
        }
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '-' || c == '_';
    }

    private static boolean isPicContext(List<Token> toks) {
        if (toks.isEmpty()) {
            return false;
        }
        Token last = toks.get(toks.size() - 1);
        if (last.is("PIC") || last.is("PICTURE")) {
            return true;
        }
        return last.is("IS") && toks.size() >= 2 && (toks.get(toks.size() - 2).is("PIC") || toks.get(toks.size() - 2).is("PICTURE"));
    }
}
