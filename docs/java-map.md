# 전환된 Java 시스템 지도 (Floorplan)

변환기로 바꾼 Java 프로그램과 이를 부르는 서버·화면, 공용 런타임을 한 장의 대화형 지도로 보여 준다.
지도 화면은 [Floorplan](https://github.com/haydenschmitty/floorplan)(MIT) v0.11.0을 쓴다. 이 저장소에는 넣지 않고 `vendor/floorplan`에 받는다.

## 결정

| 항목 | 결정 | 이유 |
|---|---|---|
| 대상 | 변환이 끝난 Java 쪽만 (변환본 12개, 포털 서버·화면, c2j 런타임) | Floorplan은 COBOL·JCL을 읽지 못한다. COBOL 쪽 관계는 콘솔의 의존성 지도가 맡는다 |
| 이름·설명을 쓰는 방법 | **LLM을 쓰지 않는다.** 변환기가 아는 사실(원본 위치, 문단→메서드, 데이터셋 OPEN 모드, CALL, 동등성 기록)과 사람이 관리하는 이름표(`harness/java-map/labels.json`)로 만든다 | Floorplan 기본 흐름은 Claude Code·Codex가 코드를 읽고 설명을 쓴다. 은행 폐쇄망에서는 코드가 밖으로 나갈 수 없다. 사실에서 나온 설명이라 같은 입력이면 같은 지도가 나온다 |
| 지도 띄우기 | 빌드된 `index.html`을 정적 파일로 연다 (`--serve`: 127.0.0.1) | Floorplan의 `serve.mjs`는 지도 위 질문을 Claude CLI·Codex로 보낸다. 쓰지 않으면 질문 칸은 "Unavailable"로 남고 아무것도 보내지 않는다 |
| 반입 | 의존성 0개, 설치 스크립트 없음. 받은 뒤 `node tools/checksums.mjs --check .`로 배포 지문 61개 일치 확인 | 바깥 요청은 선택형 대기자 명단 이메일뿐이고 지도 화면은 글꼴·레이아웃 엔진을 품고 있다 |

## 받기 (한 번)

```bash
git clone --depth 1 --branch floorplan--v0.11.0 https://github.com/haydenschmitty/floorplan.git vendor/floorplan
(cd vendor/floorplan && node tools/checksums.mjs --check .)   # "all 61 files are identical"
```

폐쇄망에는 이 폴더를 그대로 옮긴다 (약 16MB, Node 18 이상 필요).

## 실행

```bash
./scripts/java-map.sh              # out/java-map/app/floorplan/index.html
./scripts/java-map.sh --serve      # http://127.0.0.1:8796/
VERIFY_DIRS="out/verify ../cobol2java-poc/out/verify" ./scripts/java-map.sh   # 다른 checkout 의 동등성 기록도 붙임
```

순서:
새 지도는 `out/java-map.new`에 만들고 모든 단계와 점검이 통과했을 때만 `out/java-map`과 바꾼다. 중간에 실패하면 이전 지도가 그대로 남는다. 단계마다 `STEP n/5 이름` 줄을 찍고, 콘솔이 이 줄로 진행을 보여 준다.

1. 변환기 `convert`로 프로그램 12개를 Java로 바꾸고 `files`로 데이터셋 명세를 뽑는다 (`out/java-map/meta`).
2. 포털 서버·화면과 런타임 소스를 복사해 `out/java-map/app`을 git 저장소로 만든다 (Floorplan은 git이 아는 파일만 읽는다).
3. `harness/java-map/make-map.mjs`가 `architecture.json`, `descriptions/c2j.json`, 콘솔용 요약 `c2j-programs.json`(프로그램별 판정·대조 기록과 처음 다른 곳·문단 수, 데이터셋·선 개수)을 쓴다. 지도 메모의 문단은 개수와 앞 두 개만 적는다(전부는 변환본 주석에 있다).
4. Floorplan `scan.mjs`·`build.mjs`를 무인 모드(`FLOORPLAN_UNATTENDED=1`)로 돌린다.
5. `harness/java-map/make-map.test.mjs`(node:test 7개)로 확인한다.

## 콘솔(Paritas) "Java 지도" 메뉴

동등성 검증 다음 메뉴. 로그인한 사용자 누구나 본다.

- 화면 구성: 위에 한 줄 요약(프로그램·원본 대조됨·원본과 다름·데이터셋, 만든 시각, 다시 만들기), 왼쪽에 찾기·판정 탭·업무별 프로그램 목록(원본과 다른 것이 먼저), 오른쪽에 Floorplan 지도.
- 목록에서 고르면(위·아래 화살표도) 지도가 그 Java 파일로 가고, 지도 머리에 이름·판정·원본→클래스가 나온다. 원본과 다른 기록이 있으면 처음 다른 파일·줄과 원본/변환본 값을 보여 준다(`report.json`의 첫 차이). 이 콘솔 프로젝트에 있는 프로그램만 코드 비교·검증 기록 버튼이 붙는다.
- "먼저 확인"은 원본과 다른 것만 거르고 첫 번째를 지도에 띄운다.
- 1023px 이하는 목록과 지도를 한 장씩 보여 주고 "목록" 버튼으로 돌아간다.
- 지도: 같은 출처 iframe `/javamap/`. 콘솔이 지도 안의 질문 칸(Claude CLI·Codex용)을 숨기고, Floorplan 첫 방문 투어는 저절로 열지 않는다(지도 위 Start here로는 연다).
- 지도 다시 만들기: 전환 개발자만(그 외 역할은 버튼이 꺼져 있고 API는 403 + 권한 없음 기록). 서버가 `scripts/java-map.sh`를 한 번에 하나만 돌리고(중복 요청 409), 진행 단계·실패 이유를 보여 준다. 실패해도 이전 지도는 남는다.
- 감사 기록: `JAVAMAP_VIEWED`(조회), `JAVAMAP_REBUILD_REQUESTED`, `JAVAMAP_REBUILT`(ok/fail, 걸린 초, 실패 이유).

서버 옵션:

| 옵션 | 기본 | 뜻 |
|---|---|---|
| `--javamap 폴더` | `<root>/out/java-map/app/floorplan` | 내줄 지도 폴더 |
| `--bash 경로` | `bash` | 다시 만들기에 쓸 bash (Windows: `C:/Program Files/Git/bin/bash.exe`) |
| `--javamap-runs 폴더...` | 없음 | `--runs` 외에 지도에 붙일 동등성 기록 폴더 (공백 없는 경로) |

`/javamap/`은 로그인 세션이 있어야 열리고, 지도 폴더 밖·숨은 파일(`.cache` 등)·Floorplan 서버 스크립트(`serve.mjs`, `query.mjs`)는 404다.

## 지도에 들어가는 것

| 지도 | 어디서 오나 |
|---|---|
| 파트: 포털 화면·서버, 인증 업무, 카드 배치, 이자 배치, c2j 런타임(항목·파일·흐름·도구) | `labels.json`의 `groups` |
| 변환본 카드 이름·설명 | `labels.json`의 `programs` (원본 COBOL 머리말과 코드에서 확인한 내용) |
| 변환본 메모: 원본 파일 → Java 클래스, 문단 → 메서드(원본 행), 동등성 기록 | 변환본의 `/** 문단 (파일:행) */` 주석, `scripts/verify.sh`의 `report.json`, `test-data/golden/<프로그램>/` |
| 상태 꼬리표: 원본 대조됨 / 불일치 기록 있음 / 대조 전 | 위 기록. 직접 기록이 없으면 부르는 프로그램의 기록을 쓴다(AUTHSVC ← SIGNBAT) |
| 데이터셋 25개와 읽기·쓰기·읽고 고침·덧붙여 쓰기 선 | 변환기 `files` 출력의 DD 이름·조직·레코드 길이·OPEN 모드 |
| CALL 선 | 변환본의 `callProgram("…")`. 변환되지 않은 대상(COBDATFT)은 "변환 안 됨" 외부 노드 |
| 런타임 쪽 선 | Floorplan이 Java import를 읽어 찾는다 |
| 흐름 3개: 포털 로그인, 이자 일괄 계산, 일일 거래 반영 | `make-map.mjs` |

`labels.json`에 없는 데이터셋이나 CALL 대상이 나오면 지도를 만들지 않고 실패한다 (빈 이름이 지도에 생기지 않게).

## 확인한 것 (2026-12-12, 이 PC)

- 빌드: 파트 8, 파일 43개 모두 배정(미배정 0), 설명 43/43, 연결 245.
- 화면(내장 브라우저, 1440px): 전체 보기 → 이자 배치 → INTCALC 카드의 메모(대조 4건 일치, 문단 5개 → 메서드), 흐름 "포털 로그인" 6단계 재생.
- 네트워크: 페이지를 여는 동안 요청은 `GET /` 1건뿐.
- node 테스트 7개: 콘솔용 요약이 지도 메모·노드·선 개수와 같음, 빌드 성공·전부 배정·전부 설명, 변환본마다 메모(문단 수가 Java와 같음), CBTRN02C 데이터셋 선이 `files` OPEN 모드와 같음, 페이지가 바깥 주소를 불러오지 않음, 이름표가 빠지면 실패, 같은 입력 → 같은 지도.
- CBACT01C·CBTRN03C의 `opt-bin-low`(TRUNC=BIN)는 화면 출력의 숫자 표시 형식만 다른 **의도한 차이**(규칙 ID-01, [compile-options.md](spec/compile-options.md))다. 비교기 판정이 `INTENDED`인 실행은 「원본 대조됨」으로 세고, 실행 문구와 지도 머리에 규칙과 예시를 따로 보인다. 판정이 없는 예전 기록(2026-12-20 이전)은 그대로 불일치로 보이므로 `verify.sh`로 다시 돌린다.

## 미검증·한계

- Floorplan 화면 글자(메뉴·버튼)는 영어다. 지도 내용만 한국어.
- 질문 칸은 콘솔 안에서만 숨긴다. `--serve`나 새 창으로 열면 그대로 보인다(누르면 CLI가 없다는 안내만 나온다).
- 개선 시안: `docs/mockups/console-java-map-v2/` (사용자 확인: 왼쪽 찾기·목록은 채택, 오른쪽은 시안의 프로그램 한 장 대신 원래 Floorplan 지도) — 목록에서 하나를 고르면 그 프로그램의 데이터 흐름·원본과 다른 곳·대조 기록·문단을 한 장으로 보여 주고, Floorplan 전체 지도는 버튼으로 연다. 데이터는 `node harness/java-map/mock-data.mjs > docs/mockups/console-java-map-v2/data.js`(`VERIFY_DIRS`로 기록 폴더, `;`로도 구분), 미리보기 `python -m http.server 8798 --directory docs/mockups/console-java-map-v2`(전체 지도는 8796).
- 첫 화면 시안: `docs/mockups/console-java-map/` (`python -m http.server 8797 --directory docs/mockups/console-java-map`, 지도는 8796에 떠 있어야 함. `?state=empty`·`?state=error`로 빈 상태·실패 상태).
- 다시 만들기는 서버 PC에 bash·node·Java 빌드가 있어야 한다. 시간 제한은 두지 않았다(이 PC에서 약 18초).
- 포털 서버의 요청 9종은 JDK HttpServer `switch`라 Floorplan이 엔드포인트로 찾지 못한다. 화면 → 서버 선은 `make-map.mjs`가 직접 넣는다.
- 변환본이 늘면 `scripts/java-map.sh`의 프로그램 목록과 `labels.json`에 추가해야 한다.
