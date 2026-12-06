      *----------------------------------------------------------------
      * USRSEC: 사용자 보안 레코드 (KSDS, 키 USR-ID, 80바이트)
      *----------------------------------------------------------------
       01  USR-SEC-REC.
           05  USR-ID                  PIC X(08).
           05  USR-NAME                PIC X(25).
           05  USR-TYPE                PIC X(01).
               88  USR-ADMIN                     VALUE 'A'.
           05  USR-STATUS              PIC X(01).
               88  USR-ACTIVE                    VALUE 'A'.
               88  USR-LOCKED                    VALUE 'L'.
               88  USR-DISABLED                  VALUE 'D'.
           05  USR-SALT                PIC 9(04).
           05  USR-PW-HASH             PIC 9(10).
           05  USR-PW-CHANGED          PIC 9(08).
           05  USR-FAIL-COUNT          PIC 9(01).
           05  USR-LAST-LOGIN          PIC X(14).
           05  FILLER                  PIC X(08).
