# 검증 깊이: 증거·차이·커버리지·경계 입력·운영 3자 비교·NIST 회귀

동등성 검증(`scripts/verify.sh`)이 "같다/다르다"만 말하던 것을, 승인자가 **무엇을 얼마나 확인했는지** 판단할 수 있게 넓혔다.
비슷한 도구들과 비교해 부족했던 점(`docs/product/oss-comparison.md`)을 이 순서로 메웠다.

| 순서 | 기능 | 산출물 (검증 실행 폴더 `out/verify/<프로그램>/<데이터셋>/`) | 콘솔 |
|---|---|---|---|
| 1 | 증거 해시 | `evidence.json` | 실행 상세 "실행 증거", 원본·카피북·데이터가 바뀌면 "다시 확인 필요" |
| 2 | 필드 단위 차이 | `report.json` 의 `summary`(레코드 분류·필드 차이), `layout/` | 실행 상세 필드 표, 비교 예외·마스킹 규칙(`#/rules`) |
| 3 | 원본 커버리지 | `coverage.json` | 실행 상세 커버리지 카드, 원본 코드 "실행 안 된 줄" |
| 4 | 처음 갈라진 곳 | `divergence.json` (불일치일 때만) | 실행 상세 "처음 갈라진 곳" |
| 5 | 정적 위험 규칙 | (소스에서 바로 계산) | 인벤토리 "위험" 열, 승인 상세 위험 카드 — [risk-rules.md](risk-rules.md) |
| 6 | 분기 경계 입력 | `boundary.json` | 실행 상세 "자동으로 만든 경계 입력" |
| 7 | 운영(z/OS) 3자 비교 | `threeway.json`, `zos-import.json`, `capture.json` | 승인 상세 "운영 데이터 수집", 실행 상세 3자 비교 |
| 8 | NIST COBOL85 회귀 | `out/nist/nist.json` (검증 실행 폴더와 따로) | "NIST 회귀" (`#/nist`) |

## 1. 증거 해시

검증 판정이 기대는 파일(원본 COBOL, 변환기가 실제로 읽은 카피북, 서브프로그램, 하네스 스텁, 입력 데이터, 산출물)의 SHA-256 을
`evidence.json` 에 남긴다. 콘솔은 화면을 열 때 지금 파일 해시와 맞춰 보고, 하나라도 다르면 그 실행을 "다시 확인 필요"로 표시하고
승인 조건에서 뺀다.

## 2. 필드 단위 차이와 비교 규칙

레코드를 카피북 배치(`Main layout`)로 나눠 필드마다 원본·변환본 값을 보인다 (존드 `1234}` = -123.40, 팩드 부호 니블 포함).
레코드는 같음·일부 다름·한쪽에만 있음으로 분류한다. 실행 시각처럼 받아들일 차이는 **비교 예외**로, 화면에서 가릴 값은 **마스킹**으로
제안하고 다른 담당자가 비밀번호를 다시 넣어 승인해야 적용된다 (마스킹은 보안관리자만). 예외로 통과한 건은 엄격 판정(바이트 같음)과
따로 표시한다. 폐기하면 그 규칙에 기댄 승인을 무효로 만든다.

## 3. 원본 커버리지

GnuCOBOL `-ftraceall` 추적을 원본 문단·문장·분기 지도(`Main coverage-map`)에 맞춘다. 분기는 IF 참·거짓, EVALUATE WHEN·OTHER,
AT END, INVALID KEY, SIZE ERROR, OVERFLOW, EXCEPTION 갈래다. 프로그램 화면은 최신 검증 실행들(다시 확인 필요 제외)의 합집합을 보인다.

## 4. 처음 갈라진 곳

불일치면 추적 호출을 넣은 Java(`Main convert --trace`, `C2J_TRACE`)를 같은 입력으로 한 번 더 돌려 원본 추적과 실행 순서를 맞춘다.
실행 경로가 처음 달라진 문장, 경로가 같으면 첫 차이 레코드를 만든 DISPLAY·WRITE 를 원본 줄로 보인다.

## 6. 분기 경계 입력 (`scripts/boundary.sh`)

외부 풀이기(SMT) 없이 원본 조건에서 값을 만든다 (`c2j.conv.BoundaryGen`).

1. 순차 입력 파일 레코드의 바이트 위치가 READ INTO·MOVE·WRITE FROM 으로 어느 항목에 흘러가는지 따라간다 (같은 길이 MOVE, 그룹 복사는 바이트 범위).
2. 그 항목을 상수·88 값·클래스·부호와 비교하는 조건에서 후보를 만든다: 같은 값, 바로 아래·위(PIC 최소 단위), 88 범위 양 끝과 바깥,
   EVALUATE OTHER 값, 숫자 아닌 바이트. 입력에서 흘러간 값이 인덱스 파일 키가 되는 READ 에는 없는 키를 만든다 (INVALID KEY 갈래).
3. 입력 파일 첫 레코드에서 그 필드만 바꾼 레코드를 원본 레코드 뒤에 붙인다. 쓰기(OUTPUT·I-O) 인덱스 파일 키로 가는 위치는 레코드마다
   다른 값으로 바꿔 중복 키로 끝나지 않게 한다. 읽기 전용 인덱스 파일의 조회 키는 바꾸지 않는다.

```bash
./scripts/boundary.sh CBTRN02C            # → out/verify/CBTRN02C/boundary/ (근거: boundary.json)
```

| 프로그램 | CardDemo 원본 데이터 분기 | 경계 입력 추가 후 | 만든 레코드 | 원본=변환본 |
|---|---|---|---|---|
| CBTRN01C | 37/70 | 39/70 | 1 (없는 카드 번호) | 같음 |
| CBTRN02C | 59/104 | 61/104 | 4 (없는 카드 번호, 금액 0·±0.01) | 같음 |

풀지 않는 것: 여러 필드를 함께 바꿔야 하는 조건, 인덱스 파일 쪽 데이터를 바꿔야 하는 갈래, 계산 결과에 대한 조건, 표(OCCURS) 항목.

## 7. 운영(z/OS) 데이터 수집과 3자 비교

GnuCOBOL 은 원본 실행 기준을 대신할 뿐이다. 운영 결과와 맞춰야 IBM 고유 동작(부호 니블, 중간 결과 자릿수, 컴파일 옵션) 차이까지 잡는다.

```bash
# 1) 수집 폴더 만들기 (콘솔 승인 상세 "운영 데이터 수집"에서 zip 으로도 받는다)
java -cp build/converter c2j.conv.Main capture-jcl --src vendor/carddemo/app/cbl/CBTRN02C.cbl \
  --copy vendor/carddemo/app/cpy --jcl vendor/carddemo/app/jcl/POSTTRAN.jcl --hlq PRD.PARITAS --out cap
#    → cap/pre.jcl, post.jcl, ftp.txt, capture.json, capture.tsv, layout/<DD>.layout.tsv
# 2) 운영: pre.jcl → 원래 Job → post.jcl 순서로 제출, ftp.txt 대로 cap/pre·cap/post 에 바이너리로 받기,
#    원래 Job SYSOUT 은 cap/SYSOUT.txt (선택: 단계 조건 코드를 cap/rc.txt)
# 3) 3자 비교 (FIXED_TIME 은 운영 실행 시각)
FIXED_TIME="2026-12-15 23:10:00" ./scripts/zos-verify.sh CBTRN02C cap
#    → out/verify/CBTRN02C/zos/threeway.json, zos-import.json
```

- 수집 JCL: 단계 DD 를 프로그램의 OPEN 모드로 입력·출력·갱신으로 나눈다. 실행 전 Job 은 입력·갱신, 실행 뒤 Job 은 출력·갱신을
  IDCAMS REPRO 로 FB 순차 데이터셋에 뜬다 (VSAM KSDS·PS 공통). 원래 Job 이 새 세대(+1)로 만든 GDG 는 실행 뒤 (0) 으로 읽는다.
  스냅샷 이름은 `HLQ.JOB.STEP.DD.PRE|POST` (44자를 넘으면 JOB 을 뺌, 단위 8자 넘으면 거절). JCL 은 EBCDIC 으로 올라가므로 주석은 영문이다.
- 마스킹: 각 Job 끝에 은행 마스킹 유틸리티 자리를 주석으로 둔다. 실행 전·뒤에 같은 값 → 같은 값으로 바꾸는 결정적 마스킹이어야 하고,
  계산·키에 쓰이는 필드는 가리면 3자 비교가 맞지 않는다.
- 들여오기(`c2j.rt.tools.ZosImport`): 레코드 배치대로 문자·존드만 바꾸고 COMP-3·BINARY 바이트는 그대로 둔다 (`CodePage`, IBM037·IBM933).
  레코드 길이로 나누어 떨어지지 않으면 거절한다 (ASCII 전송 의심). 받은 파일마다 크기·SHA-256·레코드 수·변환 문제를 남긴다.
  실행 전 스냅샷만 입력으로 쓰고, 받지 못한 입력을 CardDemo 데이터로 채우지 않는다 (`ONLY_INPUT=1`).
- 판정(`c2j.harness.ThreeWay`): 셋 다 같음 / 변환본만 다름 / 원본 실행 환경만 다름(GnuCOBOL 과 운영 차이) / 운영만 다름(실행 시각·데이터·옵션 확인) /
  셋 다 다름 / 운영 결과 없음.

확인 범위: 실제 z/OS 에서 JCL 을 제출해 보지 못했다. 열 72 이전, 이름 8자, DSN 44자 규칙은 단위 테스트로, 들여오기와 3자 판정은
GnuCOBOL 결과를 IBM037 로 바꾼 스냅샷으로 끝까지 실행해 확인했다 (CBTRN02C 산출물 6개 모두 "셋 다 같음").

## 8. NIST COBOL85 회귀 (`scripts/nist.sh`)

공인 COBOL85 검증 묶음(NIST CCVS85 4.2, `newcob.val`)의 프로그램을 원본(GnuCOBOL)과 변환 Java 로 같이 실행해
모듈별로 "같음 / 결과 다름 / Java 컴파일 실패 / 변환 거부 / 원본 제외"를 센다. 변환기를 고칠 때마다 다시 돌려 회귀를 본다.

```bash
# 준비: vendor/nist/newcob.val.tar.gz (GnuCOBOL 프로젝트 SourceForge 배포본, 3,368,733바이트, 저장소에는 넣지 않음)
#   SHA-256 e4513f26a9b38911f7bf882fe3d3339a80b45cabc2caf85eb3055b0f5ce87ee0 이 다르면 멈춘다. 은행 안에서는 반입한 같은 파일을 쓴다.
./scripts/nist.sh            # 전체 13개 모듈 (약 2분)
./scripts/nist.sh NC SQ IX   # 일부 모듈만
#    → out/nist/nist.json, 프로그램별 out/nist/{cobol,java}/<모듈>/<프로그램>/
```

- 나누기(`c2j.conv.Nist.split`): `*HEADER,COBOL|CLBRY|DATA*` 단위로 프로그램·카피북·표준 입력 데이터를 나눈다.
  7열 선택 문자는 EXEC85 기본 설정처럼 A·E·H·L·Y·T 만 넣고 나머지는 주석으로 바꾼다. X-카드는 컴퓨터 이름(X-82·83 → `IBM-370`)과
  X-84(`OMITTED`)만 치환하고, 파일 이름 자리(`XXXXXnnn`)는 ASSIGN 이름으로 그대로 쓴다. 헤더의 `SUBRTN` 은 피호출 프로그램,
  `SUBPRG` 는 같은 폴더에서 이어 실행하는 단계다.
- 실행: 원본은 `scripts/nist-cobol.sh`(컨테이너 안, verify.sh 와 같은 `-fsign=EBCDIC -fassign-clause=external`, 고정 시각),
  변환본은 `c2j.conv.Nist.runJava`(변환 → `javax.tools` 컴파일 → 프로그램마다 새 JVM). 단계마다 인쇄 파일(`XXXXX055`)·표준 출력·종료 코드를 남긴다.
- 판정(`c2j.harness.NistReport`): 원본이 컴파일하지 못하면 "원본 제외"(분모에서 뺌). 같은 실행 단위의 피호출 프로그램이나 이어지는 단계가
  거부되면 실행 단위도 "변환 거부"다. 실행했으면 단계마다 인쇄 결과·표준 출력·종료 코드를 바이트로 비교한다. NIST 보고서 끝의
  자체 판정("TESTS WERE EXECUTED SUCCESSFULLY")도 원본·변환본 각각 읽어 둔다.
- 거부 사유는 프로그램마다 첫 진단만 센다. 그 사유를 고치면 다음 진단이 드러날 수 있다.

### 첫 측정 (2026-12-17, 커밋 8fc113a 기준 변환기 + 이 절의 보강)

| 구분 | 프로그램 |
|---|---|
| 대상 | 458 |
| 원본 제외 | 43 |
| 같음 | 6 |
| 결과 다름 | 0 |
| Java 컴파일 실패 | 0 |
| 변환 거부 | 409 |

거부 사유(첫 진단): `WRITE … ADVANCING` 미지원 228, `DECLARATIVES` 76, 정렬 파일(SD) 33, EBCDIC 이 아닌 PROGRAM COLLATING SEQUENCE 9,
19자리 이상 숫자 리터럴(ARITH=COMPAT) 7, REPORT SECTION 6 순. NIST 프로그램은 모두 결과를 `WRITE … AFTER ADVANCING` 으로 인쇄하므로
이것을 지원하기 전까지 같음 비율은 낮을 수밖에 없다. 반대로 "결과 다름 0"은 변환한 프로그램이 원본과 다르게 동작한 경우(조용한 오변환)가
이 묶음에서 나오지 않았다는 뜻이다.

측정하면서 고친 변환기 결함: `PICTURE IS 999V99` 의 `IS` 를 PIC 문자열로 읽던 토큰화 오류, 읽지 못한 RECORD KEY 표기(`RECORD IX-FS2-KEY`)에서
변환기가 예외로 멈추던 문제(이제 진단으로 거부). 남은 관찰: `SIGN IS LEADING`(분리 아님)은 진단 없이 받아들인다 — NIST 로 확인할 후속 과제.

### 두 번째 측정 (2026-12-19, 커밋 a20796b: `WRITE … ADVANCING` 지원)

`WRITE … BEFORE/AFTER ADVANCING` 을 GnuCOBOL 3.1.2 와 같은 바이트로 변환한다 (`docs/spec/write-advancing.md`).
LINAGE·END-OF-PAGE·C02~C12·CSP 니모닉은 운영(z/OS)과 뜻이 달라 진단으로 거부한다.

| 구분 | 첫 측정 | 두 번째 |
|---|---|---|
| 대상 | 458 | 458 |
| 원본 제외 | 43 | 44 |
| 같음 | 6 (6/415) | **61 (61/414, 14.7%)** |
| 결과 다름 | 0 | 20 |
| Java 컴파일 실패 | 0 | 4 |
| 변환 거부 | 409 | 329 |

- 첫 측정에서 같음이던 6개는 모두 그대로 같음이다. 원본 제외 +1 은 SM204A: 실행 단위의 SM203A 를 GnuCOBOL 도 컴파일하지 못하는
  프로그램인데(`invalid system-name 'XXXXX051'`), 전에는 변환 거부가 먼저 집계됐다.
- 거부 사유(첫 진단): DECLARATIVES 76, 정렬 파일(SD) 33, 지원하지 않는 SET 형식 25, ORGANIZATION RELATIVE 16, DELETE 10,
  EBCDIC 이 아닌 PROGRAM COLLATING SEQUENCE 9 순. LINAGE 는 4.
- **결과 다름 20건은 ADVANCING 이 아니라, ADVANCING 거부에 가려져 있던 기존 변환 결함이다.** 인쇄 결과의 차이는 모두 내용 줄
  (계산 값·상태 코드·판정)이고 줄 바꿈·쪽 바꿈 배치가 다른 곳은 없다. 원인별로:

| 원인 | 정상 종료 여부 | 프로그램 |
|---|---|---|
| 77 레벨 `REDEFINES` 가 저장소를 나눠 쓰지 않음 (`Parser` 가 01 레벨만 REDEFINES 로 연결) | 정상 종료, **조용한 오변환** | NC101A, NC171A |
| PICTURE 의 스케일 기호 `P`(`PP99`, `9(3)P(4)`, `SP(8)9`)를 자릿수에서 버림 | 정상 종료, **조용한 오변환** | NC111A, NC171A, NC250A |
| `SELECT OPTIONAL` 을 기록하지 않음: 없는 파일 OPEN I-O 가 05 가 아니라 35 | 정상 종료, **조용한 오변환** | IX217A |
| FD 의 레코드 길이가 여럿(01 여러 개, `RECORD CONTAINS m TO n`)이면 GnuCOBOL 은 가변 길이 형식으로 쓰는데 Java 는 고정 길이로 씀 | 정상 종료, **조용한 오변환** | SQ107A, SQ218A, SQ219A, IX105A |
| 순차 파일 OPEN I-O 를 늘 37 로 돌려줌: 없는 파일이면 GnuCOBOL 은 35 | 정상 종료, **조용한 오변환** | SQ130A |
| `CLOSE … WITH LOCK` 을 보통 CLOSE 로 처리: 다시 OPEN 하면 38 이어야 함 | 정상 종료, **조용한 오변환** | SQ211A |
| `CLOSE … REEL` 을 파일 닫기로 처리 → 이어진 WRITE 가 상태 48 로 중단 | Java 비정상 종료 (rc 1) | SQ109M, SQ110M |
| 순차 파일 OPEN I-O·REWRITE 미지원 → 상태 37 로 중단 | Java 비정상 종료 | SQ115A, SQ116A |
| 가변 길이(RECORD VARYING) 순차 파일 READ 미지원 | Java 비정상 종료 | SQ220A, SQ221A, SQ224A |
| 한 소스에 이어 붙은 둘째 프로그램(`END PROGRAM` 뒤)을 변환하지 않아 CALL 실패 | Java 비정상 종료 | IC222A, IC237A |

- Java 컴파일 실패 4건: 모듈 IF 의 패키지 이름 `nist.if` 가 Java 예약어(IF107A, IF112A, `c2j.conv.Nist` 의 이름 규칙 문제),
  다른 SECTION 에 있는 같은 이름의 문단을 같은 메서드 이름으로 생성(SQ114A, SQ124A).
- 조용한 오변환 6종(11개 프로그램)은 바로 고칠 후속 과제다. 고치기 전까지는 해당 구문을 진단으로 거부하는 것이 안전하다.

