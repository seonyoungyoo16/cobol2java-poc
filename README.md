# cobol2java-poc

<img src="console/web/favicon.svg" width="20" height="20" alt=""> **Paritas** — 변환 콘솔의 서비스명. 이름과 시장 조사 근거는 [docs/market-research.md](docs/market-research.md).

배치 COBOL을 **규칙 기반 변환기**로 Java로 바꾸고, 원본과 변환본을 같은 입력으로 실행해 **출력이 바이트 단위로 같은지 자동으로 증명**하는 PoC.
범위와 인수 기준은 [docs/poc-scope.md](docs/poc-scope.md)에 있다.

```
COBOL 소스 + COPYBOOK
   │  converter (Lexer → Parser/AST → JavaGenerator)      ─ 미지원 구문이 있으면 코드를 내지 않고 목록으로 실패
   ▼
생성 Java (원본 줄 번호 주석) + runtime (COBOL 데이터 의미·파일 I/O)
   │
   ├─ 같은 입력 ─▶ GnuCOBOL로 원본 실행 (Docker)   ─┐
   └─ 같은 입력 ─▶ 변환된 Java 실행                 ─┴▶ harness Compare: SYSOUT·출력 파일·갱신 파일 바이트 비교
```

## 현재 결과 (2026-12-06, Windows 11 로컬 + Docker Desktop)

| 항목 | 결과 |
|---|---|
| 대상 | AWS CardDemo `CBACT04C` 월 이자 계산 배치 (코드 552줄, 문장 294개, 인덱스 파일 4개 + 순차 출력 1개) |
| 변환 | 미지원 구문 0, 생성 Java 컴파일 성공 |
| 동등성 — CardDemo 원본 데이터 | SYSOUT(152줄)·TRANSACT(50건)·ACCTFILE(50건)·종료코드 **모두 바이트 일치** |
| 동등성 — 경계 데이터 | SYSOUT(183줄)·TRANSACT(76건, 음수 7건)·ACCTFILE(갱신 36건)·종료코드 **모두 바이트 일치**, DEFAULT 금리 재조회 39회 |
| 읽기 전용 배치 4개 | `scripts/verify.sh`로 원본·변환본 실행 비교, SYSOUT·종료코드 **모두 바이트 일치** (아래 표) |
| 서브프로그램 CBSTM03B | GO TO·마침표로 닫는 EVALUATE·프로그램 간 CALL 지원 후 변환 가능. CBSTM03A처럼 `CALL 'CBSTM03B'`를 부르는 드라이버(`harness/drivers/DRV03B.cbl`)를 원본·변환본 양쪽에서 실행해 SYSOUT 520줄·rc **바이트 일치** (파일 4개 OPEN·CLOSE, 교차참조 50건 순차 읽기, 고객·계좌 키 읽기 100건, 없는 키 23, 파일 끝 10, 거래 300건 순차 읽기, 모르는 DD·동작) |
| 표(OCCURS)·CBACT01C | IBM 레퍼런스 규칙 12개를 표로 정리(`docs/spec/occurs.md`)하고 규칙별 GnuCOBOL 프로브 5개와 **바이트 일치**. CBACT01C(표·가변 길이 레코드·`CALL 'COBDATFT'`)를 원본과 실행 비교해 SYSOUT 752줄·rc·OUTFILE 50건·ARRYFILE 50건·VBRCFILE 36건 **모두 바이트 일치** |
| 대조 실험 | CBACT04C 이자 계산을 반올림으로 바꾼 변환본, CBTRN01C 조회 실패 상태(`MOVE 4`)를 지운 변환본 모두 골든과 **불일치로 검출됨** |
| 테스트 | JUnit 218개 통과 (COPY REPLACING·EXTERNAL·CALL ON EXCEPTION·SSRANGE·컴파일 옵션·로그인 서비스 포함, 배치 보강 프로브 5개(RT-32~37)·인벤토리 막힘 유형·런타임 규칙·숫자가 아닌 바이트 처리·파서·생성기·같은 소스→같은 Java·5개 프로그램 골든 통합 12건·대조 실험 2개·GO TO 프로브·OCCURS 프로브 5개·가변 길이 레코드·프로그램 간 CALL·콘솔 서버 API·AI 검토 연동·AI 검토 요청에 붙는 런타임 규칙·검증 기록·AI 게이트웨이), 화면 e2e 21개 |
| 전환 콘솔 (Paritas) | 인벤토리·코드 비교·동등성 검증 + 로그인·이관 승인(요청→검토→승인)·증적 보고서·감사 기록·AI 전송 정책 (`scripts/console.sh --seed-accounts` → http://127.0.0.1:8790, 통제 설계와 검증은 `docs/bank-governance.md`) |
| 의존성 지도 | JCL·PROC·COBOL을 정적으로 읽어 Job → Step → 프로그램 → 카피북·데이터셋·DB2 테이블과 CALL(정적·동적 후보)·CICS LINK/XCTL을 잇고, 전환 웨이브(Leaf 우선)·카피북 영향·확인 필요 목록을 낸다. 콘솔 "의존성 지도" 화면과 Neo4j 내보내기(Cypher·LOAD CSV). CardDemo 전체: 노드 342·관계 762, Neo4j 5.26에 두 방식 모두 적재 확인 (`docs/spec/dependency-graph.md`) |
| 한글 업무 설명 | 프로그램·Job별 업무 기능과 설명(`console/catalog.ko.tsv`)을 인벤토리·코드 비교·지도에 표시 |
| 컴파일 옵션 프로필 | TRUNC·BINSIZE·DISPSIGN·ZWB·NUMPROC·ARITH·INIT·COLLATE·SSRANGE와 프리셋 `gnucobol`·`ibm` (`docs/spec/compile-options.md`). 오라클이 있는 값은 프로브로 GnuCOBOL과 바이트 비교, CardDemo 배치를 옵션 조합으로 다시 실행 비교 |
| 로그인 서비스 (`samples/signon`) | 인증 서비스 AUTHSVC(COBOL, 잠금·비밀번호 만료·변경)와 배치 드라이버 SIGNBAT. 변환된 AUTHSVC를 부르는 웹 포털(`scripts/signon.sh`), SIGNBAT은 데이터셋 3개(basic·empty·lockout)와 옵션 조합으로 원본과 **바이트 일치** |
| 공개 운영 코드 (`samples/taxe`) | 프랑스 재무부(DGFiP) 토지세 계산 COBOL([etalab/taxe-fonciere](https://github.com/etalab/taxe-fonciere), 포크를 `vendor/taxe-fonciere`에 받음, 이 저장소에는 넣지 않음). 6본 중 5본 변환 가능(COPY REPLACING·EXTERNAL·CALL ON EXCEPTION·다중 주제 EVALUATE 보강). 드라이버 TFBATCH → CTXTA3B/N → EFITA3B8/N8 → EFITAUX2 사슬에 요청 65건(정상 49, 오류 코드 경로 16)을 넣어 SYSOUT·응답 파일·rc **바이트 일치**. 원본 결함 1건 발견(아래) |
| 은행 계산 규칙 (`samples/bankint`) | 수신·여신 이자 배치 INTCALC: **EBCDIC(IBM037·한국어 IBM933) 원장** → 카피북 배치로 ASCII 변환(Python 독립 구현과 바이트 일치) → 원본·변환본 실행 비교 → 결과를 EBCDIC로 되돌려 비교·왕복. COMP-3 입출력, 사사오입·은행가 반올림(`ROUNDED MODE NEAREST-EVEN`)·절사, `ON SIZE ERROR`(잔액·한도 넘침, 0일 나누기). 데이터셋 boundary 16건·random 60건·empty·korean 10건(한글 이름, glibc iconv 기준표 8,479줄과 전수 비교) 모두 SYSOUT·결과 파일·rc·EBCDIC **바이트 일치**, 반올림·SIZE ERROR 대조 실험 검출. 프로브 `RNDMODE`·`SIZEERR`·`PACKED` 일치. 구성 결정·라이선스·미검증: [docs/bank-numeric.md](docs/bank-numeric.md) |
| 전환된 Java 지도 | 변환본 12개(카드 배치 9·이자 1·인증 2)와 포털 서버·화면, c2j 런타임을 [Floorplan](https://github.com/haydenschmitty/floorplan)(MIT) 대화형 지도로. 이름·설명은 LLM 없이 변환기 사실(원본 위치·문단→메서드·데이터셋 OPEN 모드·CALL·동등성 기록)과 이름표로 만든다. 데이터셋 25개, 흐름 3개, node 테스트 7개. 콘솔 "Java 지도" 메뉴에서 판정별로 거르고 프로그램을 누르면 지도에서 보여 주며, 전환 개발자는 지도를 다시 만든다 (`scripts/java-map.sh --serve` → http://127.0.0.1:8796, [docs/java-map.md](docs/java-map.md)) |
| 인벤토리 | CardDemo 배치 12개 파싱 실패 0, 차단 구문 없는 프로그램 9개 → **9개 모두 실행 동등성 확인**. 나머지 3개는 막힘 유형으로 분류: CBSTM03A 플랫폼 종속, CBEXPORT·CBIMPORT 원본 결함 (근거: `docs/product/evidence/batch-classified.txt`, 실측: `docs/product/measurements.md`) |

### 읽기 전용 배치 4개 (2026-12-05)

| 프로그램 | 내용 | 데이터셋 | 비교 결과 |
|---|---|---|---|
| CBACT02C | 카드 파일(KSDS) 순차 출력 | CardDemo 원본 | SYSOUT 52줄·rc 일치 |
| CBACT03C | 카드 교차참조(KSDS) 순차 출력 | CardDemo 원본 / 경계(`edge-trn`) | SYSOUT 102줄 / 108줄·rc 일치 |
| CBCUS01C | 고객 파일(KSDS) 순차 출력 | CardDemo 원본 | SYSOUT 102줄·rc 일치 |
| CBTRN01C | 일일 거래(순차 350B) 읽고 교차참조·계좌 키 조회 (파일 6개) | CardDemo 원본 | SYSOUT 1,807줄·rc 일치 (조회 실패 0건) |
| CBTRN01C | 〃 | 경계(`edge-trn`) | SYSOUT 1,703줄·rc 일치 — 카드 조회 실패 44건, 계좌 조회 실패 28건 포함 |
| CBTRN01C | 〃 | 거래 0건(`trn-empty`) | SYSOUT 4줄·rc 일치 — EOF 직후 공백 레코드로 한 번 조회하는 원본 동작까지 같음 |
| CBTRN01C | 〃 | 거래 1건(`trn-one`) | SYSOUT 13줄·rc 일치 — 마지막 레코드를 EOF 뒤 한 번 더 조회 |
| CBTRN01C | 〃 | 바이트 보존(`trn-bytes`) | SYSOUT 46줄·rc 일치 — UTF-8·EUC-KR 한글, 음수 금액(-123.45, -0.00), 제어 바이트(0x00 포함), 숫자가 아닌·공백 계좌번호 |
| CBTRN01C | 〃 | 고객 파일 없음(`MISSING=CUSTFILE`) | SYSOUT 4줄·rc 16 일치 — 상태 35, ABEND 경로 |

CardDemo 원본 데이터는 모든 키 조회가 성공해 실패 경로를 지나지 않는다. 그래서 `harness/make_trn_edge.py`로 없는 카드·공백 카드·계좌 없는 교차참조·삭제된 계좌를 넣은 경계 데이터를 따로 만들었다.
`trn-*` 데이터셋은 AI 검토(Claude)가 짚은 빈틈을 확인하려고 `harness/make_trn_cases.py`로 만들었다. `trn-bytes`에서 실제 불일치가 하나 나왔다:
숫자가 아닌 바이트가 든 `PIC 9(11)`(`0000ABC1234`)을 GnuCOBOL은 바이트 그대로 옮기고 출력하는데(단, 출력 때 `B`는 공백) 런타임은 숫자로 정규화했다.
`harness/probes/PROBENUMB.cbl`로 0~255 모든 바이트의 MOVE·DISPLAY 동작을 실측해 런타임(`ZonedField`, `Cob.move`)에 반영했고, 이후 12개 실행 비교를 모두 다시 돌려 일치를 확인했다.
범용 하네스로 CBACT04C도 다시 돌려 CardDemo·경계 데이터 모두 SYSOUT·TRANSACT·ACCTFILE·rc 일치를 확인했다.

## 실행 방법 (Git Bash)

필요: Java 21, Docker Desktop, Python 3. Maven/Gradle은 쓰지 않는다.
스크립트는 bash용이다. **이 폴더(`C:\workspace\cobol2java-poc`)에서** Git Bash로 실행한다. PowerShell에서는 `& "C:\Program Files\Git\bin\bash.exe" ./scripts/test.sh`처럼 Git Bash를 불러 실행한다.

```bash
# 1) 빌드
./scripts/build.sh

# 2) 단위·통합 테스트 (Docker 불필요, 골든 파일과 비교)
./scripts/test.sh

# 2-0) 화면 동작 테스트 (Playwright + Chromium 필요, 서버를 18795 포트로 따로 띄움)
#   PW_PATH=<playwright-core 폴더> CHROME=<chromium 실행 파일> ./scripts/e2e.sh
# 2-1) 전환 콘솔 (화면): http://127.0.0.1:8790/
#   --seed-accounts: 처음 실행 때 역할별 계정 6개 생성 (dy.kim 개발자, jh.park 검토자, yj.choi 승인자, mh.jung 보안관리자 등)
./scripts/console.sh --seed-accounts
# 2-2) 같은 PC의 AI 게이트웨이: http://127.0.0.1:8791/anthropic (아래 'AI 검토' 참고)
./scripts/ai-gateway.sh

# 3) 원본 COBOL과 실제 실행 비교 (Docker 필요, 처음 한 번 이미지 빌드)
docker build -t c2j-gnucobol:3 docker
./scripts/equivalence.sh carddemo vendor/carddemo/app/data/ASCII
python harness/make_edge_dataset.py vendor/carddemo/app/data/ASCII test-data/edge
./scripts/equivalence.sh edge test-data/edge
#   → out/verify/CBACT04C/<이름>/report.md  (equivalence.sh는 verify.sh CBACT04C의 줄임)

# 3-1) 범용 검증: 프로그램 이름만 바꿔 실행 (파일 구성은 소스의 SELECT/FD/OPEN에서 자동으로 읽음)
./scripts/verify.sh CBTRN01C carddemo vendor/carddemo/app/data/ASCII
python harness/make_trn_edge.py vendor/carddemo/app/data/ASCII test-data/edge-trn
./scripts/verify.sh CBTRN01C edge test-data/edge-trn

# 3-2) 서브프로그램 검증: 드라이버 COBOL이 CALL로 부르는 프로그램 (드라이버도 같은 변환기로 변환해 실행)
./scripts/verify-call.sh harness/drivers/DRV03B.cbl CBSTM03B carddemo
#   → out/verify/<프로그램>/<이름>/report.md  (입력 폴더에 없는 파일은 CardDemo 원본 데이터 사용)

# 3-3) 컴파일 옵션: 변환은 --options, 원본은 같은 뜻의 GnuCOBOL 플래그로 컴파일 (결과 폴더에 options.txt)
OPTIONS="BINSIZE=2-4-8,INIT=LOW" ./scripts/verify.sh CBTRN03C opt-low vendor/carddemo/app/data/ASCII

# 3-4) 로그인 서비스 샘플: 배치 비교와 웹 포털 (포털 http://127.0.0.1:8793/, --seed: 초기 사용자로 out/signon 새로 만듦)
APP=samples/signon SUBS=AUTHSVC ./scripts/verify.sh SIGNBAT basic samples/signon/datasets/basic
./scripts/signon.sh --seed

# 3-5) 공개 운영 코드(DGFiP 토지세): 포크를 받은 뒤 드라이버 TFBATCH와 서브프로그램 5개를 함께 비교
git clone https://github.com/etalab/taxe-fonciere vendor/taxe-fonciere
python samples/taxe/tools/make_data.py   # vendor/taxe-fonciere/src 카피북 배치로 samples/taxe/data/ASCII 생성
APP=samples/taxe SUBSRC=vendor/taxe-fonciere/src SUBS="CTXTA3B CTXTA3N EFITA3B8 EFITA3N8 EFITAUX2" \
  OPTIONS="SSRANGE=NO" ./scripts/verify.sh TFBATCH basic samples/taxe/data/ASCII

# 3-6) 분기 경계 입력: 원본 조건의 비교 상수·88 값·없는 키로 레코드를 만들어 붙이고 검증 (docs/spec/verification-depth.md)
./scripts/boundary.sh CBTRN02C            # → out/verify/CBTRN02C/boundary/ (boundary.json, coverage.json)

# 3-7) 운영(z/OS) 3자 비교: 수집 JCL 만들기 → 운영에서 실행 전·뒤 스냅샷 → 들여와 운영·원본·변환본 비교
java -cp build/converter c2j.conv.Main capture-jcl --src vendor/carddemo/app/cbl/CBTRN02C.cbl \
  --copy vendor/carddemo/app/cpy --jcl vendor/carddemo/app/jcl/POSTTRAN.jcl --out cap
FIXED_TIME="<운영 실행 시각>" ./scripts/zos-verify.sh CBTRN02C cap   # → out/verify/CBTRN02C/zos/threeway.json

# 3-8) NIST COBOL85 회귀 지표 (vendor/nist/newcob.val.tar.gz 반입 필요, docs/spec/verification-depth.md 8절)
./scripts/nist.sh                         # → out/nist/nist.json, 콘솔 "NIST 회귀"

# 4) 인벤토리 분석
java -cp build/converter c2j.conv.Main inventory \
  --src vendor/carddemo/app/cbl/CB*.cbl vendor/carddemo/app/cbl/CB*.CBL \
  --copy vendor/carddemo/app/cpy --out out/inventory.md

# 4-1) 의존성 그래프와 Neo4j 적재 스크립트 (out/graph: nodes.csv, relationships.csv, load-csv.cypher, graph.cypher)
D=vendor/carddemo/app/app-transaction-type-db2
java -cp build/converter c2j.conv.DepGraph --out out/graph \
  --cobol vendor/carddemo/app/cbl $D/cbl \
  --jcl vendor/carddemo/app/jcl vendor/carddemo/app/proc $D/jcl \
  --copy vendor/carddemo/app/cpy vendor/carddemo/app/cpy-bms $D/cpy $D/dcl \
  --catalog console/catalog.ko.tsv

# 4-2) 위 결과를 Neo4j 5(Docker)에 graph.cypher·load-csv.cypher로 각각 적재하고 개수·질의 예를 확인
./scripts/neo4j-check.sh

# 4-3) 은행 계산 규칙 샘플: EBCDIC 원장 → 비교 → EBCDIC 결과 (docs/bank-numeric.md)
./scripts/bankint.sh boundary   # random, empty, korean(IBM933)

# 5) 변환만 하기
java -cp build/converter c2j.conv.Main convert \
  --src vendor/carddemo/app/cbl/CBACT04C.cbl --copy vendor/carddemo/app/cpy \
  --out out/java --package carddemo.batch
```

변환된 프로그램 단독 실행: 파일은 JCL DD 이름과 같은 환경변수로 넘긴다 (`DD_TCATBALF=...`), PARM은 `--parm 2022071800`.

## AI 검토

코드 비교 화면의 **AI 검토** 버튼. 변환된 프로그램은 "동작이 달라질 수 있는 지점·코드 다듬기·추가할 검증 데이터"를,
막힌 프로그램은 "막는 구문별 해설·처리 방법·변환기 보완 순서"를 Claude가 정리한다. 응답 속 `COBOL 172행`, `Java 287행`을 누르면 해당 줄로 이동한다.

- AI 서버: 기본은 Claude이고, `ai-server.properties`로 사내 vLLM·Ollama·LLM 게이트웨이(OpenAI 호환)로 바꾼다. 설정·사내 인증서·연결 시험(`scripts/ai-check.sh`): [docs/ai-server.md](docs/ai-server.md)
- 키: 기본은 `ANTHROPIC_API_KEY` 환경변수(없으면 패널이 설정 방법을 안내하고 호출하지 않음). 보낼 주소는 AI 정책이 정한다.
- 모델(기본 설정): Claude Opus 5.5(기본), Claude Sonnet 5.5. 적응형 사고·effort `high`, 스트리밍, 거절 시 서버 측 대체 모델(`fallbacks: "default"`).
- 결과는 `out/assist/<프로그램>/<review|blockers>.json`에 저장해 다시 열 때 재호출하지 않는다. 소스가 바뀌면 "검토 뒤에 소스가 바뀌었습니다"로 표시.
- 전송 범위: 런타임 규칙 문서(`docs/runtime-rules.md`), 이 프로그램의 검증 기록 요약, COBOL 원본, 사용 카피북, (있으면) 변환 Java. 이 순서로 붙이고 작업 지시는 맨 뒤에 둔다.
  - 런타임 규칙: `c2j.rt`가 MOVE·산술·비교·DISPLAY·파일 상태·KSDS·CEE3ABD 등을 실제로 어떻게 실행하는지와 규칙마다 확인 상태(실행 비교·프로브·단위 테스트·미검증·의도한 차이). Claude가 규칙에 적힌 동작을 "확인 필요"로 남기지 않고 규칙 번호(RT-xx)를 근거로 쓰게 한다. 문서가 드는 테스트 이름이 실제로 있는지 `AssistantContextTest`가 확인한다.
  - 검증 기록 요약: `out/verify/<프로그램>/*`에서 데이터셋 이름과 설명(`test-data/datasets.tsv`), 입력 파일 이름·크기, 파일 명세, 산출물별 레코드 수·일치 여부, 반환 코드, 실행한 Java가 지금 변환본과 같은지. 입력 데이터 내용은 보내지 않는다.
  - 미리보기에서 보여 준 SHA-256과 실제 전송 본문은 같은 객체에서 나온다. 확인한 뒤 검증 기록·규칙 문서·소스가 바뀌면 전송을 거절(409)하고 다시 확인하게 한다. 저장한 결과에는 `requestSha256`과 보낸 파일 목록(`sentFiles`)이 남는다.
- 전송은 AI 정책을 따른다. 기본은 차단이고, 보안관리자가 허용 모드·허용 호스트·모델·하루 한도를 정한다. 보내기 전에 파일 목록과 SHA-256을 보여 주고, 보낸 기록은 `AI_SENT`로 감사 기록에 남는다.
- 실패하면 원인(주소를 찾을 수 없음·연결 거부·연결 시간 초과·TLS·응답 시간 초과·도중 끊김)과 게이트웨이 주소를 화면에 보여 주고 `AI_FAILED`로 남긴다. 본문이 이 PC 밖으로 나가기 전에 실패한 요청(`transmitted: false`)은 하루 한도에서 뺀다.
- **같은 PC의 AI 게이트웨이** (`c2j.console.AiGateway`, `scripts/ai-gateway.sh`): 사내 LLM 게이트웨이가 없는 PC에서 그 역할을 한다. 127.0.0.1에만 열리고 `POST /anthropic/v1/messages`만 받는다. API 키는 게이트웨이만 쓰고(들어온 키 헤더는 버림), 허용 모델 밖·4MB 초과 요청은 Anthropic으로 보내지 않는다. 요청마다 시각·모델·크기·본문 SHA-256·응답 코드·요청 ID·걸린 시간을 `out/ai-gateway/requests-YYYYMM.jsonl`에 남긴다(본문·키는 남기지 않음).
  쓰는 순서: `out/governance/governance.properties`의 `ai.hosts`에 `127.0.0.1` 추가 → 콘솔 다시 시작 → `./scripts/ai-gateway.sh` → 보안관리자가 AI 외부 전송 정책의 게이트웨이 주소를 `http://127.0.0.1:8791/anthropic`으로 변경. https가 아닌 주소는 같은 PC(127.0.0.1·localhost)일 때만 받는다.
- AI 의견은 참고용이다. 반영한 코드는 동등성 검증을 다시 통과해야 한다.
- 구현: 의존성 없는 프로젝트라 공식 Java SDK 대신 JDK `java.net.http`로 Messages API(`/v1/messages`, `anthropic-version: 2026-10-21`)를 직접 호출한다.

## 검증 깊이

검증 실행마다 증거 해시(`evidence.json`), 필드 단위 차이와 승인된 비교 예외·마스킹, 원본 문단·문장·분기 커버리지(`coverage.json`),
불일치일 때 처음 갈라진 문장(`divergence.json`)을 남긴다. 소스에는 정적 위험 규칙 26종(인벤토리 "위험" 열)을 걸고,
분기 경계 입력 자동 생성, 운영(z/OS) 데이터 수집·3자 비교, NIST COBOL85 회귀 지표(모듈별 같음·다름·거부)를 더했다. 설명과 확인 범위: [docs/spec/verification-depth.md](docs/spec/verification-depth.md),
규칙 목록: [docs/spec/risk-rules.md](docs/spec/risk-rules.md).

## 전환 아키텍처 검토 문서

- [폐쇄망 AX 표준 아키텍처와 이 PoC의 대조](docs/architecture/closed-network-ax.md): 4단계·산출물 4가지별 현황과 공백
- [인프라 고려사항](docs/architecture/infra-considerations.md): GPU·VRAM 사이징, Spring Batch/Boot 매핑, 규모별 기간 비교, 반입 체크리스트
- [JDK 버전 선택](docs/architecture/jdk-version.md): 기존 JDK 8 편입(전략 A)과 신규 JDK 17/21(전략 B), 이 PoC의 실측 요구 버전

## 폴더

| 경로 | 내용 |
|---|---|
| `converter/` | `Lexer`(고정 형식·COPY), `Parser`(AST·데이터 배치), `JavaGenerator`, `Inventory`, `DepGraph`(의존성 그래프·Neo4j 내보내기), `Catalog`(한글 설명), CLI `Main` (`inventory`·`convert`·`files`) |
| `runtime/` | `ZonedField`·`BinaryField`·`PackedField`, `Cob`(MOVE·비교·DISPLAY·STRING·CURRENT-DATE), `SequentialFile`·`LineSequentialFile`·`IndexedFile`, `tools.Repro`(REPRO 대응 적재) |
| `harness/` | `Compare`(바이트 비교 리포트), 원본 쪽 보조 COBOL(`RUNPARM` PARM 드라이버, `LOADKSDS`·`UNLDACCT`), 파일 명세로 적재·내림 COBOL을 만드는 `gen_ksds_utils.py`, `to_fixed.py`, 경계 데이터 생성기 3개, `CEE3ABD`·`COBDATFT` 스텁(`cobol/`), GnuCOBOL 동작 실측 프로브(`probes/`, 구문별 하위 폴더는 `scripts/probe.sh <구문>`으로 정답 생성), 서브프로그램 CALL 드라이버(`drivers/`)와 TRNXFILE 생성기(`make_trnxfl.py`, CREASTMT.JCL SORT 재현) |
| `console/` | 전환 콘솔: `c2j.console.Server`(JDK 내장 HTTP, 127.0.0.1 전용)·`Workspace`(분석·검증 기록 읽기), `ClaudeClient`·`Assistant`(AI 검토), `AiGateway`(같은 PC의 AI 게이트웨이), `web/` 화면, `design/` 근거·검수 기록 |
| `tests/` | JUnit 테스트 (`AssistantTest`: Claude 연동을 같은 SSE 형식의 로컬 가짜 엔드포인트로 확인) |
| `test-data/` | 경계 데이터(`edge/`: CBACT04C, `edge-trn/`: CBTRN01C·CBACT03C), 원본 COBOL 실행으로 만든 골든 산출물 |
| `docker/` | GnuCOBOL 3.1.2 + libfaketime 이미지 |
| `vendor/` | CardDemo 소스(Apache-2.0, 커밋 59cc6c2), JUnit 콘솔 jar |

## 주요 판단과 가정

- **원본 실행 기준은 GnuCOBOL**이다. 메인프레임(IBM Enterprise COBOL)이 없어서다. 데이터가 EBCDIC 오버펀치 부호(`{`, `}` 등)를 쓰므로 `-fsign=EBCDIC`로 맞췄다.
  IBM 고유 동작(부호 nibble 선택, 중간 결과 자릿수 규칙)과 다를 수 있으며, 실제 고객 적용 전에는 메인프레임 실행 결과로 다시 맞춰야 한다.
- 새 구문은 IBM Enterprise COBOL 6.4 Language Reference를 규칙 표로 옮기고(`docs/spec/<구문>.md`), 규칙마다 GnuCOBOL 프로브를 실행해 정답을 만든 뒤 구현한다. OCCURS가 첫 사례다.
- GnuCOBOL 동작은 프로브 프로그램(`harness/probes/PROBE*.cbl`)으로 직접 확인해 런타임에 반영했다. 예: 부호 있는 DISPLAY 숫자를 **읽기만 해도** 부호 바이트가 `0`→`{`로 바뀌는 동작까지 재현한다.
- `FUNCTION CURRENT-DATE` 때문에 결과가 실행 시각에 따라 달라지므로 원본은 libfaketime, 변환본은 `C2J_FIXED_TIME`으로 같은 시각(2026-12-05 09:30:15 UTC)에 고정했다. 출력은 마스킹 없이 전부 비교한다.
- 인덱스 파일(VSAM KSDS)은 Java에서 "주 키 순 고정 길이 레코드 파일"로 저장한다. 원본 쪽은 BDB 인덱스 파일에 적재 후 같은 형식으로 내려 비교한다.
- 원본 실행의 `ASSIGN TO 이름`은 메인프레임처럼 DD 이름으로 해석한다(`-fassign-clause=external`, `scripts/verify-call.sh`). GnuCOBOL 기본값(dynamic)은 이 이름을 암묵 변수로 만드는데, `PROCEDURE DIVISION USING`이 있는 피호출 프로그램에서는 두 번째 CALL부터 SIGSEGV가 났다(3.1.2·3.2 모두 실측).
- 프로그램 간 CALL은 실행 단위 안에서 피호출 프로그램 인스턴스를 하나만 두어 WORKING-STORAGE와 열린 파일이 호출 사이에 유지된다. 피호출 프로그램의 GOBACK은 호출자로 돌아가고 STOP RUN은 전체를 끝낸다.
- 변환은 **원본 동작을 그대로 보존**한다. 원본 버그도 보존된다. 예: CBACT04C는 마지막 계좌의 이자 거래는 쓰지만 계좌 잔액에는 반영하지 않는다(경계 데이터의 계좌 50: 이자 6,216.73 기록, 잔액 492.00 그대로). 원본과 변환본 모두 같다. 고칠지는 별도 결정 사항이다.

## 아직 안 된 것 / 확인하지 못한 것

- 실행으로 동등성을 확인한 배치 프로그램은 인벤토리의 "변환 가능" 9개다. 나머지 3개는 GnuCOBOL 기준으로 검증할 수 없다. CBSTM03A는 z/OS 제어 블록(PSA→TCB→TIOT)을 주소로 따라가서 원본도 GnuCOBOL에서 첫 문장에 SIGSEGV로 끝나고(플랫폼 종속), CBEXPORT·CBIMPORT는 RECORD KEY가 레코드 밖 항목이라 원본이 컴파일되지 않는다(원본 결함). `scripts/classify-evidence.sh`로 근거를 다시 만들 수 있다.
- 읽기 전용 4개는 화면 출력(SYSOUT)과 종료 코드만 비교했다. 쓰는 파일이 없기 때문이다. CBACT02C·CBCUS01C는 CardDemo 원본 데이터로만 확인했다(키 순 전체 출력이라 분기가 거의 없다).
- CBTRN01C의 TRANFILE은 CardDemo에 ASCII 데이터가 없어 빈 파일로 열었다. 프로그램이 이 파일을 열고 닫기만 해서 결과에 영향은 없다. CBTRN03C의 TRANFILE·DATEPARM은 `harness/make_trn03_cases.py`가 dailytran에 처리 시각을 채우고 카드 번호로 정렬해 만든다(원본 JCL은 CBTRN02C가 만든 거래 파일을 정렬해 넘김).
- 오류 경로(파일 없음 → `CEE3ABD`)는 CBTRN01C 한 가지(고객 파일 없음)만 비교했다. GnuCOBOL에는 `CEE3ABD`가 없어 하네스 스텁(`harness/cobol/CEE3ABD.cbl`)으로 "반환 코드 16"에 맞췄다. 메인프레임의 실제 ABEND(U999, 덤프)와는 다르다.
- 숫자가 아닌 바이트가 든 숫자 필드는 GnuCOBOL 동작(실측)에 맞췄다. IBM Enterprise COBOL은 NUMPROC 옵션에 따라 다를 수 있다. 숫자 필드 안 NUL(0x00) 바이트의 DISPLAY(GnuCOBOL은 출력이 잘림)는 맞추지 않았다.
- GO TO(`GO TO 문단`, `GO TO ... DEPENDING ON`)는 변환한다. 문단을 번호로 실행하고 PERFORM 범위 끝에서만 복귀하는 GnuCOBOL 규칙을 따르며, 9가지 흐름을 담은 프로브(`harness/probes/PROBEGOTO.cbl`)의 GnuCOBOL 출력과 바이트 단위로 같음을 JUnit에서 확인한다. 실제 프로그램으로는 CBSTM03B를 CALL 드라이버로 실행 비교했다. CBSTM03B 단독 검증이므로 이를 부르는 CBSTM03A(플랫폼 종속)와 함께 도는 전체 명세서 작성 흐름은 확인하지 못했다.
- CALL은 정적 이름(`CALL '프로그램'`)·BY REFERENCE(01 레벨과 하위 항목)·`ON EXCEPTION`/`ON OVERFLOW`·`NOT ON EXCEPTION`을 지원한다(RT-29·RT-40). `NOT ON EXCEPTION`은 GnuCOBOL 3.1.2가 잘못 실행해 IBM 규칙으로만 구현했고 원본과 비교하지 못했다. CANCEL, 동적 CALL, BY CONTENT/VALUE, RETURNING은 미지원이다.
- OCCURS는 고정 길이 표만 변환한다 (규칙·근거·의도한 차이 3가지는 `docs/spec/occurs.md`). OCCURS DEPENDING ON, INDEXED BY·SET 인덱스·SEARCH는 변환 오류로 멈춘다. 첨자가 범위를 벗어나면 다른 원소를 덮어쓰지 않고 실행을 멈춘다(IBM 기본 NOSSRANGE와 다름). 원본이 표 밖 읽기에 기대면 옵션 `SSRANGE=NO`로 원본처럼 주소대로 읽는다(01 영역 밖이면 그때만 멈춤).
- 가변 길이 레코드(`RECORD IS VARYING ... DEPENDING ON`)는 ORGANIZATION SEQUENTIAL의 WRITE만 지원한다. 파일 형식은 GnuCOBOL 기본값(레코드마다 길이 2바이트+`00 00` 머리)이며 메인프레임 RDW(길이에 머리 4바이트 포함)와 다르다. READ는 아직 실행 오류로 멈춘다.
- CBACT01C가 부르는 어셈블러 `COBDATFT`는 GnuCOBOL에서 돌릴 수 없어 같은 동작의 COBOL 스텁(`harness/cobol/COBDATFT.cbl`)을 원본·변환본 양쪽에 쓴다. 그래서 CBACT01C 비교는 COBDATFT를 부르는 쪽의 동작만 확인한다. 스텁을 쓰는 프로그램은 GnuCOBOL을 `-fassign-clause=external`로 컴파일한다(기본값으로는 프로그램 끝에서 비정상 종료).
- 원본처럼 CLOSE 없이 끝나는 프로그램(CBACT01C)을 위해 실행 단위가 끝날 때 열린 파일을 닫는다(GnuCOBOL 동작과 같음).
- 편집 PIC·`ALL` 리터럴·`RETURN-CODE`·NEXT SENTENCE·`FUNCTION MOD`는 변환한다(`docs/runtime-rules.md` RT-32~37, 프로브 `harness/probes/batch/`). 편집 PIC는 RT-37에 적은 기호만 지원한다.
- 미지원: ALTER(대상 없는 `GO TO.` 포함), `LENGTH OF`, `FUNCTION` 중 CURRENT-DATE·MOD 외, 함수 참조 수정(`FUNCTION CURRENT-DATE(1:4)`), ACCEPT, SIZE ERROR, SORT, CICS·DB2. 많이 나온 순서는 `out/inventory.md`에 있다.
- 공개 운영 코드(DGFiP 토지세)에서 찾은 것:
  - **원본 결함:** EFITA3B8이 `PERFORM VARYING IND FROM 1 BY 1 UNTIL IND > 7`로 6칸 표 `COTISB-COTIS-OM`을 더해 표 바로 뒤 항목까지 읽는다. GnuCOBOL·IBM 기본(NOSSRANGE)은 그대로 실행하고, 변환본은 기본(SSRANGE=YES)이면 멈춘다. 결과를 맞추려면 `SSRANGE=NO`가 필요하다.
  - FMSTAU2는 IMS 호출(CBLTDLI)과 공개되지 않은 카피북(XB30 등)이 필요해 변환·검증하지 않았다(플랫폼 종속). 드라이버는 이 프로그램을 부르는 경로(`CALL ... ON EXCEPTION`)에서 원본과 같은 오류 코드 24를 돌려준다.
  - 원본 소스 라이선스는 CeCILL-2.1이다. 소스는 이 저장소에 넣지 않고 포크(`vendor/taxe-fonciere`, gitignore)에서 읽는다. `samples/taxe`에는 드라이버·요청 카피북·데이터 생성기만 있다.
  - 데이터는 `make_data.py`가 원본 카피북 배치를 읽어 만든 합성 데이터다(코뮌·세율 값은 임의). 실제 과세 자료와 비교한 것이 아니다.
  - COPY REPLACING은 한 줄 안의 일치만 바꾼다(줄을 넘는 여러 단어 피연산자는 미지원, RT-39).
- 성능, 대용량 데이터(인덱스 파일을 메모리에 전부 올림), 동시성은 다루지 않았다.
- AI 검토(Claude)는 의견만 낸다. 제안을 코드에 자동 반영하는 단계는 아직 없다. 실제 호출로 확인한 것은 CBTRN01C 전체 검토 1회(Opus 5.5, 약 100초), 같은 PC 게이트웨이를 거친 CBACT02C 검토 2회와 짧은 연결 확인 호출이다.
  CBACT02C 2회는 런타임 규칙·검증 기록을 붙이기 전과 후의 비교다(둘 다 Sonnet 5.5).
  - 전: 75초, 입력 12,017·출력 10,180 토큰. "확인 필요" 8회. CEE3ABD 처리, CLOSE 상태, 그룹 DISPLAY 원시 바이트, `ok()` 의미처럼 런타임 문서와 다른 프로그램의 검증으로 이미 답이 있던 항목이 위험 지점의 절반을 차지했다.
  - 후: 96초, 입력 20,086·출력 12,754 토큰. "확인 필요" 0회, 규칙 번호 인용 30회. 위 항목은 "이미 확인된 영역"으로 옮겨 갔다. 위험 지점은 정상 데이터가 지나지 않은 입력 변형(키 정렬, 적재 줄 길이, 빈 KSDS)과 런타임이 만들지 않는 상태 코드(39·9x 등)로 좁혀졌다.
  - 이 검토가 짚은 규칙 문서의 빈틈(키 비교가 부호 없는 바이트인지, 빈 입력 적재)은 RT-23·RT-25에 보탰다. 제안된 검증 데이터(키 순서가 섞인 입력, 짧은·긴 줄, 빈 KSDS 등)는 아직 만들지 않았다.
