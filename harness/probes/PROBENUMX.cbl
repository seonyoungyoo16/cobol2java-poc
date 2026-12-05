       IDENTIFICATION DIVISION.
       PROGRAM-ID. PROBENUMX.
      * 숫자가 아닌 바이트가 든 PIC 9(n) DISPLAY 필드의 DISPLAY / MOVE 동작 확인
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  SRC-X                 PIC X(11).
       01  SRC-N REDEFINES SRC-X PIC 9(11).
       01  DST-N                 PIC 9(11).
       01  DST-S                 PIC S9(11).
       01  DST-X                 PIC X(11).
       01  I                     PIC 99.
       01  CASES.
           05 FILLER PIC X(11) VALUE '0000ABC1234'.
           05 FILLER PIC X(11) VALUE '           '.
           05 FILLER PIC X(11) VALUE 'ABCDEFGHIJK'.
           05 FILLER PIC X(11) VALUE 'JKLMNOPQR}{'.
           05 FILLER PIC X(11) VALUE 'abc xyz-+.,'.
           05 FILLER PIC X(11) VALUE '0123456789A'.
       01  CASE-T REDEFINES CASES.
           05 CASE-V PIC X(11) OCCURS 6.
       PROCEDURE DIVISION.
           PERFORM VARYING I FROM 1 BY 1 UNTIL I > 6
               MOVE CASE-V(I) TO SRC-X
               MOVE SRC-N TO DST-N
               MOVE SRC-N TO DST-S
               MOVE SRC-N TO DST-X
               DISPLAY '[' SRC-X '] D[' SRC-N '] N[' DST-N
                       '] S[' DST-S '] X[' DST-X ']'
           END-PERFORM
           STOP RUN.
