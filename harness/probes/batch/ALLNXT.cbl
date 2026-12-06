      * 배치 보강 프로브: ALL 리터럴 (RT-34), NEXT SENTENCE (RT-35). CBTRN03C·CVTRA07Y·CBSTM03A
       IDENTIFICATION DIVISION.
       PROGRAM-ID. ALLNXT.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  LINE-A              PIC X(10) VALUE ALL '-'.
       01  LINE-B              PIC X(07) VALUE ALL 'AB'.
       01  LINE-C              PIC X(05) VALUE ALL SPACES.
       01  GRP.
           05  FILLER          PIC X(04) VALUE ALL '*'.
           05  FILLER          PIC X(05) VALUE ALL 'XYZ'.
       01  NUM-9               PIC 9(04) VALUE ALL '7'.
       01  I                   PIC 9(02) VALUE 0.
       01  CNT                 PIC 9(02) VALUE 0.
       PROCEDURE DIVISION.
           DISPLAY '[' LINE-A '][' LINE-B '][' LINE-C '][' GRP ']'
           DISPLAY NUM-9
           MOVE ALL '=' TO LINE-A
           MOVE ALL 'pq' TO LINE-B
           DISPLAY '[' LINE-A '][' LINE-B ']'
           IF LINE-A = ALL '=' DISPLAY 'EQ ALL =' END-IF
           IF LINE-B = ALL 'pq' DISPLAY 'EQ ALL pq' END-IF
           IF LINE-B NOT = ALL 'p' DISPLAY 'NE ALL p' END-IF
           PERFORM VARYING I FROM 1 BY 1 UNTIL I > 5
               ADD 1 TO CNT
               IF I = 3
                   NEXT SENTENCE
               END-IF
               DISPLAY 'LOOP ' I
           END-PERFORM
           DISPLAY 'AFTER LOOP SAME SENTENCE ' I.
           DISPLAY 'NEXT SENTENCE TARGET I=' I ' CNT=' CNT.
           MOVE 0 TO CNT
           IF CNT = 0
               NEXT SENTENCE
           ELSE
               DISPLAY 'NOT HERE'
           END-IF
           DISPLAY 'SKIPPED BY NEXT SENTENCE'.
           IF CNT = 1
               DISPLAY 'NOT HERE EITHER'
           ELSE
               NEXT SENTENCE.
           DISPLAY 'END'
           STOP RUN.
