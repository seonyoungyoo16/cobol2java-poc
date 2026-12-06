      *================================================================
      * SIGNBAT  : 인증 요청 일괄 처리
      *   SIGNREQ(요청 한 줄 = 한 건)을 읽어 AUTHSVC 를 부르고
      *   결과를 SIGNRSP 에 쓴다. 끝에 결과 코드별 건수를 출력한다.
      *================================================================
       IDENTIFICATION DIVISION.
       PROGRAM-ID. SIGNBAT.
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT REQ-FILE ASSIGN TO SIGNREQ
               ORGANIZATION IS LINE SEQUENTIAL
               FILE STATUS IS WS-REQ-FS.
           SELECT RSP-FILE ASSIGN TO SIGNRSP
               ORGANIZATION IS LINE SEQUENTIAL
               FILE STATUS IS WS-RSP-FS.
       DATA DIVISION.
       FILE SECTION.
       FD  REQ-FILE.
       01  REQ-REC.
           05  REQ-FUNC                PIC X(01).
           05  FILLER                  PIC X(01).
           05  REQ-USER-ID             PIC X(08).
           05  FILLER                  PIC X(01).
           05  REQ-PASSWORD            PIC X(16).
           05  FILLER                  PIC X(01).
           05  REQ-NEW-PASSWORD        PIC X(16).
           05  FILLER                  PIC X(01).
           05  REQ-TARGET-ID           PIC X(08).
           05  FILLER                  PIC X(01).
           05  REQ-DATE                PIC 9(08).
           05  FILLER                  PIC X(01).
           05  REQ-TIME                PIC 9(06).
       FD  RSP-FILE.
       01  RSP-REC                     PIC X(120).
       WORKING-STORAGE SECTION.
       01  WS-REQ-FS                   PIC X(02).
       01  WS-RSP-FS                   PIC X(02).
       01  WS-EOF                      PIC X(01) VALUE 'N'.
           88  END-OF-REQUESTS                   VALUE 'Y'.
       01  WS-COUNTS.
           05  WS-READ                 PIC 9(05) VALUE 0.
           05  WS-OK                   PIC 9(05) VALUE 0.
           05  WS-CHANGE-REQ           PIC 9(05) VALUE 0.
           05  WS-REJECTED             PIC 9(05) VALUE 0.
           05  WS-LOCKED               PIC 9(05) VALUE 0.
       01  WS-RSP-LINE.
           05  RL-SEQ                  PIC 9(05).
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  RL-FUNC                 PIC X(01).
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  RL-USER                 PIC X(08).
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  RL-RC                   PIC 9(02).
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  RL-FAILS                PIC 9(01).
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  RL-REMAIN               PIC 9(01).
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  RL-DAYS                 PIC -ZZ9.
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  RL-TYPE                 PIC X(01).
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  RL-LAST                 PIC X(14).
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  RL-MSG                  PIC X(50).
           05  FILLER                  PIC X(24) VALUE SPACES.
       COPY AUTHCOMM.

       PROCEDURE DIVISION.
       0000-MAIN.
           OPEN INPUT REQ-FILE
           IF WS-REQ-FS NOT = '00'
               DISPLAY 'SIGNBAT: SIGNREQ OPEN FAILED, STATUS '
                       WS-REQ-FS
               MOVE 12 TO RETURN-CODE
               STOP RUN
           END-IF
           OPEN OUTPUT RSP-FILE
           PERFORM 1000-READ-REQUEST
           PERFORM UNTIL END-OF-REQUESTS
               PERFORM 2000-PROCESS-REQUEST
               PERFORM 1000-READ-REQUEST
           END-PERFORM
           CLOSE REQ-FILE RSP-FILE
           DISPLAY 'SIGNBAT REQUESTS      ' WS-READ
           DISPLAY 'SIGNBAT SIGNED ON/OK  ' WS-OK
           DISPLAY 'SIGNBAT MUST CHANGE   ' WS-CHANGE-REQ
           DISPLAY 'SIGNBAT REJECTED      ' WS-REJECTED
           DISPLAY 'SIGNBAT LOCKED        ' WS-LOCKED
           IF WS-REJECTED > 0
               MOVE 4 TO RETURN-CODE
           END-IF
           STOP RUN.

       1000-READ-REQUEST.
           READ REQ-FILE
               AT END
                   SET END-OF-REQUESTS TO TRUE
               NOT AT END
                   ADD 1 TO WS-READ
           END-READ.

       2000-PROCESS-REQUEST.
           MOVE REQ-FUNC         TO AUTH-FUNC
           MOVE REQ-USER-ID      TO AUTH-USER-ID
           MOVE REQ-PASSWORD     TO AUTH-PASSWORD
           MOVE REQ-NEW-PASSWORD TO AUTH-NEW-PASSWORD
           MOVE REQ-TARGET-ID    TO AUTH-TARGET-ID
           MOVE REQ-DATE         TO AUTH-NOW-DATE
           MOVE REQ-TIME         TO AUTH-NOW-TIME
           CALL 'AUTHSVC' USING AUTH-COMMAREA
           EVALUATE AUTH-RC
               WHEN 0
                   ADD 1 TO WS-OK
               WHEN 4
                   ADD 1 TO WS-CHANGE-REQ
               WHEN 12
                   ADD 1 TO WS-LOCKED
                   ADD 1 TO WS-REJECTED
               WHEN OTHER
                   ADD 1 TO WS-REJECTED
           END-EVALUATE
           MOVE WS-READ           TO RL-SEQ
           MOVE AUTH-FUNC         TO RL-FUNC
           MOVE AUTH-USER-ID      TO RL-USER
           MOVE AUTH-RC           TO RL-RC
           MOVE AUTH-FAIL-COUNT   TO RL-FAILS
           MOVE AUTH-REMAINING    TO RL-REMAIN
           MOVE AUTH-PW-DAYS-LEFT TO RL-DAYS
           MOVE AUTH-USER-TYPE    TO RL-TYPE
           MOVE AUTH-LAST-LOGIN   TO RL-LAST
           MOVE AUTH-MSG          TO RL-MSG
           WRITE RSP-REC FROM WS-RSP-LINE.
