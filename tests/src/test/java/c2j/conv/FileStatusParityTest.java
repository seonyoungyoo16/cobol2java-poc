package c2j.conv;

import c2j.rt.Cob;
import c2j.rt.CobolProgram;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static c2j.conv.ParserTest.fixed;
import static org.junit.jupiter.api.Assertions.*;

/**
 * NIST CCVS85 가 드러낸 파일 처리 오변환 (docs/spec/verification-depth.md 8절): SELECT OPTIONAL, 순차 파일 OPEN I-O·REWRITE,
 * CLOSE … WITH LOCK, 레코드 길이가 여럿인 FD (01 길이가 다름, RECORD CONTAINS m TO n, DEPENDING ON 없는 RECORD VARYING).
 * 기댓값은 같은 프로그램을 c2j-gnucobol:3 (GnuCOBOL 3.1.2, -fsign=EBCDIC -fassign-clause=external) 에서 실행한
 * 표준 출력과 순차 파일 바이트다. 색인 파일의 데이터셋 형식은 GnuCOBOL 과 다르므로 프로그램이 읽은 결과로만 비교한다.
 */
class FileStatusParityTest {
    @TempDir
    Path dir;
    private final PrintStream original = Cob.out;
    private final List<String> props = new ArrayList<>();

    @AfterEach
    void restore() {
        Cob.out = original;
        props.forEach(System::clearProperty);
    }

    private static final String[] FSTAT = {
            "IDENTIFICATION DIVISION.",
            "PROGRAM-ID. FSTAT.",
            "ENVIRONMENT DIVISION.",
            "INPUT-OUTPUT SECTION.",
            "FILE-CONTROL.",
            "    SELECT OPTIONAL OPTF ASSIGN TO OPTDD FILE STATUS IS ST.",
            "    SELECT OPTIONAL OPTE ASSIGN TO OPEDD FILE STATUS IS ST.",
            "    SELECT NOPF ASSIGN TO NOPDD FILE STATUS IS ST.",
            "    SELECT SEQF ASSIGN TO SEQDD FILE STATUS IS ST.",
            "    SELECT OPTIONAL OIX ASSIGN TO OIXDD ORGANIZATION INDEXED",
            "        ACCESS DYNAMIC RECORD KEY IS OIX-K FILE STATUS IS ST.",
            "    SELECT OPTIONAL OIE ASSIGN TO OIEDD ORGANIZATION INDEXED",
            "        ACCESS SEQUENTIAL RECORD KEY IS OIE-K FILE STATUS IS ST.",
            "    SELECT NIX ASSIGN TO NIXDD ORGANIZATION INDEXED",
            "        ACCESS DYNAMIC RECORD KEY IS NIX-K FILE STATUS IS ST.",
            "DATA DIVISION.",
            "FILE SECTION.",
            "FD  OPTF.",
            "01  OPTF-R PIC X(4).",
            "FD  OPTE.",
            "01  OPTE-R PIC X(4).",
            "FD  NOPF.",
            "01  NOPF-R PIC X(4).",
            "FD  SEQF.",
            "01  SEQF-R PIC X(4).",
            "FD  OIX.",
            "01  OIX-R.",
            "    05 OIX-K PIC X(2).",
            "    05 FILLER PIC X(2).",
            "FD  OIE.",
            "01  OIE-R.",
            "    05 OIE-K PIC X(2).",
            "    05 FILLER PIC X(2).",
            "FD  NIX.",
            "01  NIX-R.",
            "    05 NIX-K PIC X(2).",
            "    05 FILLER PIC X(2).",
            "WORKING-STORAGE SECTION.",
            "01  ST PIC XX.",
            "PROCEDURE DIVISION.",
            "    OPEN INPUT OPTF. DISPLAY \"OPT IN \" ST.",
            "    READ OPTF. DISPLAY \"OPT READ \" ST.",
            "    CLOSE OPTF. DISPLAY \"OPT CLOSE \" ST.",
            "    OPEN I-O OPTF. DISPLAY \"OPT IO \" ST.",
            "    READ OPTF. DISPLAY \"OPT IO READ \" ST.",
            "    WRITE OPTF-R. DISPLAY \"OPT IO WRITE \" ST.",
            "    CLOSE OPTF. DISPLAY \"OPT IO CLOSE \" ST.",
            "    OPEN INPUT OPTF. DISPLAY \"OPT IN2 \" ST.",
            "    CLOSE OPTF.",
            "    OPEN EXTEND OPTE. DISPLAY \"OPE EXT \" ST.",
            "    MOVE \"EEEE\" TO OPTE-R. WRITE OPTE-R. DISPLAY \"OPE WR \" ST.",
            "    CLOSE OPTE.",
            "    OPEN I-O NOPF. DISPLAY \"NOP IO \" ST.",
            "    OPEN EXTEND NOPF. DISPLAY \"NOP EXT \" ST.",
            "    OPEN INPUT NOPF. DISPLAY \"NOP IN \" ST.",
            "    CLOSE NOPF. DISPLAY \"NOP CLOSE \" ST.",
            "    OPEN OUTPUT SEQF.",
            "    MOVE \"1111\" TO SEQF-R. WRITE SEQF-R.",
            "    MOVE \"2222\" TO SEQF-R. WRITE SEQF-R.",
            "    CLOSE SEQF.",
            "    OPEN I-O SEQF. DISPLAY \"SEQ IO \" ST.",
            "    REWRITE SEQF-R. DISPLAY \"SEQ RW0 \" ST.",
            "    READ SEQF. DISPLAY \"SEQ READ \" ST \" \" SEQF-R.",
            "    MOVE \"XXXX\" TO SEQF-R. REWRITE SEQF-R.",
            "    DISPLAY \"SEQ RW \" ST.",
            "    REWRITE SEQF-R. DISPLAY \"SEQ RW2 \" ST.",
            "    WRITE SEQF-R. DISPLAY \"SEQ WR \" ST.",
            "    READ SEQF. DISPLAY \"SEQ READ2 \" ST \" \" SEQF-R.",
            "    READ SEQF. DISPLAY \"SEQ READ3 \" ST.",
            "    REWRITE SEQF-R. DISPLAY \"SEQ RW3 \" ST.",
            "    CLOSE SEQF WITH LOCK. DISPLAY \"SEQ LOCK \" ST.",
            "    OPEN INPUT SEQF. DISPLAY \"SEQ IN LOCKED \" ST.",
            "    OPEN OUTPUT SEQF. DISPLAY \"SEQ OUT LOCKED \" ST.",
            "    CLOSE SEQF. DISPLAY \"SEQ CLOSE LOCKED \" ST.",
            "    OPEN INPUT SEQF. DISPLAY \"SEQ IN AFTER \" ST.",
            "    READ SEQF. DISPLAY \"SEQ READ4 \" ST \" \" SEQF-R.",
            "    CLOSE SEQF. DISPLAY \"SEQ CLOSE \" ST.",
            "    CLOSE SEQF. DISPLAY \"SEQ CLOSE2 \" ST.",
            "    OPEN I-O OIX. DISPLAY \"OIX IO \" ST.",
            "    MOVE \"K1zz\" TO OIX-R. WRITE OIX-R. DISPLAY \"OIX WR \" ST.",
            "    CLOSE OIX. DISPLAY \"OIX CLOSE \" ST.",
            "    OPEN INPUT OIX. DISPLAY \"OIX IN \" ST.",
            "    MOVE \"K1\" TO OIX-K. READ OIX. DISPLAY \"OIX RD \" ST \" \" OIX-R.",
            "    CLOSE OIX WITH LOCK. DISPLAY \"OIX LOCK \" ST.",
            "    OPEN INPUT OIX. DISPLAY \"OIX IN LOCKED \" ST.",
            "    OPEN EXTEND OIE. DISPLAY \"OIE EXT \" ST.",
            "    MOVE \"K5ee\" TO OIE-R. WRITE OIE-R. DISPLAY \"OIE WR \" ST.",
            "    CLOSE OIE.",
            "    OPEN INPUT OIE. READ OIE. DISPLAY \"OIE RD \" ST \" \" OIE-R.",
            "    CLOSE OIE.",
            "    OPEN I-O NIX. DISPLAY \"NIX IO \" ST.",
            "    OPEN EXTEND NIX. DISPLAY \"NIX EXT \" ST.",
            "    OPEN INPUT NIX. DISPLAY \"NIX IN \" ST.",
            "    STOP RUN."
    };

    private static final String[] MLEN = {
            "IDENTIFICATION DIVISION.",
            "PROGRAM-ID. MLEN.",
            "ENVIRONMENT DIVISION.",
            "INPUT-OUTPUT SECTION.",
            "FILE-CONTROL.",
            "    SELECT VF ASSIGN TO VFDD FILE STATUS IS ST.",
            "    SELECT QF ASSIGN TO QFDD FILE STATUS IS ST.",
            "    SELECT KF ASSIGN TO KFDD FILE STATUS IS ST.",
            "    SELECT AF ASSIGN TO AFDD FILE STATUS IS ST.",
            "    SELECT BF ASSIGN TO BFDD FILE STATUS IS ST.",
            "    SELECT YF ASSIGN TO YFDD FILE STATUS IS ST.",
            "    SELECT DF ASSIGN TO DFDD FILE STATUS IS ST.",
            "    SELECT LF ASSIGN TO LFDD ORGANIZATION LINE SEQUENTIAL",
            "        FILE STATUS IS ST.",
            "    SELECT XF ASSIGN TO XFDD ORGANIZATION INDEXED",
            "        ACCESS DYNAMIC RECORD KEY IS XK FILE STATUS IS ST.",
            "DATA DIVISION.",
            "FILE SECTION.",
            "FD  VF.",
            "01  V1 PIC X(5).",
            "01  V2 PIC X(8).",
            "FD  QF RECORD CONTAINS 3 TO 8 CHARACTERS.",
            "01  Q1 PIC X(8).",
            "FD  KF RECORD CONTAINS 8 CHARACTERS.",
            "01  K1 PIC X(5).",
            "01  K2 PIC X(8).",
            "FD  AF RECORD CONTAINS 8 CHARACTERS.",
            "01  A1 PIC X(8).",
            "FD  BF RECORD 10.",
            "01  B1 PIC X(8).",
            "FD  YF RECORD IS VARYING IN SIZE FROM 3 TO 8 CHARACTERS.",
            "01  Y1 PIC X(6).",
            "FD  DF RECORD IS VARYING IN SIZE FROM 2 TO 6 DEPENDING ON WL.",
            "01  D1 PIC X(6).",
            "FD  LF.",
            "01  L1 PIC X(5).",
            "01  L2 PIC X(8).",
            "FD  XF RECORD CONTAINS 4 TO 9 CHARACTERS.",
            "01  X1.",
            "    05 XK PIC X(2).",
            "    05 FILLER PIC X(2).",
            "01  X2.",
            "    05 FILLER PIC X(4).",
            "    05 XT PIC X(5).",
            "WORKING-STORAGE SECTION.",
            "01  ST PIC XX.",
            "01  W3 PIC X(3) VALUE \"WWW\".",
            "01  WL PIC 9(4) COMP.",
            "PROCEDURE DIVISION.",
            "    OPEN OUTPUT VF QF KF AF BF YF DF LF XF.",
            "    MOVE \"BBBBBBBB\" TO V2. MOVE \"AAAAA\" TO V1. WRITE V1.",
            "    MOVE \"BBBBBBBB\" TO V2. WRITE V2.",
            "    WRITE V1 FROM W3. DISPLAY \"VF \" ST.",
            "    MOVE \"CCCCCCCC\" TO Q1. WRITE Q1. DISPLAY \"QF \" ST.",
            "    MOVE \"KKKKKKKK\" TO K2. MOVE \"kkkkk\" TO K1. WRITE K1.",
            "    WRITE K2.",
            "    MOVE \"aaaaaaaa\" TO A1. WRITE A1.",
            "    MOVE \"bbbbbbbb\" TO B1. WRITE B1.",
            "    MOVE \"YYYYYYYY\" TO Y1. WRITE Y1. DISPLAY \"YF \" ST.",
            "    MOVE \"ABCDEF\" TO D1. MOVE 2 TO WL. WRITE D1.",
            "    MOVE 6 TO WL. WRITE D1.",
            "    MOVE 7 TO WL. WRITE D1. DISPLAY \"DF7 \" ST.",
            "    MOVE \"LLLLLLLL\" TO L2. MOVE \"lll  \" TO L1. WRITE L1.",
            "    WRITE L2.",
            "    MOVE \"K2xxXXXXX\" TO X2. MOVE \"K1xx\" TO X1. WRITE X1.",
            "    DISPLAY \"XF1 \" ST.",
            "    MOVE \"K2xxXXXXX\" TO X2. WRITE X2. DISPLAY \"XF2 \" ST.",
            "    CLOSE VF QF KF AF BF YF DF LF XF.",
            "    OPEN INPUT VF KF DF XF.",
            "    MOVE ALL \"Z\" TO V2. READ VF. DISPLAY \"VR1 \" ST \" [\" V2 \"]\".",
            "    MOVE ALL \"Z\" TO V2. READ VF. DISPLAY \"VR2 \" ST \" [\" V2 \"]\".",
            "    MOVE ALL \"Z\" TO V2. READ VF. DISPLAY \"VR3 \" ST \" [\" V2 \"]\".",
            "    READ VF. DISPLAY \"VR4 \" ST.",
            "    MOVE ALL \"Z\" TO K2. READ KF. DISPLAY \"KR1 \" ST \" [\" K2 \"]\".",
            "    MOVE 0 TO WL. MOVE ALL \"Z\" TO D1. READ DF.",
            "    DISPLAY \"DR1 \" ST \" \" WL \" \" D1.",
            "    MOVE ALL \"Z\" TO D1. READ DF. DISPLAY \"DR2 \" ST \" \" WL \" \" D1.",
            "    MOVE ALL \"Z\" TO X2. MOVE \"K1\" TO XK. READ XF.",
            "    DISPLAY \"XR1 \" ST \" [\" X2 \"]\".",
            "    MOVE ALL \"Z\" TO X2. MOVE \"K2\" TO XK. READ XF.",
            "    DISPLAY \"XR2 \" ST \" [\" X2 \"]\".",
            "    CLOSE VF KF DF XF.",
            "    OPEN I-O VF. DISPLAY \"VIO \" ST.",
            "    READ VF. DISPLAY \"VIR \" ST \" \" V1.",
            "    MOVE \"33333333\" TO V2. REWRITE V2. DISPLAY \"VRW-V2 \" ST.",
            "    REWRITE V1. DISPLAY \"VRW-V1 \" ST.",
            "    READ VF. DISPLAY \"VIR2 \" ST \" \" V2.",
            "    MOVE \"44\" TO V1. REWRITE V2. DISPLAY \"VRW2 \" ST.",
            "    CLOSE VF.",
            "    OPEN I-O XF. MOVE \"K1\" TO XK. READ XF.",
            "    MOVE \"K1yyYYYYY\" TO X2. REWRITE X2. DISPLAY \"XRW \" ST.",
            "    CLOSE XF.",
            "    OPEN INPUT XF. MOVE ALL \"Z\" TO X2. MOVE \"K1\" TO XK. READ XF.",
            "    DISPLAY \"XR3 \" ST \" [\" X2 \"]\".",
            "    CLOSE XF.",
            "    STOP RUN."
    };

    /** 색인 파일 REWRITE: 마지막 READ·WRITE 의 레코드 길이만큼 저장한다 (BDB 실측, REWRITE 에 쓴 01 의 길이가 아님). */
    private static final String[] PXRW = {
            "IDENTIFICATION DIVISION.",
            "PROGRAM-ID. PXRW.",
            "ENVIRONMENT DIVISION.",
            "INPUT-OUTPUT SECTION.",
            "FILE-CONTROL.",
            "    SELECT XF ASSIGN TO XFDD ORGANIZATION INDEXED",
            "        ACCESS DYNAMIC RECORD KEY IS XK FILE STATUS IS ST.",
            "DATA DIVISION.",
            "FILE SECTION.",
            "FD  XF RECORD CONTAINS 4 TO 9 CHARACTERS.",
            "01  X1.",
            "    05 XK PIC X(2).",
            "    05 FILLER PIC X(2).",
            "01  X2.",
            "    05 FILLER PIC X(4).",
            "    05 XT PIC X(5).",
            "WORKING-STORAGE SECTION.",
            "01  ST PIC XX.",
            "PROCEDURE DIVISION.",
            "    OPEN OUTPUT XF.",
            "    MOVE \"K1xx\" TO X1. WRITE X1.",
            "    MOVE \"K2xxXXXXX\" TO X2. WRITE X2.",
            "    MOVE \"K3xxXXXXX\" TO X2. WRITE X2.",
            "    CLOSE XF.",
            "    OPEN I-O XF.",
            "    MOVE \"K1yyYYYYY\" TO X2. REWRITE X2. DISPLAY \"RW1 \" ST.",
            "    MOVE \"K2yyYYYYY\" TO X2. REWRITE X1. DISPLAY \"RW2 \" ST.",
            "    MOVE \"K3\" TO XK. READ XF.",
            "    MOVE \"K3yyYYYYY\" TO X2. REWRITE X1. DISPLAY \"RW3 \" ST.",
            "    CLOSE XF.",
            "    OPEN INPUT XF.",
            "    MOVE ALL \"Z\" TO X2. MOVE \"K1\" TO XK. READ XF.",
            "    DISPLAY \"R1 \" ST \" [\" X2 \"]\".",
            "    MOVE ALL \"Z\" TO X2. MOVE \"K2\" TO XK. READ XF.",
            "    DISPLAY \"R2 \" ST \" [\" X2 \"]\".",
            "    MOVE ALL \"Z\" TO X2. MOVE \"K3\" TO XK. READ XF.",
            "    DISPLAY \"R3 \" ST \" [\" X2 \"]\".",
            "    CLOSE XF.",
            "    STOP RUN."
    };

    private JavaGenerator.Result convert(String... lines) throws Exception {
        Path f = dir.resolve("T.cbl");
        Files.writeString(f, fixed(lines));
        Lexer lx = new Lexer(List.of(dir));
        lx.lexFile(f);
        return new JavaGenerator(Parser.parse(lx, "T.cbl"), "gen").generate();
    }

    /** ASSIGN 이름마다 dir 아래 같은 이름의 파일을 쓰게 하고 실행한 표준 출력. */
    private String run(String[] program, String... assigns) throws Exception {
        for (String a : assigns) {
            System.setProperty("dd." + a, dir.resolve(a).toString());
            props.add("dd." + a);
        }
        JavaGenerator.Result r = convert(program);
        assertTrue(r.ok(), r.errors().toString());
        CobolProgram p = (CobolProgram) InMemoryJava.compile("gen." + r.className(), r.source()).getDeclaredConstructor().newInstance();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        Cob.out = new PrintStream(bos, true, StandardCharsets.ISO_8859_1);
        try {
            p.call(p.parmAreas(null));
        } finally {
            Cob.out.flush();
        }
        return bos.toString(StandardCharsets.ISO_8859_1);
    }

    private String hex(String file) throws Exception {
        return HexFormat.ofDelimiter(" ").formatHex(Files.readAllBytes(dir.resolve(file)));
    }

    @Test
    void optionalOpenIoAndCloseWithLockMatchGnuCobol() throws Exception {
        String out = run(FSTAT, "OPTDD", "OPEDD", "NOPDD", "SEQDD", "OIXDD", "OIEDD", "NIXDD");
        assertEquals(
                "OPT IN 05\n" +
                "OPT READ 10\n" +
                "OPT CLOSE 00\n" +
                "OPT IO 05\n" +
                "OPT IO READ 10\n" +
                "OPT IO WRITE 48\n" +
                "OPT IO CLOSE 00\n" +
                "OPT IN2 00\n" +
                "OPE EXT 05\n" +
                "OPE WR 00\n" +
                "NOP IO 35\n" +
                "NOP EXT 35\n" +
                "NOP IN 35\n" +
                "NOP CLOSE 42\n" +
                "SEQ IO 00\n" +
                "SEQ RW0 43\n" +
                "SEQ READ 00 1111\n" +
                "SEQ RW 00\n" +
                "SEQ RW2 43\n" +
                "SEQ WR 48\n" +
                "SEQ READ2 00 2222\n" +
                "SEQ READ3 10\n" +
                "SEQ RW3 43\n" +
                "SEQ LOCK 00\n" +
                "SEQ IN LOCKED 38\n" +
                "SEQ OUT LOCKED 38\n" +
                "SEQ CLOSE LOCKED 00\n" +
                "SEQ IN AFTER 00\n" +
                "SEQ READ4 00 XXXX\n" +
                "SEQ CLOSE 00\n" +
                "SEQ CLOSE2 42\n" +
                "OIX IO 05\n" +
                "OIX WR 00\n" +
                "OIX CLOSE 00\n" +
                "OIX IN 00\n" +
                "OIX RD 00 K1zz\n" +
                "OIX LOCK 00\n" +
                "OIX IN LOCKED 38\n" +
                "OIE EXT 05\n" +
                "OIE WR 00\n" +
                "OIE RD 00 K5ee\n" +
                "NIX IO 35\n" +
                "NIX EXT 35\n" +
                "NIX IN 35\n",
                out);
        assertEquals("58 58 58 58 32 32 32 32", hex("SEQDD"), "OPEN I-O 의 REWRITE 는 읽은 레코드 자리에 덮어쓴다");
        assertEquals("45 45 45 45", hex("OPEDD"));
        assertTrue(Files.exists(dir.resolve("OPTDD")), "OPTIONAL 파일 OPEN I-O 는 파일을 만든다");
        assertFalse(Files.exists(dir.resolve("NOPDD")), "OPTIONAL 이 아니면 만들지 않는다 (35)");
        assertFalse(Files.exists(dir.resolve("NIXDD")));
    }

    @Test
    void severalRecordLengthsMatchGnuCobol() throws Exception {
        String out = run(MLEN, "VFDD", "QFDD", "KFDD", "AFDD", "BFDD", "YFDD", "DFDD", "LFDD", "XFDD");
        assertEquals(
                "VF 00\n" +
                "QF 00\n" +
                "YF 00\n" +
                "DF7 00\n" +
                "XF1 00\n" +
                "XF2 00\n" +
                "VR1 00 [AAAAAZZZ]\n" +
                "VR2 00 [BBBBBBBB]\n" +
                "VR3 00 [WWW  ZZZ]\n" +
                "VR4 10\n" +
                "KR1 00 [kkkkkZZZ]\n" +
                "DR1 00 0002 ABZZZZ\n" +
                "DR2 00 0006 ABCDEF\n" +
                "XR1 00 [K1xxZZZZZ]\n" +
                "XR2 00 [K2xxXXXXX]\n" +
                "VIO 00\n" +
                "VIR 00 AAAAA\n" +
                "VRW-V2 44\n" +
                "VRW-V1 43\n" +
                "VIR2 00 BBBBBBBB\n" +
                "VRW2 00\n" +
                "XRW 00\n" +
                "XR3 00 [K1yyZZZZZ]\n",
                out);
        assertEquals("00 05 00 00 41 41 41 41 41 00 08 00 00 34 34 20 20 20 42 42 42 00 05 00 00 57 57 57 20 20", hex("VFDD"), "VFDD");
        assertEquals("00 08 00 00 43 43 43 43 43 43 43 43", hex("QFDD"), "QFDD");
        assertEquals("00 05 00 00 6b 6b 6b 6b 6b 00 08 00 00 6b 6b 6b 6b 6b 4b 4b 4b", hex("KFDD"), "KFDD");
        assertEquals("61 61 61 61 61 61 61 61", hex("AFDD"), "AFDD");
        assertEquals("00 08 00 00 62 62 62 62 62 62 62 62", hex("BFDD"), "BFDD");
        assertEquals("00 06 00 00 59 59 59 59 59 59", hex("YFDD"), "YFDD");
        assertEquals("00 02 00 00 41 42 00 06 00 00 41 42 43 44 45 46 00 06 00 00 41 42 43 44 45 46", hex("DFDD"), "DFDD");
        assertEquals("6c 6c 6c 0a 6c 6c 6c 20 20 4c 4c 4c 0a", hex("LFDD"), "LFDD");
    }

    @Test
    void indexedRewriteKeepsCurrentRecordLength() throws Exception {
        assertEquals("RW1 00\nRW2 00\nRW3 00\nR1 00 [K1yyYYYYY]\nR2 00 [K2yyYYYYY]\nR3 00 [K3yyYYYYY]\n", run(PXRW, "XFDD"));
    }

    @Test
    void recordLengthRangeFollowsCobc() throws Exception {
        JavaGenerator.Result r = convert(MLEN);
        assertTrue(r.ok(), r.errors().toString());
        assertTrue(r.source().contains(".variable(5, 8)"), "01 길이 5·8 → 가변");
        assertTrue(r.source().contains(".variable(3, 8)"), "RECORD CONTAINS 3 TO 8");
        assertTrue(r.source().contains(".variable(8, 8)"), "RECORD 10 은 최대 10 이지만 레코드 영역(8)까지만 쓴다");
        assertTrue(r.source().contains(".varying(2, 6, "), "DEPENDING ON");
        assertTrue(r.source().contains("CobolFile.optional(") == false);
    }

    @Test
    void lineSequentialOpenIoAndAdvancingToVariableFileAreRejected() throws Exception {
        String[] head = {"IDENTIFICATION DIVISION.", "PROGRAM-ID. T.", "ENVIRONMENT DIVISION.", "INPUT-OUTPUT SECTION.",
                "FILE-CONTROL.", "    SELECT LF ASSIGN TO LFDD ORGANIZATION LINE SEQUENTIAL.",
                "    SELECT VF ASSIGN TO VFDD.",
                "DATA DIVISION.", "FILE SECTION.", "FD  LF.", "01  L1 PIC X(4).", "FD  VF.", "01  V1 PIC X(4).", "01  V2 PIC X(6).",
                "PROCEDURE DIVISION."};
        JavaGenerator.Result r = convert(concat(head, "    OPEN I-O LF.", "    STOP RUN."));
        assertFalse(r.ok());
        assertTrue(r.errors().toString().contains("OPEN I-O of LINE SEQUENTIAL"), r.errors().toString());
        r = convert(concat(head, "    OPEN OUTPUT VF.", "    WRITE V1 AFTER ADVANCING 1 LINE.", "    STOP RUN."));
        assertFalse(r.ok());
        assertTrue(r.errors().toString().contains("several record lengths"), r.errors().toString());
    }

    private static String[] concat(String[] head, String... tail) {
        String[] all = new String[head.length + tail.length];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(tail, 0, all, head.length, tail.length);
        return all;
    }
}
