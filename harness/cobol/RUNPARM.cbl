      *> JCL EXEC PGM=...,PARM='...' 대응 드라이버.
      *> 명령행 인수를 [2바이트 길이 + 텍스트] 영역으로 만들어 대상 프로그램을 CALL 한다.
       IDENTIFICATION DIVISION.
       PROGRAM-ID. RUNPARM.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-ARG                  PIC X(100) VALUE SPACES.
       01  WS-PROG                 PIC X(8)   VALUE SPACES.
       01  WS-PARM-AREA.
           05  WS-PARM-LENGTH      PIC S9(04) COMP VALUE 0.
           05  WS-PARM-TEXT        PIC X(100) VALUE SPACES.
       PROCEDURE DIVISION.
           ACCEPT WS-PROG FROM ARGUMENT-VALUE
           ACCEPT WS-ARG  FROM ARGUMENT-VALUE
           MOVE WS-ARG TO WS-PARM-TEXT
           MOVE FUNCTION LENGTH(FUNCTION TRIM(WS-ARG TRAILING))
             TO WS-PARM-LENGTH
           CALL WS-PROG USING WS-PARM-AREA
           STOP RUN.
