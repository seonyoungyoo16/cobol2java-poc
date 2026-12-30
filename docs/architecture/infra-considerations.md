# 폐쇄망 AX 전환 인프라 고려사항 검토

- 작성일: 2026-12-07
- 범위: 문서 검토. 웹 검색과 공식 문서 읽기만 했다. 모델·이미지를 내려받거나 GPU에서 실행해 보지 않았다.
- 대상: 폐쇄망 AI 전환의 인프라 고려사항(GPU·서버 사양, 소프트웨어, Spring 매핑, 규모별 기간)을 공식 출처와 이 저장소의 기간 추정에 맞춰 본다.
- 아키텍처 대조는 [closed-network-ax.md](closed-network-ax.md), 이 PoC의 기간 추정은 [../product/planning.md](../product/planning.md), JDK 버전 선택(기존 JDK 8 편입과 신규 차세대 JDK 17/21)은 [jdk-version.md](jdk-version.md).
- 표기: **[사실]** 출처나 저장소로 확인, **[가정]** 되돌릴 수 있는 추정, **[가설]** 실측으로 검증할 주장, **미확인** 공식 출처로 확인하지 못한 수치.
- 외부 수치의 확인일은 모두 **2026-12-07**이다. 출처는 각 절 끝에 둔다.

## 1. 판정 요약

| 입력 B의 주장 | 판정 | 근거 절 |
|---|---|---|
| GPU 최소: L40S 48GB 또는 A100 40GB 1~2장 | **조건부로 맞다.** 32B급을 4비트(AWQ·GPTQ-Int4·GGUF Q4)로 올리고 동시 요청이 적을 때 한 장으로 된다. A100은 FP8 연산이 없다 | §2.1, §2.3 |
| GPU 권장: H100 80GB 2장 또는 A100 80GB 2~4장 | 맞다. BF16 원본 32B + 긴 컨텍스트 + 여러 요청 동시 처리에 필요한 규모다 | §2.3 |
| 32B + 32K~64K 컨텍스트에 VRAM 80GB 이상 필수 | **BF16/FP16 가중치일 때만 맞다** (그때는 80GB 한 장으로도 모자라 2장이 필요). INT8은 64K에서 약 50GB, 4비트는 약 36GB라 80GB가 필수는 아니다 | §2.2 |
| CPU/RAM 32코어·128GB(최소), 64코어·256GB(권장) | 공식 근거 없음. BF16 32B 가중치(약 65GB)를 메모리에 올리고 Neo4j·빌드를 함께 돌리기에 128GB는 맞는 규모다 [가정] | §3 |
| NVMe 2TB(최소), 4TB(권장) | 공식 근거 없음. 32B 한 모델의 BF16·8비트·4비트 묶음이 약 120GB라 모델 여러 개와 이미지·로그를 두기에 2TB로 시작할 수 있다 [가정] | §3 |
| CPU만으로는 프로그램 1본에 수십 분 | **공식 수치는 미확인.** 메모리 대역폭 산수로는 그럴 만하다 [가설] | §3.2 |
| 모델: Qwen2.5-Coder, DeepSeek-Coder 계열 | **최신이 아니다.** Qwen2.5-Coder-32B는 2024-11, DeepSeek 전용 코더는 V2(2024)가 마지막이다. 2025~2026년에 Qwen3-Coder 계열, Devstral 2, gpt-oss, DeepSeek V4 등이 나왔다 | §2.5 |
| SW: vLLM·Ollama | 맞다. 둘 다 OpenAI 호환 API에 더해 **Anthropic Messages API(`/v1/messages`)도 제공**한다. 이 PoC 콘솔의 AI 게이트웨이가 쓰는 형식이다 | §2.4 |

## 2. GPU·VRAM 사이징

### 2.1 GPU 사양 [사실]

| GPU | 메모리 | 대역폭 | FP8 연산 | 비고 |
|---|---|---|---|---|
| L40S | 48GB GDDR6 (ECC) | 864GB/s | 있음 (Ada, CC 8.9) | 350W |
| A100 40GB | 40GB HBM2 | 1,555GB/s | **없음** (데이터시트 정밀도 목록에 FP8 없음) | PCIe 250W / SXM 400W |
| A100 80GB | 80GB HBM2e | 1,935GB/s (PCIe) / 2,039GB/s (SXM) | 없음 | PCIe 300W / SXM 400W |
| H100 SXM | 80GB HBM3 | 3.35TB/s | 있음 (Hopper, CC 9.0) | 최대 700W |
| H100 NVL | 94GB | 3.9TB/s | 있음 | 350~400W. H100 PCIe 80GB의 현재 공식 사양은 **미확인**(제품 페이지에 SXM·NVL만 있음) |
| H200 | 141GB HBM3e | 4.8TB/s | 있음 | |
| RTX PRO 6000 Blackwell Server Edition | 96GB GDDR7 (ECC) | 1,597GB/s | 있음 (FP4도 지원) | 최대 600W. 입력 B에 없는 새 선택지 |

- vLLM 문서 기준 FP8 W8A8 연산은 CC 8.9 이상(Ada·Hopper·Blackwell)에서 된다. Turing·Ampere(A100)는 FP8 모델을 가중치만 FP8로 두는 W8A16(FP8 Marlin)으로 돌린다. INT8 W8A8·AWQ·GPTQ는 Turing~Hopper에서 된다.
- 결론: 새로 산다면 A100보다 L40S·H100·RTX PRO 6000처럼 FP8이 되는 세대가 양자화 선택지가 넓다. [가정]

### 2.2 메모리 계산 (Qwen2.5-Coder-32B-Instruct)

모델 설정값 [사실, 공식 `config.json`]: 층 64, 어텐션 헤드 40, **KV 헤드 8 (GQA)**, hidden 5120 → head_dim 128, 파라미터 32.5B, 기본 설정 컨텍스트 32,768(YaRN `factor 4.0`으로 131,072까지).

**KV 캐시 = 2(K·V) × 층 × KV 헤드 × head_dim × 바이트 × 토큰 수**

- 토큰 1개(BF16, 2바이트): 2 × 64 × 8 × 128 × 2 = 262,144바이트 = **256KiB**
- 32,768토큰: 8GiB (≈8.6GB), 65,536토큰: 16GiB (≈17.2GB), 131,072토큰: 32GiB (≈34.4GB)
- FP8 KV 캐시(vLLM `kv_cache_dtype=fp8`)면 절반.
- 동시 요청 N개면 N배다(PagedAttention은 실제 쓴 토큰만큼 블록을 잡으므로 상한 기준).

가중치 크기: BF16 ≈ 32.5B × 2바이트 = 65GB, 8비트 ≈ 33GB, 4비트 ≈ 18~20GB. Ollama 라이브러리의 같은 모델 파일 크기(fp16 66GB, q8_0 35GB, Q4_K_M 20GB)와 맞는다 [사실].

요청 1개 기준 필요 메모리 (가중치 + KV, 활성값·CUDA 그래프 등 여유는 따로 약 10%를 더 잡는다 [가정]):

| 가중치 정밀도 | 32K | 64K | 들어가는 GPU (여유 포함) |
|---|---|---|---|
| BF16 (65GB) | 약 74GB | 약 82GB | 80GB 한 장은 빠듯하거나 넘음 → **80GB 2장(TP=2)** |
| 8비트 (33~35GB) | 약 42GB | 약 50GB | 80GB 한 장. 48GB(L40S)는 32K까지, 64K는 FP8 KV 캐시를 쓰면 약 42GB로 빠듯 |
| 4비트 (18~20GB) | 약 28GB | 약 36GB | L40S 48GB 한 장, A100 40GB는 32K까지 여유 |

판정: "32B + 32K~64K에 80GB 이상 필수"는 **BF16 원본을 쓸 때** 맞고(그때는 2장), 양자화본이면 필수가 아니다. 다만 양자화가 COBOL 의미 해석 품질을 얼마나 떨어뜨리는지는 이 저장소에서 잰 적이 없다 → [closed-network-ax.md](closed-network-ax.md) §3의 평가 세트로 BF16과 4·8비트를 비교한 뒤 장비를 정한다. [가설]

참고 — Qwen3-Coder-30B-A3B-Instruct(설정값: 층 48, KV 헤드 4, head_dim 128): 토큰당 2 × 48 × 4 × 128 × 2 = 96KiB → 64K에 6GiB, 256K에 24GiB. 가중치는 30.5B라 BF16 약 61GB, 공식 FP8본 약 31GB, Ollama Q4_K_M 19GB다. MoE라 토큰당 활성 파라미터가 3.3B로 생성 속도는 빠르지만 **메모리는 전체 가중치를 다 올려야 한다**. Qwen3-Coder-Next·Qwen3.6처럼 선형 어텐션(Gated DeltaNet)을 섞은 모델은 일부 층만 KV 캐시를 쓰므로 위 식을 그대로 쓰지 않는다(계산 미확인).

생성 속도 상한(산수, 미실측): 한 요청의 토큰 생성은 매 토큰 가중치를 한 번 읽으므로 대략 `대역폭 ÷ 가중치 크기`가 상한이다. 4비트 20GB를 L40S(864GB/s)에서 → 초당 약 43토큰 이하, BF16 65GB를 H100 SXM 2장(합 6.7TB/s)에서 → 초당 약 100토큰 이하. 실제 값은 실측으로 정한다.

### 2.3 입력 B 사양과의 대조

| 구성 | 맞는 용도 [가정] |
|---|---|
| L40S 48GB × 1 | 32B 4비트 또는 Qwen3-Coder-30B-A3B FP8, 32K, 동시 요청 1~2. 파일럿·평가용 |
| A100 40GB × 1~2 | 4비트 32K. FP8 연산이 없어 8비트는 INT8 W8A8 또는 FP8 가중치 전용(W8A16) |
| H100 80GB × 2 / A100 80GB × 2~4 | BF16 32B, 64K 이상, 여러 개발자 동시 사용. 본 전환용 |
| RTX PRO 6000 Blackwell 96GB × 1 | 8비트 32B + 64K를 한 장에서 여유 있게. 입력 B에 없는 대안 |

### 2.4 서빙 엔진 설정 [사실]

- **vLLM**
  - `--max-model-len`(미지정이면 모델 설정에서), `--tensor-parallel-size`(기본 1), `--gpu-memory-utilization`. 마지막 값의 기본은 버전·플랫폼마다 다르다: 최신 문서는 CUDA·ROCm에서 1.0(실측 여유 메모리로 KV 캐시 크기를 정하는 방식), 그 밖 플랫폼과 일부 버전 문서는 0.92, 예전 버전(v0.10~v0.18)은 0.9. 반입하는 버전의 문서로 다시 확인한다.
  - 양자화: AWQ, GPTQ, INT8 W8A8, FP8 W8A8(§2.1), KV 캐시 FP8(`kv_cache_dtype` fp8·fp8_e4m3·fp8_e5m2, 보정 없으면 배율 1.0).
  - Qwen2.5-Coder 모델 카드: 32,768토큰을 넘기려면 `rope_scaling`(YaRN) 설정을 넣어야 하고, "vLLM은 정적 YaRN만 지원"해 짧은 입력에서 성능이 떨어질 수 있다. → Work Unit을 32K 안으로 자르는 것이 유리하다([closed-network-ax.md](closed-network-ax.md) §2).
  - CPU 백엔드: x86(AVX512 권장)·Arm을 지원하고 AWQ·GPTQ·INT8 W8A8이 x86에서 된다. 속도 수치는 문서에 없다.
  - **Anthropic Messages API:** `/v1/messages`, `/v1/messages/count_tokens`를 제공한다(v0.11.1에서 추가, PR #22627).
- **Ollama**
  - 컨텍스트 길이: `OLLAMA_CONTEXT_LENGTH` 환경변수나 API `num_ctx`. 기본값은 공식 문서끼리 다르다(컨텍스트 길이 문서: VRAM에 따라 4K·32K·256K, FAQ: 4096, Modelfile 문서: 2048) → **항상 명시해서 쓴다.** KV 캐시 형식 `OLLAMA_KV_CACHE_TYPE`(f16 기본, q8_0, q4_0, Flash Attention 필요).
  - **오프라인 등록:** Modelfile `FROM /경로/파일.gguf`(또는 safetensors 폴더) + `ollama create`. 가져올 때 GGUF를 다시 양자화하지 않는다.
  - **Anthropic Messages API:** `/v1/messages` 일부 호환(v0.14.0에서 추가). `tool_choice`, `metadata`, `/v1/messages/count_tokens`는 지원하지 않는다.
- **이 PoC에 주는 영향:** 콘솔의 AI 게이트웨이(`console/.../AiGateway.java`)는 `POST /anthropic/v1/messages`를 받아 upstream의 `/v1/messages`로 보낸다. upstream을 사내 vLLM으로 바꾸면 형식 변환 없이 연결될 가능성이 높다. 다만 콘솔 요청이 쓰는 Anthropic 고유 옵션(적응형 사고·effort·`fallbacks`)을 vLLM이 받는지는 **미확인**이라 게이트웨이에서 걸러야 할 수 있다. [가설] → 2026-12-30: 콘솔이 OpenAI 호환 형식으로 직접 보낼 수 있게 해 이 문제를 피한다([ai-server.md](../ai-server.md)). Ollama로 확인했고 vLLM은 미확인이다.

### 2.5 모델 최신성 [사실, 확인일 2026-12-07]

입력 B의 Qwen2.5-Coder-32B(2024-11)와 DeepSeek-Coder는 지금 기준으로 한두 세대 전 모델이다. 날짜는 Hugging Face 저장소 생성일이다(공식 발표일과 다를 수 있다).

| 모델 | 저장소 생성일 | 크기 (전체 / 활성) | 컨텍스트 | 라이선스 | 메모 |
|---|---|---|---|---|---|
| Qwen2.5-Coder-32B-Instruct | 2024-11 | 32.5B dense | 32K (YaRN 128K) | Apache-2.0 (Ollama 표기) | 입력 B 기준 모델. 공식 AWQ·GPTQ-Int8/Int4·GGUF |
| Qwen3-Coder-30B-A3B-Instruct | 2025-07-31 | 30.5B / 3.3B (MoE) | 256K (YaRN 1M) | Apache-2.0 | 32B급 대체 1순위 후보. 공식 FP8 |
| Qwen3-Coder-480B-A35B-Instruct | 2025-07-22 | 480B / 35B | 256K | Apache-2.0 | 장비 규모가 입력 B 권장을 크게 넘는다(Ollama 290GB) |
| Qwen3-Coder-Next | 2026-01-30 | 80B / 3B (하이브리드) | 256K | Apache-2.0 | vLLM 0.15.0 이상 필요. FP8·GGUF |
| Qwen3.6-27B | 2026-04-21 | 27B dense (하이브리드 어텐션) | 256K | Apache-2.0 | 범용 모델이지만 코딩 점수가 높다. vLLM 0.19.0 이상 권장 |
| Qwen4-35B-A3B | 2026-12-03 | 35B / 3B | 1M | **미확인** | 나온 지 며칠 된 모델. 관찰 대상 |
| DeepSeek-Coder-V2-Lite-Instruct / V2 | 2024 (월 미확인) | 16B / 2.4B, 236B / 21B | 128K | 코드 MIT, 모델은 DeepSeek Model License | DeepSeek의 마지막 전용 코더. 이후는 범용 V3·V4로 대체 |
| DeepSeek-V4-Flash (V4.1-Flash 2026-09-10) | 2026-04-22 | 284B / 13B | 1M | MIT | 장비 규모 큼 |
| Devstral Small 2 (24B) | 2025-11-28 | 24B | 256K | Apache-2.0 | 카드: RTX 4090 한 장에서 동작 |
| Devstral 2 (123B) | 2025-11-28 | 123B | 256K | 수정 MIT | 예시 명령이 TP=8 |
| gpt-oss-120b / 20b | 2025-08-04 | 117B / 5.1B, 21B / 3.6B | 128K | Apache-2.0 | 120b는 80GB 한 장(MXFP4) |

- 권장 [가정]: 평가 후보를 **Qwen2.5-Coder-32B(기준선), Qwen3-Coder-30B-A3B, Qwen3.6-27B, Devstral Small 2** 4개로 잡는다. 모두 입력 B의 최소 사양(48GB) 안에 양자화본이 들어가고 라이선스가 Apache-2.0이다. 6개월 이내 모델(Qwen4 등)은 서빙 엔진 지원과 라이선스를 확인한 뒤 추가한다.
- 새 모델일수록 요구하는 vLLM 버전이 올라간다. 폐쇄망에서는 모델과 서빙 이미지를 **한 묶음으로** 반입해야 한다(§6).

### 2.6 출처 (확인일 2026-12-07)

- Qwen2.5-Coder-32B-Instruct 모델 카드: https://huggingface.co/Qwen/Qwen2.5-Coder-32B-Instruct , `config.json`: https://huggingface.co/Qwen/Qwen2.5-Coder-32B-Instruct/raw/main/config.json , Qwen 조직 모델 목록: https://huggingface.co/api/models?author=Qwen&sort=createdAt&direction=-1&limit=60
- Qwen3-Coder-30B-A3B-Instruct: https://huggingface.co/Qwen/Qwen3-Coder-30B-A3B-Instruct (설정: `/raw/main/config.json`), Qwen3-Coder-480B-A35B-Instruct: https://huggingface.co/Qwen/Qwen3-Coder-480B-A35B-Instruct , Qwen3-Coder-Next: https://huggingface.co/Qwen/Qwen3-Coder-Next , Qwen3.6-27B: https://huggingface.co/Qwen/Qwen3.6-27B , Qwen4-35B-A3B: https://huggingface.co/Qwen/Qwen4-35B-A3B
- DeepSeek-Coder-V2-Lite-Instruct: https://huggingface.co/deepseek-ai/DeepSeek-Coder-V2-Lite-Instruct , deepseek-coder-33b-instruct: https://huggingface.co/deepseek-ai/deepseek-coder-33b-instruct , DeepSeek-V4-Flash: https://huggingface.co/deepseek-ai/DeepSeek-V4-Flash
- Devstral Small 2: https://huggingface.co/mistralai/Devstral-Small-2-24B-Instruct-2512 , Devstral 2: https://huggingface.co/mistralai/Devstral-2-123B-Instruct-2512 , gpt-oss: https://huggingface.co/openai/gpt-oss-120b , https://huggingface.co/openai/gpt-oss-20b
- NVIDIA: L40S https://www.nvidia.com/en-us/data-center/l40s/ , A100 데이터시트 https://www.nvidia.com/content/dam/en-zz/Solutions/Data-Center/a100/pdf/nvidia-a100-datasheet-us-nvidia-1758950-r4-web.pdf , H100 https://www.nvidia.com/en-us/data-center/h100/ , H200 https://www.nvidia.com/en-us/data-center/h200/ , RTX PRO 6000 Blackwell Server Edition https://www.nvidia.com/en-us/data-center/rtx-pro-6000-blackwell-server-edition/
- vLLM: 엔진 인수 https://docs.vllm.ai/en/latest/configuration/engine_args/ , 최적화 https://docs.vllm.ai/en/stable/configuration/optimization/ , 양자화 https://docs.vllm.ai/en/latest/features/quantization/ , FP8 https://docs.vllm.ai/en/latest/features/quantization/llm_compressor/fp8/ , KV 캐시 양자화 https://docs.vllm.ai/en/latest/features/quantization/quantized_kvcache/ , CPU https://docs.vllm.ai/en/latest/getting_started/installation/cpu/ , 온라인 서빙(`/v1/messages`) https://docs.vllm.ai/en/latest/serving/online_serving/ , v0.11.1 릴리스 https://github.com/vllm-project/vllm/releases/tag/v0.11.1
- Ollama: 컨텍스트 길이 https://docs.ollama.com/context-length , FAQ https://docs.ollama.com/faq , Modelfile https://docs.ollama.com/modelfile , 가져오기 https://docs.ollama.com/import , Anthropic 호환 https://docs.ollama.com/api/anthropic-compatibility , v0.14.0 https://github.com/ollama/ollama/releases/tag/v0.14.0 , 모델 https://ollama.com/library/qwen2.5-coder/tags , https://ollama.com/library/qwen3-coder:30b

## 3. 서버·소프트웨어

### 3.1 CPU·RAM·NVMe [가정]

공식 근거가 있는 수치가 아니라 위 계산에서 나온 판단이다.

| 항목 | 입력 B | 판단 |
|---|---|---|
| RAM | 128GB / 256GB | 모델을 GPU로 올리기 전에 호스트 메모리를 거친다. BF16 32B(65GB) 한 개 + Neo4j + 빌드·검증(이 PoC의 하네스는 인덱스 파일을 메모리에 모두 올림, README "성능·대용량")을 같이 두면 128GB가 하한이다. 모델 두 개를 번갈아 올리면 256GB |
| CPU | 32코어 / 64코어 | GPU 서빙에서 CPU는 토큰화·스케줄링 위주다. 코어 수보다 원본 실행 검증(GnuCOBOL 컨테이너)·빌드를 몇 개 동시에 돌릴지가 정한다 |
| NVMe | 2TB / 4TB | 32B 한 모델의 BF16·8비트·4비트 묶음 약 120GB(65 + 35 + 20). 후보 4개면 약 0.5TB, 이미지·검증 산출물(`out/verify`)·로그를 더해 2TB로 시작 가능 |

### 3.2 "CPU만으로는 1본에 수십 분" [가설]

- 공식 수치는 **미확인**이다(vLLM·Ollama·llama.cpp·Qwen 공식 문서에 CPU 전용 속도 표가 없다).
- 산수: 토큰 생성은 메모리 대역폭에 묶인다. DDR5-4800 한 채널은 4,800MT/s × 8바이트 = 38.4GB/s다. 8채널 서버면 약 307GB/s → 4비트 32B(20GB)는 초당 약 15토큰 이하, 2채널 PC(약 77GB/s)면 초당 약 4토큰 이하.
- COBOL 1,000줄 프로그램의 한글 명세(③의 1단계)가 5,000~10,000토큰이라면, 초당 4~15토큰에서 생성에만 약 6~40분이 걸린다. 입력(프롬프트) 처리 시간은 더 붙는다. "수십 분"은 그럴 만한 값이다.
- 판정: CPU 서빙은 기능 확인용으로만 쓰고, 운영은 GPU를 전제로 한다.

### 3.3 소프트웨어 스택

| 입력 B | 판단 |
|---|---|
| Linux, Docker | 맞다. 이 PoC의 오라클도 Docker 이미지다(`docker/Dockerfile`) |
| JDK | 입력 B에 없다. 이 PoC 런타임은 Java 17 이상이 필요하고, 기존 JDK 8 프레임워크에 편입하려면 런타임 문법을 낮춰야 한다 → [jdk-version.md](jdk-version.md) |
| vLLM | 맞다. 여러 사용자 동시 처리(PagedAttention)와 `/v1/messages` 호환이 장점(§2.4) |
| Neo4j Community | 맞다. Community Edition은 GPLv3다(Community와 상용판의 기능 차이는 이 문서에서 확인하지 않았다). 그래프 데이터는 `DepGraph`가 내는 Cypher(UNWIND·MERGE)와 LOAD CSV 묶음이다. APOC 없이 돌고, Community 5.26.34 이미지(약 940MB)에서 적재를 확인했다(`scripts/neo4j-check.sh`) |
| LangGraph / Dify | 이 PoC는 오케스트레이션 도구 없이 콘솔이 직접 흐름(검토 요청 → 감사 기록)을 갖는다. 도입하면 감사 기록·전송 통제를 그 도구 안에서 다시 만들어야 하는지 확인한다. 라이선스는 **미확인**(반입 전 확인) |
| Nexus | 맞다. Community Edition 한도에 주의(§6.5) |

## 4. Spring Batch·Spring Boot 매핑 검토

현재 API 이름은 Context7(Spring Batch 저장소의 공식 문서·마이그레이션 가이드)과 spring.io·mybatis.org로 확인했다.

### 4.1 버전 [사실]

- Spring Batch 6.0.x가 현재 GA 계열이다. 6.0.4가 2026-06-10에 Spring Boot 4.0.7을 통해 나왔고, 5.2.6은 "5.2.x 마지막 OSS 릴리스일 가능성이 높다"고 공지됐다. 6.1은 2026-09-24에 6.1.0-M2(마일스톤)가 나왔다. 6.1 정식판 출시 여부와 최신 패치 번호는 **미확인**.
- 6.0에서 패키지가 크게 옮겨졌다. `spring-batch-infrastructure`의 API는 `org.springframework.batch.*` → `org.springframework.batch.infrastructure.*`(예: `...infrastructure.item.ItemReader`), `Job`·`JobExecution` 등은 `org.springframework.batch.core.job`, `Step`·`StepExecution`은 `org.springframework.batch.core.step`, 리스너는 `org.springframework.batch.core.listener`로 갔다.
- 청크 Step 설정도 바뀌었다. v5 `chunk(5, transactionManager)`는 폐기 예정(deprecated)이고 v6은 `chunk(5).transactionManager(transactionManager)`다.
- **영향:** LLM은 학습 데이터에 많은 v4·v5 import와 `chunk(n, tm)`을 생성하기 쉽다. Few-shot 골격(산출물 3)에 v6 import를 명시하고, 빌드 검사에서 deprecated 사용을 경고로 잡아야 한다. [가정]
- 어느 세대로 첫 골격을 만들지는 고객 표준에 맞춘다. 은행 신규 시스템은 Boot 3.5 + Batch 5.2가 유력하다는 판단과, 세대 차이를 어댑터 계층에 가두는 설계는 [jdk-version.md](jdk-version.md) §5에 있다.

### 4.2 항목별 매핑

| 입력 B의 매핑 | 현재 API (확인) | 판단 | 이 PoC에서 본 주의점 |
|---|---|---|---|
| JCL Job → Job | `new JobBuilder("job", jobRepository).start(step)...build()` | 맞다 | JCL step 사이 조건(COND·반환 코드)은 Job 흐름 `.on("FAILED").to(...)`·`.from(...)`·`JobExecutionDecider`로 옮긴다. COBOL `RETURN-CODE`(RT-32: rc 4 등)를 Step의 `ExitStatus`로 옮기는 규칙을 정해야 한다. 이 PoC는 JCL을 실행하지 않는다(`planning.md` 2.4) |
| Step → Chunk / Tasklet | `new StepBuilder("s", jobRepository).<I,O>chunk(n).transactionManager(tm).reader().processor().writer()` / `.tasklet(tasklet, tm)` | 맞다 | **제어 구분(control break) 프로그램은 청크 경계와 업무 단위가 어긋난다.** CBACT04C는 계좌 번호가 바뀔 때 앞 계좌를 갱신한다(`CBACT04C.cbl` 194~206행). 계좌 단위로 묶어 주는 Reader나 Tasklet이 필요하다 |
| VSAM·순차 → `FlatFileItemReader`/`Writer` | `FlatFileItemReaderBuilder`, `FixedLengthTokenizer`(`Range(1,12)` 식 열 지정), `FlatFileItemWriterBuilder` + `FormatterLineAggregator` | **부분적으로만 맞다** | `FlatFileItemReader`는 줄(레코드 구분자) 단위 리더다. 이 PoC가 다루는 ORGANIZATION SEQUENTIAL 고정 길이 파일은 줄바꿈 없이 레코드 바이트만 잇고(RT-20), COMP-3·BINARY 바이트가 섞인다(RT-03·04). 이런 파일은 바이트 레코드 리더를 따로 만들어야 한다(Spring Batch 공식 문서에서 바이너리 고정 길이 리더는 찾지 못했다 — **미확인**). 문자열 디코딩 순간 바이트 보존(RT-06)이 깨질 수 있다. **VSAM KSDS는 평면 파일이 아니다.** 키 조회·REWRITE(RT-23·24)는 DB 테이블 + Repository로 옮기고, Processor 안의 키 조회는 상태 23(없음) 분기까지 옮겨야 한다. LINE SEQUENTIAL·보고서 출력은 `FlatFileItemWriter`가 맞다 |
| DB → `JdbcPagingItemReader` · MyBatis Cursor | `JdbcPagingItemReaderBuilder`(`queryProvider`, `sortKey`, `pageSize`), `JdbcCursorItemReaderBuilder`. MyBatis는 mybatis-spring의 `MyBatisCursorItemReader`·`MyBatisPagingItemReader`·`MyBatisBatchItemWriter` | 맞다 | 페이징 리더는 페이지마다 다시 조회하므로 정렬 키가 유일해야 하고, 같은 Step에서 읽는 테이블을 갱신하면 페이지가 밀릴 수 있다 [가정]. DB2 커서의 `FOR UPDATE`·`WITH HOLD`·커밋 주기·SQLCODE 100 처리를 Step 설계에 옮겨야 한다. 이 PoC는 `EXEC SQL`을 지원하지 않는다(`planning.md` P4) |
| WORKING-STORAGE → ExecutionContext·DTO 격리 | `ExecutionContext`는 `JobRepository`가 커밋 직전에 저장한다(공식 문서의 StepBuilder 설명) | 방향은 맞다 | ExecutionContext에는 **재시작에 필요한 값만**(건수·마지막 키·누계) 넣는다. WORKING-STORAGE 전체를 넣으면 커밋마다 저장된다. 피호출 프로그램의 WORKING-STORAGE는 호출 사이에 유지된다(RT-29) → 요청마다 새로 만드는 빈으로 옮기면 결과가 달라진다. `EXTERNAL` 항목(RT-41)은 실행 단위 공유 상태다 |
| CICS·BMS → Controller → Service → Repository | — (Spring MVC 일반 구조) | 방향은 맞다 | 의사대화형(pseudo-conversational) 흐름, COMMAREA, EIB를 어디에 두는지가 핵심이다. 이 PoC에는 CICS 런타임이 없다(`planning.md` P5: 4~8개월, 근거 없음) |
| 고정 길이 전문 → Netty·Custom Serializer | — (API를 특정하지 않아 확인 대상 없음) | 맞다 | 이 PoC의 런타임 필드 클래스(`ZonedField`·`PackedField`·`BinaryField`)가 이미 카피북 레이아웃 ↔ 바이트 변환을 GnuCOBOL과 바이트 일치로 한다. 전문 직렬화기로 재사용할 수 있다 [가정] |
| 금액 BigDecimal, ROUNDED → HALF_UP | `java.math.RoundingMode.HALF_UP` | 맞지만 모자란다 | ROUNDED가 **없으면** 절사(`RoundingMode.DOWN`, RT-10)다. 나눗셈 중간 정밀도·double 예외·음수 0은 [closed-network-ax.md](closed-network-ax.md) §6.2 |

### 4.3 출처 (확인일 2026-12-07)

- Spring Batch 6.0 Migration Guide(StepBuilder chunk 변경, 패키지 이동): https://github.com/spring-projects/spring-batch/wiki/Spring-Batch-6.0-Migration-Guide
- Spring Batch 참조 문서(Context7 `/spring-projects/spring-batch`, 원문은 `spring-batch-docs/modules/ROOT/pages/`): `step/chunk-oriented-processing/configuring.adoc`, `step/tasklet.adoc`, `step/controlling-flow.adoc`, `readers-and-writers/flat-files/file-item-reader.adoc`, `readers-and-writers/flat-files/file-item-writer.adoc`, `readers-and-writers/database.adoc` — https://github.com/spring-projects/spring-batch/tree/main/spring-batch-docs
- Spring Batch 6.0.4 and 5.2.6 available now (2026-06-10): https://spring.io/blog/2026/06/10/spring-batch-6-0-4-and-5-2-6-available-now/
- Spring Batch 6.1.0-M2 (2026-09-24): https://spring.io/blog/2026/09/24/spring-batch-6/
- MyBatis-Spring, Spring Batch 지원: https://mybatis.org/spring/batch.html , `MyBatisCursorItemReader` API: https://mybatis.org/spring/apidocs/org/mybatis/spring/batch/MyBatisCursorItemReader.html

## 5. 규모별 기간·인력 비교

### 5.1 두 추정 나란히

| 입력 B | 이 PoC 추정 (`planning.md` §1·§6) |
|---|---|
| 100본 이하: 2~3개월, AA 1·엔지니어 1·개발자 2~3명 | S1 배치 1~3본 고객 PoC: 2~4주. S2 배치 10~20본(1~2만 줄): **3~5개월**, 개발자 2명 + 병행 운영 1~2개월 |
| 500~1,500본: 6~10개월 | S3 배치 300본(약 30만 줄, DB2 30%): **12~18개월**, 개발자 5명, 플랫폼 보강 약 4개월이 앞선다 |
| 3,000본 이상: 12~24개월 | S5 계정계 전체: **24~36개월 이상**. 국내 사례 26~45개월보다 크게 짧아진다는 근거 없음 |
| 온라인은 같은 표에 포함 | S4 CICS 화면 약 50개: **12~18개월 이상**, 실현 근거 없음 |
| AI 초안 70%, 사람 보완 30% | 등급별 인일(A 1~2, B 3~5, C B+구문군당 1~3, D 5~10, E 4~8). 대부분 테스트 데이터 설계와 검토(5.1). 실제 은행 코드는 PoC 실측의 2~4배로 잡음 |
| 기반 구축 20%, 파일럿 15%(Leaf 20~30본), 본 전환·병행 검증 45%, 성능·이행 20% | 준비 + max(플랫폼 보강, 전환 ÷ 인원) + 통합·성능 + 병행 운영(월말 주기 최소 1회, 보통 1~3개월) (5.3) |

같은 모델로 입력 B의 "100본"을 계산하면 [가정, `planning.md` 5.1 적용]: 배치 100본 × 평균 3인일 = 300인일 ÷ 개발자 3명 = 100일(약 5개월) + 구문군 보강(P1 2~3주, 겹침) + 병행 운영 1~2개월 ≈ **6~8개월**. 입력 B(2~3개월)의 약 2.5~3배다.

### 5.2 다른 부분과 이유

| 차이 | 이유 |
|---|---|
| 1본당 공수가 입력 B 쪽이 3~7배 작다 | 입력 B의 100본 / 2~3개월에서 본 전환 구간(45%)을 개발자 3명이 맡으면 1본당 약 0.4~0.9인일이다 [가정: 한 달 21일, 개발자 2~3명]. 이 PoC는 1본마다 **원본과 바이트 일치 증명**과 경계 데이터 설계를 합격 조건으로 두어 A 등급도 1~2인일로 잡았다. "AI 초안 70%"는 코드 작성 시간을 줄이지만, 이 PoC의 실측으로는 코드 변환이 이미 빠르고(구문군 보강·1본 검증 반나절, `planning.md` 2.3) 기간을 정하는 것은 기준 출력 확보·테스트 데이터·병행 운영이다(가설 H4) |
| 병행 운영 위치 | 입력 B는 병행 검증을 본 전환과 같은 45%에 넣는다. 이 PoC는 월말·분기말 주기를 최소 1회 거치는 병행 운영 1~3개월을 따로 더한다. 은행 배치는 월말 주기를 건너뛸 수 없다 [가정] |
| 기준 출력 확보 | 이 PoC는 메인프레임 테스트 입력·출력 반입(P2, 4~8주 + 고객 환경 접근)을 고객 납품의 전제로 본다. 입력 B에는 이 항목이 없다 |
| 프로그램 수만으로 규모를 잼 | 입력 B는 본수 기준이다. 이 PoC는 줄 수·DB2 비중·CICS 여부·막힘 구문군으로 등급을 나눈다. CardDemo 실측에서 배치 12본 중 3본(25%)이 등급 F(플랫폼 종속·원본 결함)였다(`docs/product/measurements.md`). 이런 프로그램은 공수보다 외부 의존(메인프레임 기준 비교, 원본 담당자 확인)이 기간을 정한다 |
| 큰 규모의 상한 | 입력 B의 3,000본 12~24개월은 국내 은행 차세대 사례(26~45개월, `planning.md` §3)보다 짧다. 자동 변환이 이 기간을 줄인다는 근거는 아직 없다 |
| 같은 점 | 파일럿을 Leaf 20~30본으로 먼저 돌리는 구조는 이 PoC의 S1→S2 순서와 같다. 기반 구축 20%는 이 PoC의 플랫폼 보강(P1~P6)에 해당한다 |

판단: 입력 B의 기간은 "AI가 코드를 빨리 쓴다"는 전제에서 나온 값이고, 이 PoC의 기간은 "원본과 같다는 증명과 병행 운영"이 길다는 전제에서 나온 값이다. 어느 쪽이 맞는지는 S1·S2 파일럿에서 작업 시간을 단계별로 기록해 판정한다(`planning.md` H4: 변환·보강이 전체의 30% 이하인지). 그 전까지 고객 견적에는 이 PoC의 범위를 쓰고, 입력 B는 "AI 초안이 검증까지 통과할 때의 하한"으로 둔다. [가정]

## 6. 폐쇄망 반입 파이프라인 체크리스트

망 밖 준비 PC(인터넷 연결)에서 받고, 검사하고, 반입 매체로 옮겨, 망 안 저장소에 올린다. 각 단계의 기록은 콘솔 감사 기록과 같은 형식(누가·언제·무엇·SHA-256)으로 남긴다 [가정].

### 6.1 공통

- [ ] 반입 목록: 이름·버전·출처 URL·라이선스·SHA-256·크기를 한 표로 만든다.
- [ ] 출처가 공식 배포처인지 확인한다(모델은 공식 조직의 저장소, 이미지는 공식 레지스트리).
- [ ] 받은 파일의 해시를 배포처가 공개한 값과 대조한다(공개 값이 없으면 받은 시점의 해시를 기록).
- [ ] 악성코드 검사, 라이선스 검토(상용 사용·재배포 조건), 취약점 검사(이미지·jar).
- [ ] 반입 매체 반출 승인 → 망 안에서 해시 재확인 → 저장소 등록 → 반입 기록 보관.
- [ ] 갱신 주기: 보안 패치 반입 주기와 담당을 정한다(망 안에서는 자동 갱신이 안 된다).
- [ ] 긴급 패치 경로: 정기 주기를 기다리지 않는 긴급 반입 절차를 정한다. 반입 전까지 쓸 완화 조치를 적용하는 절차도 함께 정한다. 예: 2026-11-17 OpenJDK 권고 CVE-2026-114938(JDK 17·21·25·27)은 다음 날 수정 빌드가 나왔다. 반입 전까지는 JVM 옵션 `-XX:-UseBASE64Intrinsics`로 완화한다([jdk-version.md](jdk-version.md) §2.4).
- [ ] 서버 CPU 기종(예: AVX-512 지원 여부)을 반입 목록에 적어 둔다. 권고가 특정 CPU 기능에만 해당할 때 영향 여부를 바로 판단할 수 있다.

### 6.2 모델 가중치

- [ ] 모델 카드·`config.json`·토크나이저·라이선스 파일까지 함께 받는다(가중치만 받으면 서빙 설정을 확인할 수 없다).
- [ ] 정밀도별 묶음을 정한다: FP16/BF16 원본, 공식 양자화본(AWQ·GPTQ·FP8·GGUF 중 서빙 엔진이 쓰는 것). 크기는 §2.2.
- [ ] 서빙 엔진 버전과 모델의 호환을 망 밖에서 먼저 확인한다(긴 컨텍스트 설정·양자화 커널은 버전마다 다르다).
- [ ] Ollama를 쓰면 GGUF 파일과 Modelfile(`FROM ./파일.gguf`)로 망 안에서 등록한다(§2.4).
- [ ] 평가 세트(이 PoC의 동등성 증명 9본, [closed-network-ax.md](closed-network-ax.md) §3)를 함께 반입해 망 안에서 같은 점수가 나오는지 확인한다.

### 6.3 Docker 이미지

- [ ] 서빙 엔진(vLLM 등), Neo4j, 오라클(이 저장소의 `docker/Dockerfile` → `c2j-gnucobol:3`) 이미지를 망 밖에서 빌드·받아 `docker save` 묶음으로 만든다. 오라클 이미지는 빌드 중 `apt-get`으로 패키지를 받으므로 **망 안에서는 다시 빌드할 수 없다**.
- [ ] 이미지 다이제스트(sha256)를 기록하고 망 안 레지스트리에 같은 다이제스트로 올렸는지 확인한다.
- [ ] GPU 이미지는 망 안 서버의 NVIDIA 드라이버·CUDA 버전과 맞는지 확인한다(드라이버는 이미지 밖, 호스트에 설치).
- [ ] 베이스 이미지 취약점 검사 결과를 반입 기록에 붙인다.

### 6.4 Neo4j

- [ ] Community Edition은 GPLv3다. 사내 사용은 가능하나 수정·배포 조건을 법무와 확인한다.
- [ ] 오프라인 설치: Debian 패키지는 `apt` 대신 받은 `.deb`를 `dpkg`로 설치하며, 이때 Java·Cypher Shell 같은 의존성을 따로 받아야 한다(공식 Operations Manual의 오프라인 설치 안내). tar 묶음이나 Docker 이미지로 반입해도 된다.
- [ ] 쓰는 플러그인(APOC 등)과 버전을 Neo4j 버전에 맞춰 함께 반입한다.
- [ ] 그래프 적재 스크립트(`graph.cypher`, `load-csv.cypher`)가 망 안 버전에서 그대로 도는지 확인한다.

### 6.5 Maven/Nexus

- [ ] 이 PoC 자체는 Maven/Gradle 없이 JDK 21 `javac`로 빌드하고 외부 jar는 JUnit 콘솔 1개다(`scripts/build.sh`, `vendor/`). 반입물은 JDK 배포본과 이 jar뿐이다.
- [ ] Spring Boot·Batch 골격(산출물 3)부터는 의존성 트리가 커진다. 망 밖에서 `dependency:go-offline` 같은 방식으로 받은 저장소를 통째로 반입하거나, 망 안 Nexus에 올린다.
- [ ] Nexus Repository **Community Edition에는 사용량 한도가 있다**: 3.87.0부터 전체 컴포넌트 40,000개, 하루 요청 100,000건. 둘 중 하나를 넘으면 새 컴포넌트 추가가 멈춘다. 여러 팀이 같이 쓰면 Pro 라이선스나 다른 저장소를 검토한다.
- [ ] 반입한 아티팩트의 체크섬·서명(`.asc`)을 확인한다.
- [ ] 파서·분석 도구(이 저장소의 `converter/`, 그 밖의 COBOL 파서)와 Python 런타임(하네스 데이터 생성기)도 같은 목록에 넣는다.

### 6.6 출처 (확인일 2026-12-07)

- Neo4j 라이선스: https://neo4j.com/legal-terms/ , https://neo4j.com/open-source-project/
- Neo4j 오프라인 설치(Debian): https://neo4j.com/docs/operations-manual/current/installation/linux/debian/ , tar 설치: https://neo4j.com/docs/operations-manual/current/installation/linux/tarball/
- Nexus Repository 3.87.0 릴리스 노트(Community Edition 한도): https://help.sonatype.com/en/sonatype-nexus-repository-3-87-0-release-notes.html , Usage Center: https://help.sonatype.com/en/usage-center.html

## 7. 확인하지 못한 것

- GPU에서 실제로 모델을 띄워 재 본 값이 없다. §2의 메모리 계산은 공식 설정값으로 한 산수다.
- Spring Batch 6.1 정식판 여부, 바이트 고정 길이 레코드용 공식 리더 유무.
- 입력 B의 기간·인력 표와 "AI 초안 70%"의 출처. 입력으로만 받았다.
