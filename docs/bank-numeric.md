# 은행 계산 규칙 검증판 (COMP-3 · EBCDIC · 반올림)

은행 배치를 Java로 옮길 때 가장 먼저 의심받는 세 가지(팩드 십진 COMP-3, 메인프레임 EBCDIC 데이터, 반올림·넘침 규칙)를
**원본 COBOL 실행 결과를 정답으로 고정하고 바이트 단위로 비교해 증명**하는 PC 검증판이다. 2026-12-12 작성.

## 1. 구성 결정

| 결정 | 내용 | 근거 |
|---|---|---|
| 기존 저장소 이어 쓰기 | `C:\workspace\cobol2java-poc`(Paritas)에 이어 붙였다. 새 폴더를 만들지 않았다 | 이미 원본 실행(GnuCOBOL Docker) → 규칙 기반 변환 → 바이트 비교 → 보고서 흐름과 JUnit 196개가 있다. 빠진 것은 ROUNDED MODE·ON SIZE ERROR(변환 거부), EBCDIC 데이터 파일 변환이었다. `C:\workspace\legacy-modernizer`는 git 저장소가 아닌 12/5 초기 시안이라 쓰지 않았다 |
| COBOL 실행 환경(오라클) | Docker 이미지 `c2j-gnucobol:3` (Debian bookworm `gnucobol3` 3.1.2, 이미지 495MB, 이미 있음) | 추가 다운로드 없음. `-fsign=EBCDIC`로 메인프레임 존드 부호를 흉내 낸다 |
| 변환 도구 | 저장소의 규칙 기반 변환기(`converter`) + 런타임(`runtime`) | 같은 소스 → 같은 Java(결정적). 미지원 구문은 코드를 내지 않고 실패한다 |
| 로컬 LLM | **쓰지 않음** | 동등성 증명에는 결정적 변환이 필요하다. LLM은 검토 보조(콘솔 AI 검토)에만 쓰고, 그 결과도 비교를 다시 통과해야 한다. RTX 3050 6GB로 7B급 코더 모델(수 GB 다운로드)은 돌릴 수 있지만 이번 범위에 필요 없어 받지 않았다 |
| 비교 하네스 | 기존 `scripts/verify.sh` + `c2j.harness.Compare`, EBCDIC 단계는 `scripts/bankint.sh` | 바이너리 고정 길이 입력(`<이름>.dat`)을 그대로 넘기도록 `verify.sh`를 보강했다 |

### 라이선스·관리 상태

| 구성요소 | 라이선스 | 관리 상태 | 고객사 배포물에 들어가나 |
|---|---|---|---|
| GnuCOBOL 3.1.2 (오라클) | 컴파일러 GPL-3.0+, 런타임 libcob LGPL-3.0+ | 최신 정식 3.2 (2023-07-28). 이후 정식 릴리스는 확인하지 못함 | 아니오 — 검증 환경(컨테이너)에서만 실행 |
| Debian bookworm 기본 이미지·faketime | DFSG(각 패키지 라이선스), faketime GPL-2.0 | Debian 12 보안 지원 중 | 아니오 |
| 변환기·런타임·하네스 (이 저장소) | 자체 코드, 외부 의존성 없음(JDK만) | — | 예 (런타임 `c2j.rt`) |
| JDK `IBM037`·`x-IBM933`·`x-windows-949` 코덱 (jdk.charsets) | JDK 라이선스(OpenJDK GPLv2+CPE) | — | 예. IBM037의 NL/LF 표(RT-46), IBM933의 기호 6자(RT-47)를 바로잡아 씀 |
| glibc iconv (IBM037·IBM933 기준표, 한국어 원장 생성) | LGPL-2.1+ | Debian 12 | 아니오 — 검증용 독립 오라클 |
| JUnit Platform Console 1.11.4 | EPL-2.0 | 활발 | 아니오 (테스트만) |

GPL 오라클을 고객 반입물에 넣지 않는 구조라 배포 라이선스 부담은 런타임 코드뿐이다. 폐쇄망 반입 시 오라클 이미지를 다시 빌드할 수 없는 문제는 `docs/architecture/closed-network-ax.md`에 이미 적혀 있다.

## 2. 흐름

```
EBCDIC 원장(IBM037 또는 IBM933 한국어, 68B 고정, COMP-3·존드 포함)
  │ c2j.conv.Main layout  ← 카피북 ACCTREC.cpy 에서 항목별 시작·길이·종류
  │ c2j.rt.tools.CodePage to-ascii  (문자=코드 페이지 표·IBM933은 SO/SI 제거 후 MS949, 존드=니블 계산, COMP-3=그대로)
  │   ↔ 독립 구현(Python 코덱·니블 계산, 한국어는 glibc iconv) 기대본과 바이트 비교, 다시 EBCDIC로 되돌려 원래 원장과 비교
  ▼
ASCII 원장 ── GnuCOBOL 3.1.2 실행 (정답) ─┐
          └─ 변환된 Java 실행 ─────────────┴─ SYSOUT · INTRSLT(COMP-3 결과) · rc 바이트 비교
                                              │ CodePage to-ebcdic → 원본 결과 EBCDIC 본과 비교, 다시 ASCII 로 왕복
                                              ▼
                                   out/verify/INTCALC/<데이터셋>/report.md
```

샘플 `samples/bankint/cbl/INTCALC.cbl`: 수신·여신 기간 이자 = 잔액 × 연이율 / 100 × 경과일수 / 365.
같은 값을 사사오입(`ROUNDED`)·은행가 반올림(`ROUNDED MODE NEAREST-EVEN`)·절사(`TRUNCATION`)로 저장하고,
소득세 14%·지방소득세 10%를 각각 10원 미만 절사, 정기예금 1억 이상 우대금리 0.1%p,
잔액 넘침(B)·이자 한도 넘침(S)·경과일수 0(Z)을 `ON SIZE ERROR`로 표시한다. 세율·절사 단위는 샘플용 가정이다(실제 상품 규정은 미확인).

## 3. 결과 (2026-12-12, Windows 11 + Docker Desktop, 이 PC)

| 데이터셋 | 레코드 | 원장 EBCDIC→ASCII | SYSOUT | INTRSLT | rc | 결과 EBCDIC·왕복 |
|---|---:|---|---|---|---|---|
| boundary (0.5원 경계·음수·0일·넘침·F 니블·IBM037 특수문자) | 16 | 독립 기대본과 일치 | 47줄 일치 | 16건 일치 | 4 일치 | 일치 |
| random (시드 20261212) | 60 | 일치 | 135줄 일치 | 60건 일치 | 0 일치 | 일치 |
| empty | 0 | 일치 | 14줄 일치 | 0건 일치 | 0 일치 | 일치 |
| korean (IBM933: 한글·영문 혼합 이름, 한자, `·`·`～`, 전각 공백) | 10 | glibc iconv 원장과 일치, 되돌리면 원래 원장 | 35줄 일치 | 10건 일치 | 4 일치 | 일치 |

구문 프로브 3개(`harness/probes/arith`)도 GnuCOBOL 출력과 바이트 일치: `RNDMODE`(10개 값 × 7개 모드 × 존드·COMP-3·BINARY·부호 없음),
`SIZEERR`(넘침·0 나누기·여러 받는 항목·ROUNDED로 넘침·범위 함정), `PACKED`(COMP-3 바이트를 16진수로).
CardDemo 회귀: `verify.sh CBTRN01C carddemo` SYSOUT 1,807줄·rc 일치. JUnit 218개 통과(기존 196 + 22). IBM933은 glibc iconv로 만든 기준표 8,479줄(한 바이트 254개, KS X 1001 두 바이트 8,225자)과 전수 비교해 같다.

대조 실험(변환본을 일부러 틀리게 해 비교가 잡아내는지): NEAREST-EVEN → 사사오입 변경, SIZE ERROR 판정 제거 — 둘 다 골든과 **불일치로 검출**(`BankIntGoldenTest`).

### 검증 중에 나온 것

- **SIZE ERROR 범위 함정.** 샘플 초안에서 `ON SIZE ERROR` 안의 `ADD 1 TO WS-CNT-B`에 `END-ADD`가 없어, 바깥 `END-ADD`를 안쪽 ADD가 가져가고 이후 문장(다음 READ 포함)이 모두 SIZE ERROR 구 안으로 들어가 원본이 무한 반복했다. GnuCOBOL은 표준대로 동작한 것이고 변환기도 같은 범위로 해석한다(`SIZEERR.cbl` X1~X5로 고정). 고객 소스 인벤토리에서 찾아볼 만한 패턴이다.
- **JDK IBM933 기호 6자.** JDK는 KS X 1001 가운뎃점(0x4143)을 U+30FB(가타카나 가운뎃점)로 읽는데, 이 글자는 MS949에 없다. 그대로 두면 `(주)한빛·상사` 같은 이름이 변환에 실패한다. 나머지 5자(붙임표·가로줄·물결 2개·원 안의 점)도 glibc와 다르다. 한글 2,350자와 한자는 모두 같다. 표준(glibc) 쪽으로 고쳐 쓴다.
- **IBM933 한글 범위.** IBM933으로 표현되는 한글은 11,172자 중 2,620자다. CP949 확장 한글(`똠` 등)이 든 고객명은 EBCDIC로 되돌릴 수 없어 보고된다. 전 글자가 필요하면 IBM1364가 후보다(JDK는 11,172자 모두 지원, 검증은 안 함).
- **JDK IBM037 표 오류.** JDK는 EBCDIC 0x15(NL)와 0x25(LF)를 둘 다 U+000A로 읽고, U+000A는 0x15로 쓴다. 그대로 쓰면 0x25가 왕복 뒤 0x15로 바뀐다. glibc iconv·Python cp037(IBM CDRA)은 0x15 → U+0085다. CodePage는 디코드 표를 바로잡고 역표로만 쓴다.
- **중간 결과 상위 자리 잘림.** boundary 10번(잔액 9,999,999,999,999.99 × 9.999999% × 999일)은 `WS-GROSS S9(11)V9(7)`을 넘어 SIZE ERROR 구 없이 말없이 잘린다(원본과 같은 값). 업무상 결함이지만 원본과 동등하게 재현하는 것이 전환의 기준이다 → 차이 보고서와 별도로 "원본 위험" 목록에 올릴 항목.
- 반올림 모드별 합계: 사사오입과 은행가 반올림이 다른 계좌 4건, 합계 차이는 0원(±0.01이 상쇄), 절사 합계는 0.02원 적다.

## 4. 실행 방법 (Git Bash, 이 폴더에서)

```bash
./scripts/build.sh
./scripts/test.sh                                  # JUnit 211개 (Docker 불필요)
python samples/bankint/tools/make_data.py          # 데이터셋 다시 만들 때만 (저장소에 들어 있음)
./scripts/bankint.sh boundary                      # Docker 필요: 전 과정 → out/verify/INTCALC/boundary/report.md
./scripts/bankint.sh random
./scripts/bankint.sh empty
./scripts/bankint.sh korean                        # IBM933 한국어 원장 (datasets/korean/codepage)
# 한국어 원장·IBM933 기준표를 다시 만들 때만 (glibc iconv 가 있는 컨테이너에서)
#   docker run --rm -v "$(cygpath -m $PWD):/proj" -w /proj c2j-gnucobol:3 python3 samples/bankint/tools/make_data.py korean
#   docker run --rm -v "$(cygpath -m $PWD):/proj" -w /proj c2j-gnucobol:3 python3 harness/codepage/make_ibm933_table.py > test-data/codepage/ibm933-glibc.tsv
./scripts/probe.sh arith                           # 프로브 정답을 다시 만들 때만 (원본 동작이 정답)

# 도구만 쓰기
java -cp build/converter c2j.conv.Main layout --src samples/bankint/cbl/INTCALC.cbl --copy samples/bankint/cpy --out out/layout
java -cp build/runtime c2j.rt.tools.CodePage to-ascii out/layout/ACCTMAST.layout.tsv <원장.ebc> <출력.dat> IBM037
java -cp build/runtime c2j.rt.tools.CodePage to-ascii out/layout/ACCTMAST.layout.tsv <원장.ebc> <출력.dat> IBM933 MS949
```

worktree에서 돌릴 때는 `vendor/carddemo`를 교차점(junction)이 아니라 실제 폴더로 둬야 한다. Docker 마운트가 교차점 밖 경로를 보지 못해 원본 컴파일이 "No such file"로 실패한다.

## 5. 미검증·범위 밖

- **IBM037·IBM933 밖 코드 페이지.** IBM1364(확장 한글 전체), IBM1047, 사용자 정의 영역(외자·한자 외자) 등. IBM1364는 같은 혼합 처리로 동작하겠지만 기준표 비교를 하지 않았다.
- **두 바이트 전용 항목(PIC G·PIC N, USAGE DISPLAY-1·NATIONAL).** 변환기가 이 항목을 쓰는 프로그램을 받지 않고, 레이아웃도 만들지 않는다.
- **실제 고객 원장의 SO/SI 관행.** 항목 끝에서 SI로 닫지 않고 다음 항목으로 넘기는 원장이나, SO/SI 대신 공백으로 자리를 맞추는 원장은 보고만 하고 처리 규칙은 정하지 않았다.
- **IBM933 결과의 업무 의미.** 원본 COBOL은 이름을 바이트로만 옮긴다. 이름 길이 검사·잘라 쓰기처럼 바이트 수에 기대는 로직이 있으면, MS949(SO/SI 없음)와 원래 메인프레임 바이트에서 결과가 달라질 수 있다.
- **실제 메인프레임(IBM Enterprise COBOL) 출력과의 비교.** 오라클은 GnuCOBOL이다. IBM 컴파일 옵션(ARITH·TRUNC·NUMPROC) 차이는 `docs/spec/compile-options.md` 범위만 확인됐다.
- **ROUNDED MODE PROHIBITED, DIVIDE ... REMAINDER, 문장 단위가 아닌 `DECIMAL-POINT IS COMMA`**: 변환하지 않음(코드를 내지 않고 실패).
- **잘못된 COMP-3 니블이 든 입력을 프로그램이 읽을 때의 동작**: CodePage가 변환 단계에서 거르고 보고한다. 프로그램 실행 동작은 RT-03처럼 미검증.
- **단락(paragraph) 단위 전환.** 전환 단위는 프로그램이다. 단락만 Java로 바꿔 원본 사이에 끼우는 방식은 다루지 않았다.
- 세율·절사 단위·우대금리 등 샘플 업무 규칙은 가정이다(동등성 검증 대상은 "원본과 같은가"이고 규칙의 업무 타당성은 아니다).
