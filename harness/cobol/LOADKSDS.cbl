      *> IDCAMS REPRO 대응: 줄 단위 텍스트 → CBACT04C가 쓰는 인덱스 파일 4개.
      *> 키 정의는 CBACT04C의 SELECT 절과 같다.
       IDENTIFICATION DIVISION.
       PROGRAM-ID. LOADKSDS.
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT TCAT-IN ASSIGN TO TCATIN
                  ORGANIZATION IS LINE SEQUENTIAL.
           SELECT XREF-IN ASSIGN TO XREFIN
                  ORGANIZATION IS LINE SEQUENTIAL.
           SELECT DISC-IN ASSIGN TO DISCIN
                  ORGANIZATION IS LINE SEQUENTIAL.
           SELECT ACCT-IN ASSIGN TO ACCTIN
                  ORGANIZATION IS LINE SEQUENTIAL.
           SELECT TCATBAL-FILE ASSIGN TO TCATBALF
                  ORGANIZATION IS INDEXED
                  ACCESS MODE  IS RANDOM
                  RECORD KEY   IS TCAT-KEY
                  FILE STATUS  IS WS-STATUS.
           SELECT XREF-FILE ASSIGN TO XREFFILE
                  ORGANIZATION IS INDEXED
                  ACCESS MODE  IS RANDOM
                  RECORD KEY   IS XREF-CARD-NUM
                  ALTERNATE RECORD KEY IS XREF-ACCT-ID
                  FILE STATUS  IS WS-STATUS.
           SELECT DISCGRP-FILE ASSIGN TO DISCGRP
                  ORGANIZATION IS INDEXED
                  ACCESS MODE  IS RANDOM
                  RECORD KEY   IS DISC-KEY
                  FILE STATUS  IS WS-STATUS.
           SELECT ACCOUNT-FILE ASSIGN TO ACCTFILE
                  ORGANIZATION IS INDEXED
                  ACCESS MODE  IS RANDOM
                  RECORD KEY   IS ACCT-KEY
                  FILE STATUS  IS WS-STATUS.
       DATA DIVISION.
       FILE SECTION.
       FD  TCAT-IN.
       01  TCAT-IN-REC             PIC X(50).
       FD  XREF-IN.
       01  XREF-IN-REC             PIC X(50).
       FD  DISC-IN.
       01  DISC-IN-REC             PIC X(50).
       FD  ACCT-IN.
       01  ACCT-IN-REC             PIC X(300).
       FD  TCATBAL-FILE.
       01  TCAT-REC.
           05 TCAT-KEY             PIC X(17).
           05 FILLER               PIC X(33).
       FD  XREF-FILE.
       01  XREF-REC.
           05 XREF-CARD-NUM        PIC X(16).
           05 FILLER               PIC X(09).
           05 XREF-ACCT-ID         PIC 9(11).
           05 FILLER               PIC X(14).
       FD  DISCGRP-FILE.
       01  DISC-REC.
           05 DISC-KEY             PIC X(16).
           05 FILLER               PIC X(34).
       FD  ACCOUNT-FILE.
       01  ACCT-REC.
           05 ACCT-KEY             PIC 9(11).
           05 FILLER               PIC X(289).
       WORKING-STORAGE SECTION.
       01  WS-STATUS               PIC XX.
       01  WS-EOF                  PIC X.
       01  WS-LOADED               PIC 9(6).
       01  WS-REJECTED             PIC 9(6).
       PROCEDURE DIVISION.
           OPEN INPUT TCAT-IN OUTPUT TCATBAL-FILE
           MOVE 'N' TO WS-EOF MOVE 0 TO WS-LOADED WS-REJECTED
           PERFORM UNTIL WS-EOF = 'Y'
              READ TCAT-IN AT END MOVE 'Y' TO WS-EOF
              NOT AT END
                 WRITE TCAT-REC FROM TCAT-IN-REC
                 PERFORM COUNT-RESULT
              END-READ
           END-PERFORM
           DISPLAY 'LOAD TCATBALF loaded=' WS-LOADED
                   ' rejected=' WS-REJECTED
           CLOSE TCAT-IN TCATBAL-FILE

           OPEN INPUT XREF-IN OUTPUT XREF-FILE
           MOVE 'N' TO WS-EOF MOVE 0 TO WS-LOADED WS-REJECTED
           PERFORM UNTIL WS-EOF = 'Y'
              READ XREF-IN AT END MOVE 'Y' TO WS-EOF
              NOT AT END
                 WRITE XREF-REC FROM XREF-IN-REC
                 PERFORM COUNT-RESULT
              END-READ
           END-PERFORM
           DISPLAY 'LOAD XREFFILE loaded=' WS-LOADED
                   ' rejected=' WS-REJECTED
           CLOSE XREF-IN XREF-FILE

           OPEN INPUT DISC-IN OUTPUT DISCGRP-FILE
           MOVE 'N' TO WS-EOF MOVE 0 TO WS-LOADED WS-REJECTED
           PERFORM UNTIL WS-EOF = 'Y'
              READ DISC-IN AT END MOVE 'Y' TO WS-EOF
              NOT AT END
                 WRITE DISC-REC FROM DISC-IN-REC
                 PERFORM COUNT-RESULT
              END-READ
           END-PERFORM
           DISPLAY 'LOAD DISCGRP loaded=' WS-LOADED
                   ' rejected=' WS-REJECTED
           CLOSE DISC-IN DISCGRP-FILE

           OPEN INPUT ACCT-IN OUTPUT ACCOUNT-FILE
           MOVE 'N' TO WS-EOF MOVE 0 TO WS-LOADED WS-REJECTED
           PERFORM UNTIL WS-EOF = 'Y'
              READ ACCT-IN AT END MOVE 'Y' TO WS-EOF
              NOT AT END
                 WRITE ACCT-REC FROM ACCT-IN-REC
                 PERFORM COUNT-RESULT
              END-READ
           END-PERFORM
           DISPLAY 'LOAD ACCTFILE loaded=' WS-LOADED
                   ' rejected=' WS-REJECTED
           CLOSE ACCT-IN ACCOUNT-FILE
           STOP RUN.
       COUNT-RESULT.
           IF WS-STATUS = '00'
              ADD 1 TO WS-LOADED
           ELSE
              ADD 1 TO WS-REJECTED
           END-IF.
