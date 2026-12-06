      * 배치 보강 프로브: FUNCTION MOD (RT-36), RETURN-CODE (RT-32). CBTRN03C·CBTRN02C
       IDENTIFICATION DIVISION.
       PROGRAM-ID. FUNC.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  A                   PIC S9(04) VALUE 11.
       01  B                   PIC S9(04) VALUE 5.
       01  Z                   PIC S9(04) VALUE 0.
       01  LC                  PIC 9(03) COMP-3 VALUE 20.
       01  PS                  PIC 9(03) COMP-3 VALUE 20.
       01  R                   PIC S9(04)V99.
       PROCEDURE DIVISION.
           COMPUTE R = FUNCTION MOD(A, B)
           DISPLAY 'MOD( 11, 5) ' R
           COMPUTE R = FUNCTION MOD(-11, 5)
           DISPLAY 'MOD(-11, 5) ' R
           COMPUTE R = FUNCTION MOD(11, -5)
           DISPLAY 'MOD( 11,-5) ' R
           COMPUTE R = FUNCTION MOD(-11, -5)
           DISPLAY 'MOD(-11,-5) ' R
           COMPUTE R = FUNCTION MOD(0, B)
           DISPLAY 'MOD(  0, 5) ' R
           IF FUNCTION MOD(LC, PS) = 0 DISPLAY 'LC MOD PS = 0' END-IF
           ADD 1 TO LC
           IF FUNCTION MOD(LC, PS) = 0
               DISPLAY 'NOT ZERO EXPECTED'
           ELSE
               COMPUTE R = FUNCTION MOD(LC, PS)
               DISPLAY 'LC MOD PS = ' R
           END-IF
           COMPUTE R = FUNCTION MOD(A, B) + 100
           DISPLAY 'MOD + 100 ' R
           DISPLAY 'RC START ' RETURN-CODE
           MOVE 4 TO RETURN-CODE
           DISPLAY 'RC AFTER MOVE ' RETURN-CODE
           ADD 8 TO RETURN-CODE
           DISPLAY 'RC AFTER ADD ' RETURN-CODE
           IF RETURN-CODE > 10 DISPLAY 'RC > 10' END-IF
           MOVE ZERO TO RETURN-CODE
           STOP RUN.
