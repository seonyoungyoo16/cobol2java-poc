       IDENTIFICATION DIVISION.
       PROGRAM-ID. PROBE2.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  G1.
           05 F1               PIC S9(04)V99.
       01  G2.
           05 F2               PIC S9(04)V99.
       01  G3.
           05 F3               PIC S9(04)V99.
       01  G4.
           05 F4               PIC S9(04)V99.
       01  G5.
           05 F5               PIC 9(04).
       01  W                   PIC S9(09)V99.
       01  TS                  PIC X(21).
       PROCEDURE DIVISION.
           MOVE '000150' TO G1 G2 G3 G4.
           DISPLAY F1.
           DISPLAY 'A[' G1 ']'.
           COMPUTE W = F2 * 2.
           DISPLAY 'B[' G2 ']'.
           MOVE F3 TO W.
           DISPLAY 'C[' G3 ']'.
           IF F4 NOT = 0 DISPLAY 'D[' G4 ']'.
           MOVE 0 TO F1. MOVE 7 TO F2. MOVE 0 TO F5.
           DISPLAY 'E[' G1 '][' G2 '][' G5 ']'.
           ADD 1 TO F3.
           DISPLAY 'F[' G3 ']'.
           MOVE '00015}' TO G4. ADD 0 TO F4.
           DISPLAY 'G[' G4 ']'.
           MOVE -3 TO F4. MOVE F4 TO F5.
           DISPLAY 'H[' G5 ']'.
           MOVE FUNCTION CURRENT-DATE TO TS.
           DISPLAY 'TS[' TS ']'.
           GOBACK.
