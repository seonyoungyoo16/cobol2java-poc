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
        Cob.resetReturnCode();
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
     * CALL '프로그램' USING 항목... (BY REFERENCE). 하위 항목은 복사해 넘기고 되돌려 쓴다 (RT-40).
     * 피호출 프로그램은 실행 단위에서 한 번만 만들어 WORKING-STORAGE 와 열린 파일이 호출 사이에 유지된다.
     */
    protected final void callProgram(String program, Field... args) {
        if (program.equals("CEE3ABD")) {
            Cob.call(program, args);
            return;
        }
        invokeWith(Cob.subprogram(program, getClass()), program, args);
    }

    /** CALL ... ON EXCEPTION: 피호출 프로그램이 없으면 부르지 않고 false (RT-40). */
    protected final boolean callProgramIfAvailable(String program, Field... args) {
        if (program.equals("CEE3ABD")) {
            callProgram(program, args);
            return true;
        }
        CobolProgram sub = Cob.findSubprogram(program, getClass());
        if (sub == null) {
            return false;
        }
        invokeWith(sub, program, args);
        return true;
    }

    /**
     * 01 레벨 항목은 그 Area 를 그대로 넘긴다. 하위 항목은 같은 길이의 Area 에 복사해 넘기고 돌아온 뒤 되돌려 쓴다
     * (BY REFERENCE 와 같은 결과. 같은 저장 영역을 겹쳐 넘기면 결과가 달라질 수 있어 거부한다: RT-40).
     */
    private static void invokeWith(CobolProgram sub, String program, Field[] args) {
        Area[] areas = new Area[args.length];
        boolean[] copied = new boolean[args.length];
        for (int i = 0; i < args.length; i++) {
            Field f = args[i];
            for (int j = 0; j < i; j++) {
                Field g = args[j];
                boolean overlap = g.area() == f.area() && g.offset() < f.offset() + f.length() && f.offset() < g.offset() + g.length();
                boolean whole = (f.offset() == 0 && f.length() == f.area().size()) && (g.offset() == 0 && g.length() == g.area().size());
                if (overlap && !whole) {
                    throw new CobolRuntimeException("CALL '" + program + "' USING " + g.cobolName + " and " + f.cobolName
                            + ": overlapping arguments are not supported");
                }
            }
            if (f.offset() == 0 && f.length() == f.area().size()) {
                areas[i] = f.area();
            } else {
                Area a = new Area(f.length());
                System.arraycopy(f.area().bytes, f.offset(), a.bytes, 0, f.length());
                areas[i] = a;
                copied[i] = true;
            }
        }
        try {
            sub.invoke(areas);
        } finally {
            for (int i = 0; i < args.length; i++) {
                if (copied[i]) {
                    System.arraycopy(areas[i].bytes, 0, args[i].area().bytes, args[i].offset(), args[i].length());
                }
            }
        }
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
        int rc;
        try {
            program.call(areas);
            rc = Cob.returnCode(); // GOBACK·STOP RUN: RETURN-CODE 가 종료 코드 (RT-32)
        } catch (Abend a) {
            Cob.out.flush();
            System.err.println(a.getMessage());
            rc = 16;
        }
        Cob.out.flush();
        System.exit(rc);
    }
}
