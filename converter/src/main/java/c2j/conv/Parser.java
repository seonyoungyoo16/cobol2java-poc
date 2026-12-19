package c2j.conv;

import c2j.conv.Ast.*;
import c2j.conv.CobolProgramModel.FileDef;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 토큰 → CobolProgramModel. 문장 하나가 실패해도 진단을 남기고 다음 문장부터 계속한다. */
public final class Parser {
    static final Set<String> VERBS = Set.of("ACCEPT", "ADD", "ALTER", "CALL", "CANCEL", "CLOSE", "COMPUTE", "CONTINUE",
            "DELETE", "DISPLAY", "DIVIDE", "EVALUATE", "EXEC", "EXIT", "GENERATE", "GO", "GOBACK", "IF", "INITIALIZE",
            "INITIATE", "INSPECT", "MERGE", "MOVE", "MULTIPLY", "OPEN", "PERFORM", "READ", "RELEASE", "RETURN",
            "REWRITE", "SEARCH", "SET", "SORT", "START", "STOP", "STRING", "SUBTRACT", "TERMINATE", "UNSTRING",
            "WRITE", "ENTRY", "NEXT", "XML", "JSON");

    static final Set<String> FIGURATIVE = Set.of("SPACE", "SPACES", "ZERO", "ZEROS", "ZEROES", "HIGH-VALUE",
            "HIGH-VALUES", "LOW-VALUE", "LOW-VALUES", "QUOTE", "QUOTES", "NULL", "NULLS");

    static final class ParseError extends RuntimeException {
        final Token at;

        ParseError(Token at, String msg) {
            super(msg);
            this.at = at;
        }
    }

    private final List<Token> t;
    private int p;
    private final CobolProgramModel m = new CobolProgramModel();
    private final Map<String, List<DataItem>> byName = new HashMap<>();
    private Expr lastSubject;
    private String lastOp;

    public Parser(List<Token> tokens) {
        this.t = tokens;
    }

    public static CobolProgramModel parse(Lexer lexer, String sourceFile) {
        return parse(lexer, sourceFile, CompileOptions.DEFAULT);
    }

    /** 컴파일 옵션을 적용해 파싱한다: BINSIZE 는 레이아웃, ARITH 는 자릿수 한도 (docs/spec/compile-options.md). */
    public static CobolProgramModel parse(Lexer lexer, String sourceFile, CompileOptions options) {
        Parser ps = new Parser(lexer.tokens());
        ps.m.options = options;
        ps.m.sourceFile = sourceFile;
        ps.m.sourceLines = lexer.sourceLines();
        ps.m.copybooks.addAll(lexer.copybooks());
        for (String prob : lexer.problems()) {
            ps.m.diagnostics.add(new CobolProgramModel.Diagnostic(prob.split(" ")[0], "SOURCE", prob));
        }
        for (Token k : lexer.tokens()) {
            if (k.kind() == Token.Kind.NUMBER) {
                int digits = (int) k.text().chars().filter(Character::isDigit).count();
                if (digits > options.maxDigits()) {
                    ps.m.diag(k, "ARITH", "numeric literal has " + digits + " digits; ARITH=" + options.get("ARITH")
                            + " allows " + options.maxDigits());
                }
            }
        }
        ps.parseProgram();
        return ps.m;
    }

    // ================================================================ 토큰 도우미

    private Token peek() {
        return t.get(Math.min(p, t.size() - 1));
    }

    private Token peek(int k) {
        return t.get(Math.min(p + k, t.size() - 1));
    }

    private Token next() {
        Token k = peek();
        if (p < t.size() - 1) {
            p++;
        }
        return k;
    }

    private boolean atEof() {
        return peek().kind() == Token.Kind.EOF;
    }

    private boolean accept(String word) {
        if (peek().is(word)) {
            p++;
            return true;
        }
        return false;
    }

    private void expect(String word) {
        if (!accept(word)) {
            throw new ParseError(peek(), "expected " + word + " but found " + peek().text());
        }
    }

    private boolean acceptPeriod() {
        if (peek().kind() == Token.Kind.PERIOD) {
            p++;
            return true;
        }
        return false;
    }

    private boolean isDivision(String name) {
        return peek().is(name) && peek(1).is("DIVISION");
    }

    // ================================================================ 프로그램

    private void parseProgram() {
        while (!atEof() && !isDivision("IDENTIFICATION") && !isDivision("ID")) {
            next();
        }
        while (!atEof() && !peek().is("PROGRAM-ID")) {
            next();
        }
        expect("PROGRAM-ID");
        acceptPeriod();
        Token id = next();
        m.programId = id.text();
        while (!atEof() && !isDivision("ENVIRONMENT") && !isDivision("DATA") && !isDivision("PROCEDURE")) {
            next();
        }
        if (isDivision("ENVIRONMENT")) {
            parseEnvironment();
        }
        if (isDivision("DATA")) {
            parseData();
        }
        if (isDivision("PROCEDURE")) {
            parseProcedure();
        }
    }

    // ================================================================ ENVIRONMENT

    private void parseEnvironment() {
        next();
        next();
        acceptPeriod();
        java.util.Set<String> ebcdicAlphabets = new java.util.HashSet<>();
        String collating = null;
        while (!atEof() && !isDivision("DATA") && !isDivision("PROCEDURE")) {
            if (peek().is("SELECT")) {
                parseSelect();
            } else if (peek().is("ALPHABET")) {
                next();
                String name = next().text();
                accept("IS");
                if (peek().is("EBCDIC")) {
                    ebcdicAlphabets.add(name);
                }
            } else if (CHANNEL.matcher(peek().text()).matches() && peek(1).is("IS") && peek(2).kind() == Token.Kind.WORD) {
                // SPECIAL-NAMES: C01 IS TOP-OF-PAGE (인쇄 채널·CSP 니모닉)
                String function = next().text().toUpperCase();
                next();
                m.mnemonics.put(next().text(), function);
            } else if (peek().is("COLLATING") && peek(1).is("SEQUENCE")) {
                next();
                next();
                accept("IS");
                collating = next().text();
            } else {
                next();
            }
        }
        if (collating != null) {
            if (ebcdicAlphabets.contains(collating) || collating.equals("EBCDIC")) {
                m.collateEbcdic = true;
            } else if (!collating.equals("NATIVE") && !collating.equals("STANDARD-1")) {
                m.diag(peek(), "COLLATE", "PROGRAM COLLATING SEQUENCE " + collating + " (only EBCDIC alphabets are supported)");
            }
        }
    }

    /** 인쇄 채널(C01~C12)과 CSP: SPECIAL-NAMES 에서 ADVANCING 니모닉으로 이름 붙일 수 있는 기능 이름. */
    private static final java.util.regex.Pattern CHANNEL = java.util.regex.Pattern.compile("(?i)C(0[1-9]|1[0-2])|CSP");

    private void parseSelect() {
        Token at = next();
        boolean optional = accept("OPTIONAL");
        FileDef f = new FileDef(next().text());
        f.at = at;
        f.optional = optional;
        m.files.put(f.name, f);
        while (!atEof() && peek().kind() != Token.Kind.PERIOD) {
            if (accept("ASSIGN")) {
                accept("TO");
                accept("USING");
                Token a = next();
                f.assign = a.text();
            } else if (accept("ORGANIZATION")) {
                accept("IS");
                f.organization = readOrganization();
            } else if (peek().is("LINE") && peek(1).is("SEQUENTIAL")) {
                f.organization = readOrganization();
            } else if (accept("ACCESS")) {
                accept("MODE");
                accept("IS");
                f.access = next().text();
            } else if (peek().is("ALTERNATE")) {
                next();
                accept("RECORD");
                expect("KEY");
                accept("IS");
                f.alternateKeys.add(next().text());
                boolean dup = false;
                if (accept("WITH")) {
                    expect("DUPLICATES");
                    dup = true;
                } else if (accept("DUPLICATES")) {
                    dup = true;
                }
                f.alternateDuplicates.add(dup);
            } else if (peek().is("RECORD") && (peek(1).is("KEY") || peek(2).is("KEY"))) {
                next();
                accept("KEY");
                accept("IS");
                f.recordKey = next().text();
            } else if (accept("FILE")) {
                expect("STATUS");
                accept("IS");
                f.status = next().text();
            } else if (accept("STATUS")) {
                accept("IS");
                f.status = next().text();
            } else {
                next();
            }
        }
        acceptPeriod();
    }

    private String readOrganization() {
        if (accept("LINE")) {
            expect("SEQUENTIAL");
            return "LINE SEQUENTIAL";
        }
        if (accept("RECORD")) {
            accept("BINARY");
            expect("SEQUENTIAL");
            return "SEQUENTIAL";
        }
        return next().text();
    }

    // ================================================================ DATA

    private void parseData() {
        next();
        next();
        acceptPeriod();
        while (!atEof() && !isDivision("PROCEDURE")) {
            if (peek().is("FILE") && peek(1).is("SECTION")) {
                next();
                next();
                acceptPeriod();
                while (peek().is("FD") || peek().is("SD")) {
                    parseFd();
                }
            } else if (peek().is("WORKING-STORAGE") && peek(1).is("SECTION")) {
                next();
                next();
                acceptPeriod();
                parseEntries(DataItem.Section.WORKING, null);
            } else if (peek().is("LOCAL-STORAGE") && peek(1).is("SECTION")) {
                next();
                next();
                acceptPeriod();
                parseEntries(DataItem.Section.LOCAL, null);
            } else if (peek().is("LINKAGE") && peek(1).is("SECTION")) {
                next();
                next();
                acceptPeriod();
                parseEntries(DataItem.Section.LINKAGE, null);
            } else {
                Token k = next();
                if (k.kind() == Token.Kind.WORD && peek().is("SECTION")) {
                    m.diag(k, "DATA-SECTION", k.text() + " SECTION is not supported");
                }
            }
        }
    }

    private void parseFd() {
        Token fdTok = next();
        if (fdTok.is("SD")) {
            m.diag(fdTok, "SORT", "SD (sort file) is not supported");
        }
        String name = next().text();
        FileDef f = m.files.get(name);
        if (f == null) {
            m.diag(fdTok, "FD", "FD without SELECT: " + name);
            f = new FileDef(name);
            m.files.put(name, f);
        }
        while (!atEof() && peek().kind() != Token.Kind.PERIOD) {
            Token t = next();
            if (t.is("EXTERNAL")) {
                f.external = true;
            } else if (t.is("LINAGE")) {
                // LINAGE 파일은 GnuCOBOL 이 쪽 번호·LINAGE-COUNTER·END-OF-PAGE 로 ADVANCING 을 달리 쓴다: 아직 변환하지 않는다
                m.diag(t, "LINAGE", "FD " + name + " LINAGE is not supported");
            } else if (t.is("RECORD") && (peek().is("CONTAINS") || peek().kind() == Token.Kind.NUMBER)) {
                // RECORD CONTAINS [n TO] m CHARACTERS: 레코드 길이 범위 (최소와 최대가 다르면 가변 길이 형식)
                accept("CONTAINS");
                int first = Integer.parseInt(next().text());
                if (accept("TO")) {
                    f.minLength = first;
                    f.maxLength = Integer.parseInt(next().text());
                } else {
                    f.maxLength = first;
                }
                accept("CHARACTERS");
            } else if (t.is("VARYING")) {
                // RECORD IS VARYING IN SIZE [FROM n] [TO m] [CHARACTERS] [DEPENDING ON 항목]
                f.varying = true;
                accept("IN");
                accept("SIZE");
                if (accept("FROM")) {
                    f.minLength = Integer.parseInt(next().text());
                }
                if (accept("TO")) {
                    f.maxLength = Integer.parseInt(next().text());
                }
                accept("CHARACTERS");
                if (accept("DEPENDING")) {
                    accept("ON");
                    f.dependingOn = next().text();
                }
            }
        }
        acceptPeriod();
        parseEntries(DataItem.Section.FILE, f);
    }

    private void parseEntries(DataItem.Section section, FileDef fd) {
        Deque<DataItem> stack = new ArrayDeque<>();
        DataItem lastNon88 = null;
        List<DataItem> roots = new ArrayList<>();
        while (peek().kind() == Token.Kind.NUMBER) {
            Token levelTok = next();
            int level = Integer.parseInt(levelTok.text());
            String name = null;
            if (peek().kind() == Token.Kind.WORD && !isClauseWord(peek().text())) {
                name = next().text();
                if (name.equals("FILLER")) {
                    name = null;
                }
            }
            DataItem d = new DataItem(level, name, levelTok, section);
            parseClauses(d);
            acceptPeriod();
            if (d.pic != null && d.pic.scaled()) {
                // GnuCOBOL 3.1.2 실측: PACKED-DECIMAL 의 P 항목은 MOVE·DISPLAY 가 틀린 자리를 낸다. 편집 PICTURE 의 P 는 다루지 않는다
                if (!d.pic.isNumeric()) {
                    m.diag(levelTok, "PIC-P", "PICTURE " + d.pic.text() + ": scaling symbol P in an edited picture is not supported");
                } else if (d.usage == DataItem.Usage.PACKED) {
                    m.diag(levelTok, "PIC-P", "PICTURE " + d.pic.text() + " PACKED-DECIMAL: scaling symbol P is not supported");
                }
            }
            if (name != null) {
                byName.computeIfAbsent(name, k -> new ArrayList<>()).add(d);
            }
            if (level == 88) {
                if (name == null) {
                    // 조건 이름이 없는 88 (예: 이름 자리에 리터럴이 온 경우) — 생성기에 넘기지 않는다
                    m.diag(levelTok, "88", "condition name expected");
                    continue;
                }
                if (lastNon88 == null) {
                    m.diag(levelTok, "DATA", "88 without parent");
                } else {
                    d.parent = lastNon88;
                    lastNon88.conditions.add(d);
                }
                continue;
            }
            if (level == 66) {
                m.diag(levelTok, "RENAMES", "66 RENAMES is not supported");
                continue;
            }
            if (level == 1 || level == 77) {
                stack.clear();
                roots.add(d);
            } else {
                while (!stack.isEmpty() && stack.peek().level >= level) {
                    stack.pop();
                }
                if (stack.isEmpty()) {
                    m.diag(levelTok, "DATA", "level " + level + " without 01 parent");
                    roots.add(d);
                } else {
                    d.parent = stack.peek();
                    stack.peek().children.add(d);
                }
            }
            stack.push(d);
            lastNon88 = d;
        }
        for (DataItem r : roots) {
            if (r.redefinesName != null && (r.level == 1 || r.level == 77)) {
                DataItem target = resolveSibling(roots, r, r.redefinesName);
                r.redefines = target;
            }
            layout(r, 0, roots);
            if (fd != null) {
                r.fileName = fd.name;
                fd.records.add(r);
                fd.recordLength = Math.max(fd.recordLength, r.length);
            }
            m.roots.add(r);
        }
        for (DataItem r : roots) {
            DataItem storage = r;
            if (fd != null) {
                storage = fd.records.get(0);
            } else if (r.redefines != null) {
                storage = r.redefines.storageRoot != null ? r.redefines.storageRoot : r.redefines;
            }
            assignStorage(r, storage);
        }
    }

    private DataItem resolveSibling(List<DataItem> siblings, DataItem self, String name) {
        DataItem found = null;
        for (DataItem s : siblings) {
            if (s == self) {
                break;
            }
            if (name.equals(s.name)) {
                found = s;
            }
        }
        if (found == null) {
            m.diag(self.at, "REDEFINES", "REDEFINES target not found: " + name);
        }
        return found;
    }

    private void assignStorage(DataItem d, DataItem storage) {
        d.storageRoot = storage;
        for (DataItem c : d.children) {
            assignStorage(c, storage);
        }
    }

    /**
     * 특수 레지스터 RETURN-CODE (RT-32). 선언하지 않아도 쓸 수 있는 S9(9) BINARY 항목이다.
     * 실행 단위 전체가 한 값을 나눠 쓰고(피호출 프로그램이 바꾸면 호출자도 본다), 프로그램이 끝나면 종료 코드가 된다.
     * 같은 이름을 직접 선언한 프로그램은 그 선언을 따른다.
     */
    private void declareReturnCode() {
        if (byName.containsKey(DataItem.RETURN_CODE)) {
            return;
        }
        DataItem d = new DataItem(1, DataItem.RETURN_CODE, peek(), DataItem.Section.WORKING);
        d.pic = Pic.parse("S9(9)");
        d.usage = DataItem.Usage.BINARY;
        d.special = true;
        layout(d, 0, List.of(d));
        assignStorage(d, d);
        byName.computeIfAbsent(d.name, k -> new ArrayList<>()).add(d);
        m.roots.add(d);
    }

    private void layout(DataItem d, int off, List<DataItem> siblings) {
        d.offset = off;
        if (d.isElementary()) {
            d.length = elementarySize(d);
            return;
        }
        int cur = off;
        int end = off;
        for (DataItem c : d.children) {
            if (c.redefinesName != null) {
                DataItem target = resolveSibling(d.children, c, c.redefinesName);
                c.redefines = target;
                int base = target == null ? cur : target.offset;
                layout(c, base, d.children);
                end = Math.max(end, base + c.length * c.occurs);
            } else {
                layout(c, cur, d.children);
                cur += c.length * c.occurs;
                end = Math.max(end, cur);
            }
        }
        d.length = end - off;
    }

    private int elementarySize(DataItem d) {
        if (d.pic == null) {
            return switch (d.usage) {
                case INDEX -> 4;
                case POINTER -> 8;
                case FLOAT -> 8;
                default -> {
                    m.diag(d.at, "DATA", "elementary item without PICTURE: " + d.displayName());
                    yield 0;
                }
            };
        }
        return switch (d.usage) {
            case BINARY, COMP5 -> d.pic.digits() <= 2 && m.options.binaryOneByte() ? 1
                    : d.pic.digits() <= 4 ? 2 : d.pic.digits() <= 9 ? 4 : 8;
            case PACKED -> d.pic.digits() / 2 + 1;
            default -> d.pic.displayLength() + (d.signSeparate ? 1 : 0);
        };
    }

    private static boolean isClauseWord(String w) {
        return switch (w) {
            case "PIC", "PICTURE", "REDEFINES", "VALUE", "VALUES", "USAGE", "OCCURS", "COMP", "COMP-3", "COMP-4",
                 "COMP-5", "COMP-1", "COMP-2", "COMPUTATIONAL", "COMPUTATIONAL-3", "COMPUTATIONAL-4",
                 "COMPUTATIONAL-5", "BINARY", "PACKED-DECIMAL", "DISPLAY", "INDEX", "POINTER", "SIGN", "JUSTIFIED",
                 "JUST", "BLANK", "SYNC", "SYNCHRONIZED", "GLOBAL", "EXTERNAL", "RENAMES" -> true;
            default -> false;
        };
    }

    private void parseClauses(DataItem d) {
        while (!atEof() && peek().kind() != Token.Kind.PERIOD) {
            Token k = peek();
            if (accept("REDEFINES")) {
                d.redefinesName = next().text();
            } else if (accept("PIC") || accept("PICTURE")) {
                accept("IS");
                Token pic = next();
                d.pic = Pic.parse(pic.text());
                if (d.pic.digits() > m.options.maxDigits()) {
                    m.diag(pic, "ARITH", "PICTURE " + pic.text() + " has " + d.pic.digits() + " digits; ARITH="
                            + m.options.get("ARITH") + " allows " + m.options.maxDigits());
                }
                if (d.pic.category() == Pic.Category.NUMERIC_EDITED || d.pic.category() == Pic.Category.ALPHANUMERIC_EDITED) {
                    d.usage = DataItem.Usage.DISPLAY;
                }
            } else if (accept("USAGE")) {
                accept("IS");
                d.usage = usageOf(next());
            } else if (k.kind() == Token.Kind.WORD && isUsageWord(k.text())) {
                d.usage = usageOf(next());
            } else if (accept("VALUE") || accept("VALUES")) {
                accept("IS");
                accept("ARE");
                if (d.level == 88) {
                    while (startsLiteral(peek())) {
                        Object lo = parseLiteralValue();
                        Object hi = null;
                        if (accept("THRU") || accept("THROUGH")) {
                            hi = parseLiteralValue();
                        }
                        d.conditionValues.add(new Object[]{lo, hi});
                    }
                } else {
                    d.value = parseLiteralValue();
                }
            } else if (accept("OCCURS")) {
                d.hasOccurs = true;
                Token n = next();
                d.occurs = Integer.parseInt(n.text());
                if (accept("TO")) {
                    d.occurs = Integer.parseInt(next().text());
                }
                accept("TIMES");
                if (accept("DEPENDING")) {
                    accept("ON");
                    next();
                    d.occursDepending = true;
                }
                // docs/spec/occurs.md OC-01, OC-02
                if (d.level == 1 || d.level == 77 || d.level == 66) {
                    m.diag(n, "OCCURS", "OCCURS is not allowed on level " + d.level + ": " + d.displayName());
                }
                if (d.occurs < 1) {
                    m.diag(n, "OCCURS", "OCCURS count must be greater than zero: " + d.displayName());
                }
                while (peek().is("ASCENDING") || peek().is("DESCENDING") || peek().is("INDEXED")) {
                    next();
                    accept("KEY");
                    accept("BY");
                    accept("IS");
                    while (peek().kind() == Token.Kind.WORD && !isClauseWord(peek().text())
                            && !peek().is("ASCENDING") && !peek().is("DESCENDING") && !peek().is("INDEXED")) {
                        next();
                    }
                }
            } else if (accept("SIGN")) {
                accept("IS");
                next();
                if (accept("SEPARATE")) {
                    accept("CHARACTER");
                    d.signSeparate = true;
                }
            } else if (accept("JUSTIFIED") || accept("JUST")) {
                accept("RIGHT");
                d.justified = true;
            } else if (accept("BLANK")) {
                accept("WHEN");
                next();
            } else if (accept("SYNC") || accept("SYNCHRONIZED")) {
                if (peek().is("LEFT") || peek().is("RIGHT")) {
                    next();
                }
            } else if (accept("GLOBAL")) {
                // 중첩 프로그램이 없으므로 효과 없음
            } else if (peek().is("EXTERNAL")) {
                Token x = next();
                if (d.level != 1 && d.level != 77) {
                    m.diag(x, "EXTERNAL", "EXTERNAL is only allowed on level 01/77");
                } else if (d.section != DataItem.Section.WORKING) {
                    m.diag(x, "EXTERNAL", "EXTERNAL is only supported in WORKING-STORAGE");
                } else {
                    d.external = true;
                }
            } else {
                m.diag(k, "DATA", "unknown data clause: " + k.text());
                next();
            }
        }
    }

    private static boolean isUsageWord(String w) {
        return switch (w) {
            case "COMP", "COMP-3", "COMP-4", "COMP-5", "COMP-1", "COMP-2", "COMPUTATIONAL", "COMPUTATIONAL-3",
                 "COMPUTATIONAL-4", "COMPUTATIONAL-5", "BINARY", "PACKED-DECIMAL", "DISPLAY", "INDEX", "POINTER" -> true;
            default -> false;
        };
    }

    private DataItem.Usage usageOf(Token k) {
        return switch (k.text()) {
            case "COMP", "COMP-4", "COMPUTATIONAL", "COMPUTATIONAL-4", "BINARY" -> DataItem.Usage.BINARY;
            case "COMP-5", "COMPUTATIONAL-5" -> DataItem.Usage.COMP5;
            case "COMP-3", "COMPUTATIONAL-3", "PACKED-DECIMAL" -> DataItem.Usage.PACKED;
            case "COMP-1", "COMP-2" -> {
                m.diag(k, "FLOAT", "floating point usage is not supported");
                yield DataItem.Usage.FLOAT;
            }
            case "INDEX" -> DataItem.Usage.INDEX;
            case "POINTER" -> DataItem.Usage.POINTER;
            default -> DataItem.Usage.DISPLAY;
        };
    }

    private boolean startsLiteral(Token k) {
        return k.kind() == Token.Kind.STRING || k.kind() == Token.Kind.NUMBER
                || (k.kind() == Token.Kind.OP && (k.text().equals("-") || k.text().equals("+")) && peek(1).kind() == Token.Kind.NUMBER)
                || (k.kind() == Token.Kind.WORD && (FIGURATIVE.contains(k.text()) || k.text().equals("ALL")));
    }

    /** VALUE 절 리터럴: Expr(NumLit/StrLit/Fig). */
    private Expr parseLiteralValue() {
        Token k = next();
        if (k.kind() == Token.Kind.STRING) {
            return new StrLit(k.text());
        }
        if (k.kind() == Token.Kind.NUMBER) {
            return new NumLit(k.text());
        }
        if (k.kind() == Token.Kind.OP && peek().kind() == Token.Kind.NUMBER) {
            return new NumLit((k.text().equals("-") ? "-" : "") + next().text());
        }
        if (k.is("ALL")) {
            return allLiteral(k);
        }
        if (k.kind() == Token.Kind.WORD && FIGURATIVE.contains(k.text())) {
            return new Fig(figName(k.text()));
        }
        throw new ParseError(k, "literal expected");
    }

    /** ALL 다음: 영숫자 리터럴이면 반복 리터럴, 표의 상수면 그 상수 (ALL SPACES = SPACES). ALL 은 이미 읽었다. */
    private Expr allLiteral(Token all) {
        Token v = next();
        if (v.kind() == Token.Kind.STRING && !v.text().isEmpty()) {
            return new AllLit(v.text());
        }
        if (v.kind() == Token.Kind.WORD && FIGURATIVE.contains(v.text())) {
            return new Fig(figName(v.text()));
        }
        m.diag(all, "ALL-LITERAL", "ALL must be followed by a nonnumeric literal or a figurative constant");
        return new Fig("SPACE");
    }

    private static String figName(String w) {
        return switch (w) {
            case "SPACE", "SPACES" -> "SPACE";
            case "ZERO", "ZEROS", "ZEROES" -> "ZERO";
            case "HIGH-VALUE", "HIGH-VALUES" -> "HIGH_VALUE";
            case "LOW-VALUE", "LOW-VALUES", "NULL", "NULLS" -> "LOW_VALUE";
            default -> "QUOTE";
        };
    }

    // ================================================================ PROCEDURE

    /** 절차부 문장(마침표까지) 번호와, 그 문장에 NEXT SENTENCE 가 있는지. */
    private int sentenceId;
    private boolean sentenceUsesNext;

    private void parseProcedure() {
        declareReturnCode();
        next();
        next();
        if (accept("USING")) {
            while (peek().kind() == Token.Kind.WORD && !peek().is("RETURNING")) {
                if (accept("BY")) {
                    next();
                    continue;
                }
                m.using.add(next().text());
            }
        }
        if (accept("RETURNING")) {
            m.diag(peek(), "RETURNING", "PROCEDURE DIVISION RETURNING is not supported");
            next();
        }
        acceptPeriod();
        if (accept("DECLARATIVES")) {
            m.diag(peek(), "DECLARATIVES", "DECLARATIVES are not supported");
            while (!atEof() && !(peek().is("END") && peek(1).is("DECLARATIVES"))) {
                next();
            }
            next();
            next();
            acceptPeriod();
        }
        String section = null;
        List<Stmt> current = m.mainBody;
        while (!atEof()) {
            Token k = peek();
            if (k.is("END") && peek(1).is("PROGRAM")) {
                break;
            }
            if ((k.kind() == Token.Kind.WORD || k.kind() == Token.Kind.NUMBER) && peek(1).is("SECTION")) {
                next();
                next();
                if (peek().kind() == Token.Kind.NUMBER) {
                    next();
                }
                acceptPeriod();
                section = k.text();
                m.sections.add(section);
                Paragraph para = new Paragraph(section, section, new ArrayList<>(), k);
                m.paragraphs.add(para);
                current = para.body();
                continue;
            }
            if ((k.kind() == Token.Kind.WORD && !VERBS.contains(k.text()) || k.kind() == Token.Kind.NUMBER)
                    && peek(1).kind() == Token.Kind.PERIOD) {
                next();
                next();
                Paragraph para = new Paragraph(k.text(), section, new ArrayList<>(), k);
                m.paragraphs.add(para);
                current = para.body();
                continue;
            }
            int before = p;
            sentenceId++;
            sentenceUsesNext = false;
            List<Stmt> stmts = parseStatements();
            if (sentenceUsesNext) {
                current.add(new Sentence(sentenceId, stmts, k));
            } else {
                current.addAll(stmts);
            }
            if (!acceptPeriod() && p == before) {
                m.diag(k, "SYNTAX", "unexpected token '" + k.text() + "'");
                next();
            }
        }
    }

    private List<Stmt> parseStatements() {
        List<Stmt> list = new ArrayList<>();
        while (peek().kind() == Token.Kind.WORD && VERBS.contains(peek().text())) {
            int start = p;
            try {
                list.add(parseStatement());
            } catch (ParseError e) {
                m.diag(e.at, "SYNTAX", e.getMessage() + " (statement at " + t.get(start).where() + ")");
                list.add(new Unsupported(t.get(start).text(), "syntax error: " + e.getMessage(), t.get(start)));
                if (p == start) {
                    p++;
                }
                while (!atEof() && peek().kind() != Token.Kind.PERIOD
                        && !(peek().kind() == Token.Kind.WORD && VERBS.contains(peek().text()))) {
                    p++;
                }
            }
        }
        return list;
    }

    private Stmt parseStatement() {
        Token v = next();
        m.countVerb(v.text());
        switch (v.text()) {
            case "MOVE":
                return parseMove(v);
            case "COMPUTE":
                return parseCompute(v);
            case "ADD":
            case "SUBTRACT":
            case "MULTIPLY":
            case "DIVIDE":
                return parseArith(v);
            case "IF":
                return parseIf(v);
            case "PERFORM":
                return parsePerform(v);
            case "DISPLAY":
                return parseDisplay(v);
            case "READ":
                return parseRead(v);
            case "WRITE":
            case "REWRITE":
                return parseWrite(v);
            case "OPEN":
                return parseOpen(v);
            case "CLOSE":
                return parseClose(v);
            case "STRING":
                return parseString(v);
            case "CONTINUE":
                return new Continue(v);
            case "EXIT":
                if (accept("PROGRAM")) {
                    return new Goback(false, v);
                }
                if (peek().is("PARAGRAPH") || peek().is("SECTION") || peek().is("PERFORM")) {
                    Token w = next();
                    return unsupported(v, "EXIT " + w.text() + " is not supported");
                }
                return new Exit(v);
            case "GOBACK":
                return new Goback(false, v);
            case "STOP":
                if (accept("RUN")) {
                    return new Goback(true, v);
                }
                next();
                return unsupported(v, "STOP literal is not supported");
            case "CALL":
                return parseCall(v);
            case "INITIALIZE":
                return parseInitialize(v);
            case "SET":
                return parseSet(v);
            case "EVALUATE":
                return parseEvaluate(v);
            case "EXEC":
                return parseExec(v);
            case "GO":
                return parseGoTo(v);
            case "NEXT":
                if (!accept("SENTENCE")) {
                    throw new ParseError(v, "SENTENCE expected after NEXT");
                }
                return nextSentence(v);
            default:
                skipStatementTail();
                return unsupported(v, v.text() + " is not supported yet");
        }
    }

    /** GO [TO] 문단 [OF 섹션] / GO [TO] 문단... DEPENDING ON 값. 대상 없는 GO TO(ALTER 용)는 미지원. */
    private Stmt parseGoTo(Token v) {
        accept("TO");
        List<String> targets = new ArrayList<>();
        while (!atEof() && (peek().kind() == Token.Kind.WORD || peek().kind() == Token.Kind.NUMBER)
                && !peek().is("DEPENDING") && !VERBS.contains(peek().text()) && !STOP_WORDS.contains(peek().text())) {
            targets.add(next().text());
            if (accept("OF") || accept("IN")) {
                next(); // 섹션 한정: 문단 이름은 프로그램 안에서 유일하다고 본다
            }
        }
        if (targets.isEmpty()) {
            skipStatementTail();
            return unsupported(v, "GO TO without a target (set by ALTER) is not supported");
        }
        Expr depending = null;
        if (accept("DEPENDING")) {
            accept("ON");
            depending = parseOperand();
        } else if (targets.size() > 1) {
            skipStatementTail();
            return unsupported(v, "GO TO with several targets needs DEPENDING ON");
        }
        m.usesGoTo = true;
        return new GoTo(targets, depending, v);
    }

    private Unsupported unsupported(Token v, String reason) {
        m.diag(v, v.text(), reason);
        return new Unsupported(v.text(), reason, v);
    }

    private static final Set<String> STOP_WORDS = Set.of("ELSE", "WHEN", "END-IF", "END-PERFORM", "END-READ",
            "END-EVALUATE", "END-WRITE", "END-REWRITE", "END-STRING", "END-COMPUTE", "END-ADD", "END-CALL",
            "INVALID", "NOT", "AT", "END", "ON");

    private void skipStatementTail() {
        while (!atEof() && peek().kind() != Token.Kind.PERIOD
                && !(peek().kind() == Token.Kind.WORD && (VERBS.contains(peek().text()) || STOP_WORDS.contains(peek().text())))) {
            if (peek().kind() == Token.Kind.WORD && peek().text().startsWith("END-")) {
                next();
                return;
            }
            next();
        }
        if (peek().kind() == Token.Kind.WORD && peek().text().startsWith("END-")
                && !STOP_WORDS.contains(peek().text())) {
            next();
        }
    }

    // ---------------------------------------------------------------- 개별 문장

    private Stmt parseMove(Token v) {
        if (accept("CORRESPONDING") || accept("CORR")) {
            skipStatementTail();
            return unsupported(v, "MOVE CORRESPONDING is not supported");
        }
        Expr src = parseOperand();
        expect("TO");
        List<Ref> targets = parseRefList();
        if (targets.isEmpty()) {
            throw new ParseError(peek(), "MOVE target expected");
        }
        return new Move(src, targets, v);
    }

    private List<Target> parseTargets() {
        List<Target> list = new ArrayList<>();
        while (isDataName(peek())) {
            Ref r = parseRef();
            boolean rounded = accept("ROUNDED");
            String mode = null;
            if (rounded && accept("MODE")) {
                accept("IS");
                Token m = next();
                if (!ROUNDING_MODES.contains(m.text())) {
                    throw new ParseError(m, "unknown ROUNDED MODE " + m.text());
                }
                mode = m.text();
            }
            list.add(new Target(r, rounded, mode));
        }
        return list;
    }

    private Stmt parseCompute(Token v) {
        List<Target> targets = parseTargets();
        if (!accept("EQUAL") && !(peek().isOp("=") && next() != null)) {
            throw new ParseError(peek(), "= expected in COMPUTE");
        }
        Expr e = parseExpr();
        SizeError size = sizeErrorPhrases(v);
        accept("END-COMPUTE");
        return new Compute(targets, e, size, v);
    }

    /** ROUNDED MODE IS 뒤에 올 수 있는 이름 (PROHIBITED 는 지원하지 않음). */
    static final Set<String> ROUNDING_MODES = Set.of("AWAY-FROM-ZERO", "NEAREST-AWAY-FROM-ZERO", "NEAREST-EVEN",
            "NEAREST-TOWARD-ZERO", "TOWARD-GREATER", "TOWARD-LESSER", "TRUNCATION");

    /** [ON] SIZE ERROR 문장들 / NOT [ON] SIZE ERROR 문장들. 둘 다 없으면 null. */
    private SizeError sizeErrorPhrases(Token v) {
        List<Stmt> on = null;
        List<Stmt> notOn = null;
        while (true) {
            int save = p;
            boolean not = accept("NOT");
            accept("ON");
            if (!accept("SIZE")) {
                p = save;
                return on == null && notOn == null ? null : new SizeError(on, notOn);
            }
            expect("ERROR");
            List<Stmt> body = parseStatements();
            if (not) {
                notOn = body;
            } else {
                on = body;
            }
        }
    }

    private Stmt parseArith(Token v) {
        String verb = v.text();
        if (accept("CORRESPONDING") || accept("CORR")) {
            skipStatementTail();
            return unsupported(v, verb + " CORRESPONDING is not supported");
        }
        List<Expr> operands = new ArrayList<>();
        while (startsOperand(peek())) {
            operands.add(parseOperand());
        }
        List<Target> targets = new ArrayList<>();
        List<Target> giving = new ArrayList<>();
        Expr byOrInto = null;
        String link = switch (verb) {
            case "ADD" -> "TO";
            case "SUBTRACT" -> "FROM";
            case "MULTIPLY" -> "BY";
            default -> peek().is("BY") ? "BY" : "INTO";
        };
        if (accept(link)) {
            if (!isDataName(peek())) {
                byOrInto = parseOperand();
            } else {
                targets = parseTargets();
            }
        }
        if (accept("GIVING")) {
            giving = parseTargets();
            if (byOrInto == null && targets.size() == 1) {
                byOrInto = targets.get(0).ref();
                targets = new ArrayList<>();
            }
        }
        if (verb.equals("DIVIDE") && link.equals("BY") && giving.isEmpty()) {
            throw new ParseError(v, "DIVIDE BY requires GIVING");
        }
        if (accept("REMAINDER")) {
            parseTargets();
            sizeErrorPhrases(v);
            accept("END-" + verb);
            return unsupported(v, "DIVIDE REMAINDER is not supported");
        }
        SizeError size = sizeErrorPhrases(v);
        accept("END-" + verb);
        String astVerb = verb.equals("DIVIDE") && link.equals("BY") ? "DIVIDE_BY" : verb;
        return new Arith(astVerb, operands, targets, giving, byOrInto, size, v);
    }

    private Stmt parseIf(Token v) {
        lastSubject = null;
        Cond c = parseCondition();
        accept("THEN");
        List<Stmt> then = parseIfBranch();
        List<Stmt> otherwise = new ArrayList<>();
        if (accept("ELSE")) {
            otherwise = parseIfBranch();
        }
        accept("END-IF");
        return new If(c, then, otherwise, v);
    }

    /** NEXT SENTENCE (RT-35): 지금 읽는 문장(마침표까지)을 Sentence 로 묶게 표시한다. */
    private Stmt nextSentence(Token at) {
        sentenceUsesNext = true;
        return new NextSentence(sentenceId, at);
    }

    private List<Stmt> parseIfBranch() {
        if (peek().is("NEXT") && peek(1).is("SENTENCE")) {
            Token k = next();
            next();
            m.countVerb("NEXT");
            List<Stmt> l = new ArrayList<>();
            l.add(nextSentence(k));
            return l;
        }
        return parseStatements();
    }

    private Stmt parsePerform(Token v) {
        Token k = peek();
        boolean outOfLine = false;
        if (k.kind() == Token.Kind.WORD && !Set.of("UNTIL", "VARYING", "WITH", "TEST", "FOREVER").contains(k.text())
                && !(isDataName(k) && peek(1).is("TIMES"))) {
            outOfLine = true;
        } else if (k.kind() == Token.Kind.NUMBER && !peek(1).is("TIMES")) {
            outOfLine = true;
        }
        String from = null;
        String thru = null;
        if (outOfLine) {
            from = next().text();
            if (accept("THRU") || accept("THROUGH")) {
                thru = next().text();
            }
        }
        Expr times = null;
        Cond until = null;
        boolean testAfter = false;
        Varying varying = null;
        if (startsOperand(peek()) && peek(1).is("TIMES") || peek().kind() == Token.Kind.NUMBER && peek(1).is("TIMES")) {
            times = parseOperand();
            expect("TIMES");
        } else {
            if (accept("WITH")) {
                expect("TEST");
                testAfter = next().is("AFTER");
            } else if (accept("TEST")) {
                testAfter = next().is("AFTER");
            }
            if (accept("VARYING")) {
                Ref var = parseRef();
                expect("FROM");
                Expr f = parseOperand();
                expect("BY");
                Expr by = parseOperand();
                varying = new Varying(var, f, by);
                expect("UNTIL");
                lastSubject = null;
                until = parseCondition();
                if (peek().is("AFTER")) {
                    skipStatementTail();
                    return unsupported(v, "PERFORM VARYING ... AFTER is not supported");
                }
            } else if (accept("UNTIL")) {
                lastSubject = null;
                until = parseCondition();
            } else if (accept("FOREVER")) {
                return unsupported(v, "PERFORM FOREVER is not supported");
            }
        }
        List<Stmt> body = null;
        if (!outOfLine) {
            body = parseStatements();
            expect("END-PERFORM");
        }
        return new Perform(from, thru, body, times, until, testAfter, varying, v);
    }

    private Stmt parseDisplay(Token v) {
        List<Expr> items = new ArrayList<>();
        while (startsOperand(peek())) {
            items.add(parseOperand());
        }
        boolean noAdv = false;
        while (true) {
            if (accept("UPON")) {
                next();
            } else if (accept("WITH")) {
                expect("NO");
                accept("ADVANCING");
                noAdv = true;
            } else if (accept("NO")) {
                accept("ADVANCING");
                noAdv = true;
            } else {
                break;
            }
        }
        accept("END-DISPLAY");
        if (noAdv) {
            return unsupported(v, "DISPLAY WITH NO ADVANCING is not supported");
        }
        return new Display(items, false, v);
    }

    private String fileName(Token k) {
        if (!m.files.containsKey(k.text())) {
            throw new ParseError(k, "unknown file " + k.text());
        }
        return k.text();
    }

    private Stmt parseRead(Token v) {
        String file = fileName(next());
        boolean nextRec = accept("NEXT");
        if (accept("PREVIOUS")) {
            return unsupported(v, "READ PREVIOUS is not supported");
        }
        accept("RECORD");
        Ref into = null;
        Ref key = null;
        if (accept("INTO")) {
            into = parseRef();
        }
        if (accept("WITH")) {
            accept("NO");
            expect("LOCK");
        }
        if (accept("KEY")) {
            accept("IS");
            key = parseRef();
        }
        List<Stmt> invalid = null;
        List<Stmt> notInvalid = null;
        List<Stmt> atEnd = null;
        List<Stmt> notAtEnd = null;
        while (true) {
            if (accept("INVALID")) {
                accept("KEY");
                invalid = parseStatements();
            } else if (peek().is("NOT") && peek(1).is("INVALID")) {
                next();
                next();
                accept("KEY");
                notInvalid = parseStatements();
            } else if (peek().is("AT") && peek(1).is("END") || peek().is("END") && !peek(1).is("PROGRAM")) {
                accept("AT");
                next();
                atEnd = parseStatements();
            } else if (peek().is("NOT") && (peek(1).is("AT") || peek(1).is("END"))) {
                next();
                accept("AT");
                expect("END");
                notAtEnd = parseStatements();
            } else {
                break;
            }
        }
        accept("END-READ");
        return new Read(file, nextRec, into, key, invalid, notInvalid, atEnd, notAtEnd, v);
    }

    private Stmt parseWrite(Token v) {
        Ref rec = parseRef();
        if (rec.item().fileName == null) {
            throw new ParseError(v, rec.item().displayName() + " is not a file record");
        }
        Expr from = null;
        if (accept("FROM")) {
            from = parseOperand();
        }
        Advancing adv = null;
        if (peek().is("AFTER") || peek().is("BEFORE")) {
            Token at = next();
            accept("ADVANCING");
            FileDef fd = m.files.get(rec.item().fileName);
            String org = fd == null ? "SEQUENTIAL" : fd.organization;
            if (v.is("REWRITE") || !(org.equals("SEQUENTIAL") || org.equals("LINE SEQUENTIAL"))) {
                skipStatementTail();
                return unsupported(v, v.text() + " ADVANCING is supported only for WRITE to a sequential file");
            }
            if (fd != null && fd.variableRecords()) {
                skipStatementTail();
                return unsupported(v, "WRITE ADVANCING to a file with several record lengths (RECORD VARYING, RECORD CONTAINS m TO n "
                        + "or 01 records of different lengths) is not supported");
            }
            if (accept("PAGE")) {
                adv = new Advancing(at.is("BEFORE"), null, at);
            } else if (peek().kind() == Token.Kind.WORD && m.mnemonics.containsKey(peek().text())) {
                Token mn = next();
                String function = m.mnemonics.get(mn.text());
                if (!function.equals("C01")) {
                    // GnuCOBOL 3.1.2 는 C02~C12·CSP 도 FF 를 쓴다 (z/OS 의 채널 건너뛰기·줄 바꿈 없음과 다름): 거부한다
                    skipStatementTail();
                    return unsupported(v, "WRITE ADVANCING " + mn.text() + " (" + function + ") is not supported; only C01 (top of page)");
                }
                adv = new Advancing(at.is("BEFORE"), null, at);
            } else {
                Expr n = parseOperand();
                if (!accept("LINES")) {
                    accept("LINE"); // LINES 는 생략할 수 있다 (WRITE R AFTER 2)
                }
                adv = new Advancing(at.is("BEFORE"), n, at);
            }
        }
        List<Stmt> invalid = null;
        List<Stmt> notInvalid = null;
        boolean eop = false;
        while (true) {
            int k = peek().is("NOT") ? 1 : 0;
            if (peek(k).is("AT") && isEop(peek(k + 1)) || isEop(peek(k))) {
                // [NOT] AT END-OF-PAGE: LINAGE 와 함께 쓰는 구문. 문장은 읽고 넘긴다
                for (int i = 0; i < k; i++) {
                    next();
                }
                accept("AT");
                next();
                parseStatements();
                eop = true;
            } else if (accept("INVALID")) {
                accept("KEY");
                invalid = parseStatements();
            } else if (peek().is("NOT") && peek(1).is("INVALID")) {
                next();
                next();
                accept("KEY");
                notInvalid = parseStatements();
            } else {
                break;
            }
        }
        accept("END-" + v.text());
        if (eop) {
            return unsupported(v, v.text() + " ... END-OF-PAGE is not supported");
        }
        if (v.is("WRITE")) {
            return new Write(rec.item(), from, adv, invalid, notInvalid, v);
        }
        return new Rewrite(rec.item(), from, invalid, notInvalid, v);
    }

    private static boolean isEop(Token k) {
        return k.is("END-OF-PAGE") || k.is("EOP");
    }

    private Stmt parseOpen(Token v) {
        List<OpenItem> items = new ArrayList<>();
        while (peek().is("INPUT") || peek().is("OUTPUT") || peek().is("I-O") || peek().is("EXTEND")) {
            String mode = next().text();
            while (peek().kind() == Token.Kind.WORD && m.files.containsKey(peek().text())) {
                Token ft = next();
                if (mode.equals("I-O") && m.files.get(ft.text()).organization.equals("LINE SEQUENTIAL")) {
                    // GnuCOBOL 3.1.2: "OPEN I-O not allowed on LINE SEQUENTIAL files" (컴파일 오류)
                    m.diag(ft, "OPEN", "OPEN I-O of LINE SEQUENTIAL file " + ft.text() + " is not allowed");
                }
                items.add(new OpenItem(mode, ft.text()));
            }
        }
        if (items.isEmpty()) {
            throw new ParseError(peek(), "OPEN mode expected");
        }
        return new Open(items, v);
    }

    private Stmt parseClose(Token v) {
        List<String> files = new ArrayList<>();
        List<Boolean> lock = new ArrayList<>();
        while (peek().kind() == Token.Kind.WORD && m.files.containsKey(peek().text())) {
            files.add(next().text());
            boolean withLock = false;
            if (accept("WITH")) {
                if (accept("LOCK")) {
                    withLock = true;
                } else if (accept("NO")) {
                    expect("REWIND"); // 디스크 파일에서는 보통 CLOSE 와 같다
                } else {
                    throw new ParseError(peek(), "LOCK or NO REWIND expected after CLOSE … WITH");
                }
            } else if (accept("LOCK")) {
                withLock = true;
            }
            lock.add(withLock);
        }
        return new Close(files, lock, v);
    }

    private Stmt parseString(Token v) {
        List<StrPart> parts = new ArrayList<>();
        while (!peek().is("INTO") && !atEof()) {
            List<Expr> sources = new ArrayList<>();
            while (startsOperand(peek()) && !peek().is("DELIMITED")) {
                sources.add(parseOperand());
            }
            Expr delim = null;
            if (accept("DELIMITED")) {
                accept("BY");
                if (!accept("SIZE")) {
                    delim = parseOperand();
                }
            }
            if (sources.isEmpty()) {
                throw new ParseError(peek(), "STRING source expected");
            }
            for (Expr s : sources) {
                parts.add(new StrPart(s, delim));
            }
        }
        expect("INTO");
        Ref into = parseRef();
        if (accept("WITH") || peek().is("POINTER")) {
            accept("POINTER");
            parseRef();
            skipStatementTail();
            return unsupported(v, "STRING WITH POINTER is not supported");
        }
        List<Stmt> overflow = null;
        List<Stmt> notOverflow = null;
        while (true) {
            int save = p;
            boolean not = accept("NOT");
            accept("ON");
            if (accept("OVERFLOW")) {
                if (not) {
                    notOverflow = parseStatements();
                } else {
                    overflow = parseStatements();
                }
            } else {
                p = save;
                break;
            }
        }
        accept("END-STRING");
        return new StringStmt(parts, into, overflow, notOverflow, v);
    }

    private Stmt parseCall(Token v) {
        Expr prog = parseOperand();
        if (prog instanceof StrLit s) {
            m.calls.add(s.text());
        } else {
            m.calls.add("(dynamic)");
        }
        List<Expr> using = new ArrayList<>();
        if (accept("USING")) {
            while (true) {
                if (accept("BY")) {
                    Token mode = next();
                    if (!mode.is("REFERENCE")) {
                        m.diag(mode, "CALL", "CALL BY " + mode.text() + " treated as BY REFERENCE");
                    }
                    continue;
                }
                if (!startsOperand(peek())) {
                    break;
                }
                using.add(parseOperand());
            }
        }
        if (accept("RETURNING") || accept("GIVING")) {
            skipStatementTail();
            return unsupported(v, "CALL RETURNING is not supported");
        }
        // [ON] EXCEPTION|OVERFLOW 문장... NOT [ON] EXCEPTION 문장... (RT-40)
        List<Stmt> onException = null;
        List<Stmt> notOnException = null;
        while (true) {
            int save = p;
            boolean not = accept("NOT");
            accept("ON");
            if (accept("EXCEPTION") || accept("OVERFLOW")) {
                if (not) {
                    notOnException = parseStatements();
                } else {
                    onException = parseStatements();
                }
            } else {
                p = save;
                break;
            }
        }
        accept("END-CALL");
        if (!(prog instanceof StrLit)) {
            return unsupported(v, "dynamic CALL is not supported");
        }
        return new Call(prog, using, onException, notOnException, v);
    }

    private Stmt parseInitialize(Token v) {
        List<Ref> refs = parseRefList();
        if (peek().is("REPLACING") || peek().is("WITH") || peek().is("ALL") || peek().is("TO")) {
            skipStatementTail();
            return unsupported(v, "INITIALIZE REPLACING is not supported");
        }
        return new Initialize(refs, v);
    }

    private Stmt parseSet(Token v) {
        // SET ADDRESS OF / POINTER 항목 대입: z/OS 제어 블록(PSA·TCB·TIOT)처럼 주소를 직접 따라가는 코드.
        // 메인프레임 밖에는 같은 메모리 구조가 없어 원본(GnuCOBOL)도 실행 중 SIGSEGV 로 끝난다 (CBSTM03A 266행)
        if (peek().is("ADDRESS") || isPointerItem(peek())) {
            skipStatementTail();
            String reason = "SET ADDRESS OF / POINTER: z/OS storage address access is platform-dependent";
            m.diag(v, Inventory.PLATFORM, reason);
            return new Unsupported(Inventory.PLATFORM, reason, v); // 생성기 오류와 진단이 한 줄로 합쳐진다
        }
        List<CondName> conds = new ArrayList<>();
        int save = p;
        while (peek().kind() == Token.Kind.WORD && isConditionName(peek())) {
            Ref r = parseRef();
            conds.add(new CondName(r.item(), r));
        }
        if (!conds.isEmpty() && accept("TO") && accept("TRUE")) {
            return new SetTrue(conds, v);
        }
        p = save;
        skipStatementTail();
        return unsupported(v, "this SET form is not supported");
    }

    private Stmt parseEvaluate(Token v) {
        List<Object> subjects = new ArrayList<>();
        do {
            if (accept("TRUE")) {
                subjects.add("TRUE");
            } else if (accept("FALSE")) {
                subjects.add("FALSE");
            } else {
                subjects.add(parseExpr());
            }
        } while (accept("ALSO"));
        List<When> whens = new ArrayList<>();
        List<Stmt> other = null;
        while (accept("WHEN")) {
            if (accept("OTHER")) {
                other = parseStatements();
                continue;
            }
            List<List<Object>> matches = new ArrayList<>();
            matches.add(parseWhenTuple(subjects));
            while (peek().is("WHEN") && !peek(1).is("OTHER")) {
                next();
                matches.add(parseWhenTuple(subjects));
            }
            whens.add(new When(matches, parseStatements()));
        }
        // END-EVALUATE 가 없으면 마침표(또는 바깥 문장의 ELSE·WHEN·END-x)가 EVALUATE 를 닫는다
        if (!accept("END-EVALUATE") && peek().kind() != Token.Kind.PERIOD && !atEof()
                && !(peek().kind() == Token.Kind.WORD && STOP_WORDS.contains(peek().text()))) {
            throw new ParseError(peek(), "expected END-EVALUATE or . but found " + peek().text());
        }
        return new Evaluate(subjects, whens, other, v);
    }

    /** WHEN 대안 하나: subject 마다 하나씩, ALSO 로 구분. */
    private List<Object> parseWhenTuple(List<Object> subjects) {
        List<Object> tuple = new ArrayList<>();
        for (int k = 0; k < subjects.size(); k++) {
            if (k > 0 && !accept("ALSO")) {
                throw new ParseError(peek(), "ALSO expected: WHEN needs " + subjects.size() + " selection objects");
            }
            tuple.add(parseWhenMatch(subjects.get(k)));
        }
        return tuple;
    }

    private Object parseWhenMatch(Object subject) {
        if (accept("ANY")) {
            return "ANY";
        }
        if (subject instanceof String) {
            lastSubject = null;
            return parseCondition();
        }
        if (accept("NOT")) {
            return new NotMatch(parseWhenMatch(subject));
        }
        Expr lo = parseExpr();
        if (accept("THRU") || accept("THROUGH")) {
            return new Range(lo, parseExpr());
        }
        return lo;
    }

    private Stmt parseExec(Token v) {
        Token kind = next();
        if (kind.is("SQL")) {
            m.hasExecSql = true;
        } else if (kind.is("CICS")) {
            m.hasExecCics = true;
        }
        skipToEnd("END-EXEC");
        return unsupported(v, "EXEC " + kind.text() + " is not supported");
    }

    private void skipToEnd(String terminator) {
        while (!atEof() && !peek().is(terminator)) {
            next();
        }
        accept(terminator);
    }

    // ================================================================ 참조·식·조건

    private boolean isDataName(Token k) {
        return k.kind() == Token.Kind.WORD && byName.containsKey(k.text());
    }

    private boolean isPointerItem(Token k) {
        List<DataItem> c = byName.get(k.text());
        return c != null && !c.isEmpty() && c.stream().allMatch(d -> d.usage == DataItem.Usage.POINTER);
    }

    private boolean isConditionName(Token k) {
        List<DataItem> c = byName.get(k.text());
        return c != null && c.stream().allMatch(DataItem::isCondition);
    }

    private List<Ref> parseRefList() {
        List<Ref> list = new ArrayList<>();
        while (isDataName(peek())) {
            list.add(parseRef());
        }
        return list;
    }

    private Ref parseRef() {
        Token nameTok = next();
        if (nameTok.kind() != Token.Kind.WORD) {
            throw new ParseError(nameTok, "data name expected");
        }
        List<String> quals = new ArrayList<>();
        while ((peek().is("OF") || peek().is("IN")) && peek(1).kind() == Token.Kind.WORD) {
            next();
            quals.add(next().text());
        }
        DataItem item = resolve(nameTok, quals);
        List<Expr> subs = new ArrayList<>();
        Expr refStart = null;
        Expr refLen = null;
        for (int round = 0; round < 2 && peek().kind() == Token.Kind.LPAREN; round++) {
            boolean colon = parenHasColon();
            if (colon) {
                next();
                refStart = parseExpr();
                if (peek().kind() != Token.Kind.COLON) {
                    throw new ParseError(peek(), ": expected");
                }
                next();
                if (peek().kind() != Token.Kind.RPAREN) {
                    refLen = parseExpr();
                }
                if (next().kind() != Token.Kind.RPAREN) {
                    throw new ParseError(peek(), ") expected");
                }
            } else if (item != null && item.isTabled() && subs.isEmpty()) {
                next();
                while (peek().kind() != Token.Kind.RPAREN && !atEof()) {
                    subs.add(parseExpr());
                }
                next();
            } else {
                break;
            }
        }
        return new Ref(item, subs, refStart, refLen, nameTok);
    }

    private boolean parenHasColon() {
        int depth = 0;
        for (int i = p; i < t.size(); i++) {
            Token k = t.get(i);
            if (k.kind() == Token.Kind.LPAREN) {
                depth++;
            } else if (k.kind() == Token.Kind.RPAREN) {
                depth--;
                if (depth == 0) {
                    return false;
                }
            } else if (k.kind() == Token.Kind.COLON && depth == 1) {
                return true;
            } else if (k.kind() == Token.Kind.PERIOD) {
                return false;
            }
        }
        return false;
    }

    private DataItem resolve(Token nameTok, List<String> quals) {
        List<DataItem> cands = byName.get(nameTok.text());
        if (cands == null) {
            throw new ParseError(nameTok, "unknown data name " + nameTok.text());
        }
        List<DataItem> ok = new ArrayList<>();
        for (DataItem c : cands) {
            int qi = 0;
            for (DataItem a = c.parent; a != null && qi < quals.size(); a = a.parent) {
                if (quals.get(qi).equals(a.name) || (a.fileName != null && quals.get(qi).equals(a.fileName))) {
                    qi++;
                }
            }
            if (qi == quals.size()) {
                ok.add(c);
            }
        }
        if (ok.size() != 1) {
            throw new ParseError(nameTok, (ok.isEmpty() ? "unresolved " : "ambiguous ") + nameTok.text());
        }
        return ok.get(0);
    }

    private boolean startsOperand(Token k) {
        return k.kind() == Token.Kind.STRING || k.kind() == Token.Kind.NUMBER
                || k.kind() == Token.Kind.WORD && (FIGURATIVE.contains(k.text()) || k.is("FUNCTION") || k.is("ALL")
                || k.is("LENGTH") && peek(1).is("OF") || byName.containsKey(k.text()))
                || k.kind() == Token.Kind.OP && (k.text().equals("-") || k.text().equals("+"))
                && peek(1).kind() == Token.Kind.NUMBER;
    }

    private Expr parseOperand() {
        Token k = peek();
        if (k.kind() == Token.Kind.STRING) {
            next();
            return new StrLit(k.text());
        }
        if (k.kind() == Token.Kind.NUMBER) {
            next();
            return new NumLit(k.text());
        }
        if (k.kind() == Token.Kind.OP && (k.text().equals("-") || k.text().equals("+")) && peek(1).kind() == Token.Kind.NUMBER) {
            next();
            return new NumLit((k.text().equals("-") ? "-" : "") + next().text());
        }
        if (k.kind() == Token.Kind.WORD) {
            if (FIGURATIVE.contains(k.text())) {
                next();
                return new Fig(figName(k.text()));
            }
            if (k.is("ALL")) {
                next();
                return allLiteral(k);
            }
            if (k.is("LENGTH") && peek(1).is("OF")) {
                next();
                next();
                parseRef();
                throw new ParseError(k, "LENGTH OF is not supported");
            }
            if (k.is("FUNCTION")) {
                next();
                String name = next().text();
                List<Expr> args = new ArrayList<>();
                if (peek().kind() == Token.Kind.LPAREN) {
                    next();
                    while (peek().kind() != Token.Kind.RPAREN && !atEof()) {
                        args.add(parseExpr());
                    }
                    next();
                }
                return new Func(name, args);
            }
            return parseRef();
        }
        throw new ParseError(k, "operand expected but found '" + k.text() + "'");
    }

    private Expr parseExpr() {
        Expr e = parseTerm();
        while (peek().isOp("+") || peek().isOp("-")) {
            String op = next().text();
            e = new Bin(op, e, parseTerm());
        }
        return e;
    }

    private Expr parseTerm() {
        Expr e = parsePower();
        while (peek().isOp("*") || peek().isOp("/")) {
            String op = next().text();
            e = new Bin(op, e, parsePower());
        }
        return e;
    }

    private Expr parsePower() {
        Expr e = parseUnary();
        if (peek().isOp("**")) {
            next();
            return new Bin("**", e, parsePower());
        }
        return e;
    }

    private Expr parseUnary() {
        if (peek().isOp("-")) {
            next();
            return new Neg(parseUnary());
        }
        if (peek().isOp("+")) {
            next();
            return parseUnary();
        }
        if (peek().kind() == Token.Kind.LPAREN) {
            next();
            Expr e = parseExpr();
            if (next().kind() != Token.Kind.RPAREN) {
                throw new ParseError(peek(), ") expected");
            }
            return e;
        }
        return parseOperand();
    }

    Cond parseCondition() {
        return parseOr();
    }

    private Cond parseOr() {
        Cond c = parseAnd();
        while (accept("OR")) {
            c = new Or(c, parseAnd());
        }
        return c;
    }

    private Cond parseAnd() {
        Cond c = parseNotCond();
        while (accept("AND")) {
            c = new And(c, parseNotCond());
        }
        return c;
    }

    private Cond parseNotCond() {
        if (peek().is("NOT") && !isRelOpStart(peek(1))) {
            next();
            return new Not(parseNotCond());
        }
        return parsePrimaryCond();
    }

    private boolean isRelOpStart(Token k) {
        return k.kind() == Token.Kind.OP && (k.text().equals("=") || k.text().equals("<") || k.text().equals(">")
                || k.text().equals("<=") || k.text().equals(">="))
                || k.is("EQUAL") || k.is("GREATER") || k.is("LESS") || k.is("EQUALS");
    }

    private Cond parsePrimaryCond() {
        if (lastSubject != null) {
            int save = p;
            String op = tryRelOp();
            if (op != null) {
                Expr r = parseExpr();
                lastOp = op;
                return new Rel(lastSubject, op, r);
            }
            p = save;
        }
        if (peek().kind() == Token.Kind.LPAREN) {
            int save = p;
            Expr savedSubject = lastSubject;
            String savedOp = lastOp;
            try {
                next();
                lastSubject = null;
                Cond c = parseOr();
                if (next().kind() == Token.Kind.RPAREN && !isRelOpStart(peek()) && !peek().is("IS")
                        && !(peek().kind() == Token.Kind.OP)) {
                    return c;
                }
            } catch (ParseError ignore) {
                // 괄호 산술식으로 다시 시도
            }
            p = save;
            lastSubject = savedSubject;
            lastOp = savedOp;
        }
        if (peek().kind() == Token.Kind.WORD && isConditionName(peek())) {
            Ref r = parseRef();
            return new CondName(r.item(), r);
        }
        Expr left = parseExpr();
        int save = p;
        accept("IS");
        boolean not = accept("NOT");
        Token k = peek();
        if (k.is("NUMERIC") || k.is("ALPHABETIC") || k.is("ALPHABETIC-LOWER") || k.is("ALPHABETIC-UPPER")) {
            next();
            Cond c = new ClassTest(left, k.text());
            return not ? new Not(c) : c;
        }
        if (k.is("POSITIVE") || k.is("NEGATIVE") || (k.is("ZERO") && !isRelOpStart(peek(1)))) {
            next();
            Cond c = new SignTest(left, k.text());
            return not ? new Not(c) : c;
        }
        p = save;
        String op = tryRelOp();
        if (op != null) {
            Expr right = parseExpr();
            lastSubject = left;
            lastOp = op;
            return new Rel(left, op, right);
        }
        if (lastSubject != null) {
            return new Rel(lastSubject, lastOp, left);
        }
        throw new ParseError(peek(), "relational operator expected");
    }

    private String tryRelOp() {
        int save = p;
        accept("IS");
        boolean not = accept("NOT");
        String op = null;
        Token k = peek();
        if (k.kind() == Token.Kind.OP && Set.of("=", "<", ">", "<=", ">=").contains(k.text())) {
            next();
            op = k.text();
        } else if (accept("EQUAL") || accept("EQUALS")) {
            accept("TO");
            op = "=";
        } else if (accept("GREATER")) {
            accept("THAN");
            op = ">";
            if (peek().is("OR") && peek(1).is("EQUAL")) {
                next();
                next();
                accept("TO");
                op = ">=";
            }
        } else if (accept("LESS")) {
            accept("THAN");
            op = "<";
            if (peek().is("OR") && peek(1).is("EQUAL")) {
                next();
                next();
                accept("TO");
                op = "<=";
            }
        }
        if (op == null) {
            p = save;
            return null;
        }
        if (not) {
            op = switch (op) {
                case "=" -> "<>";
                case "<" -> ">=";
                case ">" -> "<=";
                case "<=" -> ">";
                default -> "<";
            };
        }
        return op;
    }
}
