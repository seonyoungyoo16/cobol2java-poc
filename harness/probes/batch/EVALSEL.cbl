       IDENTIFICATION DIVISION.
       PROGRAM-ID. EVALSEL.
      * RT-39 COPY REPLACING (리터럴 접두어 'X'-, LEADING, 의사 텍스트),
      * EVALUATE ... ALSO / WHEN NOT / ANY / THRU, CALL ... ON EXCEPTION (RT-40).
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 REC-A.
          COPY RPLBOOK REPLACING 'X' BY RA LEADING ==WK== BY ==RA==
                                 ==OLDNAME== BY ==RA-NAME==.
       01 REC-B.
          COPY RPLBOOK REPLACING 'X' BY RB LEADING ==WK== BY ==RB==
                                 ==OLDNAME== BY ==RB-NAME==.
       01 N1 PIC 9(2).
       01 C1 PIC X.
       01 I  PIC 9.
       PROCEDURE DIVISION.
           MOVE 'AB' TO RA-CODE
           MOVE -12.5 TO RA-AMT
           MOVE 7 TO RA-QTY(2)
           MOVE 'Y' TO RA-FLAG
           MOVE 'NAME' TO RA-NAME
           MOVE REC-A TO REC-B
           DISPLAY 'REC-B=' REC-B
           IF RB-ON DISPLAY 'RB-ON' END-IF
           PERFORM VARYING I FROM 1 BY 1 UNTIL I > 6
              EVALUATE I ALSO RB-CODE
                 WHEN 1 ALSO 'AB'
                    DISPLAY I ' ONE-AB'
                 WHEN 2 THRU 3 ALSO NOT 'ZZ'
                    DISPLAY I ' TWO-THREE'
                 WHEN NOT 5 ALSO 'XY'
                    DISPLAY I ' NEVER'
                 WHEN 4 ALSO ANY
                 WHEN 6 ALSO ANY
                    DISPLAY I ' FOUR-OR-SIX'
                 WHEN OTHER
                    DISPLAY I ' OTHER'
              END-EVALUATE
           END-PERFORM
           MOVE 10 TO N1
           MOVE 'Q' TO C1
           EVALUATE TRUE ALSO FALSE
              WHEN N1 > 20 ALSO C1 = 'Q'
                 DISPLAY 'T-F A'
              WHEN N1 = 10 ALSO C1 = 'R'
                 DISPLAY 'T-F B'
              WHEN OTHER
                 DISPLAY 'T-F OTHER'
           END-EVALUATE
      * NOT ON EXCEPTION 은 넣지 않는다: GnuCOBOL 3.1.2 는 그 문장을 ON EXCEPTION 안에서 실행하고
      * 호출이 성공하면 실행하지 않는다 (생성 C 코드로 확인). 변환본은 IBM 규칙을 따른다 (RT-40).
           CALL 'NOSUCHPG' USING REC-A
              ON EXCEPTION DISPLAY 'CALL EXCEPTION'
           END-CALL
           CALL 'NOSUCHPG'
              ON OVERFLOW DISPLAY 'CALL OVERFLOW'
           END-CALL
           STOP RUN.
