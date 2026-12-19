package c2j.conv;

/** PICTURE 문자열 해석 결과. */
public record Pic(String text, Category category, int digits, int scale, boolean signed, int displayLength) {
    public enum Category { ALPHANUMERIC, ALPHABETIC, NUMERIC, NUMERIC_EDITED, ALPHANUMERIC_EDITED }

    /** 반복 표기를 펼친 대문자 PICTURE: Z(3).9(2)- → ZZZ.99- */
    public static String expand(String text) {
        StringBuilder exp = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (i + 1 < text.length() && text.charAt(i + 1) == '(') {
                int close = text.indexOf(')', i);
                int count = Integer.parseInt(text.substring(i + 2, close));
                exp.append(String.valueOf(c).repeat(count));
                i = close;
            } else {
                exp.append(c);
            }
        }
        return exp.toString().toUpperCase();
    }

    public static Pic parse(String text) {
        String e = expand(text);
        boolean signed = false;
        int digits = 0;
        int scale = 0;
        boolean afterV = false;
        boolean hasX = false;
        boolean hasA = false;
        boolean edited = false;
        int len = 0;
        for (int i = 0; i < e.length(); i++) {
            char c = e.charAt(i);
            switch (c) {
                case 'S' -> signed = true;
                case 'V' -> afterV = true;
                case '9' -> {
                    digits++;
                    if (afterV) {
                        scale++;
                    }
                    len++;
                }
                case 'P' -> {
                    // 스케일 기호: 저장 자리는 없고 소수점 위치만 옮긴다 (GnuCOBOL 3.1.2 실측, docs/spec/verification-depth.md 8절).
                    // 9 앞(또는 V 뒤)의 P 는 소수 자리 (PP99 = .00dd), 9 뒤의 P 는 정수 끝의 0 자리 (9(3)P(4) = ddd0000).
                    if (afterV || digits == 0) {
                        afterV = true;
                        scale++;
                    } else {
                        scale--;
                    }
                }
                case 'X' -> {
                    hasX = true;
                    len++;
                }
                case 'A' -> {
                    hasA = true;
                    len++;
                }
                default -> {
                    edited = true;
                    if (c == 'C' && i + 1 < e.length() && e.charAt(i + 1) == 'R' || c == 'D' && i + 1 < e.length() && e.charAt(i + 1) == 'B') {
                        len += 2;
                        i++;
                    } else {
                        len++;
                    }
                    if (c == 'Z' || c == '*') {
                        digits++;
                        if (afterV) {
                            scale++;
                        }
                    }
                    if (c == '.') {
                        afterV = true;
                    }
                }
            }
        }
        Category cat;
        if (hasX || (hasA && digits > 0)) {
            cat = edited ? Category.ALPHANUMERIC_EDITED : Category.ALPHANUMERIC;
        } else if (hasA) {
            cat = Category.ALPHABETIC;
        } else if (edited) {
            cat = Category.NUMERIC_EDITED;
        } else {
            cat = Category.NUMERIC;
        }
        return new Pic(text, cat, digits, scale, signed, len);
    }

    public boolean isNumeric() {
        return category == Category.NUMERIC;
    }

    /** 스케일 기호 P 가 있는지. */
    public boolean scaled() {
        return expand(text).indexOf('P') >= 0;
    }
}
