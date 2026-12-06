# 시장 조사: COBOL → Java 전환과 동등성 검증 (Paritas)

조사일 2026-12-06. 공개 웹 자료만 사용했다. 표시 규칙: **[사실]** 원문에서 확인, **[추론]** 사실에서 끌어낸 판단, **[가설]** 실제 고객에게 확인해야 할 것.

## 1. 타깃 사용자

| 항목 | 내용 |
|---|---|
| 추천 사용자군 | 국내 은행·카드사의 메인프레임 배치 전환 프로젝트에 있는 **전환 개발 담당 + 품질·검증 담당 + 이관 승인 책임자** |
| 사용 상황 | 야간 배치(COBOL)를 Java로 옮긴 뒤, 운영 반영 전에 "결과가 원본과 같다"를 보여 주고 승인받아야 할 때 |
| 지금의 대안 | 변환 도구(벤더 SI 포함) + 수작업 병행 운영(parallel run) 비교 + 엑셀·결재 시스템으로 증적 정리 |
| 가장 큰 불편 | 비교가 사람 손에 달려 있고, 승인 근거(무엇을 같은 입력으로 돌렸고 어디가 같았는지)가 흩어짐 |
| 추천 근거 | 전자금융감독규정 제29조(프로그램 통제)가 시험 후 책임자 승인, 변경 기록, 개발자와 다른 사람의 이관을 요구 [사실, 현행 조문은 law.go.kr 재확인 필요]. 은행권 탈메인프레임 사례에서 어려움이 반복 보도됨 [사실] |

## 2. 경쟁 비교

| 서비스·대체 수단 | 대상 | 핵심 기능·흐름 | 요금·제약 | 우리에게 주는 시사점 | 출처 |
|---|---|---|---|---|---|
| AWS Transform (mainframe) | AWS로 옮기는 대기업 | AI 에이전트가 분석·문서화·분해·Java 리팩터링. 요구사항에서 인수 테스트를 도출 [사실] | 메인프레임 에이전트 무료, 사용자 정의 변환은 에이전트 분당 $0.035 [사실]. 원본과의 실행 동등성은 페이지에 명시 없음 | 변환 자체는 무료화되는 중 [추론] → 돈을 받을 자리는 "증명과 승인" | [mainframe](https://aws.amazon.com/transform/mainframe/), [pricing](https://aws.amazon.com/transform/pricing/) |
| IBM watsonx Code Assistant for Z (현재 페이지명 "IBM Bob Premium Package for Z") | IBM Z 고객 | COBOL/PL/I 이해·리팩터링, 선택적 Java 변환 | 영업 문의, 가격 비공개 [사실]. Java 변환·동등성 문구는 현 페이지에서 미확인 | IBM 연구도 변환 검증을 별도 문제로 다룸(기호 실행 + JUnit, 동등성은 결정 불가하다고 명시) [사실] | [product](https://www.ibm.com/products/watsonx-code-assistant-z), [arXiv 2504.10548](https://arxiv.org/abs/2504.10548v1) |
| Astadia CodeTurn | COBOL → Java/C# 전환 고객 | 자동 변환, "복잡한 GO TO도 처리", 기능·성능·유지보수 동등성 주장 [사실] | 가격 비공개. TestMatch·DataMatch는 메뉴에만 보임 | 동등성을 말하지만 고객이 직접 재현할 증거 형태는 공개 자료에서 안 보임 [추론] | [fact sheet](https://www.astadia.com/fact-sheets/codeturn-cobol-to-java) |
| Heirloom | 클라우드 이전 고객 | COBOL을 JVM으로 컴파일·이전 | 견적제 (제3자 자료) | 컴파일형 접근 — 결과물이 사람이 읽는 Java가 아닐 수 있음 [추론] | [SD Times](https://sdtimes.com/cloud/heirloom-looks-to-move-cobol-apps-into-the-cloud/), [rfp.wiki](https://www.rfp.wiki/it-security/mainframe-modernization-tools/heirloom) |
| TmaxSoft OpenFrame (국내) | 국내외 금융·공공 | 먼저 리호스팅, 이후 T-UP으로 COBOL → Java 리팩터링, COBOL·Java 나란히 보기 [사실] | 미확인. 일본 손보 사례는 약 45개월 [사실] | 국내 최대 직접 경쟁. 장기 SI형 → 빠른 증명 도구로 보완 관계 가능 [가설] | [OpenFrame](https://www.tmaxsoft.com/openframe-fr), [Nikkei BP](https://special.nikkeibp.co.jp/atclh/NXT/24/itm_review0530/tmaxsoft/) |
| 국내 SI의 AI 전환 (LG CNS, 삼성SDS 등) | 금융권 차세대 | 에이전트형 AI로 코드 전환·재구축 [사실, 기사] | SI 계약에 포함 | SI가 쓰는 검증 도구로 들어가는 길 [가설] | 원문 링크 재확인 필요 |
| 수작업 병행 운영 | 모든 전환 프로젝트 | 구·신 시스템을 같은 기간 돌려 결과 대조 | 인력·기간 비용 | 가장 현실적인 대체 수단 — 이를 자동화·증적화하는 것이 핵심 | — |

## 3. 첫 버전 제안

- **집중할 문제:** "변환된 배치가 원본과 같다"를 운영 반영 전에 증명하고, 그 증명으로 직무 분리 승인까지 끝내는 것.
- **핵심 흐름:** 프로그램 선택 → 같은 입력으로 원본(GnuCOBOL)과 Java 실행 → 산출물 바이트 대조 → 검토·승인 → 해시 체인 감사 기록. (현재 콘솔이 이 흐름을 갖고 있음)
- **차별화 가설 [가설]:** 경쟁사는 "AI가 바꿔 준다"를 판다. Paritas는 "바뀐 것이 같다는 증거"를 판다 — 실행 대조 결과 + 은행 통제(직무 분리·승인·감사)를 한 화면에서.
- **먼저 검증할 것 [가설]:**
  1. 은행 검증·감사 담당자가 바이트 대조 보고서를 승인 근거로 받아들이는가.
  2. 실제 고객 배치(DB2·IMS·VSAM 혼용)에서 원본 실행 환경을 재현할 수 있는가 — 현재는 GnuCOBOL + 파일 기반만 확인.
  3. 변환 도구를 가진 SI·벤더가 검증 단계만 따로 도입할 의향이 있는가.

## 4. 서비스명

- **Paritas (파리타스)** 로 정했다. 라틴어로 "같음·동등". 개발자에게 익숙한 패리티(parity)의 어원이라 "같은지 대조한다"로 읽힌다.
- 후보 TwinRun(트윈런)도 검토했다. 뜻은 더 직관적이지만 같은 이름의 게임("Twin Runners")이 있어 보류.
- "Parity…" 계열은 소프트웨어 이름이 이미 많아 제외.
- 검색으로 같은 이름의 소프트웨어 제품은 찾지 못했다. **상표 출원 조회(KIPRIS 등)는 하지 않았다** — 대외 사용 전에 확인 필요.
- 아이콘: 등호(=). 위 막대의 틈은 바이트 단위로 쪼개서 대조한다는 뜻. 파일은 `console/design/brand/make_icons.py`로 만든다.

## 5. 주요 출처

| 문서 | 발행 | 링크 | 확인일 | 뒷받침하는 판단 |
|---|---|---|---|---|
| AWS Transform for mainframe | AWS | https://aws.amazon.com/transform/mainframe/ | 2026-12-06 | 기능 범위, 인수 테스트 도출 |
| AWS Transform pricing | AWS | https://aws.amazon.com/transform/pricing/ | 2026-12-06 | 무료·분당 과금 |
| watsonx Code Assistant for Z | IBM | https://www.ibm.com/products/watsonx-code-assistant-z | 2026-12-06 | 제품명 변경, 가격 비공개 |
| Automated Testing of COBOL to Java Transformation | IBM Research (arXiv 2504.10548) | https://arxiv.org/abs/2504.10548v1 | 2026-12-06 | 변환 검증의 어려움 |
| CodeTurn fact sheet | Astadia | https://www.astadia.com/fact-sheets/codeturn-cobol-to-java | 2026-12-06 | 동등성 주장, GO TO 처리 |
| OpenFrame | TmaxSoft | https://www.tmaxsoft.com/openframe-fr | 2026-12-06 | 리호스팅 후 리팩터링 |
| TmaxSoft 특집 | Nikkei BP | https://special.nikkeibp.co.jp/atclh/NXT/24/itm_review0530/tmaxsoft/ | 2026-12-06 | 나란히 보기, 사례 기간 |
| 은행 탈메인프레임 기사 | 디지털데일리 (2024-10-31) | https://www.ddaily.co.kr/page/view/2024103117372927433 | 2026-12-06 | 국내 은행 전환의 어려움 |
| Mainframe modernization report 2025 | Kyndryl | https://www.kyndryl.com/content/dam/kyndrylprogram/doc/en/2025/mainframe-modernization-report.pdf | 2026-12-06 | 인력·기술 격차 |
| Why banks still rely on COBOL mainframes | DXC | https://dxc.com/insights/knowledge-base/blogs/why-banks-still-rely-on-cobol-driven-mainframe-systems | 2026-12-06 | 대형 은행의 메인프레임 의존 |
| 전자금융감독규정 | 금융위원회 (위키문헌 사본) | https://ko.wikisource.org/wiki/전자금융감독규정_ | 2026-12-06 | 제29조 프로그램 통제 — 현행 조문은 law.go.kr에서 재확인 |
