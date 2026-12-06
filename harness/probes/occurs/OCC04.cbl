      * OCCURS 프로브 4 (docs/spec/occurs.md OC-08, OC-09)
      * 표 안 VALUE 는 모든 반복에 들어간다. INITIALIZE 는 모든 반복을 비우되
      * FILLER 는 그대로 둔다. 원소 하나만 INITIALIZE.
      * 부호 있는 DISPLAY 숫자: INITIALIZE 후 부호 없는 0 (GnuCOBOL 실측)
       IDENTIFICATION DIVISION.
       PROGRAM-ID. OCC04.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  I                   PIC 9(02).
       01  TBL.
           05  HEAD            PIC X(02) VALUE '<<'.
           05  ENT OCCURS 4 TIMES.
               10  E-CODE      PIC X(02) VALUE 'AB'.
               10  E-NUM       PIC 9(03) VALUE 7.
               10  FILLER      PIC X VALUE '-'.
               10  E-AMT       PIC S9(03)V9 COMP-3 VALUE -1.5.
               10  E-ZERO      PIC 9(02).
               10  E-TXT       PIC X(02).
               10  E-SGN       PIC S9(03) VALUE -2.
           05  TAIL            PIC X(02) VALUE '>>'.
       PROCEDURE DIVISION.
           DISPLAY TBL
           DISPLAY E-CODE(4) E-NUM(4) E-AMT(4) E-ZERO(4)
                   '[' E-TXT(4) ']'
           PERFORM VARYING I FROM 1 BY 1 UNTIL I > 4
               MOVE 'XY' TO E-CODE(I)
               ADD I TO E-NUM(I)
               MOVE I TO E-ZERO(I)
               MOVE 'QQ' TO E-TXT(I)
           END-PERFORM
           DISPLAY TBL
           INITIALIZE E-CODE(2)
           INITIALIZE ENT(3)
           DISPLAY TBL
           INITIALIZE TBL
           DISPLAY TBL
           DISPLAY E-NUM(1) E-AMT(1) '[' E-CODE(1) ']'
           STOP RUN.
