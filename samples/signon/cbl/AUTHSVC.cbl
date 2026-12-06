      *================================================================
      * AUTHSVC  : 사용자 인증 서비스 (호출형)
      *   CALL 'AUTHSVC' USING AUTH-COMMAREA (AUTHCOMM)
      *   - 로그인: 비밀번호 확인, 5회 연속 실패 시 잠금,
      *     비밀번호 사용 90일 초과 시 변경 요구
      *   - 비밀번호 변경: 현재 비밀번호 확인 후 규칙 검사
      *     (8자 이상, 영문·숫자·기호 포함, 현재와 달라야 함)
      *   - 잠금 해제: 관리자 계정으로 대상 사용자 잠금 해제
      *   모든 요청은 감사 로그(AUDITLOG)에 한 줄씩 남긴다.
      *   비밀번호 원문은 저장하지 않고 솔트 해시만 저장한다.
      *================================================================
       IDENTIFICATION DIVISION.
       PROGRAM-ID. AUTHSVC.
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT USRSEC-FILE ASSIGN TO USRSEC
               ORGANIZATION IS INDEXED
               ACCESS MODE IS RANDOM
               RECORD KEY IS USR-ID
               FILE STATUS IS WS-USR-FS.
           SELECT OPTIONAL AUDIT-FILE ASSIGN TO AUDITLOG
               ORGANIZATION IS LINE SEQUENTIAL
               FILE STATUS IS WS-AUD-FS.
       DATA DIVISION.
       FILE SECTION.
       FD  USRSEC-FILE.
       COPY USRSEC.
       FD  AUDIT-FILE.
       01  AUDIT-REC                   PIC X(80).
       WORKING-STORAGE SECTION.
       01  WS-USR-FS                   PIC X(02).
       01  WS-AUD-FS                   PIC X(02).
       01  WS-POLICY.
           05  WS-MAX-FAIL             PIC 9(01) VALUE 5.
           05  WS-PW-LIFE              PIC 9(03) VALUE 90.
           05  WS-MIN-LEN              PIC 9(02) VALUE 8.
      * 비밀번호에 쓸 수 있는 문자 (1-26 대문자, 27-52 소문자,
      * 53-62 숫자, 63-90 기호)
       01  WS-CHARSET.
           05  FILLER                  PIC X(45) VALUE
               'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrs'.
           05  FILLER                  PIC X(45) VALUE
               'tuvwxyz0123456789!#$%&()*+,-./:;<=>?@[]^_{|}~'.
       01  WS-CHARSET-T REDEFINES WS-CHARSET.
           05  CS-CH                   PIC X(01) OCCURS 90.
       01  WS-WORK.
           05  WS-PW                   PIC X(16).
           05  WS-PW-T REDEFINES WS-PW.
               10  PW-CH               PIC X(01) OCCURS 16.
           05  WS-SALT                 PIC 9(04).
           05  WS-HASH                 PIC 9(10).
           05  WS-H                    PIC S9(15) COMP-3.
           05  WS-LEN                  PIC 9(02).
           05  WS-I                    PIC 9(02).
           05  WS-J                    PIC 9(02).
           05  WS-K                    PIC 9(02).
           05  WS-R                    PIC 9(02).
           05  WS-N-LETTER             PIC 9(02).
           05  WS-N-DIGIT              PIC 9(02).
           05  WS-N-SYMBOL             PIC 9(02).
           05  WS-N-BAD                PIC 9(02).
           05  WS-TODAY-INT            PIC S9(09) COMP.
           05  WS-CHG-INT              PIC S9(09) COMP.
           05  WS-AGE                  PIC S9(05) COMP-3.
           05  WS-EVENT                PIC X(12).
           05  WS-NOW-14               PIC X(14).
       01  WS-AUDIT-LINE.
           05  AL-NOW                  PIC X(14).
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  AL-FUNC                 PIC X(01).
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  AL-USER                 PIC X(08).
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  AL-TARGET               PIC X(08).
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  AL-RC                   PIC 9(02).
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  AL-EVENT                PIC X(12).
           05  FILLER                  PIC X(01) VALUE SPACE.
           05  AL-FAILS                PIC 9(01).
           05  FILLER                  PIC X(28) VALUE SPACES.
       LINKAGE SECTION.
       COPY AUTHCOMM.

       PROCEDURE DIVISION USING AUTH-COMMAREA.
       0000-MAIN.
           MOVE ZERO   TO AUTH-RC AUTH-FAIL-COUNT AUTH-REMAINING
                          AUTH-PW-DAYS-LEFT
           MOVE SPACES TO AUTH-MSG AUTH-USER-NAME AUTH-USER-TYPE
                          AUTH-LAST-LOGIN
           MOVE SPACES TO WS-EVENT
           MOVE FUNCTION UPPER-CASE(AUTH-USER-ID)   TO AUTH-USER-ID
           MOVE FUNCTION UPPER-CASE(AUTH-TARGET-ID) TO AUTH-TARGET-ID
           MOVE AUTH-NOW TO WS-NOW-14
           OPEN I-O USRSEC-FILE
           IF WS-USR-FS NOT = '00'
               MOVE 90 TO AUTH-RC
               MOVE 'SECURITY FILE UNAVAILABLE' TO AUTH-MSG
               MOVE 'FILE-ERROR' TO WS-EVENT
               PERFORM 9000-AUDIT
               GOBACK
           END-IF
           EVALUATE AUTH-FUNC
               WHEN 'L'
                   PERFORM 1000-SIGNON
               WHEN 'C'
                   PERFORM 2000-CHANGE-PASSWORD
               WHEN 'U'
                   PERFORM 3000-UNLOCK
               WHEN OTHER
                   MOVE 32 TO AUTH-RC
                   MOVE 'INVALID REQUEST' TO AUTH-MSG
                   MOVE 'BAD-REQUEST' TO WS-EVENT
           END-EVALUATE
           CLOSE USRSEC-FILE
           PERFORM 9000-AUDIT
           GOBACK.

      *----------------------------------------------------------------
      * 로그인
      *----------------------------------------------------------------
       1000-SIGNON.
           PERFORM 1100-VERIFY-USER
           IF AUTH-RC = 0
               PERFORM 1200-PASSWORD-AGE
               MOVE 0 TO USR-FAIL-COUNT
               IF WS-AGE NOT < WS-PW-LIFE
                   MOVE 04 TO AUTH-RC
                   MOVE 'PASSWORD EXPIRED - CHANGE REQUIRED'
                     TO AUTH-MSG
                   MOVE 'PW-EXPIRED' TO WS-EVENT
               ELSE
                   MOVE WS-NOW-14 TO USR-LAST-LOGIN
                   MOVE 'SIGN-ON SUCCESSFUL' TO AUTH-MSG
                   MOVE 'SIGNON-OK' TO WS-EVENT
               END-IF
               REWRITE USR-SEC-REC
               MOVE USR-FAIL-COUNT TO AUTH-FAIL-COUNT
           END-IF.

      * 사용자를 읽고 상태와 비밀번호를 확인한다. 통과하면 AUTH-RC 0.
      * 비밀번호가 틀리면 실패 횟수를 올리고 한도에 이르면 잠근다.
       1100-VERIFY-USER.
           MOVE AUTH-USER-ID TO USR-ID
           READ USRSEC-FILE
               INVALID KEY
                   MOVE 08 TO AUTH-RC
                   MOVE 'INVALID USER ID OR PASSWORD' TO AUTH-MSG
                   MOVE 'NO-SUCH-USER' TO WS-EVENT
               NOT INVALID KEY
                   PERFORM 1110-CHECK-CREDENTIAL
           END-READ.

       1110-CHECK-CREDENTIAL.
           MOVE USR-NAME       TO AUTH-USER-NAME
           MOVE USR-TYPE       TO AUTH-USER-TYPE
           MOVE USR-LAST-LOGIN TO AUTH-LAST-LOGIN
           MOVE USR-FAIL-COUNT TO AUTH-FAIL-COUNT
           EVALUATE TRUE
               WHEN USR-DISABLED
                   MOVE 16 TO AUTH-RC
                   MOVE 'USER ID DISABLED' TO AUTH-MSG
                   MOVE 'DISABLED' TO WS-EVENT
               WHEN USR-LOCKED
                   MOVE 12 TO AUTH-RC
                   MOVE 'USER ID LOCKED - CONTACT ADMINISTRATOR'
                     TO AUTH-MSG
                   MOVE 'LOCKED' TO WS-EVENT
               WHEN OTHER
                   MOVE AUTH-PASSWORD TO WS-PW
                   MOVE USR-SALT TO WS-SALT
                   PERFORM 8000-HASH-PASSWORD
                   IF WS-HASH = USR-PW-HASH
                       MOVE 0 TO AUTH-RC
                   ELSE
                       PERFORM 1120-RECORD-FAILURE
                   END-IF
           END-EVALUATE.

       1120-RECORD-FAILURE.
           ADD 1 TO USR-FAIL-COUNT
           IF USR-FAIL-COUNT NOT < WS-MAX-FAIL
               MOVE 'L' TO USR-STATUS
               MOVE 12 TO AUTH-RC
               MOVE 'USER ID LOCKED - TOO MANY FAILED ATTEMPTS'
                 TO AUTH-MSG
               MOVE 'LOCKED-NOW' TO WS-EVENT
           ELSE
               MOVE 08 TO AUTH-RC
               MOVE 'INVALID USER ID OR PASSWORD' TO AUTH-MSG
               MOVE 'BAD-PASSWORD' TO WS-EVENT
               COMPUTE AUTH-REMAINING = WS-MAX-FAIL - USR-FAIL-COUNT
           END-IF
           MOVE USR-FAIL-COUNT TO AUTH-FAIL-COUNT
           REWRITE USR-SEC-REC.

       1200-PASSWORD-AGE.
           COMPUTE WS-TODAY-INT =
               FUNCTION INTEGER-OF-DATE(AUTH-NOW-DATE)
           COMPUTE WS-CHG-INT =
               FUNCTION INTEGER-OF-DATE(USR-PW-CHANGED)
           COMPUTE WS-AGE = WS-TODAY-INT - WS-CHG-INT
           COMPUTE AUTH-PW-DAYS-LEFT = WS-PW-LIFE - WS-AGE.

      *----------------------------------------------------------------
      * 비밀번호 변경
      *----------------------------------------------------------------
       2000-CHANGE-PASSWORD.
           PERFORM 1100-VERIFY-USER
           IF AUTH-RC = 0
               PERFORM 2100-CHECK-POLICY
           END-IF
           IF AUTH-RC = 0
               COMPUTE WS-SALT = FUNCTION MOD(USR-SALT * 37
                   + AUTH-NOW-TIME, 9973) + 1
               MOVE AUTH-NEW-PASSWORD TO WS-PW
               PERFORM 8000-HASH-PASSWORD
               MOVE WS-SALT       TO USR-SALT
               MOVE WS-HASH       TO USR-PW-HASH
               MOVE AUTH-NOW-DATE TO USR-PW-CHANGED
               MOVE 0             TO USR-FAIL-COUNT
               MOVE WS-NOW-14     TO USR-LAST-LOGIN
               REWRITE USR-SEC-REC
               MOVE 0 TO AUTH-FAIL-COUNT
               MOVE WS-PW-LIFE TO AUTH-PW-DAYS-LEFT
               MOVE 'PASSWORD CHANGED' TO AUTH-MSG
               MOVE 'PW-CHANGED' TO WS-EVENT
           END-IF.

       2100-CHECK-POLICY.
           MOVE AUTH-NEW-PASSWORD TO WS-PW
           PERFORM 8100-PASSWORD-LENGTH
           MOVE 0 TO WS-N-LETTER WS-N-DIGIT WS-N-SYMBOL WS-N-BAD
           PERFORM VARYING WS-I FROM 1 BY 1 UNTIL WS-I > WS-LEN
               PERFORM 8200-CHAR-INDEX
               EVALUATE TRUE
                   WHEN WS-K = 0
                       ADD 1 TO WS-N-BAD
                   WHEN WS-K < 53
                       ADD 1 TO WS-N-LETTER
                   WHEN WS-K < 63
                       ADD 1 TO WS-N-DIGIT
                   WHEN OTHER
                       ADD 1 TO WS-N-SYMBOL
               END-EVALUATE
           END-PERFORM
           EVALUATE TRUE
               WHEN WS-LEN < WS-MIN-LEN
                   MOVE 24 TO AUTH-RC
                   MOVE 'NEW PASSWORD TOO SHORT' TO AUTH-MSG
               WHEN WS-N-BAD > 0
                   MOVE 24 TO AUTH-RC
                   MOVE 'NEW PASSWORD HAS INVALID CHARACTERS'
                     TO AUTH-MSG
               WHEN WS-N-LETTER = 0 OR WS-N-DIGIT = 0
                                    OR WS-N-SYMBOL = 0
                   MOVE 24 TO AUTH-RC
                   MOVE 'NEW PASSWORD NEEDS LETTER, DIGIT AND SYMBOL'
                     TO AUTH-MSG
               WHEN OTHER
                   MOVE USR-SALT TO WS-SALT
                   PERFORM 8000-HASH-PASSWORD
                   IF WS-HASH = USR-PW-HASH
                       MOVE 24 TO AUTH-RC
                       MOVE 'NEW PASSWORD MUST DIFFER FROM CURRENT'
                         TO AUTH-MSG
                   END-IF
           END-EVALUATE
           IF AUTH-RC = 24
               MOVE 'PW-POLICY' TO WS-EVENT
           END-IF.

      *----------------------------------------------------------------
      * 잠금 해제 (관리자)
      *----------------------------------------------------------------
       3000-UNLOCK.
           PERFORM 1100-VERIFY-USER
           IF AUTH-RC = 0
               IF NOT USR-ADMIN
                   MOVE 28 TO AUTH-RC
                   MOVE 'NOT AUTHORIZED' TO AUTH-MSG
                   MOVE 'NOT-ADMIN' TO WS-EVENT
               ELSE
                   MOVE 0 TO USR-FAIL-COUNT AUTH-FAIL-COUNT
                   REWRITE USR-SEC-REC
                   PERFORM 3100-UNLOCK-TARGET
               END-IF
           END-IF.

       3100-UNLOCK-TARGET.
           MOVE AUTH-TARGET-ID TO USR-ID
           READ USRSEC-FILE
               INVALID KEY
                   MOVE 20 TO AUTH-RC
                   MOVE 'TARGET USER NOT FOUND' TO AUTH-MSG
                   MOVE 'NO-TARGET' TO WS-EVENT
               NOT INVALID KEY
                   IF USR-DISABLED
                       MOVE 16 TO AUTH-RC
                       MOVE 'TARGET USER DISABLED' TO AUTH-MSG
                       MOVE 'DISABLED' TO WS-EVENT
                   ELSE
                       MOVE 'A' TO USR-STATUS
                       MOVE 0 TO USR-FAIL-COUNT
                       REWRITE USR-SEC-REC
                       MOVE 'USER ID UNLOCKED' TO AUTH-MSG
                       MOVE 'UNLOCKED' TO WS-EVENT
                   END-IF
           END-READ.

      *----------------------------------------------------------------
      * 솔트 해시 (반복 32회). WS-PW, WS-SALT -> WS-HASH
      *----------------------------------------------------------------
       8000-HASH-PASSWORD.
           PERFORM 8100-PASSWORD-LENGTH
           COMPUTE WS-H = WS-SALT + 1000003
           PERFORM VARYING WS-R FROM 1 BY 1 UNTIL WS-R > 32
               PERFORM VARYING WS-I FROM 1 BY 1 UNTIL WS-I > WS-LEN
                   PERFORM 8200-CHAR-INDEX
                   COMPUTE WS-H = FUNCTION MOD(WS-H * 131
                       + WS-K * 7919 + WS-I + WS-R, 9999999967)
               END-PERFORM
           END-PERFORM
           MOVE WS-H TO WS-HASH.

      * 뒤 공백을 뺀 길이
       8100-PASSWORD-LENGTH.
           MOVE 0 TO WS-LEN
           PERFORM VARYING WS-I FROM 1 BY 1 UNTIL WS-I > 16
               IF PW-CH(WS-I) NOT = SPACE
                   MOVE WS-I TO WS-LEN
               END-IF
           END-PERFORM.

      * PW-CH(WS-I) 의 WS-CHARSET 위치 -> WS-K (없으면 0)
       8200-CHAR-INDEX.
           MOVE 0 TO WS-K
           PERFORM VARYING WS-J FROM 1 BY 1
                   UNTIL WS-J > 90 OR WS-K > 0
               IF CS-CH(WS-J) = PW-CH(WS-I)
                   MOVE WS-J TO WS-K
               END-IF
           END-PERFORM.

      *----------------------------------------------------------------
      * 감사 로그 한 줄 (비밀번호는 남기지 않는다)
      *----------------------------------------------------------------
       9000-AUDIT.
           MOVE WS-NOW-14      TO AL-NOW
           MOVE AUTH-FUNC      TO AL-FUNC
           MOVE AUTH-USER-ID   TO AL-USER
           MOVE AUTH-TARGET-ID TO AL-TARGET
           MOVE AUTH-RC        TO AL-RC
           MOVE WS-EVENT       TO AL-EVENT
           MOVE AUTH-FAIL-COUNT TO AL-FAILS
           OPEN EXTEND AUDIT-FILE
           IF WS-AUD-FS = '00' OR WS-AUD-FS = '05'
               WRITE AUDIT-REC FROM WS-AUDIT-LINE
               CLOSE AUDIT-FILE
           END-IF.
