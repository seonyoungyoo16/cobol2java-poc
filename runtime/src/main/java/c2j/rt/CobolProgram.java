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

    /** CALL 'PROG' USING ... 에 해당. */
    public final void call(Area... args) {
        bindLinkage(args);
        try {
            procedureDivision();
        } catch (Goback g) {
            // 정상 종료
        } finally {
            Cob.out.flush();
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
