      * 검증 하네스 전용: CardDemo 어셈블러 COBDATFT(app/asm/COBDATFT.asm)를
      * COBOL로 옮긴 것. GnuCOBOL에는 어셈블러가 없으므로 원본 쪽에도 이
      * 프로그램을 쓰고, Java 쪽은 같은 소스를 변환기로 바꿔 쓴다. 따라서
      * 동등성 비교는 COBDATFT 를 부르는 프로그램의 동작을 확인하는 것이며
      * COBDATFT 어셈블러 자체를 검증하지는 않는다.
      * 어셈블러와 같은 점: 형식 1(YYYYMMDD) → YYYY-MM-DD, 형식 2
      * (YYYY-MM-DD) → YYYYMMDD 로 지정된 바이트만 옮기고 나머지는 그대로.
      * 다른 점: 오류 문구 칸(38바이트)은 어셈블러가 리터럴 뒤 메모리까지
      * 복사하지만 여기서는 공백으로 채운다.
       IDENTIFICATION DIVISION.
       PROGRAM-ID. COBDATFT.
       DATA DIVISION.
       LINKAGE SECTION.
       01  LK-REC.
           05  LK-IN-TYPE            PIC X.
           05  LK-IN-DATE            PIC X(20).
           05  LK-OUT-TYPE           PIC X.
           05  LK-OUT-DATE           PIC X(20).
           05  LK-ERR-MSG            PIC X(38).
       PROCEDURE DIVISION USING LK-REC.
       0000-MAIN.
           EVALUATE LK-IN-TYPE
               WHEN '1'
                   IF LK-IN-DATE(5:1) = '-' OR LK-OUT-TYPE = '2'
                       MOVE 'INVALID INPUT' TO LK-ERR-MSG
                   ELSE
                       MOVE LK-IN-DATE(1:4) TO LK-OUT-DATE(1:4)
                       MOVE '-' TO LK-OUT-DATE(5:1)
                       MOVE LK-IN-DATE(5:2) TO LK-OUT-DATE(6:2)
                       MOVE '-' TO LK-OUT-DATE(8:1)
                       MOVE LK-IN-DATE(7:2) TO LK-OUT-DATE(9:2)
                   END-IF
               WHEN '2'
                   IF LK-OUT-TYPE = '1'
                       MOVE 'INVALID INPUT' TO LK-ERR-MSG
                   ELSE
                       MOVE LK-IN-DATE(1:4) TO LK-OUT-DATE(1:4)
                       MOVE LK-IN-DATE(6:2) TO LK-OUT-DATE(5:2)
                       MOVE LK-IN-DATE(9:2) TO LK-OUT-DATE(7:2)
                   END-IF
               WHEN OTHER
                   MOVE 'INVALID INPUT' TO LK-ERR-MSG
           END-EVALUATE
           GOBACK.
