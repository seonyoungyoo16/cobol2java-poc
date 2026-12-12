# 런타임 동작 규칙 (c2j.rt)

변환된 Java가 COBOL 문장의 의미를 어떻게 실행하는지 정리한 표다. 콘솔의 AI 검토 요청에 이 문서가 그대로 붙는다.
규칙마다 근거와 확인 상태를 적었다. 비교 기준(오라클)은 GnuCOBOL 3.1.2 `-fsign=EBCDIC`이고, z/OS Enterprise COBOL과 다른 점은 따로 적었다.

확인 상태
- **실행 비교**: 원본 COBOL과 변환 Java를 같은 입력으로 실행해 SYSOUT·출력 파일·반환 코드가 바이트 단위로 같았다 (`out/verify/<프로그램>/<데이터셋>`). stderr는 비교하지 않는다.
- **프로브**: 규칙 하나를 담은 작은 COBOL 프로그램을 GnuCOBOL로 실행한 결과와 맞췄다 (`harness/probes/`).
- **단위 테스트**: JUnit으로 Java 쪽 동작만 고정했다. 원본과의 비교는 아니다.
- **미검증**: 코드 동작은 적은 대로지만 원본과 같은지 실행으로 확인하지 않았다.
- **의도한 차이**: 원본과 다르게 동작하도록 정했다.

## 데이터 표현

- **RT-01 존드 십진(USAGE DISPLAY 숫자).** 한 자리 한 바이트(ASCII 숫자). 부호는 마지막 자리 오버펀치로 양수 `{ABCDEFGHI`, 음수 `}JKLMNOPQR`. 부호 없는 필드는 절댓값만 저장한다. — 실행 비교(CBACT04C carddemo·edge, CBTRN01C trn-bytes), 단위 테스트 `NumericFieldTest`.
- **RT-02 부호 필드 읽기의 부수효과.** 부호 있는 존드 필드의 마지막 바이트가 오버펀치가 아닌 숫자(`0`~`9`)면 값을 읽을 때 양수 오버펀치로 바꿔 저장한다 (GnuCOBOL과 같음). — 단위 테스트 `readingUnsignedFormInSignedFieldNormalizesSign`, 실행 비교(CBACT04C).
- **RT-03 COMP-3.** `자릿수/2+1` 바이트, 마지막 니블이 부호(양수 C, 음수 D, 부호 없음 F; 읽을 때 B도 음수). 9보다 큰 숫자 니블은 9로 읽는다. — 실행 비교(CBACT01C: COMP-3 항목을 출력 파일에 씀, INTCALC: COMP-3 원장 읽기·결과 7개 항목 쓰기), 프로브(`PACKED.cbl`: 홀수·짝수 자릿수, F 니블, 최대값, MOVE로 남은 -0 `D`, 존드↔팩드 MOVE), 단위 테스트 `packedRoundTripWithSignNibble`. 잘못된 니블이 든 입력은 미검증.
- **RT-04 BINARY·COMP·COMP-4.** 빅엔디언. 크기는 1~4자리 2바이트, 5~9자리 4바이트, 10~18자리 8바이트(IBM 규칙). 부호 있는 필드는 2의 보수, 부호 없는 필드는 부호 없는 정수로 읽는다. 저장할 때 PIC 자릿수로 잘린다(binary-truncate). — 단위 테스트 `binaryIsBigEndianAndTruncatedToPicDigits`, 실행 비교(CardDemo 배치 전부가 파일 상태 판정에 쓰는 `APPL-RESULT PIC S9(9) COMP`). 오류 경로에서만 쓰는 `TWO-BYTES-BINARY PIC 9(4) BINARY`(상태 9x 표시)는 미검증. 비교 기준인 GnuCOBOL 기본 설정에서 1~2자리 BINARY 크기가 같은지는 미검증.
- **RT-05 COMP-5.** BINARY와 같은 클래스로 처리해 PIC 자릿수로 잘린다. IBM·GnuCOBOL의 COMP-5는 자릿수로 자르지 않으므로 PIC 자릿수를 넘는 값에서 결과가 다를 수 있다. — 미검증(CardDemo 배치에 COMP-5 없음).
- **RT-06 영숫자·그룹.** 바이트를 ISO-8859-1로 1:1 보관한다. 문자 집합 변환을 하지 않으므로 UTF-8·EUC-KR·제어 바이트도 그대로 남는다. — 실행 비교(CBTRN01C trn-bytes).

## 초깃값

- **RT-07 WORKING-STORAGE 초깃값.** VALUE가 있으면 그 값. 없으면 숫자 DISPLAY 항목은 `'0'`, 다른 숫자 항목은 0, 영숫자는 공백. FD 레코드 영역과 LINKAGE 영역은 공백으로 시작한다. IBM은 VALUE 없는 항목을 "unpredictable"로 둔다(의도한 차이, `docs/spec/occurs.md` 1). — 프로브(OCC 초깃값), 실행 비교.
- **RT-08 INITIALIZE.** FILLER·REDEFINES 하위는 건너뛰고, 표는 모든 반복을 초기화한다. 부호 있는 DISPLAY 숫자는 GnuCOBOL처럼 부호 없는 0(`000`)이 된다. IBM은 `00{`가 될 수 있다(의도한 차이, `docs/spec/occurs.md` 3). — 프로브(OCC 초기화).

## MOVE·산술·비교

- **RT-09 MOVE.** 그룹이 한쪽이라도 끼면 바이트 복사(왼쪽 맞춤, 남는 자리 공백, 넘치면 자름). 숫자→숫자는 값 이동(RT-10 저장 규칙). 숫자→영숫자는 부호 없는 자릿수 문자열. 영숫자→숫자는 각 문자가 숫자면 그대로, 아니면 하위 니블 %10. — 단위 테스트 `CobTest`, 실행 비교.
- **RT-10 숫자 저장.** 소수 아래는 0 방향 절사, 정수 상위 자리는 말없이 잘림(ON SIZE ERROR 구가 있으면 RT-44), 부호 없는 필드는 절댓값, ROUNDED는 0에서 먼 쪽 반올림. — 단위 테스트 `truncatesTowardZeroAndDropsHighOrderDigits`·`unsignedTargetTakesAbsoluteValue`, 실행 비교(CBACT04C 이자 계산 edge).
- **RT-11 산술 정밀도.** 덧셈·뺄셈·곱셈은 BigDecimal 정확 계산, 나눗셈은 소수 38자리에서 절사한 뒤 RT-10으로 저장. 0으로 나누면 런타임 오류로 멈춘다(원본과 비교 미검증). 지수가 정수가 아닌 거듭제곱은 double. — 단위 테스트 `divisionKeepsEnoughPrecisionForTruncation`.
- **RT-12 숫자가 아닌 바이트가 든 존드 필드.** 부호 없는 정수 존드 필드에 숫자가 아닌 바이트가 있으면 산술 규칙이 아니라 GnuCOBOL 실측 바이트 규칙을 쓴다: 같은 길이·부호 없음끼리 MOVE는 바이트 그대로, 그 밖에는 오른쪽 맞춤·공백과 NUL은 `0`·받는 쪽 부호 필드면 오버펀치. 영숫자로 MOVE하면 바이트 그대로. DISPLAY는 바이트 그대로(`B`만 공백). — 프로브(`PROBENUMB.cbl`, 0~255 전 바이트), 실행 비교(CBTRN01C trn-bytes), 단위 테스트 `InvalidZonedDataTest`.
- **RT-13 비교.** 양쪽이 숫자면 값 비교. 아니면 짧은 쪽을 공백으로 채운 영숫자 비교이며 순서는 바이트 값(ISO-8859-1, 부호 없는 바이트) 순이다. 숫자 필드가 영숫자와 비교되면 부호 없는 자릿수 문자열로 비교한다. z/OS는 EBCDIC 순서라 숫자·영문 대소문자의 앞뒤가 다르다(의도한 차이: ASCII 데이터 기준). — 단위 테스트 `comparisonRules`, 실행 비교.
- **RT-14 STRING.** 채운 자리까지만 바꾸고 나머지는 그대로 둔다. 넘치면 OVERFLOW. — 단위 테스트 `stringOverwritesOnlyWhatItFillsAndReportsOverflow`.
- **RT-15 첨자.** 첨자마다 1 ≤ 첨자 ≤ OCCURS 횟수를 검사해 벗어나면 런타임 오류로 멈춘다. IBM 기본(NOSSRANGE)은 표 밖 메모리를 읽고 쓴다(의도한 차이, `docs/spec/occurs.md` 2). OCCURS DEPENDING ON은 변환하지 않는다. — 단위 테스트 `outOfRangeSubscriptStopsInsteadOfOverwriting`.

## DISPLAY

- **RT-16 DISPLAY.** 항목을 이어 붙이고 LF 한 개로 끝낸다. 바이트는 ISO-8859-1로 1:1 출력하므로 입력 바이트가 그대로 나온다. 그룹·영숫자는 원시 바이트(그룹 안 COMP-3·BINARY 바이트도 그대로). 숫자 기본 항목은 GnuCOBOL pretty-display: 부호 있는 필드는 앞에 `+`/`-`, 자릿수는 PIC 자릿수만큼 0 채움, 소수점 표시. — 실행 비교(7개 프로그램 SYSOUT 전부, CBTRN01C trn-bytes의 한글·제어 바이트), 단위 테스트 `displayWritesPrettyNumbersAndRawGroups`·`displayMatchesGnuCobolPrettyDisplay`.

## 파일

- **RT-17 상태 코드.** 런타임이 만드는 값은 다음뿐이다. 00 성공, 10 순차 READ 끝, 22 중복 키 WRITE, 23 키 READ·REWRITE 대상 없음, 30 입출력 예외, 35 INPUT·I-O OPEN 때 파일 없음, 37 순차 파일 I-O OPEN, 41 이미 열림, 42 열리지 않은 파일 CLOSE, 44 가변 길이 WRITE 길이가 범위 밖, 47·48·49 열기 모드와 맞지 않는 READ·WRITE·REWRITE. **04·02·05·46 등은 만들지 않는다** (짧은 마지막 레코드도 00, EOF 뒤 READ도 다시 10). — 상태 10·23·35는 실행 비교(trn-empty·edge-trn·missing-custfile), 나머지는 단위 테스트 `FileTest` 또는 미검증.
- **RT-18 상태 판정.** `AT END`는 상태 10, `INVALID KEY`는 상태 2x, `NOT AT END`·`NOT INVALID KEY`는 상태 첫 글자가 `0`일 때. `READ ... INTO`는 상태 첫 글자가 `0`일 때만 옮긴다. FILE STATUS 항목이 있으면 매번 두 글자를 써 준다. FILE STATUS 없는 파일에서 상태 3x 이상이면 런타임 오류로 멈춘다(원본 비교 미검증).
- **RT-19 CLOSE.** 성공하면 상태 00. 실행 단위가 끝날 때(GOBACK·STOP RUN·CEE3ABD 포함) 열린 채 남은 파일은 자동으로 닫아 쓴 레코드를 남긴다(GnuCOBOL·z/OS LE와 같음). — 실행 비교(CBACT01C: CLOSE 없이 끝나는 출력 파일 3개), 단위 테스트 `openFilesAreClosedAtRunUnitEnd`.
- **RT-20 ORGANIZATION SEQUENTIAL 고정 길이.** 줄바꿈 없이 레코드 바이트만 잇는다. READ는 레코드 길이만큼 읽고, 마지막 레코드가 짧으면 나머지를 공백으로 채워 상태 00. — 실행 비교(CBTRN01C 일일 거래 입력, CBACT01C 출력). 짧은 마지막 레코드는 미검증.
- **RT-21 RECORD VARYING ... DEPENDING ON (SEQUENTIAL).** WRITE는 레코드마다 `[길이 2바이트 빅엔디언, 00, 00]` 머리 뒤 그 길이만큼 쓴다(GnuCOBOL 기본 형식). 길이가 범위 밖이면 상태 44로 쓰지 않는다. 가변 길이 READ는 지원하지 않아 런타임 오류. LINE SEQUENTIAL의 VARYING은 변환하지 않는다. — 실행 비교(CBACT01C VBRCFILE), 단위 테스트 `variableLengthWriteUsesLengthHeaderAndRejectsOutOfRange`.
- **RT-22 LINE SEQUENTIAL.** READ는 LF까지 읽고, 레코드보다 긴 줄은 넘치는 부분을 버리고, 짧은 줄은 공백으로 채운다. CR은 지우지 않는다(검증 입력은 양쪽 모두 CR을 미리 제거). WRITE는 뒤 공백을 지우고 LF를 붙인다. — 단위 테스트 `sequentialFixedAndLineSequential`. 긴 줄·CR은 미검증.
- **RT-23 ORGANIZATION INDEXED (KSDS).** OPEN 때 데이터셋 전체를 메모리에 올리고, OUTPUT·I-O로 열어 바꿨으면 CLOSE 때 다시 쓴다. 키는 바이트를 ISO-8859-1 문자로 1:1 바꾼 문자열이라 순차 READ는 주 키의 **부호 없는** 바이트 값 오름차순이다(0x80 이상 바이트가 0x7F보다 뒤. GnuCOBOL과 같음, z/OS EBCDIC 키 순서와는 다름 — RT-13). 적재 입력의 줄 순서와 상관없이 키 순으로 읽는다. — 실행 비교(CBACT02C·CBACT03C·CBCUS01C 순차 출력, CBTRN01C 키 조회, CBACT04C REWRITE된 ACCTFILE 비교).
- **RT-24 KSDS 키 READ·WRITE·REWRITE.** 키 READ는 레코드 영역의 키 바이트로 찾고 없으면 상태 23(레코드 영역은 그대로). 성공한 키 READ는 순차 위치를 그 키로 옮긴다. 중복 주 키 WRITE는 상태 22. REWRITE는 I-O 모드에서만, 없는 키면 23. — 실행 비교(CBTRN01C edge-trn: 상태 23 72건), 단위 테스트 `indexedSequentialRandomAlternateAndRewrite`.
- **RT-25 KSDS 적재와 중복 키.** 검증용 KSDS는 줄 단위 텍스트를 레코드 길이로 공백 채움해 적재한다. 원본 쪽은 GnuCOBOL 적재 프로그램이 WRITE해 상태 22인 레코드를 건너뛰고, Java 쪽은 `c2j.rt.tools.Repro`가 같은 규칙(처음 것만 남김)으로 적재한다. 따라서 중복 키 데이터는 양쪽 다 첫 레코드만 갖는다. 빈 입력이면 Java 쪽은 0바이트 데이터셋을 만들고, 이를 INPUT으로 OPEN하면 상태 00, 첫 READ가 10이다. 원본 쪽 빈 KSDS와 같은지, 레코드 길이보다 짧은·긴 줄의 적재 결과가 양쪽에서 같은지는 미검증.
- **RT-26 보조 키(ALTERNATE KEY).** 보조 키가 중복을 허용하면 같은 보조 키로 READ할 때 먼저 적재된 레코드를 돌려준다. — 단위 테스트만, 원본 비교 미검증(검증한 CardDemo 배치는 보조 키를 쓰지 않음).

## 프로그램 실행

- **RT-27 CEE3ABD.** `CALL 'CEE3ABD'`는 비정상 종료다. 이후 문장을 실행하지 않고, 열린 파일을 닫고(RT-19), stderr에 메시지를 쓰고 반환 코드 16으로 끝난다. 인자의 ABEND 코드는 반환 코드에 반영하지 않는다. 원본 쪽 검증 하네스도 같은 규칙의 CEE3ABD 대체 프로그램(`harness/cobol/CEE3ABD.cbl`, 반환 코드 16)을 쓴다. z/OS에서는 사용자 ABEND(Uxxxx)다. — 실행 비교(CBTRN01C missing-custfile: SYSOUT 4줄·rc 16 일치), 단위 테스트 `cee3abdAbends`.
- **RT-28 반환 코드.** 정상 끝(GOBACK·STOP RUN)은 0, CEE3ABD는 16, 그 밖의 런타임 오류(첨자 범위, 0으로 나눔, FILE STATUS 없는 파일의 3x)는 잡히지 않은 Java 예외로 JVM 종료 코드 1이다. 프로그램이 RETURN-CODE에 값을 넣으면 정상 끝의 반환 코드는 그 값이다(RT-32). — 0·4·16은 실행 비교.
- **RT-29 CALL.** 변환 프로그램 사이의 CALL은 BY REFERENCE로 넘긴다(01 레벨은 영역 그대로, 하위 항목은 RT-40). 피호출 프로그램은 실행 단위에서 한 번 만들어 WORKING-STORAGE와 열린 파일이 호출 사이에 유지된다. GOBACK은 호출자로, STOP RUN은 실행 단위 전체를 끝낸다. — 실행 비교(CBSTM03B: 드라이버 DRV03B로 호출), 단위 테스트 `SubprogramTest`.
- **RT-30 FUNCTION CURRENT-DATE.** 21자(`yyyyMMddHHmmss` + 1/100초 2자리 + `±hhmm`). 환경변수 `C2J_FIXED_TIME`이 있으면 그 시각으로 고정한다. 검증은 양쪽 시각을 같은 값으로 고정하고(원본 쪽 libfaketime) Java는 UTC로 실행한다. — 실행 비교(CBACT04C TRANSACT의 처리 시각), 단위 테스트 `currentDateUsesFixedTimeAndOffset`.
- **RT-31 PARM.** JCL PARM은 첫 LINKAGE 영역에 `[2바이트 길이 + 텍스트]`로 넘긴다. — 실행 비교(CBACT04C PARM=2022071800).
- **RT-32 RETURN-CODE.** 실행 단위가 함께 쓰는 `S9(9) BINARY` 특수 레지스터다. 프로그램 시작(CALL 포함) 때 0으로 놓고, 정상 끝에서 그 값이 반환 코드가 된다. CEE3ABD는 RETURN-CODE와 상관없이 16이다. — 실행 비교(CBTRN02C carddemo: 거절 거래가 있어 rc 4), 프로브(`FUNC.cbl`), 단위 테스트 `BatchProbeTest`.
- **RT-33 MOVE와 음수 0.** 받는 쪽이 부호 있는 존드·COMP-3이면, 상위 자리가 잘려 결과가 0이어도 보내는 쪽이 음수였으면 음수 부호(`}`, `D`)를 남긴다. 보내는 쪽 음수 판정: 존드는 마지막 바이트 오버펀치(`}` 포함), COMP-3 -0은 양수로 읽음, BINARY·리터럴은 값의 부호(리터럴 -0.004 → `}`). ADD·COMPUTE 결과 0은 양수 0이다. -0을 DISPLAY하면 `+`, `IF -0 = ZERO`는 참이고 NEGATIVE는 거짓이다. — 프로브(`NEG0.cbl`), 실행 비교(CBTRN02C trn-bytes: 금액 -0.00이 TCATBALF에 `}`로 남음).
- **RT-34 ALL 리터럴.** `MOVE ALL 'x'`와 VALUE ALL은 받는 쪽 길이만큼 리터럴을 되풀이한다. `ALL SPACES`·`ALL ZEROS`는 표의 상수로 읽는다. — 프로브(`ALLNXT.cbl`), 실행 비교(CBTRN03C 보고서 구분선 `CVTRA07Y`).
- **RT-35 NEXT SENTENCE.** 다음 마침표 뒤 문장으로 바로 간다. 마침표가 인라인 PERFORM 뒤에 있으면 반복까지 빠져나간다. CBTRN03C는 처리일이 범위 밖인 첫 거래에서 보고를 끝낸다(원본 동작). — 프로브(`ALLNXT.cbl`), 실행 비교(CBTRN03C trn03-cut·trn03-empty).
- **RT-36 FUNCTION MOD.** `a − b × floor(a / b)`. 결과 부호는 b를 따른다(`MOD(-11, 5)` = 4, `MOD(11, -5)` = -4). 쉼표 바로 뒤의 부호 붙은 숫자는 부호 있는 리터럴로 읽는다. b = 0이면 0을 돌려주지만 원본과 비교하지 않았다(미검증). — 프로브(`FUNC.cbl`), 실행 비교(CBTRN03C 20줄 페이지 넘김).
- **RT-37 편집 숫자(NUMERIC-EDITED).** 지원 기호는 9, Z, `*`, 삽입 문자(`, . B 0 /`), 맨 앞·맨 뒤 고정 `+`·`-`, CR, DB, 두 개 이상 이어진 부동 `+ - $`, V다. 값이 0이고 9가 없으면 모두 공백, `*` 편집은 소수점만 남기고 모두 `*`다. 결과가 0이면 부호를 표시하지 않는다. 부동 삽입의 첫 자리도 숫자 한 자리를 받으며, 그 자리 숫자가 0이 아니면(값이 넘침) 그 자리에 부동 기호를 두고 나머지 자리는 0도 그대로 찍는다(`$$$,$$9.99`에 100000 → `$00,000.00`, GnuCOBOL 실측). VALUE 없는 편집 항목은 공백으로 시작한다. 편집 항목은 값이 아닌 문자로 저장되어 DISPLAY·비교·그룹 MOVE는 영숫자처럼 동작한다. P·E·`+`/`-` 부동과 고정 혼용 등 이 밖의 기호는 변환하지 않는다. — 프로브(`EDIT.cbl` 16개 PIC × 9개 값, `EDIT2.cbl` 넘침), 실행 비교(CBTRN03C 금액·합계 편집).
- **RT-38 FUNCTION UPPER-CASE·LOWER-CASE·INTEGER-OF-DATE.** UPPER-CASE·LOWER-CASE는 ASCII 영문자만 바꾼다(그 밖의 바이트는 그대로). INTEGER-OF-DATE는 1601-01-01을 1로 세는 일수이고, 날짜가 틀리거나 연도가 1601~9999 밖이면 0이다. — 프로브(`FUNC2.cbl`), 실행 비교(SIGNBAT: 로그인 서비스 AUTHSVC의 비밀번호 사용 기간).
- **RT-39 COPY ... REPLACING.** COPYBOOK의 논리 줄(8~72열, 연속 줄을 합친 뒤)을 텍스트 단어 단위로 바꾼 뒤 토큰화한다. 텍스트 단어는 리터럴, COBOL 단어, PIC 문자열(`X(2)`는 한 단어), 구두점이다. 피연산자는 `==의사 텍스트==`, 단어, 리터럴이고 `LEADING`·`TRAILING ==단어==`는 단어의 앞·뒷부분만 바꾼다. 바꾼 결과는 다시 비교하지 않는다. `'X'-CLE`처럼 리터럴 바로 뒤에 붙은 `-CLE`는 별개의 단어라, `REPLACING 'X' BY BASEB`는 `BASEB-CLE`가 된다(DGFiP 원본이 쓰는 형태, GnuCOBOL 3.1.2가 같은 원문을 받는다). 여러 단어짜리 피연산자는 한 줄 안에서만 찾는다(줄을 넘는 일치는 바꾸지 않음 — 미검증 경계). — 프로브(`EVALSEL.cbl` + `RPLBOOK.cpy`), 실행 비교(TFBATCH: 서브프로그램 5개의 COPY REPLACING 28곳, 카피북 16종을 접두어만 바꿔 여러 번 씀), 단위 테스트 `LegacyConstructsTest`.
- **RT-40 CALL 하위 항목·ON EXCEPTION.** 하위 항목을 넘기면 같은 길이의 영역에 복사해 넘기고, 돌아온 뒤(STOP RUN·오류로 빠져나가도) 되돌려 쓴다. 겹치는 영역을 두 인수로 넘기면 결과가 BY REFERENCE와 달라질 수 있어 멈춘다(01 레벨끼리는 허용). `ON EXCEPTION`(또는 `ON OVERFLOW`)은 피호출 프로그램을 찾지 못했을 때 부르지 않고 실행하고, 없으면 오류로 멈춘다. `NOT ON EXCEPTION`은 부른 뒤에 실행한다(IBM 규칙). GnuCOBOL 3.1.2는 `NOT ON EXCEPTION` 문장을 실패 쪽(ON EXCEPTION 뒤)에서 실행하고 성공 쪽에서 빠뜨린다(생성 C 코드로 확인) — 이 부분은 **의도한 차이**이고 원본과 비교하지 않았다. — 실행 비교(TFBATCH: `COMBAT-DAN` 등 하위 항목을 EFITAUX2에 넘김, 없는 FMSTAU2 호출 → CR 24), 프로브(`EVALSEL.cbl`: ON EXCEPTION·ON OVERFLOW), 단위 테스트 `SubprogramTest`.
- **RT-41 EXTERNAL.** `01`/`77 ... EXTERNAL` 항목은 실행 단위에서 이름당 하나의 영역이다. 처음 만든 프로그램만 VALUE·기본값으로 초기화한다(GnuCOBOL `cob_initial_external`과 같음). 길이가 다르면 멈춘다. `FD ... EXTERNAL`은 파일 연결과 레코드 영역을 나눠 쓴다: 한 프로그램이 연 파일을 다른 프로그램이 읽고 쓰며, 상태 코드는 그 I/O 문장을 실행한 프로그램의 FILE STATUS 항목으로 돌려준다. `GLOBAL`은 중첩 프로그램을 지원하지 않아 효과가 없다. 이전에는 EXTERNAL을 말없이 무시했다(공유가 필요한 프로그램이 오류 없이 다른 결과를 낼 수 있었다). — 실행 비교(TFBATCH: 드라이버가 연 TAUDIS를 EFITAUX2가 읽고 TAUDIS-FS를 함께 씀), 단위 테스트 `SubprogramTest`.
- **RT-42 같은 속성의 DISPLAY 숫자 MOVE.** 자릿수·소수 자릿수·부호 유무가 같은 존드 숫자끼리의 MOVE는 바이트를 그대로 복사한다. 부호 없는 형태로 저장된 부호 필드(`00000`)도 그대로 옮기고, 보내는 쪽도 정규화하지 않는다. 속성이 다르면 값으로 옮기며 부호를 붙인다(`000000{`). GnuCOBOL이 같은 속성 MOVE를 메모리 복사로 처리하는 동작이다. IBM은 NUMPROC(NOPFD)에서 부호를 고칠 수 있어 메인프레임 출력과는 다를 수 있다(미검증). — 프로브(`MOVESAME.cbl`), 실행 비교(TFBATCH: INITIALIZE로 `00000`이 된 COTISNB-DFIXCAA를 RETOURNB-MCTCAD로 옮김).
- **RT-43 ROUNDED MODE.** `ROUNDED`만 쓰면 NEAREST-AWAY-FROM-ZERO(사사오입). `ROUNDED MODE IS` 뒤 이름은 Java `RoundingMode`로 옮긴다: NEAREST-EVEN → HALF_EVEN(은행가 반올림), NEAREST-TOWARD-ZERO → HALF_DOWN, AWAY-FROM-ZERO → UP, TOWARD-GREATER → CEILING, TOWARD-LESSER → FLOOR, TRUNCATION → DOWN. 반올림은 받는 항목의 소수 자릿수에서 한 번만 하고, 그 뒤 상위 자리 잘림(RT-10)이 적용된다(999.95를 `S9(3)V9`에 사사오입하면 000.0). 나눗셈은 38자리까지 계산한 값을 반올림한다. PROHIBITED는 변환하지 않는다. — 프로브(`RNDMODE.cbl`: 10개 값 × 7개 모드 × 존드·COMP-3·BINARY·부호 없는 항목, 나눗셈·곱셈·ADD·SUBTRACT), 실행 비교(INTCALC boundary·random), 단위 테스트 `ArithProbeTest`, 대조 실험 `roundingModeMutationIsDetected`.
- **RT-44 ON SIZE ERROR / NOT ON SIZE ERROR.** COMPUTE·ADD·SUBTRACT·MULTIPLY·DIVIDE(REMAINDER 제외). 반올림까지 한 값의 정수 상위 자리가 PIC 자릿수를 넘거나(TRUNC=BIN 바이너리는 바이트 용량) 0으로 나누면 SIZE ERROR다. 그 받는 항목은 바뀌지 않고, 받는 항목이 여럿이면 항목마다 판정해 넘치지 않는 항목은 저장한다(하나라도 넘치면 ON SIZE ERROR). 소수 아래 절사, 부호 없는 항목에 음수는 SIZE ERROR가 아니다. 구가 없으면 지금처럼 상위 자리를 자른다. 범위 함정: SIZE ERROR 구 안의 산술 문장에 `END-ADD` 등이 없으면 바깥 `END-xxx`와 `NOT ON SIZE ERROR`를 안쪽 문장이 가져가고, 그 뒤 문장은 마침표까지 바깥 구 안에 남는다(GnuCOBOL도 같음, 샘플 INTCALC 초안이 이 때문에 무한 반복했다). — 프로브(`SIZEERR.cbl`: 넘침·0 나누기·여러 받는 항목·ROUNDED로 넘침·BINARY·COMP-3·부호 없는 항목·범위 함정), 실행 비교(INTCALC: 플래그 B·S·Z), 단위 테스트 `ArithProbeTest`, 대조 실험 `sizeErrorMutationIsDetected`.
- **RT-45 FUNCTION ORD.** 첫 바이트 값 + 1. — 프로브(`PACKED.cbl`: COMP-3 바이트를 16진수로 출력하는 데 씀).
- **RT-46 EBCDIC 레코드 변환 (c2j.rt.tools.CodePage).** 프로그램 실행이 아니라 데이터 준비 단계 규칙이다. 카피북 배치(`c2j.conv.Main layout`)대로 항목마다 바꾼다: 문자 항목은 코드 페이지(기본 IBM037) 표, 존드는 니블 계산(존 F 숫자, 부호 바이트 존 C·D ↔ GnuCOBOL `-fsign=EBCDIC` 오버펀치 `{A-I`·`}J-R`), COMP-3·BINARY는 바이트 그대로(COMP-3 니블 검사). 규칙에 맞지 않는 바이트(존드 자리의 공백, 잘못된 니블)는 고치지 않고 위치를 보고하며 종료 코드 3. REDEFINES·OCCURS·레코드 여럿인 파일은 바이트 해석이 하나로 정해지지 않아 배치를 만들지 않는다. JDK IBM037은 NL(0x15)과 LF(0x25)를 둘 다 U+000A로 읽어 왕복하면 0x25가 0x15로 바뀐다 → 디코드 표의 0x15를 IBM CDRA처럼 U+0085로 바꾸고 인코더 대신 역표를 쓴다. — 단위 테스트 `CodePageTest`(256바이트 무손실 왕복, glibc iconv 표와 256바이트 비교), 통합 테스트 `BankIntGoldenTest`(Python 독립 구현 기대본과 원장 바이트 비교, 결과 EBCDIC 비교·왕복). IBM037·IBM933(RT-47) 밖의 코드 페이지는 미검증.
- **RT-47 혼합 코드 페이지 IBM933 (한국어 EBCDIC).** 문자 항목은 한 바이트 문자와 `SO(0x0E) … 두 바이트 문자 … SI(0x0F)`가 섞인다. 항목마다 한 바이트 상태에서 시작해 읽고 ASCII 쪽(MS949·CP949)으로 바꾼 뒤, SO·SI가 빠져 짧아진 만큼 뒤를 공백(0x20)으로 채운다. 거꾸로는 SO·SI가 붙어 길어지므로 뒤 공백을 줄여 맞추고 나머지를 0x40으로 채운다. 줄여도 들어가지 않거나, SO를 SI로 닫지 않았거나, IBM933에 없는 글자(CP949 확장 한글 `똠` 등, IBM933 한글은 11,172자 중 2,620자)면 자르거나 바꾸지 않고 보고한다. JDK x-IBM933은 KS X 1001 기호 6자(0x4143 가운뎃점, 0x4148, 0x4149, 0x42A1, 0x4954, 0x496F)를 glibc·KS X 1001과 다른 유니코드로 읽는다. 특히 가운뎃점을 U+30FB로 읽어 MS949로 바꿀 수 없으므로 표준 쪽으로 고쳐 쓴다. 존드·COMP-3·BINARY는 RT-46과 같다. 두 바이트 전용 항목(PIC G·N)은 레이아웃에서 문자(X)로 보지 않아 다루지 않는다. — 단위 테스트 `CodePageTest`(glibc iconv 표 8,479줄: 한 바이트 254개·KS X 1001 8,225자 전수, SO/SI 짝, 길이 넘침, 확장 한글), 통합 테스트 `BankIntGoldenTest`(korean: 한글·한자·기호·전각 공백 이름 10건, glibc iconv로 만든 원장과 비교·왕복), 실행 비교(INTCALC korean).

## 변환하지 않는 구문

변환기는 지원하지 않는 구문을 만나면 그 프로그램의 Java를 만들지 않는다(말없이 빼지 않음). 예: OCCURS DEPENDING ON, SIGN SEPARATE, RT-37 밖의 편집 PIC 기호, JUSTIFIED, FLOAT·INDEX·POINTER, LINE SEQUENTIAL VARYING. `SET ADDRESS OF`·POINTER 대입은 z/OS 저장소 주소를 직접 다루는 코드라 "플랫폼 종속"으로, 레코드 밖 항목을 RECORD KEY로 쓰는 소스는 "원본 결함"으로 따로 표시한다(인벤토리 막힘 유형, 단위 테스트 `InventoryBlockerTest`). 변환된 Java가 있다면 그 프로그램은 이 구문들을 쓰지 않는다.
