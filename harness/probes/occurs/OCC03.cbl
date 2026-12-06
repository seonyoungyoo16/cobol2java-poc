      * OCCURS 프로브 3 (docs/spec/occurs.md OC-06, OC-07)
      * 첨자 뒤 참조 수정, 시작·길이를 항목으로 지정
       IDENTIFICATION DIVISION.
       PROGRAM-ID. OCC03.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  K                   PIC 9(02) VALUE 2.
       01  P                   PIC 9(02) VALUE 3.
       01  NAMES.
           05  NAME-ENT OCCURS 3 TIMES.
               10  NAME        PIC X(08).
               10  NAME-NO     PIC 9(02).
       PROCEDURE DIVISION.
           MOVE '..............................' TO NAMES
           MOVE 'ABCDEFGH' TO NAME(1)
           MOVE 'IJKLMNOP' TO NAME(K)
           MOVE 'QRSTUVWX' TO NAME(K + 1)
           DISPLAY NAME(2)(3:4) '|' NAME(K)(P:) '|' NAME(1)(P:K)
           MOVE 'zz' TO NAME(3)(2:2)
           MOVE NAME(1)(7:2) TO NAME(2)(1:2)
           MOVE 7 TO NAME-NO(1)
           MOVE NAME-NO(1) TO NAME-NO(3)
           DISPLAY NAMES
           DISPLAY NAME-ENT(2)(9:2) '|' NAME-ENT(3)
           STOP RUN.
