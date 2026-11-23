# Open Questions — 결정 기록

> 상위 문서끼리 충돌하거나 결정이 필요한 항목을 여기에 남긴다.
> **임의로 해결하지 않는다.** 기록하고 담당자에게 결정을 요청한다.
>
> 최초 작성: 2026-09-08 · 최종 갱신: 2026-09-14 (OQ-020 RESOLVED · OQ-021 신설 · OQ-022 신설 후 BE-023 으로 RESOLVED · OQ-026~030 신설 · OQ-031 신설 · OQ-032 신설 · OQ-033 신설 후 BE-023 으로 RESOLVED · OQ-034 신설 · OQ-035 신설 · OQ-036 신설 · OQ-037 신설 · OQ-038 신설 · OQ-039 신설 · OQ-040 신설 · OQ-041 신설 후 BE-032 로 RESOLVED · **OQ-042 신설(2026-09-14, BE-033)** · OQ-031·OQ-036 에 BE-033 범위 축소 기록)
>
> **OQ-026~030 은 원래 021~025 였다.** 227(Seed/Backtest)이 같은 번호를 쓰고 있어 2026-09-10 에 재번호했다. 그쪽 참조가 생성기(`infra/seed/tools/generate_seed.py`)와 데이터 파일(`scenario-inputs.json` 의 `openQuestion`)에 박혀 있어, 옮기면 seed 재생성이 필요하다. 내 참조는 전부 평문이라 **비켜 준 쪽이 내 쪽**이다.
>
> **OQ-031 은 처음엔 이 문서를 안 보고 026 으로 썼다가 재번호했다.** BE-021(268) 작업 중 이 문서의 다른 브랜치 참조를 확인하지 않고 "다음 번호"만 세어 026 을 붙였는데, 그 번호는 이미 위 재번호로 AI 계열(`AI-14`)이 쓰고 있었다. 아래 "갱신 규칙"의 교차 브랜치 확인 절차를 따르지 않은 대가라 여기 남긴다.

## 이 문서를 읽는 방법

| 상태 | 의미 | 구현해도 되나 |
|---|---|---|
| `OPEN` | 담당자 결정이 필요하다 | **아니오.** 우회 설계로 진행하고 결정 후 붙인다 |
| `PROVISIONAL` | 판단은 했으나 확정이 아니다 | **조건부.** 추천안대로 진행해도 되지만 확정 사실로 인용하지 않는다 |
| `RESOLVED` | 확정됐다. 근거와 반영 위치가 적혀 있다 | 예 |

> **`PROVISIONAL`을 확정으로 읽지 않는다.** 팀 전원이 AI 도구로 작업하므로, 잠정 판단이
> 문서에 있다는 사실만으로 사실이 되어버리는 것을 막아야 한다. 상태 표기를 먼저 본다.

## OQ-001 ~ OQ-010 은 어디에 있는가

2026-08-27 ~ 09-07 사이의 결정 10건은 `.claude/harness/open-questions.md`에 있고,
**그 디렉터리는 `.gitignore` 대상이라 저장소에 없다** (`docs/harness/README.md` 참조).

결정 *내용* 자체는 아래 문서에 이미 반영돼 있어 정보 손실은 없다.

| OQ | 결정 | 반영 위치 |
|---|---|---|
| 001 | 서비스명은 `앞서가게` (`LocalFlow`는 이전 명칭) | 전 문서 |
| 002 | 서비스 6개 · Auth 별도 분리 | `CURRENT_STATE.md` §서비스 경계 |
| 004·009 | Kafka Topic 6개 (작업 큐 3 + 도메인 이벤트 3) | `event-contract.md` §2 |
| 005 | In-app Alert = P0, FCM Push = Stretch | `FR-ALERT-009` |
| 006 | 탐색 후보 상한 기본 100 / 하드 1,000 | `NFR-013`, 기획서 §39 |
| 007 | 상시 11 컨테이너 · EC2 16GB | `EC2-배포-런북.md` §1-1 |
| 008 | GitLab Container Registry 미존재 → EC2 빌드 + SHA 태깅 | `infra/build-images.sh` |
| 010 | 같은 스키마를 배포 단위 2개가 공유하는 조건 4개 | `schema-ownership.md` |

**판단 근거와 대안 비교는 하네스 파일에만 남는다.** 그 근거가 필요하면 담당자에게 요청한다.

---

## OQ-011 — AI 질의응답의 서빙 주체와 대화 저장

**상태**: `RESOLVED` (2026-09-08, 사용자 결정)

### 문제

`AI-10~13`의 담당 서비스가 세 문서에서 달랐다.

| 문서 | 표기 |
|---|---|
| `api-spec/endpoints/ai.md` | `담당 서비스: AI Orchestrator` |
| `schema-ownership.md` | `simulation.ai_conversation` 등 4테이블을 Simulation 소유로 배분 |
| `environment/AI-경계-가이드.md` §1 | "AI Orchestrator는 … 전용 저장소를 제공한다" |

AI Service는 스키마도 DB 계정도 갖지 않는다 (CLAUDE.md §6·§7, `03-roles.sh`의 계정 4개).
**대화를 저장할 수단이 없으므로 앞의 두 표기가 틀렸다.**

### 결정 1 — `AI-11`·`AI-14`는 Simulation Service가 서빙한다

AI Service는 LLM 호출·프롬프트·구조화 응답만 담당한다. 게이트·검증·조립은 Simulation에 있다.

근거 — 데이터 소유자만 (1) 권한을 판정하고 (2) 자기 스키마를 읽고 (3) **AI가 만든 숫자를
Engine 값과 대조**할 수 있다 (`FR-AI-010`, 제1원칙). 중앙 AI 게이트웨이를 두면 그 검증이
불가능해지고, 마스킹 관문(AI 경계 가이드 §4)도 우회된다.

### 결정 2 — 대화 내역을 서버에 저장하지 않는다

`FR-AI-021`·`BR-044`를 개정했다. 대화는 화면 세션 동안만 유지되고 새로고침·이탈 시 사라진다.

따라온 계약 변경:

| 대상 | 변경 |
|---|---|
| `AI-11` | `202` + Job → **동기 `200`**. 경로 `.../ai/questions` |
| `AI-14` | **신설** — 질의 가능 범위 조회 (`GET .../ai/context`) |
| `AI-10`·`AI-12`·`AI-13` | **`DEPRECATED`** |
| `AI_ANSWER` Job 유형 · `resultRef.type=AI_MESSAGE` | 삭제 |
| `AI_ANSWER_ALREADY_RUNNING` · `AI_CONVERSATION_EXPIRED` | 삭제 |
| ERD | `ai_conversation`·`ai_message`·`ai_answer_job`·`ai_answer_source` 제거 (물리 68 → 64) |

**Flyway Migration은 필요 없다** — 그 4테이블은 적용된 적이 없다.

### 남은 약점 (기록용)

Simulation 소유의 근거 3개 중 2개가 이 결정으로 사라졌다 (ERD 배분·"검증한 주체가 기록한다"·
Job 인프라 재사용). 남은 근거는 결과 설명·CFO·카드 설명이 모두 Simulation이라는 점이다.

**재검토 조건**: 챗봇 질문의 대부분이 금융 데이터만 쓰게 되면 소유를 Financial로 옮기는 편이 낫다.

**반영 위치**: `requirements/FR-AI.md`(FR-AI-021) · `requirements/BR.md`(BR-044) ·
`요구사항 정의서.md` · `api-spec/endpoints/{ai,job}.md` · `api-spec/common.md` ·
`environment/{AI-경계-가이드,API-공통규약}.md` · `ERD.sql` · `schema-ownership.md` ·
Spec `specs/2026-09-08-ai-tool-gateway.md` E1·E2·E7

---

## OQ-012 — Internal REST 계약을 담을 자리가 없었다

**상태**: `RESOLVED` (2026-09-09, 사용자 결정 — A안)

### 문제였던 것

`docs/api-spec/**`에 `/internal` 경로가 **0건**이었다. 등록 API 124건이 전부 사용자용인데, 아키텍처는 Internal REST를 요구한다 (CLAUDE.md §5·§6). 코드에도 `ApiPaths.INTERNAL`이 있었다.

네 개 경계가 전부 여기서 막혀 있었다.

| 호출 | 막힌 것 |
|---|---|
| Gateway → Auth | Ownership 실배선 (`NFR-011`) |
| Gateway → Notification | `SCR-14`·`SCR-15` |
| Simulation → Financial | 챗봇의 금융 질문 (`STORE_FINANCIAL_READ`) |
| 소유 서비스 → AI Service | **모든 AI 기능.** 문장 생성 자체 |

`S15P21A308-340`의 Tool 2종이 `CAPABILITY_NOT_INTEGRATED`로 멈춰 있던 실제 이유가 이것이다. `BE-018`이 미완인 것이 아니라 **부를 계약의 종류 자체가 정의된 적이 없었다.**

### 결정 — `docs/api-spec/internal/` 신설

```
docs/api-spec/internal/
├── README.md        # 네 개 경계 · ID 체계 (AUTH-I / FIN-I / NOTI-I / AI-I)
├── auth.md          # 골격만 — 최주연
├── financial.md     # FIN-I01 Twin Snapshot · FIN-I02 금융 Safe Context
├── notification.md  # 골격만 — Notification 담당 · 박재명
└── ai.md            # AI-I01 Tool 제안 · AI-I02 문장 생성 · AI-I03 구조화
```

**`endpoints/`와 나눈 이유**

1. **인증 방식이 애초에 다르다.** 공개 API는 사용자 JWT, 내부는 Gateway가 판정한 문맥을 신뢰한다. 같은 파일에 섞으면 리뷰어가 "이건 누가 부르는가"를 매번 다시 판단해야 한다
2. **개수 체계가 오염된다.** 124/110/14는 프런트가 소비하는 계약의 수다. `validate-contracts.cjs`가 `## [XX-NN]` 헤딩을 세므로 같은 파일에 넣으면 검증기·`API_WORK_ASSIGNMENT.md`·`CURRENT_STATE.md`가 뜻하는 바가 달라진다

**검증**: 신설 후 `validate-contracts.cjs` → API `124` / 활성 `110` 유지. 개수가 오염되지 않았다.

### 골격만 남긴 두 파일

`auth.md`·`notification.md`는 **소비자(Gateway)가 무엇을 필요로 하는지만** 적었다. `core`·`notification` 스키마 소유자가 실제 계약을 채운다.

Auth를 제가 정하지 않은 이유가 특히 중요하다 — 권한 모델을 잘못 추측하면 그 어긋남이 인증 경로에 생기고, **fail-closed로 전체가 막힌다.**

**반영 위치**: `api-spec/internal/**`(신설) · `api-spec/common.md` §13(호출 규약) · `api-spec/README.md`(디렉터리 구성) · `.env.example`(Base URL 4개)

---

## OQ-013 — 서비스 간 사용자·사업장 문맥 전달

**상태**: `RESOLVED` (2026-09-09, A안 — 헤더. 신뢰 경계는 네트워크 격리)

### 결정

Gateway가 Ownership을 판정하고 **헤더로 넘긴다.** 도메인 서비스는 그 값을 신뢰한다.

```
X-User-Id · X-Business-Id · X-Store-Id · X-Request-Id · X-Internal-Caller
```

JWT를 그대로 전달하지 않는다 (B안 기각) — Gateway 로컬 검증(RS256 공개키)의 이점이 사라지고 인증이 이중화된다.

### 서명 토큰(C안)을 쓰지 않은 이유

**배포 상태를 확인해 판단했다.**

```
docker-compose.prod.yml — ports 를 선언하는 서비스는 nginx(80/443) 하나뿐이다.
앱 서비스 6개 전부 ports 없음 → docker 네트워크 안에서만 닿는다.
```

`NFR-009`·`NFR-010`이 요구하는 private 격리가 **배포로 실제 강제되고 있다.**

헤더를 위조하려면 먼저 그 네트워크 안에 들어와야 하고, 그 지점이면 PostgreSQL에도 직접 닿는다 (DB 비밀번호는 컨테이너 env에 있다). **서명 토큰을 추가해도 신뢰 경계가 실질적으로 바뀌지 않는데**, 오설정 시 전면 `401`이 되는 실패 모드가 새로 생긴다.

### 유지돼야 하는 두 조건

1. 내부 서비스는 **공개 포트를 갖지 않는다**
2. 도메인 서비스는 **필수 헤더가 없으면 거절한다** (fail-closed → `401`)

### 승급 조건 — 하나라도 생기면 서명 토큰으로 바꾼다

- 내부 서비스가 서로 다른 호스트·서브넷으로 흩어진다 (수평 확장으로 EC2가 늘 때)
- 내부 서비스가 공개 포트를 갖게 된다
- 팀 외부 시스템이 `/internal`을 부르게 된다

**이 조건을 문서에 못박아 둔 것이 이 결정의 핵심이다.** 지금 안 만드는 것이 아니라, 언제 만들어야 하는지를 정해 둔 것이다.

### 이미 반영된 것

`AiRequestContext`는 **HTTP를 모르는 값 타입**으로 만들어 뒀다 (`S15P21A308-340`·`-409`). 헤더 해석기만 붙이면 되고 Guard·서비스 로직은 손대지 않는다.

**반영 위치**: `api-spec/common.md` §13.2 · `.env.example`

---

## OQ-014 — `twinVersion`이 두 서비스에서 다른 값을 가리켰다

**상태**: `RESOLVED` (2026-09-09, B안 — 값 복사)

### 문제였던 것

`financial.financial_twin_version`에 두 값이 있다.

```
twin_version_id  BIGINT   내부 PK
version_no       BIGINT   버전 번호
```

계약(`TWIN-03`·`AI-11`·`AI-15`)의 `twinVersion`은 **번호**를 뜻하는데, `simulation.simulation_run`은 `twin_version_id` **하나만** 저장한다. Simulation은 `financial` 스키마를 읽을 수 없어 변환 수단이 없었다 (CLAUDE.md §6). **계약과 어긋난 쪽은 simulation이다.**

### 결정 — Twin Snapshot이 두 값을 함께 주고, Simulation이 둘 다 저장한다

`FIN-I01` 응답에 `twinVersionId`와 `versionNo`를 모두 담는다. `simulation_run`에 `twin_version_no BIGINT` 컬럼을 추가한다.

**A안(번호→id 조회 API 추가)을 택하지 않은 이유**: 챗봇 `AI-11`의 40초 예산 경로에 **실패 가능한 네트워크 호출을 하나 더** 얹는다. Snapshot에 두 값을 실으면 추가 호출이 0이다.

**C안(계약을 `twin_version_id`로 통일)을 택하지 않은 이유**: `TWIN-03`의 경로 변수 의미가 바뀐다. 이미 공유된 계약이고, 내부 PK를 URL에 노출하는 것도 좋지 않다.

**B안이 기존 관례와 같다** — `V1__init_simulation.sql:339`이 이미 정해 뒀다.

> 스키마를 넘는 참조(business_id, twin_version_id 등)는 값 복사로 둔다.

`1 SimulationRun = 1 Financial Twin Snapshot`이므로 (CLAUDE.md §6) Run은 이미 한 버전을 고정한다. 그 번호를 함께 적어 두는 것이 자연스럽다.

### 남은 작업 — Migration은 제가 쓰지 않았다

`simulation` 스키마는 **최태선 소유**다. 적용된 `V1`~`V4`는 수정하지 않고 새 버전으로 쌓는다.

```sql
-- V5__simulation_run_twin_version_no.sql (예시. 최태선이 확정)
ALTER TABLE simulation.simulation_run ADD COLUMN twin_version_no BIGINT;
COMMENT ON COLUMN simulation.simulation_run.twin_version_no
  IS 'OQ-014 계약(TWIN-03·AI-11·AI-15)의 twinVersion 은 번호다. 값 복사로 둔다';
```

`scenario_version.base_twin_version_id`도 같은 판단이 필요하다.

**반영 위치**: `api-spec/internal/financial.md` `FIN-I01` · Spec `2026-09-08-ai-tool-gateway.md` E6 · `2026-09-08-diagnostics-summary-ai.md` E4

---

## OQ-015 — AI Service 오케스트레이션 방식과 게이트 복제

**상태**: `RESOLVED` (2026-09-09)

### 결정 1 — 게이트는 소유 서비스마다 둔다 (기존 결정 유지)

Tool Gateway는 데이터 소유 서비스 내부 컴포넌트다. `S15P21A308-404`에서 `simulation` → `financial`로 기계 20개 파일을 복제했다 (`package` 선언만 다르다).

`ArchUnit`이 크로스 서비스 import를 막고, 공유 라이브러리 모듈이 없으며, 이 저장소가 `PublicId`·`ErrorCode`·`BusinessException`·`RequestIdFilter`를 5개 서비스에 각각 두는 관례와 같다.

복제 정합은 `docs/reviews/tools/validate-ai-contract-parity.cjs`가 검사한다. **세 번째 복제가 생기면 다시 판단한다.**

### 결정 2 — AI Service는 무상태 조언자다. 루프는 항상 소유 서비스가 돌린다

```
소유 서비스 → AI Service ①   "어떤 Tool 이 필요해?"    → Tool 제안 (AI-I01)
소유 서비스   Tool Gateway 로 검증·거절·실행           → Tool 결과
소유 서비스 → AI Service ②   "이 결과로 답 만들어"     → 문장 초안 (AI-I02)
소유 서비스   교차검증 → 불일치면 폐기
```

**챗봇은 N=2회, AI CFO 탐색(`AI-08`)은 상한까지 N회.** 호출 횟수만 다르고 구조는 같다.

| 이유 | 근거 |
|---|---|
| AI Service가 루프를 소유하면 **턴 간 상태를 들어야 한다.** 스키마도 DB 계정도 없고, 인메모리에 두면 Simulation A/B 수평 확장에서 깨진다 | CLAUDE.md §5·§6 |
| **탐색 상한은 숫자 판정이다.** 후보 100/하드 1,000을 AI가 정하면 안 된다 | 제1원칙, `NFR-013` |
| **LLM은 Tool을 선택할 수 있으나 실행 권한을 갖지 않는다.** AI Service가 Tool Gateway를 부르면 그 요청에 `businessId`가 실려야 하고, AI Service가 주장하는 값을 신뢰할 수 없다 | CLAUDE.md §7 |
| **생성자와 검증자가 분리된다.** 교차검증을 소유 서비스가 하므로 AI가 자기 응답을 검증하지 않는다 | `FR-AI-010` |
| `AI-08`은 이미 `202` + Job이다. **Job 워커가 루프의 자연스러운 주인이다** | `AI-08`, `JOB-01~04` |

### LangGraph를 쓸 수 있는 범위

**단일 호출 안에서만** 쓴다 — 프롬프트 체이닝, 구조화 출력 재시도, 조건부 분기, 상한 있는 재생성 루프. `FR-AI-009`의 "불일치 응답 폐기·재생성"이 그 지점이다.

**Tool 실행은 절대 하지 않는다.** LangGraph 노드에서 HTTP로 Tool Gateway나 DB를 부르지 않는다.

### Grant 토큰은 만들지 않는다

LangGraph가 Tool을 직접 부르는 구조라면 불투명 Grant 토큰이 필요했다. **이 결정으로 필요가 사라졌다** — AI Service는 범위를 알 필요가 없다. `OQ-013`도 그만큼 단순해졌다.

**반영 위치**: `api-spec/internal/ai.md`(§AI Service의 위치) · Spec `2026-09-08-ai-tool-gateway.md` E1

---

## OQ-016 — AI 장애 시 `503`인가 `200` + `UNAVAILABLE`인가

**상태**: `RESOLVED` (2026-09-09, 사용자 결정 — `200` + `UNAVAILABLE`)

### 문제였던 것

`AI-15` 명세 §4가 스스로 미결정을 남겼고, §7 검증 항목 두 개가 서로 충돌했다.

| 검증 항목 | 함의 |
|---|---|
| "AI 장애 시에도 수치·차트·탭 이동이 동작한다" | `200` + `UNAVAILABLE` |
| "응답 예산 초과 시 `503` + `Retry-After`이며 `504`가 아니다" | `503` |

### 결정

| 상황 | 응답 | 이유 |
|---|---|---|
| LLM 실패·타임아웃을 **예산 안에서 감지** | **`200` + `UNAVAILABLE` + 조회한 수치** | **수치는 이미 조회를 마쳤다.** 화면을 막을 이유가 없다 (`FR-AI-013`) |
| Twin 조회 실패 | `409 TWIN_NOT_READY` | 돌려줄 근거 자체가 없다 |
| **전체 응답 예산 초과** | `503` + `Retry-After` | 상태를 알 수 없다. 클라이언트가 재시도해야 한다 |

**`503`은 서버가 예산 안에 응답 자체를 만들 수 없을 때만이다.** 정책 선택이 아니라 전송 층의 현실이다. 검증 항목 두 개는 서로 다른 상황을 말하고 있었다.

### 프런트에 미치는 영향

**AI 장애를 오류 처리로 다루지 않는다.** `summaryStatus`·`answerStatus` 세 값(`VERIFIED`/`DISCARDED`/`UNAVAILABLE`)을 모두 **정상 응답 분기**로 그린다. `503` 처리는 예산 초과에만 남는다.

`AI-11`과 `AI-15`에 **같은 판정**을 적용했다 — 두 API가 다르게 동작하면 프런트가 분기를 두 벌 만들어야 한다.

`AI_RATE_LIMITED`(429)는 공통 `RATE_LIMITED`와 다르게 다룬다 — AI 영역만 막고 수치·차트 조회는 계속된다.

### 이미 구현돼 있다

`S15P21A308-409`의 `DiagnosticsSummaryService`가 이 판정대로 동작한다. `SummaryGenerator` 실패·타임아웃·빈 응답·**미연동**을 모두 `UNAVAILABLE` + `metrics`로 처리하고 테스트로 잠갔다.

**반영 위치**: `api-spec/endpoints/ai.md` `AI-11` §4·§7 · `AI-15` §4·§7 · `api-spec/internal/ai.md` `AI-I02` §6 · Spec `2026-09-09-diagnostics-summary-assembly.md` 설계 6

---

## OQ-017 — `simulation_job` 이 두 ID 체계 사이에 걸쳐 있다

**상태**: `RESOLVED` (2026-09-09) — 최태선 결정

### 결정

**`public_id VARCHAR(40)` 하나로 통일한다.** `public_job_id`(UUID)와 그 UNIQUE 제약을 제거했다.

| 항목 | 결정 | 근거 |
|---|---|---|
| 공개 jobId | `job_{ULID}` | `docs/api-spec/common.md` §5 접두어 표가 `job_` 을 "비동기 Job" 으로 정의한다. Job 만 UUID 로 남으면 다른 자원과 모양이 다르다 |
| 발급 주체 | Simulation (접수 commit 시점) | OQ-012. Gateway 는 받은 값을 그대로 돌려준다 |
| `operation_scope` | `VARCHAR(30) NOT NULL`, DEFAULT 제거 | `SimulationJobIntake` 가 `jobType.operationScope()` 로 항상 채운다. 상수가 들어가면 `simulation_job_intake_uq` 가 operation 을 구분하지 못한다 |
| `request_hash` | CHECK 원래 방향 복원 | 접수가 canonical JSON 의 SHA-256 을 채운다. `FR-JOB-006` 의 "같은 키·다른 본문" 보호가 이제 실제로 동작한다 |
| `retry_of_job_id` | `VARCHAR(40)` | 원본의 `public_id` 를 가리키므로 같은 타입이어야 한다 |

`PublicId.Prefix.JOB` 은 `financial.sync_job` 과 접두어를 공유한다. 명세가 그렇게 정했으므로 따르되,
**ID 만으로 두 Job 을 구분할 수 없다.** 조회 경로가 서로 다르므로 실무상 문제는 없으나,
`sync_job` 에 엔티티가 붙을 때 같은 전환이 필요하다 — 김민서 확인 필요.

### 반영 위치

`backend/simulation-service/.../db/migration/V3__job_intake_identity_and_hash.sql` ·
`SimulationJob`·`SimulationJobIntake`·`SimulationJobQuery`·`SimulationJobCancel`·`SimulationJobRetry`·
`SimulationJobExecutor`·`SimulationJobRepository`·`InternalSimulationJobController` ·
`gateway-api` 의 `JobAcceptance`·`SimulationJobAcceptor` ·
5개 서비스 `PublicId.Prefix.JOB` 주석 · `docs/ERD.sql`

### 아래는 결정 전 기록이다



### 어떻게 드러났나

2026-09-09 Migration 을 `docs/ERD.sql` 기준으로 재생성하면서 **테스트가 잡아냈다.**
ERD 와 코드가 `simulation.simulation_job` 에서 서로 다른 설계를 갖고 있었다.

| | ID 컬럼 | 상태 |
|---|---|---|
| **ERD (목적지)** | `public_id VARCHAR(40)` — `{접두어}_{ULID}` 규약 | `PublicId.JOB("job_")` 이 이미 있다 |
| **코드 (현재)** | `public_job_id UUID` | `SimulationJob` 엔티티가 이 컬럼을 쓴다 |

ERD 주석이 전환 의도를 남겨 뒀다.

> `public_id` IS 'Public API의 불투명 jobId. **기존 UUID 데이터 이전은 별도 Migration 설계가 필요하다.**'

즉 ERD 작성자는 UUID → ULID 전환을 의도했고, 코드가 아직 따라오지 않았다.

### baseline 에 넣은 잠정 조치 3개

Migration 재생성은 **현재 코드에 적용 가능해야** 하므로, 세 곳을 전환 상태로 뒀다.
전부 `docs/ERD.sql` 에 같은 내용으로 반영해 두 산출물이 어긋나지 않게 했다.

| 대상 | 잠정 상태 | 목표 |
|---|---|---|
| `public_job_id UUID NOT NULL` | **추가했다.** ERD 에 없었으나 엔티티가 필수로 쓴다 | 전환 후 제거 |
| `public_id VARCHAR(40)` | **`NULL` 허용.** 엔티티가 값을 넣지 않는다 | backfill 후 `NOT NULL` |
| `operation_scope VARCHAR(100)` | **`DEFAULT 'UNSPECIFIED'`.** 엔티티가 이 컬럼을 모른다 | 접수 경로가 job_type 별 정규화 범위를 넣고 DEFAULT 제거 |

`simulation_job.public_id` 만 `NULL` 을 허용한다. **다른 테이블의 `public_id` 는 모두 `NOT NULL` 이다.**

### 되살려야 하는 제약 하나

```sql
-- 원래 의도 (ERD)
CHECK (idempotency_key IS NULL OR request_hash IS NOT NULL)

-- 현재 (뒤집어 걸었다)
CHECK (request_hash IS NULL OR idempotency_key IS NOT NULL)
```

접수 경로가 `request_hash` 를 채우지 않아 원래 방향으로는 모든 INSERT 가 실패한다.

**상수 `DEFAULT` 로 통과시키지 않았다.** `request_hash` 는 "같은 키로 다른 요청이 오는 것"을 잡는 장치인데, 상수를 넣으면 보호는 0인데 **보호가 있는 것처럼 보인다.** 그게 없는 것보다 위험하다.

지금 뒤집은 제약도 의미는 있다 — 해시는 키가 있을 때만 뜻이 있다. 다만 원래의 보호는 아니다.

### 지금 무엇이 약해져 있나

| 항목 | 영향 |
|---|---|
| `operation_scope` 가 상수 | 멱등 판정이 `(business_id, idempotency_key)` 로 동작한다. `simulation_job_intake_uq` 는 `(business_id, operation_scope, idempotency_key)` 이므로, **operation 별 구분이 없다** — 같은 키를 다른 operation 에 재사용할 수 없다 |
| `request_hash` 를 안 채움 | **같은 키로 다른 요청이 와도 잡지 못한다.** 클라이언트가 키를 재사용하며 payload 를 바꾸면 첫 요청의 결과를 돌려준다 (`409` 가 나가야 한다) |

두 번째가 실제 위험이다. `FR-JOB-006`(중복 접수 차단)이 의도한 보호의 일부가 비어 있다.

### 결정해야 할 것

1. **`public_job_id` → `public_id` 전환을 할 것인가, UUID 를 유지할 것인가**
   - 전환: `PublicId.JOB` 규약과 일치. 다른 모든 자원과 같은 모양. 엔티티·`SimulationJobIntake`·`SimulationJobQuery`·`SimulationJobRepository` 4개 파일과 Edge 의 발급 지점이 바뀐다
   - 유지: ERD 의 `public_id` 를 `simulation_job` 에서 제거. `AI-11`·`JOB-01~04` 응답의 `jobId` 모양이 다른 자원과 달라진다
2. **`operation_scope` 를 무엇으로 채울 것인가** — `job_type` 그대로? `job_type` + 대상 자원 식별자?
3. **`request_hash` 를 무엇의 해시로 할 것인가** — 이벤트 payload 전체? 멱등성에 영향을 주는 필드만?

3번이 가장 중요하다. 해시 범위가 좁으면 다른 요청을 같다고 판정하고, 넓으면 같은 요청을 다르다고 판정한다.

> **2·3번은 2026-09-09 승인된 [Simulation Job 상세 계약](api-spec/simulation-job-contract.md)이 답을 갖고 있다.**
> `operationScope`는 서버가 `jobType`에서 결정한다(`SIMULATION` / `OPTIMIZATION` / `REEVALUATION` / `BACKTEST`). 클라이언트 지정값은 신뢰하지 않는다.
> `requestHash`는 자원 ID·조건부 시나리오 버전·Twin 버전·작업 종류·계산 입력을 정규화해 서버가 계산하며, BACKTEST는 데이터 유형·Seed 버전·평가 기준 월·고정 9→3 계약을 포함한다. 추적 ID와 인증 토큰은 제외한다.
> 1번(`public_job_id` UUID ↔ `public_id` ULID)은 아직 결정되지 않았으므로 이 항목은 `OPEN`으로 둔다.

### 영향 범위

```
backend/simulation-service/.../run/domain/SimulationJob.java
backend/simulation-service/.../run/application/SimulationJobIntake.java
backend/simulation-service/.../run/application/SimulationJobQuery.java
backend/simulation-service/.../run/infrastructure/SimulationJobRepository.java
docs/ERD.sql (simulation_job 3개 컬럼 + 제약 1개)
backend/simulation-service/.../db/migration/V2__... (새 Migration)
```

`financial.sync_job` 이 **같은 구조를 갖고 있다** (`operation_scope` · `request_hash` · `sync_job_intake_uq`). 아직 엔티티가 없어 문제가 드러나지 않았지만, 붙는 순간 같은 벽에 부딪힌다. 함께 정하는 편이 낫다.

**결정 필요**: 최태선(`simulation_job`·`JOB-01~04`) · 김민서(`sync_job`) · 박재명(멱등성 공통 규약)

**반영 위치**: `docs/ERD.sql`(잠정 조치 3개 + 제약 1개, 각 주석에 `OQ-017` 명시) · 4개 서비스 `V1__init_*.sql`

---

## OQ-018 — Job 진행률 백분율이 "필수"와 "추정 금지" 사이에 걸려 있었다

**상태**: `RESOLVED` (2026-09-09) — 최태선 결정

### 무엇이 충돌했나

| 문서 | 내용 |
|---|---|
| `api-spec/endpoints/job.md` JOB-01·JOB-02 | `progress` = 진행률 0~100 **필수** |
| `requirements/FR-JOB.md` FR-JOB-004 · `api-spec/simulation-job-contract.md` | Simulation 계열은 **추정 백분율을 만들지 않는다.** 전체 수를 모르면 `totalCount`는 `null` |

Optimization은 후보를 생성하기 전에는 전체 후보 수를 모른다. 그 단계에서 백분율을 필수로 채우려면
근거 없는 숫자를 지어내야 한다. 사용자는 그 숫자를 실제 진행으로 읽는다.

### 결정

**백분율은 같은 단위의 `totalCount`를 알 때만 채운다. 모르면 `null`이고, 프론트는 처리 건수로 표시한다.**

- `progress`를 `필수 O` → `X(nullable)`로 완화한다
- 실제 진행 정보는 `phase` · `unit` · `processedCount` · `totalCount` · `updatedAt`으로 표현한다
- `unit`은 Simulation·재평가 `PERIOD`, Optimization `CANDIDATE`, 저장 `RESULT`
- 계약이 말하는 `stage`는 **새 필드가 아니라 기존 `phase` 필드**다. 같은 개념의 필드를 두 개 만들지 않는다
- 단계 기반 고정값(PREPARING 0 / CALCULATING 50 / SAVING 90)으로 채우는 안은 **채택하지 않았다.**
  화면은 그대로지만 사용자가 보는 숫자가 실제 진행과 무관해진다 — "추정 백분율 금지"를 화면에서만 되돌리는 것이다

### 반영 위치

`docs/api-spec/endpoints/job.md`(JOB-01·JOB-02 `progress`·`phase`·`unit`·`updatedAt`) ·
`docs/api-spec/simulation-job-contract.md` §JOB-01 진행 정보 ·
`docs/requirements/FR-JOB.md` FR-JOB-004 · `docs/요구사항 정의서.md` 통합표 ·
`docs/api-spec/endpoints/opt.md` OPT-01(`unit=CANDIDATE`) · `docs/api-spec/endpoints/res.md` RES-04

**프론트 영향**: `FE-020`은 `progress`가 `null`인 상태를 렌더링할 수 있어야 한다. 백분율 대신 "40개 후보 평가 중"처럼 처리 건수를 표시한다.

---

## OQ-019 — 재평가(`REEVALUATION`) 접수가 `scenario_version_id` 를 채울 수 없다

> **참고 — `V4__job_lifecycle_lease_retry_cancel.sql` 주석은 이 항목을 `OQ-018` 로 가리킨다.**
> V3 작성 시점에는 다음 번호가 018 이었고, 그 번호는 진행률 백분율 건(OQ-018)이 먼저 가져갔다.
> V3 는 이미 적용된 Migration 이라 주석을 고치면 checksum 이 바뀌어
> `validate-on-migrate: true` 에 걸린다. **고치지 않는다** — 이 각주로 대신한다.

**상태**: **`PARTIALLY RESOLVED`** — **접수 경로 채택으로 결정 1 해소 (2026-09-14 감사 확인)** · 워커 실행 경로만 남음 (BE-039)

> **2026-09-14 갱신.** 아래 "지금 상태"는 더 이상 사실이 아니다.
> **결정 1("접수 경로 vs 워커")은 `접수 경로`로 확정됐고 코드에 반영됐다** — `SimulationJobIntake.java:151`이 `scenarioVersions.historical(...).versionId()`로 `scenario_version_id`를 채우고, `V9__simulation_job_twin_version_no_rename.sql`이 `simulation_job_reevaluation_basis_ck`를 `twin_version_no` 기준으로 재생성했다. `SimulationJobWorkerTest.java:451`이 실제 intake를 통해 REEVALUATION Job을 접수해 dispatch까지 가는 것으로 CHECK 통과를 증명한다.
> **결정 2("누가 트리거하는가")도 해소됐다** — `RES-04`가 `USER_OPENED`·`USER_REQUESTED`(BE-039), `FINANCIAL_TWIN_UPDATED` Consumer가 `TWIN_UPDATED`(BE-041)로 갈렸다(`BR-048`·`FR-RES-021`).
> **남은 것은 워커 실행 경로 하나다** — `SimulationJobWorker.java:298`이 아직 `REEVALUATION`을 `ENGINE_EXECUTION_FAILED(retryable=false)`로 막는다. 이것이 **BE-039의 범위**이며 `OQ-047`로 이어진다.
> `V4` 주석의 옛 서술은 checksum 때문에 고치지 않는다 — 이 각주로 대신한다.

### 어떻게 드러났나

2026-09-09 OQ-017 을 해소하며 `V1` 의 제약을 확인하다 드러났다.

```sql
simulation_job_reevaluation_basis_ck
  CHECK (job_type <> 'REEVALUATION' OR
         (scenario_version_id IS NOT NULL AND twin_version_id IS NOT NULL
          AND engine_version IS NOT NULL))
```

세 값 중 둘은 채워졌다 — `twin_version_id` 는 접수가 받고(`BR-020`),
`engine_version` 은 이번에 엔티티에 추가해 `SimulationEngine.ENGINE_VERSION` 을 넣는다.

**`scenario_version_id` 만 채울 수 없다.** 접수가 받는 것은 공개 ID(`scenario_public_id`)와
버전 번호(`scenario_version_no`)이고, 이것을 내부 PK 로 해석하는 Scenario 도메인이 아직 없다.

### 지금 상태

`SimulationJobIntake.JobType` 에 `REEVALUATION` 이 선언돼 있지만 **아무도 호출하지 않는다.**
따라서 현재 동작에는 영향이 없다. 재평가 기능을 실제로 붙이는 순간 INSERT 가 이 제약에 막힌다.

### 제약을 약화하지 않은 이유

`scenario_version_id` 조건을 빼면 재평가 Job 이 접수는 되지만 **무엇을 재평가하는지 가리키지 못한다.**
`simulation_job_reevaluation_basis_uq`(같은 기준의 재평가 중복 방지)도 함께 무력해진다.
`request_hash` 때와 같은 판단이다 — 보호가 0 인데 있는 것처럼 보이는 편이 더 위험하다.

### 결정해야 할 것

1. 공개 시나리오 ID + 버전 번호 → `scenario_version_id` 해석을 **접수 경로에 둘 것인가, 워커에 둘 것인가**
   - 접수: 존재하지 않는 시나리오를 즉시 400/404 로 거른다. 대신 접수가 Scenario 조회에 의존한다
   - 워커: 접수 가용성이 유지된다. 대신 잘못된 시나리오가 `FAILED` 로만 드러난다
2. 재평가를 **누가 트리거하는가** — 사용자 요청인가, Twin 갱신 이벤트인가 (`trigger_type` 이 갈린다)

### 영향 범위

```
backend/simulation-service/.../run/application/SimulationJobIntake.java (REEVALUATION 접수 경로)
backend/simulation-service/.../run/domain/SimulationJob.java (scenarioVersionId 채움)
docs/api-spec/endpoints/sim.md · docs/api-spec/simulation-job-contract.md
```

**반영 위치**: `backend/simulation-service/.../db/migration/V4__job_lifecycle_lease_retry_cancel.sql` 주석에 이 항목을 명시했다

---

## OQ-020 — Simulation 이 최신 Twin 버전을 스스로 확인할 수 없다

**상태**: `RESOLVED` (2026-09-09, 고대영 — `AI-11` 계약 담당)

### 문제

`AI-11`(챗봇)은 요청마다 기준 Twin 버전을 고정해야 한다 (`FR-AI-014`). 그런데 **Simulation 은 그 값을 알 방법이 없다.**

| 경로 | 상태 |
|---|---|
| `financial` 스키마 직접 조회 | **금지** (CLAUDE.md §6) |
| `FIN-I01` Twin Snapshot | 계약상 `latest` 를 허용하지만(§1) **Twin Snapshot 전체**(반복 흐름·예정 흐름·잔액)를 돌려준다. 그리고 **제공자가 없다** — `financial/twin` 이 빈 패키지다 |
| `simulation.scenario_version.base_twin_version_id` | 내부 PK만 있고 **버전 번호가 없다** (`OQ-014` 와 같은 문제) |
| `FIN-I02` 응답의 `basis.versionNo` | 있지만 **조회를 해봐야 안다** — 조회 전에 고정할 수 없다 |

### 조치

1. **요청이 기준 버전을 주도록 했다.** `AI-11` 계약은 `expectedBasis`를 선택으로 두지만, 이 구현은 `expectedBasis.twinVersion`이 없으면 `400`이다. `AI-14`(질의 가능 범위)가 돌려준 `basis`를 그대로 넘기면 된다 — 계약이 그렇게 쓰도록 정의한다 (`AI-14` §5).

2. **조회 후에 확인한다.** `FIN-I02`가 돌려준 `basis.versionNo`가 고정한 값과 다르면 `409 VERSION_CONFLICT`다. 사용자 화면이 오래된 것이므로 새로고침을 유도한다.

이 조합이 **틀린 답을 만들지는 않는다.** 화면과 답변의 버전이 어긋나는 경우를 잡아내기 때문이다. 다만 두 가지가 남는다.

- 클라이언트가 버전을 주지 않으면 질문 자체가 안 된다 (계약상 선택 필드인데 필수가 됐다)
- 확인이 조회 뒤에 오므로, 어긋난 요청도 조회 비용을 한 번 쓴다

### 검토한 선택지

| 안 | 내용 | 판단 |
|---|---|---|
| A | `FIN-I01` 로 최신 버전을 묻는다 | **지금은 쓸 수 없다.** 계약은 `latest` 를 허용하지만(§1) **제공자가 없고**(`financial/twin` 이 빈 패키지, `TWIN-01~06` 김민서), 돌려주는 것이 Twin Snapshot 전체라 진입 화면이 쓰기에 무겁다 |
| B | `scenario_version.base_twin_version_no` Migration | **부분해.** 계획을 지정하지 않은 질문은 여전히 해결되지 않는다 |
| C | 요청이 기준 버전을 준다 — 계약에서 `expectedBasis`를 **필수**로 확정 | **채택** |

### 결정 — C. `expectedBasis.twinVersion` 을 필수로 한다

**서버가 고정할 수 없는 값을 선택 필드로 두면 "안 주면 무엇을 기준으로 답하는가"에 답이 없다.** 지금 구현이 이미 필수로 동작하므로, 계약을 그에 맞춰 코드–문서 불일치를 없앤다.

값의 출처는 이미 정해져 있다 — `AI-14`(질의 가능 범위)의 `basis`를 그대로 넘긴다. `AI-14` §5가 그렇게 쓰도록 정의한다.

**임의의 버전을 보내도 안전하다.** 범위는 헤더가 정하고(`OQ-013`), 조회 후 `FIN-I02`가 보고한 버전과 대조해 다르면 `409 VERSION_CONFLICT`다. 남의 데이터를 볼 수단이 되지 않는다.

**`FIN-I01` 이 구현돼도 이 결정은 바뀌지 않는다.** 그 계약이 돌려주는 것은 계산 입력용 Twin Snapshot 전체이고, 챗봇 요청마다 그것을 받을 이유가 없다. **최신 버전을 아는 주체는 화면이고, 그 값은 `AI-14` 가 준다.**

> [!NOTE]
> 2026-09-10 정정 — 이 항목의 초안은 `BR-020` 을 "서버가 최신을 해석하지 않는다"로 읽었다. **`BR-020` 은 그런 말을 하지 않는다** (원문: "장기 Job 은 시작 시점 Twin 버전으로 완료한다"). `FIN-I01` 은 계약상 `latest` 를 허용한다 (`api-spec/internal/financial.md` §1). 같은 오독이 `TwinSnapshotPort` javadoc 에도 있었고 함께 고쳤다. 결정 C 자체는 유효하다 — 근거만 사실로 바꿨다.

남은 개선 여지는 `409` 왕복뿐이다. 조회 전에 버전을 대조하려면 "최신 버전만 돌려주는" 계약이 따로 필요한데, 지금 그것을 만들 이유가 없다 — 어긋난 요청은 드물고(화면이 방금 `AI-14` 를 불렀다) 잘못된 답을 내지도 않는다.

> [!WARNING]
> **위 마지막 문단의 전제가 틀렸다** (2026-09-10 확인). `AI-14` 도 Simulation Service 소관이라 최신 Twin 버전을 스스로 알 수 없다. "최신 버전만 돌려주는 계약"은 선택적 최적화가 아니라 `AI-14` 의 **전제 조건**이며, `FIN-I04` 로 신설했다 — [`OQ-026`](#oq-026--ai-14-도-최신-twin-버전을-알-수-없다-oq-020-의-전제-오류).
>
> `expectedBasis.twinVersion` 을 필수로 한 결정(C)과 조회 후 `409 VERSION_CONFLICT` 로 대조하는 설계는 **그대로 유효하다.** 바뀐 것은 "그 값을 `AI-14` 가 어떻게 얻는가"뿐이다.

**반영 위치**: `docs/api-spec/endpoints/ai.md`(`AI-11` §1 요청 표 + 오류 표) · `docs/specs/2026-09-09-chatbot-answer-orchestration.md`(설계 9) · `backend/simulation-service/.../ai/chat/presentation/ChatQuestionRequest.java`


---

## OQ-026 — `AI-14` 도 최신 Twin 버전을 알 수 없다 (`OQ-020` 의 전제 오류)

**상태**: `RESOLVED` (2026-09-10, 고대영 — `AI-14` 계약 담당)

### 문제

`OQ-020` 은 `AI-11` 의 `expectedBasis.twinVersion` 을 필수로 확정하면서 그 값의 출처를 `AI-14`(질의 가능 범위 조회)로 지정했다. 그리고 이렇게 끝냈다.

> 조회 전에 버전을 대조하려면 "최신 버전만 돌려주는" 계약이 따로 필요한데, 지금 그것을 만들 이유가 없다

**이 문장은 `AI-14` 가 최신 버전을 이미 안다고 전제했다. 그 전제가 틀렸다.**

`AI-14` 도 Simulation Service 소관이고(`docs/api-spec/endpoints/ai.md` — "담당 서비스: Simulation Service"), Simulation 은 `financial` 스키마를 읽을 수 없다 (CLAUDE.md §6). `OQ-020` 이 검토한 경로가 그대로 다시 막힌다.

| 경로 | 상태 |
|---|---|
| `financial` 스키마 직접 조회 | **금지** (CLAUDE.md §6) |
| `FIN-I01` Twin Snapshot | 계약상 `latest` 를 허용한다(§1). 다만 **제공자가 없고**, 돌려주는 것이 반복 흐름·예정 흐름·잔액까지 담은 **계산 입력 전체**라 진입 화면용이 아니다 |
| `FIN-I02` 챗봇용 Safe Context | 버전을 돌려주지만 **월별 집계를 함께 계산한다.** 버전 하나 때문에 부르기엔 무겁고, `from`·`to` 를 억지로 지어내야 한다 |
| `FIN-I03` 진단 요약 | 25초 예산의 AI 호출까지 포함한다. 논외 |

두 번째 문제도 있다. `AI-14` 의 `basis.stale` 판정에는 **계획이 딛고 선 Twin 의 버전 번호**가 필요한데, `simulation.scenario_version.base_twin_version_id` 는 내부 PK 만 들고 있다 (`OQ-014` 와 같은 뿌리).

### 검토한 선택지

| 안 | 내용 | 판단 |
|---|---|---|
| A | `FIN-I02` 를 1개월 구간으로 불러 `basis` 만 꺼내 쓴다 | **채택하지 않음.** 쓰지도 않을 월별 집계를 매번 계산시킨다. 그리고 `from`·`to` 에 의미 없는 값을 넣어야 하는데, 그 값이 로그·감사에 남으면 "왜 이 기간을 조회했는가"가 설명되지 않는다 |
| B | `AI-14` 를 Financial Service 로 옮긴다 | **채택하지 않음.** `capabilities`·`suggestedQuestions`·계획 권한 판정은 전부 `simulation` 스키마와 Tool Registry 에 있다. 옮기면 Financial 이 시나리오를 알아야 한다 |
| C | `scenario_version` 에 `base_twin_version_no` 컬럼 추가 (Migration) | **부분해.** 계획을 지정하지 않은 경우의 최신 버전 문제는 그대로 남는다. `OQ-020` 의 B안과 같은 한계 |
| D | **경량 내부 계약 `FIN-I04` 신설** — 최신 확정 Twin 의 `version_no`·`as_of_at`, 그리고 지정한 `twin_version_id` 의 번호를 돌려준다 | **채택** |

### 결정 — D. `FIN-I04` 를 만든다

`OQ-020` 이 "만들 이유가 없다"고 판단한 것은 **`409` 왕복을 줄이는 최적화**로서였다. 그 판단은 그 맥락에서 옳았다. 하지만 지금 필요한 것은 최적화가 아니라 **`AI-14` 의 전제 조건**이다 — 이 계약이 없으면 챗봇 진입 자체가 불가능하다.

`FIN-I04` 는 **버전 번호와 시각만** 돌려준다. 금액을 하나도 담지 않아 `FIN-I01`(계산 입력)·`FIN-I02`(설명 근거)와 책임이 겹치지 않는다.

`versionId` 선택 파라미터로 PK → 번호 변환을 함께 제공해 `OQ-014` 의 잔여물을 해소한다. **`stale` 판정 자체는 Financial 이 하지 않는다** — Financial 은 시나리오를 모른다. 두 숫자를 주고 비교는 Simulation 이 한다.

### 함께 결정 — `basis.stale` 의 뜻

계약의 정의는 "최신 Twin 보다 오래됐는지"다. 그런데 `AI-14` 는 **항상 최신을 고정**하므로 글자 그대로 읽으면 이 필드는 언제나 `false` 이고, 계약 §4 의 프런트 처리("`stale=true` 이면 오래된 기준임을 표시하고 최신 기준으로 다시 조회")는 **도달할 수 없는 분기**가 된다.

의미가 성립하는 유일한 읽기는 `basis` 전체(Twin + Scenario)를 대상으로 보는 것이다.

```
stale = (scenarioId 를 지정했고) && (그 계획의 base twin version < 최신 twin version)
```

계획을 지정하지 않으면 `basis` 는 최신 Twin 그 자체이므로 `false` 다. 이 판정은 실제로 쓸모가 있다 — "이 계획의 숫자는 오래된 자료로 계산됐다"를 알리고 `RES-04` 재평가로 유도한다.

### 남는 한계 — `reasonCode` 에 맞는 값이 없다

`scenarioId` 를 지정하지 않아 `PLAN_RESULT_READ` 를 쓸 수 없을 때, 계약이 못박은 6개 값 중 "조회할 대상을 지정하지 않았다"에 해당하는 것이 없다. 가장 가까운 `NO_DATA_AVAILABLE` 을 쓴다.

**값을 늘리지 않는다.** 프런트가 모르는 코드를 받으면 안내 문구를 분기할 수 없다. 외부 상권 Adapter(`INF-001`)가 붙을 때 이 목록을 다시 본다.

**반영 위치**: `docs/api-spec/internal/financial.md`(`FIN-I04` 신설) · `docs/api-spec/internal/README.md`(목록) · `docs/api-spec/endpoints/ai.md`(`AI-14` §2 `stale`·`reasonCode` 매핑·오류표) · `docs/specs/2026-09-10-ai-query-context.md` · `OQ-020`(전제 정정 링크)

---

## OQ-027 — `AI-11` 이 `409 TWIN_NOT_READY` 를 반환할 수 없다 (계약 둘이 정면 충돌)

**상태**: `OPEN` — **김민서**(`FIN-I02` 제공자) · **고대영**(`AI-11` 계약) 공동 결정 필요

### 문제

같은 상황에 대해 두 계약이 반대를 규정한다.

| 문서 | 규정 |
|---|---|
| `api-spec/endpoints/ai.md` (`AI-11` 오류표) | `409 TWIN_NOT_READY` — "확정 Twin 이 없어 질의 근거를 고정할 수 없음" |
| Spec `2026-09-09-chatbot-answer-orchestration.md` E14 | "확정 Twin 없음 → `409 TWIN_NOT_READY`" |
| `api-spec/internal/financial.md` (`FIN-I02` §4) | **"`409`·타임아웃은 오류로 전달하지 않는다."** `409 TWIN_NOT_READY` → `UNAVAILABLE` + `NO_DATA_AVAILABLE` |

구현은 `FIN-I02` §4 를 따른다 — `StoreFinancialReadTool` 이 `409` 를 "데이터 없음"으로 삼키고 빈 payload 를 돌려준다. 따라서 **`AI-11` 은 `TWIN_NOT_READY` 를 절대 반환하지 않는다.** Spec E14 는 구현되지 않았고 그것을 검증하는 테스트도 없다.

### 왜 그냥 두면 안 되는가

`AI-15`(진단 요약)는 같은 상황에 `409` 를 쓴다. 그런데 같은 문서 `ai.md` 가 **"두 API 가 다르게 동작하면 프런트가 분기를 두 벌 만들어야 한다"** 는 원칙을 선언해 놓았다. 지금 그 원칙이 깨진 상태다.

### 선택지

| 안 | 내용 | 영향 |
|---|---|---|
| A | `AI-11` 오류표에서 `409` 행을 삭제하고 Spec E14 를 정정 | 문서 3곳. **코드 변경 없음.** 다만 `AI-15` 와 동작이 갈라진 채 남는다 |
| B | `FIN-I02` §4 를 고쳐 `409` 를 그대로 올리고 `AI-11` 도 `409` 를 낸다 | `FIN-I02` 계약 + `StoreFinancialReadTool` + 테스트. `AI-15` 와 일치한다. 대신 **다른 근거로 답할 수 있는 질문도 실패**한다 |
| C | Twin 부재를 `AI-14` 에서 미리 잡는다 — 진입 시 `409`, 질문 시에는 `200` | `AI-14`(`FIN-I04`)가 이미 `409 TWIN_NOT_READY` 를 낸다. 화면이 챗봇에 들어오지도 못하므로 `AI-11` 의 `409` 는 실제로 도달 불가능한 경로가 된다 |

### 추천 — C 를 사실로 인정하고 A 로 문서를 맞춘다

`AI-14` 가 진입 시 `409` 를 내므로 사용자는 Twin 이 없는 상태로 질문 화면에 도달하지 않는다. `AI-11` 의 `409` 는 이미 죽은 분기다. B 는 "재료비는 못 보지만 계획 위험은 답할 수 있는" 질문까지 실패시켜 `FR-AI-017`·`FR-AI-018` 과 어긋난다.

**결정 전에는 구현을 바꾸지 않는다.** 현재 동작(`FIN-I02` §4 준수)을 유지한다.

---

## OQ-028 — `AI-11` 응답이 계약 필드 여러 개를 담지 않는다

**상태**: `OPEN` — **박재명**(FE 소비자) · **고대영**(계약) 확인 필요

### 문제

`ai.md` `AI-11` §2 응답 표와 `ChatAnswerResponse` 구현이 어긋난다.

| 계약 필드 | 구현 | 비고 |
|---|---|---|
| `basis.asOf` · `basis.stale` | **없음** | `ai.md` 프런트 처리(§5)가 명시적으로 요구한다 |
| `warnings[].message` | **없음** | 코드만 나가고 문구가 없다 |
| `sources[].provider` · `dataset` · `region` · `period` · `updatedAt` · `retrievedAt` · `freshness` | **없음** | 외부 상권 자료용. `BR-045` 가 "제공 기관·지역·기간·갱신 시점을 표시" 를 요구한다 |
| `sources[].navigation` | **의도적으로 삭제** | 코드 주석에만 근거가 있고 Spec 에는 없다 |

`navigation` 삭제 근거는 타당하다 — "화면 경로는 프런트 라우팅이고, 서버가 문자열로 만들면 라우팅을 바꿀 때마다 배포가 묶인다". 그러나 `ai.md` §6 백엔드 메모는 반대로 **"Backend 가 생성한 허용된 내부 경로 또는 외부 제공기관 URL만 반환하며 LLM 이 임의 URL 을 만들지 못하게 한다"** 고 못박았다. **둘 중 하나를 고쳐야 한다.**

### 선택지

| 안 | 내용 |
|---|---|
| A | 계약을 구현에 맞춘다 — `navigation`·외부 자료 필드를 `AI-11` §2 에서 삭제하고, 외부 Adapter(`INF-001`)가 붙을 때 다시 넣는다. `basis.asOf`·`stale` 과 `warnings[].message` 는 **지금 채운다** (값의 출처가 이미 있다) |
| B | 계약을 전부 구현한다 |

### 추천 — A

`sources[].navigation` 을 서버가 만들면 프런트 라우팅 변경이 백엔드 배포에 묶인다. 외부 자료 필드는 **채울 데이터 자체가 없다**(`COMMERCIAL_AREA_READ` 미연동) — 지금 넣으면 전부 `null` 인 필드가 계약에 남는다. 반대로 `basis.asOf`·`stale` 은 `FIN-I02` 응답에 이미 있고 `AI-14`(`FIN-I04`)가 같은 값을 만들므로 채우는 편이 낫다.

**FE 소비자 확인이 필요한 이유**: `navigation` 이 없으면 프런트가 `resourceType` + `referenceId` 로 경로를 만들어야 한다. 그 조합이 화면에서 실제로 충분한지는 소비자가 판단한다.

---

## OQ-029 — `FIN-I02` 의 `cashIn` 이 POS 매출을 현금 유입으로 셀 수 있다 (`BR-001`)

**상태**: `OPEN` — **김민서**(`financial` 스키마·데이터 규칙 소유) 결정 필요

### 문제

`BR-001` — "POS 매출은 매출 발생 정보이며 실제 계좌 현금 유입으로 간주하지 않는다."
`BR-003` — "실제 입금이 확인되면 계좌 거래가 현금 잔액 계산의 기준이다."

스키마도 같은 말을 한다.

```
V1__init_financial.sql:1265
COMMENT ON COLUMN financial.cash_flow_event.affects_cash_balance IS
  'BR-001 POS 매출은 매출 발생 정보이며 계좌 현금 유입이 아니다. BR-003 실제 입금이 잔액 기준'
```

그런데 `FinancialContextReader` 의 집계 SQL 은 `affects_cash_balance = TRUE` 인 행만 읽고, 그 안에서 `direction = 'IN'` 이면 `event_type` 과 무관하게 전부 `cashIn` 에 더한다. 두 가지 중 하나가 된다.

- `POS_SALE` 이 `affects_cash_balance = TRUE` 면 → **`cashIn` 이 매출과 정산 입금을 이중으로 센다** (`BR-001` 위반)
- `POS_SALE` 이 `affects_cash_balance = FALSE` 면 → SQL 조건에 걸려 **`sales` 가 항상 0** 이 된다

`sales`(손익 축)와 `cashIn`(현금 축)이 같은 필터를 공유하는 것이 원인이다.

### 테스트가 잘못된 쪽을 정답으로 고정했다

`FinancialContextReaderTest` 의 `salesAndMaterialCost` 가 `POS_SALE` + `direction=IN` + `affects_cash_balance=TRUE` 행을 넣고 `cashIn == sales == 32,400,000` 을 단언한다. **`BR-001` 을 지키는 데이터로는 이 테스트가 통과하지 않는다.**

### 선택지

| 안 | 내용 |
|---|---|
| A | 손익 축(`sales`·`materialCost`·`laborCost`·`rent`)과 현금 축(`cashIn`·`cashOut`·`netCashFlow`)의 필터를 분리한다. 현금 축만 `affects_cash_balance = TRUE` 를 건다 |
| B | Twin 생성 시 `POS_SALE` 에 `affects_cash_balance = FALSE` 를 넣도록 정하고, 그 전제 위에서 A 를 적용한다 |
| C | 현재 동작을 정본으로 인정하고 `BR-001` 을 개정한다 |

### 추천 — B (A 포함)

`affects_cash_balance` 컬럼이 존재하는 이유가 `BR-001` 이고 주석이 그렇게 적혀 있다. 다만 **Twin 을 만드는 코드가 아직 없어**(`financial/twin` 이 빈 패키지, `TWIN-01~06`) 실제로 어떤 값이 들어갈지 정해지지 않았다. 그 값을 정하는 것이 김민서의 결정이고, `FIN-I02` 의 집계는 그 결정을 따라야 한다.

**지금 고치지 않는 이유**: 어느 쪽으로 고쳐도 Twin 생성 규칙과 어긋나면 다시 고쳐야 한다. 골든 픽스처가 잘못된 전제를 굳히고 있다는 사실만 먼저 기록한다.

---

## OQ-030 — `warnings` 가 실제로는 절대 채워지지 않는다 (`FR-AI-017` 미충족)

**상태**: `OPEN` — **고대영** (설계 판단. 다음 작업 범위 결정용)

### 문제

`ChatAnswerService.availableTools()` 는 `AVAILABLE` 인 Tool 만 계획 대상으로 넘기고, `planTools()` 가 그 목록에 없는 제안을 버린다. 그래서 **비가용 기능은 `ToolExecutor` 에 도달하지 못하고**, `CapabilityGate.blockReason()` 이 호출되지 않으며, `warnings` 는 항상 빈 배열이다.

따라오는 결과:

- `FR-AI-017` 인수 조건 "**연동 불가 시 이용 불가를 명확히 안내한다**" 미충족 — 사용자는 외부 상권 자료가 왜 안 쓰였는지 알 수 없다
- Spec 설계 7 의 "동의 없음이 미연동보다 먼저 판정된다" 는 **도달 불가능한 코드**다
- `CapabilityResolver` 는 `CapabilityStatus` 만 만들고 `CapabilityReason` 을 만들지 않아 사유를 담을 수단 자체가 없다

`ChatAnswerServiceTest` 의 "일부 근거만 있어도 답한다" 는 `ToolExecutor` 를 통째로 스텁하고 `unavailable` 결과를 직접 주입해 통과한다 — **실배선에 존재하지 않는 동작을 증명하고 있다.**

### 선택지

| 안 | 내용 |
|---|---|
| A | `CapabilityResolver` 가 `reasonCode` 를 함께 산출하고, `ChatAnswerService` 가 비가용 기능을 **경고로 직접 만든다** (게이트를 거치지 않는다) |
| B | 비가용 Tool 도 계획에 넣어 게이트까지 보내고 거기서 경고를 받는다 |

### 추천 — A

`AI-14` 작업(`S15P21A308-391`)이 어차피 `CapabilityResolver` 에 `reasonCode` 산출을 추가한다. 그 결과를 챗봇 경로에서도 쓰면 A 는 작은 변경이다. B 는 "쓸 수 없는 줄 알면서 실행을 시도한다"는 낭비를 되살린다.

**`AI-14` 구현 후에 착수한다** — 같은 재료를 두 번 만들지 않기 위해서다.

---

## OQ-021 — 고정 Seed 기준월(`2026-09`)과 실행 시점 `asOf`가 어긋난다

**상태**: `OPEN` — 최태선(INF-003 Seed) · 김민서(BE-020 기본 예상 / BE-024 Dashboard 기준월) 결정 필요

**관련 요구사항**: FR-DATA-022(고정된 12개월 기간·불변 버전), FR-TWIN-012 / BR-030(기본 예상), FR-BT-004(평가 기준 월 명시), NFR-001(동일 입력 동일 결과)

### 어떻게 드러났나

2026-09-10 INF-003 Spec(`docs/specs/2026-09-09-golden-seed-fixture.md`) 기획 검토 중.

- Seed 1.0.0은 `2025-09-01~2026-08-31` 고정, Simulation 기준월 `2026-09` 고정이다 (FR-DATA-022가 "고정된 12개월 기간"을 요구).
- Twin 생성·Dashboard·기본 예상은 `forecastBasis.asOf / baseMonth`를 쓰며(`docs/api-spec/financial-calculation.md`), 현재 구현·명세는 실행 시점을 기준으로 한다.
- 기존 `SeedDataset`은 기준월을 "생성 시점의 지난달 말일"로 잡아 이 문제를 회피했지만, 날짜가 이동하면 골든 정답이 성립하지 않는다.

시연이 2026-10 이후면 MOCK 사업장은 마지막 실제 데이터(2026-08)와 오늘 사이에 공백 월이 생긴다. Dashboard "실제 12개월"에 빈 달이 보이고 기본 예상 입력 기간도 밀린다.

### 선택지와 영향

1. **MOCK DataSource는 `asOf`를 Seed manifest의 기준월로 고정한다.** Twin·Dashboard·기본 예상이 DataSource의 `adapterMode=MOCK`이면 실행 시점 대신 `seedVersion`의 기준월을 쓴다. 골든 정답이 날짜와 무관하게 유효하다. BE-020/BE-024·TWIN 계약에 "기준 시각 출처" 필드 또는 규칙이 추가된다. 화면에 "시연 데이터 기준월 2026-09" 표기가 필요하다.
2. **Seed 날짜를 적재 시점에 상대 이동한다.** 화면은 자연스럽지만 FR-DATA-022의 "고정 기간"과 골든 정답(원 단위 일치)이 깨진다. 영업일·공휴일·정산 지연 같은 달력 의존 사례가 이동하면 값이 달라진다. 비추천.
3. **시연 시점에 맞춘 새 Seed 버전(예: 1.1.0, 기간 `2025-11~2026-10`)을 추가로 만든다.** Fixture 규칙은 지키지만 골든 정답을 두 벌 유지해야 하고, 시연 날짜가 바뀌면 또 만든다.

**추천**: 1번. Seed의 존재 이유가 "같은 Engine 버전에서 같은 시연 결과 재현"(기획서 §대체 경로)이므로 데이터가 아니라 기준 시각을 고정하는 쪽이 맞다.

**결정 전 구현 방침**: INF-003은 Fixture 날짜를 고정한 채 만든다. 기준 시각을 어디서 읽을지는 결정 후 BE-020/BE-024 쪽 Spec으로 붙인다.

**반영해야 할 곳(결정 시)**: `docs/api-spec/financial-calculation.md` §forecastBasis, `docs/api-spec/endpoints/twin.md`, `docs/requirements/FR-TWIN.md` 영향 확인, `docs/specs/2026-09-09-golden-seed-fixture.md` §기준월과 실행 시점.

---

## OQ-022 — 프로덕션이 30일 축 뒤에 12개월을 붙여 13개월을 만든다

**상태**: `RESOLVED` (2026-09-10) — **BE-023 에서 함께 고친다.** 결정 사항이 아니라 구현 부채다.

**관련 요구사항**: FR-SIM-003, FR-TWIN-007 (둘 다 Highest), `docs/FINANCIAL_SIMULATION_POLICY.md` §36·§259

### 어떻게 드러났나

2026-09-10 INF-003 골든 Fixture 리뷰 중. 골든이 Engine 을 그대로 복제해 만들어졌던 탓에
**요구사항 위반을 정답으로 굳히고 있었다.**

`PlanningPeriod.buckets()` 는 커서 하나로 일단위와 월단위를 이어 만든다. 일단위 30칸이
9월을 다 쓰고 커서를 10월로 옮겨 두기 때문에 월단위가 10월부터 시작한다.

```java
// SimulationJobWorker.java:273 — 두 축을 한 번에 부른다
PlanningPeriod period = new PlanningPeriod(fetched.baseDate(),
        PlanningPeriod.DEFAULT_DAILY_DAYS, input.horizonMonths());
```

기준일 2026-09-01 이면 월단위 축이 **2026-10~2027-09** 가 된다. 기준월(2026-09)이 월별 결과에
없고, 일단위 30일과 합쳐 사실상 13개월이다.

### 왜 결정 사항이 아닌가

요구사항과 API 계약이 **이미 두 축 분리를 정해 뒀다.** 고를 것이 없다.

| 정본 | 문구 |
|---|---|
| `FR-TWIN-007` 인수조건 | "2026-09 기준이면 **2026-09~2027-08 의 12칸**이다. 30일 뒤에 12개월을 붙이지 않고…" |
| `FR-SIM-003` 인수조건 | "12개월 축에 30일을 추가하지 않고…" |
| `FINANCIAL_SIMULATION_POLICY.md` §259 | "월별 2026-09~2027-08, **13개월 생성 금지**" |
| `api-spec/endpoints/sim.md` (Develop) | "이 상세는 기준월 포함 12개월 시뮬레이션과 **기간이 겹치며 앞에 붙는 추가 30일이 아니다**" |

두 축은 **겹치는 것이 정상**이다. 같은 9월을 "다음 30일 상세" 로도 보고 "12개월 중 첫 달" 로도 본다.
코드가 하나의 연속 타임라인으로 취급한 것이 오류다.

### 어디를 고치나 (BE-023)

**Engine 은 고치지 않는다.** `new PlanningPeriod(baseDate, 0, 12)` 가 이미 `2026-09~2027-08` 을
정확히 만든다. 잘못된 것은 두 축을 한 번에 부르는 호출부다.

1. `SimulationJobWorker` — 한 번 호출을 두 번으로 나눈다.

   ```java
   SimulationOutcome daily   = engine.run(snapshot, new PlanningPeriod(baseDate, 30, 0), List.of());
   SimulationOutcome monthly = engine.run(snapshot, new PlanningPeriod(baseDate, 0, input.horizonMonths()), List.of());
   ```

   진행 표시용 구간 수는 30+12=42 로 지금과 같다.

2. `SimulationResult` — 판정 컬럼이 한 벌뿐인데 계약(`SIM-02` 의 `dailyRisk`·`monthlyRisk`)은
   두 벌을 요구한다. `granularity` 컬럼을 추가해 Run 당 DAILY/MONTHLY 2행으로 두는 것을 권한다
   (새 Migration 1개). 조회 시 재계산하는 방식은 `simulation_result` 의 "Engine 값을 그대로 옮긴다"
   원칙과 NFR-001 재현성을 깨므로 쓰지 않는다.

   `api-spec/financial-calculation.md` 가 `minimumReserveMargin` 을 **30일 일별** 최저 잔액 기준으로
   못박고 "월말 값을 일별 위험으로 덮어쓰지 않는다" 고 하므로 두 벌을 따로 보관하는 것이 계약에 맞다.

### INF-003 에서 고치지 않은 이유

`SimulationResult` 저장 구조와 `SIM-02` 응답은 BE-023·BE-024 소유다. Fixture 업무인 INF-003 에서
Migration 을 추가하고 Job Worker 를 고치면 최소 변경 원칙(CLAUDE.md §8)을 어긴다.

대신 골든이 요구사항 축으로 서 있다. `GoldenBaselineTest` 가 "월단위 축은 기준월 포함 12칸,
2027-08-31 에 끝난다" 를 테스트로 고정했으므로 BE-023 이 따라오면 그대로 맞고,
그 전까지는 **차이 자체가 이 부채의 증거**로 남는다. 손검산 근거는
`infra/seed/hand-check/1.0.0.md` §4 에 있다.

**2026-09-10 사용자 확인**: `sim.md` 를 포함한 Simulation 영역이 모두 같은 담당(최태선)이며
BE-023 에서 위 2단계를 함께 반영하기로 했다.

**2026-09-10 추가 제약 (BE-023 범위 정리 중 확인)**: 위 2단계의 "Run 당 DAILY/MONTHLY 2행"
권고는 **`resultId` 계약과 충돌한다.** `simulation.simulation_result.public_id` 가 API 의
`resultId`(`res_ULID`)이고, `SIM-02` 는 **하나의 `resultId` 응답에 `dailyRisk` 와 `monthlyRisk`
를 함께** 담는다. `SIM-03` 도 `/simulation-results/{resultId}/daily` 로 같은 id 를 쓴다.
2행으로 나누면 `resultId` 가 둘이 되어 두 계약이 깨진다.

따라서 저장 형태는 **① 한 행에 일별·월별 지표를 서로 다른 컬럼으로 두기** 또는
**② 2행 + 대표 행 하나만 `public_id` 보유** 중에서 BE-023 Spec 이 고른다. 이 OQ 의 결정
(축 분리·조회 시 재계산 금지)은 그대로 유지되며 바뀌는 것은 물리 저장 형태뿐이다.

함께 확인된 것: `simulation_result.safety_margin` 의 COMMENT 가
`BR-007 최저 예상 잔액 - 최소 유지 잔액 (FR-SIM-009)` 인데, 확정 계약에서 **BR-007 은 월별
목표 마진(`minimumGoalMargin`)** 이고 `최저 잔액 - 최소 유지 잔액` 은 **일별
`minimumReserveMargin`** 이다. 한 컬럼이 서로 다른 두 지표를 가리키므로 BE-023 에서
컬럼과 주석을 함께 분리한다.

---

## OQ-034 — `recurringFlows`에 시각이 없어 `asOf` 당일 발생분의 반영 여부를 가릴 수 없다

**상태**: `OPEN` — 최태선(BE-022) 결정, Financial(FIN-I01 소유) 확인 필요

**관련 요구사항**: FR-TWIN-007("잔액 기준 **시각** 이전의 당월 실제 누적과 그 이후 잔여 예상을
중복 없이 결합"), `docs/api-spec/endpoints/twin.md`·`sim.md`("같은 흐름을 두 번 세지 않는다"),
BR-002, BR-003, NFR-001

### 어떻게 드러났나

2026-09-10~11 BE-022 REVIEW 2·3차. 기준월 칸은 `monthToDate`(= `[기준월 1일, asOf]`의 실제
누적)와 `entries`(= `asOf` 이후 잔여 예상)를 합쳐 만든다. 그 경계가 `asOf`인데, 초기 구현은
어댑터가 `asOf`와 `expectedAt`을 `.toLocalDate()`로 잘라 **시각을 버리고** 있었다. 그래서
당일 흐름이 실제 누적에 이미 잡혔는지 가릴 수 없었고, 세 번에 걸쳐 방향만 바뀌었다 —
당일 포함(이중 계산) → 당일 전체 제외(누락).

3차 검토에서 전제 자체가 틀렸음이 확인됐다: `docs/api-spec/internal/financial.md` §2는
`asOf`와 `expectedFlows[].expectedAt`을 **datetime**으로 정의하고 "첫 버킷은 **이 시각 이후**
흐름부터 합산한다"고 못박는다. 응답 예시의 `asOf`도 `09:00`·`10:00` 같은 **일 중간** 값이라
"하루의 끝"으로 볼 수도 없다. 즉 경계 정보는 계약에 **이미 있었고 구현이 버린 것**이었다.

**해결된 부분**: 어댑터(`RestTwinSnapshotClient.monthlyEntries`)가 instant끼리 비교하도록
고쳤다. `expectedFlows`는 `expectedAt <= asOf`면 버리고 그 이후면 남긴다 — 같은 날이어도
원 단위로 정확하다(중복도 누락도 없다). 엔진은 시각을 갖고 있지 않으므로 판정을 하지 않고
`date < balanceAsOf`만 방어적 하한으로 둔다.

**남은 것 — 이 OQ의 실제 범위**: `recurringFlows`는 `dayOfMonth`만 주고 **시각이 없다.**
발생일이 `asOf` 당일이면 이미 실제 누적에 잡혔는지 가릴 방법이 계약에 없다. 현재 구현은
`monthToDate`가 `[기준월 1일, asOf]`를 담당한다는 계약에 맞춰 **그 날 발생분을 버린다.**
그 결과 그날 늦게 잡힌 반복비를 놓칠 수 있다.

**주의 — 어느 쪽도 "안전한 방향"이 아니다.** 버려지는 것이 유입이면 잔액을 과소평가하지만,
**유출이면 과대평가**해 Cash Gap·최소 유지 잔액 위반을 늦게 잡거나 놓친다. 반대로 포함시키면
그 반대로 틀린다. 어느 쪽으로 틀릴지는 그날의 순부호에 달렸으므로 한쪽을 "보수적"이라고
정당화할 수 없다.

### 선택지와 영향

1. **현행 유지 — `recurringFlows`의 `asOf` 당일 발생분을 버린다.** 추가 작업 없음.
   `monthToDate` 계약과 일관되지만, 그날 늦게 잡힌 반복비를 놓친다(부호에 따라 양방향 오차).
2. **FIN-I01 `recurringFlows`에 시각 또는 "이미 반영됨" 플래그를 추가한다.** 근본 해결이다.
   Financial 소유 계약 개정이 필요하고 `FIN-I01`·`TWIN-05`·`SIM-02` 검증 항목이 함께 바뀐다.
3. **`monthToDate`에 "반복비 포함 여부"를 명시하도록 계약을 좁힌다.** 시각을 추가하지 않고도
   경계를 확정할 수 있다. 2번보다 변경 폭이 작지만 여전히 Financial 합의가 필요하다.

**추천**: 3번. 시각 필드를 새로 만들지 않고도 "그 날 반복비를 `monthToDate`가 셌는가"만
계약에 적으면 모호성이 사라진다. 결정 전까지는 1번(현행)을 유지하되, 이 한계를 결과
`limitations`에 남길지도 함께 정한다.

**일별 축(BE-021)에 대하여**: `runDaily`는 `actualCashIn` 같은 별도 누적 필드 없이
`openingBalance` 하나로 시작하지만, 그 값 역시 `asOf` 시점 잔액이므로 당일 흐름을 첫 칸에
접으면 같은 종류의 겹침이 생길 수 있다. 3차 검토가 이 점을 지적했다 — 일별 축에도 같은
경계 규칙을 적용할지는 이 OQ의 결정과 함께 판단한다(BE-021 Spec도 미Merge다).

**번호 부여 근거**: 처음엔 `OQ-032` 로 신설했다(당시 `origin/Develop` 의 다음 번호가 032였고
교차 브랜치 확인도 했다). 그런데 그 사이 `AI-06`(`S15P21A308-294`) 브랜치가 **먼저 머지**되며
032 를 가져가, 병합 시점에 `OQ-034` 로 재번호했다 — 이미 머지된 쪽이 우선이다. OQ-033 은
같은 작업 트리의 BE-023 건이 쓰고 있어 건너뛰었다. "갱신 규칙" 의 교차 브랜치 확인을 해도
**확인 시점 이후 머지되는 브랜치**는 잡히지 않는다는 사례로 남긴다.

**반영해야 할 곳(결정 시)**: `docs/api-spec/internal/financial.md` §FIN-I01,
`docs/specs/2026-09-10-monthly-projection-engine.md` §핵심 설계 5·§8,
`docs/specs/2026-09-10-daily-cashflow-engine.md`(일별 축에도 적용 시),
`RestTwinSnapshotClient.monthlyEntries`.

---

## 갱신 규칙

- 새 충돌·결정 필요 항목은 `OQ-###`로 추가한다 (다음 번호: **058**. **번호를 붙이기 전에 반드시
  `git fetch origin Develop && git show origin/Develop:docs/open-questions.md | grep '^## OQ-'`
  로 원격 최신 번호를 확인한다** — 로컬 사본만 보고 세면 겹친다. 2026-09-10·2026-09-16(두 번) 실제로
  겹쳤다.)
- **번호를 붙이기 전에 미병합 브랜치까지 확인한다.** `origin/Develop` 만 보면 다른 사람의
  작업 브랜치에 있는 번호가 보이지 않아 2026-09-10 에 실제로 겹쳤다:
  ```bash
  git fetch origin --prune
  for b in $(git branch -r | grep -v HEAD); do
    git show "$b:docs/open-questions.md" 2>/dev/null | grep '^## OQ-'
  done | sort -u
  ```
- 결정이 나오면 `RESOLVED`로 바꾸고 **결정 내용 · 근거 · 반영 위치 · 날짜**를 적는다
- `PROVISIONAL`을 확정으로 인용하지 않는다. 구현 근거로 쓰려면 먼저 담당자 확인을 받는다
- 상위 문서(요구사항·API 명세·Event Contract)를 고쳤으면 **반영 위치**에 그 경로를 적는다

---

## OQ-031 — 12개월 월별 전망 숫자를 Financial 이 만드는가 Simulation 이 만드는가

**상태**: `RESOLVED` (2026-09-15, S15P21A308-258 / BE-018 — 김민서 결정)

### 결정 — 1번. Financial 이 만든다

추천안 그대로다. 매출·원가 자료를 소유한 Financial 이 전망을 만들고 Simulation 은 그
Snapshot 위에서 카드 효과와 위험만 판정한다. 2번(Simulation 이 각자 계산)은 `TWIN-05` 와
`SIM-02` 가 같은 달을 다르게 내어 NFR-002 와 충돌하고, 3번(공유 모듈)은 계산 책임이 두
서비스에 걸쳐 CLAUDE.md §5 의 경계를 흐린다.

### 이번에 낸 것과 안 낸 것

| 필드 | 이번 | 사유 |
|---|---|---|
| `monthToDate` | **낸다** | 확정 실적만으로 만들 수 있다. Simulation 이 없으면 응답을 거부하는 필수 입력이라 이것이 실제 차단 요인이었다 |
| `monthlyBaseline` | 안 낸다 | 12칸이 **앞으로의** 12개월(FR-TWIN-007)이라 전망이다. 전망 규칙은 FR-TWIN-012 이고 BE-020 업무다 |
| `debtSchedule` | 안 낸다 | `loan_account` 에 적재하는 코드가 없다 (BE-006 미착수) |

**`monthly[].revenue` 12칸을 이번에 못 낸 것이 이 결정의 한계다.** 2026-09-14 추가분이
"BE-033 은 이 12칸 하나면 된다" 고 적었고 범위를 그것으로 좁혔는데, 막상 만들려니 실적
으로는 미래 12개월을 만들 수 없었다. 0 으로 채우면 `debtBalance` 0 과 같은 함정이고,
`null` 요소는 Simulation 의 `MonthlyGoals.of` 가
`Objects.requireNonNull(baselineRevenue.get(i))` 에서 거부한다. 그쪽 설계가 "없으면 목표를
만들지 않는다 — 0원·추정으로 채우지 않는다" 이므로 필드를 아예 내지 않고 사유를
`limitations` 에 적었다.

즉 **소유는 확정됐고(Financial), 12칸의 산출은 BE-020 에 남았다.** BE-033 의 세 차단
(매출 나비효과·`KEEP_RESERVE` 목표선·`MAX_REVENUE` 순위)은 BE-020 이 전망을 만들 때 풀린다.

### 남은 배선 — Simulation 쪽

`RestTwinSnapshotClient` 가 `monthlyBaseline` 을 **읽지 않는다.** `monthlyGoals` 에 `null` 을
넣고 `coverageThrough` 를 `baseDate + 29일` 로 정직하게 선언해 두었다. Financial 이 나중에
`monthlyBaseline` 을 내더라도 그쪽이 읽도록 고쳐야 값이 쓰인다 — 이 작업 범위가 아니라
보고만 한다 (BE-022 담당).

**반영한 곳**: `docs/api-spec/internal/financial.md` §FIN-I01, `docs/api-spec/endpoints/twin.md` §TWIN-05.

<details>
<summary>결정 전 기록 (원문)</summary>

**상태**: `OPEN` — 김민서(BE-020 기본 예상 / TWIN-05) · 최태선(BE-022 월별 시뮬레이션) 결정 필요

**관련 요구사항**: FR-TWIN-007(기준월 포함 12칸), FR-TWIN-012 / BR-030(기본 예상 전망·계절성), FR-SIM-003(두 축 분리), BR-008, CLAUDE.md §5·§6

### 어떻게 드러났나

2026-09-10 BE-022 범위 정리 중. 월별 축의 **입력이 어디서 오는지**가 계약에 없다.

- `TWIN-05`(담당 서비스 **Financial**)가 `monthly[]` 의 `revenue`·`cost`·`cashIn`·`cashOut`·`endingBalance` 를 반환한다. FR-TWIN-012 의 계절성·추세 전망은 BE-020(Financial) 업무다.
- `SIM-02`(담당 **Simulation**)는 같은 축의 `scenarioMonthly`·`baselineMonthly` 를 반환한다.
- 그런데 `FIN-I01`(Simulation 이 받는 유일한 입력)은 `asOf` 이후 ~ `baseDate + 29일` 로 **일별 축 전용**이다. 반복·예정 흐름만 있고 월별 매출·비용 전망, 기준월 실제 누적, 부채 상환 스케줄이 없다.

즉 Simulation 은 지금 계약으로는 12개월을 계산할 입력이 없고, Financial 은 이미 같은 숫자를 만든다.

### 선택지와 영향

1. **Financial 이 월별 baseline 전망을 Snapshot 으로 넘긴다.** `FIN-I01` 에 `monthlyBaseline[]`·`monthToDate`·`debtSchedule` 을 추가한다. FR-TWIN-012 가 BE-020 업무이고 `TWIN-05` 소유가 Financial 인 현 계약과 일치한다. Simulation 은 카드 효과·잔액 연쇄·위험 판정만 한다. `FIN-I01` 계약 변경과 Financial 합의가 필요하다.
2. **Simulation 이 가정에서 직접 12개월을 전개한다.** `FIN-I01` 변경이 작지만 `TWIN-05` 와 `SIM-02` 가 같은 월을 **각자 계산**하게 되어 두 화면의 같은 달 값이 어긋날 수 있다. NFR-002(동일 결과 일관성)와 충돌한다.
3. **전망 산출을 공유 모듈로 두고 양쪽이 호출한다.** 값 일치는 보장되지만 계산 책임이 두 서비스에 걸쳐 CLAUDE.md §5 의 경계를 흐린다.

**추천**: 1번. 전망 숫자는 매출·원가 자료를 소유한 Financial 이 만들고, Simulation 은 그 Snapshot 위에서 카드 효과와 위험만 판정한다. `1 SimulationRun = 1 Twin Snapshot`(CLAUDE.md §6) 원칙과도 맞는다.

**결정 전 구현 방침**: BE-022 는 월별 전망 입력을 **필수 입력으로 요구**만 하고 출처를 정하지 않는다. 값이 없으면 0원이나 추정으로 채우지 않고 거부한다. `docs/api-spec/internal/financial.md` 의 월별 축 입력 3개는 `REVIEW` 소비자 요구로만 기재했다.

**반영해야 할 곳(결정 시)**: `docs/api-spec/internal/financial.md` §FIN-I01, `docs/api-spec/endpoints/twin.md` §TWIN-05, `docs/api-spec/endpoints/sim.md` §SIM-02, `docs/요구사항 정의서.md#work-be-022`, BE-022 Spec.

**2026-09-14 추가 — BE-033이 필요로 하는 최소 범위**: BE-033(자동 배치 후보 탐색)은 이 항목 전체가 아니라 **`monthly[].revenue` 12칸 하나**만 있으면 된다. `cost`·`operatingExpense`·`operatingResult`는 BE-025(공헌이익 비교)가 필요한 것이지 BE-033 범위가 아니다. 그 12칸이 BE-033의 **세 곳을 동시에** 막고 있다 — ① 매출 나비효과(`REVENUE_RATE_CHANGE`의 `rateBasis=BASELINE_REVENUE`, `card-effect.md` §101) ② `KEEP_RESERVE` 목표선(`max(storeReserveWish, baselineRevenue × ratio)`, BR-046) ③ `MAX_REVENUE` 순위(12개월 계획 매출 합계, BR-040). 받는 자리는 이미 있다(`MonthlyGoals.baselineRevenue`, `SimulationJobWorker`의 `baselineRevenue = null` 하드코딩). **요청을 이 12칸으로 좁히면 Financial 합의가 빨라진다.**

**번호 부여 근거**: 처음엔 이 문서의 다른 브랜치 참조를 확인하지 않고 `OQ-026`을 썼다가, `origin/Develop`이 이미 그 번호를 AI 계열(`AI-14`)에 쓰고 있어 `OQ-031`로 재번호했다 — "갱신 규칙"이 요구하는 교차 브랜치 확인을 건너뛴 결과다.

</details>

---

## OQ-032 — 계약상 필수인 `why[]`·`assumptions` 를 생산자 없이 어떻게 응답할 것인가

**상태**: `PARTIALLY_RESOLVED` (2026-09-16, `S15P21A308-442`) — `whatIf`·`why[]` 는 해소됐고 **`basis.assumptions` 만 남았다.**

> **2026-09-16 갱신.** 아래 표는 2026-09-10 시점이라 이제 사실과 다르다. 현재 상태는 이렇다.
>
> | 구획 | 현재 | 근거 |
> |---|---|---|
> | `whatIf` | **해소** | `BE-035` 가 탐색 결과를 저장 → `AI-004-2`(`S15P21A308-420`)가 연결 |
> | `why[]` | **해소** | `BE-025-1`(`S15P21A308-441`)이 `SimulationJobWorker` 에 카드별 기여도를 배선. 읽는 자리는 이미 있어 코드 변경 없이 나간다 |
> | `basis.assumptions` | **미해소** | 아래 참조 |
>
> **`why[]` 의 남은 한계.** 카드 효과가 전부 unresolved 면 여전히 빈다. `OQ-031`(baselineRevenue 조달 경로 부재)로 `SALES_RATE`·`COST_RATE` 효과는 항상 unresolved 이므로 **비율형 효과만 있는 계획은 원인이 잡히지 않는다.** 미연동이 아니라 계산 근거 부재이며, `OQ-031` 이 풀려야 해소된다.
>
> **`basis.assumptions` 가 막힌 두 겹.** (1) 쓰는 쪽은 `assumption_snapshot` 에 `{operatingPolicy}` 를 담는데 읽는 쪽은 `assumptions` 배열을 본다. (2) 더 근본적으로 계약이 말하는 가정은 **Twin 가정**이고 그것이 Financial → Simulation 으로 전달되는 경로가 없다. **담당 업무가 잡혀 있지 않다 — 먼저 정해야 한다.**
>
> **키만 맞추지 않기로 했다.** `operatingPolicy` 를 `assumptions` 로 옮기면 운영 목표 정책을 *사용자가 승인한 가정*으로 위장해 내보내게 된다 (`BR-013` 위반). 필수 필드가 빈 배열인 편이 낫다. 계약 문서에 이 사유를 반영했다 (`docs/api-spec/endpoints/ai.md` `AI-06` §7 정정 1).

**관련 요구사항**: FR-SIM-012(카드·요인별 기여도 계산), FR-SIM-022(미제공 근거는 상태·사유 표시), FR-AI-010(불일치 시 AI 응답 폐기), FR-AI-013(AI 장애 시에도 경로 유지), FR-AI-014(가정·기준 시점 표시)

### 어떻게 드러났나

2026-09-10 `AI-004`(=`AI-06` 시뮬레이션 결과 설명, `S15P21A308-294`) Spec 작성 중.

`AI-06` 응답의 네 구획 중 **둘은 채울 데이터의 생산자가 없다.**

| 구획 | 출처 컬럼 | 상태 |
|---|---|---|
| `why[]` (필수 `O`) | `simulation.simulation_result.cause_contributions` | 컬럼은 있으나 **쓰는 코드가 없다** |
| `basis.assumptions` (필수 `O`) | `simulation.simulation_result.assumption_snapshot` | 같음 |
| `whatIf` (선택 `X`) | `simulation.simulation_suggestion` | 테이블을 참조하는 main 소스가 **없다** |

확인: `SimulationResult` 엔티티가 저장하는 컬럼은 16개이고 위 둘은 포함되지 않는다. `simulation_suggestion` 은 main 소스 어디에서도 참조되지 않는다.

`why[]`·`assumption_snapshot` 의 생산자는 **`BE-025` 기본 예상·계획 1개 비교와 원인 기여도 계산 구현**(최태선 · Highest · 3 SP)이고 착수 전이다. `whatIf` 의 근거인 Engine 개선안은 **어느 업무에도 명시적으로 잡혀 있지 않다.**

### 선택지와 영향

1. **빈 값 + 사유 표시.** `why: []`, `assumptions: []`, `whatIf: null` 로 두고 `notice` 에 미연동 사유를 담는다. FR-SIM-022 의 "미제공 근거는 원래 위치에 상태/사유를 표시한다"와 일치한다. `when`·`howMuch` 는 정상 동작하므로 엔드포인트가 지금 쓸모 있고, `BE-025` 가 들어오면 **코드 변경 없이** 채워진다. 다만 계약상 필수(`O`) 필드가 빈 배열로 나가는 것을 계약 위반으로 볼 여지가 있다.
2. **`BE-025` 완료까지 엔드포인트를 내지 않는다.** 계약을 100% 만족하는 시점에만 공개한다. 대신 `AI-005`(`296`)·`AI-009`(`298`)가 `AI-004` 를 선행으로 걸고 있어 AI 계열 전체가 `BE-025` 에 묶인다.
3. **`AI-004` 범위에서 기여도를 계산한다.** `BE-025` 와 계산 주체가 둘이 되어 같은 결과에 대해 다른 값이 나올 수 있다. CLAUDE.md §5(숫자 판정은 Engine)와 충돌한다. **추천하지 않는다.**

**추천**: 1번. 근거는 FR-SIM-022 가 이미 "미연동 구획은 지우지 말고 사유를 표시하라"는 규칙을 갖고 있다는 점, 그리고 `when`·`howMuch` 만으로도 사용자에게 의미가 있다는 점이다.

### 함께 결정할 것 — `503 AI_UNAVAILABLE` 의 자리

`AI-06` 상태표에 `503 AI_UNAVAILABLE` 이 있으나, 내부 계약 `AI-I02` §6(`OQ-016` `RESOLVED`)은 AI 장애를 **`200` + `UNAVAILABLE` + 수치만**으로 흡수하라고 정한다. FR-AI-013(AI 장애 시에도 경로 유지)에 비추면 후자가 맞다. `AI-06` 의 `503` 행이 **결과 자체를 못 읽는 경우**를 뜻하는지, 아니면 계약 간 모순인지 확인이 필요하다.

**결정 전 구현 방침**: 1번으로 구현하되 읽는 자리를 미리 만들어 둔다 — `cause_contributions` 가 채워지면 코드 변경 없이 나가야 한다. **0원이나 추정으로 채우지 않고, AI 에게 원인을 추정하게 하지도 않는다** (FR-AI-010). `503` 은 이 경로에서 쓰지 않고 `UNAVAILABLE` 로 흡수한다.

**반영해야 할 곳(결정 시)**: `docs/api-spec/endpoints/ai.md` §AI-06(필수 여부·`503` 행), `docs/요구사항 정의서.md#work-be-025`, `docs/specs/2026-09-10-simulation-result-explanation.md`, 그리고 `whatIf` 생산자를 정할 업무 이슈.

**번호 부여 근거**: `origin/Develop` 의 `docs/open-questions.md` 를 확인해 다음 번호가 032 임을 보고 붙였다 (갱신 규칙의 교차 브랜치 확인).

---

## OQ-033 — `BR-006` 위반 판정이 엔진 안에서 두 갈래로 갈려 있다 (계산 규칙 vs 표시 규칙)

**상태**: `RESOLVED` (2026-09-11) — **BE-023 에서 함께 고친다.** 결정 사항이 아니라 구현 부채다.

**관련 요구사항**: BR-006, FR-SIM-006 (Highest), FR-RES-014 (Highest), FR-SIM-010, NFR-002

### 어떻게 드러났나

2026-09-11 QA-003 Phase A 리뷰 중. 같은 `simulation-service` 안에서 같은 개념(BR-006)을
서로 다른 술어로 판정하는 구현이 **둘** 있다.

```java
// CashflowTimeline.Point:73 — engine.run() 경로. 프로덕션 Worker 가 쓰고 DB 에 저장하는 값
return !closingBalance.isNegative() && closingBalance.isLessThan(minimumReserve);  // 음수 제외

// DailyLedger.Day:69 · MonthlyProjection.Month:90 — runDaily·runMonthly (BE-021·022 신규 API)
return endingBalance.isLessThan(minimumReserve);                                   // 음수 포함
```

`SimulationJobWorker:281` 이 `engine.run()` 을 호출하고 그 결과가 `SimulationResult.from()` 으로
저장되므로, **현재 DB 에 들어가는 `first_reserve_breach_at` 은 실제 최초 위반보다 늦을 수 있다.**
골든 Fixture 로 계산하면 CASE-09 월별 축에서 실제 최초 위반은 `2026-11` 인데 배타 규칙은
`2027-02`(Cash Gap 시작월)로 잡는다 — 3개월 지연이다.

### 왜 결정 사항이 아닌가

요구사항 둘이 충돌하는 것처럼 보이지만 **고도가 다르다.** 읽어 보면 갈라지지 않는다.

| 정본 | 문구 | 무엇을 규정하나 |
|---|---|---|
| `BR-006` | "예상 종료 잔액이 고정된 `minimumReserveAmount` 미만인 상태이며 Cash Gap 과 별도다" | 상태 정의 — 하한 조건 없음 |
| `FR-SIM-006` | "`minimumReserveAmount` 미만인 가장 이른 날을 반환한다 … **양수 잔액 위반을 Cash Gap 으로 표시하지** 않는다" | **계산**. 마지막 절은 라벨링 금지이지 음수를 위반에서 빼라는 말이 아니다 |
| `FR-RES-014` | "**결과 화면의 '부족' 용어**는 … 0원 미만일 때만 Cash Gap 이고, 0원 이상이지만 미만이면 위반으로 표시한다" | **화면 표시 범주**. 여기서만 배타다 |

즉 **계산은 음수 포함(BR-006·FR-SIM-006), 표시 범주만 배타(FR-RES-014)** 가 정본의 일관된 독해다.
`CashflowTimeline.Point:73` 은 표시 규칙을 계산 계층에 내려 쓴 것이고, 그 Javadoc 이 근거로
`FR-RES-014` 를 인용하는 것이 바로 그 고도 오류의 흔적이다. 고를 것이 없다.

### 같은 오독이 번진 곳

1. `infra/seed/hand-check/1.0.0.md:121` — "위반의 정의가 `0원 이상`이기 때문이다". `BR-006` 문언에
   없는 하한을 정의로 서술한다. **동결 문서라 이 작업에서 고치지 않는다** — INF-003 으로 넘긴다.
2. `GoldenBaselineTest:195` — DisplayName 이 배타 규칙을 **`FR-SIM-006` 근거로** 초록 고정한다.
   근거 오귀속이다. `engine.run()` 경로를 검증하므로 지금은 통과하지만, 그 경로가 정리되면 함께 정리한다.
3. 골든 `scenario-results.json` 의 `reserveBreach` 필드도 같은 배타 규칙으로 생성돼 있어,
   Cash Gap 이 있는 케이스에서는 개정 규칙의 정답과 다르다. QA-003 이 이 필드를 직접 대조하지 않고
   독립 재계산값으로 교차검증하는 이유다 (`GoldenScenarioRegressionTest`).

### 어디를 고치나 (BE-023)

**신규 API 는 고치지 않는다.** `DailyLedger`·`MonthlyProjection` 이 이미 정본대로다.
잘못된 것은 `engine.run()` 경로이며, BE-023 이 Worker 를 `runDaily`·`runMonthly` 로 옮기면서
함께 정리한다 (`docs/specs/2026-09-10-simulation-result-persistence.md` §구현 범위 1).

1. `SimulationJobWorker` 가 두 축을 각각 호출하도록 바뀌면 `CashflowTimeline.Point.isReserveBreach`
   는 저장 경로에서 빠진다. 남겨 둘 경우 이름을 표시 범주임이 드러나게 바꾸고(예: `isReserveBreachOnly`)
   Javadoc 의 `FR-RES-014` 인용을 "표시 범주" 로 한정한다.
2. 표시 배타 규칙이 필요한 곳은 화면 계층이다. 계산 결과(포함)에서 화면이 분기한다 — FR-RES-014 는
   그 분기를 요구하는 것이지 계산을 바꾸라는 것이 아니다.
3. `GoldenBaselineTest:195` 와 `hand-check.md:121` 의 근거 오귀속을 정정 대상으로 인계한다.

**QA-003 범위에서는 고치지 않았다.** 테스트는 이미 정본대로(포함) 단언하며, 이 OQ 는 그 판단의
근거와 남은 정리 대상을 기록한 것이다.

---

## OQ-035 — `DASH-01 forecastSummary` 와 `SIM-02 monthlyRisk` 가 같은 값을 다른 이름으로 정의한다

**상태**: `OPEN` — 박재명(DASH-01 소유) 확인 필요 · 제기: 2026-09-11 (BE-024 문서 감사)

**관련 Requirement**: `FR-TWIN-014`(같은 기준월·Result 사용) · `FR-SIM-007`(최저 잔액과 해상도) ·
`FR-SIM-010`(두 회복 시점 **각각** 계산) · `BR-007`(월별 목표 안전마진) · `BR-008`(두 해상도 분리) · `NFR-035`(용어 일관성)

**관련 문서**: `docs/api-spec/endpoints/dash.md` §2 · `docs/api-spec/endpoints/sim.md` [SIM-02] ·
`backend/simulation-service/.../engine/domain/MonthlyRisk.java`

### 문제

`DASH-01` 은 `forecastSummary` 가 `SIM-02` 의 같은 저장값이라고 못박으면서도(§6 검증 항목)
필드 이름을 다르게 정의하고 있었다.

| DASH-01 (이전) | SIM-02 `monthlyRisk` = 코드 `MonthlyRisk` |
|---|---|
| `minimumBalance` / `minimumBalanceAt` | `minimumMonthEndBalance` / `minimumMonthEndBalanceMonth` |
| `firstCashGapAt` / `firstReserveBreachAt` | `firstCashGapMonth` / `firstReserveBreachMonth` |
| `maximumShortfall` | `maximumMonthEndShortfall` |
| `safetyMargin` | `minimumGoalMargin` |
| `recoveryAt` (1개) | `cashGapRecoveryMonth` / `reserveRecoveryMonth` (2개) |

세 가지가 걸린다.

1. `minimumBalance`·`firstCashGapAt`·`maximumShortfall` 은 **일별 축(`dailyRisk`)에 같은 이름이 이미 있다.**
   월말 배열 평가값을 그 이름으로 부르면 `BR-008` 의 해상도 분리가 이름 층위에서 무너진다.
2. `recoveryAt` 하나로는 Cash Gap 회복과 최소 유지 잔액 회복을 구분할 수 없다 — `FR-SIM-010` 이
   둘을 **각각** 계산하도록 요구한다.
3. `safetyMargin` 은 `BR-007` 의 `min(월말 잔액 - 해당 월 목표)` 인데, 이름만 보면 최소 유지 잔액
   마진(`dailyRisk.minimumReserveMargin`)으로 읽힌다.

### 선택지

| 안 | 내용 | 영향 |
|---|---|---|
| 1 | `DASH-01` 이름을 `SIM-02`·코드에 맞춘다 | DASH-01 소비자 수정. 현재 DASH-01 은 `REVIEW` 이고 **서버 구현·FE 연동이 없어** 실제 파급은 문서뿐 |
| 2 | `SIM-02`·`MonthlyRisk` 를 `DASH-01` 이름으로 바꾼다 | 구현된 코드(`MonthlyRisk`)·BE-022 Spec·골든 테스트를 바꿔야 하고 일별 축과 이름이 충돌한다 |
| 3 | 두 이름을 모두 유지하고 매핑만 문서화 | 같은 값이 두 이름으로 계속 돌아다닌다. `NFR-035` 취지에 반한다 |

### 잠정 조치 (2026-09-11)

**1안으로 `dash.md` 를 정정하고 매핑 표를 같은 문서에 남겼다.** DASH-01 상태는 `REVIEW` 를 유지한다.
소유자가 2안·3안을 택하면 되돌린다. 코드는 건드리지 않았다.

**추천**: 1안. 이름 충돌이 실제 값 오독으로 이어지는 쪽이고, 바꾸는 비용이 가장 낮은 시점이다.

---

## OQ-036 — 엔진이 매출·비용을 만들지 않아 공헌이익 비교와 `MAX_REVENUE` 평가를 할 수 없다

**상태**: `OPEN` — Financial(김민서) · 팀 결정 필요 · 제기: 2026-09-11 (BE-024·BE-025 문서 감사)

**관련 Requirement**: `FR-SIM-011`(매출·변동비·공헌이익·운영비 차이) · `FR-SCN-027`·`BR-040`
(MAX_REVENUE는 12개월 계획 매출 합계로 평가) · `BR-046`(목표선 분모 = 기본 예상 해당 월 매출) ·
`BR-001`(POS 매출은 현금 유입이 아니다)

**관련 문서**: `docs/api-spec/financial-calculation.md` §4 · `docs/api-spec/endpoints/sim.md` [SIM-02] ·
`docs/api-spec/internal/financial.md` [FIN-I01] · `backend/simulation-service/.../engine/domain/MonthlyProjection.java`

**관련 OQ**: `OQ-031`(월별 전망 숫자의 생산자). 이 항목은 그 결정의 **하위 항목**이며 따로 결정할 수 없다.

### 문제

엔진의 월별 결과(`MonthlyProjection.Month`)는 `startingBalance`·`cashIn`·`cashOut`·`endingBalance`뿐이다.
**`revenue`·`operatingExpense`가 없다.** 그런데 계약 세 곳이 그 값을 요구한다.

| 요구 위치 | 필요한 값 | 없으면 |
|---|---|---|
| `SIM-02` `scenarioMonthly[]`·`baselineMonthly[]` | `revenue`, `operatingExpense` | 필수 필드를 채울 수 없다 |
| `financial-calculation.md` §4 `profitabilityMonthly[]`·`effectImpacts[]` | `revenue`, `variableCost`, `contributionMargin`, `operatingExpense`, `operatingResult` | **BE-025의 공헌이익 비교(FR-SIM-011)가 불가능** |
| `prototype-v6.md` §3 `goalEvaluation` | `monthly[].baselineRevenue`, `totalRevenue`, `totalOperatingResult` | **BE-024의 `KEEP_RESERVE` 목표선과 `MAX_REVENUE` 평가가 불가능** |

`MAX_REVENUE`는 특히 심각하다 — 평가 기준 **자체**가 "12개월 계획 매출 합계"인데 그 값을 만들 수 없어
운영 유형 두 개 중 하나가 통째로 성립하지 않는다.

`cashIn`으로 대체할 수 없다. `BR-001`이 POS 매출과 현금 유입을 구분하고, `sim.md` §4가
"`revenue`/`operatingExpense`를 현금 유입/유출로 대신 쓰지 않음"을 명시했다. 정산 주기 때문에
같은 달의 매출과 입금이 애초에 다른 값이다.

### 선택지

| 안 | 내용 | 영향 |
|---|---|---|
| 1 | **Financial이 `FIN-I01.monthlyBaseline[]`에 `revenue`·`variableCost`·`operatingExpense`를 함께 내려준다** | `OQ-031`과 한 번에 결정된다. Financial이 이미 매출 원본(POS·정산)을 갖고 있어 출처가 자연스럽다. Financial 담당자 확인 필요 |
| 2 | Simulation이 `CashflowEntry.category`로 매출을 역산한다 | `BR-001` 위반 위험. 정산 지연 때문에 발생 매출과 시점이 어긋나 `contributionMargin`이 틀린다 |
| 3 | 손익 축을 MVP에서 빼고 현금 축만 남긴다 | `FR-SIM-011`·`FR-SCN-027`을 충족하지 못한다. 요구사항 약화이므로 팀 결정이 필요하다 |

### 결정 전 구현 방침

BE-022의 `coverageThrough`와 같다 — **필수 입력으로 요구하고 없으면 0원·추정으로 채우지 않는다.**

- `goalEvaluation.totalRevenue`·`totalOperatingResult`는 `null`로 둔다.
- `KEEP_RESERVE`에서 `baselineRevenue`가 없으면 `monthlyGoals=null` → `minimumGoalMargin=null`,
  `goalEvaluation.status=NOT_EVALUABLE` + `limitations`에 사유. **0원으로 채우지 않는다** (`BR-007`).
- `MAX_REVENUE`의 목표선은 `max(storeReserveWish, 0) = storeReserveWish`로 만들 수 있다.
  막히는 것은 **순위 평가** 쪽이지 목표선 쪽이 아니다.
- BE-025의 공헌이익 비교(`profitabilityMonthly`·`effectImpacts`)는 착수하지 않고 현금 축 비교
  (`netCashFlow` 차이·`causeContributions`)만 만든다.

**추천**: 1안. `OQ-031`을 결정할 때 같은 자리에서 필드까지 확정한다 — 두 번 물을 일이 아니다.

**2026-09-14 추가 (BE-033)**: 위 표의 세 행 중 **BE-033을 막는 것은 세 번째 행(`goalEvaluation`)뿐이고, 그중에서도 `monthly[].baselineRevenue`만 있으면 된다.** 나비효과가 `REVENUE_RATE_CHANGE`(분모 = 기본 예상 매출)와 `EXPENSE_RATE_CHANGE`(분모 = 기준 비용) 둘뿐이라, **어느 카드가 매출을 늘렸는지 우리가 안다.** 따라서 `계획매출[m] = baselineRevenue[m] × (1 + Σ 적용 중인 REVENUE_RATE_CHANGE)`로 BR-040의 `MAX_REVENUE` 기준을 **`variableCost`·`contributionMargin` 없이** 만들 수 있다. `잔액`이나 `cashIn`으로 대체하는 안은 여전히 배제한다 — 대출 유입(`take-loan` 프리셋이 실재한다)과 비용 절감을 매출과 구분하지 못해 FR-OPT-007에 걸린다.

---

## OQ-037 — BE-023 이후 SIMULATION Job이 실제 FIN-I01 응답으로는 항상 실패한다

**상태**: `OPEN` — 최태선(BE-022/BE-023) · Financial 담당자(FIN-I01, OQ-031) 결정 필요

**관련 요구사항**: `OQ-031`(선행), FR-SIM-003, BR-020, CLAUDE.md §10

### 어떻게 드러났나

2026-09-11 BE-023 REVIEW MODE(architecture-reviewer)에서 지적. `RestTwinSnapshotClient.toMonthlyProjectionInputOrThrow`는 `coverageThrough`를 `baseDate + 29일`로 **정직하게** 선언하는데(OQ-031 미결 — FIN-I01이 아직 `monthlyBaseline`을 안 준다), `MonthlyProjectionInput`은 `coverageThrough`가 `baseMonth+11` 말일에 못 미치면 거부한다. 그 결과 `toMonthlyProjectionInput`은 **현재 FIN-I01 계약 응답으로는 항상 `IllegalArgumentException`을 던진다** — 이 사실 자체는 `RestTwinSnapshotClientMonthlyNormalizationTest`에 이미 테스트로 고정돼 있었다(BE-022 때부터).

BE-023 이전에는 `SimulationJobWorker`가 이 메서드를 부르지 않았다(구 경로는 `fetch()`+`engine.run()`이었다 — OQ-022로 폐기됨). BE-023이 Worker를 `fetchProjectionInputs()`(내부에서 `toMonthlyProjectionInput`을 호출)로 옮기면서, **이 거부가 처음으로 프로덕션 Job 실행 경로에 연결됐다.** 그 결과 실제 Financial 서버를 붙이면 `SIMULATION` 타입 Job이 전부 `INVALID_JOB_INPUT`(재시도 불가)으로 FAILED 한다. Worker·저장 계층(Timeline/Result 컬럼)은 Stub로만 검증됐고, 이 경로로는 검증할 수 없다.

### 선택지와 영향

1. **`OQ-031`이 해결(Financial이 `monthlyBaseline` 등 12개월 입력을 FIN-I01에 추가)될 때까지 BE-023을 Develop에 머지하지 않는다.** 가장 안전하지만 BE-023의 저장 계층 자체는 완성돼 있어 머지를 늦추는 비용이 있다.
2. **머지하되, 이 거부를 `INVALID_JOB_INPUT`과 구분되는 실패 코드(예: `TWIN_PROJECTION_INCOMPLETE`, `retryable=false`)로 분리한다.** 운영이 "사용자 입력이 잘못됨"과 "Financial 계약이 아직 미완성"을 구분할 수 있다. `JobFailure` enum에 값 추가는 API로 노출되는 값 집합을 넓히므로 `docs/api-spec/endpoints/sim.md` §실패와 결과에 반영이 필요하다(BE-023 Spec의 "API 응답 필드 추가·변경 금지" 제외범위와 충돌 여부를 팀이 판단해야 한다).
3. **머지하고 현재 메시지(`OQ-031` 문구 포함)로 둔다.** 코드 변경은 없지만 운영 로그에서 원인 구분이 `INVALID_JOB_INPUT` 뒤 원인 메시지 문자열 검색에 의존한다.

**추천**: 없음 — Financial 쪽 일정(OQ-031 해결 시점)을 모르고 결정하면 안 되는 사안이라 팀 판단이 필요하다. 다만 2번을 택하더라도 OQ-031 자체는 별도로 해결돼야 근본 문제(Job이 실제로 성공)가 풀린다.

**결정 전 구현 방침**: 코드는 현재 상태(정직한 `coverageThrough` 선언, `INVALID_JOB_INPUT`으로 거부)를 유지한다 — 값을 추정해 통과시키지 않는다(FR-TWIN-008 정신과 동일).

**반영해야 할 곳(결정 시)**: `docs/specs/2026-09-10-simulation-result-persistence.md`(머지 조건), `docs/specs/2026-09-10-monthly-projection-engine.md`(OQ-031 해결 반영), 2번 선택 시 `run/domain/JobFailure.java`·`docs/api-spec/endpoints/sim.md` §실패와 결과.

---

## OQ-038 — SIM-01 `horizonMonths`(1~12)가 BE-023 이후 조용히 무시된다

**상태**: `OPEN` — 최태선(BE-023/시뮬레이션 API) 결정 필요

**관련 요구사항**: FR-SIM-003(월별 축은 기준월 포함 **12개월** 고정), `docs/api-spec/endpoints/sim.md` §SIM-01(`horizonMonths` 1~12, 기본 12)

### 어떻게 드러났나

2026-09-11 BE-023 REVIEW MODE(requirement-reviewer)에서 지적. BE-023 이전 `SimulationJobWorker`는 `PlanningPeriod(baseDate, 30, input.horizonMonths())`로 `horizonMonths`를 실제 계산 구간에 반영했다(구 결합 축 `engine.run()` 경로). BE-023이 Worker를 `runDaily`/`runMonthly` 분리 호출로 옮기면서, 월별 축은 FR-SIM-003이 못박은 대로 **항상 정확히 12개월**(`MonthlyProjectionInput`이 `baseMonth+11` 말일을 요구)만 계산한다. `input.horizonMonths()`는 이제 `simulation_run.input_snapshot`에 **기록만 되고 계산에 쓰이지 않는다** — `SimulationInput.parse`는 여전히 1~12 범위를 검증하고, SIM-01 계약도 `horizonMonths`를 그대로 허용한다.

즉 `horizonMonths=6`을 보내도 12개월치가 계산·저장되고, 재현 메타데이터(`input_snapshot.horizonMonths`)에는 6이 남는다 — 저장된 값이 실제로 쓰인 계산 범위를 더 이상 설명하지 못한다(FR-SIM-001 "Engine 입력을 실행 기록에 Snapshot으로 저장"의 취지와 어긋난다).

### 선택지와 영향

1. **SIM-01 계약에서 `horizonMonths`를 월별 축과 무관한 필드로 재정의한다** — 예: 일별 축(30일 고정)에도 월별 축(12개월 고정)에도 쓰이지 않는, 향후 가변 축 도입 전까지의 vestigial 필드로 문서화하고 `docs/api-spec/endpoints/sim.md`에 그 사실을 명시한다. 코드 변경 없음. 계약 문서만 갱신한다.
2. **`horizonMonths != 12`를 접수 시점에 거부한다.** SIM-01 필드의 "1~12 허용"을 사실상 "12만 허용"으로 좁히는 계약 변경이라 BE-023 Spec의 "API 응답 필드 추가·변경 금지" 제외범위를 넘어선다 — 별도 Spec·승인이 필요하다.
3. **월별 축이 `horizonMonths`만큼 가변 개월을 계산하도록 Engine을 바꾼다.** FR-SIM-003("기준월 포함 12개월")을 요구사항 자체에서 다시 여는 것이라 가장 크다. BE-022 소유 범위다.

**추천**: 1번을 최소 조치로 우선 반영하고(문서만 갱신, 코드 변경 없음), 가변 월별 축 필요 여부는 별도로 논의한다.

**결정 전 구현 방침**: 코드는 바꾸지 않는다 — 월별 축은 FR-SIM-003대로 항상 12개월을 계산하고, `input_snapshot.horizonMonths`는 "접수된 요청값"으로만 읽는다(계산에 쓰인 값이라고 문서 어디에도 주장하지 않는다).

**반영해야 할 곳(결정 시)**: `docs/api-spec/endpoints/sim.md` §SIM-01, `docs/specs/2026-09-10-simulation-result-persistence.md` §구현범위 7.

---

## OQ-039 — `simulation_run.scenario_version_id`가 저장 경로에서 항상 NULL이라 AI 조회 JOIN이 매칭되지 않는다

**상태**: `OPEN` — 최태선(BE-023/시뮬레이션 결과 저장) · AI 조회 경로 담당자 결정 필요

**관련 요구사항**: FR-AI-005, FR-AI-016, FR-SIM-019, CLAUDE.md §10

### 어떻게 드러났나

2026-09-11 BE-023 REVIEW MODE(architecture-reviewer)에서 지적. `simulation_run.scenario_version_id`는 `V1__init_simulation.sql`에서 `BIGINT NULL`로 정의돼 있는데, `SimulationRun` 엔티티(`run/domain/SimulationRun.java`)에는 이 필드에 대한 매핑 자체가 없다 — `SimulationJobWorker`가 저장하는 모든 Run은 이 컬럼이 `NULL`이다.

`SimulationResultReadTool.RESULT_SQL`은 `JOIN simulation.scenario_version sv ON run.scenario_version_id = sv.scenario_version_id`를 쓰는데 이건 INNER JOIN이라, `run.scenario_version_id`가 항상 NULL이면 **한 행도 매칭되지 않는다.** `ResultExplanationReader`의 유사 질의도 같은 문제를 가질 가능성이 있다(미확인 — 확인 필요).

**별도로 존재하던 `twin_version_id`의 PK/버전번호 혼용 문제와 `granularity='MONTH'` 오타는 이 발견과 무관하게 이미 브랜치 `S15P21A308-421`(커밋 `67e4566`, "완료된 AI 경로 결함 5건")이 고쳐 Develop에 머지돼 있다.** 그 수정은 `simulation_job`으로 JOIN해 공개 버전 번호를 읽는 방식으로 twin 버전 문제를 해결했지만 `scenario_version_id` 문제는 건드리지 않았다 — Develop 최신 상태에서도 이 OQ의 문제는 그대로 남아 있다(직접 확인: `git show origin/Develop:.../SimulationRun.java`에 매핑 없음).

### 선택지와 영향

1. **`SimulationRun`에 `scenarioVersionId` 필드를 추가하고 Worker가 저장 시점에 채운다.** 값의 출처는 `SimulationJob.scenarioVersionNo`(또는 그에 대응하는 PK)다 — 정확한 대응 관계는 `simulation_job`·`scenario_version` 스키마를 다시 확인해야 한다(공개 번호 vs PK 혼용이 여기서도 반복될 위험이 있다 — S15P21A308-421의 교훈을 그대로 적용해야 한다). Migration 필요 없음(컬럼은 이미 있다), 엔티티·Worker 저장 코드만 수정.
2. **조회 SQL의 JOIN 조건을 다른 경로로 바꾼다** — 예: `simulation_job`을 거쳐 `scenario_version_id`를 얻는다(1번의 twin_version_id 수정과 같은 패턴). 스키마 변경이 없다는 장점이 있지만, 왜 `simulation_run` 자체가 이 값을 저장하지 못하는지 근본 원인은 남는다.

**추천**: 없음 — 두 선택지 모두 AI 조회 경로(`SimulationResultReadTool`)와 `SimulationRun` 저장 경로(BE-023 소유) 양쪽에 걸쳐 있어 담당자 간 조율이 필요하다. 1번이 데이터 모델을 정직하게 만든다는 점에서 선호되지만, `S15P21A308-421`이 이미 2번 패턴(다른 테이블로 JOIN)을 twin_version 문제에 적용했으므로 일관성 관점에서 2번도 고려 대상이다.

**결정 전 구현 방침**: 코드를 바꾸지 않는다. AI 조회 경로가 저장된 SIMULATION 결과를 못 찾는 상태가 계속되지만, 값을 추정해 임시로 채우지 않는다.

**반영해야 할 곳(결정 시)**: `backend/simulation-service/src/main/java/com/ssafy/apseogage/simulation/run/domain/SimulationRun.java`, `run/application/SimulationJobWorker.java`(저장 시점), `ai/toolgateway/infrastructure/SimulationResultReadTool.java`(1번 선택 시 조건 불변, 2번 선택 시 JOIN 변경), `ai/explanation/infrastructure/ResultExplanationReader.java`(같은 패턴 여부 확인).

---

## OQ-040 — `minimumReserve`에 승인된 출처가 없어 프로덕션에서 항상 0원이다 (`BR-006` 무력화)

**상태**: `OPEN` — Auth(`core.store` 소유) · Gateway · Simulation 합의 필요 · 제기: 2026-09-11 (BE-027 문서 감사)

> **2026-09-14 범위 결정 (사용자)**: 입력 경로 신설은 **BE-034 범위 밖**이다. 같은 날 OQ-042를 2안으로 확정해 `minimumReserve`는 **Hard Constraint가 아니라 Soft Target 감점 입력**이 되었으므로, 값이 0원이어도 후보가 잘못 제거되지 않는다. BE-034는 0원 기준으로 구현하고 이 OQ는 `OPEN`으로 남긴다. 다만 `BR-006`·`FR-SIM-006`의 최소 유지 잔액 위반 판정은 **입력 경로가 생기기 전까지 실효가 없다.**

**관련 Requirement**: `FR-SIM-006`(최소 유지 잔액 위반 최초 시점) · `FR-SIM-007` · `BR-006`(위반은
`minimumReserveAmount` 미만) · `BR-007`(월별 보유 목표) · `BR-046`(목표 = `max(희망 잔액, 매출×비율)`) ·
`FR-TWIN-020`(30일 최소 유지 잔액 선과 최초 위반일)

**관련 문서**: `backend/simulation-service/.../run/application/SimulationInput.java` ·
`docs/api-spec/endpoints/sim.md` [SIM-01] · `docs/api-spec/internal/financial.md` [FIN-I01] ·
`docs/api-spec/endpoints/store.md` · `docs/schema-ownership.md`

### 문제

`SimulationInput.parse`가 접수 Snapshot의 `input.minimumReserve`를 읽고 **없으면 0원**으로 채운다.
javadoc도 그렇게 적어 뒀다 — *"SIM-01·FIN-I01 어디에도 없어 `input.minimumReserve`로 받고, 없으면
0원이다 — Scenario/Store 설정 도메인이 붙기 전까지의 **잠정 경로**"*.

그런데 **SIM-01 Body에 그 필드가 없고 FIN-I01 응답에도 없다.** 클라이언트가 보낼 자리가 계약에
없으므로 프로덕션 경로에서 이 값은 **항상 0원**이다. 결과는 조용하다.

| 지표 | `minimumReserve = 0` 일 때 |
|---|---|
| `firstReserveBreachAt` / `firstReserveBreachMonth` | **언제나 `null`** — 위반이 영원히 발생하지 않는다 |
| `reserveBreachMonthCount` | **언제나 0** |
| `minimumReserveMargin` | 최저 잔액과 **같은 값**이 되어 별도 지표의 의미를 잃는다 |
| `reserveRecoveryAt` / `reserveRecoveryMonth` | 언제나 `null` |
| BE-024의 월별 목표 (`BR-046`) | `max(0, revenue×ratio)` 가 되어 희망 잔액 항이 사라진다 |

**틀린 값이 아니라 "안전하다"는 답을 낸다.** 화면은 최소 유지 잔액 선이 0원인 상태로 "위반 없음"을
보여주고, 사용자는 그것을 판정으로 받아들인다. `BR-006`·`FR-SIM-006`이 실질적으로 무력화된다.

이 항목이 BE-027(`입력 무결성`)에 걸리는 이유: 승인된 출처가 없는 값을 **기본값으로 조용히 채우는
것**이 바로 그 업무가 막아야 할 패턴이다.

### 경계 제약

승인된 출처는 `core.store.minimumReserveAmount`다 (`store.md` — 담당 서비스 **Auth / Identity**,
소유 스키마 `core`). **Simulation도 Financial도 `core`를 읽을 수 없다** (CLAUDE.md §6,
`infra/postgres/init/03-roles.sh`의 DB 계정 4개). 그래서 "그냥 조회하면 된다"가 성립하지 않는다.

### 선택지

| 안 | 내용 | 영향 |
|---|---|---|
| 1 | **SIM-01 Body에 `minimumReserve`를 필수 필드로 추가**하고 클라이언트가 보낸다 | 계약 변경 1곳으로 끝난다. 다만 값이 **클라이언트발**이라 변조 가능하고, 화면이 최신 Store 설정을 안 갖고 있으면 낡은 값으로 실행된다 |
| 2 | **Gateway가 접수 중계 시 Auth Internal REST로 조회해 붙인다** | Gateway는 이미 Ownership 판정에 Auth Internal REST를 쓴다. 값 전달은 금융 계산이 아니므로 §5 경계를 넘지 않는다. 접수 가용성이 Auth 장애에 묶인다 |
| 3 | **Simulation이 접수 시 Auth Internal REST를 1회 호출해 Snapshot에 굳힌다** | 서비스 경계상 허용(Internal REST). 접수 트랜잭션 밖 외부 호출이 하나 늘어 `SIM-01`의 `twinVersion` 필수 승격 때 피하려던 것과 같은 문제가 생긴다 |
| 4 | 현행 유지 (0원) | `BR-006`·`FR-SIM-006`·`FR-TWIN-020`을 충족하지 못한 채 시연한다. **위험 지표가 항상 안전하다고 답한다** |

### 결정 전 구현 방침

`SimulationInput`의 현재 동작(없으면 0원)을 임의로 바꾸지 않는다. 대신 **0원이 "설정하지 않음"인지
"정말 0원"인지 구분되지 않는다는 사실**을 결과 `limitations`에 남기는 것을 BE-027 범위로 본다.
값을 추정해 채우지 않는다.

**추천**: **2안.** `twinVersion`·`scenarioVersion`을 클라이언트 필수로 올린 2026-09-09 결정과 달리,
`minimumReserve`는 **사용자가 화면에서 고른 값이 아니라 매장 설정값**이라 클라이언트가 정본을 쥘
이유가 없다. Gateway는 이미 같은 요청에서 Auth를 부르므로 호출이 늘지 않는다.

---

## OQ-041 — FR-OPT-006/BR-046의 "명시적 최소 현금 Hard Constraint", BE-032/CARD-06 기본 흐름에는 별도 입력값을 두지 않는다

**상태**: `RESOLVED` (2026-09-14, 2026-09-14 정정) — 결정: 최태선 (BE-032 담당) · 제기: BE-032 Spec 작성 중

**관련 요구사항**: FR-OPT-006(Highest), FR-OPT-010(Highest), BR-046

### 문제

FR-OPT-006과 BR-046은 둘 다 "현금 부족(잔액 음수)"과 "명시적 최소 현금 Hard Constraint"를
별개 항목으로 나열한다.

> FR-OPT-006: "부채·날짜·현금 부족·**명시적 최소 현금** Hard Constraint를 검사하고 희망 보유
> 목표와 구분해야 한다."
> BR-046: "희망 목표는 Soft Target, **현금 부족 금지와 명시 Hard Constraint는 필수**이며 …"

문언만 보면 사용자가 0원보다 높은 임의의 하한선을 시나리오마다 설정할 수 있다는 것처럼 읽을
여지가 있었다. **CARD-05/06(BE-032 기본 흐름)** 어느 계약에도 그런 별도 금액 입력 필드는 없다
— `search_policy.financial_constraints`를 포함해 입력받을 자리가 없다.

### 정정 (2026-09-14) — 승격 메커니즘은 실제로 존재한다, 다만 BE-032 범위가 아니다

최초 결정은 "승격 메커니즘 자체가 없다"고 판단했으나 틀렸다. `docs/api-spec/endpoints/opt.md`
[OPT-01]("이 미래 살리기" 탐색, 최태선 담당, BE-033/034/035 계열)에 이미 `goal: NO_CASH_GAP |
KEEP_MINIMUM_RESERVE` 필드가 있다. FR-OPT-006이 말하는 "명시적 최소 현금 Hard Constraint"는
**바로 이 `goal=KEEP_MINIMUM_RESERVE` 선택**이다 — 별도 금액을 새로 입력받는 게 아니라, 같은
`storeReserveWish` 값을 OPT-01 탐색 한정으로 Soft Target에서 Hard Constraint로 승격시키는
모드 스위치다(`opt.md` "v6 두 목표와 개선안의 관계" 절 — *"KEEP_MINIMUM_RESERVE는 사용자가
명시적으로 보유 목표를 Hard Constraint로 승격해 재탐색할 때만 사용한다"*).

### 결정

- **BE-032/CARD-06 기본 흐름**: `storeReserveWish`는 항상 Soft Target이다. 승격 선택지가 없고
  미달해도 후보를 유지·점수만 낮춘다. 이 범위에서 하드 제약은 월말 잔액 < 0원(Cash Gap,
  BR-005/FR-SIM-005, 이미 엔진에 구현됨) 하나뿐이다. 월 순현금흐름이 일시적으로 음수인 것만으로는
  후보를 제외하지 않는다(FR-SCN-028·BR-046과 일치).
- **OPT-01/BE-034 탐색 흐름**: `goal=KEEP_MINIMUM_RESERVE`를 고르면 같은 `storeReserveWish`가
  그 탐색 한정으로 Hard Constraint가 된다. 이건 기존 계약(`opt.md`)에 이미 있으므로 이 OQ가 새로
  만드는 게 아니라 재확인이다.
- BE-032는 이 승격 여부를 저장하지 않는다 — `goal`은 OPT-01 요청 필드이지 ScenarioVersion/
  OperatingPolicy에 영속되는 값이 아니다.

| 흐름 | 판정 | 처리 |
|---|---|---|
| CARD-06 기본(BE-032) | 월말 잔액 < 0원 (Cash Gap) | 후보 제외 |
| CARD-06 기본(BE-032) | 월말 잔액 < 희망 잔액(storeReserveWish) | 후보 유지, 점수 감점(Soft Target) |
| CARD-06 기본(BE-032) | 월 순현금흐름 < 0원 (월말 잔액은 0 이상) | 후보 유지 |
| OPT-01 `goal=KEEP_MINIMUM_RESERVE` | 월말 잔액 < 희망 잔액(storeReserveWish) | 후보 제외 (승격된 Hard Constraint) |

### 영향

- CARD-05(탐색 정책 수정)·CARD-06(운영 유형 적용)에 하드 제약 입력 필드를 추가하지 않는다.
- `search_policy.financial_constraints`는 이번 범위(BE-032)에서 값을 채우지 않는다 —
  신규 대출 허용 여부(FR-OPT-011) 등 다른 명시 제약은 이 결정과 별개로 판단한다.
- BE-034(Hard Constraint Validator)는 흐름별로 다르게 판정한다 — CARD-06 기본 흐름에서 나온
  결과는 Cash Gap만 제외 조건, OPT-01에서 `goal=KEEP_MINIMUM_RESERVE`로 들어온 탐색은
  희망 잔액 미달도 제외 조건으로 삼는다. 이 분기는 `opt.md`에 이미 있던 계약이며 BE-034 구현 시
  새로 만드는 게 아니라 그대로 따른다.

**반영 위치**: `docs/specs/2026-09-14-be032-operating-policy-and-card-schedule-storage.md`,
`docs/api-spec/endpoints/card.md` [CARD-06] §4, `docs/api-spec/endpoints/opt.md` [OPT-01]

---

## OQ-042 — OPT-01 폐기로 희망 잔액의 Hard Constraint 승격 경로가 비었다

**상태**: `RESOLVED` — **2안 채택 (사용자 결정, 2026-09-14)** · 제기: 2026-09-14

**관련 요구사항**: `FR-OPT-006`(부채·날짜·현금 부족·명시적 최소 현금 Hard Constraint를 검사하고 희망 보유 목표와 구분) · `BR-046`(희망 목표는 Soft Target, 명시 Hard Constraint는 필수) · `FR-OPT-010`

**관련 OQ**: `OQ-041`(이 항목의 전제). OQ-041의 결론이 OPT-01 폐기로 무효가 되어 생긴 후속이다.

### 문제

`OQ-041`은 2026-09-14에 이렇게 결론지었다.

> CARD-06 기본 흐름에서 희망 잔액(`storeReserveWish`) 미달은 항상 Soft Target(`TARGET_SHORTFALL`)이다.
> 희망 잔액을 **Hard Constraint로 승격**하는 탐색은 `OPT-01`의 `goal=KEEP_MINIMUM_RESERVE`다.

같은 날 BE-033 설계 결정으로 **`OPT-01`이 `DEPRECATED`가 되었다.** 그 결과 승격 경로가 가리키던 곳이 사라졌고, `FR-OPT-006`이 요구하는 "명시적 최소 현금 Hard Constraint"를 사용자가 지정할 방법이 **현재 계약에 없다.**

`CARD-06` 요청 필드는 `operatingPolicy` · `autoPlace` · `expectedScenarioVersion` · `expectedTwinVersion` 넷뿐이고 `goal`에 해당하는 입력이 없다.

### 선택지

| 안 | 내용 | 영향 |
|---|---|---|
| 1 | **`CARD-06` 요청에 `goal`(`NO_CASH_GAP` \| `KEEP_MINIMUM_RESERVE`)을 추가**해 OPT-01의 승격 신호를 그대로 흡수한다 | 계약 변경 1필드. OQ-041의 "별도 금액 입력이 아니라 `goal` 선택 자체가 승격 신호"라는 성질이 보존된다. CARD-06 담당(박상은) 합의 필요 |
| 2 | MVP에서 승격 기능을 **제외**하고 `FR-OPT-006`의 해당 절을 범위 밖으로 명시한다 | 요구사항 약화라 팀 결정이 필요하다(CLAUDE.md §10). Hard Constraint는 Cash Gap 하나로 고정된다 |
| 3 | `OPT-01`을 폐기하지 않고 승격 전용 경로로 남긴다 | BE-033 결정을 되돌린다. 접수 경로가 둘로 갈려 멱등성·Job 범위가 이원화된다 |

**추천이었던 것**: 1안.

### 결정 (2026-09-14, 사용자)

**2안 채택 — 승격 기능을 MVP에서 제외한다.**

- **Hard Constraint는 Cash Gap(월말 잔액 < 0원) 하나로 고정한다.** 모든 흐름에서 동일하며 OQ-041이 설계했던 "흐름별 분기"는 분기 대상이 없어져 **단일 규칙으로 축소**된다.
- 희망 잔액(`storeReserveWish`) 미달은 **언제나 Soft Target**이다 — 후보를 제거하지 않고 `goalEvaluation.status=TARGET_SHORTFALL`로 미달 월·금액을 표시해 감점만 한다.
- `CARD-06`에 `goal` 필드를 **추가하지 않는다.** `opt.md`의 `goal` enum에 남은 `KEEP_MINIMUM_RESERVE`는 실제로 들어오지 않는 값이다.

**채택 이유**: 1안으로 필드를 뚫어도 **값을 채워줄 입력 UI가 프론트에 없다**(2026-09-14 조사에서 `goal`·`storeReserveWish` 입력 0건). 죽은 필드를 계약에 추가하면서 타 담당자(박상은) 소유 문서 변경과 합의 대기를 감수할 실익이 없다. 3안은 같은 날 내린 BE-033의 접수 경로 일원화 결정을 되돌린다.

**요구사항 축소 기록 (CLAUDE.md §10)**: `FR-OPT-006`의 "**명시적** 최소 현금 Hard Constraint" 절은 **MVP 범위 밖**이다. 같은 조의 나머지(현금 부족 검사, 희망 보유 목표와의 구분)는 BE-034가 충족한다. `BR-046`의 "명시 Hard Constraint는 필수"도 같은 범위에서 유예된다. 승격이 필요해지면 1안(`CARD-06`에 `goal` 추가)을 그대로 꺼내 쓸 수 있도록 **구조를 막지 않는다.**

**반영 완료**: `docs/요구사항 정의서.md#work-be-034`, `docs/requirements/FR-OPT.md`(FR-OPT-006·011 주석), `docs/api-spec/endpoints/card.md`(CARD-06 §3·§4), `docs/api-spec/endpoints/opt.md`(§v6, OPT-02 `resultState`), `docs/specs/2026-09-14-be034-hard-constraint-validator.md`

### 함께 확정된 사항 (2026-09-14, 사용자)

| 항목 | 결정 | 근거 |
|---|---|---|
| `minimumReserve` 입력 경로 (OQ-040) | **BE-034 범위 밖.** 값이 채워지기 전까지 목표 미달 감점은 0원 기준으로 동작한다. OQ-040은 `OPEN` 유지 | 입력 API 신설은 3 SP 심판 업무의 범위를 넘는다. 위 결정으로 이 값은 하드 제약이 아니므로 0원이어도 시스템이 깨지지 않는다 |
| 실행 월 **미선택** | 오류가 아니라 미완성 초안. 저장은 허용하고 **Job 접수 시점에 `422 INCOMPLETE_CARD_EXISTS`로 거부**한다. 요구사항 정의서 BE-034 문구에서 "누락"을 제거 | `common.md`의 "일정 미정 초안은 보존" 정책·기존 `CardExecutionValidator` 구현과 일치. 저장 단계 거부는 5단계 편집기의 초안 작성을 불가능하게 하고, 실행 중 실패는 프론트의 "접수 불확실 → 재시도" 루프에 빠진다 |
| 실행 월 **중복·형식·허용 월 밖** | `422 INVALID_EXECUTION_MONTHS` 유지. `CARD-06` §3 오류표에 누락돼 있던 행을 추가 | 기존 코드·계약과 일치 |
| 잠금 이동 거부 코드 | **`CARD_LOCKED`로 통일.** `card.md` 2곳(CARD-03·CARD-07)의 `LOCKED_CARD_MOVE_NOT_ALLOWED`를 치환 | 후자는 `common.md` §8.4에도 `ErrorCode` enum에도 등재된 적이 없어 프론트가 분기할 수 없다. 두 경우의 사용자 메시지가 동일해 구분 실익이 없다 |
| `FR-OPT-011`(신규 대출 허용) | **MVP 제외.** 신규 대출은 후보로 만들지 않는다. BE-034 관련 요구사항에서 삭제 | 입력 경로가 어느 API에도 없고 담당이 미확정이었다. FR-OPT-006과 같은 이유 |
| 불가능 상태 필드 | **`resultState`로 통일.** `OPT-02` 응답에 `resultState`를 추가하고 `feasible`은 하위 호환 파생 필드로 강등 | `feasible`은 2값이라 `OPTIMAL`/`BEST_IN_REDUCED`/`BEST_SO_FAR`를 구분하지 못한다. `card.md`가 이미 `resultState`를 쓰고 있어 그쪽으로 맞추면 두 계약이 같은 필드를 공유한다 |
| `CARD-06`/`CARD-07` `REVIEW` 상태 | **`READY` 전환을 기다리지 않고 현재 계약으로 착수한다.** BE-032 때와 동일 방침 | BE-032/033을 같은 방침으로 만들었다. BE-034만 대기하면 셋의 계약 기준이 어긋난다. **리스크**: 이후 박상은 협의로 `card.md`가 바뀌면 재조정 필요 |

---

## OQ-043 — 추천안 관점 3종이 구형 3유형의 잔재라 운영 유형 2종과 어긋난다

**상태**: `RESOLVED` — **2관점 채택 (사용자 결정, 2026-09-14)** · 제기: 2026-09-14 (BE-035 문서 감사)

> **2026-09-24 부분 대체 (사용자 결정 — 경우의 수 V2)**: 관점 2종(`KEEP_RESERVE`/`MAX_REVENUE`)은 그대로다. 다만 "추천안 정확히 2개"는 **유형별 상위 최대 10개**(각 유형 1등이 추천안)로 바뀌었고, 두 유형 1등이 같은 배치면 하나로 합치지 않고 둘 다 남긴 채 동일 배치를 안내한다(`FR-OPT-008` 개정, Spec `docs/specs/2026-09-24-search-v2-reduction-and-top10-ranking.md`).

**관련 요구사항**: `FR-AI-007`(안정성·일정 유지·성장 유지 Rescue Plan 최대 3개) · `FR-RES-003`(최대 3개 동시 비교) · `FR-OPT-008`(두 운영 유형의 추천 배치 비교) · `BR-040`(운영 유형 2종)

**관련 문서**: `docs/api-spec/endpoints/opt.md` [OPT-02] `plans[].perspective` · `docs/ERD.sql` `simulation.optimization_candidate.perspective` · `docs/api-spec/endpoints/ai.md` §Rescue Plan 관점 · 화면 `SCR-10`

**관련 OQ**: 없음

### 문제

운영 유형은 구형 3종(`STABLE`/`BALANCED`/`GROWTH` — 안정형/균형형/성장형)에서 **2종(`KEEP_RESERVE`/`MAX_REVENUE`)으로 확정**됐다(`prototype-v6.md` §25, 요구사항 정의서 BE-032 완료 기준 "구형 3유형은 이력 조회 전용").

그런데 추천안(Rescue Plan)의 `perspective`는 여전히 **3종(`STABILITY`/`SCHEDULE`/`GROWTH`)**이다. 문서는 "운영 유형과는 다른 축"이라고 방어한다(`ERD.sql` `optimization_candidate.perspective` 주석, `opt.md` §v6). 그러나 이름이 구형 3유형과 거의 겹치고(`GROWTH`가 양쪽에 있다), 유형을 2개로 줄인 단순화의 취지와 어긋난다.

사용자 관점에서도 깨진다 — **"지키기형"을 고른 사용자에게 결과가 "일정 유지 우선안"을 내밀면 무슨 축인지 알 수 없다.**

한편 `FR-OPT-008`은 애초에 이렇게 요구한다:
> "동일 입력 기준으로 **지키기형·최고 매출형의 추천 배치를 비교**하고 사용자가 한 안을 선택할 수 있어야 한다. **동일 배치는 중복 안내한다.**"

즉 요구사항 자체가 **2개를 나란히 놓고 비교하라**고 말하고 있었다.

### 선택지

| 안 | 내용 | 영향 |
|---|---|---|
| 1 | 3관점 유지 (`STABILITY`/`SCHEDULE`/`GROWTH`) | 문서 주장대로 "다른 축"을 지킨다. 구형 잔재가 남고 사용자가 두 축을 혼동한다 |
| 2 | **2관점으로 통일** (`KEEP_RESERVE`/`MAX_REVENUE`) | `FR-OPT-008`과 정확히 일치. 유사 후보 제거가 크게 단순해진다 — 서로 다른 기준의 1등이라 자연히 다르고, 같으면 "동일 배치"로 안내하면 된다 |
| 3 | 관점 라벨 제거, 순위순 N개 | 사용자가 "왜 이 순서인지"를 알 수 없다 |

### 결정 — 2안 채택

- **추천안(`OPT-02 plans[]`)은 정확히 2개다** — `KEEP_RESERVE` 기준 1등, `MAX_REVENUE` 기준 1등.
- 두 유형이 **같은 배치**를 가리키면 후보를 하나만 남기고 **"두 유형 추천이 같습니다"로 안내**한다(`FR-OPT-008`).
- `perspective` enum을 `KEEP_RESERVE` \| `MAX_REVENUE`로 교체한다.

**채택 이유**: `FR-OPT-008`이 원래 요구하던 형태이며 "동일 배치는 중복 안내한다"까지 그대로 들어맞는다. 별도의 유사도 임계값·다양성 계산을 설계할 필요가 없어져 BE-035의 범위가 줄어든다. 사용자에게도 "안전하게 가면 이것, 매출 노리면 이것"이 가장 이해하기 쉽다.

**요구사항 축소 기록 (CLAUDE.md §10)**: `FR-AI-007`·`FR-RES-003`·화면 `SCR-10`의 **"최대 3개"를 "최대 2개"로 낮춘다.** `FR-AI-007`의 "안정성·일정 유지·성장 유지" 3관점 서술도 2관점으로 교체한다. 세 번째 Trade-off 축이 필요해지면 enum 확장으로 되돌릴 수 있도록 **구조를 막지 않는다.**

### 함께 확정된 사항 (2026-09-14, 사용자)

| 항목 | 결정 | 근거 |
|---|---|---|
| `FR-SIM-023`(개선안 재계산) | **유지.** "다시 계산한 후보"는 조회 시점 재실행이 아니라 "AI가 지어낸 숫자가 아니라 Engine이 계산한 후보"라는 뜻이다 | 후보는 `optimization_candidate.simulation_result_id`로 이미 영속화된다. 인수 조건 "AI가 숫자를 임의 생성하지 않는다"가 근거. 조회는 저장된 후보를 꺼내는 것이라 비용이 낮다 |
| `SIM-02 improvementSuggestions` 개수 | **상위 10개**를 순서대로 내려준다(`is_duplicate=false` 중 순위순) | 프론트가 "다음 안 보여주기"로 하나씩 순환 표시한다. 10개를 한 번에 내려주고 **서버는 순환 상태를 보유하지 않는다** — 세션 상태를 만들면 새로고침·기기 변경에서 깨진다 |
| 개선안 화면 전환 | "목록 전체 펼침" → "하나씩 + 다음 보기"는 **FE-014(박재명) 범위** | 백엔드는 10개 제공까지. 타 담당자 소유 화면을 무단 변경하지 않는다 |
| `optimization_candidate.score` | **`NULL`로 둔다.** 컬럼은 삭제하지 않고 ERD 주석만 교정 | 순위가 사전식이라 후보당 점수 스칼라가 존재하지 않는다(BE-033 `LexicographicRanking` — "가중합이 아니다"). 실제 점수는 (카드 × 허용월)당이며 열거 순서용이다. 컬럼 삭제는 마이그레이션을 유발한다 |
| 허용오차 `e` | **기본값 5%.** 실측 후 조정 | BE-033 Spec이 값을 미정으로 남겼다(§5, §허용오차). 너무 작으면 밴딩이 무의미하고 너무 크면 1단계 기준이 사실상 무시된다 |
| 후보 유지 개수 `K` | **20** | BE-033 Spec이 "대안 3개와 유사 후보 제거(BE-035) 여유를 고려해 정하되 이 Spec에서 확정하지 않는다"고 넘겼다. 추천안 2개 + 개선안 10개를 뽑고도 여유가 있다 |
| BE-035 착수 시점 | **OQ-036(매출 축) 해소를 기다리지 않고 착수한다.** 순위 계산 자리를 비워둔 채 계약·유사 후보 표시·추천 선정 골격을 먼저 만든다 | 매출 숫자는 Financial 소유라 대기 시 스프린트를 통째로 잃는다. 도착 전까지 `NOT_EVALUABLE` 유지, 0원·추정 금지(BR-007) |
| Rescue Plan 구성 소관 | **BE-035.** BE-036은 "유효 후보 0건일 때 재탐색"이 본업 | `FR-AI-007`·`FR-RES-003`이 두 업무에 동일 배정돼 있었다. BE-036의 선행이 BE-035다 |

**반영 완료**: `docs/요구사항 정의서.md#work-be-035`
**반영 예정**: `docs/requirements/{FR-OPT,FR-AI,FR-RES}.md`, `docs/api-spec/endpoints/{opt,sim}.md`, `docs/ERD.sql`(주석), Jira `S15P21A308-283`

---

## OQ-044 — BE-036의 실질 범위가 소진되어 업무가 비었다

**상태**: `RESOLVED` — **BE-036 폐기 (사용자 결정, 2026-09-14)** · 제기: 2026-09-14 (BE-036 문서 감사)

**관련 요구사항**: `FR-OPT-009`(제한 재탐색, Highest) · `FR-OPT-012`(확장형 검색 모듈, Medium) · `FR-OPT-010`(불가능 상태)

**관련 문서**: `docs/요구사항 정의서.md#work-be-036` · `docs/specs/2026-09-14-be034-hard-constraint-validator.md` §5 · `docs/api-spec/endpoints/{card,opt}.md`

**관련 OQ**: `OQ-043`(BE-035 결정, 선행) · `OQ-036`(매출 축) · `OQ-040`(승인된 입력 출처 없는 값)

### 문제

BE-036 업무명은 "제한 재탐색·무해결 상태·확장형 검색 모듈"인데, 2026-09-14 감사 결과 **세 구성요소가 모두 소진됐다.**

| 구성요소 | 상태 |
|---|---|
| **무해결 상태** (`FR-OPT-010`) | `FR-OPT.md:30`과 BE-034 Spec §5가 **BE-034 소유로 확정**. BE-036 완료 기준과 산출물이 겹쳐 두 업무가 서로 상대방 것이라고 가리키는 상태였다 |
| **제한 재탐색** (`FR-OPT-009`) | 입력 경로가 없다 — `search_policy.max_retries`·`searchable_variables` 컬럼은 V1부터 있으나 유일한 입력 API인 `CARD-05`(박상은)가 미구현이고 프론트 호출 0건. 게다가 정본 `card.md:984`가 **"프론트는 재시도 버튼이 아니라 제약 완화 안내를 보여준다"**고 명시해 사용자 트리거 재탐색을 금지한다 |
| **확장형 검색 모듈** (`FR-OPT-012`) | 교체할 두 번째 Solver가 없다. 현재 `AutoPlacementSearch`·`RankSumEnumerator`·`CandidateEvaluator`·`LexicographicRanking`이 전부 `final class` + `static`이며, 인터페이스를 뽑는 것은 CLAUDE.md §8이 금지한 speculative abstraction이다. 살아있는 API 인용도 0건 — 유일한 인용처 `opt.md:33`이 `DEPRECATED`된 OPT-01의 요구사항 표다 |

관련 요구사항이 문서상 15개였으나 실제로 BE-036에 남는 것은 `FR-OPT-009`·`FR-OPT-012` 2개뿐이었다.

### 선택지

| 안 | 내용 | 영향 |
|---|---|---|
| 1 | 원안 유지 | 아무도 만들지 않는 업무가 남는다. 매출 축(OQ-036)까지 막혀 있어 착수 자체가 불가 |
| 2 | 범위 축소해 존치 (SP 3→1) | `FR-OPT-009` 하나만 남는데 그것도 계약이 금지한다 |
| 3 | **폐기** | `FR-OPT-009`·`FR-OPT-012`를 MVP 제외로 확정. 무해결 상태는 BE-034가 마저 만든다 |

### 결정 — 3안 채택 (폐기)

- **BE-036을 폐기한다.** Jira `S15P21A308-291`은 본문에 폐기 사유를 남기고 상태 변경은 담당자가 직접 한다.
- **`conflicts` 생성은 BE-034 소유로 확정한다.** BE-034 Spec §5의 생성 규칙(`{제약종류}({카드명} {실행월})`, 카드 오름차순 → 실행월 오름차순)을 그대로 구현한다.
- **`minimumRelaxations`("뭘 풀면 가능해지는지")는 MVP 제외한다.** 항상 빈 배열이다.

**채택 이유**: 세 구성요소가 각각 다른 이유로 소진됐고 남은 것이 없다. `conflicts`는 탐색 시작 시점에 이미 알고 있던 입력(잠긴 카드·허용월·고정 조건)을 나열하는 것이라 BE-034 범위 안에서 싸게 끝난다. 반면 `minimumRelaxations`는 "어느 제약을 얼마나 풀면 해가 생기는지"를 역산해야 해서 별도 탐색이 필요하다 — 사용자는 `conflicts` 목록만으로도 무엇을 풀어야 할지 판단할 수 있다.

**요구사항 축소 기록 (CLAUDE.md §10)**:

- **`FR-OPT-009`(제한 재탐색) — MVP 제외.** Highest이지만 입력 경로가 없고 정본 계약이 사용자 트리거를 금지한다. 사용자가 `conflicts` 안내를 보고 제약을 고쳐 CARD-06을 다시 호출하는 흐름으로 대체한다. 이는 새 `optimization_run`이므로 인수 조건의 "횟수와 변경 변수 기록"(`retry_no`·`retried_variables`)은 충족하지 않는다. **컬럼은 남겨두어 구조를 막지 않는다.**
- **`FR-OPT-012`(확장형 검색 모듈) — MVP 제외.** 두 번째 Solver가 실제로 필요해질 때 인터페이스를 뽑는다.
- **`FR-OPT-010`의 "최소 완화 조건" 절 — MVP 제외.** "충돌 조건 반환"은 BE-034가 충족한다. `E2E-05`의 인수 문장에서 최소 완화 조건 표시를 제외한다.

### 함께 확인된 사항 (2026-09-14)

| 항목 | 내용 |
|---|---|
| `INFEASIBLE` 판정이 `FR-OPT-010` 인수 조건을 어길 수 있다 | `AutoPlacementSearch.java:123-146` — 후보 목록이 비면 `INFEASIBLE`인데, 그 목록에서는 Cash Gap 위반뿐 아니라 `expansionResolved=false`·`goalEvaluable=false` 후보도 이미 빠져 있다. OQ-036으로 목표 평가가 전부 불가가 되면 **Cash Gap이 하나도 없어도 `INFEASIBLE`이 나온다.** 인수 조건 "희망 목표 미달만으로 `NO_VALID_PLACEMENT`를 반환하지 않는다"와 충돌한다 — **BE-034에서 두 원인을 분리해야 한다** |
| `reduction_rounds` 컬럼 부재 | ~~`searchEvidence.reductionRounds`(`card.md:899`)를 영속할 컬럼이 DB에 없다(V1·V15 모두). AI-003(Track B 축소) 착수 시 마이그레이션이 필요하다~~ → **해소(2026-09-14)**: `V16__optimization_run_reduction_rounds.sql`이 `simulation.optimization_run.reduction_rounds INT NOT NULL DEFAULT 0`을 추가했고 `JdbcOptimizationRunRepository.save`가 `retry_no`와 함께 같은 값을 쓴다 (Spec `docs/specs/2026-09-14-ai003-track-b-search-reduction.md`) |
| `retryCount` 설명 불일치 | `card.md:895`는 "AI 축소 재시도 횟수 (FR-OPT-009)", `opt.md:277`은 "재탐색 횟수"로 서로 다르다. `FR-OPT-003`(축소)과 `FR-OPT-009`(재탐색)는 정반대 방향인데 한 필드에 섞여 있다. `FR-OPT-009` MVP 제외에 따라 **`retryCount`는 AI 축소 카운터(AI-003 소유)로 일원화**한다 |
| BE-033 잔여 | Worker의 `OPTIMIZATION` 차단(`SimulationJobWorker.java:272`)이 살아 있고 `optimization_run`·`optimization_candidate` 영속 코드가 0건이다. `optimization/{application,infrastructure,presentation}`이 빈 디렉터리다 |

**반영 예정**: `docs/요구사항 정의서.md#work-be-036`·`#work-be-034`·`E2E-05`·오류처리 표, `docs/requirements/{FR-OPT,FR-AI,FR-RES,FR-SIM}.md`, `docs/api-spec/endpoints/opt.md`, `docs/specs/2026-09-10-simulation-golden-regression.md`, Jira `S15P21A308-291`

---

## OQ-045 — AI-003의 범위와 Track B 축소 루프의 소유권

**상태**: `RESOLVED` — **축소 전용 재정의 + AI 루프 소유 (사용자 결정, 2026-09-14)** · 제기: 2026-09-14 (AI-003 문서 감사)

**관련 요구사항**: `FR-OPT-002`·`FR-OPT-003`(탐색공간 축소) · `FR-OPT-004`(모든 후보는 Engine으로 계산) · `FR-AI-009`(최적이라 강요 금지) · `FR-AI-010`(AI가 금융 숫자 만들지 않음) · `FR-AI-013`(AI 장애 시 서비스 유지) · `NFR-002`(결정론) · `NFR-013` · `NFR-034`

**관련 문서**: `docs/요구사항 정의서.md#work-ai-003` · `docs/api-spec/internal/ai.md` §"AI Service의 위치"·§"LangGraph를 쓸 수 있는 범위" · `docs/specs/2026-09-14-be033-auto-placement-candidate-search.md` §6 · `docs/api-spec/endpoints/card.md` (CARD-06 `202` 경로)

**관련 OQ**: `OQ-015`(AI Service 위치, 선행) · `OQ-016`(AI 장애 응답) · `OQ-036`(매출 축) · `OQ-043`·`OQ-044`

### 문제

AI-003("Engine 추천 실행 월·제약 미충족 사유 설명 구현")의 감사에서 세 가지가 드러났다.

1. **원래 범위인 "설명"에 대응하는 API가 없다.** 실행 월 설명 문자열은 이미 Backend 소유 필드로 정의돼 있다 — `OPT-02 plans[].selectionReason`(BE-035), `CARD-06 placements[].reason`(BE-033). AI가 이 필드를 채우면 Engine 결과의 추적성이 깨진다(CLAUDE.md §7). 결과 설명은 별도로 `AI-06`(고대영)이 이미 구현을 끝냈다.
2. **2026-09-14에 BE-033에서 이관된 Track B 축소의 내부 계약이 통째로 비어 있다.** `AI-I01`~`AI-I03` 어디에도 `N`·목표 `N`·(카드 × 월) 점수·우선순위 응답 스키마가 없고, `AI-I03`의 `target` enum에도 해당 값이 없다. 구현 0%.
3. **루프 소유권이 문서마다 다르다.** BE-033 Spec §6은 "Spring이 루프를 돌고 AI는 우선순위만 준다"인데, 실무적으로는 AI가 라운드를 돌며 스스로 종료를 판정하는 편이 자연스럽다.

### 결정

**① AI-003을 Track B 탐색공간 축소 전용으로 재정의한다.** 업무명을 "CARD-06 Track B 탐색공간 축소 구현"으로 바꾼다. 관련 요구사항을 23개에서 9개로 교정했다.

**② 루프는 AI가 소유한다.** Spring이 `AI-I04`를 **한 번** 호출하고, LangGraph가 그 단일 호출 안에서 최대 3라운드를 돌아 최종 축소안만 반환한다.

이는 `OQ-015`를 뒤집지 않는다 — `internal/ai.md` §"LangGraph를 쓸 수 있는 범위"가 이미 **"단일 호출 안에서만 쓴다 — 프롬프트 체이닝, 구조화 출력 재시도, 조건부 분기, **상한 있는 재생성 루프**"**를 허용했고, 이 설계가 정확히 거기 해당한다. `OQ-015`의 5가지 근거를 모두 만족한다:

| `OQ-015` 근거 | 이 설계에서 |
|---|---|
| AI가 루프를 소유하면 턴 간 상태를 들어야 한다 | 단일 호출 안이라 상태를 들지 않는다 |
| 탐색 상한은 숫자 판정이다 | **`N_TARGET`은 Spring이 준다.** AI는 도달 여부만 판정 |
| LLM은 Tool 실행 권한이 없다 | LangGraph 노드가 HTTP·DB를 부르지 않는다 |
| 생성자와 검증자가 분리된다 | Spring이 최종 결과를 재검증한다(fail-closed) |
| Job 워커가 루프의 자연스러운 주인 | Track A/B 분기와 전수 탐색 바깥 루프는 여전히 Spring |

**다만 BE-033 Spec §6은 고쳐야 한다** — "몇 개를 남길지는 BE-033이 역산한다" · "매 라운드 BE-033이 검증한다" · "종료 판정은 BE-033이 수행한다" 세 문장이 뒤집혔다. 담당자가 BE-033 세션에 직접 수정을 지시했다.

**③ `N` 계산은 LLM에게 맡기지 않는다.** 라운드마다 남은 조합 수는 AI Service 내부의 결정론적 파이썬 함수가 곱셈으로 구해 AI에게 알려준다. LLM 산수 오류로 목표 미달을 "달성"으로 오판하면 60초 예산이 터진다.

**④ 검증은 두 겹이다.** LangGraph 내부에서 라운드마다 3항목 검증, Spring이 최종 1회 재검증(실패 시 축소를 버리고 Track A로 강등).

**⑤ 예산 초과 시 부분 축소안을 반환한다.** 안 줄인 것보다 낫다. Spring 쪽 타임아웃 초과·AI 무응답이면 축소 없이 Track A.

**⑥ 재현성**: 축소 호출은 `temperature=0`, 산출된 축소 결과를 `optimization_run`에 저장해 같은 `(scenarioVersion, twinVersion, operatingPolicy)`면 재호출하지 않는다.

**⑦ (카드 × 허용월) 점수 기준을 확정한다.** Spring이 계산해 0~100으로 정규화한 뒤 넘긴다. 사전식이며 가중합이 아니다.

| 운영 유형 | 1순위 | 2순위 | 3순위 |
|---|---|---|---|
| `KEEP_RESERVE` | 월말 목표 미달 **금액** | 미달난 **달 수** | **최저 잔액** |
| `MAX_REVENUE` | 12개월 **계획 매출 합계** | 운영손익 | **최저 잔액** |

`MAX_REVENUE`의 1·2순위는 `OQ-036`으로 비어 있어 **실질 기준이 최저 잔액 하나**다. 이는 `BR-040`이 금지한 "**잔액 합계**로 매출을 대신하기"가 아니다 — 합계가 아니라 최저값이며 `LexicographicRanking.rankMaxRevenue`가 이미 3순위로 쓰는 값이다.

근거: `BR-046`이 "`MAX_REVENUE`의 비율 항은 0"이라 정했고 `OQ-040`으로 사업장 최소 유지 희망 잔액이 항상 0원이므로, `MAX_REVENUE`의 월말 목표선은 `max(0, 0) = 0`이다. **즉 목표 미달 금액·미달 달 수가 모든 후보에서 0이 되어 변별력이 없다** (Cash Gap 위반 후보는 이미 하드 제약으로 제거된 뒤다). 최저 잔액 말고는 줄 세울 값이 없다.

**두 운영 유형 모두 Track B 축소를 사용한다.** 매출 자료가 없는 동안에는 결과에 `NOT_EVALUABLE` + `limitations`("매출 자료가 없어 매출 기준 평가를 건너뛰고 잔액 기준으로 후보를 줄였다")를 반드시 남긴다. 조용히 지키기형처럼 동작하지 않는다(`BR-007`). 매출이 도착하면 1순위가 그대로 살아나므로 순서를 바꿀 필요가 없다.

**요구사항 축소 기록 (CLAUDE.md §10)**

- **"추천 실행 월·제약 미충족 사유의 문장 설명" — MVP 제외.** 해당 문자열은 Engine이 이미 생산하며(`selectionReason`·`reason`), 결과 설명은 `AI-06`이 담당한다. AI가 Engine 결과 필드를 덮어쓰는 구조를 만들지 않는다.
- **`AI-08`·`AI-09`(AI CFO Agent 실행·결과 조회) 폐기.** 설명 범위 제외로 소비처가 사라졌다. **업무 `AI-008`("AI 카드 영향 요약·결과 설명 Orchestration PoC")의 존폐는 별도 확인이 필요하다** — 엔드포인트 `AI-08`과 업무 `AI-008`은 다른 것이다.

**반영 완료**: `docs/요구사항 정의서.md#work-ai-003`
**반영 예정**: `docs/api-spec/internal/ai.md`(`AI-I04` 신설·소비자 표), `docs/api-spec/endpoints/card.md`(종료 조건 4가지·예산 12초), `docs/api-spec/endpoints/ai.md`(`AI-08`·`AI-09` `DEPRECATED`), `docs/requirements/{FR-AI,FR-OPT}.md`, Jira `S15P21A308-293`

---

## OQ-046 — BE-044의 범위와 Preview 결과의 저장·이름 정책

**상태**: `RESOLVED` — **미리보기 배선 전용으로 재정의 (사용자 결정, 2026-09-14)** · 제기: 2026-09-14 (BE-044 문서 감사)

**관련 요구사항**: `FR-SIM-016`(편집기 미리보기와 최종 결과 구분) · `FR-SIM-017`(미리보기 결정론) · `FR-SIM-018`(Result 기준 시점·버전 포함) · `FR-SCN-016`(편집 세션 배치 메모와 영속 초안 구분) · `BR-016`(Preview를 저장·비교·알림 판정에 쓰지 않는다)

**관련 문서**: `docs/요구사항 정의서.md#work-be-044` · `docs/api-spec/endpoints/card.md` [CARD-08] · `docs/api-spec/endpoints/sim.md` [SIM-02] · `docs/api-spec/internal/simulation.md` · `docs/specs/2026-09-11-simulation-input-integrity.md` · `docs/specs/2026-09-11-dashboard-goal-metrics.md`

**관련 OQ**: `OQ-035`(DASH-01과 SIM-02의 이름 충돌, 선행) · `OQ-036`(매출 축) · `OQ-043`·`OQ-044`·`OQ-045`

### 문제

BE-044 감사에서 넷이 드러났다.

**1. 소비 측 방어는 완성돼 있고 생산 측이 통째로 없다.** BE-021~027이 저장 거부(`422 PREVIEW_RESULT_NOT_SAVABLE`)·AI Tool 제외(`result_type IN ('FINAL','REEVALUATED')`)·AI 설명 거부(`409 EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW`) 3종을 이미 구현했다. 그런데 `SimulationRun.java`가 `resultType`을 항상 `"FINAL"`로 하드코딩해 **`PREVIEW` 행을 만드는 코드가 0건**이고, 미리보기 API인 `CARD-08`도 구현 0건이다. 모든 PREVIEW 테스트가 `UPDATE ... SET result_type='PREVIEW'`로 픽스처를 조작한다.

**2. 결과 종류 필드가 두 이름이고, 그중 하나는 DB 컬럼과 정반대로 붙어 있다.**

```
DB  simulation_run.run_type    = BASELINE / SCENARIO / CANDIDATE / REEVALUATION / BACKTEST
DB  simulation_run.result_type = PREVIEW / FINAL / REEVALUATED / BACKTEST

API SIM-02  "runType"     ← 담는 값은 result_type 이다 (이름이 반대)
API RES-06  "resultKind"  ← 같은 값, 다른 이름
```

**3. `410 RESULT_EXPIRED`를 던질 경로가 없다.** `SIM-02`(최종 결과 조회)에 선언돼 있는데 `CARD-08`은 Preview를 응답으로만 주고 재조회 엔드포인트가 없다. 만료 조건·TTL 수치도 명세 어디에도 없고, `internal/simulation.md`가 "만료되는 개념 자체가 아직 구현되지 않았다"고 명시했다.

**4. 완료 기준을 담당자가 단독으로 못 채운다.** "`SIM-02`·`DASH-01`·`SCN-01`의 KPI와 월별 배열이 일치한다"인데 `DASH-01`·`SCN-01`이 **박재명 팀장 소유**이고 `DASH-01`은 구현 0건, `SCN-01`은 HTTP Controller와 히스토리 필드가 없다. 게다가 세 API가 같은 값을 다른 이름으로 부른다.

### 결정

**① 결과 종류 필드명을 `resultKind`로 통일한다.** `SIM-02`의 `runType`을 `resultKind`로 바꾼다.

채택 이유: `common.md`의 enum 정본 이름이 "결과 종류"이고 DB `result_type`과 의미가 맞는다. `runType`은 `simulation_run.run_type`(값 도메인이 전혀 다르다)과 헷갈려 이미 필드명 오배치 사고를 냈다.

**② `PREVIEW` 결과를 저장하지 않는다.** `CARD-08`은 계산해서 응답만 주고 끝이며 `resultId`를 발급하지 않는다(`prv_` 접두사를 쓰지 않는다). `CARD-06` `200` 경로와 동일한 방식이다.

채택 이유: 편집 중 그래프는 화면이 들고 있고 카드를 또 옮기면 새로 계산해 덮어쓴다. **재조회할 이유가 없다.** 저장하면 TTL·정리 배치·만료 조회 오류가 줄줄이 따라오는데 얻는 게 없다.

**③ `410 RESULT_EXPIRED`를 `sim.md`에서 삭제한다.** ②에 따라 만료 개념 자체가 필요 없다.

**대신 `previewStatus`·`inputVersion`을 `CARD-08` 응답에 신설한다.** 진짜 위험은 만료가 아니라 **응답 순서 역전**이다 — 카드를 빠르게 여러 번 옮기면 늦게 도착한 과거 응답이 최신 그래프를 덮어쓴다. 요청의 `inputVersion`을 응답에 그대로 돌려주고, 프론트는 자기 최신 값과 다르면 버린다. 입력이 바뀐 기존 Preview는 `previewStatus=STALE`로 표시한다.

**④ 범위를 `SIM-02`로 좁히고 필드 정렬 규약만 확정한다.** `SIM-02`를 12개월 배열·KPI의 정본으로 선언하고, 다른 API가 맞춰야 할 이름 대응표를 `sim.md` [SIM-02] 머리말에 둔다. `DASH-01`·`SCN-01`의 실제 필드 변경·구현은 소유자(박재명 팀장)가 한다.

정렬 대상: `historicalActualMonthly`↔`historicalMonthly` · `scenarioMonthly`↔`forecastMonthly` · `dataBasis`↔`dataQuality` · `monthlyRisk.riskBasis.resolution`↔`forecastSummary.riskResolution`. `OQ-035`가 이미 "DASH-01 이름을 SIM-02에 맞춘다"로 방향을 냈다.

**⑤ 관련 요구사항을 48개에서 5개로 교정한다.** 12개월 배열 계산·저장·조회, 일별/월별 지표 분리(V8), `basis` 버전 조회는 **BE-021~027이 이미 끝냈다.**

### 함께 확정된 사항

| 항목 | 결정 | 근거 |
|---|---|---|
| 도달하지 않는 방어 코드 | Preview를 저장하지 않으므로 소비 측 방어 3종(`422`/`409`/Tool 제외)이 당분간 도달하지 않는다. **삭제하지 않고 "현재 도달하지 않는 방어"임을 주석에 명시**한다 | 나중에 저장 정책이 바뀔 때 방어가 없으면 사고가 난다. 테스트도 이미 다 있다 |
| 평가 이력 목록 조회 API | **MVP 제외.** `SCN-01`·`SCN-03`의 최신 1건(`savedEvaluation`+`latestReevaluation`)으로 충분하다 | `res.md`가 "여러 재평가 이력을 보존한다"(`FR-RES-012`·`FR-RES-020`)고 규정했으나 나열 조회 계약이 없고 화면도 없다. `common.md`의 enum `SAVED_SNAPSHOT`\|`LATEST_REEVALUATION`도 어느 응답 필드에도 쓰이지 않는다 |
| `BACKTEST` | enum에 유지. QA-009 범위 | 현재 어느 API 응답 필드에도 쓰이지 않고 `backtest` 패키지도 비어 있으나, 백테스트 업무가 살아 있다 |
| `CARD-08` 응답에 12개월 배열 신설 | `monthly[].month`·`endingBalance`·`netCashFlow` 추가 | Jira `S15P21A308-287` 인수 기준이 요구하는데 명세 응답 표에 배열 자체가 없었다. `netCashFlow`를 잔액 대신 표시하지 않는다는 규칙도 함께 명시 |
| `simulation_run.run_type` V1 COMMENT 오류 | 주석이 `BASELINE/SCENARIO/CANDIDATE/REEVALUATION/BACKTEST`인데 실제 저장값은 Job의 `SIMULATION/OPTIMIZATION/REEVALUATION`이다. 주석을 실제에 맞춘다 | 값 도메인 불일치 |
| `result_type`·`run_type` DB CHECK 제약 | **추가하지 않는다** | `optimization_run.result_state`는 V15에서 CHECK를 걸었으나, 이쪽은 쓰기 경로가 `SimulationRun.completed()` 하나뿐이라 코드로 이미 고정된다. 마이그레이션 추가의 실익이 낮다 |
| 알림 경로의 PREVIEW 배제 | **강제 추가하지 않는다** | Preview를 저장하지 않으므로 알림 판정에 Preview가 흘러들 경로 자체가 없다. `alt.md`에 `PREVIEW` 언급이 0건인 것이 문제가 되지 않는다 |
| `engineVersion` 형식 | 형식 규약을 정하지 않고 **불투명 문자열로 동등 비교만** 한다 | 현재 `"1.3.0"`/`"sim-1.2.0"`/`"engine-v6-review"` 3종이 혼재하나, `sim.md`가 이미 "소비자는 비교·재현 키로만 쓰고 특정 버전을 가정하지 않는다"고 규정했다 |

**요구사항 축소 기록 (CLAUDE.md §10)**

- **`FR-RES-012`·`FR-RES-020`의 "여러 재평가 이력 보존" 중 조회 부분 — MVP 제외.** 보존은 유지하되 나열 조회 API를 만들지 않는다.
- **BE-044 완료 기준의 "세 API 일치" — 규약 확정으로 대체.** `DASH-01`·`SCN-01`이 타 담당자 소유이고 구현 전이라 검증이 불가능하다.

### 남은 협의 (박재명 팀장)

| # | 내용 |
|---|---|
| 1 | `DASH-01`의 `historicalMonthly`·`forecastMonthly`·`dataQuality`·`riskResolution`을 `SIM-02` 이름으로 정렬 (`OQ-035` 1안) |
| 2 | `dash.md` 검증 항목이 "`SIM-02` `monthlyRisk`의 **같은 이름** 필드와 일치"를 요구하는데 실제 두 필드는 이름이 다르다 — **명세 자기모순** |
| 3 | `SCN-01` `savedEvaluation.minimumBalance` — `OQ-035`가 폐기한 이름이 여기만 남았고 일별/월말 어느 해상도인지 명세에 없다 |
| 4 | `RES-06`에 `baseMonth`·`engineVersion`이 없어 `res.md`가 요구하는 "동일 기준 검증"이 응답만으로 불가능하다 |

**반영 완료**: `docs/요구사항 정의서.md#work-be-044`, `docs/api-spec/endpoints/card.md`([CARD-08] 머리말·응답), `docs/api-spec/endpoints/sim.md`([SIM-02] 정본 절·`resultKind`·`410` 삭제)
**반영 예정**: `docs/requirements/{FR-SIM,FR-SCN,FR-RES}.md`, Jira `S15P21A308-287`

---

## OQ-047 — BE-039의 변화량 계약 부재와 완료 Job 재사용 누락

**상태**: `RESOLVED` — **변화량 2지표 확정 · 완료 Job 재사용 구현 (사용자 결정, 2026-09-14)** · 제기: 2026-09-14 (BE-039 문서 감사)

**관련 요구사항**: `FR-RES-012`(SAVED 요청형 재평가·변화량·별도 이력) · `FR-RES-019`(동일 기준월) · `FR-RES-020`(히스토리 요약·변화량·저장 시각) · `FR-RES-021`(ACTIVE 자동 / SAVED 요청형 분리) · `FR-SIM-019` · `BR-037` · `BR-048`(저장 당시 결과 보존)

**관련 문서**: `docs/요구사항 정의서.md#work-be-039` · `docs/api-spec/endpoints/res.md` [RES-04] · `docs/api-spec/endpoints/scn.md` [SCN-01]·[SCN-03] · `docs/api-spec/simulation-job-contract.md` · `docs/API_WORK_ASSIGNMENT.md` §RES-04

**관련 OQ**: `OQ-019`(워커 실행 경로, 선행) · `OQ-035`(`minimumBalance` 이름 폐기) · `OQ-046`(BE-044, `SIM-02` 정본 선언)

### 문제

BE-039 감사에서 넷이 드러났다.

**1. 완료 기준의 핵심인 "변화량"에 계약이 사실상 없다.** 명세 전체에서 저장 당시 vs 최신 차이를 담는 필드는 `SCN-01`의 `latestReevaluation.minimumBalanceDelta` **하나**뿐이고, 그것도 필드 표가 아니라 JSON 예시에만 있다. `comparisonMetrics`(기본 예상 대비)·`improvementSuggestions[].minimumBalanceDelta`(개선 후보 대비)·`RES-06`(시나리오 간 비교)은 전부 다른 의미다.

**2. 그 하나뿐인 필드가 폐기된 이름을 쓴다.** `savedEvaluation.minimumBalance`는 `OQ-035`가 폐기한 이름이며 일별(`dailyRisk.minimumBalance`, 월중 최저)인지 월말(`monthlyRisk.minimumMonthEndBalance`)인지 명세에 없다. `OQ-046`이 `sim.md`에 이미 경고를 남겼다.

**3. 완료 Job 재사용이 구현돼 있지 않고, 그대로 두면 버그가 난다.** `V9`의 부분 유니크 인덱스 `simulation_job_reevaluation_basis_uq`는 있는데 **조회·활용하는 코드가 없다.** 접수 코드는 `QUEUED`/`RUNNING`만 보는 `findActiveByRequestHash`만 조회한다. 완료된 재평가가 있는 상태에서 같은 조건으로 재요청하면 INSERT가 인덱스에 걸린 뒤 `resolveExisting(...)`이 requestHash·키 기준으로만 찾아 **canonical Job을 놓칠 수 있다.**

**4. 생산 측이 통째로 비어 있다.** 접수는 이미 동작하는데(`OQ-019` 참조) 워커가 막혀 있고, `result_type='REEVALUATED'`를 쓰는 코드 0건(`SimulationRun.java:95`가 항상 `"FINAL"`), `LATEST_REEVALUATION` 평가 행 INSERT 0건, `is_stale`은 리터럴 `false`, `delta_summary`·`previous_evaluation_id`·`latest_twin_version_id`는 INSERT 컬럼 목록에도 없어 항상 `NULL`이다. **반면 프론트 어댑터(`SavedPlanReevaluation`, FE-020)는 이미 `REEVALUATED`·`stale`·`latest`를 기대한다.**

### 결정

**① 변화량은 2지표로 낸다.**

| 필드 | 뜻 |
|---|---|
| `minimumMonthEndBalanceDelta` | 12개월 중 가장 적은 월말 잔액의 차이(원). 최신 − 저장 당시. 음수면 줄었다 |
| `cashGapChange` | 돈이 마르는 시점의 변화. `NONE` \| `APPEARED` \| `RESOLVED` \| `MOVED` |

채택 이유: 사장님이 제일 먼저 보는 것이 "얼마나 남나"와 "언제 마르나"다. **`APPEARED`(없다가 생김)는 당장 조치가 필요하다는 가장 강한 신호**이고, 금액 차이가 그 심각도를 준다. `endingBalance`(1년 뒤)는 덜 급하고 `minimumGoalMargin`은 목표선이 아직 0원이라(`OQ-040`) 변별력이 없다. 나머지 지표는 상세를 열면 `SIM-02`로 볼 수 있다.

**② `minimumBalance`를 `minimumMonthEndBalance`로 개명한다.** `SIM-02 monthlyRisk.minimumMonthEndBalance`와 같은 값·같은 해상도임을 명시한다. 폐기된 이름을 새 기능이 확산시키지 않는다. **`SCN-01`·`SCN-03`은 박재명 팀장 소유이므로 협의 항목이다.**

**③ 완료 Job·결과 재사용을 구현한다.** 접수 전에 `simulation_job_reevaluation_basis_uq` 키로 **완료 Job까지** 조회해 `200 reused=true` + `resultRef`로 반환한다. 명세(`common.md:254`·`res.md:537`·`CURRENT_STATE.md:620`)가 이미 요구하고 있고, 구현하지 않으면 사용자가 같은 계획을 두 번 열 때 터진다.

**④ `SCN-01`·`SCN-03` Controller는 BE-039 범위가 아니다.** 두 API의 공개 HTTP 계약은 **BE-038**(저장 시나리오 CRUD·버전 Snapshot)·**BE-043**(시나리오 생명주기) 소관이며 둘 다 박재명 담당이다. 코드에도 근거가 있다 — `ScenarioLifecycleService` 클래스 주석이 `/** BE-043 internal use cases; not a public HTTP contract. */`다. BE-039는 **값을 만들어 저장하는 데까지**이며, 응답 필드 요구는 명세에 박아 넘긴다.

**⑤ `finalResult()`의 `FINAL` 전용 조건을 완화한다.** `JdbcScenarioLifecycleRepository.finalResult(...)`가 `result_type != 'FINAL'`이면 `RESULT_NOT_FOUND`를 던져 `REEVALUATED` 결과를 시나리오에 붙일 수 없다. `FINAL`·`REEVALUATED` 둘 다 허용하고 `PREVIEW` 거부는 유지한다(`BR-016`). `SimulationResultReadTool`은 이미 `IN ('FINAL','REEVALUATED')`로 둘 다 읽는다.

### 함께 확정된 사항

| 항목 | 결정 | 근거 |
|---|---|---|
| `SCN-01` ↔ `SCN-03` 구조 불일치 | **`SCN-01` 이름으로 통일.** `SCN-03`의 `evaluation{savedResultId, latestResultId, stale}`을 `evaluation{saved, latest, stale, lastReevaluatedAt}`으로 바꾸고 하위 구조를 `SCN-01`과 같게 한다 | 같은 개념인데 구조가 완전히 달랐다. `SCN-01`이 더 풍부하고 프론트가 기대하는 모양이다 |
| `FR-RES-020`의 "저장 시각" | `SCN-01`에 **`savedAt`** 신설 | 요구사항이 명시하는데 응답 표·예시 어디에도 없었다 |
| `SAVED_SNAPSHOT` / `LATEST_REEVALUATION` enum | **응답에 노출하지 않는다.** DB `evaluation_type` 컬럼 전용으로 둔다 | `SCN-01`이 `savedEvaluation`·`latestReevaluation`으로 이미 두 슬롯을 구분해 노출하므로 enum을 따로 실을 필요가 없다. `OQ-046`도 "어느 응답에도 안 쓰인다"고 확인했다 |
| 멱등성 키 표기 | 티켓의 3개(`scenarioId·twinVersion·engineVersion`)를 명세와 같은 **4개**(`scenarioId + scenarioVersion + twinVersion + engineVersion`)로 교정 | `common.md:254`·`res.md:537`·`V9` 인덱스가 모두 4개다. 티켓이 `scenarioVersion`을 빠뜨렸다 |
| `RES-04` 응답 표 필수 열 | 추가한다. `202`에 없고 `200`에만 있는 `scenarioVersion`·`reused` 비대칭도 명시 | `common.md:259-267` 필수 표기 규약 위반이었다 |
| `BR-048` 불변성 | **애플리케이션 레벨로 지킨다.** DB 트리거를 추가하지 않는다 | `prototype-v6.md:144`가 이미 "Migration은 UPDATE 방지 트리거를 추가하지 않으므로 불변성은 후속 저장 유스케이스에서 지켜야 한다"고 규정했다. BE-039가 그 유스케이스다 |
| 기존 부정 테스트 | `SimulationJobWorkerTest.reevaluationNotYetSupported()`는 **의도된 tripwire**다. BE-039 구현 시 이 테스트를 실제 실행 검증으로 교체한다 | 테스트 주석이 "OPTIMIZATION 은 BE-033으로 실행 경로가 생겼다 — 대상을 REEVALUATION으로 옮긴다"라고 이미 밝혔다 |

**요구사항 축소 기록 (CLAUDE.md §10)**

- **`FR-RES-012`의 "별도 이력으로 비교" 중 이력 목록 조회 — MVP 제외 유지** (`OQ-046` 결정 계승). 최신 1건(`savedEvaluation` + `latestReevaluation`)으로 충분하다.

### 남은 협의 (박재명 팀장 — BE-038 / BE-043)

`SCN-01`·`SCN-03`이 아래 필드를 내려줘야 BE-039 산출물이 화면에 닿는다.

| # | 내용 |
|---|---|
| 1 | `savedEvaluation`·`latestReevaluation`의 하위 필드를 **표로 승격** (현재 JSON 예시에만 있다) |
| 2 | `minimumBalance` → **`minimumMonthEndBalance`** 개명 (`OQ-035` 폐기 이름 확산 방지) |
| 3 | `latestReevaluation`에 **`minimumMonthEndBalanceDelta`·`cashGapChange`** 신설 |
| 4 | `content[].savedAt` 신설 (`FR-RES-020`) |
| 5 | `SCN-03`의 `evaluation` 구조를 `SCN-01`과 통일 |
| 6 | `SCN-01`·`SCN-03` Controller 자체가 없다 — `scenario/presentation/`이 빈 디렉터리다 |

**반영 완료**: `docs/api-spec/endpoints/scn.md`([SCN-01] 필드·예시, [SCN-03] `evaluation`), `docs/api-spec/endpoints/res.md`([RES-04] 재사용·영속·변화량), `docs/open-questions.md`(OQ-019 부분 해소 갱신)
**반영 예정**: `docs/요구사항 정의서.md#work-be-039`, `docs/requirements/{FR-RES,FR-SIM,BR}.md`, Jira `S15P21A308-288`

---

## OQ-048 — BE-041의 알림 범위와 `SCENARIO_RISK_CHANGED` payload 부재

**상태**: `RESOLVED` — **Consumer 전용 재정의 + payload 신설 (사용자 결정, 2026-09-14)** · 제기: 2026-09-14 (BE-041 문서 감사)

**관련 요구사항**: `FR-ALERT-001`(ACTIVE 자동 재평가) · `FR-ALERT-002`(변화 알림) · `FR-RES-021`(ACTIVE만 자동/SAVED 요청형) · `BR-019`(같은 데이터 버전 1회 계산) · `BR-037` · `BR-048`

**관련 문서**: `docs/요구사항 정의서.md#work-be-041` · `docs/event-contract.md` · `docs/api-spec/simulation-job-contract.md` · `docs/api-spec/endpoints/{alt,dash}.md`

**관련 OQ**: `OQ-019`(워커 REEVALUATION 분기, 선행) · `OQ-047`(BE-039 변화량 2지표) · `OQ-046`(DASH-01 소유)

### 문제

**1. 완료 기준과 관련 요구사항이 정면으로 모순이다.** 완료 기준은 "ACTIVE 1개만 자동 Job이 생성되고 SAVED는 명시적 `RES-04` 호출 전까지 저장 결과가 유지된다"로 **알림을 한 글자도 언급하지 않는다.** 그런데 관련 요구사항에는 `FR-ALERT-001`~`011` 11개가 전부 걸려 있고, **`BE-045`(박재명)에도 똑같은 11개가 걸려 있다.**

**2. `SCENARIO_RISK_CHANGED`의 payload 필드가 어느 문서에도 없다.** 토픽 이름·Producer(Simulation A)·Consumer(Notification)만 정해져 있다. Notification이 `ALT-01`의 `previousValue`·`currentValue`·`dedupKey`·`relatedRef`를 채우려면 Simulation이 실어 보내야 하는데 계약이 없다.

**3. 상류가 통째로 비어 있다.** BE-041은 `FINANCIAL_TWIN_UPDATED` Consumer가 본업인데, 발행해야 할 `financial/batch/`·`financial/twin/`·`financial/anomaly/` 패키지가 **전부 `.java` 0개**다. `financial_twin_version`에 **INSERT하는 코드가 없어** Twin 버전이 새로 생기는 일 자체가 없다. **Consumer만 만들면 영원히 아무것도 오지 않는다.**

**4. 자동 경로의 `Idempotency-Key` 생성 규칙이 없다.** Job 접수는 이 헤더가 필수인데 그 계약은 "Gateway가 사용자 인증과 Ownership을 확인"하는 전제로 쓰였다. Kafka Consumer 경로엔 사용자도 Gateway도 없다.

### 결정

**① 발행측은 BE-041 범위 밖이다.** `FINANCIAL_TWIN_UPDATED` 발행은 **Financial(김민서, BE-020 계열)** 소유다. BE-041은 **Consumer만** 만든다.

**검증은 테스트에서 이벤트를 직접 발행해 수행한다.** 실제 임시 트리거 API나 스케줄러를 만들지 않는다 — 나중에 지울 구조를 만드는 것이라 CLAUDE.md §8 위반이다. `financial/outbox/KafkaRoundTripTest`가 이미 Testcontainers로 실제 Kafka 왕복을 검증하는 선례다.

**② `FR-ALERT` 매핑을 `001`·`002`로 줄인다.** 실제 소유를 따지면:

| 요구사항 | BE-041 구현 가능? |
|---|---|
| `FR-ALERT-001` ACTIVE 자동 재평가 | **가능 — 본체** |
| `FR-ALERT-002` 변화 알림 | **발행 절반만.** 알림 생성은 Notification |
| `FR-ALERT-003` 이상 탐지 | 불가 — Financial Deterministic Anomaly |
| `FR-ALERT-004`~`011` | 불가 — 전부 Notification(`BE-045`) |

**③ `SCENARIO_RISK_CHANGED` payload를 생산자가 정의한다** (`event-contract.md`에 신설). 세부는 아래.

**④ 자동 경로의 `Idempotency-Key`는 Kafka `eventId`를 그대로 쓴다.** 이미 유일하고, 같은 이벤트가 재전달돼도 같은 키가 나와 멱등성이 자연히 성립한다. 별도 규칙을 만들지 않는다.

### payload 설계 결정

| 항목 | 결정 | 근거 |
|---|---|---|
| **지표 3종** | `verdict`(판정) · `minimumMonthEndBalance`(최저 월말 잔액) · `cashGap`(돈 마르는 시점) | ERD `simulation_result.risk_verdict` 주석이 **"판정 변화가 알림 트리거"**라고 명시했다. 뒤의 둘은 `OQ-047`(BE-039)이 정한 변화량 2지표와 **같은 어휘**를 써서 두 업무가 어긋나지 않게 한다 |
| **`severity`를 싣지 않는다** | 원본 전후 값만 보내고 심각도는 **Notification이 판정** | 임계값이 `FR-ALERT-010`으로 Notification 소유이고 사용자가 바꿀 수 있다(`FR-ALERT-008`). Simulation이 미리 박으면 임계값 변경이 반영되지 않는다. 서비스 경계(CLAUDE.md §6)와도 맞는다 |
| **`dedupKey`는 생산자가 만든다** | 형식 `SCENARIO_RISK:{scenarioId}:twin{twinVersion}` | "같은 계획 + 같은 Twin 버전이면 같은 알림"이라는 판단은 생산자가 가장 잘 안다. 소비자는 그 의미를 모른다 |
| **`changeReason`은 받은 값을 그대로 전달** | Simulation이 만들지 않는다 | 왜 Twin이 바뀌었는지는 Financial이 안다. 전달만 하면 책임이 생기지 않고, 나중에 값 목록이 정해지면 자동으로 채워진다. 현재 값 목록은 미정(예시 `SETTLEMENT_MATCHED` 하나뿐) |
| **변화 없으면 발행 안 함** | 세 지표 중 하나라도 바뀐 경우에만 | 같은 알림 반복 방지의 1차 방어 |

### 함께 확정된 사항

| 항목 | 결정 | 근거 |
|---|---|---|
| Cooldown 기본값 | **24시간.** `alt.md`의 `cooldownMinutes: 180` 예시를 `1440`으로 고친다 | `FR-ALERT-005`와 `financial V1` COMMENT 둘 다 24시간이고 `alt.md` 예시만 3시간이었다. 2:1. **`alt.md`는 박재명 소유라 협의 항목** |
| `FR-ALERT-007`(자동 재평가 동의) | **MVP에서 Simulation은 동의를 확인하지 않는다.** 알림 억제는 Notification이 자기 스키마에서 판정한다 | `autoReevaluationEnabled`는 Notification 스키마 소유라 Simulation이 직접 조회하면 CLAUDE.md §6 위반이다. `NOTI-I01`~`I03`이 전부 **미작성**이라 Internal REST도 없다. 재평가 자체는 돌되 알림만 막으면 사용자 의도는 충족된다 |
| `dash.md`의 `changes` 배열 | **`DASH-01` 소유자(박재명)에게 넘긴다.** BE-041은 필드 요구만 남긴다 | `OQ-046`에서 `DASH-01`을 넘긴 것과 같은 처리다. 현재 `| changes | 미확인 중요 변화 | array |` 한 줄뿐이고 원소 스키마·생산자·요구사항 매핑이 전부 없다 |
| `FR-TWIN-015`·`FR-TWIN-021` | **BE-041 범위 밖.** 이상 변화 탐지·근거·정상 처리는 **Financial Deterministic Anomaly**(CLAUDE.md §5)와 FE-019 소관 | ACTIVE 자동 재평가와 다른 축이다 |
| `BR-001`~`BR-026` 일괄 매핑 | **교정.** `BR-019`(같은 데이터 버전 1회 계산)만 남긴다 | `BR-024`~`026`은 **Auth 소유**라 Simulation이 구현할 수 없다 — BE-027이 이미 "인증·계정 연결(BE-002 계열)"이라며 뺐고 BE-034도 `OQ-042`에서 뺐다. 나머지는 계산 규칙(BE-021~025)·AI 경계(BE-027) 소유다 |

**요구사항 축소 기록 (CLAUDE.md §10)**

- **`FR-ALERT-003`~`011` — BE-041 범위 밖.** 요구사항 자체를 낮추는 것이 아니라 **`BE-045`(박재명) 단독 소유로 정리**하는 것이다. 두 업무에 동일 매핑돼 경계가 없던 상태를 해소한다.
- **`FR-ALERT-007`의 동의 확인 — Simulation 측 MVP 제외.** Notification이 알림 단계에서 억제한다.
- **`FR-TWIN-015`·`FR-TWIN-021` — BE-041 범위 밖.** Financial·FE-019 소관.

### 문서 오류 교정 (이번에 함께 반영)

| 위치 | 내용 |
|---|---|
| `docs/CURRENT_STATE.md` Kafka 절 | "`FINANCIAL_SYNC_REQUESTED`·`AI_EXPLANATION_REQUESTED`는 토픽만 있고 Producer/Consumer가 없다"가 **부정확하다.** 실제로 **양끝이 연결된 토픽은 `SIMULATION_JOB_REQUESTED` 하나뿐**이다 — `FINANCIAL_TWIN_UPDATED`는 양쪽 다 없고, `ANOMALY_DETECTED`·`SCENARIO_RISK_CHANGED`는 Consumer만 있다 |
| `backend/simulation-service/src/main/resources/application-worker.yml` 주석 | **"`SIMULATION_JOB_REQUESTED` · `FINANCIAL_TWIN_UPDATED` 를 소비한다"고 적혀 있으나 후자 리스너가 없다.** 설정 파일만 보면 완료로 오판한다. **코드 파일이라 이번 문서 반영에서는 고치지 않았다 — BE-041 구현 시 함께 교정한다** |
| `V4__job_lifecycle_lease_retry_cancel.sql:26` 주석 | "REEVALUATION 접수는 아직 불가능하다"가 더 이상 사실이 아니다(`OQ-019` 갱신 참조). checksum 때문에 파일은 고치지 않는다 |

### 남은 협의

| 상대 | 내용 |
|---|---|
| **김민서** (Financial) | `FINANCIAL_TWIN_UPDATED` 발행측 일정. `financial/batch/`·`twin/`·`anomaly/`가 `.java` 0개이고 `financial_twin_version`에 INSERT하는 코드가 없다. **BE-041의 상류 전체다** |
| **박재명** (BE-045 / DASH-01 / ALT) | ① `SCENARIO_RISK_CHANGED` payload로 `ALT-01`을 채울 수 있는지 확인 ② `alt.md`의 `cooldownMinutes` 180 → 1440 ③ `dash.md`의 `changes` 배열 스키마·생산자 ④ Alert 저장이 "Phase 5"로 유보돼 있어 알림이 실제로 뜨지 않는다 |

**반영 완료**: `docs/event-contract.md`(payload 신설)
**반영 예정**: `docs/요구사항 정의서.md#work-be-041`, `docs/requirements/{FR-ALERT,FR-TWIN,BR}.md`, `docs/CURRENT_STATE.md`, Jira `S15P21A308-289`

---

## OQ-049 — BE-035: 후보 결과 영속화 생산자 부재·유사 후보 판정 규칙 공백

**상태**: `RESOLVED` — **양쪽 다 1안 채택 (사용자 결정, 2026-09-15)** · 제기: 2026-09-14 (BE-035 Spec 작성 중 감사)

**관련 요구사항**: `FR-SIM-023`(개선 제안은 Engine 재계산 후보에서 생성, 재계산 결과 ID 존재) · `FR-OPT-008`(동일 배치 중복 안내) · `BR-007`(0원·추정 금지) · `NFR-002`(결정론)

**관련 문서**: `docs/specs/2026-09-14-be035-plan-selection-and-improvements.md` §결정 필요 D1·D2 · `docs/ERD.sql` `simulation.simulation_run`/`simulation.optimization_candidate` · `docs/api-spec/endpoints/{opt,sim}.md`

**관련 OQ**: `OQ-043`(BE-035 관점 2종 확정, 선행) · `OQ-036`(매출 축 부재)

### 문제

1. **D1** — OQ-043은 "후보는 `optimization_candidate.simulation_result_id`로 이미 영속화된다"고 전제했으나, 실제 OPTIMIZATION Job 경로(`OptimizationJobExecutor`·`JdbcOptimizationRunRepository`)는 후보별 `simulation_run`/`simulation_result`를 한 건도 저장하지 않는다. `OPT-02 plans[].simulationResultId`·`metrics.*`, `SIM-02 improvementSuggestions[].candidateResultId`·`minimumBalance`·`minimumBalanceDelta`(전부 필수 필드)의 생산자가 없다.
2. **D2** — `is_duplicate` 판정 규칙이 어느 문서에도 정의된 적이 없다. `SIM-02`가 이 값으로 개선안을 필터링하므로 공백으로 두면 10칸이 같은 결과로 채워질 수 있다.

### 결정 — D1: 1안 / D2: 1안 채택

- **D1**: 추천안(최대 2개) + 개선안(최대 10개) = Run당 최대 12개 후보에 대해 `simulation_run(run_type=CANDIDATE, result_type=FINAL, is_representative=추천안만 true)` + `simulation_result`를 저장하고 `optimization_candidate.simulation_result_id`로 잇는다. **Migration 불필요** — `candidate_no`·`rank_no`·`is_representative` 컬럼과 `CANDIDATE`/`FINAL` 값이 이미 스키마에 있다.
- **D2**: 같은 관점 순위 안에서 순위 기준 튜플(`KEEP_RESERVE`: `shortfallTotal`·`shortfallMonthCount`·`minimumCashBuffer` / `MAX_REVENUE`: `plannedRevenueTotal`·`operatingResult`·`minimumCashBuffer`)이 상위 후보와 완전히 같으면 `is_duplicate=true`. 임계값·유사도 점수 없음 — 완전 일치만 본다.

**채택 이유**: 스키마가 이미 후보 Run 저장을 전제로 설계돼 있어 D1-1안은 Migration이 없고 `FR-SIM-023` 인수 조건("재계산 결과 ID가 존재")을 충족하는 유일한 안이다. D2-1안은 임계값·난수 의존이 없어 `NFR-002` 결정론을 그대로 만족한다.

**반영 완료**: 없음 (Living Document 변경 없음 — 계약 필드 추가·삭제가 아니라 기존 필드를 채우는 구현이다)
**반영 예정**: 구현 완료 후 `docs/api-spec/internal/simulation.md`의 "`improvementSuggestions` 항상 빈 배열 — BE-035 소유, 아직 계산되지 않는다" 주석 갱신

---

## OQ-050 — `risk_verdict` 값 집합이 계약 문서와 구현이 다르다

**상태**: `RESOLVED` · 제기: 2026-09-15 (BE-041 리뷰 v1.0 L-2, v3.0에서 OQ 등록 지시) · 결정: 2026-09-15 사용자 승인, S15P21A308-411 / BE-045

**확정**: (가)를 채택하여 Event·ERD 문서의 값 목록을 `SAFE/RESERVE_BREACH/CASH_GAP`으로 정정한다.
실제 Simulation 저장값과 적용된 V1 migration은 바꾸지 않는다. 아래는 결정 전 문제/선택지 기록이다.

**관련 요구사항**: `FR-ALERT-002`(변화 알림) · `BR-005`(Cash Gap 정의) · `BR-006`(최소 유지 잔액 위반은 Cash Gap과 별개 상태)

**관련 문서**: `docs/event-contract.md` `SCENARIO_RISK_CHANGED` payload 표(`verdict.before`/`.after`) · `docs/ERD.sql:2087` `simulation.simulation_result.risk_verdict` COMMENT · `backend/simulation-service/.../run/domain/SimulationResult.java:253-254`(`SimulationResult.from`) · `backend/simulation-service/.../reevaluation/domain/ScenarioRiskChange.java`(`Metrics.verdict` Javadoc)

**관련 OQ**: `OQ-048`(`SCENARIO_RISK_CHANGED` payload 신설, 이 필드의 출처를 정한 결정)

### 문제

계약 문서 두 곳이 같은 값 집합을 말하는데, 구현은 다른 값 집합을 쓴다.

| 출처 | 값 |
|---|---|
| `docs/event-contract.md` `SCENARIO_RISK_CHANGED` payload 표 | `SAFE` / `WARNING` / `RISK` |
| `docs/ERD.sql:2087` COMMENT | `SAFE / WARNING / RISK - 기획서 §74 판정 변화가 알림 트리거. FR-RES-013` |
| 구현(`SimulationResult.from`, V1 스키마 실제 저장값) | `SAFE` / `RESERVE_BREACH` / `CASH_GAP` |

BE-041의 `ScenarioRiskChange`는 `risk_verdict` 컬럼의 **저장된 값을 그대로** payload에 싣기로 결정했다(임의 매핑을 만들지 않는다 — `CASH_GAP`↔`RESERVE_BREACH`를 하나로 합치면 BR-005·BR-006이 구분하는 두 상태를 다시 섞게 된다). 그래서 지금 `SCENARIO_RISK_CHANGED.verdict`에 실제로 실리는 값은 계약 문서가 약속한 것과 다르다.

**영향**: `BE-045`(Notification, 박재명)가 이 필드로 알림 문구·심각도를 판정할 때 계약 문서만 보고 `WARNING`을 매핑하려 하면 그 값이 절대 오지 않는다.

### 선택지

- **(가) 계약 문서(`event-contract.md`·`ERD.sql` COMMENT)를 구현값(`SAFE`/`RESERVE_BREACH`/`CASH_GAP`)에 맞춘다.** ERD 파일 자체는 적용된 Migration이라 COMMENT를 코드로 바꾸지 않지만(체크섬), `docs/ERD.sql`은 문서 사본이라 갱신 가능하다.
- **(나) 구현을 계약값(`SAFE`/`WARNING`/`RISK`)에 맞춘다.** `RESERVE_BREACH`·`CASH_GAP`을 한 값(`RISK` 등)으로 합치면 BR-005·BR-006이 구분하는 두 상태가 payload에서 다시 안 보이게 된다 — Notification이 "무엇이 위험한지"를 알림 문구에 못 쓴다.
- **(다) 계약에 세 번째 축을 추가한다** — `WARNING`을 별도 의미(예: 최소 유지 잔액 위반)로 살리고 `RISK`를 Cash Gap 전용으로 재정의. Migration은 불필요(값 목록 변경일 뿐 컬럼은 그대로)하지만 기존 데이터의 의미 해석이 바뀐다.

**추천**: (가). `RESERVE_BREACH`/`CASH_GAP` 구분이 BR-005·BR-006의 핵심이라 값을 합치면 요구사항이 약화된다(CLAUDE.md §10). 계약 문서 쪽이 나중에 쓰인 데다 실제 저장 로직(`SimulationResult.from`, V1 스키마)을 옮기는 것보다 문서를 실측값에 맞추는 쪽이 변경 범위가 작다.

**결정 전 임시 조치**: 이 OQ가 해소되기 전까지 `ScenarioRiskChange.Metrics.verdict`는 **저장값을 그대로** 싣는다(현재 구현 유지). BE-045 착수 전 확정 필요 — Notification이 `verdict` 값으로 분기하는 코드를 쓰기 전에 결정돼야 한다.

## OQ-051 — Notification의 사용자 범위와 실제 근거 응답이 ALT·V1 저장소에 맞지 않는다

**상태**: `RESOLVED` (계약 결정, 구현 완료 아님) · 제기/결정: 2026-09-15 · S15P21A308-411 / 후속 S15P21A308-290 (BE-045)

**확정**: 사용자가 Spec A/C 권장안을 승인했다. 동의/수신/읽음은 사용자+사업장별, 미설정은 비동의,
미제공 detector/대상 상태는 nullable, 변화·적용 규칙은 저장 시 스냅샷이다.
현재 인앱 공개는 기존 Gateway 권한 검사를 따르며 Notification의 수신 저장을 권한 부여로 취급하지 않는다.
현 MVP에 없는 멤버십 철회/재가입·Push 기능을 추가할 때는 수신 자격 동기화가 별도로 필요하다.
기존 전역 설정은 legacy로 보존하고 사업장별 동의로 자동 복사하지 않는다. 아래는 결정 근거 기록이다.

**관련 요구사항**: FR-ALERT-002·004·005·006·007·010·011, BR-033, NFR-011.

**실측 근거**:

- ALT-05/06은 사업장별 경로지만 `notification_preference`는 `UNIQUE(user_id)`다.
- `alert.is_read`는 사업장 알림에 공유된다. 사용자별 수신·읽음 테이블이 없어 동의가 다른 동료와 분리되지 않는다.
- ALT-02는 detector의 통계 기간/최소 표본·threshold를 필수로 요구하지만 SCENARIO_RISK_CHANGED는 제공하지 않는다.
- `source_event_id`는 Kafka UUID이고 ALT의 `causeEventIds`는 도메인 공개 ID 배열이다. 서로 대입할 수 없다.
- V1에는 전체 근거·적용 규칙/버전·Twin 버전 스냅샷이 없다. target ID만으로 현재 대상 존재 여부도 보장할 수 없다.
- ALT 설정의 최초 미설정 응답과 다섯 운영 임계값의 조회 필드가 불완전하다. 기존 -25% CRITICAL 예시는 승인된 운영값이 아니다.

**권장안**: [411 검토 Spec](specs/2026-09-15-notification-internal-contract.md)의 A/C.
사용자+사업장별 동의와 수신/읽음을 분리하고, 미설정은 비동의 및 변경 시각 null로 반환한다.
미제공 detector/대상 상태는 nullable, 근거 배열은 실제 원인만, 변화/적용 규칙은 생성 당시 스냅샷으로 보존한다.
Auth 멤버십 철회 전달/확인 및 기존 설정 이전 정책은 구현 전에 확인한다.

**대안**: 현재 사용자 공통 설정/사업장 공용 읽음을 유지하되 공개 동작을 그 의미로 명시한다.
변경량은 작지만 사업장·동료 사이 설정/읽음 영향이 생긴다. 문서 작성자가 임의로 선택하지 않는다.

**완료 조건**: 수신 범위·최초 동의·응답 필드/단위·운영 기준 결정 → ALT/내부 계약 승인 → ERD 문서 및
신규 migration/DTO/프론트 동시 반영. 기존 V1 migration·고정 아키텍처를 수정하지 않는다.
판정 enum은 별도 OQ-050 결정과 연결한다. 골격 해소는 실제 API 사용 가능 또는 BE-045 완료를 뜻하지 않는다.
---

## OQ-052 — `normalized/cash-flow-events.json` 의 scope: GOLDEN 인가 INPUT 인가

**상태**: `OPEN` (2026-09-16 제기, QA-009 리뷰. **번호를 두 번 틀렸다** — 처음
`.claude/harness/open-questions.md` 에 `OQ-047` 로 등록했는데 그 번호는 이미 BE-039 항목(2026-09-14)이
쓰고 있었다(계약 문서 6곳이 인용 중). 이 문서로 옮기며 `OQ-051` 로 다시 붙였는데, **로컬 사본이
`origin/Develop` 보다 낡아** Develop 이 이미 그 번호를 Notification 항목(2026-09-15 RESOLVED)에 쓰고
있는 것을 못 봤다. `git fetch origin Develop` 으로 확인 후 `OQ-052` 로 재번호했다 — `OQ-031` 항목과
같은 실수를 두 번 반복한 것이라 여기 남긴다. **다음부터 번호를 붙이기 전에 반드시
`git fetch origin Develop && git show origin/Develop:docs/open-questions.md | grep '^## OQ-'` 로
원격 최신을 먼저 확인한다.**)

**관련 요구사항**: `FR-DATA-021`(SEED Fixture), `FR-DATA-022`(불변 버전), `NFR-004`(재현 근거), `BR-001`·`BR-002`·`BR-003`(현금흐름 분류 판정 주체는 Financial), INF-003.

**문제**: `infra/seed/1.0.0/manifest.json` 은 이 파일을 **`scope=GOLDEN`**(기대 결과)으로 선언한다.
생성기 `tools/generate_seed.py` 주석도 *"INPUT 은 서비스 런타임이 읽는 입력, GOLDEN 은 기대 결과다.
Financial 운영 jar 에는 INPUT 만 넣는다"* 라고 못 박았고, `build_normalized_events` 는 이 파일을
*"정규화 기대 결과 — Raw 를 현금흐름 사건으로 바꾼 것"* 이라고 설명한다. 즉 이 파일은
**Financial 이 BR-001/002/003 으로 내린 판정의 정답지**다.

그런데 QA-009 SEED 백테스트는 이 파일을 **운영 classpath 에 넣고 런타임 입력으로 읽는다**
(`simulation-service/build.gradle` `processResources`, `BacktestSeedDataset`). 결과:

1. Financial 이 정규화 규칙을 바꾸면(예: BR-003 절단 키) 이 파일이 바뀌고 **Simulation 운영 결과가
   아무 버전 게이트 없이 따라 바뀐다.**
2. manifest 가 "서비스가 읽지 않는다(GOLDEN)"고 선언하므로 **Financial 쪽에서는 이 의존이 보이지 않는다.**
3. 두 서비스가 같은 파일을 서로 다른 성격으로 취급한다 — financial-service 는 제외하고 simulation-service 는 포함한다.

**선택지와 영향**:
1. **`scope=INPUT` 으로 재분류** — `generate_seed.py` 의 scope 판정식과 manifest 를 함께 고치고,
   `requiredInputs` 에 넣는다. 의존이 선언으로 남고 financial-service 의 `SeedFixtureLoader` 검증
   대상에도 자동으로 들어온다. 대신 **골든 파일 해시가 바뀌므로 INF-003 동결 재확인이 필요**하고,
   "정답지를 입력으로 승격"하는 것이 맞는지 판단이 필요하다.
2. **백테스트를 테스트 scope 로 한정** — `processTestResources` 는 이미 전부 포함하므로 build.gradle
   변경이 불필요해진다. 대신 BT-01/BT-02 를 운영 엔드포인트로 낸 현재 설계와 충돌한다.
3. **FIN-I01 병합 후 Twin 계약으로 되돌린다** — 가장 깨끗하지만 FIN-I01 은 현재 코드 0줄이라
   백테스트 자체가 무기한 대기한다.
4. **운영 jar 의 패키징을 `exclude` 나열 대신 `include` 로 좁힌다** — 읽는 3파일(`calendar.json`,
   `raw/accounts.json`, `normalized/cash-flow-events.json`) + `manifest.json` 만 포함하면, 읽지 않는
   Financial 원본(`raw/pos-sales.json`·`raw/bank-transactions.json`·`raw/settlements.json` 등 약 540KB)이
   Simulation 운영 이미지에서 함께 빠진다(2026-09-16 리뷰 — Data Minimization). scope 재분류와 별개로
   적용 가능하다.

**현재 임시 조치** (결정 전까지): `BacktestSeedDataset` 이 읽는 세 파일 전부를 **scope 와 무관하게
manifest SHA-256 으로 검증**한다. INF-003 의 "복사본도 SHA-256 을 통과한다" 담보가 이 경로에서만
비어 있던 문제는 이것으로 닫았다. 남은 것은 **의존의 가시성과 계약**이며 그것이 이 OQ 다.

**결정**: 미정. INF-003 소유자 확인 필요.

---

## OQ-053 — 백테스트 검증 구간 실제 매출·비용 집계 방식 미정

**상태**: `OPEN` (2026-09-16 제기, QA-009 리뷰. 번호는 `OQ-052` 와 함께 재부여했다 — 위 항목 참조.)

**관련 요구사항**: `FR-BT-005`·`FR-BT-006`(둘 다 Highest — 매출·비용·순현금흐름의 실제/예측 MAE·WAPE를 요구), `FR-TWIN-008`(근사 시 한계 표시).

**문제**: `docs/api-spec/endpoints/bt.md`의 `monthly[].actualRevenue`/`actualCost`와 `metrics.revenue`/`metrics.cost`를 이번 QA-009 구현에서 `null`(필수 X)로 내렸다. 근거로 인용한 `OQ-031`·`OQ-036`은 둘 다 **예측(predicted) 생산자 부재**를 다루며, `predictedRevenue`/`predictedCost`에는 정확히 맞지만 **`actualRevenue`/`actualCost`에는 논리적으로 적용되지 않는다** — 실제값은 예측 로직이 없어도 원장에서 집계할 수 있는 값이다.

**실제 데이터로 확인한 사실 (2026-09-16 3라운드 리뷰 정정)**:
- `raw/pos-sales.json`·`raw/planned-expenses.json`은 manifest 상 `scope=INPUT`이라 파일 자체는 존재한다.
- 그러나 `raw/planned-expenses.json`은 **3행 전부가 백테스트 창(2025-09~2026-08) 밖**이다(`dueDate` 2026-11-20 / 2026-12-31 / 2027-03-15) — "비용 일부"가 아니라 이 창 안에서는 **0건**이다. 실제 지출은 `raw/bank-transactions.json`의 OUT 항목이 창을 덮는다.
- **더 근본적으로, `normalized/cash-flow-events.json`(백테스트가 실제로 읽는 파일)에는 매출/비용 분류 축 자체가 없다** — 필드는 `date`/`amount`/`status`/`source`/`sourceRecordId`/`accountId`/`description`뿐이고 부호는 현금 IN/OUT이지 매출/비용이 아니다. 따라서 이 결정은 "이미 있는 집계 시점(발생 기준 vs 입금 기준)을 고르는 것"이 아니라 **"매출/비용이라는 분류 축 자체를 새로 만들 것인가"**다 — POS/원장 원본(`raw/pos-sales.json` 등)까지 다시 읽어야 한다.
- `JdbcBacktestTimelineRepository`·`V20__backtest_execution.sql`의 기존 주석이 이 상태를 암시한다: *"'실적'의 집계 방식조차 정해지지 않아 0 으로 채우면 근거 없는 확정값이 된다"*.

**선택지와 영향**:
1. **분류 축을 신설하고 집계 방식을 확정해 이번 스프린트에 구현한다** — FR-BT-005/006을 온전히 충족한다. `normalized/cash-flow-events.json`에 매출/비용 축을 추가하거나 `raw/pos-sales.json` 등을 별도로 다시 읽어야 한다 — 범위가 SEED 백테스트 자체보다 크다.
2. **`actualRevenue`/`actualCost`만 별도 사유(`AGGREGATION_METHOD_UNDECIDED` 등)로 `null` 유지, 1차 구현 범위 밖으로 명시한다.** `predictedRevenue`/`predictedCost`(`OQ-031`/`OQ-036`)와 사유를 분리해 bt.md·`V20` DB COMMENT·런타임 사유 코드(`REVENUE_FORECAST_UNAVAILABLE` 등) 전부에 정확히 적는다. 재개 조건: 분류 축·집계 방식 결정.

**결정**: 미정. 임시 조치로 (2)를 적용한다 — `bt.md`·`V20` COMMENT·`BacktestResponseAssembler`의 `wapeUnavailableReasons` 사유를 `OQ-031`/`OQ-036`이 아니라 이 OQ로 정정한다. `limitations[]`에도 이 한계를 구조화해 표시한다(`FR-TWIN-008`).

---

## OQ-054 — 외부 상권 조회의 기준 지역·업종을 Simulation 이 얻을 경로가 없다

**상태**: `RESOLVED` (2026-09-16 제기·결정·**구현 완료**, `AI-010-2` / `S15P21A308-392`, Flyway `V24`. Requirement 해석 항목은 **여전히 팀 확인 대상** — 아래 참조.)

**관련 요구사항**: `FR-AI-017`(Medium — 허용된 경우 외부 상권 데이터로 **지역·업종 지표**를 조회해 답변에 활용하고 기준 지역·기간을 표시), `BR-045`(외부 상권 답변은 제공 기관·지역·기간·갱신 시점을 표시하고 연결되지 않은 지표를 추정해 채우지 않는다), `FR-AUTH-004`(업종).

**문제**: `COMMERCIAL_AREA_READ` Tool 은 **행정동코드 + 서울시 서비스업종코드**가 있어야 조회할 수 있는데, Simulation 은 둘 다 갖고 있지 않다.

| 값 | 실제 위치 | 소유 서비스 | Simulation 접근 |
| --- | --- | --- | --- |
| 사업장 주소 | `core.store.address` | Auth | 불가 (CLAUDE.md §6) |
| 업종 | `core.business.business_type` | Auth | 불가 |
| POS 주소 | `financial.store_profile.address` | Financial | 불가 |

**접근 경로만의 문제가 아니다.** `core.business.business_type` 은 `CAFE` / `RESTAURANT` / `ETC` **3종뿐**이고(`docs/ERD.sql` `COMMENT ON COLUMN core.business.business_type`), 서울시 상권분석서비스의 생활밀접업종은 **100개**다. `ETC` 는 어떤 업종코드에도 대응하지 않는다. 즉 **어느 서비스에서 값을 가져오더라도 자동 매핑이 원리적으로 성립하지 않는다.** 주소 → 행정동코드 변환도 자동으로는 정확하지 않다.

**선택지와 영향**:

1. **`simulation` 스키마에 사업장별 상권 프로필 테이블을 두고 사용자가 1회 설정한다.** 타 서비스 계약 변경이 0 이고, 자동 매핑 불가 문제를 사용자 확인으로 해소한다. `BR-045` 의 "기준 지역 표시" 와도 자연스럽게 맞는다 — 사용자가 고른 값이 그대로 근거로 표시된다. 단점: 설정 화면이 필요해 `FE-024` 범위가 늘고, **`FR-AI-017` 에 "사용자가 지역·업종을 고른다"는 문구가 없다** — Requirement 해석이 필요하다.
2. **Financial `FIN-I02` 를 확장해 `store_profile.address` 기반으로 행정동·업종을 반환한다.** 사용자 입력이 없다. 단점: Financial 계약 변경 + 담당자(김민서) 일정 의존, 주소 → 행정동 변환 책임이 Financial 로 넘어가며, 업종 3종 문제는 그대로 남는다.
3. **Auth Internal REST 를 신설해 `business_type` + `store.address` 를 받는다.** 원본 소유자에게 묻는 정공법이다. 단점: 신규 Internal 계약이 필요하고, 업종 매핑 문제는 해결되지 않는다.
4. **`AI-11` 요청 본문에 프런트가 지역·업종을 실어 보낸다.** 가장 빠르다. 단점: 클라이언트 값을 서버가 검증할 수 없는데 그 값이 답변의 근거(`sources[].region`)로 남는다. `BR-045` 의 "기준 지역 표시" 가 검증되지 않은 값을 표시하는 것이 된다.

**결정**: **(1) 을 채택한다** (2026-09-16 사용자 결정). 업종 3종 문제 때문에 (2)·(3) 어느 쪽으로 값을 가져와도 100개 업종코드로 매핑할 수 없으므로 자동화가 원리적으로 불가능하고, 그렇다면 사용자 확인이 불가피하다. 그 값을 Simulation 이 직접 보관하는 편이 계약 의존이 가장 적다. (4) 는 검증되지 않은 값을 근거로 표시하게 되어 `BR-045` 와 충돌한다.

**팀 확인이 남은 항목**: (1) 의 단점인 "`FR-AI-017` 에 사용자 선택 근거가 없다" 는 Requirement **해석** 문제다. 사용자 설정을 `FR-AI-017` 이 말하는 "지역·업종 지표 조회" 의 전제로 읽을 수 있는지 팀이 확인한다. 읽을 수 없다면 `FR-AI-017` 수정이 필요하고, 그때는 Living Document 수정 → `AI-11`·`AI-14` 영향 확인 → Spec 수정 순서를 따른다 (SDD §22).

**관련 Spec**: `docs/specs/2026-09-16-commercial-area-external-source.md` (§구현 결과에 설계와 달라진 점과 남은 일을 적었다)

> **구현 시 확인된 정정 1건.** 이 OQ와 Spec 초안은 서울시 점포 자료를 "연간 갱신"으로 적었으나 실측 결과 **분기 단위**다(`STDR_YYQU_CD` 보유). 결론(분자·분모의 기준 시점이 어긋날 수 있다)은 바뀌지 않고 단위만 연→분기다.

---

## OQ-055 — 자동 배치(`AUTO_PLACED`) 허용 월을 사장님이 입력할 화면이 없다

**상태**: `RESOLVED` (2026-09-25 — OQ-059 결정으로 해소: `알아서 정해주세요`=12개월 전부, 여러 시작 달=후보). 2026-09-17 제기, `FE-013` / `S15P21A308-306` — 박상은

**관련 요구사항**: `FR-SCN-023`(자동 배치를 선택한 사용자는 카드의 허용 실행 월 범위 또는 허용 월 목록을 설정할 수 있어야 한다), `BR-041`(자동 배치는 허용 실행 월 안에서만 월을 선택한다), `FR-SCN-030`(`USER_SELECTED` / `AUTO_PLACED` 명시).

**문제**: `docs/requirements/FR-SCN.md:33` 은 `FR-SCN-023` 을 **FE-013** 에 매핑했는데, 그 화면을 그릴 원본이 없다.

- `SimWhen` 에는 카드별 `알아서 정해주세요` 체크박스만 있다. 고르면 그 카드는 `AUTO_PLACED` 가 되지만 **허용 월을 받는 자리가 없다.**
- 프로토타입 원본(`앞서가게 프로토타입 (오프라인).html`)에도 허용 월 입력 화면·모달이 없다. `docs/FRONTEND_PROTOTYPE_CONTRACT.md` 공통 인수 기준 1·5 는 원본에 없는 화면을 새로 설계하는 것을 금지한다.
- 계약은 이 상태를 이미 규정한다 — `docs/api-spec/endpoints/card.md:403` "AUTO_PLACED의 allowedMonths가 미정이면 INCOMPLETE 초안으로 보존하고 실행 전 필수값 점검에서 안내한다."

**지금 코드가 하는 일**: `S15P21A308-301` 이 세운 차단을 그대로 유지한다. `useCardImpact` 의 `reason='AUTO_SCHEDULE'` 가 `AUTO_PLACED` 카드의 CARD-09 호출을 막고, 화면은 "직접 월을 고르면 그 입력으로 요약을 만들어 드려요" 를 표시한다. **`allowedMonths: []` 를 보내 "허용 월 없음" 을 주장하지 않는다.**

**선택지와 영향**:

1. **현행 유지 — 허용 월 UI 없이 `AUTO_PLACED` 를 INCOMPLETE 로 다룬다.** 계약(`card.md:403`)과 프로토타입 계약을 모두 지킨다. `FR-SCN-023` 은 화면 없이 남는다 — CARD-06 자동 배치 경로를 실제로 연결할 때 비로소 필요해진다.
2. **`SimWhen` 에 허용 월 선택 줄을 추가한다.** `FR-SCN-023` 을 충족한다. 단점: 원본에 없는 UI 신설이라 `FRONTEND_PROTOTYPE_CONTRACT.md` 공통 인수 기준 1·5 와 충돌하고, FE-018 의 원본 대조 검수 기준이 사라진다.
3. **`FR-SCN-023` 의 담당을 FE-010(`300`, 타임라인 편집기) 으로 옮긴다.** 허용 월은 배치 화면의 잠금·회차 개념과 더 가깝다. 단점: 요구사항 매핑 변경이므로 Living Document 수정이 필요하다 (SDD §22).

**추천**: (1) 로 이번 스프린트를 넘기고, CARD-06 자동 배치 경로를 붙일 때 (2)·(3) 중에서 고른다. 그 전까지 `allowedMonths` 를 추정하거나 빈 배열로 보내지 않는다.

**반영해야 할 곳(결정 시)**: `docs/requirements/FR-SCN.md` FE-013 행, `docs/FRONTEND_PROTOTYPE_CONTRACT.md` FE-013 행, `frontend/src/features/card-effect/useCardImpact.ts`(`AUTO_SCHEDULE`), `frontend/src/pages/ui/simulation.tsx`(`SimWhen` 의 `알아서 정해주세요`).

**관련 Spec**: `docs/specs/2026-09-17-sim-when-type-steps-fe013.md`

---

## OQ-056 — 배치 이동 경계가 뒤쪽 회차를 보지 않는다

**상태**: `RESOLVED` (2026-09-25 — OQ-059 결정으로 카드가 한 번만 실행되어 "뒤쪽 회차"가 없어졌다). 2026-09-17 제기, `FE-013` / `S15P21A308-306` — 박상은.

**관련 요구사항**: `BR-047`(executionMonths 는 회차 시작 월. 잠금·회차 간격·길이를 보존하고 **겹침·기간 초과를 확인 없이 수정하지 않는다**), `FR-SCN-019`(비연속 회차·간격 유지), `FR-SCN-030`.

**문제**: `SimPlace` 는 카드 하나를 **한 회차만** 그린다(`prototypeWindow.simRuns` 의 `offs = [0]` 고정). 그래서 이동 경계도 회차 하나만 본다.

| 경로 | 경계 | 뒤쪽 회차가 1년을 넘을 수 있나 |
| --- | --- | --- |
| 드래그·키보드 (`move`) | 카드의 **전체 구간 폭**(`spans[card]`)을 0~11 에 가둔다 | **없다** — 전체 구간이 곧 마지막 회차의 끝이다 |
| 추천 배치 적용 (`applyRec`) | span 을 **한 회차 크기**(`[m, m+len-1]`)로 바꾸고 `m` 을 `12-len` 까지 시험한다 | **있다** — 회차가 둘 이상이면 뒤쪽이 밀려 나간다 |

즉 사장님이 손으로 옮길 때는 생기지 않고, **추천을 적용할 때만** 생긴다. 추천 탐색이 뒤쪽 회차의 존재를 모르기 때문이다.

**지금 코드가 하는 일**: 계약 조립부(`executionStartIndexes`)가 그 상태를 **INCOMPLETE 로 막는다.** 남는 회차만 보내면 사장님이 만들지 않은 계획을 계약에 싣게 되므로(`BR-047`) 아무것도 보내지 않고, 나비효과 모달이 "실행 회차 하나가 1년을 벗어났어요. 기간 정하기에서 회차를 조정하면 요약을 만들어 드려요" 를 표시한다. 입력·저장 경로는 그대로 남는다.

**선택지와 영향**:

1. **현행 유지 — 계약 조립부에서 막고 안내한다.** 화면이 그린 위치와 계약이 말하는 달이 **절대 갈라지지 않는다.** 단점: 추천을 적용했는데 요약이 막히는 조합이 남는다. 사장님이 왜 막혔는지는 안내로 알 수 있으나 추천 자체가 그 자리를 고르는 것은 그대로다.
2. **추천 탐색이 회차 전체를 고려하게 한다.** `applyRec` 의 `WID` 를 마지막 회차 끝 기준으로 바꾸고 탐색 상한을 `12 - (max(starts)-min(starts)) - len` 으로 줄인다. 근본 해결이다. 단점: `SimPlace` 의 추천 점수·배치 검증(`validPreviewLayout`)·undo 이력이 함께 바뀌며 **FE-010(300) 범위**다.
3. **계약 조립부에서 이동량을 유효 범위로 줄인다.** 막지 않아도 된다. 단점: **화면은 카드를 9월에 그리는데 계약은 7월을 보낸다.** 화면과 계약이 갈라지므로 채택하지 않는다.

**추천**: 이번 스프린트는 (1) 로 두고, FE-010 담당과 (2) 를 잡는다. (3) 은 어떤 경우에도 하지 않는다.

**반영해야 할 곳(결정 시)**: `frontend/src/pages/ui/simulation.tsx`(`applyRec`·`REC_DEFS`·`move`), `frontend/src/features/scenario-draft/previewPlacement.ts`(`validPreviewLayout`), `frontend/src/features/scenario-draft/executionSchedule.ts`(`executionStartIndexes`).

**관련 Spec**: `docs/specs/2026-09-17-sim-when-type-steps-fe013.md`

---

## OQ-057 — 유형·배치 화면의 월말 보유 목표가 아직 하드코딩 샘플 매출로 돈다

**상태**: `부분 RESOLVED` (2026-09-17 제기 · 2026-09-18 유형 화면 해결, `S15P21A308-459` — 박상은). **`diagnostics` 의 `FirstDashboard` 만 남았고 담당이 다르다** — 아래 §진행 참조.

**관련 요구사항**: `FR-SCN-027`(지키기형은 **기본 예상 월매출** × 확인한 비율을 월말 현금 보유 목표로 사용한다), `BR-046`(월말 보유 목표 = max(사업장 최소 유지 희망 잔액, **기본 예상 해당 월 매출** × 확인한 비율)), `docs/FRONTEND_PROTOTYPE_CONTRACT.md` 공통 인수 기준 2·3.

**문제**: `prototypeWindow.SALES_M` 은 `simulation-result.tsx:18` 의 **고정 12칸 배열**(`[1180, 1240, …]`, 만원)이다. 이것이 지금 두 화면의 목표 금액을 만든다.

| 위치 | 쓰임 | 담당 |
| --- | --- | --- |
| `simulation.tsx:2281` (`SimType`) | `평균 387만원 · 달마다 남길 돈`, `적은 달 303만원 / 많은 달 459만원`, 막대 12개와 `그 달 예상 매출` 범례 | **FE-013 (306)** |
| `simulation.tsx:860` (`SimPlace`) | 월말 보유 **목표선** `TGT = SALES × pct`, `매출의 N% 남기기` 판정, 월별 금액 표의 `남겨둘 목표` 열 | **FE-010 (300)** |
| `diagnostics.tsx:407` | 진단 화면 표시 | FE-005 / FE-008 |

즉 사장님이 보는 "달마다 남길 돈" 과 배치 화면의 목표선이 **가게 데이터가 아니다.** 공통 인수 기준 3 이 금지한 샘플 수치이고, CLAUDE.md §7 의 "화면의 모든 금액은 Engine 결과 또는 사용자 승인값으로 추적 가능해야 한다" 와도 어긋난다.

**301 이 절반만 걷어냈다.** `docs/specs/2026-09-17-card-effect-modal-fe011.md` MR 1 이 **나비효과 분모**의 `SALES_M` 의존을 제거하고 `setRippleBasis`·`readRippleBasis`(`rippleBasis.ts`)로 기본 예상에서 읽게 했다. 같은 Spec 의 제외 범위가 "5단계 흐름·실행 월·운영 유형 — FE-013(306)", "SimPlace 배치·Preview — FE-010(300)" 이라고 적어 나머지를 두 이슈로 넘겼다. 주입 경로(`RIPPLE_BASIS.months[i].revenue`)는 이미 있고 **읽는 쪽만 남았다.**

**왜 한쪽만 고치면 안 되는가**: `SimType` 만 실제 매출로 바꾸면 유형 화면은 "평균 X만원 남깁니다" 라고 하고 다음 단계 `SimPlace` 의 목표선은 다른 숫자가 된다. 같은 흐름의 두 화면이 어긋나는 것이 둘 다 샘플인 지금보다 나쁘다. (2026-09-17 사용자 결정 — 별도 이슈로 빼고 FE-010 과 함께 처리한다.)

**함께 정해야 할 것**:

1. **기본 예상을 확인하지 못했을 때의 표시.** 원본 프로토타입에 그 상태가 없다. 공통 인수 기준 2 는 "다른 이슈의 데이터가 없으면 원래 위치에 빈/로딩/실패 상태를 유지한다" 이고, `rippleBasis.ts` 는 이미 "없는 분모를 만들지 않는다 — `0` 으로 대체하지 않는다" 를 지킨다. 같은 규칙으로 금액 자리에 **미제공**을 표시할지, 유형 선택 자체를 막을지 정한다.
2. **단위.** `SALES_M` 은 만원, `baseline.monthly[].revenue` 는 원 단위 정수다. 환산을 한 곳에 둔다.
3. **`BR-046` 의 `최소 유지 희망 잔액` 항.** 지금 두 화면 어디에도 없다. 목표가 `max(희망 잔액, 매출×비율)` 이므로 실제 연결 시 함께 들어와야 한다.

**추천**: `SimType` · `SimPlace` · (가능하면 `diagnostics`) 의 `SALES_M` 읽기를 **한 후속 이슈**에서 제거한다. 301 이 만든 `readRippleBasis` 를 그대로 쓰고 새 주입 경로를 만들지 않는다.

## 진행 (2026-09-18)

**`SimPlace` — 해결.** `S15P21A308-306` 후속 작업(`fe-scenario-execution-integration`)이
`live={{ monthly, goals }}` 로 실제 목표선에 연결했다. `TGT` 가 `goals[].targetBalance` 에서 나온다.

**`SimType` — 해결** (`S15P21A308-459`). 같은 작업이 라이브 경로에서 `SALES_M` 을 끊었지만
(`live ? [] : SALES_M`) 실제 매출을 잇지는 않아 **설명 없는 빈 차트에 범례만 남아 있었다.**
이번에 `readRippleBasis` 에 `baselineRevenueManWon()` 을 더해 기본 예상 매출을 읽고,
`PrototypeV7App → LiveScenarioEditor → SimType` 으로 내려보냈다. 12개월이 다 확인되지 않으면
`null` 이고 화면은 금액 대신 사유를 표시한다. **새 주입 경로를 만들지 않았다.**

> 이 OQ 가 "두 화면을 함께 고쳐야 한다" 고 한 이유는 한쪽만 실데이터가 되면 금액이 어긋나기
> 때문이었다. `SimPlace` 가 먼저 연결되면서 그 전제가 사라져 유형 화면만 따로 고쳤다.

**남은 것 — `diagnostics.tsx:407` `FirstDashboard`.** `live` 여부와 무관하게 `SALES_M` 과
하드코딩 `SPEND` 를 쓴다. 같은 파일의 `MonthDetail` 은 `live` 가드가 있어 `자료 부족` 을
표시하는데 `FirstDashboard` 에는 없다. `PrototypeV7App` 이 `#first` · `#first-flow` ·
`#first-anomaly` 에 모두 `live={live}` 를 넘기므로 연결된 계정에서도 고정 숫자가 보인다.
**FE-005 / FE-008 소유이며 별건으로 넘긴다.**

**관련 Spec**: `docs/specs/2026-09-18-simtype-baseline-revenue-459.md` ·
`docs/verification/2026-09-18-simtype-baseline-revenue-459.md`

**반영해야 할 곳(결정 시)**: `frontend/src/pages/ui/simulation.tsx`(`SimType`·`SimPlace`), `frontend/src/pages/ui/simulation-result.tsx`(`SALES_M` 정의), `frontend/src/pages/ui/diagnostics.tsx`, `docs/FRONTEND_PROTOTYPE_CONTRACT.md` FE-010·FE-013 행.

**관련 Spec**: `docs/specs/2026-09-17-sim-when-type-steps-fe013.md` (§제외 범위), `docs/specs/2026-09-17-card-effect-modal-fe011.md` (MR 1)

---

## OQ-058 — `SEARCH_SPACE_TOO_LARGE` 를 접수 시점에 던지는가, 축소 후에 던지는가

**상태**: `RESOLVED` (2026-09-21). **둘 다 아니다 — 상한 자체를 없애 질문이 소멸했다.**

**결론**: `FR-OPT-003`은 "상한을 넘으면 **범위 축소를 적용**하라"이지 거절하라가 아니다. 그래서 접수 시점 상한과 축소 후 상한을 **모두 제거**했다. 줄여도 목표에 못 미치면 그대로 전수 탐색하고, 예산이 다하면 좋은 조합부터 본 만큼으로 `BEST_SO_FAR`를 낸다. 열거가 랭크합 순서로 돌기 때문에 중간에 끊겨도 "각 카드 최선안에서 k칸 이내로 양보한 조합은 전부 봤다"가 성립한다.

애초에 그 상한은 `OutOfMemoryError`를 막으려던 것이었는데, 열거 스트리밍(`RankSumEnumerator.forEach`)과 후보 경계 힙(`AutoPlacementSearch`, 10,000개)으로 **메모리가 상수**가 됐다. 막을 이유가 사라진 자리에 거절만 남으면 `FR-AI-013`(AI 장애에도 경로 유지)까지 깬다.

남는 접수 거부는 **셀 수 없는 입력**(`long` 오버플로) 하나뿐이다 — 축소기에 넘길 `currentN` 자체를 만들 수 없기 때문이다.

**최종 코드 상태** (2026-09-21):
- `OptimizationJobExecutor.SearchSpaceTooLargeException` — 삭제
- `JobFailure.SEARCH_SPACE_TOO_LARGE` — 삭제
- `SimulationJobWorker` 의 해당 `catch` — 삭제
- `OperatingProfileService` — 오버플로만 `422 SEARCH_SPACE_TOO_LARGE`

**정정한 문서**: `card.md` CARD-06 오류표·검증 항목, `opt.md` OPT-01 §4 (`DEPRECATED` 절이라 당시 계약을 보존하고 후속 계약과의 차이표를 덧붙였다).

**근거 Spec**: `docs/specs/2026-09-18-optimization-search-capacity.md` §5

<details>
<summary>제기 당시 기록 (2026-09-18)</summary>

**관련 요구사항**: `FR-OPT-003` — "탐색공간이 상한을 넘으면 **범위 축소 요청 또는 안전한 샘플링을 적용**해야 한다. / 무제한 탐색이 발생하지 않는다."

**충돌하는 두 문서** (둘 다 `docs/api-spec/**`, 같은 등급):

| 문서 | 문구 |
|---|---|
| `docs/api-spec/endpoints/card.md:1015` | "**축소 후에도** `N`이 상한을 넘어 탐색을 시작할 수 없음" |
| `docs/api-spec/endpoints/opt.md:131` | "`SEARCH_SPACE_TOO_LARGE`·`NO_SEARCHABLE_VARIABLE`은 **접수 단계**에서 탐색을 시작할 수 없는 경우다" |

**무엇이 문제였나**: 구현(`OperatingProfileService`, `S15P21A308-281`)이 opt.md 쪽을 따라 **접수 시점**에 상한(`n-hard-limit`, 기본 1,000,000)을 검사하고 422로 거절했다. 그런데 Track B(AI-011 LangGraph 탐색공간 축소)는 접수를 통과해야 호출된다. 결과적으로 **상한을 넘는 입력 — 즉 축소가 필요한 바로 그 입력 — 이 축소기에 도달하지 못했다.** AI 축소가 실제로 살아 있는 구간은 `n-target(200) < N ≤ 1,000,000` 뿐이었다.

2026-09-18 실측: 카드 12장(허용월 12개 10장 + 5개 2장) = `12^10 × 5^2 = 1,547,934,105,600` 조합이 접수에서 422로 끊겼다.

**판정 근거**: `FR-OPT-003`(우선순위 2위)이 상한 초과 시 **"축소를 적용하라"**이지 "거절하라"가 아니다. api-spec(5위)보다 상위다. 따라서 card.md 쪽이 맞다. opt.md의 해당 문장은 `OPT-01`(`DEPRECATED`) 절에 있다.

**중간 정리 내용** (2026-09-18 — 3일 뒤 상한 제거로 다시 뒤집혔다):
- `OperatingProfileService` — 접수 시점 크기 상한 제거. `long` 오버플로(셀 수 없는 입력)만 422로 남긴다.
- `OptimizationJobExecutor` — 축소를 적용한 **뒤** `n-hard-limit` 판정. 넘으면 `SearchSpaceTooLargeException`.
- `JobFailure.SEARCH_SPACE_TOO_LARGE` 추가(비재시도) — Worker 시점이라 HTTP 422 를 돌려줄 대상이 없다.

**당시 정해야 했던 것**: `opt.md:131` 문구를 card.md 와 맞출 것인가, 아니면 두 경로(접수/Worker)를 문서에서 명시적으로 구분해 쓸 것인가.

</details>

---

## OQ-059 — 같은 카드의 반복 회차 폐기 · 여러 시작 달은 후보 · 기간 초과는 잘라 계산

**상태**: `RESOLVED` (2026-09-25 사용자 결정)

**관련 요구사항**: `FR-SCN-019` · `FR-SCN-023` · `FR-SCN-030` · `BR-041` · `BR-047` (모두 2026-09-25 개정)

**문제**: 기간 정하기 화면에서 "직원 채용 3달, 1월이나 2월 중 하나"를 고를 수 없었다. 여러 시작 달을 **반복 회차**로 해석해 겹침을 막았고(FE·저장·실행 전 검증·Engine 네 곳), 1년을 넘는 회차는 막거나 효과 전체를 계산에서 뺐다. `알아서 정해주세요`는 후보가 시작 달 하나뿐이었다.

**결정**:
- D1. 카드는 한 번만 실행한다. 여러 시작 달은 그중 하나를 고를 **후보**다. 후보 1개는 `USER_SELECTED`, 2개 이상은 `AUTO_PLACED` + `allowedMonths`로 저장한다. `executionMonths` 2개 이상은 422.
- D2. `알아서 정해주세요`는 12개월 전부가 후보다.
- D3. 1년을 넘는 달도 고를 수 있고, 계산 기간 밖 부분은 계산하지 않는다. 후보 탐색은 기간 안에 끝나는 후보가 있으면 그것들끼리만 비교한다 — 잘린 금액이 싸 보여 끝 달로 쏠리는 것을 막는다.
- D4. 여러 달을 고른 카드는 그 달들 안에서만 고른다.
- 예전 초안 복원: 허용 월이 12개월 전부면 맡김, 아니면 직접 여러 달로 보여준다(저장된 후보를 넓히지 않는다 — 구현 시 추천안 적용, 사용자 확인 대기).

**관련 Spec**: `docs/specs/2026-09-25-card-single-run-candidate-months.md`

---

## OQ-060 — 시연 화면에서 시드 표시 문구를 숨긴다

**상태**: `RESOLVED` (2026-09-25, 사용자 결정 — 고대영)

**관련 요구사항**: `FR-DATA-021` — "… 혼합 분석도 테스트 자료 기반으로 표시한다."

**문제**: 최종 시연(2026-09-28)에서는 계좌·카드·POS 가 실제 금융망·POS 에 붙는 것처럼 보여야 한다. 그런데 화면 곳곳에
"시연용 자료", "테스트 자료 기반 · 버전", "합성 달력", "합성 시연 계좌", "합성 원본 정산" 문구가 나온다.

**선택지**
1. 문구 유지 — FR-DATA-021 그대로. 시연이 "테스트 데이터 데모"로 보인다.
2. **화면 문구만 숨긴다** — API·DB 의 `adapterMode=MOCK`, `seedVersion`, provenance(TEST_FIXTURE·버전·manifest 해시)는 그대로 보존한다.
3. provenance 자체를 USER_FILE/REAL 로 바꾼다 — 실데이터 판정이 오염된다. 채택하지 않는다.

**결정**: 2. 출처 추적(REAL 이력과 분리, 버전·해시 보존)은 유지되고, 화면 표시만 바뀐다.
FR-DATA-021 의 "테스트 자료 기반으로 표시" 는 이 범위에서 적용하지 않는다.

**반영 위치**: Spec `docs/specs/2026-09-25-demo-rehearsal-fixes.md` §5

---

## OQ-061 — 분석하기를 시작하면 인앱 알림 수신을 켠다

**상태**: `RESOLVED` (2026-09-25, 사용자 결정 — 고대영)

**관련 요구사항**: `FR-ALERT-007` — "알림 탭 진입 시 기존 인앱 OFF 값을 ON으로 저장하되 유형·재평가 선택을 보존한다."
`docs/api-spec/endpoints/alt.md` — "전체 auto/inApp 동의 기본값은 기존 false다."

**문제**: 인앱 수신은 알림 탭에 들어가야 켜진다. 알림 탭을 열지 않은 사용자는 이상 탐지(FR-ALERT-003)가 돼도
진단 화면 "평소보다 눈에 띄는 날이 있어요" 에 아무것도 보이지 않는다. 2026-09-25 리허설에서 SALES_DROP 이 탐지됐는데
알림이 0건이었다.

**선택지**
1. Notification 서버 기본값을 true 로 — 사업장 구성원 정보가 Notification 에 없어 행이 없는 사용자는 여전히 수신자가 아니다. 계약(alt.md, internal/notification.md)도 크게 바뀐다.
2. **분석하기 시작 시 알림 탭과 같은 저장(ALT-05 조회 → false 면 ALT-06 true)을 한다** — 서버 계약 변경 없음. Twin 생성(탐지) 전에 켜진다.
3. 현행 유지 — 시연 전에 알림 탭을 한 번 열어 둔다.

**결정**: 2. 알림 탭 진입과 같은 규칙(재평가·유형 선택 보존, 이미 true 면 저장 안 함)을 분석하기 시작 시점에도 적용한다.
서버 기본값·동의 판정·기존 행 일괄 변경은 하지 않는다.

**반영 위치**: `FR-ALERT-007` 문구, Spec `docs/specs/2026-09-25-demo-rehearsal-fixes.md` §3

---

## OQ-062 — 카드를 옮기면 나비효과 기간이 카드를 따라간다 (2026-09-18 S15P21A308-462 결정 대체)

**상태**: `RESOLVED` (2026-09-25 사용자 결정)

**관련 요구사항**: `FR-SCN-014` · `FR-SCN-020` · `FR-SCN-021` · `BR-047`

**문제**: `docs/api-spec/card-effect.md` §"카드 실행 월이 바뀌면 효과 구간 확정을 해제한다 — 2026-09-18"은 카드를 옮기면 효과의 실제 적용 월을 그대로 두고 확정을 해제하기로 했다. 배치 화면에서 카드를 옮기면 나비효과가 따라오지 않아 사장님이 기간을 다시 맞춰야 했고, 1년 밖으로 나간 효과는 화면에서 사라지면서 실행(SIM-01) 접수에서만 422가 났다. 그 결정의 근거 두 가지도 사라졌다 — 입력이 "첫 실행 후 N달 뒤부터 M달 동안"이 되면 사용자 의도가 곧 상대 기간이고, BR-047의 "겹침·기간 초과를 확인 없이 수정하지 않는다" 문구는 2026-09-25 개정으로 삭제됐다.

**결정**:
- D1. 나비효과 기간은 첫 실행 월 기준 상대값(`startOffsetMonths`·`durationMonths`)이며 카드와 함께 움직인다. 확정(`confirmedByUser`)을 풀지 않는다.
- D2. 효과가 12개월 계산 기간 밖에서 시작하거나 밖으로 이어져도 막지 않는다. 밖 부분은 계산하지 않는다(OQ-059 D3와 같은 규칙). 화면은 잘라 보이고, 시작부터 밖이면 띠 대신 안내 문구를 보인다.
- 데모(프로토타입) 모드의 절대 월 지문(`rippleFingerprint`)은 이번 결정의 범위 밖이다.

**관련 Spec**: `docs/specs/2026-09-25-live-ripple-relative-period-and-fixed-lanes.md`

## OQ-063 — 배치 화면에서 저장하지 않은 잠금과 [이전] (FR-SCN-026)

**상태**: `RESOLVED` (2026-09-25 사용자 결정 — 추천안 A)

**관련 요구사항**: `FR-SCN-026` · `FR-SCN-017`

**문제**: 배치 화면은 카드를 끌면 자동으로 잠그되 서버에 바로 저장하지 않는다. `FR-SCN-026`은 "이전 단계로 이동해도 잠금을 유지한다"인데, 판을 올리지 않고 나가면 판에서 건 잠금이 사라진다.

**결정**: A — [이전]·[실행 월·기간]을 누르면 지금 판을 초안에 올린 뒤 나간다. `FR-SCN-026` 문구는 바꾸지 않는다.

**관련 Spec**: `docs/specs/2026-09-25-placement-recommendation-flow.md` (F-9)

## OQ-064 — 기간 정하기에서 잠긴 카드의 일정을 바꿀 때 (CARD-07 `CARD_LOCKED`)

**상태**: `RESOLVED` (2026-09-25 사용자 결정 — 추천안 A)

**관련 요구사항**: `FR-SCN-017` · `FR-SCN-019` · `BR-041`

**문제**: CARD-07은 잠긴 카드의 일정 변경을 `422 CARD_LOCKED`로 거부한다. 배치 화면에서 끌면 카드가 자동으로 잠기므로, 기간 정하기로 돌아가 그 카드의 기간·후보를 바꾸면 저장이 막힌다.

**결정**: A — 기간 정하기에서 일정(시작 달·기간·후보·맡기기)을 바꾼 잠긴 카드는 잠금을 풀고 저장한다(새 조건이 옛 고정 자리를 대체한다). 바꾸지 않은 잠긴 카드는 CARD-07에 싣지 않아 그 자리를 지킨다. CARD-07 계약은 바꾸지 않는다.

**관련 Spec**: `docs/specs/2026-09-25-placement-recommendation-flow.md` (F-12)

---

## OQ-065 — 요약 리포트 탭에 1년 AI 요약을 둔다

**상태**: `RESOLVED` (2026-09-26, 사용자 결정 — 고대영)

**관련 요구사항**: `FR-AI-022` — "내 가게 진단의 요약 리포트는 확정된 Financial Twin 수치를 근거로 **이번 달** 현금흐름 상황을 문장으로 요약해야 한다."

**문제**: 요약 리포트 탭의 본문은 "최근 1년 현금흐름 요약"(12개월 합계·월별 차트)이다. 이번 달 요약은 돈 흐름 탭(월 선택)에 더 맞는다.
2026-09-24 에 돈 흐름 탭의 월 AI 요약이 깜빡임 문제로 빠진 뒤 두 탭 모두 AI 요약이 없다.

**선택지**
1. FR-AI-022 그대로 — 요약 리포트에 이번 달 요약.
2. **요약 리포트 = 1년 요약, 돈 흐름 = 선택한 달 요약** — 두 탭의 본문과 요약 범위를 맞춘다.

**결정**: 2. 검증 규칙(모든 수치가 Twin 확정값과 일치, 불일치 시 폐기·수치만, 기준 시점·Twin 버전 표시, AI 장애 시 화면 유지)은 FR-AI-022 그대로 두 요약 모두에 적용한다.

**반영 위치**: Spec `docs/specs/2026-09-26-ai-chat-demo-upgrade.md` §A·§B
