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
 * COPY 문은 COPYBOOK 토큰으로 펼친다. REPLACING 은 COPYBOOK 의 논리 줄(8~72열, 연속 줄을 합친 뒤)을
 * 텍스트 단어 단위로 바꾼 뒤 토큰화한다 (RT-39, docs/spec/runtime-rules.md).
 */
public final class Lexer {
    private final List<Path> copyDirs;
    private final List<Token> out = new ArrayList<>();
    private final Set<String> copybooks = new LinkedHashSet<>();
    private final java.util.Map<String, Path> copybookPaths = new java.util.LinkedHashMap<>();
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

    /** 실제로 읽은 카피북 파일 (이름 → 경로). 증거 스냅샷이 해시를 남긴다. */
    public java.util.Map<String, Path> copybookPaths() {
        return copybookPaths;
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
                int replacingAt = -1;
                while (j < toks.size() && toks.get(j).kind() != Token.Kind.PERIOD) {
                    if (replacingAt < 0 && toks.get(j).is("REPLACING")) {
                        replacingAt = j;
                    }
                    j++;
                }
                List<Replacement> replacements = List.of();
                if (replacingAt >= 0) {
                    replacements = parseReplacing(toks.subList(replacingAt + 1, j));
                    if (replacements == null) {
                        problems.add(t.where() + " COPY " + name + " REPLACING operands are not understood");
                        replacements = List.of();
                    }
                }
                Path book = findCopybook(name);
                if (book == null) {
                    problems.add(t.where() + " copybook not found: " + name);
                } else if (depth > 10) {
                    problems.add(t.where() + " COPY nesting too deep: " + name);
                } else {
                    copybooks.add(name);
                    copybookPaths.putIfAbsent(name, book);
                    List<Token> inner = lexText(Files.readString(book, StandardCharsets.ISO_8859_1), book.getFileName().toString(), false, replacements);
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

    // ================================================================ COPY REPLACING

    /** REPLACING 한 쌍. from 은 비교 키(텍스트 단어) 목록, to 는 그 자리에 쓸 원문. mode: FULL / LEADING / TRAILING. */
    record Replacement(List<String> from, String to, String mode) {
    }

    /** REPLACING 뒤 토큰(마침표 앞까지)을 쌍으로 읽는다. 이해할 수 없으면 null. */
    static List<Replacement> parseReplacing(List<Token> ops) {
        List<Replacement> out = new ArrayList<>();
        int[] k = {0};
        while (k[0] < ops.size()) {
            String mode = "FULL";
            if (ops.get(k[0]).is("LEADING") || ops.get(k[0]).is("TRAILING")) {
                mode = ops.get(k[0]).text();
                k[0]++;
            }
            List<Token> from = operand(ops, k);
            if (from == null || from.isEmpty() || k[0] >= ops.size() || !ops.get(k[0]).is("BY")) {
                return null;
            }
            k[0]++;
            List<Token> to = operand(ops, k);
            if (to == null) {
                return null;
            }
            if (!mode.equals("FULL") && (from.size() != 1 || from.get(0).kind() != Token.Kind.WORD)) {
                return null; // LEADING/TRAILING 은 단어 하나만 받는다
            }
            List<String> keys = new ArrayList<>();
            for (Token f : from) {
                keys.add(key(f));
            }
            StringBuilder text = new StringBuilder();
            for (Token x : to) {
                if (text.length() > 0) {
                    text.append(' ');
                }
                text.append(source(x));
            }
            out.add(new Replacement(keys, text.toString(), mode));
        }
        return out;
    }

    /** 피연산자 하나: ==의사 텍스트== 또는 단어·리터럴·숫자 하나. */
    private static List<Token> operand(List<Token> ops, int[] k) {
        if (k[0] + 1 < ops.size() && ops.get(k[0]).isOp("=") && ops.get(k[0] + 1).isOp("=")) {
            int a = k[0] + 2;
            for (int b = a; b + 1 < ops.size(); b++) {
                if (ops.get(b).isOp("=") && ops.get(b + 1).isOp("=")) {
                    k[0] = b + 2;
                    return new ArrayList<>(ops.subList(a, b));
                }
            }
            return null;
        }
        if (k[0] >= ops.size()) {
            return null;
        }
        Token t = ops.get(k[0]++);
        return t.kind() == Token.Kind.WORD || t.kind() == Token.Kind.STRING || t.kind() == Token.Kind.NUMBER ? List.of(t) : null;
    }

    private static String key(Token t) {
        return t.kind() == Token.Kind.STRING ? "'" + t.text() + "'" : t.text().toUpperCase(Locale.ROOT);
    }

    private static String source(Token t) {
        return t.kind() == Token.Kind.STRING ? "'" + t.text().replace("'", "''") + "'" : t.text();
    }

    /** 한 줄 안의 텍스트 단어: [시작, 끝) 과 비교 키. */
    private record Word(int start, int end, String key, boolean isWord) {
    }

    /**
     * 논리 줄을 텍스트 단어로 나눈다. 리터럴, COBOL 단어(영숫자·하이픈·밑줄), PIC 문자열, 소수, 구두점(** >= <= 는 한 단어).
     * 공백·쉼표·세미콜론은 구분자다. 'X'-CLE 처럼 리터럴 바로 뒤에 붙은 -CLE 는 별개의 단어가 되어,
     * 리터럴을 바꾸면 BASEB-CLE 로 이어진다 (GnuCOBOL 3.1.2 가 같은 원문을 받아들임: taxe-fonciere EFITA3B8).
     */
    private static List<Word> words(String s) {
        List<Word> w = new ArrayList<>();
        int n = s.length();
        int i = 0;
        boolean pic = false;
        while (i < n) {
            char c = s.charAt(i);
            if (c == ' ' || c == ',' || c == ';') {
                i++;
                continue;
            }
            int j;
            if (pic) {
                j = i;
                while (j < n && s.charAt(j) != ' ') {
                    j++;
                }
                if (j - i > 1 && s.charAt(j - 1) == '.') {
                    j--;
                }
                String run = s.substring(i, j).toUpperCase(Locale.ROOT);
                w.add(new Word(i, j, run, true));
                pic = run.equals("IS"); // PIC IS X(2)
                i = j;
                continue;
            }
            if (c == '\'' || c == '"') {
                StringBuilder lit = new StringBuilder();
                j = i + 1;
                while (j < n) {
                    char d = s.charAt(j);
                    if (d == c) {
                        if (j + 1 < n && s.charAt(j + 1) == c) {
                            lit.append(c);
                            j += 2;
                            continue;
                        }
                        j++;
                        break;
                    }
                    lit.append(d);
                    j++;
                }
                w.add(new Word(i, j, "'" + lit + "'", false));
                i = j;
                continue;
            }
            if (Character.isLetterOrDigit(c) || c == '-' || c == '_') {
                j = i;
                while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '-' || s.charAt(j) == '_')) {
                    j++;
                }
                String word = s.substring(i, j);
                if (word.chars().allMatch(Character::isDigit) && j + 1 < n && s.charAt(j) == '.' && Character.isDigit(s.charAt(j + 1))) {
                    j++;
                    while (j < n && Character.isDigit(s.charAt(j))) {
                        j++;
                    }
                }
                String up = s.substring(i, j).toUpperCase(Locale.ROOT);
                w.add(new Word(i, j, up, true));
                pic = up.equals("PIC") || up.equals("PICTURE");
                i = j;
                continue;
            }
            j = i + 1;
            if (j < n && ((c == '*' && s.charAt(j) == '*') || ((c == '>' || c == '<') && s.charAt(j) == '='))) {
                j++;
            }
            w.add(new Word(i, j, s.substring(i, j), false));
            i = j;
        }
        return w;
    }

    /** 한 논리 줄에 REPLACING 을 적용한다. 바뀐 결과는 다시 비교하지 않는다. */
    static String applyReplacing(String line, List<Replacement> reps) {
        if (reps.isEmpty()) {
            return line;
        }
        List<Word> ws = words(line);
        StringBuilder out = new StringBuilder();
        int copied = 0;
        int i = 0;
        while (i < ws.size()) {
            boolean done = false;
            for (Replacement r : reps) {
                if (r.mode().equals("FULL")) {
                    int k = r.from().size();
                    if (i + k > ws.size()) {
                        continue;
                    }
                    boolean match = true;
                    for (int x = 0; x < k && match; x++) {
                        match = ws.get(i + x).key().equals(r.from().get(x));
                    }
                    if (match) {
                        out.append(line, copied, ws.get(i).start()).append(r.to());
                        copied = ws.get(i + k - 1).end();
                        i += k;
                        done = true;
                        break;
                    }
                } else {
                    Word w = ws.get(i);
                    String f = r.from().get(0);
                    if (w.isWord() && w.key().length() > f.length()) {
                        if (r.mode().equals("LEADING") && w.key().startsWith(f)) {
                            out.append(line, copied, w.start()).append(r.to());
                            copied = w.start() + f.length();
                        } else if (r.mode().equals("TRAILING") && w.key().endsWith(f)) {
                            out.append(line, copied, w.end() - f.length()).append(r.to());
                            copied = w.end();
                        } else {
                            continue;
                        }
                        i++;
                        done = true;
                        break;
                    }
                }
            }
            if (!done) {
                i++;
            }
        }
        out.append(line, copied, line.length());
        return out.toString();
    }

    List<Token> lexText(String text, String file, boolean countLines) {
        return lexText(text, file, countLines, List.of());
    }

    /** 표시 영역을 처리해 논리 줄(파일, 줄번호, 8~72열 텍스트)을 만든 뒤 (REPLACING 을 적용하고) 토큰화. */
    List<Token> lexText(String text, String file, boolean countLines, List<Replacement> replacements) {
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
            tokenizeLine(applyReplacing(codes.get(i), replacements), file, lineNos.get(i), toks);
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
                if (pic.equalsIgnoreCase("IS")) {
                    // PICTURE IS 999V99: IS 는 낱말로 두고 다음 덩어리를 PIC 문자열로 읽는다
                    toks.add(new Token(Token.Kind.WORD, "IS", file, line));
                    i = j;
                    continue;
                }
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
            // 쉼표 바로 뒤의 부호 붙은 숫자는 부호 있는 리터럴이다: FUNCTION MOD(11, -5) (RT-36).
            // 쉼표를 공백처럼 버리면 '11 - 5' 한 식으로 읽히기 때문에, 이 경우만 부호를 숫자에 붙인다.
            if ((c == '-' || c == '+') && i + 1 < n && Character.isDigit(s.charAt(i + 1)) && prevNonSpace(s, i) == ',') {
                int j = i + 1;
                while (j < n && Character.isDigit(s.charAt(j))) {
                    j++;
                }
                if (j + 1 < n && s.charAt(j) == '.' && Character.isDigit(s.charAt(j + 1))) {
                    j++;
                    while (j < n && Character.isDigit(s.charAt(j))) {
                        j++;
                    }
                }
                toks.add(new Token(Token.Kind.NUMBER, (c == '-' ? "-" : "") + s.substring(i + 1, j), file, line));
                i = j;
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

    private static char prevNonSpace(String s, int i) {
        for (int k = i - 1; k >= 0; k--) {
            if (s.charAt(k) != ' ') {
                return s.charAt(k);
            }
        }
        return ' ';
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
