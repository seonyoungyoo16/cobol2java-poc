       IDENTIFICATION DIVISION.
       PROGRAM-ID. PROBE.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-A                PIC S9(09)V99.
       01  WS-B                PIC S9(09)V99.
       01  WS-U                PIC 9(04).
       01  WS-X11              PIC X(11).
       01  WS-N11              PIC 9(11) VALUE 42.
       01  REC.
           05 R-ID             PIC 9(05).
           05 R-BAL            PIC S9(10)V99.
           05 R-RATE           PIC S9(04)V99.
       01  WS-TS               PIC X(21).
       01  WS-BIN              PIC S9(9) COMP.
       01  WS-B2               PIC 9(4) BINARY.
       01  WS-B2X REDEFINES WS-B2.
           05 B2L PIC X.
           05 B2R PIC X.
       PROCEDURE DIVISION.
           DISPLAY 'INIT[' WS-A ']'.
           DISPLAY 'REC0[' REC ']'.
           MOVE 0 TO WS-A.
           DISPLAY 'ZERO[' WS-A ']'.
           MOVE '0000100000002345}000150' TO REC.
           DISPLAY 'BAL=' R-BAL ' RATE=' R-RATE.
           COMPUTE WS-A = (R-BAL * R-RATE) / 1200.
           DISPLAY 'INT[' WS-A ']'.
           MOVE WS-A TO WS-B.
           ADD WS-A TO R-BAL.
           DISPLAY 'REC1[' REC ']'.
           MOVE 7 TO WS-B.
           DISPLAY 'POS[' WS-B ']'.
           MOVE WS-A TO WS-U.
           DISPLAY 'U[' WS-U ']'.
           MOVE WS-N11 TO WS-X11.
           DISPLAY 'X11[' WS-X11 ']'.
           MOVE 123456789012.34 TO WS-A.
           DISPLAY 'TRUNC[' WS-A ']'.
           MOVE FUNCTION CURRENT-DATE TO WS-TS.
           DISPLAY 'TS[' WS-TS ']'.
           MOVE 'ABCD' TO WS-X11.
           STRING 'Z' WS-N11 DELIMITED BY SIZE INTO WS-X11.
           DISPLAY 'STR[' WS-X11 ']'.
           DISPLAY 'BIN[' WS-BIN ']' WS-U.
           MOVE 0 TO WS-B2. MOVE '1' TO B2R.
           DISPLAY 'B2[' WS-B2 ']'.
           MOVE -5 TO WS-A.
           COMPUTE WS-B = (WS-A * 3) / 7.
           DISPLAY 'NEG[' WS-B ']'.
           MOVE WS-B TO REC.
           DISPLAY 'NEGREC[' REC ']'.
           GOBACK.
