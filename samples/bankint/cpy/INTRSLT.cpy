      * 이자 계산 결과 레코드 (64바이트)
       01  RSLT-REC.
           05  RS-ACCT-NO          PIC X(12).
           05  RS-PRODUCT          PIC X(2).
           05  RS-INT-HALFUP       PIC S9(11)V99 COMP-3.
           05  RS-INT-EVEN         PIC S9(11)V99 COMP-3.
           05  RS-INT-TRUNC        PIC S9(11)V99 COMP-3.
           05  RS-TAX              PIC S9(11)    COMP-3.
           05  RS-NET              PIC S9(13)V99 COMP-3.
           05  RS-NEW-BAL          PIC S9(13)V99 COMP-3.
           05  RS-DAILY            PIC S9(9)V99  COMP-3.
           05  RS-FLAG             PIC X.
