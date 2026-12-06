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
- **RT-03 COMP-3.** `자릿수/2+1` 바이트, 마지막 니블이 부호(양수 C, 음수 D, 부호 없음 F; 읽을 때 B도 음수). 9보다 큰 숫자 니블은 9로 읽는다. — 실행 비교(CBACT01C: COMP-3 항목을 출력 파일에 씀), 단위 테스트 `packedRoundTripWithSignNibble`. 잘못된 니블이 든 입력은 미검증.
- **RT-04 BINARY·COMP·COMP-4.** 빅엔디언. 크기는 1~4자리 2바이트, 5~9자리 4바이트, 10~18자리 8바이트(IBM 규칙). 부호 있는 필드는 2의 보수, 부호 없는 필드는 부호 없는 정수로 읽는다. 저장할 때 PIC 자릿수로 잘린다(binary-truncate). — 단위 테스트 `binaryIsBigEndianAndTruncatedToPicDigits`, 실행 비교(CardDemo 배치 전부가 파일 상태 판정에 쓰는 `APPL-RESULT PIC S9(9) COMP`). 오류 경로에서만 쓰는 `TWO-BYTES-BINARY PIC 9(4) BINARY`(상태 9x 표시)는 미검증. 비교 기준인 GnuCOBOL 기본 설정에서 1~2자리 BINARY 크기가 같은지는 미검증.
- **RT-05 COMP-5.** BINARY와 같은 클래스로 처리해 PIC 자릿수로 잘린다. IBM·GnuCOBOL의 COMP-5는 자릿수로 자르지 않으므로 PIC 자릿수를 넘는 값에서 결과가 다를 수 있다. — 미검증(CardDemo 배치에 COMP-5 없음).
- **RT-06 영숫자·그룹.** 바이트를 ISO-8859-1로 1:1 보관한다. 문자 집합 변환을 하지 않으므로 UTF-8·EUC-KR·제어 바이트도 그대로 남는다. — 실행 비교(CBTRN01C trn-bytes).

## 초깃값

- **RT-07 WORKING-STORAGE 초깃값.** VALUE가 있으면 그 값. 없으면 숫자 DISPLAY 항목은 `'0'`, 다른 숫자 항목은 0, 영숫자는 공백. FD 레코드 영역과 LINKAGE 영역은 공백으로 시작한다. IBM은 VALUE 없는 항목을 "unpredictable"로 둔다(의도한 차이, `docs/spec/occurs.md` 1). — 프로브(OCC 초깃값), 실행 비교.
- **RT-08 INITIALIZE.** FILLER·REDEFINES 하위는 건너뛰고, 표는 모든 반복을 초기화한다. 부호 있는 DISPLAY 숫자는 GnuCOBOL처럼 부호 없는 0(`000`)이 된다. IBM은 `00{`가 될 수 있다(의도한 차이, `docs/spec/occurs.md` 3). — 프로브(OCC 초기화).

## MOVE·산술·비교

- **RT-09 MOVE.** 그룹이 한쪽이라도 끼면 바이트 복사(왼쪽 맞춤, 남는 자리 공백, 넘치면 자름). 숫자→숫자는 값 이동(RT-10 저장 규칙). 숫자→영숫자는 부호 없는 자릿수 문자열. 영숫자→숫자는 각 문자가 숫자면 그대로, 아니면 하위 니블 %10. — 단위 테스트 `CobTest`, 실행 비교.
- **RT-10 숫자 저장.** 소수 아래는 0 방향 절사, 정수 상위 자리는 말없이 잘림(ON SIZE ERROR 미지원), 부호 없는 필드는 절댓값, ROUNDED는 0에서 먼 쪽 반올림. — 단위 테스트 `truncatesTowardZeroAndDropsHighOrderDigits`·`unsignedTargetTakesAbsoluteValue`, 실행 비교(CBACT04C 이자 계산 edge).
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
- **RT-28 반환 코드.** 정상 끝(GOBACK·STOP RUN)은 0, CEE3ABD는 16, 그 밖의 런타임 오류(첨자 범위, 0으로 나눔, FILE STATUS 없는 파일의 3x)는 잡히지 않은 Java 예외로 JVM 종료 코드 1이다. RETURN-CODE 특수 레지스터 설정은 지원하지 않는다. — 0·16은 실행 비교.
- **RT-29 CALL.** 변환 프로그램 사이의 CALL은 BY REFERENCE로 01 레벨 영역을 넘긴다. 피호출 프로그램은 실행 단위에서 한 번 만들어 WORKING-STORAGE와 열린 파일이 호출 사이에 유지된다. GOBACK은 호출자로, STOP RUN은 실행 단위 전체를 끝낸다. — 실행 비교(CBSTM03B: 드라이버 DRV03B로 호출), 단위 테스트 `SubprogramTest`.
- **RT-30 FUNCTION CURRENT-DATE.** 21자(`yyyyMMddHHmmss` + 1/100초 2자리 + `±hhmm`). 환경변수 `C2J_FIXED_TIME`이 있으면 그 시각으로 고정한다. 검증은 양쪽 시각을 같은 값으로 고정하고(원본 쪽 libfaketime) Java는 UTC로 실행한다. — 실행 비교(CBACT04C TRANSACT의 처리 시각), 단위 테스트 `currentDateUsesFixedTimeAndOffset`.
- **RT-31 PARM.** JCL PARM은 첫 LINKAGE 영역에 `[2바이트 길이 + 텍스트]`로 넘긴다. — 실행 비교(CBACT04C PARM=2022071800).

## 변환하지 않는 구문

변환기는 지원하지 않는 구문을 만나면 그 프로그램의 Java를 만들지 않는다(말없이 빼지 않음). 예: OCCURS DEPENDING ON, SIGN SEPARATE, 편집 PIC, JUSTIFIED, FLOAT·INDEX·POINTER, LINE SEQUENTIAL VARYING. 변환된 Java가 있다면 그 프로그램은 이 구문들을 쓰지 않는다.
