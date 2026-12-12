      * 수신·여신 계좌 원장 레코드 (68바이트, 메인프레임 EBCDIC 추출본)
       01  ACCT-REC.
           05  AR-ACCT-NO          PIC X(12).
           05  AR-NAME             PIC X(20).
           05  AR-PRODUCT          PIC X(2).
               88  AR-SAVINGS      VALUE 'SV'.
               88  AR-TIME-DEP     VALUE 'TD'.
               88  AR-LOAN         VALUE 'LN'.
           05  AR-BALANCE          PIC S9(13)V99 COMP-3.
           05  AR-RATE             PIC S9(3)V9(6) COMP-3.
           05  AR-DAYS             PIC 9(3).
           05  AR-FEE              PIC S9(5)V99.
           05  AR-STATUS           PIC X.
           05  FILLER              PIC X(10).
