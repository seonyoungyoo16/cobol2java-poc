      * COMP-3 경계 (RT-03 보강): 홀수·짝수 자릿수, 부호 없는(F) 니블, 최대·최소값, -0,
      * 존드 ↔ 팩드 MOVE, 그룹 안의 팩드 바이트를 16진수로 확인 (FUNCTION ORD 로 바이트 값 출력).
       IDENTIFICATION DIVISION.
       PROGRAM-ID. PACKED.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 G.
          05 P5   PIC S9(5)    COMP-3.
          05 P4   PIC S9(4)    COMP-3.
          05 PU   PIC 9(3)     COMP-3.
          05 PV   PIC S9(7)V99 COMP-3.
          05 P1   PIC S9       COMP-3.
       01 GX REDEFINES G.
          05 GB   PIC X OCCURS 14.
       01 ZD     PIC S9(7)V99.
       01 ZU     PIC 9(5).
       01 I      PIC 99.
       01 HEXS   PIC X(16) VALUE "0123456789ABCDEF".
       01 HX     PIC X(28).
       01 N      PIC 999.
       PROCEDURE DIVISION.
           MOVE 12345 TO P5  MOVE -1234 TO P4  MOVE 7 TO PU
           MOVE -1234567.89 TO PV  MOVE -9 TO P1
           PERFORM SHOW-HEX
           MOVE -99999 TO P5  MOVE 9999 TO P4  MOVE 999 TO PU
           MOVE 9999999.99 TO PV  MOVE 0 TO P1
           PERFORM SHOW-HEX
           MOVE -0.001 TO PV
           MOVE -12 TO PU
           MOVE 123456 TO P5
           PERFORM SHOW-HEX
           COMPUTE PV = 0 - 0
           SUBTRACT 1 FROM P4
           ADD 1 TO P4
           PERFORM SHOW-HEX
           MOVE -1234567.89 TO PV
           MOVE PV TO ZD
           DISPLAY "ZD " ZD
           MOVE PV TO ZU
           DISPLAY "ZU " ZU
           MOVE ZD TO P5
           DISPLAY "P5 " P5
           COMPUTE PV = PV * 1.5
           DISPLAY "PV " PV
           COMPUTE PV ROUNDED = PV / 7
           DISPLAY "PV7 " PV
           IF PV < 0 DISPLAY "NEG" END-IF
           STOP RUN.
       SHOW-HEX.
           MOVE SPACES TO HX
           PERFORM VARYING I FROM 1 BY 1 UNTIL I > 14
             COMPUTE N = FUNCTION ORD(GB(I)) - 1
             MOVE HEXS(N / 16 + 1:1) TO HX(I * 2 - 1:1)
             MOVE HEXS(FUNCTION MOD(N, 16) + 1:1) TO HX(I * 2:1)
           END-PERFORM
           DISPLAY "HEX " HX " " P5 " " P4 " " PU " " PV " " P1.
