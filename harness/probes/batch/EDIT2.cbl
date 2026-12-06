      * 배치 보강 프로브: 편집 숫자에서 높은 자리가 잘린 값 (RT-37)
       IDENTIFICATION DIVISION.
       PROGRAM-ID. EDIT2.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  V                   PIC S9(11)V99.
       01  Q1                  PIC ZZZ.ZZ.
       01  Q2                  PIC +++.++.
       01  Q3                  PIC ***.**.
       01  Q4                  PIC Z,ZZ9.
       01  Q5                  PIC $$$,$$9.99.
       01  Q6                  PIC ZZ9.99-.
       PROCEDURE DIVISION.
           MOVE 1000.5 TO V
           PERFORM SHOW
           MOVE -1005 TO V
           PERFORM SHOW
           MOVE 100000 TO V
           PERFORM SHOW
           MOVE 1000000.5 TO V
           PERFORM SHOW
           MOVE 1000 TO V
           PERFORM SHOW
           MOVE -100 TO V
           PERFORM SHOW
           MOVE 12 TO V
           PERFORM SHOW
           STOP RUN.
       SHOW.
           MOVE V TO Q1 Q2 Q3 Q4 Q5 Q6
           DISPLAY '[' Q1 '][' Q2 '][' Q3 '][' Q4 '][' Q5 '][' Q6 ']'.
