      * OCCURS 프로브 5 (docs/spec/occurs.md OC-11, OC-12)
      * 표 원소의 88 조건(IF·SET TRUE), 표를 담은 그룹 전체 MOVE
       IDENTIFICATION DIVISION.
       PROGRAM-ID. OCC05.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  I                   PIC 9(02).
       01  FLAGS.
           05  FLAG-ENT OCCURS 5 TIMES.
               10  ST          PIC X VALUE 'N'.
                   88  ST-ON   VALUE 'Y'.
                   88  ST-OFF  VALUE 'N' 'X'.
               10  ST-N        PIC 9 VALUE 0.
       01  COPY-OF-FLAGS       PIC X(10).
       PROCEDURE DIVISION.
           SET ST-ON(2) TO TRUE
           SET ST-ON(4) TO TRUE
           MOVE 'X' TO ST(5)
           MOVE 3 TO I
           SET ST-ON(I + 2) TO TRUE
           PERFORM VARYING I FROM 1 BY 1 UNTIL I > 5
               IF ST-ON(I)
                   DISPLAY I ' ON'
               END-IF
               IF ST-OFF(I)
                   DISPLAY I ' OFF'
               END-IF
               IF NOT ST-ON(I) AND NOT ST-OFF(I)
                   DISPLAY I ' ?'
               END-IF
           END-PERFORM
           MOVE FLAGS TO COPY-OF-FLAGS
           DISPLAY COPY-OF-FLAGS
           MOVE 'A1B2C3D4E5' TO FLAGS
           DISPLAY ST(3) ST-N(3) '|' FLAG-ENT(5)
           STOP RUN.
