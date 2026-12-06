      * ZWB(YES): 부호 있는 존드 숫자를 영숫자와 비교할 때 부호를 뗀다.
       IDENTIFICATION DIVISION.
       PROGRAM-ID. ZWB.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  ZN                  PIC S9(3) VALUE -5.
       01  ZP                  PIC S9(3) VALUE +5.
       01  AC                  PIC X(3) VALUE '005'.
       PROCEDURE DIVISION.
           IF ZN = AC
               DISPLAY 'ZN = AC'
           ELSE
               DISPLAY 'ZN NOT = AC'
           END-IF
           IF ZP = AC
               DISPLAY 'ZP = AC'
           ELSE
               DISPLAY 'ZP NOT = AC'
           END-IF
           STOP RUN.
