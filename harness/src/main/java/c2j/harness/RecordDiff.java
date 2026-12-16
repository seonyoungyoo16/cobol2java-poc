package c2j.harness;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 산출물 하나를 레코드(고정 길이) 또는 줄 단위로 나눠 분류한다.
 * <ul>
 *   <li>same — 바이트가 같다 (완전 일치)</li>
 *   <li>partial — 양쪽에 있고 일부 필드가 다르다 (부분 일치)</li>
 *   <li>allowed — 다른 필드가 모두 승인된 예외 규칙에 해당한다</li>
 *   <li>cobolOnly / javaOnly — 한쪽에만 있다 (누락 / 추가)</li>
 * </ul>
 * 엄격한 판정(바이트 비교)은 Compare 가 따로 낸다. 이 분류는 차이를 설명하는 데 쓴다.
 */
public final class RecordDiff {

    /** 다른 필드 하나가 승인된 예외 규칙에 해당하면 그 규칙 ID, 아니면 null. */
    public interface Allow {
        String allowedBy(String file, FieldDiff.Change c, byte[] cobolRecord, byte[] javaRecord);

        Allow NONE = (f, c, a, b) -> null;
    }

    public record Row(int n, byte[] cobol, byte[] java, List<FieldDiff.Change> changes, List<String> allowedBy, String cls) {
    }

    /** 필드별 차이: 몇 레코드에서 다른지, 처음 다른 레코드와 값. */
    public record FieldStat(String field, int count, int allowed, int firstRecord, FieldDiff.Change first) {
    }

    public record Summary(int same, int partial, int allowed, int cobolOnly, int javaOnly, List<FieldStat> fields) {
        public Map<String, Object> classes() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("same", same);
            m.put("partial", partial);
            m.put("allowed", allowed);
            m.put("cobolOnly", cobolOnly);
            m.put("javaOnly", javaOnly);
            return m;
        }

        public boolean allCovered() {
            return partial == 0 && cobolOnly == 0 && javaOnly == 0;
        }
    }

    private RecordDiff() {
    }

    public static List<byte[]> split(byte[] b, int recLen) {
        List<byte[]> out = new ArrayList<>();
        if (recLen > 0) {
            for (int i = 0; i + recLen <= b.length; i += recLen) {
                out.add(Arrays.copyOfRange(b, i, i + recLen));
            }
            if (b.length % recLen != 0) {
                out.add(Arrays.copyOfRange(b, b.length - b.length % recLen, b.length));
            }
        } else {
            int st = 0;
            for (int i = 0; i < b.length; i++) {
                if (b[i] == '\n') {
                    out.add(Arrays.copyOfRange(b, st, i));
                    st = i + 1;
                }
            }
            if (st < b.length) {
                out.add(Arrays.copyOfRange(b, st, b.length));
            }
        }
        return out;
    }

    /** 레코드 i (0부터) 하나를 분류한다. layout 이 null 이면 줄/레코드 전체를 한 필드로 본다. */
    public static Row row(String file, int i, byte[] c, byte[] j, List<FieldDiff.Field> layout, Allow allow) {
        if (c == null) {
            return new Row(i + 1, null, j, List.of(), List.of(), "javaOnly");
        }
        if (j == null) {
            return new Row(i + 1, c, null, List.of(), List.of(), "cobolOnly");
        }
        if (Arrays.equals(c, j)) {
            return new Row(i + 1, c, j, List.of(), List.of(), "same");
        }
        List<FieldDiff.Change> ch = layout == null || layout.isEmpty() ? List.of(FieldDiff.line(c, j)) : FieldDiff.diff(layout, c, j);
        List<String> by = new ArrayList<>();
        boolean all = !ch.isEmpty();
        for (FieldDiff.Change x : ch) {
            String r = allow.allowedBy(file, x, c, j);
            by.add(r);
            all &= r != null;
        }
        return new Row(i + 1, c, j, ch, by, all ? "allowed" : "partial");
    }

    public static Summary summarize(String file, byte[] cobol, byte[] java, int recLen, List<FieldDiff.Field> layout, Allow allow) {
        List<byte[]> a = split(cobol, recLen);
        List<byte[]> b = split(java, recLen);
        int total = Math.max(a.size(), b.size());
        int same = 0;
        int partial = 0;
        int allowed = 0;
        int cOnly = 0;
        int jOnly = 0;
        Map<String, int[]> counts = new LinkedHashMap<>();
        Map<String, FieldDiff.Change> first = new LinkedHashMap<>();
        Map<String, Integer> firstRec = new LinkedHashMap<>();
        for (int i = 0; i < total; i++) {
            Row r = row(file, i, i < a.size() ? a.get(i) : null, i < b.size() ? b.get(i) : null, layout, allow);
            switch (r.cls()) {
                case "same" -> same++;
                case "partial" -> partial++;
                case "allowed" -> allowed++;
                case "cobolOnly" -> cOnly++;
                default -> jOnly++;
            }
            for (int k = 0; k < r.changes().size(); k++) {
                FieldDiff.Change x = r.changes().get(k);
                int[] cnt = counts.computeIfAbsent(x.field(), f -> new int[2]);
                cnt[0]++;
                if (r.allowedBy().get(k) != null) {
                    cnt[1]++;
                }
                first.putIfAbsent(x.field(), x);
                firstRec.putIfAbsent(x.field(), r.n());
            }
        }
        List<FieldStat> fields = new ArrayList<>();
        counts.forEach((f, c) -> fields.add(new FieldStat(f, c[0], c[1], firstRec.get(f), first.get(f))));
        fields.sort((x, y) -> Integer.compare(y.count(), x.count()));
        return new Summary(same, partial, allowed, cOnly, jOnly, fields);
    }
}
