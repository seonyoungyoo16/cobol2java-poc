# 비슷한 서비스·저장소 비교 (2026-12-16)

공개 저장소와 공개 문서만 읽었다. 수치(stars, 최근 커밋)는 조사일 기준이다. 찾지 못한 항목은 "확인 못 함"으로 적었다.

## 1. 비교 대상

| 대상 | 성격 | 라이선스 | 활동 | 폐쇄망 |
|---|---|---|---|---|
| [Azure-Samples/Legacy-Modernization-Agents](https://github.com/Azure-Samples/Legacy-Modernization-Agents) (Starforge) | LLM 에이전트 변환(Java Quarkus/Spring, C#) + 결정적 파서 + estate 포털 | MIT | star 240, 2026-12 활발 | 불가(변환에 클라우드 LLM 필수) |
| [avishek-sen-gupta/cobol-rekt](https://github.com/avishek-sen-gupta/cobol-rekt) | 정적 분석 라이브러리(순서도·CFG·Neo4j·인터프리터), 변환기 아님 | MIT, 파서 포크는 EPL-2.0 | star 169, 2026-10 | 가능(LLM 기능만 Azure) |
| [opensourcecobol/opensourcecobol4j](https://github.com/opensourcecobol/opensourcecobol4j) | COBOL→Java 컴파일러 + 런타임 | 컴파일러 GPL-3.0, 런타임 LGPL-3.0 | star 129, 매달 릴리스 | 가능 |
| [uwol/proleap-cobol](https://github.com/uwol/proleap-cobol) | ANTLR4 파서(MIT) + 변환·분석 모듈 | AGPL-3.0 | 2024-03 이후 멈춤 | 가능 |
| [openmainframeproject/cobol-check](https://github.com/openmainframeproject/cobol-check) | COBOL 문단 단위 테스트 DSL | Apache-2.0 | 2026-05 archived | 가능 |
| [Google Cloud Dual Run](https://docs.cloud.google.com/mainframe-dual-run/docs/dual-run-overview) | 메인프레임·신규 시스템 병행 실행 결과 비교 | 상용 | 온라인 비교는 Preview | 불가(GCP 필수) |
| [AWS Transform for mainframe](https://aws.amazon.com/blogs/migration-and-modernization/accelerating-mainframe-modernization-testing-with-aws-transform/) | 테스트 계획·데이터 수집 JCL·비교 도구 | 상용(변환 무료, 런타임 과금) | 2025-12 GA. 이전 Application Testing은 2025-10 종료 | 불가 |
| [IBM 연구 (arXiv 2504.10548)](https://arxiv.org/abs/2504.10548) | symbolic execution으로 문단 테스트 생성 → JUnit, 결함 위치 추정 | 논문(도구는 WCA4Z 상용) | FSE 2025 | 메인프레임 디버거 전제 |

## 2. Paritas가 더 나은 점

어느 대상에도 다음을 모두 갖춘 것은 없었다.

1. **원본과 변환본을 실제로 실행해 바이트 단위로 비교한다.**
   - Starforge의 "Conversion Parity"는 생성 코드에 COBOL 이름이 남아 있는지 세는 점수다. 문서에도 점수 1.00이어도 틀린 변환일 수 있다고 적혀 있다.
   - opensourcecobol4j와 proleap은 기대 출력이나 기대 Java 텍스트와만 비교한다.
   - Dual Run과 AWS는 실행 비교를 하지만 클라우드가 필요하다.
2. **비교 하네스가 결함을 잡는지 대조 실험으로 보인다.** 일부러 결함을 넣은 변환본이 불일치로 걸리는지 확인한다. 모든 대상에서 확인 못 함.
3. **미지원 구문이 있으면 코드를 내지 않는다.**
   - opensourcecobol4j는 컴파일은 되지만 실행에서 틀리는 결함이 공개 이슈에 있다. ADD 넘침 절삭(#924), 소수 인자 정밀도(#923), file status 30/23(#922)이다.
   - proleap은 REDEFINES 메모리 공유가 없고, GO TO를 예외로 바꾼다.
4. **은행 숫자 의미를 정확히 재현한다.** ROUNDED MODE NEAREST-EVEN, ON SIZE ERROR, 컴파일 옵션 프로필(TRUNC·NUMPROC·ARITH), COMP-3를 지원한다.
5. **EBCDIC IBM037·IBM933(한국어) 왕복을 검증했다.** opensourcecobol4j는 SJIS 중심이고 한국어 코드페이지 지원을 찾지 못했다. #916에서는 SJIS 하드코딩으로 데이터가 깨지는 문제가 보고됐다. Starforge는 EBCDIC를 지원하지 않는다.
6. **변환 전 과정이 폐쇄망에서 돈다.** LLM이 없어도 된다.
7. **은행 통제 기능이 있다.** 역할 분리 승인(요청→검토→승인), 해시 체인 감사 기록, 증적 보고서, AI 전송 차단 정책을 갖췄다. 대상 중 로그인·승인·변조 방지 감사를 갖춘 것은 없었다.
8. **읽을 수 있는 Java를 낸다.** 문단이 메서드로 바뀌고 원본 줄 번호가 주석으로 남는다. opensourcecobol4j는 `contList` 배열과 내부 변수명(`b_C`)으로 된 에뮬레이터 형태다.

## 3. Paritas가 부족한 점

### 3.1 검증 신뢰도

| 부족한 점 | 누가 하고 있나 | 은행에 중요한 이유 |
|---|---|---|
| 정답이 실제 z/OS가 아니라 GnuCOBOL이다 | Dual Run·AWS: 운영 메인프레임 출력을 정답으로 쓴다. AWS는 수집 JCL을 자동으로 만든다 | "IBM 컴파일러와 같다"를 증명하지 못한다 |
| 테스트 데이터를 손으로 만든다 | AWS: 운영 입력·출력 수집. IBM: symbolic execution으로 분기를 덮는 입력 생성 | 덮지 못한 경로가 남는다 |
| 커버리지 수치가 없다 | IBM: 문단별 branch coverage(84~93% full) | "바이트 일치"가 코드의 몇 %를 실제로 지나간 결과인지 말할 수 없다 |
| 차이를 레코드 값으로만 보여 준다 | Dual Run: copybook 필드 단위 비교, Full/Partial/Missing 분류, 허용 오차·필터·마스킹 | 차이 설명과 감사 대응이 어렵다 |
| 차이가 어느 문단에서 시작됐는지 모른다 | IBM: 양쪽 실행 경로를 비교해 결함 위치를 추정한다 | 원인 분석에 시간이 든다 |
| 문단 단위 테스트가 없다 | cobol-check: 문단 격리 실행, CALL·파일 mock | 프로그램 전체를 돌려야만 확인된다 |
| 언어 커버리지 지표가 없다 | opensourcecobol4j: NIST COBOL85 8,804개 통과 | 객관적인 "몇 % 지원"을 말할 수 없다 |

### 3.2 변환 범위

현재 변환기는 아래 구문을 찾아내면 변환하지 않는다(`converter/.../Parser.java`, `Inventory.java`).

| 기능 | Paritas | 하고 있는 곳 |
|---|---|---|
| SORT/MERGE (SD) | 거부 | opensourcecobol4j |
| RELATIVE 파일 | 없음 | opensourcecobol4j |
| PIC N / NATIONAL (2바이트 문자) | 없음 | opensourcecobol4j(SJIS·UTF-8) |
| EXEC SQL (DB2) 실행 | 탐지만 함 | opensourcecobol4j(PostgreSQL), AWS Data Migrator |
| CICS 온라인·BMS 화면 | 탐지만 함 | Starforge(CSD 바인딩, 3270 렌더링), Dual Run(TN3270·MQ 비교) |
| JCL을 실행 가능한 Job으로 변환 | 그래프만 있음 | Starforge(Spring Batch, COND 반영) |
| INDEXED 영속 저장소·이관 도구 | 파일 기반 런타임 | opensourcecobol4j(SQLite, 레코드 잠금, load/unload 유틸) |

### 3.3 분석·운영

- 정적 위험 규칙이 없다. proleap에는 ALTER, GO TO, 크기 불일치 MOVE, 수치 형식 혼용 등 규칙 94개가 있다.
- 제어 흐름 분석이 없다. cobol-rekt는 irreducible 루프, GO TO 구조화 가능성, 도달 조건을 분석한다.
- 전환 웨이브가 단순하다. Starforge는 Louvain 군집, carve 점수, 공통 서비스 hub(wave 0)를 계산한다.
- 소스가 바뀌었을 때 기존 증거를 자동으로 무효화하지 않는다. Starforge는 원본·copybook·정의 파일 SHA-256을 묶은 증거 파일이 오래되면 변환을 막는다.
- 대용량 비교가 없다. Dual Run은 Spark로 GB급 파일을 비교한다.

## 4. 가져올 만한 것 (은행 우선순위)

모두 폐쇄망에서 구현할 수 있다. GPL·LGPL·AGPL 코드는 복사하지 않고 설계와 아이디어만 참고한다.

| 순위 | 할 일 | 메우는 빈틈 | 참고 | 예상 |
|---|---|---|---|---|
| 1 | 운영 입출력 수집 JCL 템플릿 생성. 의존성 그래프에서 Job별 DD를 뽑아 실행 전후 스냅샷 JCL(IDCAMS REPRO·IEBGENER·UNLOAD)을 만들고, 은행 마스킹 단계 자리를 둔다. 반입 데이터는 해시·출처를 기록해 z/OS 정답으로 올리고, GnuCOBOL·Java·z/OS를 3자 비교한다 | 정답이 z/OS 아님, 손으로 만든 데이터 | AWS Transform | 3~4주 + 은행 협조 |
| 2 | 커버리지 측정. 생성 Java의 원본 줄 번호를 이용해 실행 기록마다 COBOL 문단·분기 커버리지를 내고, 덮지 못한 분기를 데이터 보강 목록으로 보여 준다. JaCoCo(EPL-2.0) 대신 변환기가 trace hook을 넣으면 라이선스 문제가 없다 | 커버리지 없음 | IBM, cobol-rekt | 1~2주 |
| 3 | copybook 필드 단위 차이 표시와 Full/Partial/Missing 분류. 기본은 지금처럼 엄격한 바이트 비교로 두고, 허용 오차·무시 규칙은 승인 흐름을 거쳐야만 적용하고 감사에 남긴다. 보고서와 AI 전송에 같은 마스킹 규칙을 쓴다 | 차이 설명, 감사 | Dual Run | 2~3주 |
| 4 | 증거 해시 스냅샷. 원본·copybook·변환본·실행 기록의 SHA-256을 묶어, 소스가 바뀌면 판정과 승인을 "다시 확인 필요"로 바꾼다 | 오래된 증거로 승인 | Starforge | 3~5일 |
| 5 | 처음 갈라진 문단 표시. 양쪽 실행 trace를 맞춰 report.json의 첫 차이 옆에 표시한다 | 원인 분석 | IBM | 2~3주 |
| 6 | NIST COBOL85를 회귀 지표로 쓴다. 모듈별 통과/거부/불일치 표를 콘솔에 보여 준다. NIST 원본을 사내에 반입하고, opensourcecobol4j 저장소의 사본은 쓰지 않는다 | 언어 커버리지 지표 | opensourcecobol4j | 2~3주 |
| 7 | 정적 위험 규칙 20~30개를 인벤토리 위험 점수와 승인 체크리스트에 연결한다 | 범위·우선순위 근거 | proleap, cobol-rekt | 2~4주 |
| 8 | 분기 조건을 풀어 경계 입력을 생성한다(Z3, MIT). 2번에서 덮지 못한 분기를 목표로 한다 | 데이터 한계 | IBM | 6~10주 |

후속 과제: SORT·RELATIVE·PIC N, EXEC SQL(백엔드 추상화 계층), JCL Job 단위 실행·비교, CICS 온라인 비교.

## 5. 확인 못 한 항목

- Starforge가 OpenAI 호환 로컬 엔드포인트를 쓸 수 있는지
- watsonx Code Assistant for Z를 온프레미스에 배치할 수 있는지
- Dual Run·AWS 테스트 기능의 별도 가격
- 대상 중 성능 비교 기능(공개 문서에서 찾지 못함)
