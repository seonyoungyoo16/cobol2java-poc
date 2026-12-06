       IDENTIFICATION DIVISION.
       PROGRAM-ID. TFBATCH.
      *----------------------------------------------------------------*
      * 재산세 계산 일괄 실행                                           *
      * 요청 파일(TFREQ)의 건마다 DGFiP 계산 모듈 진입점을 부르고       *
      * 결과(CR·RC·계산 결과 600자)를 TFRSP 에 쓴다.                    *
      *   건물분  CTXTA3B -> EFITA3B8 -> EFITAUX2(세율 파일 TAUDIS)     *
      *   토지분  CTXTA3N -> EFITA3N8 -> EFITAUX2                       *
      * TAUDIS 는 EXTERNAL 파일이다: 여기서 열고 EFITAUX2 가 읽는다.    *
      *----------------------------------------------------------------*
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT TFREQ  ASSIGN TO TFREQ
                  ORGANIZATION LINE SEQUENTIAL
                  FILE STATUS REQ-FS.
           SELECT TFRSP  ASSIGN TO TFRSP
                  ORGANIZATION LINE SEQUENTIAL
                  FILE STATUS RSP-FS.
           SELECT TAUDIS ASSIGN TO TAUDIS
                  ORGANIZATION INDEXED
                  ACCESS MODE  DYNAMIC
                  RECORD KEY   TAUDIS-CLE
                  FILE STATUS  TAUDIS-FS.
       DATA DIVISION.
       FILE SECTION.
       FD  TFREQ.
           COPY TFREQ.
       FD  TFRSP.
       01  RSP-REC.
           05 RSP-ID               PIC X(8).
           05 RSP-KIND             PIC X.
           05 RSP-CR               PIC 9(2).
           05 RSP-RC               PIC 9(2).
           05 RSP-AREA             PIC X(600).
       FD  TAUDIS EXTERNAL
           RECORD CONTAINS 3000 CHARACTERS.
       01  TAUDIS-DATA.
           02 TAUDIS-CLE           PIC X(12).
           02 TAUDIS-SUITE         PIC X(2988).
       WORKING-STORAGE SECTION.
       01  TAUDIS-FS               PIC XX EXTERNAL.
       01  REQ-FS                  PIC XX.
       01  RSP-FS                  PIC XX.
       01  WS-EOF                  PIC X VALUE 'N'.
       01  ENTREE                  PIC X(600).
       01  SORTIE                  PIC X(600).
       01  CRM                     PIC 9(2).
       01  RCM                     PIC 9(2).
       01  CNT-READ                PIC 9(5) VALUE 0.
       01  CNT-OK                  PIC 9(5) VALUE 0.
       01  CNT-KO                  PIC 9(5) VALUE 0.
       01  CNT-BATI                PIC 9(5) VALUE 0.
       01  CNT-NBATI               PIC 9(5) VALUE 0.
       PROCEDURE DIVISION.
       MAIN-PARA.
           OPEN INPUT TFREQ
           IF REQ-FS NOT = '00'
              DISPLAY 'TFREQ OPEN ERROR ' REQ-FS
              MOVE 12 TO RETURN-CODE
              STOP RUN
           END-IF
           OPEN INPUT TAUDIS
           DISPLAY 'TAUDIS OPEN ' TAUDIS-FS
           OPEN OUTPUT TFRSP
           PERFORM UNTIL WS-EOF = 'Y'
              READ TFREQ
                 AT END MOVE 'Y' TO WS-EOF
                 NOT AT END PERFORM CALC-ONE
              END-READ
           END-PERFORM
           CLOSE TFREQ TAUDIS TFRSP
           DISPLAY 'REQUESTS   ' CNT-READ
           DISPLAY 'BUILT      ' CNT-BATI
           DISPLAY 'NON-BUILT  ' CNT-NBATI
           DISPLAY 'CR ZERO    ' CNT-OK
           DISPLAY 'CR NONZERO ' CNT-KO
           IF CNT-KO > 0
              MOVE 4 TO RETURN-CODE
           END-IF
           STOP RUN.

       CALC-ONE.
           ADD 1 TO CNT-READ
           MOVE REQ-AREA TO ENTREE
           MOVE SPACES   TO SORTIE
           MOVE 0        TO RCM
           IF REQ-MODE = 'M'
              MOVE 99 TO CRM
           ELSE
              MOVE 0  TO CRM
           END-IF
           IF REQ-KIND = 'N'
              ADD 1 TO CNT-NBATI
              CALL 'CTXTA3N' USING ENTREE SORTIE CRM RCM
           ELSE
              ADD 1 TO CNT-BATI
              CALL 'CTXTA3B' USING ENTREE SORTIE CRM RCM
           END-IF
           IF CRM = 0
              ADD 1 TO CNT-OK
           ELSE
              ADD 1 TO CNT-KO
           END-IF
           MOVE REQ-ID   TO RSP-ID
           MOVE REQ-KIND TO RSP-KIND
           MOVE CRM      TO RSP-CR
           MOVE RCM      TO RSP-RC
           MOVE SORTIE   TO RSP-AREA
           WRITE RSP-REC.
