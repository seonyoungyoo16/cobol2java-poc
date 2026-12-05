      * 검증 하네스 전용: GnuCOBOL에는 LE 서비스 CEE3ABD가 없다.
      * 메인프레임의 사용자 ABEND를 "SYSERR 메시지 + 반환 코드 16"으로
      * 대응시킨다. Java 런타임(c2j.rt.Abend → 종료 코드 16)과 같은 규칙.
       IDENTIFICATION DIVISION.
       PROGRAM-ID. CEE3ABD.
       DATA DIVISION.
       LINKAGE SECTION.
       01  LK-ABCODE                 PIC S9(9) BINARY.
       01  LK-TIMING                 PIC S9(9) BINARY.
       PROCEDURE DIVISION USING LK-ABCODE LK-TIMING.
           DISPLAY 'CEE3ABD ABEND ' LK-ABCODE UPON SYSERR
           MOVE 16 TO RETURN-CODE
           STOP RUN.
