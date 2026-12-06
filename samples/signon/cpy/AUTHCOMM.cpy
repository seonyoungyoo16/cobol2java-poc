      *----------------------------------------------------------------
      * AUTHCOMM: AUTHSVC 호출 영역
      *   AUTH-FUNC  L 로그인, C 비밀번호 변경, U 잠금 해제(관리자)
      *   AUTH-RC    00 정상             04 비밀번호 만료(변경 필요)
      *              08 ID/비밀번호 불일치 12 잠김
      *              16 사용 중지        20 대상 사용자 없음
      *              24 새 비밀번호 규칙 28 권한 없음
      *              32 잘못된 요청      90 보안 파일 오류
      *----------------------------------------------------------------
       01  AUTH-COMMAREA.
           05  AUTH-REQUEST.
               10  AUTH-FUNC           PIC X(01).
               10  AUTH-USER-ID        PIC X(08).
               10  AUTH-PASSWORD       PIC X(16).
               10  AUTH-NEW-PASSWORD   PIC X(16).
               10  AUTH-TARGET-ID      PIC X(08).
               10  AUTH-NOW.
                   15  AUTH-NOW-DATE   PIC 9(08).
                   15  AUTH-NOW-TIME   PIC 9(06).
           05  AUTH-RESULT.
               10  AUTH-RC             PIC 9(02).
               10  AUTH-MSG            PIC X(50).
               10  AUTH-USER-NAME      PIC X(25).
               10  AUTH-USER-TYPE      PIC X(01).
               10  AUTH-FAIL-COUNT     PIC 9(01).
               10  AUTH-REMAINING      PIC 9(01).
               10  AUTH-PW-DAYS-LEFT   PIC S9(03).
               10  AUTH-LAST-LOGIN     PIC X(14).
