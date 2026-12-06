      * CBSTM03B(파일 처리 서브프로그램) 호출 드라이버.
      * CBSTM03A 와 같은 방식으로 CALL 'CBSTM03B' USING 영역 을 부르고
      * 매 호출의 반환 코드와 레코드 앞부분을 SYSOUT 에 남긴다.
      * 원본(GnuCOBOL)과 변환본(Java)에서 같은 드라이버를 실행해 비교한다.
       IDENTIFICATION DIVISION.
       PROGRAM-ID. DRV03B.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-M03B-AREA.
           05  WS-M03B-DD          PIC X(08).
           05  WS-M03B-OPER        PIC X(01).
           05  WS-M03B-RC          PIC X(02).
           05  WS-M03B-KEY         PIC X(25).
           05  WS-M03B-KEY-LN      PIC S9(4).
           05  WS-M03B-FLDT        PIC X(1000).
       01  WS-XREF                 PIC X(50).
       01  WS-N                    PIC 9(04) VALUE 0.
       PROCEDURE DIVISION.
       0000-MAIN.
           DISPLAY 'OPEN'.
           MOVE 'TRNXFILE' TO WS-M03B-DD.
           PERFORM 8000-OPEN.
           MOVE 'XREFFILE' TO WS-M03B-DD.
           PERFORM 8000-OPEN.
           MOVE 'CUSTFILE' TO WS-M03B-DD.
           PERFORM 8000-OPEN.
           MOVE 'ACCTFILE' TO WS-M03B-DD.
           PERFORM 8000-OPEN.

           DISPLAY 'XREF + KEYED CUST/ACCT'.
           PERFORM 1000-XREF-READ.
           PERFORM UNTIL WS-M03B-RC NOT = '00'
               MOVE WS-M03B-FLDT(1:50) TO WS-XREF
               DISPLAY 'X ' WS-XREF(1:36)
               MOVE 'CUSTFILE' TO WS-M03B-DD
               MOVE WS-XREF(17:9) TO WS-M03B-KEY
               MOVE 9 TO WS-M03B-KEY-LN
               PERFORM 8100-READ-K
               MOVE 'ACCTFILE' TO WS-M03B-DD
               MOVE WS-XREF(26:11) TO WS-M03B-KEY
               MOVE 11 TO WS-M03B-KEY-LN
               PERFORM 8100-READ-K
               PERFORM 1000-XREF-READ
           END-PERFORM.

           DISPLAY 'MISSING KEYS'.
           MOVE 'CUSTFILE' TO WS-M03B-DD.
           MOVE '999999999' TO WS-M03B-KEY.
           MOVE 9 TO WS-M03B-KEY-LN.
           PERFORM 8100-READ-K.
           MOVE 'ACCTFILE' TO WS-M03B-DD.
           MOVE '00000000000' TO WS-M03B-KEY.
           MOVE 11 TO WS-M03B-KEY-LN.
           PERFORM 8100-READ-K.

           DISPLAY 'TRNX SEQUENTIAL'.
           MOVE 0 TO WS-N.
           PERFORM 2000-TRNX-READ.
           PERFORM UNTIL WS-M03B-RC NOT = '00'
               ADD 1 TO WS-N
               DISPLAY 'T ' WS-N ' ' WS-M03B-FLDT(1:32) ' '
                   WS-M03B-FLDT(49:10) ' ' WS-M03B-FLDT(149:11)
               PERFORM 2000-TRNX-READ
           END-PERFORM.

           DISPLAY 'OTHER DD AND OPERATION'.
           MOVE 'BADFILE ' TO WS-M03B-DD.
           MOVE 'R' TO WS-M03B-OPER.
           MOVE 'XX' TO WS-M03B-RC.
           PERFORM 8900-CALL.
           MOVE 'TRNXFILE' TO WS-M03B-DD.
           MOVE 'W' TO WS-M03B-OPER.
           MOVE 'XX' TO WS-M03B-RC.
           PERFORM 8900-CALL.

           DISPLAY 'CLOSE'.
           MOVE 'TRNXFILE' TO WS-M03B-DD.
           PERFORM 8200-CLOSE.
           MOVE 'XREFFILE' TO WS-M03B-DD.
           PERFORM 8200-CLOSE.
           MOVE 'CUSTFILE' TO WS-M03B-DD.
           PERFORM 8200-CLOSE.
           MOVE 'ACCTFILE' TO WS-M03B-DD.
           PERFORM 8200-CLOSE.
           DISPLAY 'END'.
           STOP RUN.

       1000-XREF-READ.
           MOVE 'XREFFILE' TO WS-M03B-DD.
           MOVE 'R' TO WS-M03B-OPER.
           PERFORM 8900-CALL.

       2000-TRNX-READ.
           MOVE 'TRNXFILE' TO WS-M03B-DD.
           MOVE 'R' TO WS-M03B-OPER.
           MOVE SPACES TO WS-M03B-RC.
           CALL 'CBSTM03B' USING WS-M03B-AREA.

       8000-OPEN.
           MOVE 'O' TO WS-M03B-OPER.
           PERFORM 8900-CALL.

       8100-READ-K.
           MOVE 'K' TO WS-M03B-OPER.
           MOVE SPACES TO WS-M03B-FLDT.
           PERFORM 8900-CALL.

       8200-CLOSE.
           MOVE 'C' TO WS-M03B-OPER.
           PERFORM 8900-CALL.

       8900-CALL.
           CALL 'CBSTM03B' USING WS-M03B-AREA.
           DISPLAY '  ' WS-M03B-DD ' ' WS-M03B-OPER ' RC=' WS-M03B-RC
               ' ' WS-M03B-FLDT(1:60).
