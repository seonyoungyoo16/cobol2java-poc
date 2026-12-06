      * RT-38: FUNCTION UPPER-CASE, LOWER-CASE, INTEGER-OF-DATE
       IDENTIFICATION DIVISION.
       PROGRAM-ID. FUNC2.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  S1                  PIC X(12) VALUE 'user01-Ab z9'.
       01  S2                  PIC X(12).
       01  D                   PIC 9(8).
       01  N                   PIC S9(9) COMP.
       01  E                   PIC -Z(8)9.
       01  DATES.
           05  FILLER          PIC X(8) VALUE '16010101'.
           05  FILLER          PIC X(8) VALUE '16010102'.
           05  FILLER          PIC X(8) VALUE '20261207'.
           05  FILLER          PIC X(8) VALUE '20240229'.
           05  FILLER          PIC X(8) VALUE '20230229'.
           05  FILLER          PIC X(8) VALUE '20261301'.
           05  FILLER          PIC X(8) VALUE '16001231'.
           05  FILLER          PIC X(8) VALUE '99991231'.
           05  FILLER          PIC X(8) VALUE '00000000'.
       01  DATES-T REDEFINES DATES.
           05  DT              PIC 9(8) OCCURS 9.
       01  I                   PIC 99.
       PROCEDURE DIVISION.
           MOVE FUNCTION UPPER-CASE(S1) TO S2
           DISPLAY 'UPPER [' S2 ']'
           MOVE FUNCTION LOWER-CASE(S2) TO S2
           DISPLAY 'LOWER [' S2 ']'
           MOVE FUNCTION UPPER-CASE('mixed Case') TO S2
           DISPLAY 'LIT   [' S2 ']'
           PERFORM VARYING I FROM 1 BY 1 UNTIL I > 9
               MOVE DT(I) TO D
               COMPUTE N = FUNCTION INTEGER-OF-DATE(D)
               MOVE N TO E
               DISPLAY D ' ' E
           END-PERFORM
           COMPUTE N = FUNCTION INTEGER-OF-DATE(20261207)
                     - FUNCTION INTEGER-OF-DATE(20260908)
           MOVE N TO E
           DISPLAY 'DAYS  ' E
           STOP RUN.
