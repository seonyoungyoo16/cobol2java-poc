      * EVALSEL 프로브용 카피북: COPY ... REPLACING 의 세 형태를 받는다.
           05 'X'-CODE           PIC X(2).
           05 'X'-AMT            PIC S9(5)V99.
           05 'X'-QTY            PIC 9(3) OCCURS 2.
           05 WK-FLAG            PIC X.
              88 'X'-ON          VALUE 'Y'.
           05 OLDNAME            PIC X(4).
