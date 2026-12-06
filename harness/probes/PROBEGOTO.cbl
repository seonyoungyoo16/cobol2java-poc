      * GO TO 제어 흐름 프로브: GnuCOBOL 출력과 변환 Java 출력을 맞춘다.
      * 1) PERFORM A THRU A-EXIT 안에서 출구 문단으로 GO TO (CBSTM03B 형태)
      * 2) 뒤로 가는 GO TO 반복
      * 3) PERFORM 범위 밖으로 나갔다가 다시 들어와 범위 끝에서 복귀
      * 4) 중첩 PERFORM 안의 GO TO
      * 5) GO TO ... DEPENDING ON (범위 밖 값은 다음 문장으로)
      * 6) PERFORM ... UNTIL 반복마다 GO TO 출구
      * 7) 인라인 PERFORM VARYING 안에서 GO TO 로 빠져나감
      * 8) GO TO 뒤 같은 문장 안의 실행되지 않는 문장
      * 9) 마지막에 GO TO 로 끝 문단(STOP RUN)으로 이동
       IDENTIFICATION DIVISION.
       PROGRAM-ID. PROBEGOTO.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-MODE             PIC X(04).
       01  WS-N                PIC 9(02) VALUE 0.
       01  WS-I                PIC 9(02) VALUE 0.
       01  WS-K                PIC 9(02) VALUE 0.
       01  WS-SEL              PIC 9(01) VALUE 0.
       01  WS-TRACE            PIC X(60) VALUE SPACES.
       01  WS-PTR              PIC 9(02) VALUE 1.
       PROCEDURE DIVISION.
       0000-MAIN.
           DISPLAY '1 EXIT-JUMP'.
           MOVE 'OPEN' TO WS-MODE.
           PERFORM 1000-PROC THRU 1999-EXIT.
           MOVE 'READ' TO WS-MODE.
           PERFORM 1000-PROC THRU 1999-EXIT.
           MOVE 'XXXX' TO WS-MODE.
           PERFORM 1000-PROC THRU 1999-EXIT.

           DISPLAY '2 BACKWARD-LOOP'.
           MOVE 0 TO WS-N.
           PERFORM 2000-LOOP THRU 2000-LOOP-EXIT.
           DISPLAY 'N=' WS-N.

           DISPLAY '3 OUT-AND-BACK'.
           PERFORM 3000-A THRU 3100-B.
           DISPLAY 'BACK IN MAIN'.

           DISPLAY '4 NESTED'.
           PERFORM 4000-OUTER THRU 4999-OUTER-EXIT.

           DISPLAY '5 DEPENDING'.
           PERFORM VARYING WS-SEL FROM 0 BY 1 UNTIL WS-SEL > 4
               PERFORM 5000-DEP THRU 5999-DEP-EXIT
           END-PERFORM.

           DISPLAY '6 UNTIL-WITH-EXIT'.
           MOVE 0 TO WS-K.
           PERFORM 6000-STEP THRU 6999-STEP-EXIT UNTIL WS-K >= 4.
           DISPLAY 'K=' WS-K.

           DISPLAY '7 BREAK-INLINE'.
           PERFORM 7000-SCAN THRU 7999-SCAN-EXIT.

           DISPLAY '9 FINISH'.
           GO TO 9999-END
           DISPLAY 'NEVER AFTER GO TO'.

       1000-PROC.
           IF WS-MODE = 'OPEN'
               DISPLAY '  OPEN'
               GO TO 1900-EXIT
           END-IF.
           IF WS-MODE = 'READ'
               DISPLAY '  READ'
               GO TO 1900-EXIT
           END-IF.
           DISPLAY '  OTHER'.
       1900-EXIT.
           DISPLAY '  AT 1900 ' WS-MODE.
       1999-EXIT.
           EXIT.

       2000-LOOP.
           ADD 1 TO WS-N.
           IF WS-N < 5
               GO TO 2000-LOOP
           END-IF.
       2000-LOOP-EXIT.
           EXIT.

       3000-A.
           DISPLAY '  IN 3000-A'.
           GO TO 3500-OUTSIDE.
       3100-B.
           DISPLAY '  IN 3100-B (END OF RANGE)'.
       3500-OUTSIDE.
           DISPLAY '  IN 3500-OUTSIDE'.
           IF WS-TRACE = SPACES
               MOVE 'X' TO WS-TRACE
               GO TO 3100-B
           END-IF.
           DISPLAY '  SHOULD NOT REACH 3500 TWICE'.

       4000-OUTER.
           DISPLAY '  OUTER START'.
           PERFORM 4100-INNER THRU 4199-INNER-EXIT.
           DISPLAY '  OUTER AFTER INNER'.
           GO TO 4999-OUTER-EXIT.
           DISPLAY '  NEVER OUTER'.
       4100-INNER.
           DISPLAY '  INNER START'.
           GO TO 4150-INNER-SKIP.
           DISPLAY '  NEVER INNER'.
       4150-INNER-SKIP.
           DISPLAY '  INNER SKIPPED TO 4150'.
       4199-INNER-EXIT.
           EXIT.
       4999-OUTER-EXIT.
           DISPLAY '  OUTER EXIT'.

       5000-DEP.
           GO TO 5100-ONE 5200-TWO 5300-THREE DEPENDING ON WS-SEL.
           DISPLAY '  SEL ' WS-SEL ' FELL THROUGH'.
           GO TO 5999-DEP-EXIT.
       5100-ONE.
           DISPLAY '  SEL ' WS-SEL ' -> ONE'.
           GO TO 5999-DEP-EXIT.
       5200-TWO.
           DISPLAY '  SEL ' WS-SEL ' -> TWO'.
           GO TO 5999-DEP-EXIT.
       5300-THREE.
           DISPLAY '  SEL ' WS-SEL ' -> THREE'.
       5999-DEP-EXIT.
           EXIT.

       6000-STEP.
           ADD 1 TO WS-K.
           IF WS-K = 2
               DISPLAY '  STEP 2 SKIPS'
               GO TO 6999-STEP-EXIT
           END-IF.
           DISPLAY '  STEP ' WS-K.
       6999-STEP-EXIT.
           EXIT.

       7000-SCAN.
           PERFORM VARYING WS-I FROM 1 BY 1 UNTIL WS-I > 9
               DISPLAY '  SCAN ' WS-I
               IF WS-I = 3
                   GO TO 7500-FOUND
               END-IF
           END-PERFORM.
           DISPLAY '  NOT FOUND'.
           GO TO 7999-SCAN-EXIT.
       7500-FOUND.
           DISPLAY '  FOUND AT ' WS-I.
       7999-SCAN-EXIT.
           EXIT.

       9999-END.
           DISPLAY 'END'.
           STOP RUN.
