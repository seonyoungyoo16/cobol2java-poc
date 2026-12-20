package c2j.harness;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 필드 단위 비교: 카피북 배치로 존·팩·2진·문자 필드를 읽고, 레코드를 완전/부분/누락/추가로 나눈다. */
class FieldDiffTest {
    static final String LAYOUT = """
            # name\toffset\tlength\tkind\tdigits\tscale\tsigned
            ACCT-ID\t0\t4\tX\t0\t0\tU
            BAL\t4\t5\tZ\t5\t2\tS
            INT\t9\t3\tP\t5\t2\tS
            CNT\t12\t2\tB\t4\t0\tS
            """;

    static byte[] rec(String id, String zoned, byte[] packed, byte[] bin) {
        byte[] r = new byte[14];
        System.arraycopy(FieldDiff.ascii(id), 0, r, 0, 4);
        System.arraycopy(FieldDiff.ascii(zoned), 0, r, 4, 5);
        System.arraycopy(packed, 0, r, 9, 3);
        System.arraycopy(bin, 0, r, 12, 2);
        return r;
    }

    @Test
    void decodesZonedPackedAndBinaryFields() {
        List<FieldDiff.Field> l = FieldDiff.parse(LAYOUT);
        assertEquals(4, l.size());
        // 1234} → -123.40 (마지막 바이트 } = 음수 0), 0x01 0x23 0x4D → -12.34, 0x00 0x2A → 42
        byte[] a = rec("A001", "1234}", new byte[]{0x01, 0x23, 0x4C}, new byte[]{0, 42});
        byte[] b = rec("A001", "1234J", new byte[]{0x01, 0x23, 0x4D}, new byte[]{0, 42});
        List<FieldDiff.Change> ch = FieldDiff.diff(l, a, b);
        assertEquals(List.of("BAL", "INT"), ch.stream().map(FieldDiff.Change::field).toList());
        assertEquals(new BigDecimal("-123.40"), ch.get(0).cobolNum());
        assertEquals(new BigDecimal("-123.41"), ch.get(0).javaNum());
        assertEquals(new BigDecimal("-0.01"), ch.get(0).delta());
        assertTrue(ch.get(0).cobol().startsWith("-123.40 ["), ch.get(0).cobol());
        assertEquals(new BigDecimal("12.34"), ch.get(1).cobolNum());
        assertEquals(new BigDecimal("-12.34"), ch.get(1).javaNum());
        assertEquals(new BigDecimal(42), FieldDiff.number(l.get(3), new byte[]{0, 42}));
        assertNull(FieldDiff.number(l.get(1), FieldDiff.ascii("12A4{")), "a letter in the middle of a zoned field is not a number");
    }

    @Test
    void bytesOutsideTheLayoutAreStillReported() {
        List<FieldDiff.Field> l = FieldDiff.parse("ID\t0\t2\tX\t0\t0\tU\n");
        List<FieldDiff.Change> ch = FieldDiff.diff(l, FieldDiff.ascii("ABxy"), FieldDiff.ascii("ABxz"));
        assertEquals(1, ch.size());
        assertEquals("(배치 밖 3–4)", ch.get(0).field());
    }

    @Test
    void classifiesRecordsAndCountsFields() {
        List<FieldDiff.Field> l = FieldDiff.parse(LAYOUT);
        byte[] same = rec("A001", "00100", new byte[]{0x00, 0x00, 0x0C}, new byte[]{0, 1});
        byte[] diff = rec("A002", "00200", new byte[]{0x00, 0x00, 0x0C}, new byte[]{0, 1});
        byte[] diffJ = rec("A002", "00201", new byte[]{0x00, 0x00, 0x0C}, new byte[]{0, 1});
        byte[] extra = rec("A003", "00300", new byte[]{0x00, 0x00, 0x0C}, new byte[]{0, 1});
        byte[] cobol = concat(same, diff);
        byte[] java = concat(same, diffJ, extra);
        RecordDiff.Summary s = RecordDiff.summarize("ACCT.dat", cobol, java, 14, l, RecordDiff.Allow.NONE);
        assertEquals(1, s.same());
        assertEquals(1, s.partial());
        assertEquals(1, s.javaOnly());
        assertEquals(0, s.cobolOnly());
        assertEquals("BAL", s.fields().get(0).field());
        assertEquals(2, s.fields().get(0).firstRecord());
        assertFalse(s.allCovered());

        RecordDiff.Allow balOk = (f, c, a, b) -> c.field().equals("BAL") ? "R-0001" : null;
        RecordDiff.Summary t = RecordDiff.summarize("ACCT.dat", cobol, concat(same, diffJ), 14, l, balOk);
        assertEquals(1, t.allowed());
        assertEquals(0, t.partial());
        assertTrue(t.allCovered());
    }

    @Test
    void lineFilesCompareWholeLines() {
        RecordDiff.Summary s = RecordDiff.summarize("SYSOUT.txt", FieldDiff.ascii("A\nB\nC\n"), FieldDiff.ascii("A\nX\n"), 0, null,
                RecordDiff.Allow.NONE);
        assertEquals(1, s.same());
        assertEquals(1, s.partial());
        assertEquals(1, s.cobolOnly());
        assertEquals("줄", s.fields().get(0).field());
    }

    static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) {
            n += p.length;
        }
        byte[] out = new byte[n];
        int at = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, at, p.length);
            at += p.length;
        }
        return out;
    }
}
