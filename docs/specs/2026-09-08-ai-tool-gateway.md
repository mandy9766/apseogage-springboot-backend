# AI Tool Gateway · 읽기 전용 도구 호출

작성일: 2026-09-08

Jira: S15P21A308-340 (Sprint 3)

근거 Requirement:
- FR-AI-005 — Optimization·Simulation Tool 반환값만 금융 결과로 사용
- FR-AI-010 — 잔액·이자·Cash Gap을 직접 계산·수정하지 않음
- FR-AI-011 — 실제 금융상품을 임의로 추천하지 않음
- FR-AI-012 — 사용자 승인 없이 송금하지 않음
- FR-AI-014 — 가정·데이터 기준 시점·Twin 버전 표시
- FR-AI-015 — 영향 요약·Tool 결과 검증·결과 설명 단계를 각각 추적
- FR-AI-016 — 질의 범위는 권한 확인된 현재 사업장
- FR-AI-017 — 허용된 경우에만 외부 상권 데이터 조회
- FR-AI-019 — 원문 계좌번호·인증정보·불필요한 개인정보 미전달
- FR-AI-020 — 조회·설명 전용, 상태 변경 금지
- FR-SCN-022 — 카드 입력 요약은 사용자 입력값만 설명
- NFR-006 — 민감정보 마스킹
- NFR-007 — 사업장 격리
- NFR-013 — 1,000개 이하 후보 Simulation 10초 이내
- NFR-034 — AI Tool은 마스킹·집계 데이터만 전달

관련 API:
- AI-11 (질문 전송, 동기 `200`) · AI-14 (질의 가능 범위 조회) — 이 Tool Gateway를 소비하는 계약
- AI-10, AI-12, AI-13 — **`DEPRECATED`**. 대화 무저장 결정으로 폐기했다 (아래 E7)
- AI-06, AI-07 (모두 `REVIEW`) — 같은 Tool Gateway를 재사용할 예정이나 이 Spec 범위 밖

관련 Event:
- 없음

이전 Spec:
- 없음

요구사항과 차이:
- 있음 — `E3` 내부 컨텍스트 전달 규약 미정 · `E6` `twinVersion` 의미 미정.
- `E1`·`E2`는 이 Spec 에서 해소하고 문서를 수정했다.
- `E7` 대화 무저장은 **요구사항 변경**이다 — `FR-AI-021`·`BR-044`를 개정했다.

API 변경 여부:
- **있음** — 대화 무저장 결정(`E7`)으로 계약을 바꿨다.
  - `AI-11` 경로·응답 개정 (`202` + Job → 동기 `200`, `.../ai/questions`)
  - `AI-14` 신설 (`GET .../ai/context`)
  - `AI-10`·`AI-12`·`AI-13` → `DEPRECATED`
  - `AI_ANSWER` Job 유형 · `resultRef.type=AI_MESSAGE` · `AI_ANSWER_ALREADY_RUNNING` · `AI_CONVERSATION_EXPIRED` 삭제
  - 등록 122 → 123 · 활성 111 → 109 · DEPRECATED 11 → 14
- 소유 표기 정정(`E1`·`E2`)도 포함한다 — `담당 서비스`와 `job.md`의 Job 저장소.
- **이 이슈 자체는 Controller를 만들지 않는다.** 엔드포인트 구현은 `S15P21A308-391`이다.

Event Contract 변경 여부:
- 없음

---

## 목표

LLM이 제안한 Tool 호출을 Backend가 **검증하고 거절한 뒤에만** 실행하는 관문을 `simulation-service` 안에 만든다.

이 컴포넌트의 본질은 데이터 조회가 아니라 **거절**이다. LLM 출력은 실행 명령이 아니라 제안이며 (CLAUDE.md §7), 무엇을 실행할 수 있는지는 프롬프트가 아니라 Backend 코드가 정한다 (`docs/environment/AI-경계-가이드.md` §5).

---

## 구현 범위

### 1. 게이트 기계

| 컴포넌트 | 책임 |
|---|---|
| `ToolRegistry` | 허용 Tool의 코드 상수 목록. 런타임 주입·설정 파일·프롬프트에서 읽지 않는다 |
| `ToolCallValidator` | JSON Schema · 값 범위 · 필수 파라미터 검증 |
| `OwnershipGuard` | `businessId`·`storeId`를 요청 컨텍스트 값으로 확정 |
| `BasisGuard` | 요청에 고정된 `twinVersion`·`scenarioVersion`과 일치 확인 |
| `CapabilityGate` | capability 상태와 외부 자료 동의 확인 |
| `ToolExecutor` | 통과한 호출만 실행. 전용 Executor · Timeout · 동시 실행 상한 |
| `ToolAuditLogger` | `requestId` 기준 구조화 로그 |

### 2. Tool — 실제 구현 2종

| 내부 Tool | 공개 capability code | 근거 테이블 |
|---|---|---|
| `ScenarioReadTool` | `PLAN_RESULT_READ` | `simulation.scenario`, `simulation.scenario_version` |
| `SimulationResultReadTool` | `PLAN_RESULT_READ` | `simulation.simulation_result`, `simulation.simulation_timeline` |

네 테이블 모두 `V1__init_simulation.sql`에 존재한다. 새 Migration이 필요하지 않다.

### 3. Tool — 인터페이스 + Fake 1종

| 내부 Tool | 공개 capability code | 상태 |
|---|---|---|
| `StoreFinancialReadTool` | `STORE_FINANCIAL_READ` | 인터페이스 + 테스트용 Fake만. 실제 HTTP 클라이언트는 계약 합의 후 |

Financial의 Internal REST 응답 계약(`BE-018`, 김민서)이 합의되지 않았다. 명세에 없는 응답 필드를 추측해서 만들지 않는다 (`docs/api-spec/AGENT_RULES.md` — 구현과 수정 §1).

### 4. 거절 경로 6종

1. 미등록 Tool 요청
2. Schema·값 범위 위반
3. LLM이 제안한 `businessId`·`storeId` (컨텍스트 값으로 덮어쓴다)
4. 고정된 기준 버전과 불일치
5. capability 비가용
6. 외부 자료 미동의

### 5. 안전한 오류 변환

`BusinessException` + `ErrorCode`로 던지고 `GlobalExceptionHandler`가 응답을 만든다. 오류 응답과 로그에 **내부 Tool 이름 · Safe Context 본문 · SQL · 예외 스택**을 싣지 않는다.

---

## 제외 범위

| 항목 | 이유 |
|---|---|
| 공개 엔드포인트 (Controller) | 이 이슈는 내부 컴포넌트다. `AI-11`·`AI-14` 엔드포인트는 `S15P21A308-391` |
| AI Service 호출 · 프롬프트 · LangGraph | Tool 실행까지가 이 이슈다 |
| 응답 숫자·날짜 교차검증 | `S15P21A308-341` (BE-037-2) |
| PII 마스킹 규칙 구현 | `S15P21A308-341` |
| `CommercialAreaReadTool` (외부 상권) | Adapter 미존재 (`INF-001`, 김민서). `FR-AI-017`은 Medium. capability 비가용 경로만 구현 |
| 카드 입력 조회 Tool | 근거 스키마 미확정 — 현재 `simulation.scenario_action`, ERD 목표 `scenario_card`·`scenario_card_effect` (`BE-028`, 최태선) |
| Flyway Migration | 읽기만 한다 |
| `core.audit_log` 행 기록 | 감사 로그는 구조화 애플리케이션 로그다. Auth의 audit 쓰기 API에 의존하지 않는다 |

---

## 핵심 설계

### 설계 1 — `businessId`는 Tool 파라미터가 아니다

LLM이 `businessId`를 제안할 수 있으면 프롬프트 인젝션으로 타 사업장 조회를 시도할 수 있다. 그래서 Tool 파라미터 타입에 `businessId`·`storeId` 필드를 **두지 않는다.** 값은 `AiRequestContext`에서만 온다.

`FR-AI-016` 인수 조건("다른 사업장 데이터가 섞이지 않는다")과 `NFR-007`을 프롬프트가 아니라 타입 시스템으로 보장한다.

### 설계 2 — 쓰기 Tool은 등록하지 않는다

"등록하되 조건으로 거른다"가 아니라 **Registry에 존재하지 않게** 한다. 조건은 언젠가 뒤집히고, 그 순간 `FR-AI-020`·`FR-AI-012`가 깨진다.

`ToolRegistry`는 읽기 Tool만 담고, 등록 시점에 Tool이 읽기 전용임을 타입으로 표현한다.

### 설계 3 — 기준 버전은 호출마다 강제한다

요청에 고정한 `twinVersion`·`scenarioVersion`을 `AiRequestContext`가 들고 있고, `BasisGuard`가 모든 Tool 호출에서 확인한다.

AI 경계 가이드 §3.3 — "요청에 고정된 기준 버전과 다른 최신 데이터를 조용히 섞지 않는다."

대화를 서버에 저장하지 않으므로 (E7) "대화 생성 시 고정"이 아니라 **요청 단위 고정**이다. `AiRequestContext`는 애초에 대화 저장과 무관하게 값 타입으로 설계했기 때문에 이 변경으로 게이트 로직이 바뀌지 않았다 — 주석 문구만 사실과 맞췄다.

### 설계 4 — Financial 데이터는 마스킹된 채로 받는다

`simulation`이 Financial의 원본을 받아 직접 마스킹하지 않는다. AI 경계 가이드 §4는 마스킹 주체를 **데이터 소유 서비스**로 고정한다.

따라서 `StoreFinancialReadTool`의 계약은 "이미 집계·마스킹된 Safe Context를 반환한다"이며, 이 전제를 김민서와 합의해야 한다 (`BE-018`).

### 설계 5 — 부분 실패는 전체 실패가 아니다

Tool 하나가 실패해도 나머지 결과로 답할 수 있으면 실패시키지 않는다. `ToolExecutor`는 Tool별 결과를 `성공 / 비가용 / 실패`로 구분해 반환하고, 경고 사유를 `AI-11`의 `warnings[].code` 값(`NO_DATA_AVAILABLE` · `DATA_SOURCE_DISCONNECTED` · `DATA_STALE` · `EXTERNAL_PROVIDER_UNAVAILABLE`)으로 표현한다.

`AI-11` §4 — "필요한 근거가 **하나라도** 있으면 `200`으로 답하고 나머지를 `warnings`에 남긴다. 하나도 없을 때만 `422`다."

### 설계 6 — 엔진과 자원을 공유하지 않는다

`ToolExecutor`는 전용 Executor · Timeout · 동시 실행 상한을 갖는다. LLM 경로는 I/O 바운드이고 Simulation Engine은 CPU 바운드다. 스레드풀을 공유하면 `NFR-013`(1,000개 후보 10초)을 침해한다.

이 분리를 처음부터 두면, 부하가 실제로 문제될 때 배포 단위 분리(OQ-010의 프로파일 패턴)가 설정 변경 수준이 된다.

### 설계 7 — 비가용은 결과이고, HTTP 오류 판정은 상위 계층이 한다

`CapabilityGate`가 막은 호출은 예외가 아니라 `ToolOutcome.UNAVAILABLE` 결과다.
`ToolExecutor`는 `422 AI_CAPABILITY_UNAVAILABLE`를 던지지 않는다.

이유: 어느 것을 반환할지는 **한 요청 전체를 봐야** 정해진다.

| 상황 | 응답 |
|---|---|
| 일부 Tool 만 비가용, 나머지로 답할 수 있다 | `200` + `warnings[]` (AI-11 §4) |
| 필요한 Tool 이 전부 비가용이다 | `422 AI_CAPABILITY_UNAVAILABLE` (common.md §8.4) |

`ToolExecutor`는 Tool 하나만 보므로 이 판정을 할 수 없다. 결과 목록을 받은
orchestration 계층(`S15P21A308-391`)이 판정한다.

큐 초과는 예외다. 그건 Tool 개별 상황이 아니라 서비스 전체의 부하이므로 즉시
`AI_RATE_LIMITED`(429)로 던진다 — `RATE_LIMITED`와 나눠 쓴다. 화면은 AI 만 막고
나머지 조회는 유지해야 한다 (FR-AI-013).

### 설계 8 — 공개 capability code와 내부 Tool 이름을 분리한다

`AI-14` 계약: `capabilities[].code`는 "공개 기능 코드. 내부 Tool 이름을 노출하지 않음."

내부 Tool 2개(`ScenarioReadTool`·`SimulationResultReadTool`)가 공개 코드 하나(`PLAN_RESULT_READ`)에 매핑된다. 내부 구조를 바꿔도 계약이 흔들리지 않는다.

---

## API 영향

없음. 이 이슈는 Controller를 만들지 않는다.

`frontend/src/api/schema.d.ts`는 `gateway-api`의 OpenAPI에서 생성되므로 재생성이 필요하지 않다.

`E7`(대화 무저장)이 요구사항 변경이고 그로 인한 계약 개정이 이 이슈의 설계 전제이므로, 명세 수정을 같은 브랜치에 포함했다. 소유 표기 정정(`E1`·`E2`)도 같은 결정에서 파생됐다.

단 `job.md`는 `JOB-01~04` 명세 책임자인 **최태선의 파일**이고 `common.md`·`API-공통규약.md`의 Job 유형은 공통 계약이다. MR 에서 리뷰를 받는다.

---

## DB 영향

없음. `simulation` 스키마를 **읽기만** 한다.

| 테이블 | 용도 |
|---|---|
| `simulation.scenario` | 저장 계획 조회 |
| `simulation.scenario_version` | 계획 버전 확인 |
| `simulation.simulation_result` | 결과 지표 조회 |
| `simulation.simulation_timeline` | 월별 흐름 조회 |

Migration 파일을 만들지 않는다. 다른 서비스 스키마에 접근하지 않는다 (CLAUDE.md §6).

`simulation_result`에 데이터를 쓰는 코드는 아직 없다 (`BE-023`, 최태선). 테스트는 픽스처로 한다.

---

## Event 영향

없음. Kafka Topic을 추가·변경하지 않고 Producer·Consumer를 만들지 않는다.

---

## 예외 상황

### E1 — 담당 서비스 표기 불일치 (해소 · 문서 수정함)

세 문서가 `AI-10~13`의 서빙 주체를 다르게 말했다.

| 문서 | 수정 전 | 수정 후 |
|---|---|---|
| `docs/api-spec/endpoints/ai.md` (AI-10~13, 4곳) | `담당 서비스: AI Orchestrator` | `Simulation Service (AI Orchestrator 연동)` |
| `docs/environment/AI-경계-가이드.md` §1 | "AI Orchestrator는 … 전용 저장소를 제공한다" | Simulation 소유 명시 |
| `docs/schema-ownership.md` | `simulation.ai_*` 4테이블 (변경 없음) | — |

**결정**: `AI-10~13`은 Simulation Service가 서빙하고 AI Service는 LLM 호출만 담당한다.

근거 — CLAUDE.md §6·§7과 `architecture-rules.md` §1.4가 AI Service의 DB 접근을 금지하고 `infra/postgres/init/03-roles.sh`의 DB 계정은 4개뿐이다. AI Service는 대화를 저장할 수단이 없다. 더 결정적으로 **검증한 주체가 기록해야 한다** — 숫자·날짜 교차검증(FR-AI-010)과 `ai_message` 저장이 같은 트랜잭션에 있어야 검증되지 않은 답변이 존재하는 순간이 생기지 않는다. `AI-11` 계약의 "질문·placeholder·Job 을 **원자적으로** 연결한다"도 한 스키마 안에서만 성립한다.

CLAUDE.md §5 서비스 경계 판정이므로 **MR 에서 팀 확인을 받는다.**

`AI-06`·`AI-07`의 `담당 서비스: AI` 표기도 같은 종류의 오류이지만 손대지 않았다 — `AI-06`은 Simulation, `AI-07`은 `notification.alert`·`alert_impact` 소유라 Notification 이 되는데, 후자는 이 Spec 이 판단할 범위를 넘는다. Sprint 4 (`AI-004`~`AI-009`) 착수 시 함께 정한다.

### E2 — Job 저장 스키마 불일치 (해소 · 문서 수정함)

`docs/api-spec/endpoints/job.md`가 `ai.AI_ANSWER_JOB`, `docs/schema-ownership.md`가 `simulation.ai_answer_job`이었다.

**결정**: `simulation.AI_ANSWER_JOB`. `job.md`를 스키마 소유 배분에 맞췄고, Adapter 제공 주체도 Simulation Service로 정정했다. E1 과 같은 근거다.

`job.md`는 `JOB-01~04` 명세 책임자인 **최태선의 파일**이다. MR 에서 리뷰를 받는다.

### E3 — 내부 컨텍스트 전달 규약이 정의되지 않았다 (팀 확인 필요)

`OwnershipGuard`는 신뢰할 수 있는 `userId`·`businessId`·`storeId`를 전제한다. 그런데 `architecture-rules.md` §1.1의 "사용자·사업장 문맥을 붙여 도메인 서비스로 전달" 한 줄이 전부이고, 헤더 이름·서명 방식·신뢰 경계가 `docs/api-spec/common.md`에도 없다.

**이 Spec의 제안 (A안)**: Gateway가 `X-User-Id`·`X-Business-Id`·`X-Store-Id` 헤더로 전달하고, 도메인 서비스는 private 네트워크(`NFR-009`·`NFR-010`)를 전제로 이 헤더를 신뢰한다.

대안 — B안: JWT를 전달하고 도메인 서비스도 검증(인증 이중화). C안: Gateway가 내부 전용 서명 토큰 발급.

**진행 방식**: `AiRequestContext` 인터페이스로 추상화하고 이 이슈에서는 Guard 로직만 구현·테스트한다. 헤더 해석 구현체는 규약 확정 후 붙인다. Gateway 인증(`BE-002`·`BE-040`, 최주연)에 의존하지 않는다.

### E4 — 담당 API 6건이 모두 `REVIEW`다

`AGENT_RULES.md`는 `READY` 계약만 신규 구현 기준으로 인정한다. 설계를 확정하고 **구현 착수 전에 `READY`로 전환**한다. `AI_ANSWER` 유형과 `resultRef` 계약은 최태선과 공동 승인 대상이다 (`docs/API_WORK_ASSIGNMENT.md` §3).

### E7 — 챗봇 대화를 서버에 저장하지 않는다 (2026-09-08 결정 · 문서 반영 완료)

사용자 결정으로 **대화 내역을 DB에 저장하지 않는다.** 대화는 화면 세션 동안만 유지되고 새로고침·이탈 시 사라진다.

**요구사항·계약 변경**

| 대상 | 변경 |
|---|---|
| `FR-AI-021` · `BR-044` | 대화 목록·복원·90일 보존·`expiresAt` → **무저장·세션 한정**으로 개정 |
| `AI-11` | `202` + Job → **동기 `200`**. 경로도 `.../ai/questions` 로 변경 |
| `AI-14` | **신설** — 질의 가능 범위·기준 시점 조회 (`GET .../ai/context`) |
| `AI-10` · `AI-12` · `AI-13` | **`DEPRECATED`** (행은 남기고 대체 API·종료 일정 기재) |
| `AI_ANSWER` Job 유형 · `resultRef.type=AI_MESSAGE` | 삭제 (`common.md` · `job.md` · `API-공통규약.md`) |
| `AI_ANSWER_ALREADY_RUNNING` · `AI_CONVERSATION_EXPIRED` | 삭제 |
| ERD | `ai_conversation` · `ai_message` · `ai_answer_job` · `ai_answer_source` **4테이블 + 제약·FK 제거** (68 → 64 물리 테이블) |
| API 개수 | 등록 122 → **123**, 활성 111 → **109**, DEPRECATED 11 → **14** |
| `SCR-18` · `AI-010` · `FE-024` 업무 상세 | 대화 복원 → 세션 한정 안내로 개정 |
| `FE-024` · `QA-007` | Job 이 없어져 `FR-JOB-001~007` 연결 제거 |

**해결한 실패 시나리오**

| 위험 | 해결 방법 |
|---|---|
| 동기 처리가 Nginx `proxy_read_timeout 60s` 를 넘겨 `504` | **응답 예산 40초**를 계약에 명시(`AI-11` §3)하고 서버가 먼저 끊어 `503 AI_UNAVAILABLE` + `Retry-After` 를 준다 |
| 새로고침으로 대화가 사라지는데 안내가 없어 버그로 보임 | `AI-14`가 `retention=SESSION_ONLY` 와 `retentionNotice` 를 반환하고, 화면이 **질문 전에** 표시하도록 `FE-024` 완료 기준에 못박았다 |
| 클라이언트가 보낸 `history` 로 프롬프트 인젝션 | `history`는 참고 텍스트로만 쓰고 **Tool 선택·권한·기준 버전은 요청 컨텍스트로 고정**한다. 답변 숫자는 매번 Tool 결과로 재검증되어 잘못된 금액이 나올 수 없다 |
| `history` 무한 증가 | 최근 **10턴 · 4,000자** 상한. 넘으면 오래된 턴을 잘라내고 요청은 성공시킨다 |
| ERD 에서 테이블만 지우고 제약이 남아 DDL 이 깨짐 | 참조 라인 전부 제거 후 `grep` 으로 0건 확인 |
| 요구사항 분할본·통합본 문구 불일치 | 양쪽에 동일 문자열로 반영하고 `validate-contracts.cjs` 로 대조 |

**이 결정이 약화시킨 것**

`E1`에서 "검증한 주체가 기록한다"를 Simulation 소유의 결정적 근거로 들었는데, **기록이 없어지면서 그 근거가 사라진다.** 남는 근거는 결과 설명(`AI-06`)·CFO(`AI-08~09`)·카드 설명(`AI-002~003`)이 모두 simulation 이라는 점과 ERD 결정(`S15P21A308-364`)이다. 배치를 바꾸진 않았으나, 챗봇 질문의 데이터 다수가 `financial` 인 것은 사실이므로 **재검토 조건**을 남긴다 — 챗봇 질문의 대부분이 금융 데이터만 쓰게 되면 소유를 financial 로 옮기는 편이 낫다.

**Tool Gateway 코드 영향**

거의 없다. 게이트는 대화 저장과 무관하게 설계했다 — `AiRequestContext`가 값 타입이고 HTTP·저장소를 모른다. 바뀐 것은 주석 문구(`대화에 고정` → `요청에 고정`) 16곳뿐이고 로직·테스트는 그대로다.

### E6 — `twinVersion` 이 버전 번호인지 내부 id 인지 불명확하다 (팀 확인 필요)

`financial.financial_twin_version` 은 두 값을 모두 갖는다.

```
twin_version_id  BIGINT   PK (내부 id)
version_no       BIGINT   버전 번호
```

`TWIN-03` 은 경로 변수 `{twinVersion}` 을 "Twin 버전 **번호**"로 설명하고 `AI-10` 의
`basis.twinVersion` 도 같은 값으로 보인다. 그런데 `simulation.simulation_run` 이 저장하는
컬럼은 `twin_version_id` **하나뿐**이고, Simulation 은 `financial` 스키마를 읽을 수 없어
번호↔id 를 변환할 수단이 없다 (CLAUDE.md §6).

`FINANCIAL_TWIN_UPDATED` payload 의 `twinVersion` 도 같은 모호함을 갖는다
(`docs/event-contract.md` §1).

**이 Spec 의 처리**: `SimulationResultReadTool` 은 `run.twin_version_id = :twinVersion` 으로
매칭하고, 조회된 `twin_version_id` 를 payload 에 되돌려 준다.

두 값이 다르면 **조회 결과가 0건**이 되어 `NO_DATA_AVAILABLE` 로 안내된다 —
틀린 기준의 데이터를 반환하는 것보다 안전한 실패다. 다만 사용자에게는 "자료 없음"으로
보이므로 조용한 오작동처럼 느껴질 수 있다.

**김민서(Twin 소유)·최태선(SimulationRun 소유)과 확정이 필요하다.** 확정 방향 2개 —
① `twinVersion` 을 `twin_version_id` 로 통일하거나, ② Twin Internal REST 에 번호→id 조회를
추가한다.

### E5 — 런타임 예외 처리

| 상황 | 처리 |
|---|---|
| Tool 실행 Timeout | 해당 Tool만 `실패`로 표시. 나머지 결과 유지 |
| 동시 실행 상한 초과 | 대기 후 Timeout. 엔진 자원을 침범하지 않는다 |
| 조회 결과 0건 | 오류가 아니다. `NO_DATA_AVAILABLE` 경고 |
| 대화의 `scenarioId`가 삭제됨 | `PLAN_RESULT_READ`를 비가용으로 전환. 타 사업장 자원은 `RESOURCE_NOT_FOUND` |
| 기준 버전이 최신과 다름 | 고정 버전으로 조회한다. `stale` 표시는 상위 계층 몫 |

---

## 테스트 기준

### 정상 흐름

- `ScenarioReadTool`이 고정된 `scenarioVersion`의 계획을 반환한다
- `SimulationResultReadTool`이 결과 지표와 월별 흐름을 반환한다
- 두 Tool을 함께 요청하면 병렬 실행되고 결과가 Tool별로 구분된다
- 감사 로그에 `requestId` · Tool 코드 · 기준 버전 · 소요 시간 · 성공 여부가 남는다

### 실패 흐름 — 거절 6종

- 미등록 Tool 요청 → 거절, 실행되지 않음
- 필수 파라미터 누락·값 범위 초과 → 거절
- LLM이 다른 `businessId`를 제안 → **컨텍스트 값으로 덮어써 실행**되고, 타 사업장 데이터가 결과에 없다
- 고정 `twinVersion`과 불일치 → 거절
- capability 비가용 → 미호출 + 경고
- `allowExternalSources=false`에서 외부 Tool 요청 → 미호출 (`FR-AI-017`)

### Edge Case

- Tool 하나 실패 + 하나 성공 → 전체 실패하지 않고 경고와 함께 부분 결과 반환 (설계 5)
- 조회 결과 0건 → 오류가 아니라 `NO_DATA_AVAILABLE`
- 오류 응답·로그에 내부 Tool 이름·Safe Context 본문·계좌번호가 없다
- 쓰기 Tool 이름을 요청 → Registry에 없으므로 거절 (설계 2)
- 동시 요청이 상한을 넘어도 엔진 테스트가 영향을 받지 않는다 (설계 6)

### 실행 명령

```bash
./gradlew :simulation-service:test
```

ArchUnit 규칙(`ArchitectureRulesTest`)이 계층 경계를 함께 검증한다. `PostgresTestSupport`로 Testcontainers를 띄우고 픽스처를 적재한다 — `infra/seed/`가 비어 있고 `simulation_result`에 쓰는 코드가 없으므로 테스트 픽스처를 직접 만든다.
