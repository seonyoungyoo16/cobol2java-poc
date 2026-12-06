      * OCCURS 프로브 2 (docs/spec/occurs.md OC-05, OC-06)
      * 3차원 표 (IBM 레퍼런스 Subscripting 예와 같은 모양), 위치 계산,
      * 리터럴·항목·한정된 항목·상대 첨자, 섞어 쓴 첨자
       IDENTIFICATION DIVISION.
       PROGRAM-ID. OCC02.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  SUBS.
           05  SUB1            PIC 9(02) VALUE 0.
           05  SUB2            PIC 9(02) VALUE 0.
           05  SUB3            PIC S9(04) COMP VALUE 0.
       01  TABLE-THREE.
           05  ELEMENT-ONE OCCURS 3 TIMES.
               10  E1-TAG      PIC X.
               10  ELEMENT-TWO OCCURS 3 TIMES.
                   15  ELEMENT-THREE OCCURS 2 TIMES PIC 9(03).
       PROCEDURE DIVISION.
           PERFORM VARYING SUB1 FROM 1 BY 1 UNTIL SUB1 > 3
               MOVE SUB1 TO E1-TAG(SUB1)
               PERFORM VARYING SUB2 FROM 1 BY 1 UNTIL SUB2 > 3
                   PERFORM VARYING SUB3 FROM 1 BY 1 UNTIL SUB3 > 2
                       COMPUTE ELEMENT-THREE(SUB1, SUB2, SUB3) =
                               SUB1 * 100 + SUB2 * 10 + SUB3
                   END-PERFORM
               END-PERFORM
           END-PERFORM
           DISPLAY TABLE-THREE
           DISPLAY ELEMENT-THREE (2 2 1)
           MOVE 3 TO SUB1
           MOVE 1 TO SUB2
           MOVE 2 TO SUB3
           DISPLAY ELEMENT-THREE (SUB1 OF SUBS, SUB2 OF SUBS, SUB3)
           DISPLAY ELEMENT-THREE (SUB1 - 1, SUB2 + 2, 1)
           DISPLAY ELEMENT-TWO (1, 3) '/' ELEMENT-ONE (2)
           MOVE ELEMENT-ONE (3) TO ELEMENT-ONE (1)
           MOVE 999 TO ELEMENT-THREE (2, 3, SUB3)
           DISPLAY TABLE-THREE
           STOP RUN.
