package c2j.harness;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 의도한 차이: 원본과 변환본 산출물이 다르지만 그 차이가 모두 문서화된 규칙 하나로 설명되는 경우.
 * 바이트 비교 결과(same/allSame)는 그대로 두고, 판정(verdict)만 SAME·INTENDED·DIFF 로 나눈다.
 *
 * <p>ID-01 TRUNC=BIN 숫자 표시 형식 (docs/spec/compile-options.md CO-05).
 * GnuCOBOL 은 -fnotrunc 로 컴파일하면 BINARY 가 아닌 숫자 항목의 DISPLAY 도 pretty-display 를 끄고
 * 소수점 없이 보인다. 존 십진수는 부호가 뒤로 가고(+012.34 → 01234+), COMP-3·SIGN LEADING SEPARATE 는 앞에 남는다
 * (-00045.60 → -0004560). IBM TRUNC(BIN) 은 BINARY 자르기만 바꾸므로 변환본은 기본 표시 형식을 유지한다.
 *
 * <p>판정 방법: 화면 출력(SYSOUT)의 다른 줄마다, 변환본 줄의 숫자 표시를 "같은 숫자열·같은 부호, 소수점 없음,
 * 부호는 뒤나 앞" 형식으로 바꿔 원본 줄과 바이트까지 같은지 본다. 숫자 밖의 글자는 그대로 같아야 한다.
 * 다른 줄이 하나라도 설명되지 않거나 줄 수가 다르면 설명하지 않는다(null → 불일치).
 */
public final class IntendedDiff {

    public static final String ID01 = "ID-01";
    public static final String ID01_TITLE = "TRUNC=BIN 숫자 표시 형식";
    public static final String ID01_DOC = "docs/spec/compile-options.md";

    /** 설명된 차이. lines: 다른 줄 수(모두 설명됨), firstLine: 첫 다른 줄(1부터), cobol·java: 그 줄의 예시. */
    public record Explanation(String rule, String title, String doc, int lines, int firstLine, String cobol, String java) {
    }

    private IntendedDiff() {
    }

    /** verify.sh 가 쓰는 options.txt 의 "options: ..." 줄. 없으면 빈 문자열. */
    public static String optionsOf(String optionsTxt) {
        for (String line : optionsTxt.split("\n")) {
            if (line.startsWith("options:")) {
                return line.substring("options:".length()).trim();
            }
        }
        return "";
    }

    static boolean truncBin(String options) {
        for (String t : options.split(",")) {
            if (t.trim().toUpperCase(Locale.ROOT).replace(" ", "").equals("TRUNC=BIN")) {
                return true;
            }
        }
        return false;
    }

    /** 이 산출물의 차이를 규칙으로 모두 설명할 수 있으면 설명을, 아니면 null. 같은 산출물에는 쓰지 않는다. */
    public static Explanation explain(String options, String file, byte[] cobol, byte[] java) {
        if (options == null || !truncBin(options) || !"SYSOUT.txt".equals(file)) {
            return null;
        }
        String[] c = new String(cobol, StandardCharsets.ISO_8859_1).split("\n", -1);
        String[] j = new String(java, StandardCharsets.ISO_8859_1).split("\n", -1);
        if (c.length != j.length) {
            return null;
        }
        int lines = 0;
        int first = -1;
        for (int i = 0; i < c.length; i++) {
            if (c[i].equals(j[i])) {
                continue;
            }
            if (!noPrettyMatches(j[i], c[i])) {
                return null;
            }
            lines++;
            if (first < 0) {
                first = i;
            }
        }
        if (lines == 0) {
            return null;
        }
        return new Explanation(ID01, ID01_TITLE, ID01_DOC, lines, first + 1, c[first], j[first]);
    }

    // 변환본(pretty-display)의 숫자 토큰: 부호·소수점이 있는 것만 형식이 바뀐다. 부호 없는 정수는 그대로다.
    private static final Pattern NUM = Pattern.compile("[+-]?(?:\\d+\\.\\d*|\\.\\d+|\\d+)");

    /** 변환본 줄의 숫자 표시를 GnuCOBOL 비-pretty 형식으로 바꿨을 때 원본 줄과 같아질 수 있는가. */
    static boolean noPrettyMatches(String javaLine, String cobolLine) {
        StringBuilder re = new StringBuilder();
        Matcher m = NUM.matcher(javaLine);
        int at = 0;
        while (m.find()) {
            re.append(Pattern.quote(javaLine.substring(at, m.start())));
            String tok = m.group();
            String sign = tok.charAt(0) == '+' || tok.charAt(0) == '-' ? tok.substring(0, 1) : "";
            String digits = tok.substring(sign.length()).replace(".", "");
            boolean changes = !sign.isEmpty() || tok.indexOf('.') >= 0;
            if (!changes) {
                re.append(Pattern.quote(tok));
            } else {
                // 그대로 · 숫자열+부호(존 십진수) · 부호+숫자열(COMP-3, SIGN LEADING SEPARATE)
                re.append("(?:").append(Pattern.quote(tok)).append('|').append(Pattern.quote(digits + sign));
                if (!sign.isEmpty()) {
                    re.append('|').append(Pattern.quote(sign + digits));
                }
                re.append(')');
            }
            at = m.end();
        }
        re.append(Pattern.quote(javaLine.substring(at)));
        return Pattern.compile(re.toString(), Pattern.DOTALL).matcher(cobolLine).matches();
    }
}
