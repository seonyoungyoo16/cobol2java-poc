package c2j.conv;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 운영(z/OS) 데이터 수집 JCL. 프로그램을 실행하는 Job 단계의 DD 를 읽어 두 Job 을 만든다.
 * <ul>
 * <li>PRE: 원래 Job 실행 직전에 입력·갱신(I-O) 파일을 순차 데이터셋으로 떠 둔다 (IDCAMS REPRO, VSAM KSDS·PS 공통).</li>
 * <li>POST: 원래 Job 실행 직후 출력·갱신 파일을 떠 둔다. 새 세대(+1)로 만든 GDG 는 (0) 으로 읽는다.</li>
 * </ul>
 * 두 Job 모두 스냅샷 뒤에 은행 마스킹 유틸리티를 넣을 자리를 주석으로 남긴다. 수집 목록(capture.json)에는 DD 마다
 * 원래 데이터셋, 스냅샷 데이터셋, 받을 파일 이름, 레코드 길이, 코드 페이지 변환용 레코드 배치가 들어간다
 * (c2j.rt.tools.ZosImport 가 읽는다). JCL 은 EBCDIC 으로 올라가므로 주석은 영문 대문자로 쓴다.
 */
public final class ZosCapture {
    /** DD 하나의 수집 계획. role: INPUT·OUTPUT·IO. */
    public record Dd(String dd, String dsn, String generation, String organization, String role, int recordLength,
                     String preDsn, String postDsn, String layout) {
        boolean pre() {
            return !role.equals("OUTPUT");
        }

        boolean post() {
            return !role.equals("INPUT");
        }
    }

    /** 만든 결과. problems 는 수집에서 뺀 DD 와 이유. */
    public record Plan(String job, String step, String program, String hlq, List<Dd> dds, String preJcl, String postJcl,
                       List<String> problems) {
    }

    private ZosCapture() {
    }

    /** 원 Job 에서 이 프로그램을 실행하는 단계들. 없으면 빈 목록. */
    public static List<String> steps(List<String> jclLines, String program) {
        List<String> out = new ArrayList<>();
        for (DepGraph.Jcl.Stmt s : DepGraph.Jcl.parse(jclLines)) {
            if ("EXEC".equals(s.op) && program.equalsIgnoreCase(DepGraph.Jcl.keywords(s.operands).get("PGM"))) {
                out.add(s.name);
            }
        }
        return out;
    }

    /**
     * @param jclLines 원 Job JCL
     * @param step     단계 이름 (null 이면 프로그램을 실행하는 첫 단계)
     * @param hlq      스냅샷 데이터셋 앞머리 (예: C2JCAPT, PRD.PARITAS)
     */
    public static Plan plan(List<String> jclLines, CobolProgramModel m, String step, String hlq) {
        List<DepGraph.Jcl.Stmt> st = DepGraph.Jcl.parse(jclLines);
        String job = null;
        String found = null;
        Map<String, DepGraph.Jcl.Dd> dds = new LinkedHashMap<>();
        boolean in = false;
        String lastName = null;
        for (DepGraph.Jcl.Stmt s : st) {
            if ("JOB".equals(s.op)) {
                job = s.name;
            } else if ("EXEC".equals(s.op)) {
                in = m.programId.equalsIgnoreCase(DepGraph.Jcl.keywords(s.operands).get("PGM"))
                        && found == null && (step == null || step.equalsIgnoreCase(s.name));
                if (in) {
                    found = s.name;
                }
            } else if (in && "DD".equals(s.op)) {
                String name = s.name == null ? lastName : s.name;
                lastName = name;
                if (s.name != null && name != null) {
                    dds.putIfAbsent(name, DepGraph.Jcl.dd(s));
                }
            }
        }
        if (found == null) {
            throw new IllegalArgumentException("no step executes PGM=" + m.programId + (step == null ? "" : " named " + step));
        }
        job = job == null ? "JOB" : job;
        Map<String, Set<String>> modes = new LinkedHashMap<>();
        List<Ast.Stmt> all = new ArrayList<>(m.mainBody);
        m.paragraphs.forEach(p -> all.addAll(p.body()));
        Main.collectOpens(all, modes);
        List<Dd> out = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (CobolProgramModel.FileDef f : m.files.values()) {
            String assign = f.assign == null ? f.name : f.assign;
            DepGraph.Jcl.Dd dd = dds.get(assign);
            Set<String> md = modes.getOrDefault(f.name, Set.of());
            if (md.isEmpty()) {
                continue;
            }
            if (dd == null || dd.dsn() == null) {
                problems.add(assign + ": DD " + (dd == null ? "missing in step " + found : "has no DSN (SYSOUT or DUMMY)"));
                continue;
            }
            if (dd.dsn().startsWith("&") || dd.dsn().contains("*.")) {
                problems.add(assign + ": DSN " + dd.dsn() + " is a symbol or back-reference; resolve it before capture");
                continue;
            }
            String role = md.contains("I-O") || md.contains("INPUT") && (md.contains("OUTPUT") || md.contains("EXTEND")) ? "IO"
                    : md.contains("INPUT") ? "INPUT" : "OUTPUT";
            String layout = Main.layoutTsv(f, new ArrayList<>());
            Dd d = new Dd(assign, dd.dsn(), dd.gen(), f.organization.replace(' ', '_'), role, f.recordLength,
                    snapshot(hlq, job, found, assign, "PRE"), snapshot(hlq, job, found, assign, "POST"), layout);
            if (layout == null) {
                problems.add(assign + ": record layout is ambiguous (REDEFINES/OCCURS/several 01s); code page conversion needs a layout");
            }
            out.add(d);
        }
        return new Plan(job, found, m.programId, hlq, out, jcl(job, found, m.programId, hlq, out, true),
                jcl(job, found, m.programId, hlq, out, false), problems);
    }

    /** HLQ.JOB.STEP.DD.PRE — 44자를 넘으면 JOB 을 뺀다. 그래도 넘으면 실패. */
    static String snapshot(String hlq, String job, String step, String dd, String when) {
        String full = String.join(".", hlq, job, step, dd, when);
        if (full.length() > 44) {
            full = String.join(".", hlq, step, dd, when);
        }
        if (full.length() > 44) {
            throw new IllegalArgumentException("snapshot DSN longer than 44: " + full + " (shorten --hlq)");
        }
        for (String q : full.split("\\.")) {
            if (q.isEmpty() || q.length() > 8 || !q.matches("[A-Z#@$][A-Z0-9#@$-]*")) {
                throw new IllegalArgumentException("bad DSN qualifier '" + q + "' in " + full);
            }
        }
        return full;
    }

    private static String jcl(String job, String step, String program, String hlq, List<Dd> dds, boolean pre) {
        List<Dd> sel = dds.stream().filter(d -> pre ? d.pre() : d.post()).toList();
        String jobName = jobName(job, pre ? "B" : "A");
        List<String> l = new ArrayList<>();
        l.add("//" + pad(jobName, 8) + " JOB (ACCT),'PARITAS CAPTURE',CLASS=A,");
        l.add("//             MSGCLASS=X,NOTIFY=&SYSUID");
        l.add("//*");
        l.add("//* PARITAS PRODUCTION DATA CAPTURE - " + (pre ? "BEFORE" : "AFTER") + " " + job + " " + step);
        l.add("//* PROGRAM " + program + ". SUBMIT THIS JOB " + (pre ? "RIGHT BEFORE" : "RIGHT AFTER") + " THE ORIGINAL");
        l.add("//* JOB, WITH NO OTHER UPDATE TO THESE DATASETS IN BETWEEN.");
        l.add("//* SNAPSHOTS ARE PLAIN FB DATASETS. TRANSFER THEM IN BINARY.");
        l.add("//*");
        if (sel.isEmpty()) {
            l.add("//NOTHING  EXEC PGM=IEFBR14");
            return String.join("\n", l) + "\n";
        }
        l.add("//SNAP     EXEC PGM=IDCAMS");
        l.add("//SYSPRINT DD SYSOUT=*");
        int i = 1;
        for (Dd d : sel) {
            String src = d.dsn();
            if (d.generation() != null) {
                // 원래 Job 이 새 세대(+1)를 만들었으면 실행 뒤에는 그것이 (0)
                String g = !pre && d.generation().startsWith("+") ? "0" : d.generation();
                src = src + "(" + g + ")";
            }
            l.add("//I" + pad(String.valueOf(i), 7) + " DD DISP=SHR,DSN=" + src);
            l.add("//O" + pad(String.valueOf(i), 7) + " DD DSN=" + (pre ? d.preDsn() : d.postDsn()) + ",");
            l.add("//            DISP=(NEW,CATLG,DELETE),UNIT=SYSDA,");
            l.add("//            SPACE=(CYL,(10,10),RLSE),");
            l.add("//            DCB=(RECFM=FB,LRECL=" + d.recordLength() + ",BLKSIZE=0)");
            i++;
        }
        l.add("//SYSIN    DD *");
        for (int k = 1; k < i; k++) {
            l.add("  REPRO INFILE(I" + k + ") OUTFILE(O" + k + ")");
        }
        l.add("/*");
        l.add("//*");
        l.add("//* MASKING SLOT: IF THE DATA MAY NOT LEAVE THE LPAR AS IS, RUN THE");
        l.add("//* BANK-APPROVED MASKING UTILITY ON EACH SNAPSHOT HERE. MASKING MUST");
        l.add("//* BE DETERMINISTIC AND THE SAME FOR BEFORE AND AFTER SNAPSHOTS, AND");
        l.add("//* MUST NOT TOUCH FIELDS USED IN CALCULATIONS OR KEYS.");
        l.add("//*MASK    EXEC PGM=MASKPGM");
        int k = 1;
        for (Dd d : sel) {
            l.add("//*M" + pad(String.valueOf(k), 6) + " DD DISP=OLD,DSN=" + (pre ? d.preDsn() : d.postDsn()));
            k++;
        }
        return String.join("\n", l) + "\n";
    }

    /** 원 Job 이름 앞 7자 + B(실행 전)·A(실행 뒤). */
    static String jobName(String job, String suffix) {
        String b = job.length() > 7 ? job.substring(0, 7) : job;
        return b + suffix;
    }

    private static String pad(String s, int n) {
        return s.length() >= n ? s : s + " ".repeat(n - s.length());
    }

    /** 수집 목록 (ZosImport 가 읽는다). */
    public static Map<String, Object> manifest(Plan p, String codepage) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("format", "paritas-zos-capture/1");
        m.put("program", p.program());
        m.put("job", p.job());
        m.put("step", p.step());
        m.put("hlq", p.hlq());
        m.put("codepage", codepage);
        List<Map<String, Object>> files = new ArrayList<>();
        for (Dd d : p.dds()) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("dd", d.dd());
            f.put("dsn", d.dsn());
            f.put("generation", d.generation());
            f.put("organization", d.organization());
            f.put("role", d.role());
            f.put("recordLength", d.recordLength());
            f.put("preDsn", d.pre() ? d.preDsn() : null);
            f.put("postDsn", d.post() ? d.postDsn() : null);
            f.put("preFile", d.pre() ? "pre/" + d.dd() + ".ebc" : null);
            f.put("postFile", d.post() ? "post/" + d.dd() + ".ebc" : null);
            f.put("layout", d.layout());
            files.add(f);
        }
        m.put("files", files);
        m.put("sysoutFile", "SYSOUT.txt");
        m.put("rcFile", "rc.txt");
        m.put("problems", p.problems());
        return m;
    }

    /** 받는 쪽 FTP 명령 (바이너리 전송: COMP-3·BINARY 바이트를 지킨다). */
    public static String ftpScript(Plan p) {
        StringBuilder sb = new StringBuilder("binary\n");
        for (Dd d : p.dds()) {
            if (d.pre()) {
                sb.append("get '").append(d.preDsn()).append("' pre/").append(d.dd()).append(".ebc\n");
            }
            if (d.post()) {
                sb.append("get '").append(d.postDsn()).append("' post/").append(d.dd()).append(".ebc\n");
            }
        }
        return sb.toString();
    }

    /** 수집 폴더에 둘 파일들 (경로 → 내용): pre.jcl, post.jcl, ftp.txt, capture.json, capture.tsv, layout/&lt;DD&gt;.layout.tsv. */
    public static Map<String, String> files(Plan p, String codepage, String jclMember) {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("pre.jcl", p.preJcl());
        out.put("post.jcl", p.postJcl());
        out.put("ftp.txt", ftpScript(p));
        Map<String, Object> man = manifest(p, codepage);
        man.put("jclMember", jclMember);
        out.put("capture.json", JsonOut.write(man) + "\n");
        // ZosImport 가 읽는 기계용 목록: dd 조직 역할 레코드길이 실행전파일 실행뒤파일 (없으면 -)
        StringBuilder tsv = new StringBuilder("# dd\torganization\trole\trecordLength\tpreFile\tpostFile\n");
        for (Dd d : p.dds()) {
            tsv.append(String.join("\t", d.dd(), d.organization(), d.role(), String.valueOf(d.recordLength()),
                    d.pre() ? "pre/" + d.dd() + ".ebc" : "-", d.post() ? "post/" + d.dd() + ".ebc" : "-")).append('\n');
            if (d.layout() != null) {
                out.put("layout/" + d.dd() + ".layout.tsv", d.layout());
            }
        }
        tsv.append("# codepage\t").append(codepage).append('\n');
        out.put("capture.tsv", tsv.toString());
        return out;
    }
}
