      *> 갱신된 계좌 인덱스 파일을 주 키 순 고정 길이(300) 순차 파일로 내린다.
       IDENTIFICATION DIVISION.
       PROGRAM-ID. UNLDACCT.
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT ACCOUNT-FILE ASSIGN TO ACCTFILE
                  ORGANIZATION IS INDEXED
                  ACCESS MODE  IS SEQUENTIAL
                  RECORD KEY   IS ACCT-KEY
                  FILE STATUS  IS WS-STATUS.
           SELECT ACCT-OUT ASSIGN TO ACCTOUT
                  ORGANIZATION IS SEQUENTIAL.
       DATA DIVISION.
       FILE SECTION.
       FD  ACCOUNT-FILE.
       01  ACCT-REC.
           05 ACCT-KEY             PIC 9(11).
           05 FILLER               PIC X(289).
       FD  ACCT-OUT.
       01  ACCT-OUT-REC            PIC X(300).
       WORKING-STORAGE SECTION.
       01  WS-STATUS               PIC XX.
       01  WS-EOF                  PIC X VALUE 'N'.
       PROCEDURE DIVISION.
           OPEN INPUT ACCOUNT-FILE OUTPUT ACCT-OUT
           PERFORM UNTIL WS-EOF = 'Y'
              READ ACCOUNT-FILE NEXT
                 AT END MOVE 'Y' TO WS-EOF
                 NOT AT END WRITE ACCT-OUT-REC FROM ACCT-REC
              END-READ
           END-PERFORM
           CLOSE ACCOUNT-FILE ACCT-OUT
           STOP RUN.
