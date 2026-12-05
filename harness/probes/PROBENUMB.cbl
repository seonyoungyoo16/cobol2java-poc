       IDENTIFICATION DIVISION.
       PROGRAM-ID. PROBENUMB.
      * 바이트 0~255 를 PIC 9(3) 둘째·셋째 자리에 넣고
      * DISPLAY 결과(표준 출력)와 MOVE 뒤 저장 바이트(파일 numb.dat)를 남긴다.
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT OUT-F ASSIGN TO 'numb.dat'
               ORGANIZATION IS SEQUENTIAL.
       DATA DIVISION.
       FILE SECTION.
       FD  OUT-F.
       01  OUT-R                 PIC X(19).
       WORKING-STORAGE SECTION.
       01  SRC-X                 PIC X(3).
       01  SRC-N REDEFINES SRC-X PIC 9(3).
       01  REC.
           05 R-B                PIC 999.
           05 U3                 PIC 9(3).
           05 U5                 PIC 9(5).
           05 S3                 PIC S9(3).
           05 S5                 PIC S9(5).
       01  B                     PIC 999.
       01  ONE-CH                PIC X.
       PROCEDURE DIVISION.
           OPEN OUTPUT OUT-F
           PERFORM VARYING B FROM 0 BY 1 UNTIL B > 255
               MOVE FUNCTION CHAR(B + 1) TO ONE-CH
               MOVE '1' TO SRC-X(1:1)
               MOVE ONE-CH TO SRC-X(2:1)
               MOVE ONE-CH TO SRC-X(3:1)
               MOVE B TO R-B
               MOVE SRC-N TO U3
               MOVE SRC-N TO U5
               MOVE SRC-N TO S3
               MOVE SRC-N TO S5
               WRITE OUT-R FROM REC
               DISPLAY '@' B ':' SRC-N ':' S3 '|'
           END-PERFORM
           CLOSE OUT-F
           STOP RUN.
