# WRITE … BEFORE/AFTER ADVANCING

인쇄 파일에 쓰는 `WRITE 레코드 [FROM 항목] {BEFORE|AFTER} [ADVANCING] {n [LINE|LINES] | PAGE | 니모닉}`을 변환한다.
변환본은 **검증 기준인 GnuCOBOL 3.1.2(`-fsign=EBCDIC -fassign-clause=external`)가 쓰는 바이트를 그대로** 쓴다.
z/OS 의 인쇄 데이터셋(RECFM=FBA, ASA 제어 문자)과는 바이트가 다르다. 아래 3절이 차이와 운영 비교 때 볼 점이다.

## 1. 변환본이 쓰는 바이트 (GnuCOBOL 3.1.2 실측)

`c2j-gnucobol:3` 에서 작은 프로그램으로 확인했다 (`tests/src/test/java/c2j/conv/WriteAdvancingTest.java` 의 기댓값).

| 구문 | 쓰는 바이트 | 위치 |
|---|---|---|
| `AFTER n LINES` (n ≥ 1) | LF(0A) n개 | 레코드 앞 |
| `BEFORE n LINES` (n ≥ 1) | LF n개 | 레코드 뒤 |
| `AFTER/BEFORE 0 LINES`, `ZERO` | CR(0D) 하나 (겹쳐 찍기) | 앞/뒤 |
| `AFTER/BEFORE PAGE`, `C01` 니모닉 | FF(0C) 하나 | 앞/뒤 |
| ADVANCING 없는 WRITE | 순차 파일: 레코드만 / 줄 순차 파일: 레코드 + LF | — |

- 레코드는 ORGANIZATION SEQUENTIAL 이면 고정 길이 그대로, LINE SEQUENTIAL 이면 뒤 공백을 지운 뒤 쓴다.
- AFTER 로 쓴 줄은 끝이 열려 있다. 그 뒤 BEFORE 로 쓰거나 (줄 순차 파일에서) ADVANCING 없는 WRITE 를 하기 전에
  CLOSE 하면 CLOSE 가 LF 하나를 더 쓴다. OPEN 은 이 상태를 지운다. NIST 인쇄 파일은 모두 AFTER 로 쓰므로 파일 끝에 LF 가 하나 붙는다.
- 줄 수는 cobc 처럼 정수 하나로 더해 해석한다: `AFTER` 는 `0x110000 + n`, `BEFORE` 는 `0x210000 + n`
  (`cob_write` 옵션, libcob `COB_WRITE_*`). 그래서 음수 n 은 LINES 비트가 꺼져 아무것도 쓰지 않고(AFTER/BEFORE 효과만 남음),
  65535 를 넘는 n 은 다른 비트로 넘어간다. 런타임 `SequentialFile.write(int)` 가 같은 덧셈과 비트 판정을 한다.

거부하는 것 (조용히 바꾸지 않고 진단을 낸다):

- `FD … LINAGE`, `AT END-OF-PAGE`/`EOP`: GnuCOBOL 이 쪽 길이·LINAGE-COUNTER 로 다르게 쓴다. 아직 변환하지 않는다.
- `C02`~`C12`, `CSP` 니모닉: GnuCOBOL 3.1.2 는 모두 FF 를 쓴다(CSP 는 BEFORE PAGE 로 처리). z/OS 의 "채널 n 으로 건너뛰기", "줄 바꿈 없음"과
  뜻이 달라 GnuCOBOL 과 같게 만들면 오히려 운영과 어긋나므로 거부한다.
- 인덱스·상대 파일, RECORD VARYING 파일, REWRITE 의 ADVANCING.

## 2. 왜 GnuCOBOL 방식인가

동등성 증거는 원본(GnuCOBOL)과 변환본을 같은 입력으로 실행해 바이트로 비교하는 것이다. 인쇄 파일도 그 비교 대상이므로
기준과 같은 바이트를 써야 "같음"을 말할 수 있다. 줄 바꿈 문자로 쓴 결과는 일반 텍스트 도구로 바로 읽을 수 있다는 장점도 있다.

## 3. z/OS ASA 제어 문자(RECFM=FBA)와 다른 점

Enterprise COBOL 은 ADVANCING 을 쓰는 파일에 **레코드마다 앞에 제어 문자 1바이트**를 둔다 (IBM Enterprise COBOL 6.4 WRITE 문, Customization Guide 의 ADV 옵션).

| | z/OS (Enterprise COBOL) | 변환본 (= GnuCOBOL 3.1.2) |
|---|---|---|
| 줄 이동 표시 | 레코드 첫 바이트의 제어 문자 | 레코드 사이의 LF·CR·FF 바이트 |
| 레코드 길이 | ADV(기본): 정의보다 1바이트 김 / NOADV: 정의 첫 바이트를 제어 문자로 씀 | 정의 길이 그대로 (줄 순차는 뒤 공백 제거) |
| AFTER 만 쓰는 파일 | ASA 문자, RECFM=FBA | 레코드 앞 LF n개 / FF |
| BEFORE 를 쓰는 파일 | 기계 제어 문자(machine control), RECFM=FBM | 레코드 뒤 LF n개 / FF |
| 0 줄 (겹쳐 찍기) | ASA `+` | CR |
| PAGE / C01 | ASA `1` (채널 1) | FF |
| 문자 인코딩 | EBCDIC | 실행 환경 문자 (검증은 ASCII) |

ASA 문자는 "찍기 전에 이동"이다: 공백 = 1줄, `0` = 2줄, `-` = 3줄, `+` = 이동 없음, `1` = 새 쪽.
그래서 같은 보고서라도 z/OS 데이터셋과 변환본 파일은 바이트로 같을 수 없다. 운영(z/OS) 결과와 3자 비교(verification-depth.md 7절)를 할 때는:

1. 인쇄 데이터셋은 바이트 비교 대상에서 빼거나, ASA 제어 문자를 줄 바꿈으로 풀어 같은 형식으로 맞춘 뒤 비교한다.
   (변환기·하네스에는 아직 이 풀기 기능이 없다. 후속 과제.)
2. ADV/NOADV 컴파일 옵션을 확인한다. NOADV 면 원본 레코드 정의의 첫 바이트가 제어 문자 자리라서 내용 비교 위치가 1바이트 어긋난다.
3. BEFORE ADVANCING 을 쓰는 프로그램은 FBM(기계 제어 문자)이라 ASA 표와 다르다. 3줄을 넘는 이동이 어떤 레코드로 나뉘는지도
   운영 샘플로 확인해야 한다 (이 문서 작성 시점에 실측하지 못함).

변환본을 운영에서 z/OS 인쇄 데이터셋 형식으로 내야 한다면 런타임에 "ASA 출력" 방식을 따로 두어야 한다.
그때는 GnuCOBOL 과 바이트가 달라지므로 동등성 비교도 ASA 를 풀어서 하는 쪽으로 바꿔야 한다.
