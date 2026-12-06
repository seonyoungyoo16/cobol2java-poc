      * 배치 보강 프로브: 음수 0 MOVE (RT-33). CBTRN02C trn-bytes 의 '-0.00' 거래에서 발견
      * 보내는 쪽 부호가 음수이고 값이 0일 때 받는 쪽 부호가 어떻게 되는가
       IDENTIFICATION DIVISION.
       PROGRAM-ID. NEG0.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  SRC-Z               PIC S9(09)V99.
       01  SRC-ZX REDEFINES SRC-Z PIC X(11).
       01  DST-Z               PIC S9(09)V99.
       01  DST-ZX REDEFINES DST-Z PIC X(11).
       01  DST-S               PIC S9(05)V99.
       01  DST-SX REDEFINES DST-S PIC X(07).
       01  DST-P               PIC S9(09)V99 COMP-3.
       01  DST-PX REDEFINES DST-P PIC X(06).
       01  DST-U               PIC 9(09)V99.
       01  DST-B               PIC S9(09) COMP.
       01  DST-1               PIC S9V99.
       01  DST-1X REDEFINES DST-1 PIC X(03).
       01  BIG                 PIC S9(05)V999 VALUE -100.004.
       01  SRC-P               PIC S9(05)V99 COMP-3.
       01  SRC-PX REDEFINES SRC-P PIC X(04).
       01  P-1                 PIC S9V99 COMP-3.
       01  P-1X REDEFINES P-1  PIC X(02).
       01  BIN-100             PIC S9(04) COMP VALUE -100.
       01  PK-100              PIC S9(05)V99 COMP-3 VALUE -100.
       PROCEDURE DIVISION.
           MOVE '0000000000}' TO SRC-ZX
           DISPLAY 'SRC        [' SRC-ZX '] ' SRC-Z
           MOVE SRC-Z TO DST-Z
           DISPLAY 'Z->Z SAME  [' DST-ZX '] ' DST-Z
           MOVE SRC-Z TO DST-S
           DISPLAY 'Z->Z SHORT [' DST-SX '] ' DST-S
           MOVE SRC-Z TO DST-P
           DISPLAY 'Z->P       [' DST-PX '] ' DST-P
           MOVE SRC-Z TO DST-U
           DISPLAY 'Z->U       ' DST-U
           MOVE SRC-Z TO DST-B
           DISPLAY 'Z->B       ' DST-B
           MOVE BIG TO DST-1
           DISPLAY 'TRUNC HIGH [' DST-1X '] ' DST-1
           MOVE -0.004 TO DST-1
           DISPLAY 'LIT TRUNC  [' DST-1X '] ' DST-1
           MOVE DST-P TO SRC-P
           DISPLAY 'P->P       [' SRC-PX '] ' SRC-P
           MOVE SRC-P TO DST-Z
           DISPLAY 'P->Z       [' DST-ZX '] ' DST-Z
           MOVE ZERO TO DST-Z
           ADD SRC-Z TO DST-Z
           DISPLAY 'ADD -0     [' DST-ZX '] ' DST-Z
           COMPUTE DST-Z = SRC-Z * 1
           DISPLAY 'COMPUTE    [' DST-ZX '] ' DST-Z
           MOVE -0.004 TO P-1
           DISPLAY 'LIT->P     [' P-1X '] ' P-1
           MOVE BIG TO P-1
           DISPLAY 'Z->P TRUNC [' P-1X '] ' P-1
           MOVE BIN-100 TO DST-1
           DISPLAY 'B->Z TRUNC [' DST-1X '] ' DST-1
           MOVE PK-100 TO DST-1
           DISPLAY 'P->Z TRUNC [' DST-1X '] ' DST-1
           MOVE PK-100 TO P-1
           DISPLAY 'P->P TRUNC [' P-1X '] ' P-1
           IF SRC-Z = ZERO DISPLAY 'IF -0 = ZERO' END-IF
           IF SRC-Z < ZERO DISPLAY 'IF -0 < ZERO' END-IF
           IF SRC-Z NEGATIVE DISPLAY 'IF -0 NEGATIVE' END-IF
           STOP RUN.
