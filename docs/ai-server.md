# AI 서버 연결

콘솔의 AI 검토를 어떤 서버로 보낼지 정하는 방법이다. 외부 Claude 대신 사내 vLLM·Ollama·LLM 게이트웨이를 쓸 때 본다.

## 구조

| 정하는 것 | 정하는 곳 | 정하는 사람 |
|---|---|---|
| 서버 형식, 키, 인증서, 모델 목록 | `<통제 폴더>/ai-server.properties` | 서버 운영자 |
| 보낼 수 있는 호스트 | `<통제 폴더>/governance.properties`의 `ai.hosts` | 서버 운영자 |
| 허용 여부, 주소, 허용 모델, 하루 한도 | AI 정책 (`/api/admin/ai-policy`) | 보안관리자 |

통제 폴더의 기본값은 `out/governance`이고 `--gov`로 바꾼다. 두 설정 파일은 콘솔을 처음 켤 때 기본값으로 만들어진다. 고친 뒤에는 콘솔을 다시 시작한다.

코드에서는 콘솔이 `LlmClient`만 부르고, `AiServer`가 설정을 읽어 `ClaudeClient`(Anthropic 형식)나 `OpenAiClient`(OpenAI 호환 형식)를 만든다.

## 설정 항목

| 항목 | 뜻 | 기본값 |
|---|---|---|
| `format` | `anthropic`(`/v1/messages`) 또는 `openai`(`/v1/chat/completions`) | `anthropic` |
| `provider` | 화면에 보일 제공처 이름 | `Anthropic` |
| `key.env` | 키를 읽을 환경변수의 **이름**. 비우면 키 없이 보낸다 | `ANTHROPIC_API_KEY` |
| `ca.file` | 사내 인증기관 인증서(PEM) 경로. 폴더 구분은 `/` | 없음 |
| `max.tokens` | 답변 최대 길이 | `64000` (`openai`에서 생략하면 `8192`) |
| `timeout.minutes` | 답변이 시작될 때까지 기다리는 시간 | `10` |
| `model.1`, `model.2`, … | `모델 ID \| 화면 이름 \| 설명`. 1번이 기본값 | Claude 2종 |

키 값은 파일에 적지 않는다. 인증서 검증을 끄는 설정은 없다. 사내 인증서를 쓰면 `ca.file`에 등록한다.

사내 vLLM 예:

```properties
format=openai
provider=사내 AI 서버
key.env=CORP_LLM_KEY
ca.file=C:/certs/corp-ca.pem
max.tokens=8192
model.1=Qwen/Qwen3-Coder-30B-A3B-Instruct | Qwen3 Coder 30B | 정확도 우선
```

같은 PC의 Ollama 예 (`ai.hosts`에 `127.0.0.1` 추가, 주소는 `http://127.0.0.1:11434`):

```properties
format=openai
provider=Ollama
key.env=
model.1=qwen3:4b | Qwen3 4B | 연결 확인용
```

주소는 `/v1`을 붙여도, 빼도 된다. `http`는 같은 PC(127.0.0.1·localhost)일 때만 받는다. 다른 서버는 `https`여야 하므로, `http`만 여는 사내 서버는 앞에 TLS 프록시를 둔다.

## 연결 시험

고정된 짧은 문장 하나만 보낸다. 원본 소스와 검증 기록은 보내지 않는다.

```bash
./scripts/ai-check.sh --url https://llm.example.internal --gov out/governance
```

종료 코드는 0 연결됨, 1 실패, 2 설정·입력 오류다. 콘솔 API는 `POST /api/admin/ai-policy/test` `{url, model}`이고 보안관리자만 쓸 수 있다. 정책이 차단이어도 시험할 수 있지만 `ai.hosts`와 https 제한은 똑같이 적용되고, 감사 기록에 `AI_TESTED`로 남는다. 하루 한도에는 넣지 않는다.

| 결과 | 볼 곳 |
|---|---|
| `unknown_host`, `connection_refused`, `connect_timeout` | 주소, 방화벽, 서버가 켜져 있는지 |
| `tls` | `ca.file`에 사내 인증기관 인증서를 등록했는지 |
| `api_authentication_error` | `key.env`가 가리키는 환경변수 |
| `api_not_found_error` | 모델 ID, 주소 경로 |
| `api_context_too_long` | AI 서버의 컨텍스트 길이 |
| `timeout` | 모델을 처음 올리는 시간, 서버 부하 |

## 컨텍스트 길이

AI 검토는 런타임 규칙·검증 기록·원본·카피북·변환본을 한 번에 보낸다. CBACT02C(원본 14KB)를 검증 기록 없이 보냈을 때 59,581바이트, qwen3 기준 18,443토큰이었다(2026-12-30 실측). 답변 길이까지 더하면 **32K 이상**이 필요하고, 큰 프로그램은 더 길다.

Ollama는 기본 컨텍스트가 짧고 OpenAI 호환 요청으로는 늘릴 수 없다. `OLLAMA_CONTEXT_LENGTH`나 Modelfile의 `num_ctx`로 늘린다. 넘치면 콘솔이 검토를 저장하지 않고 이유를 보여 준다. 이 동작은 Ollama 0.40.26에서 확인했다. 예전 버전은 넘친 앞부분을 알리지 않고 버릴 수 있으므로 반입할 버전에서 다시 확인한다.

## 확인한 범위 (2026-12-30)

| 항목 | 상태 |
|---|---|
| 같은 PC의 Ollama 0.40.26, qwen3 4B: 연결 시험, 작은 프로그램 검토, 긴 입력 거절 | 실제 서버로 확인 |
| 키 헤더, 오류 안내, 빈 답변, 정책·권한·감사 기록 | 자동 테스트(대역 서버) |
| 사내 인증서: 등록 전 거절, 등록 후 연결 | 자동 테스트(테스트 안에서 만든 인증서) |
| vLLM | 미확인. 공식 문서의 형식에 맞춰 구현 |
| 실제 사내 게이트웨이 | 미확인 |
| 온프레미스 모델의 검토 품질 | 미확인. 평가 세트가 필요하다 |
| 콘솔의 연결 시험 버튼 | 없음. API와 명령만 있다 |
