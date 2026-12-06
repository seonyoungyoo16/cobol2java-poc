      * 배치 보강 프로브: 편집 숫자 PIC (RT-37). CBTRN03C, CBSTM03A
       IDENTIFICATION DIVISION.
       PROGRAM-ID. EDIT.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  V                   PIC S9(11)V99.
       01  NZ                  PIC S9(09)V99.
       01  NZX REDEFINES NZ    PIC X(11).
       01  INIT-E              PIC +ZZZ,ZZZ,ZZZ.ZZ.
       01  P01                 PIC +ZZZ,ZZZ,ZZZ.ZZ.
       01  P02                 PIC -ZZZ,ZZZ,ZZZ.ZZ.
       01  P03                 PIC 9(9).99-.
       01  P04                 PIC Z(9).99-.
       01  P05                 PIC ZZZ.ZZ.
       01  P06                 PIC ZZZ.99.
       01  P07                 PIC ***,**9.99.
       01  P08                 PIC +++,++9.99.
       01  P09                 PIC ---,--9.99.
       01  P10                 PIC $$$,$$9.99.
       01  P11                 PIC ZZ9.99CR.
       01  P12                 PIC ZZ9.99DB.
       01  P13                 PIC 99B99/99.
       01  P14                 PIC Z,ZZ9.
       01  P15                 PIC +++.++.
       01  P16                 PIC ***.**.
       PROCEDURE DIVISION.
           DISPLAY 'INIT [' INIT-E ']'
           MOVE 0 TO V
           DISPLAY 'VALUE 0'
           MOVE V TO P01
           MOVE V TO P02
           MOVE V TO P03
           MOVE V TO P04
           MOVE V TO P05
           MOVE V TO P06
           MOVE V TO P07
           MOVE V TO P08
           MOVE V TO P09
           MOVE V TO P10
           MOVE V TO P11
           MOVE V TO P12
           MOVE V TO P13
           MOVE V TO P14
           MOVE V TO P15
           MOVE V TO P16
           DISPLAY '  [' P01 '][' P02 '][' P03 '][' P04 ']'
           DISPLAY '  [' P05 '][' P06 '][' P07 '][' P08 ']'
           DISPLAY '  [' P09 '][' P10 '][' P11 '][' P12 ']'
           DISPLAY '  [' P13 '][' P14 '][' P15 '][' P16 ']'
           MOVE 0.05 TO V
           DISPLAY 'VALUE 0.05'
           MOVE V TO P01
           MOVE V TO P02
           MOVE V TO P03
           MOVE V TO P04
           MOVE V TO P05
           MOVE V TO P06
           MOVE V TO P07
           MOVE V TO P08
           MOVE V TO P09
           MOVE V TO P10
           MOVE V TO P11
           MOVE V TO P12
           MOVE V TO P13
           MOVE V TO P14
           MOVE V TO P15
           MOVE V TO P16
           DISPLAY '  [' P01 '][' P02 '][' P03 '][' P04 ']'
           DISPLAY '  [' P05 '][' P06 '][' P07 '][' P08 ']'
           DISPLAY '  [' P09 '][' P10 '][' P11 '][' P12 ']'
           DISPLAY '  [' P13 '][' P14 '][' P15 '][' P16 ']'
           MOVE -0.05 TO V
           DISPLAY 'VALUE -0.05'
           MOVE V TO P01
           MOVE V TO P02
           MOVE V TO P03
           MOVE V TO P04
           MOVE V TO P05
           MOVE V TO P06
           MOVE V TO P07
           MOVE V TO P08
           MOVE V TO P09
           MOVE V TO P10
           MOVE V TO P11
           MOVE V TO P12
           MOVE V TO P13
           MOVE V TO P14
           MOVE V TO P15
           MOVE V TO P16
           DISPLAY '  [' P01 '][' P02 '][' P03 '][' P04 ']'
           DISPLAY '  [' P05 '][' P06 '][' P07 '][' P08 ']'
           DISPLAY '  [' P09 '][' P10 '][' P11 '][' P12 ']'
           DISPLAY '  [' P13 '][' P14 '][' P15 '][' P16 ']'
           MOVE 7 TO V
           DISPLAY 'VALUE 7'
           MOVE V TO P01
           MOVE V TO P02
           MOVE V TO P03
           MOVE V TO P04
           MOVE V TO P05
           MOVE V TO P06
           MOVE V TO P07
           MOVE V TO P08
           MOVE V TO P09
           MOVE V TO P10
           MOVE V TO P11
           MOVE V TO P12
           MOVE V TO P13
           MOVE V TO P14
           MOVE V TO P15
           MOVE V TO P16
           DISPLAY '  [' P01 '][' P02 '][' P03 '][' P04 ']'
           DISPLAY '  [' P05 '][' P06 '][' P07 '][' P08 ']'
           DISPLAY '  [' P09 '][' P10 '][' P11 '][' P12 ']'
           DISPLAY '  [' P13 '][' P14 '][' P15 '][' P16 ']'
           MOVE -7 TO V
           DISPLAY 'VALUE -7'
           MOVE V TO P01
           MOVE V TO P02
           MOVE V TO P03
           MOVE V TO P04
           MOVE V TO P05
           MOVE V TO P06
           MOVE V TO P07
           MOVE V TO P08
           MOVE V TO P09
           MOVE V TO P10
           MOVE V TO P11
           MOVE V TO P12
           MOVE V TO P13
           MOVE V TO P14
           MOVE V TO P15
           MOVE V TO P16
           DISPLAY '  [' P01 '][' P02 '][' P03 '][' P04 ']'
           DISPLAY '  [' P05 '][' P06 '][' P07 '][' P08 ']'
           DISPLAY '  [' P09 '][' P10 '][' P11 '][' P12 ']'
           DISPLAY '  [' P13 '][' P14 '][' P15 '][' P16 ']'
           MOVE 1234.5 TO V
           DISPLAY 'VALUE 1234.5'
           MOVE V TO P01
           MOVE V TO P02
           MOVE V TO P03
           MOVE V TO P04
           MOVE V TO P05
           MOVE V TO P06
           MOVE V TO P07
           MOVE V TO P08
           MOVE V TO P09
           MOVE V TO P10
           MOVE V TO P11
           MOVE V TO P12
           MOVE V TO P13
           MOVE V TO P14
           MOVE V TO P15
           MOVE V TO P16
           DISPLAY '  [' P01 '][' P02 '][' P03 '][' P04 ']'
           DISPLAY '  [' P05 '][' P06 '][' P07 '][' P08 ']'
           DISPLAY '  [' P09 '][' P10 '][' P11 '][' P12 ']'
           DISPLAY '  [' P13 '][' P14 '][' P15 '][' P16 ']'
           MOVE -1234.56 TO V
           DISPLAY 'VALUE -1234.56'
           MOVE V TO P01
           MOVE V TO P02
           MOVE V TO P03
           MOVE V TO P04
           MOVE V TO P05
           MOVE V TO P06
           MOVE V TO P07
           MOVE V TO P08
           MOVE V TO P09
           MOVE V TO P10
           MOVE V TO P11
           MOVE V TO P12
           MOVE V TO P13
           MOVE V TO P14
           MOVE V TO P15
           MOVE V TO P16
           DISPLAY '  [' P01 '][' P02 '][' P03 '][' P04 ']'
           DISPLAY '  [' P05 '][' P06 '][' P07 '][' P08 ']'
           DISPLAY '  [' P09 '][' P10 '][' P11 '][' P12 ']'
           DISPLAY '  [' P13 '][' P14 '][' P15 '][' P16 ']'
           MOVE 999999999.99 TO V
           DISPLAY 'VALUE 999999999.99'
           MOVE V TO P01
           MOVE V TO P02
           MOVE V TO P03
           MOVE V TO P04
           MOVE V TO P05
           MOVE V TO P06
           MOVE V TO P07
           MOVE V TO P08
           MOVE V TO P09
           MOVE V TO P10
           MOVE V TO P11
           MOVE V TO P12
           MOVE V TO P13
           MOVE V TO P14
           MOVE V TO P15
           MOVE V TO P16
           DISPLAY '  [' P01 '][' P02 '][' P03 '][' P04 ']'
           DISPLAY '  [' P05 '][' P06 '][' P07 '][' P08 ']'
           DISPLAY '  [' P09 '][' P10 '][' P11 '][' P12 ']'
           DISPLAY '  [' P13 '][' P14 '][' P15 '][' P16 ']'
           MOVE -12345678901.23 TO V
           DISPLAY 'VALUE -12345678901.23'
           MOVE V TO P01
           MOVE V TO P02
           MOVE V TO P03
           MOVE V TO P04
           MOVE V TO P05
           MOVE V TO P06
           MOVE V TO P07
           MOVE V TO P08
           MOVE V TO P09
           MOVE V TO P10
           MOVE V TO P11
           MOVE V TO P12
           MOVE V TO P13
           MOVE V TO P14
           MOVE V TO P15
           MOVE V TO P16
           DISPLAY '  [' P01 '][' P02 '][' P03 '][' P04 ']'
           DISPLAY '  [' P05 '][' P06 '][' P07 '][' P08 ']'
           DISPLAY '  [' P09 '][' P10 '][' P11 '][' P12 ']'
           DISPLAY '  [' P13 '][' P14 '][' P15 '][' P16 ']'
           MOVE '0000000000}' TO NZX
           MOVE NZ TO P01 P02 P03
           DISPLAY 'NEG ZERO [' P01 '][' P02 '][' P03 ']'
           MOVE -0.004 TO P01
           DISPLAY 'LIT -0.004 [' P01 ']'
           MOVE ZERO TO P01 P03
           DISPLAY 'ZERO [' P01 '][' P03 ']'
           MOVE 42 TO P05
           DISPLAY 'LIT 42 [' P05 ']'
           STOP RUN.
