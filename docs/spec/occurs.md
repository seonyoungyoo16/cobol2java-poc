# 구문 명세: OCCURS (고정 길이 표)

- 근거: IBM Enterprise COBOL for z/OS 6.4 Language Reference (확인일 2026-12-06, 각 페이지 갱신일 2026-02-27)
  - [OCCURS clause](https://www.ibm.com/docs/en/cobol-zos/6.4.0?topic=entry-occurs-clause) · [Fixed-length tables](https://www.ibm.com/docs/en/cobol-zos/6.4.0?topic=clause-fixed-length-tables) · [Subscripting](https://www.ibm.com/docs/en/cobol-zos/6.4.0?topic=reference-subscripting)
  - [VALUE clause Format 1](https://www.ibm.com/docs/en/cobol-zos/6.4.0?topic=vc-format-1) · [INITIALIZE statement rules](https://www.ibm.com/docs/en/cobol-zos/6.4.0?topic=statement-initialize-rules) · [SSRANGE](https://www.ibm.com/docs/en/cobol-zos/6.4.0?topic=options-ssrange)
- 실행 기준(오라클): GnuCOBOL 3.1.2 (`c2j-gnucobol:3`). 규칙마다 `test-data/spec/occurs/` 의 COBOL 프로그램을 GnuCOBOL 로 돌린 출력을 정답으로 고정하고, 변환 Java 출력과 바이트 비교한다.
- 이 표의 "규칙 ID"는 테스트 이름과 생성 코드 주석에 그대로 쓴다.

## 지원하는 규칙

| 규칙 ID | IBM 레퍼런스 규칙 (요약) | 변환기 동작 | 확인 테스트 |
|---|---|---|---|
| OC-01 | OCCURS 는 01·66·77·88 에 쓸 수 없다 | 해당 위치의 OCCURS 는 변환 오류 `[OCCURS]` | `OccursTest.rejectsOccursOnLevel01` |
| OC-02 | integer-2 는 0보다 커야 한다. 표는 최대 7차원 | 1 미만이면 변환 오류. 차원 수는 7까지 허용 | `OccursTest.rejectsZeroOccurs` |
| OC-03 | OCCURS 항목에 딸린 다른 절(PIC·USAGE 등)은 각 반복마다 적용 | 한 반복의 길이 = 항목 길이, 표 전체 = 길이 × 횟수 | 정답 비교 `OCC01` |
| OC-04 | 표 원소나 그 하위 항목은 참조할 때 반드시 첨자를 붙인다 (SEARCH·REDEFINES·KEY 등 예외) | 첨자 없는 참조는 변환 오류. 첨자 수가 차원 수와 다르면 변환 오류 | `OccursTest.requiresOneSubscriptPerDimension` |
| OC-05 | 첨자는 바깥(major) → 안(minor) 순서 | 원소 위치 = 첫 원소 위치 + Σ(첨자ₖ − 1) × k차원 한 반복의 길이 | 정답 비교 `OCC02` (2·3차원) |
| OC-06 | 첨자 형태: 정수 리터럴, 정수 숫자 항목(한정 가능), 상대 첨자 `이름 ± 정수` | 세 형태 모두 지원. 숫자 항목은 실행 때 정수로 읽음 | 정답 비교 `OCC02`, `OCC03` |
| OC-07 | 첨자 뒤에 참조 수정 `이름(첨자)(시작:길이)` 가능 | 원소를 먼저 고른 뒤 참조 수정 | 정답 비교 `OCC03` |
| OC-08 | 표 안 항목의 VALUE 는 모든 반복에 같은 값을 넣는다 | 초기화 때 모든 반복에 VALUE 를 넣음. VALUE 없는 숫자 항목은 0 (아래 차이 1) | 정답 비교 `OCC04` |
| OC-09 | INITIALIZE 는 표 원소의 모든 반복을 초기화. FILLER·REDEFINES 하위는 제외. 문자는 SPACE, 숫자는 ZERO | 그룹 INITIALIZE 시 모든 반복에 적용, 원소 하나(`INITIALIZE X(3)`)도 가능. 부호 있는 DISPLAY 숫자는 부호 없는 `0` 으로 채움 (아래 차이 3) | 정답 비교 `OCC04` |
| OC-10 | 첨자로 고른 원소는 보통 항목처럼 MOVE·산술·비교·DISPLAY 에 쓸 수 있다 | 원소 참조를 일반 필드와 같은 방식으로 생성 | 정답 비교 `OCC01`~`OCC03` |
| OC-11 | 표 원소에 딸린 88 조건 이름도 첨자를 붙여 쓴다 | `IF 조건(첨자)`, `SET 조건(첨자) TO TRUE` 지원 | 정답 비교 `OCC05` |
| OC-12 | 표를 담은 그룹 전체 MOVE 는 바이트 복사 | 기존 그룹 MOVE 그대로 | 정답 비교 `OCC05` |

## 이번에 지원하지 않는 규칙 (변환 오류로 멈춤)

| 규칙 | 이유 | 오류 |
|---|---|---|
| OCCURS DEPENDING ON (가변 길이 표) | 길이가 실행 중 바뀌어 레코드 길이·그룹 MOVE 규칙이 달라짐. 다음 단계 | `[OCCURS] OCCURS DEPENDING ON is not supported` |
| INDEXED BY 인덱스 이름, SET 인덱스, SEARCH / SEARCH ALL | 인덱스는 별도 저장 방식(바이트 변위)이 있어 따로 설계 필요 | 인덱스 이름 참조 시 `[INDEX]` |
| ASCENDING/DESCENDING KEY | SEARCH ALL 에서만 의미가 있음. 절은 읽고 무시 | — |
| ALL 첨자 (내장 함수 인자, 표 SORT) | 내장 함수·표 SORT 자체가 미지원 | `[FUNCTION]` / `[SORT]` |

## 원본과 다르게 동작하는 부분 (의도한 차이)

1. **VALUE 없는 항목의 초깃값.** IBM 은 "unpredictable" 이다. 변환본은 GnuCOBOL 처럼 숫자 0, 문자 공백으로 채운다. 원본 결과가 초깃값에 기대는 프로그램은 이미 원본에서도 결과가 일정하지 않다.
2. **첨자 범위를 벗어날 때.** IBM 기본값(NOSSRANGE)은 표 밖 메모리를 그대로 읽고 쓴다(결과 정의 없음). SSRANGE 를 켜면 실제 주소가 표 밖인지 검사해 비정상 종료(ABD)한다.
   변환본은 **첨자마다** 1 ≤ 첨자 ≤ 횟수 를 검사하고, 벗어나면 `CobolRuntimeException("subscript out of range ...")` 로 멈춘다 (종료 코드 ≠ 0).
   SSRANGE 보다 엄격하다 — 2차원 표에서 `(2, 0)` 처럼 주소로는 표 안이지만 첨자가 틀린 경우도 멈춘다. 조용히 다른 원소를 덮어쓰는 것보다 멈추는 쪽이 이관 검증에 안전하다고 판단했다.
   원본이 표 밖 읽기에 기대는 경우(예: DGFiP EFITA3B8 의 `PERFORM VARYING IND FROM 1 BY 1 UNTIL IND > 7` 로 6칸 표 `COTISB-COTIS-OM` 을 더함)는 컴파일 옵션 `SSRANGE=NO` 로 원본처럼 주소대로 읽게 할 수 있다 (01 영역 밖이면 그때만 멈춤, docs/spec/compile-options.md).
3. **부호 있는 DISPLAY 숫자 항목의 INITIALIZE.** IBM 은 숫자 항목을 "MOVE ZERO 처럼" 초기화한다고 적고 있어, `PIC S9(03)` 은 마지막 바이트에 양수 부호가 붙을 수 있다 (EBCDIC `X'C0'`, 이 저장소의 ASCII 표현으로는 `00{`).
   검증 기준인 GnuCOBOL 3.1.2(`-fsign=EBCDIC`)는 같은 문장에서 부호 없는 `000` 을 쓴다 (`MOVE ZERO` 는 `00{`). 변환본은 실행 기준인 GnuCOBOL 을 따른다 — CardDemo CBACT01C 의 ARRYFILE 이 이 차이로 처음에 달랐고, 맞춘 뒤 바이트 단위로 같아졌다.
   실제 메인프레임 출력과 비교할 기회가 생기면 이 항목부터 확인한다. 숫자로 읽을 때는 두 표현 모두 0 이라 계산 결과는 같고, 파일·화면의 바이트만 다를 수 있다.
