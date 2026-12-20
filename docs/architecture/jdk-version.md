# JDK 버전 선택: 기존 JDK 8 편입(전략 A)과 신규 차세대(전략 B)

- 작성일: 2026-12-07
- 범위: 문서 검토와 컴파일 측정. 소스는 바꾸지 않았다(측정은 복사본으로 했다).
- 대상: 변환된 Java를 어느 JDK에서 돌릴지 정한다. 이 PoC의 런타임과 변환 결과가 실제로 무엇을 요구하는지 재고, 두 전략에 맞추려면 무엇을 바꿔야 하는지 적는다.
- 함께 읽을 문서: [infra-considerations.md](infra-considerations.md)(Spring Batch 6 API, 반입 체크리스트), [closed-network-ax.md](closed-network-ax.md)(Spring 골격 = 산출물 3).
- 표기: **[사실]** 출처·측정으로 확인, **[가정]** 되돌릴 수 있는 추정, **[가설]** 실측으로 검증할 주장, **미확인** 공식 출처로 확인하지 못함. 외부 출처의 확인일은 모두 2026-12-07이다.

## 1. 한 줄 답

- **이 PoC가 지금 요구하는 것은 Java 17이다.** 런타임(`runtime/`)이 record·switch 식·패턴 `instanceof`를 써서 `--release 17`부터 컴파일된다. 변환기가 만든 Java는 GO TO가 있는 프로그램 하나를 빼면 문법상 Java 8 수준이다. [사실, §3]
- **전략 B(JDK 17/21)는 지금 상태로 맞는다.** 빌드에 `--release`를 고정하는 일만 남았다(지금 빌드 결과는 Java 21 클래스 파일이라 JDK 17에서는 실행되지 않는다).
- **전략 A(JDK 8)는 런타임 문법 낮추기(약 2,500줄, 기계적 수정)와 생성기 출력 옵션 1곳이면 된다.** 규모는 작다. 더 큰 문제는 JDK가 아니라 **JDK 8에서 쓸 수 있는 Spring 세대의 OSS 지원이 이미 끝났다는 점**이다(§2.2).
- **2026-11 OpenJDK 보안 이슈(CVE-2026-114938, "java4shell")는 JDK 17·21·25·27에만 있고 8·11에는 없다.** 그래도 JDK 8 쪽이 더 안전하다는 근거는 아니다. 전략 A의 위험은 OSS 패치가 끝난 Spring 2.7·Batch 4.3에 있다. 전략 B는 운영 최소 버전을 고친 빌드 이상으로 올리고, 폐쇄망 긴급 패치 경로를 정해 두면 된다(§2.4).
- **은행은 이원화할 가능성이 높다.** 기존 계정계·채널은 JDK 8 유지 + 상용 지원, 신규 시스템은 JDK 17(또는 21) + Spring Boot 3.5. 상용 지원은 업그레이드를 미룰 뿐이므로, 변환 코드를 프레임워크와 떼어 두 번째 업그레이드를 "어댑터 교체 + 동등성 재검증"으로 줄인다(§5).
- 판단 [가정]: 은행 기존 코어·채널 프레임워크에 편입하는 업무는 A, 메인프레임을 걷어내는 신규 계정계는 B로 나누되, **런타임은 두 전략 모두에서 돌도록 Java 8 문법으로 낮춰 한 벌만 유지**하는 것이 비용이 가장 적다(§4.3).

> 진행 (2026-12-20): 위 판단대로 런타임을 Java 8 문법·API로 낮췄다. `scripts/build.sh`가 런타임을 `--release 8`로 컴파일해 다시 올라가지 않게 막는다. 대체 구현이 원래 API와 같은지는 `Java8CompatTest`가 JDK 21에서 비교한다. `TARGET_JDK=<JDK 8 경로> scripts/verify.sh …`(또는 `scripts/bankint.sh …`)로 변환본과 런타임 도구를 JDK 8로 컴파일·실행해 원본 COBOL과 비교할 수 있다. Temurin 8u514에서 CardDemo 배치 7개, 경계·오류 입력, 컴파일 옵션, 로그인·세금·이자 샘플까지 21건을 돌려 모두 바이트 단위로 같았다(IBM037·IBM933 원장 왕복 포함). 생성기 출력 옵션은 아직 남았다.

## 2. 공식 출처로 확인한 지원 일정 [사실]

### 2.1 JDK

| 버전 | Oracle (Premier / Extended) | Red Hat build of OpenJDK (Full / ELS-1) | Eclipse Temurin (최소 제공 기간) |
|---|---|---|---|
| 8 | 2022-03 / **2030-12** (Sustaining 무기한) | 2026-11-30 / 2032-12-31 | 최소 2032-12 |
| 11 | 2023-09 / 2032-01 | 2024-10-31 / 2032-01-31 (11.0.29 릴리스 노트에는 2027-10-31로 적혀 있어 Red Hat 문서끼리 다르다) | 최소 2032-01 |
| 17 | **2026-09** / 2029-09 | 2027-12-31 / 2029-01-31 | 최소 2029-01 |
| 21 | 2028-09 / 2031-09 | 2029-12-31 / 2031-09-30 | 최소 2031-09 |
| 25 | 2030-09 / 2033-09 | 미확인 | 미확인 |

- Oracle은 다음 LTS를 2027-09의 Java 29로 계획한다(Premier 2032-09, Extended 2035-09, 계획 값).
- **Oracle JDK 21의 무료 상용 사용 기간이 끝났다.** Oracle은 JDK 21 업데이트를 2026-09까지 NFTC(무료 상용 허용)로 내고, 2026-10 CPU부터 Java SE OTN 라이선스(개인·개발 용도)로 바꾼다고 발표했다. 실제로 바뀌었는지는 미확인이다. 운영에 Oracle JDK 21을 쓰려면 구독이 필요하다. 아니면 다른 OpenJDK 빌드(Temurin, Red Hat 등)를 쓴다. Oracle JDK 17도 이미 같은 방식으로 OTN에 있다(Oracle FAQ).
- 해석 [가정]: JDK 8 자체의 지원은 2030~2032년까지 남아 있어, **전략 A의 위험은 JDK보다 그 위의 프레임워크에 있다.** JDK 17은 Oracle Premier가 이미 끝났다(2026-09). 10~15년을 쓸 신규 시스템이면 21 또는 25에서 시작하는 편이 지원 기간이 길다.

### 2.2 Spring

| 항목 | 확인한 내용 |
|---|---|
| Spring Boot 3.x의 Java 요구 | Spring Boot 3.0부터 **Java 17 이상**이다(Spring Framework 6의 Java 17 기준선). 현재 시스템 요구 문서 기준 Spring Boot 4.2.0도 Java 17 이상이고 Java 27까지 호환된다 |
| Spring Boot 3.5 (3.x 마지막) | 3.5.16이 3.5.x의 **마지막 OSS 릴리스**로 공지됐다. 공지는 OSS 지원을 계속 받으려면 4.0.x·4.1.x로 옮기라고 권한다. 정확한 OSS 종료일은 미확인이다(3.5 기반 Spring Cloud 2025.0.x의 OSS 종료는 2026-06-30). 마지막 마이너 버전에는 상용 지원 5년이 더해진다(지원 정책) |
| Spring Boot 2.7 (Java 8이 되는 마지막 세대) | OSS 지원은 2.7.18(2023-11)로 끝났다. 상용 지원은 두 번 연장돼 **2026년 말**까지다. 그 뒤 연장 공지는 찾지 못했다(미확인) |
| Spring Batch 4.3.x (Boot 2.7 짝) | OSS 지원 2023-11-18 종료. 2026년 보안 권고에도 4.3.14 수정이 "Enterprise Support Only"로 나와 상용 패치만 있다 |
| Spring Batch 5.x | 5.1.x OSS 종료 2024-11-22, 5.2.6이 "5.2.x 마지막 OSS 릴리스일 가능성이 높다"(2026-06). 5.0.x 종료일은 미확인 |
| Spring Batch 6.0.x | 현재 OSS 계열(Spring Boot 4). API 변화는 [infra-considerations.md](infra-considerations.md) §4.1 |

- 해석 [가정]:
  - OSS 지원만 보면 입력의 전략 B "JDK 17/21 + Spring Boot 3.x"는 **Spring Boot 4.x + Spring Batch 6**이 맞다. 3.x는 OSS 지원이 끝난 세대다. 다만 은행은 상용 지원과 공공 표준(표준프레임워크 5.0 = Boot 3.5 기반 보도, §2.3)을 따를 가능성이 높아, 첫 골격의 세대는 고객 표준에 맞춘다(§5.4). 어느 쪽이든 Java 17 이상이라 JDK 결정은 바뀌지 않는다.
  - 전략 A에서 Spring Batch를 쓰면 4.3.x(Boot 2.7) 세대다. 상용 지원 없이는 보안 패치를 받을 수 없다. 사내 JDK 8 프레임워크가 자체 배치 엔진을 갖고 있다면 그 엔진 위에 얹는 편이 맞다.

### 2.3 국내 금융권 추세

"국내 금융권 차세대는 JDK 17/21 + Spring Boot 3.x로 간다"는 주장은 **미확인**이다. 공개 출처에서 은행 차세대 사업별 JDK 버전을 확인하지 못했다. 간접 근거는 하나 있다.

- **전자정부 표준프레임워크 5.0**을 NIA가 2025-12에 공개했고, Spring Boot 3.5.6 기반으로 Spring Framework·Security·Batch를 올렸다는 보도가 있다. Spring Boot 3.x는 Java 17 이상이므로 5.0도 Java 17 이상일 것으로 본다. 다만 NIA 공식 릴리스 노트에서 JDK 요구 사항을 직접 확인하지는 못했다(미확인). 2026-11에는 AI 코딩·보안 점검 기능을 추가했다는 보도도 있다.
- 공공 표준이 은행 시스템을 정하지는 않는다. 그래도 국내 SI 인력이 가장 익숙한 조합이 "JDK 17 + Boot 3.5"가 된다는 점에서 신규 시스템 선택에 영향을 줄 것으로 본다. [가정]

고객 PoC 조건 협의(`docs/product/planning.md` UC-01) 때 대상 WAS·JDK·프레임워크 버전을 함께 받는다.

### 2.4 2026-11 OpenJDK 보안 이슈 (CVE-2026-114938, "java4shell")

| 항목 | 확인한 내용 |
|---|---|
| 내용 | JVM의 가속 Base64 디코더(HotSpot 컴파일러 인트린식)에서 메모리 손상이 일어나 원격 코드 실행으로 이어질 수 있다. 공격자가 보낸 Base64 값을 디코딩하기만 하면 된다. HTTP Basic 인증, SAML, CSRF 토큰, MIME 인코딩 문자열처럼 **인증 전에 Base64를 디코딩하는 곳**이 노출된다(Red Hat 보안 공지) |
| 영향 버전 | OpenJDK 권고(2026-11-17) 위험 표 기준 **JDK 17·21·25·27**. Red Hat은 이 코드 경로가 OpenJDK 17.0.6에서 들어왔고 **JDK 8·11에는 없다**고 적었다 |
| 영향 조건 | **AVX-512 VBMI를 지원하는 x86-64 CPU**에서만 취약 경로를 탄다. ARM64와 VBMI가 없는 x86-64는 영향이 없다(Red Hat) |
| 심각도 | 출처마다 다르다. CVE 기록·Oracle은 CVSS 8.1(공격 복잡도 높음), Red Hat은 9.8 Critical(복잡도 낮음) |
| 고친 버전 | Temurin 17.0.21.1+2, 21.0.13.1+2, 25.0.5.1+2, 27.0.1.1+4(Adoptium 안내). Red Hat은 2026-11-18에 OpenJDK 17·21 패키지 수정(RHSA-2026:100565·100566·100567·100569). Oracle JDK 수정 빌드 번호는 공식 페이지에서 직접 확인하지 못했다(미확인) |
| 임시 완화 | 패치 전까지 JVM 옵션 `-XX:-UseBASE64Intrinsics`로 취약 경로를 끈다(Adoptium·Red Hat 안내) |
| 실제 공격 | 실제 공격 보고 여부는 공식 출처로 확인하지 못했다(미확인) |

이 이슈가 JDK 선택에 주는 의미 [가정]:

- **"JDK 8은 이번 이슈를 피했다"가 "JDK 8이 더 안전하다"는 뜻은 아니다.** 이번 결함은 17.0.6 이후 들어온 최적화 코드에만 있었을 뿐이다. 전략 A의 보안 위험은 JDK 8보다 그 위의 Spring 2.7·Batch 4.3에 있다. 이 둘은 OSS 패치가 끝나 상용 지원 없이는 새 취약점을 고칠 수 없다(§2.2. 예: Spring Batch 4.3.14 보안 수정은 Enterprise 전용).
- **전략 B의 최소 버전이 올라간다.** 운영 기준선을 위 "고친 버전" 이상으로 잡는다(17.0.21.1, 21.0.13.1, 25.0.5.1).
- **Oracle JDK 21 라이선스와 맞물린다.** Oracle JDK 21 업데이트가 2026-10부터 OTN 라이선스라면(§2.1), 구독 없이 Oracle JDK 21을 운영에 쓰는 기관은 이 수정 빌드를 무료로 받아 운영에 쓸 수 없다. OpenJDK 빌드(Temurin·Red Hat 등)를 쓰거나 구독을 확보해야 한다.
- **폐쇄망에서는 패치 반입 속도가 위험을 정한다.** 이번에는 공지(11-17) 다음 날 Temurin·Red Hat 수정본이 나왔다. 망 안 반영이 몇 주 걸리면 그동안은 완화 옵션으로 버텨야 한다. 긴급 JDK 반입 경로와 완화 옵션 적용 절차를 미리 정해 둔다([infra-considerations.md](infra-considerations.md) §6.1).
- **CPU 선택도 노출에 영향을 준다.** 이번 결함은 AVX-512 VBMI가 있는 x86-64에서만 탄다. 서버 CPU 기종을 반입 목록에 함께 적어 두면 다음 권고 때 영향 여부를 바로 판단할 수 있다.

이 PoC에 대한 영향 [사실, 일부 미확인]:

- `runtime/`과 변환기가 만든 Java는 Base64를 쓰지 않는다(소스 검색 0건).
- 콘솔은 `console/.../Passwords.java`에서 Base64를 디코딩한다. 다만 대상은 서버가 저장한 계정 파일의 솔트·해시라 공격자가 보내는 값이 아니다. 콘솔은 127.0.0.1에만 열린다.
- 이 문서를 쓴 PC의 JDK는 21.0.12라 고친 버전(21.0.13.1)보다 낮다. 이 PC의 CPU가 AVX-512 VBMI를 지원하는지는 확인하지 않았다(미확인). 다음 반입 때 빌드 JDK를 고친 버전 이상으로 올린다.

### 2.5 출처 (확인일 2026-12-07)

- OpenJDK Vulnerability Advisory 2026/11/17: https://openjdk.org/groups/vulnerability/advisories/2026-11-17
- Red Hat RHSB-2026-018 (java4shell): https://access.redhat.com/security/vulnerabilities/RHSB-2026-018 , CVE 페이지: https://access.redhat.com/security/cve/cve-2026-114938 , 수정 공지 예: https://access.redhat.com/errata/RHSA-2026:100565
- Eclipse Temurin guidance for CVE-2026-114938: https://adoptium.net/news/2026/11/temurin-november-2026-cspu-java4shell
- 전자정부 표준프레임워크 5.0 (보도, 공식 릴리스 노트 아님): 바이라인네트워크 2025-12 https://byline.network/2025/12/5-364/ , 스페셜타임스 https://www.specialtimes.co.kr/news/articleView.html?idxno=468217 , 바이라인네트워크 2026-11 https://byline.network/2026/11/30-630/

- Oracle Java SE Support Roadmap: https://www.oracle.com/java/technologies/java-se-support-roadmap.html
- Oracle JDK License General FAQs: https://www.oracle.com/java/technologies/javase/jdk-faqs.html , "JDK 21 approaches end-of-permissive license": https://blogs.oracle.com/java/jdk-21-approaches-end-of-permissive-license
- Red Hat OpenJDK Life Cycle and Support Policy: https://access.redhat.com/articles/1299013 , OpenJDK 11.0.29 릴리스 노트: https://docs.redhat.com/en/documentation/red_hat_build_of_openjdk/11/pdf/release_notes_for_red_hat_build_of_openjdk_11.0.29/Red_Hat_build_of_OpenJDK-11-Release_notes_for_Red_Hat_build_of_OpenJDK_11.0.29-en-US.pdf
- Eclipse Temurin Support: https://adoptium.net/support
- Spring Boot System Requirements: https://docs.spring.io/spring-boot/system-requirements.html , Spring Boot 3.0 GA: https://spring.io/blog/2022/11/24/spring-boot-3-0-goes-ga/ , Spring Framework 6 Java 17 기준선: https://spring.io/blog/2021/09/02/a-java-17-and-jakarta-ee-9-baseline-for-spring-framework-6/
- Spring Boot 2.7: 2.7.18 공지 https://spring.io/blog/2023/11/23/spring-boot-2-7-18-available-now/ , 상용 지원 연장 https://spring.io/blog/2024/09/27/spring-boot-2-7-support-period-extended/
- Spring 지원 정책: https://spring.io/support-policy/ , https://enterprise.spring.io/lts-releases/
- Spring Batch: 4.3.9 공지(4.3.x OSS 종료일) https://spring.io/blog/2023/08/24/spring-batch-5-1-0-m2-5-0-3-and-4-3-9-available-now/ , 6.0.4·5.2.6 공지 https://spring.io/blog/2026/06/10/spring-batch-6-0-4-and-5-2-6-available-now/ , 보안 권고 CVE-2026-47881 https://spring.io/security/cve-2026-47881/

## 3. 이 PoC가 실제로 요구하는 것 (측정) [사실]

### 3.1 방법

- 환경: Windows 11, JDK 21.0.12. 복사본을 세션 임시 폴더에 두고 컴파일만 했다(실행은 하지 않음).
- 대상: `runtime/src/main/java`(23파일, 2,456줄)와 변환기가 만든 Java 19파일. `out/verify/<프로그램>/*/java/src`에서 프로그램마다 하나씩 골랐다(11개 실행 폴더, 서브프로그램·드라이버 포함).
- 명령: `javac --release <8|11|17|21> -encoding UTF-8`. 생성 Java는 1) 런타임 소스와 함께, 2) `--release 17`로 만든 런타임 클래스를 클래스패스에 두고 따로 컴파일했다.
- 주의: javac는 같은 파일에서 같은 언어 기능 오류를 한 번만 보고한다. 그래서 아래 "javac 오류"는 하한이고, 실제 수정 건수는 소스 검색으로 셌다. 문법 오류가 먼저 나면 API 검사까지 가지 않으므로, Java 9~11 API 사용도 소스 검색으로 셌다.

### 3.2 결과

| 대상 | `--release 8` | `--release 11` | `--release 17` | `--release 21` |
|---|---|---|---|---|
| 런타임 23파일 | 실패 (javac 오류 15, 7파일) | 실패 (같은 15) | **통과** | 통과 |
| 생성 Java 19파일 (런타임 17 클래스 기준) | 16 통과, 3 실패 | 16 통과, 3 실패 | 모두 통과 | (미실행, 17이 통과하므로 생략) |

런타임이 Java 17을 요구하는 원인 (소스 검색 건수):

| 기능 | 도입 버전 | 건수 | 예 |
|---|---|---|---|
| 패턴 매칭 `instanceof` (`x instanceof T t`) | 16 | 36 | 값 종류 판정 |
| switch 규칙 `case ... ->` | 14 | 25 (+ `default ->` 7) | `BinaryField`, `CobOptions`, `EditedField`, `SequentialFile` |
| switch 식 (`= switch`, `return switch`) | 14 | 3 | `BinaryField`, `CobOptions`, `EditedField` |
| record | 16 | 3 | `AllLiteral`, `Cob.StrPart`, `IndexedFile.KeySpec` |
| 여러 case 레이블 (`case A, B ->`) | 14 | javac 2파일에서 보고 | |
| `String.repeat` | 11 | 6 | |
| `String.isBlank` | 11 | 1 | `Cob.java:423` |
| `Path.of` | 11 | 3 | `CobolFile.java:33`, `tools/Repro.java` |
| `InputStream.readAllBytes` | 9 | 1 | `IndexedFile.java:65` |
| `var`, text block, `List.of`, `HexFormat` | — | 0 | |

생성 Java의 실패 3건:

| 프로그램 | 원인 | 성격 |
|---|---|---|
| CBSTM03B | GO TO 문단 분기 `switch (index) { case 0 -> ...; }` (14개 case + `default ->`) | **생성기 출력.** `JavaGenerator.java` 744행 한 곳에서 만든다. GO TO를 쓰는 프로그램에만 나온다 |
| CBACT04C, CBTRN03C | `cannot access Record`: 런타임의 record(`KeySpec`, `AllLiteral`)를 쓴다 | 생성 코드 문법이 아니라 **런타임 의존**. 런타임을 Java 8로 낮추면 사라진다 |

- 나머지 생성 코드는 람다(`() -> ...`, Java 8 허용)만 쓰고 `var`·record·switch 식을 쓰지 않는다.
- **지금 빌드의 클래스 파일은 Java 21용이다.** `scripts/build.sh`·`verify.sh`는 `--release` 없이 `javac`를 부르고, `build/runtime/c2j/rt/Cob.class`의 주 버전이 65(Java 21)다. `--release 17`로 만든 같은 클래스는 61이다. 그래서 소스는 17로 컴파일되지만 **지금 빌드 결과물은 JDK 17 JVM에서 실행되지 않는다.**
- 변환기(`converter/`)·콘솔(`console/`)·하네스(`harness/`, `HexFormat` 사용)는 운영 서버에 배포하지 않는 도구라 측정하지 않았다. 빌드 PC의 JDK 21에서 그대로 돈다고 본다. [가정]

## 4. 전략별로 바꿀 것

### 4.1 전략 A — 기존 JDK 8 코어·채널 프레임워크에 편입

| 바꿀 것 | 내용 | 규모 [가정] |
|---|---|---|
| 런타임 문법 낮추기 | record 3개 → final 클래스(equals·hashCode 포함), switch 규칙·식 약 35곳 → 전통 switch, 패턴 `instanceof` 36곳 → 캐스트, `String.repeat`·`isBlank`·`Path.of`·`readAllBytes` → Java 8 대체(작은 도우미 함수). 모두 기계적 수정이다 | 2~3인일 |
| 생성기 출력 수준 옵션 | `--java 8` 같은 옵션으로 GO TO 분기를 `case N: p(); break;` 형태로 낸다. 이번 측정에서 생성기가 Java 9 이상 문법을 내는 곳은 한 곳뿐이다 | 0.5인일 + 테스트 |
| 회귀 검증 | JDK 8 JVM에서 JUnit 전체와 `verify.sh` 실행 비교 전부(9본 + SIGNBAT + TFBATCH)를 다시 돌려 바이트 일치를 확인한다. JUnit 콘솔 jar 1.11.4가 JDK 8에서 도는지는 미확인 | 2~3인일 |
| 빌드 고정 | 런타임과 생성 코드를 `javac --release 8`로 빌드하는 단계를 `build.sh`·`verify.sh`에 추가한다. 빌드 JDK가 앞으로도 `--release 8`을 지원하는지는 버전마다 확인한다(JDK 21은 지원, 경고 출력) | 0.5인일 |
| 사내 프레임워크 연결 | 파일 I/O(`SequentialFile`·`IndexedFile`), DISPLAY(SYSOUT), 반환 코드를 사내 공통 모듈(트랜잭션·로깅·EAI/MCI)에 잇는 어댑터. 사내 표준 코드를 Few-shot으로 넣는 것은 이 어댑터와 순공학 골격([closed-network-ax.md](closed-network-ax.md) §6.3)에 해당한다 | 고객 프레임워크를 받은 뒤 산정 (지금은 추정 불가) |
| 배치 엔진 | Spring Batch를 쓰면 4.3.x(OSS 종료, §2.2)다. 사내 배치 엔진이 있으면 그 위에 얹는다 | 고객 확인 |

- 합계: 런타임·생성기·회귀만 보면 **약 1~1.5인주**다. 사내 프레임워크 연결은 별도다.
- 위험 [가설]: JDK 8의 `BigDecimal`·`ISO-8859-1` 바이트 처리는 21과 같아서, 낮춘 뒤에도 바이트 일치가 유지된다 → 위 회귀 검증으로 확인한다.

### 4.2 전략 B — 신규 차세대 계정계 (JDK 17/21)

| 바꿀 것 | 내용 | 규모 [가정] |
|---|---|---|
| 빌드 대상 고정 | `build.sh`·`verify.sh`의 `javac`에 `--release 17`(또는 운영 JDK에 맞춰 21)을 넣는다. 지금은 Java 21 클래스 파일이 나와 JDK 17에서 실행되지 않는다 | 0.5인일 |
| JDK 17 실행 확인 | JDK 17 JVM에서 JUnit과 실행 비교 전부를 한 번 돌린다 | 1인일 |
| 프레임워크 세대 | 첫 골격은 고객 표준에 맞춘다. 은행 신규 시스템은 Boot 3.5 + Batch 5.2(상용 지원)가 유력하다(§5). 그다음 Boot 4.x + Batch 6 골격을 둔다(v6 패키지·API는 [infra-considerations.md](infra-considerations.md) §4.1). 골격은 어댑터 계층에만 있게 해 세대를 바꿔도 업무 코드는 그대로 둔다(§5.3) | 골격 작업에 포함 |
| JDK 배포본 | Oracle JDK 21은 2026-10부터 무료 상용 업데이트가 아니다(§2.1). OpenJDK 빌드(Temurin·Red Hat 등)나 구독을 정하고 폐쇄망 반입 목록에 넣는다 | 반입 절차에 포함 |
| 최소 패치 수준 | CVE-2026-114938을 고친 빌드 이상으로 운영 기준선을 둔다(Temurin 기준 17.0.21.1, 21.0.13.1, 25.0.5.1). 반입 전까지는 `-XX:-UseBASE64Intrinsics`를 기동 옵션에 둔다(§2.4) | 0.5인일 + 반입 |
| 25 검토 | 2026-12 기준 최신 LTS는 25다. 10~15년 수명이면 21과 25 중에서 고른다. 이 PoC는 25에서 컴파일·실행해 본 적이 없다(미검증) | 1인일 (컴파일·회귀) |

- 합계: **약 2~3인일.** 지금 코드는 이미 17 문법·API 안에 있다.

### 4.3 두 전략을 함께 지원하는 방법

| 방법 | 내용 | 판단 [가정] |
|---|---|---|
| **런타임을 Java 8 문법으로 한 벌 유지 (권장)** | 런타임 소스를 Java 8 수준으로 낮추고 `--release 8`과 `--release 17` 두 번 빌드해 검사한다. 생성기는 출력 수준 옵션(8 / 17)을 둔다 | 런타임이 2,500줄로 작고, 쓰는 최신 기능이 문법 편의(switch 규칙·패턴 `instanceof`·record)뿐이라 잃는 것이 적다. 런타임 규칙(RT-xx)이 한 소스에만 있어 두 전략의 동작이 갈라지지 않는다 |
| 런타임 두 벌 (8용·17용) | 같은 규칙을 두 소스로 유지 | 규칙 하나 고칠 때마다 두 곳을 고치고 둘 다 검증해야 한다. 권하지 않는다 |
| Multi-Release JAR | 공통은 8, 일부 클래스만 17용으로 덮어쓰기 | 문법 편의만 쓰는 지금 코드에서는 얻는 것이 없다 |

결정할 것 (사용자·고객): 첫 고객이 어느 전략인지. A면 §4.1 런타임 낮추기를 먼저 하고, B면 §4.2의 `--release` 고정만 먼저 한다. 어느 쪽이든 결정 전에 할 수 있는 일은 빌드 `--release` 고정(지금 결과물이 JDK 21에서만 돈다는 사실을 없애는 일)이다.

## 5. 은행 버전업 예상 경로와 설계 원칙

이 절은 §2의 확인된 사실을 바탕으로 한 **판단**이다. 은행별 실제 계획으로 확인한 것이 아니다. [가정·가설]

### 5.1 예상 경로: 이원화

| 대상 | 가능성 높은 선택 | 이유 |
|---|---|---|
| 기존 계정계·채널 (대부분) | **JDK 8 유지 + 상용 지원 연장** | JDK 8 지원이 2030~2032년까지 남아 있다(§2.1). JDK는 WAS·APM·공통 모듈(트랜잭션·로깅·EAI/MCI·HSM)과 묶여 인증을 받으므로 따로 올리지 않고 차세대 사업 때 한 번에 올린다. CVE-2026-114938이 17 이상에만 있었다는 사실은 보수적인 조직에서 "올린 쪽이 당했다"로 읽혀 유지 쪽에 힘을 싣는다(§2.4) |
| 새로 짓는 시스템 (신규 채널·차세대) | 1순위 **JDK 17 + Spring Boot 3.5**, 2순위 **JDK 21** | 표준프레임워크 5.0이 Boot 3.5 기반이라는 보도(§2.3). Boot 3.5는 OSS가 끝났지만 마지막 마이너라 상용 지원 5년이 더해진다(§2.2). 10~15년 수명이면 21이 더 합리적이다(17은 Oracle Premier가 2026-09에 끝남). 착수가 늦을수록 21로 기운다 |
| JDK 25, Spring Boot 4 | 당분간 낮음 | WAS·APM·공공 표준이 따라오기 전에는 은행이 먼저 쓰지 않는다 |

CVE-2026-114938이 실제로 바꾸는 것은 JDK 버전보다 두 가지다. 1) 배포본: Oracle JDK 21 업데이트의 라이선스 전환과 맞물려 OpenJDK 빌드냐 구독이냐가 갈린다(§2.1). 2) 폐쇄망 긴급 패치 절차(§2.4).

### 5.2 상용 지원 구매는 업그레이드를 미룰 뿐이다

- 은행이 지원을 사는 이유는 업그레이드를 피하려는 것이 아니다. **다음 차세대 사업 주기에 시기를 맞추려는 것**이다. 예: Spring Boot 2.7 상용 지원은 두 번 연장돼 2026년 말까지다. Spring Batch 4.3의 2026년 보안 수정은 유료 지원 고객에게만 나왔다(§2.2). 제3자 장기 지원 업체도 있다(조건·가격 미확인).
- 대가는 **업그레이드 부채**다. 나중에 올릴 때는 JDK 8 → 17/21, Boot 2.7 → 3.5 이상, `javax` → `jakarta` 패키지 전환(Spring Framework 6의 Jakarta EE 9 기준선)을 한꺼번에 넘어야 한다. 결국 지원 비용과 나중의 더 큰 업그레이드 비용을 둘 다 낸다.
- **전환 사업에서 특히 피할 것:** COBOL을 지금 JDK 8 + Boot 2.7 API에 직접 맞춰 전환하면, 막 만든 코드가 첫날부터 지원이 끝난 프레임워크 위에 놓인다. 두 번째 전환 대상을 스스로 만드는 셈이다.

### 5.3 설계 원칙: 업무 코드와 프레임워크를 떼어 둔다

두 번째 업그레이드는 피할 수 없다. 대신 그 범위를 **어댑터 교체 + 동등성 재검증**으로 줄인다.

| 계층 | 내용 | 업그레이드 때 |
|---|---|---|
| 변환된 업무 코드 | 생성 Java. 런타임(`c2j.rt`)만 쓰고 Spring·사내 프레임워크 API를 직접 부르지 않는다. 지금도 그렇다(§3.2: 생성 코드 19파일 중 16개가 Java 8 문법으로 컴파일, 나머지 3개도 원인은 GO TO 분기 1곳과 런타임 record) | 손대지 않는다 |
| 런타임 | Java 8 문법 한 벌, `--release 8`·`--release 17` 두 번 빌드(§4.3) | 빌드 대상만 바꾼다 |
| 어댑터 | 파일 I/O·DISPLAY(SYSOUT)·반환 코드·트랜잭션을 사내 공통 모듈이나 Spring Batch에 잇는 얇은 계층. 프레임워크 세대별로 하나씩 둔다(Boot 2.7·Batch 4.3 / Boot 3.5·Batch 5.2 / Boot 4·Batch 6) | 이 계층만 바꾼다 |
| 검증 | 이미 있는 동등성 검증(`scripts/verify.sh`, 같은 입력 → 바이트 비교)을 업그레이드 전후 Java끼리 다시 돌린다([closed-network-ax.md](closed-network-ax.md) §4.3 A안의 "Java 대 Java" 모드) | 전후 결과가 같다는 증적을 남긴다 |

- 원래 COBOL → Java를 증명하던 장치가 Java → Java 업그레이드도 증명한다. 업그레이드 위험을 숫자(일치 본수)로 보여 줄 수 있다.
- 2-Step 방식(LLM이 명세에서 Spring 코드를 새로 생성)은 생성 코드 곳곳에 Spring API가 흩어진다. 그래서 두 번째 업그레이드도 프로그램마다 손봐야 한다. 2-Step을 쓰더라도 프레임워크 호출을 어댑터로 모으도록 골격과 Few-shot에서 강제한다([closed-network-ax.md](closed-network-ax.md) §4.3 B안). [가설: 어댑터 교체만으로 업그레이드가 끝나는 비율은 파일럿에서 잰다]

### 5.4 이에 따른 조정

- 첫 Spring 골격([closed-network-ax.md](closed-network-ax.md) §6.3)은 **고객 표준 세대**로 만든다. 고객 정보가 없으면 Boot 3.5 + Batch 5.2를 기본으로 둔다. Batch 6 API는 두 번째 어댑터로 이어서 만든다.
- 규모 [가정]: 어댑터 계층 설계와 첫 세대 구현 2~3인주(골격 작업과 겹침). 두 번째 세대 어댑터 1~2인주. 세대마다 전체 동등성 재검증 1~2인일(자동 실행).

## 6. 확인하지 못한 것

- 국내 금융권 차세대 사업의 JDK·Spring 버전 추세(§2.3). 표준프레임워크 5.0의 JDK 요구 사항(보도만 확인).
- §5의 예상 경로는 판단이며 은행별 계획으로 확인하지 않았다.
- Oracle JDK 21의 2026-10 라이선스 전환이 실제로 이뤄졌는지(발표는 확인).
- Spring Boot 3.5의 정확한 OSS 종료일, Spring Boot 2.7 상용 지원의 2027년 이후 연장 여부, Spring Batch 5.0.x 종료일.
- JDK 8·17·25 JVM에서의 실제 실행(이번 측정은 JDK 21의 `--release` 컴파일만 했다).
- CVE-2026-114938: Oracle JDK 수정 빌드 번호, 실제 공격 보고 여부, 이 PC CPU의 AVX-512 VBMI 지원 여부.
- 변환기·콘솔·하네스의 최소 JDK(운영 배포 대상이 아니라 재지 않았다).
