# COBOL → Java 변환 PoC 범위와 인수 기준

## 목적
배치 COBOL 프로그램 하나를 **규칙 기반 변환기**로 Java로 바꾸고, 원본과 변환본을 같은 입력으로 실행해
출력이 **바이트 단위로 같다**는 것을 자동으로 증명한다. (LLM 정제 단계는 이번 범위 밖)

## 대상
- 프로그램: AWS CardDemo `CBACT04C` (월 이자 계산 배치, `INTCALC` JCL, `PARM='2022071800'`)
  - 입력: TCATBALF(인덱스, 순차 읽기), XREFFILE(인덱스, 보조키 랜덤 읽기), DISCGRP(인덱스, 랜덤), ACCTFILE(인덱스, I-O·REWRITE)
  - 출력: TRANSACT(고정길이 350바이트 순차), ACCTFILE 갱신, SYSOUT(DISPLAY)
- 원본 실행 기준: GnuCOBOL 3.1.2, `-fsign=EBCDIC`(데이터가 EBCDIC 오버펀치 부호), Docker 컨테이너, `libfaketime`으로 시각 고정
- 인벤토리 분석: CardDemo 배치 프로그램 전체(`app/cbl/CB*.cbl`)

## 구성
| 모듈 | 역할 |
|---|---|
| `converter` | 고정 형식 소스 읽기, COPY 전개, 렉서·파서(AST), 인벤토리 분석, Java 생성기, CLI |
| `runtime` | COBOL 데이터 의미(존드·바이너리·팩드 십진, 부호, 잘림), MOVE·비교·DISPLAY·STRING, 순차·라인순차·인덱스 파일 |
| `harness` | 원본(GnuCOBOL)과 변환본(Java)을 같은 데이터로 실행하고 산출물을 비교해 리포트 생성 |

## 인수 기준
| # | 조건 | 기대 결과 | 확인 위치 |
|---|---|---|---|
| A1 | `inventory`로 CardDemo 배치 12개 분석 | 프로그램별 문장 수·파일·COPY·미지원 구문 리포트 생성, 파싱 실패 0 | `out/inventory.md` |
| A2 | `convert`로 CBACT04C 변환 | 미지원 구문 0, 생성 Java가 `javac`로 컴파일됨, 원본 줄 번호 주석 포함 | `out/java/` |
| A3 | CardDemo 원본 데이터로 원본·변환본 실행 | SYSOUT, TRANSACT, 갱신된 ACCTFILE 3개 산출물 바이트 일치 | `out/equivalence/*/report.md` |
| A4 | 경계 데이터(음수 잔액, 소수 잘림, 그룹 누락→DEFAULT 금리)로 실행 | 위와 동일하게 3개 산출물 일치 | 같은 리포트 |
| A5 | 런타임 단위 테스트 | GnuCOBOL 프로브로 확인한 부호·잘림·DISPLAY 규칙 재현 | JUnit |
| A6 | 미지원 구문이 있는 프로그램 변환 | 조용히 틀린 코드를 만들지 않고 미지원 목록과 함께 실패 | JUnit, CLI 종료코드 |

## 이번 범위 밖 (후속)
- CICS·BMS 화면, DB2 SQL, ALTER(GO TO는 이후 지원), OCCURS DEPENDING ON(고정 길이 OCCURS 는 이후 지원 — `docs/spec/occurs.md`), INDEXED BY·SEARCH, 가변 길이 레코드 READ, SORT/MERGE
- IBM Enterprise COBOL 고유 동작(부호 nibble C/F 선택 등) — 이번 기준 런타임은 GnuCOBOL
- 온프레미스 LLM 정제(네이밍·리팩터링), JCL → Spring Batch 변환

## GnuCOBOL 프로브로 확인한 규칙 (런타임 반영)
- 부호 있는 DISPLAY 숫자: 양수 `{A-I`, 음수 `}J-R` 오버펀치. 값 저장 시 0도 `{`.
- VALUE 없는 WORKING-STORAGE 숫자 초기값은 부호 없는 `0`들. 이 필드를 한 번이라도 읽으면(DISPLAY·연산·MOVE·비교) 마지막 자리가 `{`로 정규화됨.
- 잘림: ROUNDED 없으면 소수 아래는 0 방향 절사, 정수 상위 자리는 잘림.
- DISPLAY: 부호 있는 숫자는 `+/-` + 자릿수 + 소수점, 부호 없는 숫자는 자릿수(+소수점), COMP는 부호 + PIC 자릿수.
- 숫자 → 그룹 MOVE는 바이트 그대로 복사(부호 문자 포함), 숫자 → 영숫자 기본 항목은 부호 없는 자릿수.
- STRING은 채운 부분만 바꾸고 나머지는 그대로 둔다.
- FUNCTION CURRENT-DATE: `YYYYMMDDhhmmsscc±hhmm` 21자.
