package c2j.conv;

/** 토큰. 위치는 원본 파일과 줄 번호(COPY로 들어온 토큰은 COPYBOOK 위치). */
public record Token(Kind kind, String text, String file, int line) {
    public enum Kind { WORD, NUMBER, STRING, PIC, PERIOD, LPAREN, RPAREN, COLON, OP, EOF }

    public boolean is(String word) {
        return kind == Kind.WORD && text.equals(word);
    }

    public boolean isOp(String op) {
        return kind == Kind.OP && text.equals(op);
    }

    public String where() {
        return file + ":" + line;
    }

    @Override
    public String toString() {
        return kind + "(" + text + ")@" + where();
    }
}
