# 골든 산출물

`scripts/equivalence.sh`로 **원본 COBOL(GnuCOBOL 3.1.2, `-fsign=EBCDIC`, 시각 고정 2026-12-05 09:30:15 UTC, PARM=2022071800)** 을 실행해 얻은 산출물이다.
Docker 없이 도는 JUnit 통합 테스트(`Cbact04cGoldenTest`)가 변환된 Java의 결과를 이 파일들과 바이트 단위로 비교한다.

| 폴더 | 입력 |
|---|---|
| `carddemo/` | AWS CardDemo 원본 데이터 (CRLF 제거) |
| `edge/` | `harness/make_edge_dataset.py`로 만든 경계값 데이터 |

원본 동작이 바뀌는 경우(예: 데이터셋 변경)에만 `scripts/equivalence.sh` 실행 후 다시 복사한다.

## 읽기 전용 배치 4개

`test-data/golden/<프로그램>/<데이터셋>/`은 `scripts/verify.sh`로 원본을 실행해 얻은 `SYSOUT.txt`, `rc.txt`와 함께,
그때 쓴 입력(`input/`: DD 이름별 텍스트, 순차 파일은 고정 길이 `.dat`)과 파일 명세(`files.tsv`, 변환기 `files` 출력)를 담는다.
`ReadOnlyBatchGoldenTest`가 이 명세대로 입력을 준비해 변환본을 실행하고 비교한다.

| 데이터셋 | 입력 |
|---|---|
| `carddemo` | CardDemo 원본 데이터 |
| `edge` | `harness/make_trn_edge.py`로 만든 `test-data/edge-trn` (없는 카드·공백 카드·계좌 없는 교차참조·삭제된 계좌) |

## 은행 계산 규칙 (INTCALC)

`INTCALC/<데이터셋>/`은 `scripts/bankint.sh <데이터셋>`으로 원본을 실행해 얻은 `SYSOUT.txt`·`rc.txt`·`INTRSLT.dat`(COMP-3 결과, 64바이트 고정)와,
그 결과를 IBM037로 바꾼 `intrslt.ebc`다. 입력은 `samples/bankint/datasets/<데이터셋>/acctmast.ebc`(EBCDIC 원장)이다. `BankIntGoldenTest`가 비교한다.
`probes/arith/`는 `scripts/probe.sh arith`(ROUNDED MODE·ON SIZE ERROR·COMP-3)의 출력이고 `ArithProbeTest`가 비교한다.
`../codepage/ibm037-glibc-iconv.latin1`은 0x00~0xFF를 glibc `iconv -f IBM037 -t ISO-8859-1`로 바꾼 256바이트(`CodePageTest`).
`../codepage/ibm933-glibc.tsv`는 glibc iconv로 만든 IBM933 기준표(`harness/codepage/make_ibm933_table.py`, `CodePageTest`). `INTCALC/korean`의 입력은 IBM933 원장이고 ASCII 쪽은 MS949다.

## 구문 프로브

`probes/`는 구문 하나의 규칙을 담은 작은 COBOL 프로그램(`harness/probes/`)을 GnuCOBOL로 실행한 출력이다.
`scripts/probe.sh occurs`처럼 구문 이름으로 다시 만든다 (Docker 필요, `cobc -x -fsign=EBCDIC`).

| 파일 | 프로브 | 확인 테스트 | 규칙 표 |
|---|---|---|---|
| `PROBEGOTO.txt` | `harness/probes/PROBEGOTO.cbl` (GO TO 흐름 9가지) | `GoToTest` | — |
| `occurs/OCC01..OCC05.txt` | `harness/probes/occurs/` (1~3차원 표, 첨자·상대 첨자·참조 수정, VALUE·INITIALIZE, 88, 그룹 MOVE) | `OccursTest` | `docs/spec/occurs.md` |
