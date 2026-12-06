       IDENTIFICATION DIVISION.
       PROGRAM-ID. MOVESAME.
      * RT-42: 자릿수·소수 자릿수·부호가 같은 DISPLAY 숫자끼리의 MOVE 는
      * GnuCOBOL 이 바이트를 그대로 복사한다 (부호 정규화 없음, 원본도 그대로).
      * 속성이 다르면 값으로 옮기며 부호를 붙인다.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 S1 PIC S9(5).
       01 S1X REDEFINES S1 PIC X(5).
       01 S2 PIC S9(5).
       01 S2X REDEFINES S2 PIC X(5).
       01 S3 PIC S9(7).
       01 S3X REDEFINES S3 PIC X(7).
       01 V1 PIC S9(3)V99.
       01 V1X REDEFINES V1 PIC X(5).
       01 V2 PIC S9(3)V99.
       01 V2X REDEFINES V2 PIC X(5).
       01 V3 PIC S9(4)V9.
       01 V3X REDEFINES V3 PIC X(5).
       01 U1 PIC 9(5).
       01 U1X REDEFINES U1 PIC X(5).
       01 U2 PIC 9(5).
       01 U2X REDEFINES U2 PIC X(5).
       PROCEDURE DIVISION.
           MOVE '00000' TO S1X
           MOVE S1 TO S2
           DISPLAY 'A ' S1X ' ' S2X
           MOVE S1 TO S3
           DISPLAY 'B ' S1X ' ' S3X
           MOVE '12345' TO S1X
           MOVE S1 TO S2
           DISPLAY 'C ' S1X ' ' S2X
           MOVE '1234N' TO S1X
           MOVE S1 TO S2
           DISPLAY 'D ' S1X ' ' S2X
           MOVE '01234' TO V1X
           MOVE V1 TO V2
           DISPLAY 'E ' V1X ' ' V2X
           MOVE V1 TO V3
           DISPLAY 'F ' V1X ' ' V3X
           MOVE '1234E' TO U1X
           MOVE U1 TO U2
           DISPLAY 'G ' U1X ' ' U2X
           STOP RUN.
