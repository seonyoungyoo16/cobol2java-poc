      * TRUNC: BINARY 저장을 PIC 자릿수로 자르는가(STD), 바이트 용량까지
      * 두는가(BIN). 숫자는 편집 항목으로 옮겨 보인다 (-fnotrunc 는
      * DISPLAY 형식도 바꾸므로 BINARY 를 직접 DISPLAY 하지 않는다).
       IDENTIFICATION DIVISION.
       PROGRAM-ID. TRUNC.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  B4                  PIC 9(4) COMP.
       01  B4X REDEFINES B4    PIC X(2).
       01  SB4                 PIC S9(4) COMP.
       01  B9                  PIC 9(9) COMP.
       01  E6                  PIC ZZZZZ9.
       01  ES6                 PIC -ZZZZZ9.
       01  E10                 PIC Z(9)9.
       PROCEDURE DIVISION.
           MOVE 12345 TO B4
           MOVE B4 TO E6
           DISPLAY 'MOVE 12345      [' E6 '] [' B4X ']'
           MOVE 9999 TO B4
           ADD 1 TO B4
           MOVE B4 TO E6
           DISPLAY 'ADD 1 TO 9999   [' E6 ']'
           COMPUTE B4 = 300 * 100
           MOVE B4 TO E6
           DISPLAY 'COMPUTE 30000   [' E6 ']'
           MOVE 70000 TO B4
           MOVE B4 TO E6
           DISPLAY 'MOVE 70000      [' E6 ']'
           MOVE -20000 TO SB4
           MOVE SB4 TO ES6
           DISPLAY 'MOVE -20000 S   [' ES6 ']'
           SUBTRACT 15000 FROM SB4
           MOVE SB4 TO ES6
           DISPLAY 'SUBTRACT 15000  [' ES6 ']'
           MOVE 1234567890 TO B9
           MOVE B9 TO E10
           DISPLAY 'MOVE 1234567890 [' E10 ']'
           STOP RUN.
