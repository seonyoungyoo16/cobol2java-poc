      * BINSIZE: 1~2자리 BINARY 가 1바이트(1-2-4-8)인가 2바이트(2-4-8)인가.
      * 레코드 길이와 뒤 항목 위치가 바뀐다.
       IDENTIFICATION DIVISION.
       PROGRAM-ID. BINSIZE.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  G.
           05  B2              PIC 99 COMP.
           05  B1S             PIC S9 COMP.
           05  B3              PIC 999 COMP.
           05  TAIL            PIC X(3) VALUE 'END'.
       01  E3                  PIC -ZZ9.
       PROCEDURE DIVISION.
           MOVE 65 TO B2
           MOVE 66 TO B3
           MOVE -1 TO B1S
           DISPLAY 'G [' G ']'
           MOVE B1S TO E3
           DISPLAY 'B1S [' E3 ']'
           ADD 30 TO B2
           MOVE B2 TO E3
           DISPLAY 'B2 [' E3 ']'
           MOVE 'abcdefghij' TO G
           MOVE B2 TO E3
           DISPLAY 'B2 FROM BYTES [' E3 ']'
           STOP RUN.
