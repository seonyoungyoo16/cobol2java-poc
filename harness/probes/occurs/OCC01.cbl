      * OCCURS 프로브 1 (docs/spec/occurs.md OC-03, OC-06, OC-10)
      * 1차원 표: 문자·DISPLAY 숫자·COMP-3·COMP 원소, 반복 채우기, 산술, 비교
       IDENTIFICATION DIVISION.
       PROGRAM-ID. OCC01.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  I                   PIC 9(02) VALUE 0.
       01  TOT                 PIC S9(07)V99 VALUE 0.
       01  TAB-A.
           05  NM              PIC X(03) OCCURS 4 TIMES.
       01  TAB-B.
           05  ACCT-ID         PIC 9(05).
           05  BAL OCCURS 3 TIMES.
               10  BAL-CUR     PIC S9(05)V99.
               10  BAL-CYC     PIC S9(05)V99 COMP-3.
               10  BAL-CNT     PIC S9(04) COMP.
           05  TAIL            PIC X(02) VALUE 'ZZ'.
       PROCEDURE DIVISION.
           MOVE 'AAA' TO NM(1)
           MOVE 'BB' TO NM(2)
           MOVE 'CCCCC' TO NM(3)
           MOVE NM(1) TO NM(4)
           DISPLAY '[' TAB-A ']'
           DISPLAY NM(3) '|' NM(2) '|'
           MOVE 12345 TO ACCT-ID
           PERFORM VARYING I FROM 1 BY 1 UNTIL I > 3
               COMPUTE BAL-CUR(I) = I * 100.25 - 150
               MOVE I TO BAL-CNT(I)
               COMPUTE BAL-CYC(I) = BAL-CUR(I) * 2
               ADD BAL-CUR(I) TO TOT
           END-PERFORM
           DISPLAY 'TOT=' TOT
           DISPLAY 'B1=' BAL-CUR(1) ' C1=' BAL-CYC(1) ' N1=' BAL-CNT(1)
           DISPLAY 'B3=' BAL-CUR(3) ' C3=' BAL-CYC(3) ' N3=' BAL-CNT(3)
           SUBTRACT BAL-CUR(1) FROM BAL-CUR(2)
           DISPLAY 'B2=' BAL-CUR(2)
           MOVE 1 TO I
           IF BAL-CUR(I) < BAL-CUR(I + 1)
               DISPLAY 'LT'
           ELSE
               DISPLAY 'GE'
           END-IF
           IF NM(1) = NM(4)
               DISPLAY 'SAME'
           END-IF
           DISPLAY 'LEN=' TAB-B(1:5) TAB-B(45:2)
           STOP RUN.
