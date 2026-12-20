package c2j.rt.tools;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import c2j.rt.Text;

/**
 * 운영(z/OS)에서 받은 스냅샷을 검증 폴더 형식으로 들여온다. 수집 폴더(c2j.conv.Main capture-jcl 이 만든 capture.tsv·layout/ 와
 * 바이너리로 받은 pre/·post/ 파일)를 읽어:
 * <ul>
 * <li>실행 전 스냅샷 → input/&lt;DD&gt;.txt (줄바꿈 바이트가 없는 레코드면 한 줄에 한 레코드) 또는 input/&lt;DD&gt;.dat (고정 길이 그대로)</li>
 * <li>실행 뒤 스냅샷 → expected/&lt;DD&gt;.dat (GnuCOBOL·Java 산출물과 같은 형식: 고정 길이, LINE SEQUENTIAL 은 뒤 공백을 뺀 줄)</li>
 * <li>SYSOUT.txt·rc.txt(있으면) → expected/</li>
 * </ul>
 * 코드 페이지 변환은 CodePage(레코드 배치를 따라 문자·존드만 바꾸고 COMP-3·BINARY 는 그대로)를 쓴다. 받은 원본 파일마다
 * 크기·SHA-256·레코드 수·변환 문제를 zos-import.json 에 남긴다 (검증 근거).
 *
 * <p>사용법: {@code java c2j.rt.tools.ZosImport <수집 폴더> <출력 폴더> [코드페이지]} — 코드페이지 기본은 capture.tsv 의 값.
 * 종료 코드: 0 정상, 2 받은 파일이 없거나 레코드 길이로 나누어 떨어지지 않음, 3 코드 페이지 규칙에 맞지 않는 바이트.</p>
 */
public final class ZosImport {
    /** 들여온 파일 하나. */
    public static final class Item {
        private final String dd;
        private final String phase;
        private final String local;
        private final long bytes;
        private final String sha256;
        private final int records;
        private final List<String> issues;
        private final String out;

        public Item(String dd, String phase, String local, long bytes, String sha256, int records, List<String> issues, String out) {
            this.dd = dd;
            this.phase = phase;
            this.local = local;
            this.bytes = bytes;
            this.sha256 = sha256;
            this.records = records;
            this.issues = issues;
            this.out = out;
        }

        public String dd() {
            return dd;
        }

        public String phase() {
            return phase;
        }

        public String local() {
            return local;
        }

        public long bytes() {
            return bytes;
        }

        public String sha256() {
            return sha256;
        }

        public int records() {
            return records;
        }

        public List<String> issues() {
            return issues;
        }

        public String out() {
            return out;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Item)) {
                return false;
            }
            Item o = (Item) other;
            return java.util.Objects.equals(dd, o.dd) && java.util.Objects.equals(phase, o.phase) && java.util.Objects.equals(local, o.local) && bytes == o.bytes && java.util.Objects.equals(sha256, o.sha256) && records == o.records && java.util.Objects.equals(issues, o.issues) && java.util.Objects.equals(out, o.out);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(dd, phase, local, bytes, sha256, records, issues, out);
        }

        @Override
        public String toString() {
            return "Item[dd=" + dd + ", phase=" + phase + ", local=" + local + ", bytes=" + bytes + ", sha256=" + sha256 + ", records=" + records + ", issues=" + issues + ", out=" + out + "]";
        }
    }

    private ZosImport() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 2) {
            System.err.println("usage: ZosImport <capture dir> <out dir> [codepage]");
            System.exit(1);
        }
        int rc = run(Paths.get(args[0]), Paths.get(args[1]), args.length > 2 ? args[2] : null);
        System.exit(rc);
    }

    public static int run(Path cap, Path out, String codepage) throws IOException {
        List<String> lines = Files.readAllLines(cap.resolve("capture.tsv"), StandardCharsets.UTF_8);
        String cp = codepage;
        for (String l : lines) {
            if (l.startsWith("# codepage\t") && cp == null) {
                cp = l.substring("# codepage\t".length()).trim();
            }
        }
        Charset cs = Charset.forName(cp == null ? "IBM037" : cp);
        Files.createDirectories(out.resolve("input"));
        Files.createDirectories(out.resolve("expected"));
        List<Item> items = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        int rc = 0;
        for (String l : lines) {
            if (Text.isBlank(l) || l.startsWith("#")) {
                continue;
            }
            String[] c = l.split("\t");
            String dd = c[0];
            String org = c[1];
            int reclen = Integer.parseInt(c[3]);
            Path layoutFile = cap.resolve("layout").resolve(dd + ".layout.tsv");
            List<CodePage.Field> layout = Files.isRegularFile(layoutFile) ? CodePage.readLayout(layoutFile)
                    : Collections.singletonList(new CodePage.Field(dd, 0, reclen, 'X', false));
            for (int k = 0; k < 2; k++) {
                String local = c[4 + k];
                if (local.equals("-")) {
                    continue;
                }
                Path src = cap.resolve(local);
                if (!Files.isRegularFile(src)) {
                    missing.add(local);
                    continue;
                }
                byte[] raw = Files.readAllBytes(src);
                List<String> issues = new ArrayList<>();
                if (raw.length % reclen != 0) {
                    issues.add(raw.length + " bytes is not a multiple of record length " + reclen
                            + " (transfer in binary, RECFM=FB)");
                    rc = Math.max(rc, 2);
                    items.add(new Item(dd, k == 0 ? "pre" : "post", local, raw.length, sha(raw), raw.length / reclen, issues, null));
                    continue;
                }
                byte[] conv = new byte[raw.length];
                CodePage.Result r = CodePage.convert(true, layout, cs, raw, conv);
                issues.addAll(r.issues());
                if (!r.issues().isEmpty()) {
                    rc = Math.max(rc, 3);
                }
                String written;
                if (k == 0) {
                    boolean lineSafe = true;
                    for (byte b : conv) {
                        if (b == '\n' || b == '\r') {
                            lineSafe = false;
                            break;
                        }
                    }
                    if (lineSafe) {
                        written = "input/" + dd + ".txt";
                        Files.write(out.resolve(written), toLines(conv, reclen, false));
                    } else {
                        written = "input/" + dd + ".dat";
                        Files.write(out.resolve(written), conv);
                    }
                } else {
                    written = "expected/" + dd + ".dat";
                    Files.write(out.resolve(written), org.equals("LINE_SEQUENTIAL") ? toLines(conv, reclen, true) : conv);
                }
                items.add(new Item(dd, k == 0 ? "pre" : "post", local, raw.length, sha(raw), raw.length / reclen, issues, written));
            }
        }
        for (String extra : Arrays.asList("SYSOUT.txt", "rc.txt")) {
            Path p = cap.resolve(extra);
            if (Files.isRegularFile(p)) {
                byte[] raw = Files.readAllBytes(p);
                String text = new String(raw, StandardCharsets.ISO_8859_1).replace("\r\n", "\n");
                Files.write(out.resolve("expected").resolve(extra), text.getBytes(StandardCharsets.ISO_8859_1));
                items.add(new Item(extra, "post", extra, raw.length, sha(raw), (int) text.chars().filter(ch -> ch == '\n').count(),
                        Collections.<String>emptyList(), "expected/" + extra));
            }
        }
        if (items.isEmpty()) {
            rc = 2;
        }
        byte[] manifest = Files.isRegularFile(cap.resolve("capture.json")) ? Files.readAllBytes(cap.resolve("capture.json")) : new byte[0];
        Files.write(out.resolve("zos-import.json"), json(cs.name(), sha(manifest), items, missing).getBytes(StandardCharsets.UTF_8));
        for (Item it : items) {
            System.out.println("zos-import: " + it.phase() + " " + it.dd() + " " + it.records() + " records, " + it.bytes() + " bytes, "
                    + it.issues().size() + " issues -> " + it.out());
        }
        missing.forEach(m -> System.out.println("zos-import: not received " + m));
        return rc;
    }

    /** 고정 길이 레코드 → 줄. trim 이면 뒤 공백을 뺀다 (GnuCOBOL LINE SEQUENTIAL 쓰기와 같게). */
    static byte[] toLines(byte[] b, int reclen, boolean trim) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i + reclen <= b.length; i += reclen) {
            String s = new String(b, i, reclen, StandardCharsets.ISO_8859_1);
            if (trim) {
                s = s.replaceAll(" +$", "");
            }
            sb.append(s).append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    static String sha(byte[] b) {
        try {
            return Text.hex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String json(String cs, String manifestSha, List<Item> items, List<String> missing) {
        StringBuilder sb = new StringBuilder("{\"codepage\":").append(q(cs)).append(",\"importedAt\":")
                .append(q(java.time.Instant.now().toString())).append(",\"manifestSha256\":").append(q(manifestSha)).append(",\"files\":[");
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"dd\":").append(q(it.dd())).append(",\"phase\":").append(q(it.phase())).append(",\"local\":").append(q(it.local()))
                    .append(",\"bytes\":").append(it.bytes()).append(",\"sha256\":").append(q(it.sha256())).append(",\"records\":")
                    .append(it.records()).append(",\"issues\":").append(it.issues().size()).append(",\"firstIssues\":[");
            for (int k = 0; k < Math.min(5, it.issues().size()); k++) {
                sb.append(k > 0 ? "," : "").append(q(it.issues().get(k)));
            }
            sb.append("],\"out\":").append(it.out() == null ? "null" : q(it.out())).append('}');
        }
        sb.append("],\"missing\":[");
        for (int i = 0; i < missing.size(); i++) {
            sb.append(i > 0 ? "," : "").append(q(missing.get(i)));
        }
        return sb.append("]}\n").toString();
    }

    private static String q(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c < 0x20 || c >= 0x7f) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }
}
