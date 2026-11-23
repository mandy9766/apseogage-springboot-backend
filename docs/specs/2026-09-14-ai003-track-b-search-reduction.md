# AI-003 · CARD-06 Track B 탐색공간 축소 구현

작성일: 2026-09-14
Jira: S15P21A308-293 (Sprint 3)

근거 Requirement:
- FR-OPT-002 (설정 상한 안에서 제한 전수조사 우선 · 생성/평가 후보 수 기록)
- FR-OPT-003 (탐색공간이 상한을 넘으면 범위 축소 또는 안전한 샘플링)
- FR-OPT-004 (모든 후보는 Simulation Engine으로 계산 · AI가 결과 숫자를 쓰지 않음)
- FR-AI-009 (하나의 Plan을 절대적 최적안으로 강요하지 않음)
- FR-AI-010 (AI가 잔액·이자·Cash Gap을 직접 계산·수정하지 않음)
- FR-AI-013 (AI 장애 시에도 카드 저장·Simulation 경로 유지)
- FR-AI-019 (AI에 원문 계좌번호·인증정보·불필요한 개인정보 전달 금지)
- NFR-002 (골든 데이터 결과가 수작업 정답과 일치 — 결정론)
- NFR-013 (1,000개 이하 후보 Simulation 10초 이내 목표)
- NFR-034 (AI Tool은 마스킹·집계 데이터만 전달)
- BR-007 (월별 목표가 없으면 판정 불가 · 0원 가정 금지)
- BR-040 (운영 유형 KEEP_RESERVE / MAX_REVENUE 평가 기준)

관련 API:
- `AI-I04` 탐색공간 축소 (`docs/api-spec/internal/ai.md`, 상태 `REVIEW`) — **이 작업이 신설 구현한다**
- `CARD-06` 운영 유형 적용·자동 배치 (`docs/api-spec/endpoints/card.md`) — `202` 경로 소비자. 계약 자체는 바뀌지 않는다

관련 Event:
- 없음 (`SIMULATION_JOB_REQUESTED`는 BE-033/INF-004가 이미 발행·소비한다. 이 작업은 Worker 내부 단계만 추가한다)

이전 Spec:
- `docs/specs/2026-09-14-be033-auto-placement-candidate-search.md` (§6이 이 작업과의 인터페이스를 규정 — 루프 소유권이 AI로 이관된 상태)
- `docs/specs/2026-09-08-ai-tool-gateway.md` (AI Service 경계·오류 봉투 선행)

요구사항과 차이:
- `OQ-045` (`RESOLVED`, 2026-09-14) — AI-003을 Track B 축소 전용으로 재정의하고 라운드 루프를 AI가 단일 호출 안에서 소유하기로 결정. 이 Spec은 그 결정을 그대로 따른다.
- `OQ-044` (`RESOLVED`) — `retryCount`를 AI 축소 카운터로 일원화. 따라서 `retry_no`와 `reduction_rounds`에 **같은 값**이 들어간다. 중복이지만 계약 필드가 둘이므로 그대로 따른다.
- `OQ-036` (미해결) — 엔진이 매출·운영손익을 만들지 않아 `MAX_REVENUE`의 1·2순위가 비어 있다. 실질 기준이 최저 잔액 하나가 되며, 결과에 `goalEvaluation.status=NOT_EVALUABLE` + `limitations`를 남긴다(`BR-007`).
- `OQ-015`를 뒤집지 않는다 — LangGraph 허용 범위("단일 호출 안 · 상한 있는 재생성 루프")에 정확히 해당하고, 턴 간 상태를 보유하지 않으며 Tool을 실행하지 않는다.
- **계약이 정하지 않은 지점을 이 Spec이 정한다** (아래 §핵심 설계 3·5·9). API 명세 보완이 필요하다 — 2026-09-14 사용자 승인으로 `internal/ai.md`에 반영했다.

API 변경 여부:
- 있음 — `AI-I04`가 상태 `REVIEW`로만 존재하고 구현이 없었다. 구현하면서 `internal/ai.md`에 아래를 채웠다 (2026-09-14 사용자 승인).
  1. 타임아웃 **12초 → 20초** (Job 예산 60초를 AI 20초 + 전수 탐색 40초로 나눔)
  2. `stopReason`에 **`PROVIDER_ERROR`** 추가 — 제공자 장애를 예산 소진과 구분한다
  3. **무축소 종료 시 `422 AI_SCHEMA_ERROR`** 규칙
  4. **`LOW_YIELD` 임계 = 직전 라운드 대비 10% 미만 감소**
  5. `currentN`은 **참고값**이며 서버가 재계산한다는 사실

Event Contract 변경 여부:
- 없음

---

## 목표

`N > N_TARGET`이라 `202`로 접수된 CARD-06 자동 배치 Job이, **AI가 줄인 탐색공간 안에서 전수 탐색을 끝내고 `BEST_IN_REDUCED`로 결과를 낸다.** AI Service가 멈춰 있어도 같은 Job이 축소 없이 Track A 전수 탐색으로 결과를 낸다.

숫자는 Backend가 만든다. AI는 **어느 카드의 어느 월을 남길지만** 고른다.

## 구현 범위

### A. AI Service (`ai/ai-service`)

1. **`POST /internal/ai/search-reductions` 엔드포인트 신설** — `app/api/routes.py`. 기존 세 엔드포인트와 같은 `/internal/ai` prefix, 같은 오류 봉투(`_error`), 같은 `Depends(llm)` 패턴을 쓴다.
2. **요청·응답 모델** — `app/api/schemas.py`에 `SearchReductionRequest` / `SearchReductionResponse`. 기존 `Strict`(`extra="forbid"`)를 상속한다. 필드는 `docs/api-spec/internal/ai.md` `AI-I04` §1·§2 그대로.
3. **결정론적 축소 모듈 신설** — `app/reduction.py`. LLM을 부르지 않는 순수 함수만 둔다.
   - `combination_count(cards) -> int` — 잠기지 않은 카드의 허용월 수를 곱한다. **`N` 계산은 여기서만 한다.**
   - `validate_round(original, proposal) -> bool` — 3항목 검증(원본 허용월의 부분집합 · 잠긴 카드 불변 · 카드 집합 동일).
   - `stop_reason(...)` — 종료 조건 4가지 판정.
4. **프롬프트** — `app/llm/prompts.py`에 `SEARCH_REDUCTION_SYSTEM` · `search_reduction_user_message()` · `SEARCH_REDUCTION_SCHEMA`(`strict: true` JSON Schema). 시스템 프롬프트에 **"숫자를 계산하지 마라. 남은 조합 수는 우리가 알려준다"**를 명시한다.
5. **호출별 `temperature` 오버라이드** — `StructuredLlm.complete(..., temperature: float | None = None)`. 전역 설정은 `0.2`인데 이 호출은 `0.0`이어야 한다(`NFR-002`). 기존 세 호출의 동작은 바뀌지 않는다(기본값 `None` → 설정값 사용).
6. **라운드 루프** — 라우터 안에서 최대 `maxRounds`(요청값, 하드 상한 3)회, **총 예산 20초**(`time.monotonic()` 기준). 각 라운드: 현재 카드·점수·`currentN`·`targetN`·`floorN`을 담아 LLM 1회 호출 → 3항목 검증 → 통과하면 반영, 실패하면 **그 라운드를 되돌리고** 다음 라운드로.
   **라운드마다 남은 예산을 그 호출의 `timeout`으로 넘긴다**(§핵심 설계 9). 남은 예산이 2초 미만이면 라운드를 시작하지 않는다.

### B. Simulation Service (`backend/simulation-service`)

7. **점수 정규화** — `optimization/domain/CardMonthScoreNormalizer` 신설. `CardMonthScore`(원 단위 금액)를 운영 유형별 사전식 순위로 줄 세운 뒤 **0~100 정수**로 정규화한다. **원 단위 금액을 AI로 내보내지 않는다**(`NFR-034`). 같은 입력이면 같은 점수가 나온다(동점은 카드ID 오름차순 → 월 오름차순으로 확정).
8. **축소 포트와 클라이언트** — `optimization/application/SearchSpaceReducer`(인터페이스) + `optimization/infrastructure/AiServiceSearchSpaceReducer`. `AiServiceExplanationNarrator`와 같은 `@ConditionalOnExpression("!'${apseogage.ai.base-url:}'.isBlank()")` · `RestClient` 패턴을 그대로 따른다. **읽기 타임아웃 25초** — AI 예산(20초)보다 길게 둔다(계약 §4).
9. **최종 1회 재검증** — `AiServiceSearchSpaceReducer`가 응답을 받은 직후 ① 남긴 월이 원본 허용월의 부분집합인가 ② 잠긴 카드를 건드리지 않았는가 ③ `resultN`이 실제 곱과 맞는가를 확인한다. **하나라도 틀리면 축소를 버리고 빈 결과를 돌려준다**(fail-closed).
10. **탐색 연결** — `OptimizationJobExecutor.run(...)`에 `SearchSpaceReducer reducer`(nullable) 파라미터를 추가한다. 점수 산정 직후·열거 직전에 한 번 끼어든다. `reducer == null`이거나 축소가 비면 기존 경로 그대로(`reduced=false`).
11. **Worker 연결** — `SimulationJobWorker.runOptimization`이 `reducer`를 넘긴다. 축소가 적용되면 `AutoPlacementSearch` 입력의 `reduced=true` → 결과 상태 `BEST_IN_REDUCED`(`FR-AI-009` — `OPTIMAL`이라 부르지 않는다).
12. **영속** — `V16__optimization_run_reduction_rounds.sql`로 `simulation.optimization_run`에 `reduction_rounds INT NOT NULL DEFAULT 0` 추가. `JdbcOptimizationRunRepository.save`가 `retry_no`·`reduction_rounds` 양쪽에 라운드 수를 쓴다(`OQ-044` 일원화).
13. **설정 키** — `apseogage.optimization.n-floor`(다양성 하한)를 `application.yml`에 선언하고, 새 환경변수 `OPTIMIZATION_N_TARGET`·`OPTIMIZATION_N_FLOOR`를 `.env.example`에 반영한다(`spring-service` Skill §6). `n-target`은 이미 쓰이고 있다(`OperatingProfileService:87`).
    **라운드 상한은 설정 키로 빼지 않는다** — `AiServiceSearchSpaceReducer`의 상수 `MAX_ROUNDS=3`이다. 계약(`AI-I04`)과 AI Service 스키마(`maxRounds: le=3`)가 이미 3을 하드 상한으로 못박았으므로, 운영 중 바꿀 수 있는 값처럼 보이게 만들면 계약과 어긋난 값이 주입될 수 있다(CLAUDE.md §8 — 설정 항목을 늘리지 않는다).

## 제외 범위

- **추천 실행 월·제약 미충족 사유의 문장 설명** — MVP 제외(`OQ-045`). 해당 문자열은 Engine이 이미 만든다(`OPT-02 plans[].selectionReason`=BE-035, `CARD-06 placements[].reason`=BE-033).
- **`AI-08`·`AI-09` 엔드포인트** — 폐기(`OQ-045`). 이 작업이 되살리지 않는다.
- **후보 생성·평가·순위 계산** — BE-033. 이 작업은 탐색공간만 줄인다.
- **하드 제약 판정·`conflicts` 생성** — BE-034.
- **추천안 선정·`improvementSuggestions`** — BE-035.
- **`FR-OPT-009`(제한 재탐색)·`FR-OPT-012`(확장형 검색 모듈)** — MVP 제외(`OQ-044`).
- **매출 축 생산** — Financial(BE-020 / `FIN-I01`), `OQ-036`.
- **Track A(`200`) 동기 경로** — AI를 부르지 않는다. 이 작업이 건드리지 않는다.
- **LangGraph 의존성 도입** — 아래 §핵심 설계 1 참조. 도입하지 않는다.
- **AI Service의 DB 접근·Kafka·Tool 실행** — 이 서비스는 스키마도 DB 계정도 갖지 않는다(CLAUDE.md §6).

## 핵심 설계

### 1. LangGraph를 도입하지 않는다

요구사항 정의서의 "기술·연동" 칸은 `LangGraph(단일 호출 내)`라 적혀 있다. 그러나 **계약이 요구하는 것은 "루프가 단일 호출 안에서 돈다"이지 특정 라이브러리가 아니다**(`internal/ai.md` §"LangGraph를 쓸 수 있는 범위").

이 루프는 상한 3회, 분기 없음, 노드 1개(LLM 호출) + 결정론 검증이다. `for` 문 십여 줄로 끝난다. 그래프 프레임워크는 이 모양에 상태 스키마·노드 등록·컴파일 단계를 얹고, `ai-service`의 의존성 5개(`fastapi`·`uvicorn`·`pydantic`·`pydantic-settings`·`httpx`)에 무거운 트리를 하나 더 들인다. CLAUDE.md §8(최소 변경)과 `ponytail` 6단 사다리 기준으로 **만들지 않는다.**

루프가 실제로 그래프가 되어야 할 때(분기·병렬 노드·체크포인트) 그때 도입한다. **이 판단은 계약을 위반하지 않는다** — 단일 호출·무상태·Tool 미실행이라는 `OQ-015`의 조건은 그대로 지켜진다.

### 2. `N` 계산을 LLM에게 맡기지 않는다

라운드마다 남은 조합 수는 `app/reduction.py`의 `combination_count()`가 곱셈으로 구해 **다음 라운드 프롬프트에 사실로 넣어 준다.** LLM은 `resultN`을 응답 스키마에 담지 않는다 — 응답에 담는 것은 `reducedCards`뿐이고, `resultN`·`rounds`·`stopReason`·`targetReached`는 전부 파이썬이 채운다.

이유: LLM이 `4 × 5 × 3 = 60`을 `45`로 잘못 세면 목표 미달을 "달성"으로 오판하고 루프가 일찍 끝난다. 그러면 소비자의 Job 예산이 전수 탐색에서 터진다(`FR-AI-010`).

### 3. 라운드 실패 처리 — 되돌림, 그리고 무축소 종료

| 상황 | 처리 |
|---|---|
| 검증 3항목 중 하나라도 실패 | **그 라운드 제안을 버리고** 직전 상태 유지, 다음 라운드로 |
| 응답 스키마 위반(`LlmSchemaError`) | 같음 — 라운드 되돌림 |
| `429`·`503`(제공자 장애·키 미설정) | 즉시 루프 중단. 그때까지 줄인 것이 있으면 `200` partial, 없으면 계약 오류 코드 그대로 |
| **모든 라운드가 실패해 한 번도 줄이지 못함** | **`422 AI_SCHEMA_ERROR`** |

마지막 줄이 계약에 없는 지점이다. `200` + `resultN == currentN`을 돌려주면 소비자가 "줄였는데 그대로"와 "못 줄였다"를 구분할 수 없다. 소비자는 어차피 두 경우 모두 Track A로 가지만, **로그와 지표에서 실패가 성공으로 위장되면 안 된다.**

### 4. 종료 조건 4가지

① `resultN <= targetN` → `TARGET_REACHED`
② `resultN <= floorN` → `FLOOR_REACHED` (이 밑으로 줄이지 않는다 — 다양성 하한)
③ 직전 라운드 대비 축소율이 하한 미만 → `LOW_YIELD`
④ `maxRounds` 소진 → `MAX_ROUNDS` / 20초 예산 소진 → `BUDGET_EXHAUSTED`

여기에 더해 제공자 장애(`429`·`503`·스키마 오류)로 루프가 끊겼는데 **그때까지 줄인 결과가 유효하면 `PROVIDER_ERROR`**로 끝낸다. 예산 소진과 묶지 않는 이유는 원인이 다르기 때문이다 — 전자는 AI 제공자, 후자는 예산 설정이다. 한 코드로 묶으면 운영자가 "예산이 모자라구나"로 잘못 읽고 엉뚱한 값을 올린다.

②③④로 끝나면 `targetReached=false`로 **그때까지 줄인 결과를 반환한다.** 안 줄인 것보다 낫다.

### 5. `LOW_YIELD` 임계값

계약에 수치가 없다. **직전 라운드 `N` 대비 10% 미만 감소**를 임계로 둔다. 코드 상수이며 환경변수로 빼지 않는다 — 운영 중 조정할 값이 아니고, 설정 항목을 늘리면 같은 입력에 다른 결과가 나올 수 있다(`NFR-002`).

근거: 3라운드 상한에서 라운드당 10% 미만이면 최선의 경우에도 `N`이 30%가 채 못 줄어든다. 그 정도면 LLM 호출 비용과 지연을 더 쓸 값어치가 없다.

### 6. Safe Context — 무엇을 보내지 않는가

| 보내는 것 | 보내지 않는 것 |
|---|---|
| `currentN`·`targetN`·`floorN`·`maxRounds` (정수) | **원 단위 금액** — 잔액·목표 미달액·매출 |
| `operatingPolicy` (`KEEP_RESERVE` / `MAX_REVENUE`) | 계좌번호·거래 원본·거래 상대방 |
| `cards[].cardId`·`locked`·`months[].month` | 사업장명·사용자 식별자·`businessId` |
| `months[].score` — **0~100 정규화 정수** | 내부 PK(`scenario_version_id` 등) |

`SearchReductionRequest`가 `Strict`(`extra="forbid"`)를 상속하므로 계약 밖 필드는 `400`으로 거절되고, `app/main.py`의 커스텀 핸들러가 **입력값을 응답에 되비치지 않는다**(`NFR-034`·`FR-AI-019`).

점수 정규화는 Spring이 한다(구현 범위 7). 금액이 AI 서비스 경계를 넘지 않는 지점이 여기다.

### 7. 재현성 (`NFR-002`)

- 호출은 `temperature=0`.
- **AI 전용 캐시는 만들지 않는다.** 계약이 말하는 "같은 `(scenarioVersion, twinVersion, operatingPolicy)`면 재호출하지 않는다"는 이미 **Job 접수 멱등성**이 담당한다 — 같은 요청은 새 Job을 만들지 않고 기존 Job을 재사용한다(`AcceptedJob.reused`, `V3__job_intake_identity_and_hash`). 그 위에 AI 응답 캐시를 한 겹 더 두면 같은 일을 두 곳에서 하게 된다(CLAUDE.md §8). `optimization_run`에는 라운드 수(`reduction_rounds`)만 남긴다.
- 정규화 점수는 동점을 카드ID → 월 오름차순으로 확정해 입력이 같으면 항상 같다.
- 테스트는 LLM 응답 스텁으로 돌린다. 같은 스텁 두 번 → 같은 축소 결과.

### 9. 예산 배분 — 왜 라운드마다 남은 시간을 넘기는가

| 구간 | 시간 | 근거 |
|---|---|---|
| Job 전체 (`optimization-timeout`) | **60초** | `card.md` §CARD-06 "전체 실행 예산은 60초". 코드가 30초여서 문서와 어긋나 있었고, 이번에 코드를 문서에 맞췄다 |
| AI 축소 (`AI-I04`) | **최대 20초** | 위 60초에서 떼어낸 몫 (2026-09-14 사용자 결정) |
| 전수 탐색 | **최소 40초** | 나머지. `ctx.deadline`이 절대 시각이라 AI가 빨리 끝나면 그만큼 더 가져간다 |
| 소비자 읽기 타임아웃 | **25초** | AI 20초 + 네트워크·직렬화 여유 5초 |

**예산 확인만으로는 부족하다.** 라운드 사이에서만 시간을 재면, 예산이 0.1초 남았을 때 시작한 라운드가 제공자 설정값(`LLM_TIMEOUT_SECONDS` 기본 20초)만큼 더 돌 수 있다. 그러면 총 소요가 예산을 넘고, 소비자가 먼저 끊어 **이미 줄여둔 결과까지 버려진다** — LLM 호출 비용은 이미 나간 뒤다.

그래서 **라운드마다 남은 예산을 그 호출의 `timeout`으로 넘긴다.** 남은 예산이 2초 미만이면 아예 호출하지 않는다 — 어차피 타임아웃인데 비용만 나간다. 이로써 AI Service는 어떤 경우에도 20초 안에 응답하고, 소비자는 25초까지 기다리므로 **부분 축소안이 반드시 전달된다.**

### 8. 트랜잭션·동시성·멱등성

- **AI 호출은 트랜잭션 밖이다.** `runOptimization`의 `CALCULATING` 단계에서 부르고, 저장은 기존 `SAVING` 트랜잭션 하나를 그대로 쓴다. 외부 HTTP를 DB 트랜잭션 안에서 부르지 않는다.
- **Job 멱등성은 기존 경로 그대로다** — `SimulationJobIntake`의 요청 해시·`Idempotency-Key`가 이미 담당한다. 이 작업이 새 멱등성 키를 만들지 않는다.
- **재시도 없음.** Spring은 `AI-I04`를 1회만 부른다. 실패는 재시도가 아니라 Track A 강등이다(계약 §5).
- **AI Service는 무상태다.** 라운드 상태는 요청 처리 중 지역 변수로만 산다. 수평 확장에서 깨지지 않는다(`OQ-015`).

## API 영향

- **`AI-I04` 신설 구현.** 계약(`docs/api-spec/internal/ai.md` §`AI-I04`)이 이미 `REVIEW` 상태로 존재하며, 요청·응답 필드는 그대로 구현한다. **필드를 추가하거나 이름을 바꾸지 않는다.**
- **계약 보완 필요 2건** (승인 후 반영):
  1. §"오류" — 한 라운드도 축소하지 못했을 때 `422 AI_SCHEMA_ERROR`라는 사실.
  2. §2 `stopReason` — `LOW_YIELD` 임계가 "직전 라운드 대비 10% 미만 감소"라는 사실.
- **`CARD-06` 계약은 바뀌지 않는다.** `searchEvidence.reductionRounds`·`retryCount`는 이미 정의돼 있고(`card.md:895,899`) 이 작업이 값을 채울 뿐이다.

## DB 영향

| 대상 | 변경 |
|---|---|
| `simulation.optimization_run` | `reduction_rounds INT NOT NULL DEFAULT 0` 추가 (`V16`) |
| 마이그레이션 파일 | `V16__optimization_run_reduction_rounds.sql` — 현재 최신은 `V15` |
| 인덱스 | 없음 — 조회 조건에 쓰이지 않는다 |
| 다른 스키마 | 없음. `financial`·`core`·`notification`을 건드리지 않는다 |
| AI Service | **없음.** DB 계정도 스키마도 갖지 않는다(`03-roles.sh` 계정 4개) |

`DEFAULT 0`이므로 기존 행은 그대로 유효하다 — Track A로 만들어진 행은 실제로 축소 라운드가 0이다.

## Event 영향

없음. `SIMULATION_JOB_REQUESTED`의 payload·schemaVersion·Producer/Consumer 책임이 모두 그대로다. 이 작업은 Worker가 Job을 실행하는 **내부 단계**를 하나 추가할 뿐이다.

## 예외 상황

| 상황 | 동작 | 근거 |
|---|---|---|
| `apseogage.ai.base-url` 미설정 | `AiServiceSearchSpaceReducer` 빈이 만들어지지 않음 → `reducer == null` → Track A 전수 탐색 | `FR-AI-013` |
| AI Service 무응답·25초 타임아웃 | 축소 버림 → Track A | `FR-AI-013`, 계약 §4 |
| AI Service `429`·`503` | 같음 → Track A | `OQ-016` |
| AI Service `422`(모든 라운드 실패) | 같음 → Track A | §핵심 설계 3 |
| 최종 재검증 실패(부분집합·잠금·`resultN` 불일치) | **fail-closed** — 축소 버림 → Track A. **재시도하지 않는다** | 계약 §4 |
| 축소 후에도 `N`이 커서 예산 내 전수 탐색 실패 | 기존 동작 유지 — `BEST_SO_FAR` | BE-033 |
| `MAX_REVENUE` + 매출 자료 없음 | 축소는 최저 잔액 기준으로 수행하고, 결과에 `goalEvaluation.status=NOT_EVALUABLE` + `limitations` | `BR-007`, `OQ-036` |
| 모든 카드가 잠김 | 축소 이전에 이미 `422 NO_SEARCHABLE_VARIABLE` | `FR-OPT-001`, BE-033 |
| LLM이 카드를 통째로 지움(월 0개) | 검증 실패 → 라운드 되돌림 | §핵심 설계 3 |
| LLM이 월을 **추가**함 | 부분집합 위반 → 라운드 되돌림 | 계약 §2 |
| 요청에 모르는 필드(예: 계좌번호) | `400 VALIDATION_ERROR`, **입력값을 응답에 담지 않음** | `NFR-034`, `FR-AI-019` |

## 테스트 기준

### AI Service — `ai/ai-service/tests/test_search_reduction.py` (신규, pytest)

정상 흐름

1. `currentN=600`, `targetN=200` → 1라운드에 목표 도달 → `200`, `stopReason=TARGET_REACHED`, `targetReached=true`, `rounds=1`.
2. `resultN`이 `reducedCards` 허용월 개수의 **곱과 정확히 일치**한다(LLM 스텁이 틀린 수를 말해도 무시된다).
3. 같은 스텁으로 두 번 호출 → **완전히 같은 응답**(결정론, `NFR-002`).

실패 흐름

4. LLM이 원본에 없는 월을 제안 → 그 라운드 되돌림, 직전 상태 유지, `rounds`가 세어진다.
5. LLM이 `locked=true` 카드의 월을 바꿈 → 되돌림.
6. 모든 라운드 실패 → `422 AI_SCHEMA_ERROR`.
7. 제공자 `503`(키 미설정 포함) → 축소분 없으면 `503 AI_UNAVAILABLE`, 있으면 `200` partial + `targetReached=false`.

Edge Case

8. `floorN` 도달 → `FLOOR_REACHED`, 그 밑으로 줄이지 않는다.
9. 알 수 없는 필드(`rawAccount`) 포함 요청 → `400 VALIDATION_ERROR`이고 **응답 본문에 그 값이 없다**.

### Simulation Service — JUnit

10. `CardMonthScoreNormalizerTest` — 같은 `CardMonthScore` 목록이 항상 같은 0~100 점수로, 동점이 카드ID → 월 순으로 확정된다. **원 단위 금액이 결과에 남지 않는다.**
11. `AiServiceSearchSpaceReducerTest` — 재검증 3항목 각각의 위반에 대해 **빈 결과**(Track A 강등)를 돌려준다.
12. 같은 클래스 — 타임아웃·`5xx`·`422`에서 예외를 던지지 않고 빈 결과를 돌려준다(`FR-AI-013`).
13. `SimulationJobWorkerTest` — `reducer == null`이면 기존 Track A 경로와 **결과가 동일**하다(회귀 없음).
14. 같은 클래스 — 축소가 적용되면 `resultState=BEST_IN_REDUCED`이고 `reduction_rounds`·`retry_no`에 라운드 수가 저장된다.
15. `SimulationStorageMigrationTest` — `V16` 적용 후 `optimization_run.reduction_rounds`가 존재하고 기존 행이 `0`이다.

### 완료 판정

- `N > N_TARGET` Job이 축소를 거쳐 `BEST_IN_REDUCED`로 끝나고 `reductionRounds > 0`이 응답에 나온다.
- **AI Service를 내려도** 같은 Job이 Track A로 결과를 낸다.
- 위 15개가 전부 통과한다. `uv run pytest`(ai-service) · `./gradlew :backend:simulation-service:test` 실제 실행 결과를 MR에 붙인다.
