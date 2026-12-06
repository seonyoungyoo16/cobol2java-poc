      * PROGRAM COLLATING SEQUENCE IS <EBCDIC 알파벳>: 영숫자 비교 순서가
      * EBCDIC(cp037). 같은 프로그램을 이 절 없이 COLLATE=EBCDIC 으로
      * 변환해도 결과가 같아야 한다 (OptionsProbeTest).
       IDENTIFICATION DIVISION.
       PROGRAM-ID. COLL.
       ENVIRONMENT DIVISION.
       CONFIGURATION SECTION.
       OBJECT-COMPUTER. X PROGRAM COLLATING SEQUENCE IS EB.
       SPECIAL-NAMES. ALPHABET EB IS EBCDIC.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  T.
           05  FILLER PIC X(12) VALUE 'a1A z9Z.-#@$'.
       01  TX REDEFINES T.
           05  C PIC X OCCURS 12.
       01  I PIC 99.
       01  J PIC 99.
       01  ROW.
           05  R PIC X OCCURS 12.
       01  S1 PIC X(4) VALUE 'AB12'.
       01  S2 PIC X(4) VALUE 'ab12'.
       01  S3 PIC X(4) VALUE '12AB'.
       PROCEDURE DIVISION.
           PERFORM VARYING I FROM 1 BY 1 UNTIL I > 12
               PERFORM VARYING J FROM 1 BY 1 UNTIL J > 12
                   IF C(I) < C(J)
                       MOVE '<' TO R(J)
                   ELSE
                       MOVE '.' TO R(J)
                   END-IF
               END-PERFORM
               DISPLAY ROW ' ' C(I)
           END-PERFORM
           IF S1 < S2
               DISPLAY 'AB12 < ab12'
           ELSE
               DISPLAY 'AB12 >= ab12'
           END-IF
           IF S3 < S1
               DISPLAY '12AB < AB12'
           ELSE
               DISPLAY '12AB >= AB12'
           END-IF
           IF S1 > 'AB  '
               DISPLAY 'AB12 > AB'
           ELSE
               DISPLAY 'AB12 <= AB'
           END-IF
           STOP RUN.
