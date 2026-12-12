       IDENTIFICATION DIVISION.
       PROGRAM-ID. INTCALC.
      *----------------------------------------------------------------
      * 수신·여신 기간 이자 계산 배치.
      *  이자   = 잔액 x 연이율(%) / 100 x 경과일수 / 365
      *  반올림 = 사사오입(ROUNDED), 은행가 반올림(NEAREST-EVEN), 절사
      *  세금   = 소득세 14% (10원 미만 절사) + 지방소득세 10% (10원 미만 절사)
      *  정기예금 1억 이상은 우대금리 0.1%p
      *  플래그 = B 잔액 넘침, S 이자 한도 넘침, Z 경과일수 0
      *----------------------------------------------------------------
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT ACCT-FILE ASSIGN TO ACCTMAST
               ORGANIZATION IS SEQUENTIAL
               FILE STATUS IS WS-ACCT-ST.
           SELECT RSLT-FILE ASSIGN TO INTRSLT
               ORGANIZATION IS SEQUENTIAL
               FILE STATUS IS WS-RSLT-ST.
       DATA DIVISION.
       FILE SECTION.
       FD  ACCT-FILE
           RECORD CONTAINS 68 CHARACTERS.
       COPY ACCTREC.
       FD  RSLT-FILE
           RECORD CONTAINS 64 CHARACTERS.
       COPY INTRSLT.
       WORKING-STORAGE SECTION.
       01  WS-ACCT-ST              PIC XX.
       01  WS-RSLT-ST              PIC XX.
       01  WS-EOF                  PIC X VALUE 'N'.
           88  END-OF-ACCT         VALUE 'Y'.
       01  WS-RATE                 PIC S9(3)V9(6)  COMP-3.
       01  WS-GROSS                PIC S9(11)V9(7) COMP-3.
       01  WS-TAX-INC              PIC S9(11)      COMP-3.
       01  WS-TAX-LOC              PIC S9(11)      COMP-3.
       01  WS-CAP                  PIC S9(7)V99    COMP-3.
       01  WS-DAILY                PIC S9(9)V99    COMP-3.
       01  WS-COUNTS.
           05  WS-READ             PIC 9(5) VALUE 0.
           05  WS-WRITTEN          PIC 9(5) VALUE 0.
           05  WS-CNT-B            PIC 9(5) VALUE 0.
           05  WS-CNT-S            PIC 9(5) VALUE 0.
           05  WS-CNT-Z            PIC 9(5) VALUE 0.
           05  WS-CNT-DIFF         PIC 9(5) VALUE 0.
       01  WS-TOTALS.
           05  TOT-HALFUP          PIC S9(15)V99 COMP-3 VALUE 0.
           05  TOT-EVEN            PIC S9(15)V99 COMP-3 VALUE 0.
           05  TOT-TRUNC           PIC S9(15)V99 COMP-3 VALUE 0.
           05  TOT-TAX             PIC S9(15)    COMP-3 VALUE 0.
           05  TOT-NET             PIC S9(15)V99 COMP-3 VALUE 0.
       01  WS-AVG                  PIC S9(13)V9(4).
       01  WS-AMT-ED               PIC -ZZZ,ZZZ,ZZZ,ZZ9.99.
       01  WS-TAX-ED               PIC ZZ,ZZZ,ZZZ,ZZ9.
       PROCEDURE DIVISION.
       0000-MAIN.
           OPEN INPUT ACCT-FILE
           IF WS-ACCT-ST NOT = '00'
               DISPLAY 'ACCTMAST OPEN ERROR ' WS-ACCT-ST
               MOVE 12 TO RETURN-CODE
               STOP RUN
           END-IF
           OPEN OUTPUT RSLT-FILE
           DISPLAY 'INTCALC START'
           PERFORM 1000-READ
           PERFORM 2000-PROCESS UNTIL END-OF-ACCT
           PERFORM 9000-SUMMARY
           CLOSE ACCT-FILE RSLT-FILE
           IF WS-CNT-B > 0
               MOVE 4 TO RETURN-CODE
           END-IF
           STOP RUN.

       1000-READ.
           READ ACCT-FILE
               AT END SET END-OF-ACCT TO TRUE
               NOT AT END ADD 1 TO WS-READ
           END-READ.

       2000-PROCESS.
           MOVE AR-ACCT-NO TO RS-ACCT-NO
           MOVE AR-PRODUCT TO RS-PRODUCT
           MOVE SPACE TO RS-FLAG
           MOVE AR-RATE TO WS-RATE
           EVALUATE TRUE
               WHEN AR-TIME-DEP
                   IF AR-BALANCE >= 100000000
                       ADD 0.1 TO WS-RATE
                   END-IF
               WHEN AR-LOAN
                   CONTINUE
               WHEN OTHER
                   CONTINUE
           END-EVALUATE
           COMPUTE WS-GROSS =
               AR-BALANCE * WS-RATE / 100 * AR-DAYS / 365
           COMPUTE RS-INT-HALFUP ROUNDED = WS-GROSS
           COMPUTE RS-INT-EVEN ROUNDED MODE IS NEAREST-EVEN = WS-GROSS
           COMPUTE RS-INT-TRUNC ROUNDED MODE IS TRUNCATION = WS-GROSS
           IF RS-INT-HALFUP NOT = RS-INT-EVEN
               ADD 1 TO WS-CNT-DIFF
           END-IF
           PERFORM 2100-TAX
           COMPUTE RS-NET = RS-INT-EVEN - RS-TAX - AR-FEE
           MOVE AR-BALANCE TO RS-NEW-BAL
           ADD RS-NET TO RS-NEW-BAL
               ON SIZE ERROR
                   MOVE 'B' TO RS-FLAG
                   ADD 1 TO WS-CNT-B END-ADD
           END-ADD
           COMPUTE WS-CAP = RS-INT-EVEN
               ON SIZE ERROR
                   MOVE 'S' TO RS-FLAG
                   ADD 1 TO WS-CNT-S END-ADD
               NOT ON SIZE ERROR
                   ADD WS-CAP TO TOT-NET END-ADD
           END-COMPUTE
           DIVIDE RS-INT-EVEN BY AR-DAYS GIVING WS-DAILY
               ROUNDED MODE NEAREST-EVEN
               ON SIZE ERROR
                   MOVE 'Z' TO RS-FLAG
                   ADD 1 TO WS-CNT-Z END-ADD
                   MOVE ZERO TO WS-DAILY
           END-DIVIDE
           MOVE WS-DAILY TO RS-DAILY
           ADD RS-INT-HALFUP TO TOT-HALFUP
           ADD RS-INT-EVEN TO TOT-EVEN
           ADD RS-INT-TRUNC TO TOT-TRUNC
           ADD RS-TAX TO TOT-TAX
           WRITE RSLT-REC
           ADD 1 TO WS-WRITTEN
           MOVE RS-INT-EVEN TO WS-AMT-ED
           DISPLAY RS-ACCT-NO ' ' RS-PRODUCT ' ' WS-GROSS ' '
               RS-INT-HALFUP ' ' RS-INT-EVEN ' ' RS-INT-TRUNC
           DISPLAY '    ' AR-NAME ' TAX ' RS-TAX ' NET ' RS-NET
               ' BAL ' RS-NEW-BAL ' DAY ' RS-DAILY ' ['
               RS-FLAG '] ' WS-AMT-ED
           PERFORM 1000-READ.

       2100-TAX.
           IF RS-INT-EVEN > 0
               COMPUTE WS-TAX-INC ROUNDED MODE TRUNCATION =
                   RS-INT-EVEN * 0.14 / 10
               MULTIPLY 10 BY WS-TAX-INC
               COMPUTE WS-TAX-LOC ROUNDED MODE TRUNCATION =
                   WS-TAX-INC * 0.1 / 10
               MULTIPLY 10 BY WS-TAX-LOC
               COMPUTE RS-TAX = WS-TAX-INC + WS-TAX-LOC
           ELSE
               MOVE ZERO TO RS-TAX
           END-IF.

       9000-SUMMARY.
           DISPLAY 'READ    ' WS-READ
           DISPLAY 'WRITTEN ' WS-WRITTEN
           DISPLAY 'FLAG B  ' WS-CNT-B
           DISPLAY 'FLAG S  ' WS-CNT-S
           DISPLAY 'FLAG Z  ' WS-CNT-Z
           DISPLAY 'HALFUP<>EVEN ' WS-CNT-DIFF
           DISPLAY 'TOTAL HALFUP ' TOT-HALFUP
           DISPLAY 'TOTAL EVEN   ' TOT-EVEN
           DISPLAY 'TOTAL TRUNC  ' TOT-TRUNC
           DISPLAY 'TOTAL TAX    ' TOT-TAX
           DISPLAY 'TOTAL CAPPED ' TOT-NET
           MOVE TOT-EVEN TO WS-AMT-ED
           DISPLAY 'TOTAL EVEN (EDITED) ' WS-AMT-ED
           MOVE TOT-TAX TO WS-TAX-ED
           DISPLAY 'TOTAL TAX (EDITED)  ' WS-TAX-ED
           IF WS-WRITTEN > 0
               COMPUTE WS-AVG ROUNDED MODE NEAREST-EVEN =
                   TOT-EVEN / WS-WRITTEN
               DISPLAY 'AVERAGE EVEN ' WS-AVG
           END-IF.
