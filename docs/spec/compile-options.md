# 컴파일 옵션 프로필

원본이 메인프레임에서 어떤 컴파일 옵션으로 만들어졌는지에 따라 같은 소스도 결과가 다르다 (IBM: "The same COBOL program can produce different results depending on the setting of this option" — ZWB 항목). 변환기와 런타임은 옵션 프로필을 받아 그 옵션으로 컴파일된 원본처럼 동작한다.

- 변환: `c2j convert ... --options TRUNC=BIN,DISPSIGN=COMPAT` 또는 `--options ibm` (프리셋)
- 검증: `OPTIONS=... scripts/verify.sh ...` → 변환은 같은 옵션으로, 원본(GnuCOBOL)은 아래 "오라클 플래그"로 컴파일해 비교
- 생성된 Java는 옵션을 생성자에서 런타임에 알린다(`CobOptions.use`). 옵션은 컴파일 단위 성질이라 변환 시점에 고정된다.

## 옵션과 검증 근거

| 옵션 | 값 (기본 굵게) | 바뀌는 동작 | 오라클 (GnuCOBOL 3.1.2) | 검증 근거 |
|---|---|---|---|---|
| TRUNC | **STD** / BIN / OPT | BINARY 저장·산술 결과를 PIC 자릿수로 자를지(STD), 2·4·8바이트 경계로만 자를지(BIN). BIN이면 DISPLAY도 바이트 용량의 자릿수(2바이트 5자리, 4바이트 10자리)까지 보인다 | STD: 기본 / BIN: `-fnotrunc` | 실행 비교(프로브). OPT는 "데이터가 PIC에 맞는다고 가정"하는 최적화라 맞는 데이터에서는 STD와 같다 → STD로 처리하고 변환 경고 |
| BINSIZE | **2-4-8** / 1-2-4-8 | BINARY 크기. IBM은 1~4자리 2바이트, 5~9자리 4바이트, 10~18자리 8바이트. GnuCOBOL 기본은 1~2자리를 1바이트로 잡는다 | `-fbinary-size=` 같은 값 | 실행 비교(프로브) |
| DISPSIGN | **GNU** / COMPAT / SEP | 숫자 DISPLAY 형식. GNU는 GnuCOBOL pretty-display(`-012.34`, 지금까지의 동작). COMPAT·SEP는 IBM 형식: 소수점 없이 PIC 자릿수만, COMPAT는 음수를 마지막 자리 오버펀치(`11J`)로, SEP는 앞에 부호(`+111`, `-111`) | 없음 (GnuCOBOL에 IBM 표시 형식이 없다. `-fno-pretty-display`는 `01234-`로 IBM과 다르다) | IBM 문서 표(DISPSIGN)로 단위 테스트. 소수점을 찍지 않는 것은 문서 표에 V 예시가 없어 **가정** |
| ZWB | **YES** / NO | 부호 있는 존드 숫자를 영숫자와 비교할 때 부호를 떼고(YES) 비교할지, 바이트 그대로(NO) 비교할지 | YES: 기본(GnuCOBOL도 부호를 뗀다) / NO: 없음 | YES 실행 비교(프로브), NO는 IBM 문서 기준 단위 테스트 |
| NUMPROC | **NOPFD** / PFD | NOPFD는 부호를 고쳐 읽는다(RT-02의 부호 정규화). PFD는 고치지 않는다 | 없음 | IBM 문서 기준 단위 테스트 |
| ARITH | **COMPAT** / EXTEND | 숫자 PIC·리터럴 최대 자릿수 18 / 31. 넘으면 변환 거부(원본 컴파일 오류와 같음) | 없음 | IBM 문서 기준 변환기 테스트. 중간 결과 정밀도 규칙은 흉내 내지 않는다(런타임은 정확 계산, RT-11) |
| INIT | **PICTURE** / LOW | VALUE 없는 WORKING-STORAGE: 숫자는 0·영숫자는 공백(PICTURE), 모두 X'00'(LOW) | LOW: `-fdefaultbyte=0` | 실행 비교(프로브). IBM의 기본값은 확인하지 못했다(WSCLEAR 문서 미확인) |
| SSRANGE | **YES** / NO | 표 첨자 검사. YES는 첨자마다 1 ≤ 첨자 ≤ 횟수를 검사해 멈춘다(IBM SSRANGE보다 엄격, docs/spec/occurs.md 의도한 차이 2). NO는 원본(IBM NOSSRANGE·GnuCOBOL 기본)처럼 검사하지 않고 주소대로 읽고 쓰며, 원소가 01 영역 밖으로 나갈 때만 멈춘다 | 플래그 없음 (GnuCOBOL 기본이 검사하지 않음) | 실행 비교(TFBATCH: DGFiP EFITA3B8이 6칸 표의 7번째를 읽음 → NO로 일치), 단위 테스트 `LegacyConstructsTest`. 두 프리셋 모두 YES(안전 쪽 기본) |
| COLLATE | **ASCII** / EBCDIC | 영숫자 비교와 KSDS 키 순서를 EBCDIC(cp037) 바이트 순서로. 소스의 `PROGRAM COLLATING SEQUENCE IS <EBCDIC 알파벳>`도 같은 효과 | 소스 절 `PROGRAM COLLATING SEQUENCE` (프로브 소스에 포함) | 비교는 실행 비교(프로브). KSDS 키 순서는 GnuCOBOL이 따르지 않아 단위 테스트만 |

## 프리셋

| 이름 | 내용 | 용도 |
|---|---|---|
| `gnucobol` (기본) | TRUNC=STD, BINSIZE=1-2-4-8, DISPSIGN=GNU, ZWB=YES, NUMPROC=NOPFD, ARITH=COMPAT, INIT=PICTURE, COLLATE=ASCII, SSRANGE=YES | GnuCOBOL 기본 컴파일과 바이트 단위로 같게 (지금까지의 검증 기준) |
| `ibm` | TRUNC=STD, BINSIZE=2-4-8, DISPSIGN=COMPAT, ZWB=YES, NUMPROC=NOPFD, ARITH=COMPAT, INIT=PICTURE, COLLATE=EBCDIC, SSRANGE=YES | IBM Enterprise COBOL 기본 옵션에 가깝게. DISPSIGN·COLLATE(KSDS)는 GnuCOBOL로 비교할 수 없다 |

`gnucobol`의 BINSIZE를 1-2-4-8로 바꾼 것은 결함 수정이다. 이전 런타임은 2-4-8로 잡아 1~2자리 BINARY가 있으면 GnuCOBOL 기준과 레이아웃이 달라졌다(CardDemo 배치에는 없음 — RT-04가 "미검증"으로 적어 둔 부분).

## 인수 기준

| ID | 조건 → 행동 → 결과 | 확인 |
|---|---|---|
| CO-01 | 옵션 없이 변환 → 기존 9본 동등성·JUnit 결과 그대로 | 전체 회귀 |
| CO-02 | 오라클이 있는 옵션 값마다 프로브를 GnuCOBOL(해당 플래그)과 변환 Java(해당 옵션)로 실행 → 바이트 일치 | `OptionsProbeTest` |
| CO-03 | 오라클이 없는 옵션 값 → IBM 문서 예시와 단위 테스트 일치, 문서에 "실행 비교 아님" 표시 | `CompileOptionsTest`, 이 문서 |
| CO-04 | 잘못된 옵션 이름·값 → 변환 거부와 오류 메시지 | 단위 테스트 |
| CO-05 | `OPTIONS=... scripts/verify.sh` → 변환·오라클이 같은 옵션으로 실행, 결과 폴더에 옵션 기록 | CardDemo 배치를 TRUNC=BIN·BINSIZE=2-4-8·INIT=LOW로 재검증 |

### CO-05 실행 결과 (2026-12-06, 결과 폴더 `out/verify/<프로그램>/opt-*`)

| 프로그램 | `BINSIZE=2-4-8,TRUNC=BIN,INIT=LOW` | `BINSIZE=2-4-8,INIT=LOW` |
|---|---|---|
| CBACT02C·CBACT03C·CBACT04C·CBCUS01C·CBTRN01C·CBTRN02C·CBSTM03B·SIGNBAT(+AUTHSVC) | 모든 산출물 일치 | — |
| CBACT01C | 출력 파일 4개·rc 일치, SYSOUT 의도한 차이(ID-01, 250줄) | 모두 일치 |
| CBTRN03C | 보고서 파일·rc 일치, SYSOUT 의도한 차이(ID-01, 2줄) | 모두 일치 |
| TFBATCH(+DGFiP 서브프로그램 5개) | — | `SSRANGE=NO`로 모두 일치 (기본 YES는 원본 결함에서 멈춤, 의도한 차이) |

TRUNC=BIN 불일치는 모두 **부호 있는 소수 DISPLAY·PACKED 항목의 DISPLAY 형식**이다. GnuCOBOL은 `-fnotrunc`로 컴파일하면 `ACCT-CURR-BAL`(S9(10)V99)을 `000000019400+`처럼 소수점 없이 뒤 부호로 보이고, 기본 컴파일은 `+0000000194.00`이다. BINARY와 상관없는 항목의 DISPLAY 형식이 바뀌는 GnuCOBOL 고유 동작이고, IBM TRUNC(BIN)은 BINARY 항목의 자르기만 바꾼다. 그래서 런타임은 TRUNC=BIN에서도 기본 DISPLAY 형식을 쓰고 이 차이는 **의도한 차이**로 둔다. 파일 출력·반환 코드는 모두 같고, TRUNC=BIN을 뺀 조합은 두 프로그램 모두 일치한다.

### 의도한 차이 판정 (규칙 ID-01, 2026-12-20)

비교기(`c2j.harness.Compare`)는 바이트 비교 결과(`allSame`·`same`)를 그대로 남기고, 판정(`verdict`)을 따로 낸다: `SAME`(모두 같음) · `INTENDED`(다른 곳이 모두 문서화된 규칙으로 설명됨) · `DIFF`. `verify.sh` 종료 코드는 0 · 4 · 3이다. 규칙은 `harness/src/main/java/c2j/harness/IntendedDiff.java`에 있다.

- **적용 조건**: 실행 폴더의 `options.txt`에 `TRUNC=BIN`이 있고, 산출물이 화면 출력(`SYSOUT.txt`)일 때만. 출력 파일과 종료 코드(`rc.txt`)는 어떤 경우에도 바이트가 같아야 한다.
- **판정 방법**: 줄 수가 같고, 다른 줄마다 변환본 줄의 숫자 표시를 "같은 숫자열·같은 부호, 소수점 없음, 부호는 뒤(존 십진수) 또는 앞(COMP-3·SIGN LEADING SEPARATE)"으로 바꿨을 때 원본 줄과 바이트까지 같아야 한다. 숫자 밖의 글자, 숫자열, 부호가 하나라도 다르면 그 실행은 `DIFF`다.
- **근거**: GnuCOBOL 3.1.2 프로브(같은 프로그램을 기본과 `-fnotrunc`로 컴파일)에서 `+012.34`→`01234+`, `-012.34`→`01234-`, `012.34`→`01234`, `+00123`→`00123+`, COMP-3 `-00045.60`→`-0004560`, SIGN LEADING SEPARATE `-001.50`→`-00150`, `-.25`→`25-`. BINARY는 TRUNC=BIN에서 바이트 용량 자릿수(`-0077`→`-00077`)로 바뀌는데 변환본도 같은 자릿수를 내므로 이 규칙 대상이 아니다(자릿수가 다르면 설명하지 않는다). 단위 테스트 `IntendedDiffTest`.
- **콘솔**: 실행 목록·상세에 「의도한 차이」로 따로 보이고, 인벤토리 상태와 승인 조건은 통과로 센다(승인 조건에 "의도한 차이 N건 (규칙 ID-01)"을 함께 적는다). Java 지도도 「원본 대조됨」으로 세고 실행 문구에 의도한 차이를 덧붙인다.
- **실행 결과**: CBACT01C(250줄)·CBTRN03C(2줄)의 `opt-bin-low`가 모두 `INTENDED`(종료 코드 4)다.

## 출처 (확인일 2026-12-06)

- IBM Enterprise COBOL for z/OS 6.4: [DISPSIGN](https://www.ibm.com/docs/en/cobol-zos/6.4.0?topic=options-dispsign), [ZWB](https://www.ibm.com/docs/en/cobol-zos/6.4.0?topic=options-zwb), [Programming Guide (TRUNC·NUMPROC·ARITH)](https://publibfp.dhe.ibm.com/epubs/pdf/igy6pg40.pdf), [Customization Guide](https://publibfp.dhe.ibm.com/epubs/pdf/igy6cg40.pdf)
- GnuCOBOL 3.1.2: `cobc --help`, `/etc/gnucobol/default.conf`·`ibm-strict.conf` (Docker 이미지 `c2j-gnucobol:3`). `-std=ibm`은 binary-truncate를 끄므로 IBM 기본(TRUNC(STD))과 다르다.
