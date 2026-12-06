      * INIT: VALUE 없는 WORKING-STORAGE 초깃값. PICTURE 는 숫자 0,
      * 영숫자 공백. LOW 는 모두 X'00' (GnuCOBOL -fdefaultbyte=0).
      * VALUE 가 있는 항목은 어느 쪽이든 그 값이다.
       IDENTIFICATION DIVISION.
       PROGRAM-ID. INIT.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  NOVAL.
           05  NV-X            PIC X(3).
           05  NV-9            PIC 9(3).
           05  NV-P            PIC S9(3) COMP-3.
           05  NV-B            PIC S9(4) COMP.
           05  NV-V            PIC X(2) VALUE 'OK'.
       01  TBL.
           05  TB-E            PIC X(2) OCCURS 3.
       01  TBV.
           05  TV-E            PIC 9(2) VALUE 7 OCCURS 2.
       01  SOLO                PIC X(4).
       PROCEDURE DIVISION.
           DISPLAY 'NOVAL [' NOVAL ']'
           DISPLAY 'TBL   [' TBL ']'
           DISPLAY 'TBV   [' TBV ']'
           DISPLAY 'SOLO  [' SOLO ']'
           IF SOLO = LOW-VALUES
               DISPLAY 'SOLO IS LOW-VALUES'
           ELSE
               DISPLAY 'SOLO IS NOT LOW-VALUES'
           END-IF
           STOP RUN.
