package c2j.rt;

/** 변환된 COBOL 프로그램의 공통 틀. */
public abstract class CobolProgram {

    /** LINKAGE SECTION 01 항목별 크기 (PROCEDURE DIVISION USING 순서). */
    protected int[] linkageSizes() {
        return new int[0];
    }

    /** 호출자가 넘긴 영역에 LINKAGE 항목을 연결한다 (BY REFERENCE). */
    protected void bindLinkage(Area[] args) {
    }

    protected abstract void procedureDivision();

    /** GOBACK / EXIT PROGRAM. */
    protected final void goback() {
        throw new Goback(false);
    }

    /** STOP RUN. */
    protected final void stopRun() {
        throw new Goback(true);
    }

    // ── GO TO 가 있는 프로그램: 문단을 번호로 실행한다 ──────────────────────

    /** 문단 수 (GO TO 가 있는 프로그램만 재정의). */
    protected int paragraphCount() {
        return 0;
    }

    /** 번호로 문단 하나를 실행 (GO TO 가 있는 프로그램만 재정의). */
    protected void paragraph(int index) {
        throw new IllegalStateException("paragraph " + index + " is not defined");
    }

    /** GO TO 문단. */
    protected final void goTo(int index) {
        throw new GoTo(index);
    }

    /** GO TO 문단1 문단2 ... DEPENDING ON 값. 값이 1..n 밖이면 아무 일 없이 다음 문장으로 간다. */
    protected final void goToDepending(int value, int... targets) {
        if (value >= 1 && value <= targets.length) {
            throw new GoTo(targets[value - 1]);
        }
    }

    /**
     * PERFORM from THRU to. 문단을 순서대로 실행하고, to 문단이 끝까지 실행되면 돌아온다.
     * 그 사이 GO TO 가 나오면 대상 문단부터 이어 간다 (범위 밖으로 나가도 PERFORM 은 살아 있고,
     * 언젠가 to 문단 끝에 닿으면 돌아온다). 가장 안쪽 PERFORM 의 끝만 본다 (GnuCOBOL 과 같음).
     * 마지막 문단을 지나 절차부 끝에 닿으면 프로그램이 끝난다.
     */
    protected final void performRange(int from, int to) {
        int p = from;
        while (true) {
            try {
                paragraph(p);
            } catch (GoTo g) {
                p = g.target;
                continue;
            }
            if (p == to) {
                return;
            }
            if (++p >= paragraphCount()) {
                goback();
            }
        }
    }

    /** 실행 단위의 첫 프로그램으로 실행한다. GOBACK·STOP RUN 모두 여기서 끝난다. */
    public final void call(Area... args) {
        try {
            invoke(args);
        } catch (Goback g) {
            // STOP RUN
        } finally {
            Cob.closeOpenFiles(); // 실행 단위 끝: 닫지 않은 파일은 자동으로 닫는다 (GnuCOBOL·z/OS LE 와 같음)
            Cob.out.flush();
        }
    }

    /** 다른 프로그램이 부를 때: GOBACK 은 호출자로 돌아가고, STOP RUN 은 실행 단위 전체를 끝내도록 밖으로 던진다. */
    final void invoke(Area[] args) {
        bindLinkage(args);
        try {
            procedureDivision();
        } catch (Goback g) {
            if (g.stopRun) {
                throw g;
            }
        }
    }

    /**
     * CALL '프로그램' USING 항목... (BY REFERENCE). 넘기는 항목은 01 레벨이어야 한다.
     * 피호출 프로그램은 실행 단위에서 한 번만 만들어 WORKING-STORAGE 와 열린 파일이 호출 사이에 유지된다.
     */
    protected final void callProgram(String program, Field... args) {
        if (program.equals("CEE3ABD")) {
            Cob.call(program, args);
            return;
        }
        CobolProgram sub = Cob.subprogram(program, getClass());
        Area[] areas = new Area[args.length];
        for (int i = 0; i < args.length; i++) {
            Field f = args[i];
            if (f.offset() != 0 || f.length() != f.area().size()) {
                throw new CobolRuntimeException("CALL '" + program + "' USING " + f.cobolName + ": only 01-level items can be passed");
            }
            areas[i] = f.area();
        }
        sub.invoke(areas);
    }

    /** LINKAGE 영역을 만들고, parm이 있으면 첫 영역에 [2바이트 길이 + 텍스트]로 채운다. */
    public final Area[] parmAreas(String parm) {
        int[] sizes = linkageSizes();
        Area[] areas = new Area[sizes.length];
        for (int i = 0; i < sizes.length; i++) {
            areas[i] = new Area(sizes[i]);
        }
        if (sizes.length > 0 && parm != null) {
            BinaryField len = new BinaryField("PARM-LENGTH", areas[0], 0, 4, 0, true);
            len.set(parm.length());
            new AlphaField("PARM-TEXT", areas[0], 2, sizes[0] - 2).setRaw(parm);
        }
        return areas;
    }

    /**
     * 배치 실행 진입점. z/OS 규약처럼 JCL PARM 문자열을 [2바이트 길이 + 텍스트] 영역으로 넘긴다.
     * 사용법: java ... Program [--parm 값]
     */
    public static void runMain(CobolProgram program, String[] args) {
        String parm = null;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--parm") && i + 1 < args.length) {
                parm = args[++i];
            }
        }
        Area[] areas = program.parmAreas(parm);
        int rc = 0;
        try {
            program.call(areas);
        } catch (Abend a) {
            Cob.out.flush();
            System.err.println(a.getMessage());
            rc = 16;
        }
        Cob.out.flush();
        System.exit(rc);
    }
}
