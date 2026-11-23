# BE-033 — 허용 실행 월 기반 자동 배치·Simulation 후보 평가

Jira: S15P21A308-281 (Sprint 3)

작성일: 2026-09-14

근거 Requirement:
- FR-SCN-018 (잠기지 않은 카드의 추천 실행 월과 추천 근거)
- FR-SCN-023 (허용 실행 월 범위, 직접 선택 월과 구분)
- FR-SCN-027 (지키기형/최고 매출형 평가 기준)
- FR-SCN-028 (운영 유형은 예측을 바꾸지 않고 배치 평가 기준에만 쓴다)
- FR-SCN-030 (회차 시작 월 집합과 회차 길이 분리)
- FR-OPT-001 ~ FR-OPT-012 (후보 생성·상한·전수조사·Engine 계산·제약 제거·순위·비교·재탐색·불가능 상태·신규 대출·확장 모듈)
- FR-SIM-006 (최소 유지 잔액 위반을 Cash Gap과 별도 계산)
- FR-SIM-009 (월별 보유 목표 대비 안전마진)
- FR-AI-009 (하나의 Plan을 절대적 최적안으로 강요하지 않는다)
- FR-AI-010 (AI는 잔액·이자·Cash Gap을 계산·수정하지 않는다)
- FR-AI-013 (AI 장애 시에도 Simulation 경로를 유지한다)
- FR-JOB-003 (Job 접수 commit 확인 후 202)
- FR-JOB-004 (영속 접수 기록이 없는 Job은 404)
- FR-JOB-008 (취소 시 부분 결과를 공개하지 않는다)
- NFR-002 (동일 결과 일관성)
- NFR-013 (1,000개 이하 후보 Simulation 10초 이내 목표)
- NFR-020 (이벤트 발행은 Outbox를 거친다)
- BR-001 (POS 매출은 현금 유입이 아니다)
- BR-006 (최소 유지 잔액 위반은 Cash Gap과 별도)
- BR-007 (월별 보유 목표의 안전마진 정의, 목표 없으면 null)
- BR-040 (운영 유형 2종과 각각의 평가 기준)
- BR-041 (자동 배치는 허용 실행 월 안에서만, 잠금 카드는 이동 금지)
- BR-046 (월말 보유 목표 = max(희망 잔액, 기본 예상 매출 × 비율), Soft Target)
- BR-047 (executionMonths는 회차 시작 월, runDurationMonths는 회차 길이)

관련 API:
- CARD-06 `POST /businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/operating-profile` — 접수
- OPT-02 `GET /businesses/{businessId}/stores/{storeId}/optimizations/{optimizationId}` — 202 경로 결과 조회
- JOB-01 — Job 상태·진행 폴링
- CARD-07 — 선택 후보 승인 (BE-032 범위)

관련 Event:
- `SIMULATION_JOB_REQUESTED` (기존 계약 그대로 사용, `jobType=OPTIMIZATION`)

이전 Spec:
- `docs/specs/2026-09-14-be032-operating-policy-and-card-schedule-storage.md` (직전 선행 — 실행 월·OperatingPolicy 저장)
- `docs/specs/2026-09-09-inf-004-simulation-job-worker-execution.md` (Job Worker 실행 골격. 이 Spec이 `OPTIMIZATION` 차단 분기를 해제한다)
- `docs/specs/2026-09-10-simulation-result-persistence.md` (BE-023 결과 영속)
- `docs/specs/2026-09-11-dashboard-goal-metrics.md` (BE-024 `GoalEvaluation`·`MonthlyGoals`)
- `docs/specs/2026-09-11-baseline-plan-comparison.md` (BE-025 비교. 이 Spec이 만드는 `SCENARIO` Run이 그 입력이다)

요구사항과 차이:
- **OQ-031 (OPEN)** — `FIN-I01`이 월별 매출 전망을 주지 않는다. BE-033이 필요한 최소 범위(`monthly[].revenue` 12칸)를 2026-09-14에 OQ 본문에 기록했다. 이 Spec은 그 12칸을 **필수 입력으로 요구하고 없으면 추정하지 않는다.**
- **OQ-036 (OPEN)** — 엔진이 `revenue`·`operatingExpense`를 만들지 않아 `MAX_REVENUE` 순위를 계산할 수 없다. 나비효과가 `REVENUE_RATE_CHANGE`/`EXPENSE_RATE_CHANGE` 둘뿐이라 `baselineRevenue`만 있으면 계획 매출을 만들 수 있다는 근거를 OQ에 기록했다.
- **OQ-040 (OPEN)** — `storeReserveWish`가 프로덕션에서 항상 0원이다. `KEEP_RESERVE` 목표선은 `baselineRevenue × ratio` 항으로 성립하지만 `MAX_REVENUE`의 목표선은 비율 항이 0(BR-046)이라 **항상 0원**이 된다.
- **OQ-041 (RESOLVED)** — CARD-06 기본 흐름의 명시 Hard Constraint는 월말 잔액 < 0원(Cash Gap) 고정 규칙이다. **이 결정을 그대로 따른다.**
- **OQ-042 (OPEN, 2026-09-14 신설)** — OPT-01 폐기로 희망 잔액의 Hard Constraint 승격 경로가 비었다. OQ의 "결정 전 구현 방침"에 따라 **승격 기능을 만들지 않고** Cash Gap만 하드 제약으로 판정한다.
- **선행 작업 표기와 실제가 다르다** — 요구사항 정의서의 선행은 원래 `BE-032, BE-023`뿐이었으나 후보를 평가하려면 카드 효과를 `CashflowEntry`로 전개해야 한다. 그 코드가 레포에 0건이라 2026-09-14에 `BE-028`~`BE-031`을 선행에 추가했다.

API 변경 여부:
- **있음 (이미 반영 완료)**. 2026-09-14에 `docs/api-spec/endpoints/card.md` [CARD-06]에 202 경로·`searchEvidence` 확장·오류 3종·결과 상태 4종·순위 규칙을 반영했고, `docs/api-spec/endpoints/opt.md`의 `OPT-01`·`OPT-03`을 `DEPRECATED`로 전환했다. 이 Spec은 그 계약을 구현 대상으로 삼으며 **추가 계약 변경을 하지 않는다.**

Event Contract 변경 여부:
- **없음**. `SIMULATION_JOB_REQUESTED`의 Topic·Payload·`schemaVersion`을 바꾸지 않는다. 신규 Topic을 만들지 않는다.

---

## 목표

사용자가 자동 배치를 위임한 카드(`scheduleMode=AUTO_PLACED`)를 **허용 실행 월(`allowedMonths`) 안에서만** 옮겨 본 뒤, 각 배치를 Simulation Engine으로 평가해 운영 유형 목표에 가장 맞는 배치를 **추천 근거와 함께** 돌려준다.

탐색공간이 감당 가능하면 그 자리에서 전부 계산하고, 크면 AI로 공간을 줄인 뒤 Job으로 돌린다. 어느 경로든 **숫자 판정은 Backend가 결정론적으로** 하며 같은 입력은 항상 같은 결과를 낸다.

## 구현 범위

### 1. 탐색공간 산출과 경로 분기

- `N = Π(잠기지 않은 카드별 허용 시작 월 수)`. 잠긴 카드(`locked=true`)와 `scheduleMode=USER_SELECTED` 카드는 선택지가 1개라 곱에 기여하지 않는다(BR-041).
- `N ≤ N_TARGET`이면 **Track A**(동기 `200`), 크면 **Track B**(`202` + `jobId`).
- `N_TARGET`은 이 Spec에서 값을 정하지 않는다. 벤치마크 산출물이다(§테스트 기준).

### 2. (카드 × 허용월) 단독 점수 — 열거 순서용

- 카드 `c`, 허용월 `m`마다 그 카드 하나만 배치한 상태의 Safety·Objective를 계산한다. 최대 20장 × 12월 = 240회.
- 카드마다 월을 점수 내림차순 정렬해 `rank`를 부여한다.
- **이 점수로 후보를 제거하지 않는다.** 다른 카드의 배치에 따라 실제 잔액이 달라지므로(매출 증가 나비효과) 제거하면 유효한 답을 잃는다. **열거 순서를 정하는 데만 쓴다.**

### 3. 랭크합 계층 열거 (전수 탐색)

- `Σ rank`가 0인 층(모든 카드가 1등 월) → 1인 층 → 2인 층 순으로 조합을 생성한다.
- 같은 층 안에서는 카드 ID 오름차순 → 월 오름차순으로 고정한다.
- 힙·방문집합을 쓰지 않는다. 재귀 한 번으로 층을 생성한다.
- 60초 예산에 잘려도 "각 카드 최선안에서 k칸 이내로 양보한 조합은 전부 봤다"가 성립한다.

### 4. 후보 평가와 하드 제약 필터

- 각 조합마다 카드 효과를 `CashflowEntry`로 전개해 `MonthlyProjectionInput`을 만들고 Engine으로 12개월을 계산한다(FR-OPT-004).
- **하드 제약은 Cash Gap(월말 잔액 < 0원) 하나다**(OQ-041). 위반 후보만 제거한다.
- **희망 잔액 미달은 후보를 제거하지 않는다.** `goalEvaluation.status=TARGET_SHORTFALL`로 미달 월·금액을 표시한다(BR-046, FR-OPT-006).
- 월 순현금흐름이 음수라는 이유만으로 제외하지 않는다(FR-SCN-028).
- `1 SimulationRun = 1 Twin Snapshot`. 후보마다 Twin을 다시 가져오지 않는다(BR-020).

### 5. 사전식 순위 + 1단계 허용오차 밴딩

```
KEEP_RESERVE  : 목표 미달 합계 → 미달 월 수 → 최저 현금 여유
MAX_REVENUE   : 12개월 계획 매출 합계 → 운영손익 → 현금 여유
```

- 가중합이 아니다. 1단계에서 승부가 나면 2·3단계를 보지 않는다(BR-040, FR-OPT-007).
- **1단계 기준에만 허용오차 밴딩을 적용한다.** 전체 최고값 `best`로 밴드를 만들고(`KEEP_RESERVE`는 작을수록 좋으므로 `best × (1+e)` 이하, `MAX_REVENUE`는 클수록 좋으므로 `best × (1-e)` 이상) 밴드 안의 후보만 2단계 기준으로 정렬한다.
- **후보끼리 짝지어 "오차 이내면 같다"고 비교하지 않는다.** 추이성이 깨져 `Comparator` 계약을 위반하고 1등이 입력 순서에 따라 달라진다.
- 최종 동점은 실행 월 오름차순 → 카드 ID 오름차순으로 깬다.
- **허용오차 `e = 0.05`(5%)로 확정한다(2026-09-14, 사용자 결정)** — 실측 후 조정을 전제한 값이다.

### 6. Track B — 탐색공간 축소 연동 (구현은 AI-003)

**2026-09-14 담당 이관**: LangGraph 호출·프롬프트·검증·재시도·Fallback의 구현 책임은 이 Spec(BE-033)이 아니라 **AI-003**(`S15P21A308-293`, 같은 담당자)이 진다. 이 절은 BE-033이 AI-003과 주고받는 인터페이스만 규정한다.

**2026-09-14 재수정 — AI-003 Track B 설계 확정.** 아래 세 항목은 최초 이관 시점의 초안이 뒤집힌 결과다(사용자 결정). 경계는 "누가 라운드를 도는가"가 아니라 "누가 결정론적 숫자를 계산·검증·확정하는가"로 다시 정의한다.

- BE-033은 AI-003에 **현재 `N`, 목표 `N`, (카드 × 월) 점수 요약**을 Safe Context로 전달한다. 계좌·거래 원본을 보내지 않는다.
- AI-003이 LangGraph로 라운드를 직접 돌며 우선순위를 판단하고, `N`이 목표 이하가 되면 **최종 축소안만** BE-033에 반환한다. **몇 개를 남길지는 AI-003이 라운드마다 스스로 판단한다** — 단 `N` 값 자체(곱·나눗셈)는 LLM이 산수를 하지 않고 AI 서비스 내부의 **파이썬 함수가 결정론적으로 계산**해 AI에 알려준다(LLM 산수 오류 차단).
- **라운드별 검증은 LangGraph 내부의 결정론적 코드가 한다**(BE-033이 매 라운드 검증하지 않는다). BE-033은 AI-003이 돌려준 **최종 결과를 1회만 재검증**한다: ① 제안된 월이 원본 `allowedMonths`의 부분집합인가 ② 잠긴 카드를 건드리지 않았는가 ③ 파라미터가 허용 범위인가. 이 3항목 검증은 그대로다. 최종 재검증이 실패하면 **fail-closed** — 축소안을 버리고 Track A 전수 탐색으로 떨어뜨린다(재시도하지 않는다).
- **루프 종료 판정은 AI-003이 한다** — ① `N ≤ N_TARGET` ② 다양성 하한 `N_floor` 도달 ③ 직전 라운드 대비 축소율이 하한 미만 ④ 최대 3회 또는 AI 예산 소진, 4개 조건 자체는 유지되나 그 판정 주체가 AI-003 내부 LangGraph다. **축소된 공간의 실제 계산·순위는 여전히 BE-033이 결정론적으로 수행한다** — 이 경계(숫자 계산은 Backend)는 바뀌지 않는다.
- AI-003 장애·타임아웃이면 **기본 결정론적 축소 정책**으로 진행한다. 서비스가 멈추지 않는다(FR-AI-013).
- AI-003의 호출·프롬프트·재시도 세부 설계는 `docs/요구사항 정의서.md#work-ai-003`을 따른다.

§7의 결과 상태(`BEST_IN_REDUCED`)는 이 재수정으로 변경되지 않는다.

### 7. 결과 상태와 반환

| resultState | 조건 |
|---|---|
| `OPTIMAL` | Track A에서 전체 공간 전수 탐색 완료 |
| `BEST_IN_REDUCED` | Track B에서 축소 공간 전수 탐색 완료. **최적이라 부르지 않는다**(FR-AI-009) |
| `BEST_SO_FAR` | 60초 예산 소진 |
| `INFEASIBLE` | 하드 제약 만족 후보 0건. **실패가 아니다** — 충돌 조건·최소 완화 조건을 반환한다(FR-OPT-010) |

- `searchEvidence`에 `generatedCandidates`·`evaluatedCandidates`·`rejectedByConstraint`·`retryCount`·`reductionRounds`·`searchComplete`·`selectionBasis`·`resultState`를 채운다(FR-OPT-002, FR-OPT-008).
- `placements[].reason`에 선택 근거를 담는다(FR-SCN-018). CARD-07 승인 시 `scenario_card_execution_month.placement_reason`으로 저장된다(BE-032 범위).

### 8. 후보 감사 저장

- Track A·B 모두 `simulation_job` 행을 만든다. 두 경로의 감사·재현 기록을 같은 모양으로 남긴다.
- `optimization_run`에 `feasible`·`sampling_applied`·`retry_no`·`retried_variables`를 기록하고, 대표 후보를 `optimization_candidate`에 남긴다.
- `simulation_job`의 `generated_candidate_count`·`evaluated_candidate_count`·`valid_candidate_count`·`infeasible_reason`·`current_stage`는 **이미 존재하는 컬럼**이다. 새로 만들지 않는다.

### 9. Worker 분기 해제

`SimulationJobWorker`가 `OPTIMIZATION`을 `ENGINE_EXECUTION_FAILED(retryable=false)`로 차단하는 분기를 제거하고 실제 실행 경로를 연결한다. `docs/specs/2026-09-09-inf-004-simulation-job-worker-execution.md`가 "경로가 붙으면 이 분기를 제거한다"고 예고한 지점이다.

## 제외 범위

- **카드 효과를 `CashflowEntry`로 전개하는 것** — 레포에 0건이며 BE-028~BE-031은 저장·CRUD·프리셋·검증만 했다. **이 전개기의 소속을 이 Spec에서 확정하지 않는다.** 범위에 넣으면 3 SP를 크게 넘으므로 팀 확인 항목으로 올린다(§예외 상황).
- Hard Constraint Validator 전반(부채·결제 조건·탐색 상한 위반 판정) — BE-034
- Preference 점수·유사 후보 제거·추천안 1개 선정의 고도화 — BE-035
- 제한 재탐색(FR-OPT-009)·확장형 검색 모듈(FR-OPT-012) — BE-036
- 신규 대출 허용 입력 경로(FR-OPT-011) — CARD-06 요청에 필드가 없고 `search_policy.financial_constraints`도 BE-032 범위 밖이다. **담당 미확정**
- 희망 잔액의 Hard Constraint 승격 — OQ-042 결정 전까지 만들지 않는다
- CARD-07 승인 저장 — BE-032
- `monthly[].revenue` 12칸을 **생산**하는 것 — BE-020(Financial)
- Gateway 공개 라우팅 신설, 프론트(FE-013) 연동
- AI 설명 문장 생성 — AI-003

## 핵심 설계

### 결정론 (NFR-002)

같은 `(scenarioVersion, twinVersion, engineVersion, operatingPolicy, 허용오차)`면 **항상 같은 `placements`와 같은 순위**가 나와야 한다. 이를 위해:

- 열거 순서가 고정된다(랭크합 층 → 카드 ID → 월).
- 허용오차 밴딩이 전체 1등 기준이라 입력 순서에 무관하다.
- 난수를 쓰지 않는다. 프로토타입(`frontend/src/pages/ui/simulation.tsx` `SimPlace.rearrange`)의 `Math.random()` 400회 시행을 **구현으로 옮기지 않는다**(Jira 인수 기준).
- AI가 순위를 정하지 않으므로 AI를 빼도 같은 축소 입력이면 같은 결과가 나온다.

### 트랜잭션 경계

- **Track A (동기)**: `simulation_job` + `optimization_run` + `optimization_candidate` 저장을 한 `@Transactional`로 commit한 뒤 `200`을 반환한다. ScenarioVersion·카드·정책은 **저장하지 않는다**(PREVIEW, BR-016).
- **Track B (비동기)**: 접수 시 `simulation_job` + 요청 해시 + Outbox를 **같은 트랜잭션**으로 commit한 뒤에만 `202`+`jobId`를 반환한다(FR-JOB-003, NFR-020, `docs/event-contract.md` §5). commit을 확인하지 못하면 `503 SIMULATION_INTAKE_UNAVAILABLE`이고 `jobId`를 반환하지 않는다.
- Worker의 결과 저장은 별도 트랜잭션이다. 실행 중 Twin·시나리오가 갱신돼도 **시작 시점 버전으로 완료한다**(BR-020).

### 멱등성

새 멱등성 계약을 만들지 않는다. 기존 Job 접수 규칙을 그대로 쓴다(`docs/api-spec/simulation-job-contract.md`).

- `(businessId, operationScope=OPTIMIZATION, idempotencyKey)` UNIQUE.
- 키가 달라도 `(businessId, operationScope, requestHash)`가 같은 `QUEUED`·`RUNNING` Job이 있으면 새 Job·Outbox를 만들지 않고 기존 canonical Job에 매핑해 `200 reused=true`를 반환한다.
- `requestHash`는 서버가 정규화해 만든다. 클라이언트가 준 값을 신뢰하지 않는다.

### 동시성

- 요청 해시가 **다른** 탐색이 이미 `QUEUED`·`RUNNING`이면 `409 OPTIMIZATION_ALREADY_RUNNING`.
- 서로 다른 키의 동시 요청은 활성 Job의 부분 UNIQUE 인덱스와 충돌 후 재조회로 하나에 수렴한다.

### 취소와 예산

- 취소는 **후보 또는 후보 묶음 계산 사이**에서 확인한다. 계산 중간에 끊지 않는다.
- 취소된 Job의 **부분 후보를 결과로 공개하지 않는다**(FR-JOB-008).
- 60초 예산 배분: 전처리·점수 5초 / AI 12초 / 검증·축소 3초 / 전수 탐색 40초. 초과 시 `BEST_SO_FAR`.
- `NFR-013`(1,000 후보 10초)은 **Track A 동기 경로의 목표**로 해석한다. Track B는 후보 수가 그보다 크므로 이 목표의 적용 대상이 아니며, 이 해석을 여기 남긴다.

### 메모리

전수 탐색 결과를 전부 들고 있지 않는다. 스트리밍으로 상위 K개만 유지한다. **`K = 20`으로 확정한다(2026-09-14, 사용자 결정)** — 추천안 2개(`KEEP_RESERVE`/`MAX_REVENUE`, OQ-043) + 개선안 10개를 뽑고도 BE-035 유사 후보 제거 여유가 남는 값이다.

### AI 경계 (FR-AI-010, CLAUDE.md §7)

- AI는 **탐색 파라미터·우선순위만** 만든다. 잔액·부족액·이자·시점·Cash Gap을 계산하거나 수정하지 않는다.
- AI에 전달하는 것은 Safe Context다 — 0~100 정규화 점수, `N`, 카드 식별자, 허용월 집합. **금액 원본·계좌·거래를 전달하지 않는다.**
- AI 응답과 Engine 값이 다르면 Engine 값을 쓰고 AI 응답을 폐기한다.
- Tool 선택권은 AI에 있으나 실행 권한은 없다. Allowlist는 Backend 고정.

### `baselineRevenue` 부재 시 동작

- `MonthlyGoals.of()`가 `KEEP_RESERVE`에서 `baselineRevenue == null`이면 `null`을 반환한다 — **이 동작을 유지한다.** `GoalEvaluation.status=NOT_EVALUABLE` + `limitations`에 사유를 담는다.
- **0원·추정으로 채우지 않는다**(BR-007, OQ-036 결정 전 구현 방침).
- 목업 12칸은 **테스트 픽스처에만** 둔다. 프로덕션 경로에 넣지 않는다.

## API 영향

**계약 변경은 이미 완료됐다.** 이 Spec은 구현 대상으로 참조만 한다.

| API | 상태 |
|---|---|
| `CARD-06` | 202 경로·`searchEvidence` 8필드·오류 3종·결과 상태 4종·순위 규칙 반영 완료. 명세 책임자가 박상은이므로 **추가 변경 시 합의 필요** |
| `OPT-02` | 유지. `202` 경로의 결과 조회처. `CARD-06` `200`과 같은 필드 집합을 내린다 |
| `OPT-01`·`OPT-03` | `DEPRECATED` (대체: `CARD-06`·`CARD-07`) |
| `JOB-01` | 변경 없음. `unit=CANDIDATE`, `processedCount`/`totalCount` 사용 |

**이 Spec에서 추가 API 변경을 하지 않는다.**

## DB 영향

**신규 Migration 1건이 필요하다** (SQL은 `/develop`에서 작성).

- `simulation.optimization_run`에 컬럼 추가 — `goal`, `generated_candidates`, `evaluated_candidates`, `rejected_by_constraint`, `result_state`, `conflicts`(JSONB), `minimum_relaxations`(JSONB). 현재 컬럼만으로는 `OPT-02` 필수 응답 필드를 만들 수 없다.
- `simulation.optimization_candidate` — **쓰기 경로만 신설**한다. 컬럼 추가 없음.
- `simulation.simulation_job` — **변경 없음.** 후보 수 3종·`infeasible_reason`·`current_stage`가 이미 있다.
- 다른 서비스 스키마(`core`/`financial`/`notification`)를 건드리지 않는다. Simulation은 `financial`을 직접 SELECT하지 않고 `FIN-I01`로 받는다(CLAUDE.md §6).

## Event 영향

**없음.** `SIMULATION_JOB_REQUESTED`를 기존 계약 그대로 쓴다. Topic·Payload·`schemaVersion`을 바꾸지 않고 신규 Topic도 만들지 않는다. 발행은 Outbox를 거치며 `KafkaTemplate`을 직접 부르지 않는다(NFR-020).

## 예외 상황

| HTTP / 상태 | code | 조건 |
|---|---|---|
| 400 | `VALIDATION_ERROR` | 유형/비율/분모 조합 오류 |
| 404 | `RESOURCE_NOT_FOUND` | 사업장·매장·시나리오 없음 또는 권한 없음. 타 사업장 자원도 404(403 아님) |
| 409 | `VERSION_CONFLICT` | `expectedScenarioVersion`/`expectedTwinVersion`이 현재와 다름 |
| 409 | `OPTIMIZATION_ALREADY_RUNNING` | 요청 해시가 다른 탐색이 실행 중 |
| 422 | `INCOMPLETE_CARD_EXISTS` | 금액·기간·활성 효과 기준값 미확정 |
| 422 | `INVALID_EXECUTION_MONTHS` | 허용 월 밖 배치·중복·회차 겹침 |
| 422 | `NO_SEARCHABLE_VARIABLE` | 모든 카드가 잠겨 탐색 변수 없음 |
| 422 | `SEARCH_SPACE_TOO_LARGE` | 축소 후에도 `N`이 상한 초과. `details`에 조합 수와 축소 권장 변수 |
| 422 | `NO_VALID_PLACEMENT` | **Track A 동기 경로 전용.** 하드 제약 만족 후보 0건 |
| 503 | `SIMULATION_INTAKE_UNAVAILABLE` | Track B 접수 commit 미확인. `jobId`를 반환하지 않는다 |
| Job `FAILED` | `JOB_EXECUTION_TIMEOUT` | 60초 초과 시 **쓰지 않는다** — `SUCCEEDED` + `BEST_SO_FAR`로 끝낸다 |
| Job `SUCCEEDED` | — | 유효 후보 0건도 성공이다. `resultState=INFEASIBLE` + `conflicts`·`minimumRelaxations` |

**팀 확인이 필요한 미결 사항 (구현 착수 전)**

1. **카드 효과 전개기의 소속** — BE-033 범위에 포함하면 Story Point 재산정이 필요하다. 별도 티켓으로 분리할지 결정해야 한다.
2. **`FIN-I01`의 `monthly[].revenue` 12칸** — BE-020(S15P21A308-259, `To Do`) 일정과 계약 추가 합의. 없으면 `KEEP_RESERVE` 목표선과 `MAX_REVENUE` 순위가 둘 다 성립하지 않는다.
3. **CARD-06 계약 변경 합의** — 명세 책임자는 박상은이다.
4. **OQ-042** — 희망 잔액 Hard Constraint 승격 경로.

## 테스트 기준

### 정상 흐름

- `N ≤ N_TARGET` → `200`, `resultState=OPTIMAL`, `reductionRounds=0`, AI 미호출.
- `N > N_TARGET` → `202` + `jobId`, `Location` 헤더 존재. Job `SUCCEEDED` 후 `OPT-02`가 `BEST_IN_REDUCED` 반환.
- `placements[]`의 모든 월이 해당 카드의 `allowedMonths` 안에 있다(BR-041).
- 잠긴 카드(`locked=true`)와 `USER_SELECTED` 카드의 실행 월이 입력과 **완전히 동일**하다.
- `runDurationMonths=2`, `executionMonths=[2026-03, 2026-05, 2026-09]`인 카드에서 중간 월(04·06·07·08)이 채워지지 않는다(BR-047).
- 운영 유형만 바꾸고 배치·입력이 같으면 **매출·비용·현금 계산값이 동일**하다(FR-SCN-028).
- `MAX_REVENUE` 순위가 잔액 합계가 아니라 계획 매출 합계를 쓴다(FR-OPT-007).

### 결정론 (NFR-002) — 이 Spec의 핵심 검증

- 같은 입력으로 두 번 호출하면 `placements`와 후보 순위가 **완전히 동일**하다.
- 후보 입력 순서를 섞어도 1등이 바뀌지 않는다(허용오차 밴딩이 전체 1등 기준인지 확인).
- 허용오차를 짝비교로 구현했다면 잡힌다: `[100, 104, 108]`을 정렬해도 `Comparator` 예외가 나지 않고 순서가 일정하다.
- 동점 후보가 여럿일 때 실행 월 → 카드 ID 순으로 정렬된다.
- AI 응답을 고정 스텁으로 바꿔도 같은 축소 입력이면 같은 결과가 나온다.

### 실패 흐름

- `expectedScenarioVersion` 불일치 → `409`, DB에 아무 것도 반영되지 않는다(새 행 자체가 생기지 않는지 확인).
- 모든 카드 잠금 → `422 NO_SEARCHABLE_VARIABLE`.
- 축소 후에도 상한 초과 → `422 SEARCH_SPACE_TOO_LARGE`, `details`에 조합 수와 축소 권장 변수.
- 하드 제약 만족 후보 0건 → Track A는 `422 NO_VALID_PLACEMENT`, Track B는 `SUCCEEDED` + `resultState=INFEASIBLE` + `conflicts`가 비어 있지 않음.
- 접수 commit 미확인 → `503`, `jobId` 없음.
- 타 사업장 `storeId` → `404`(403 아님).
- AI Service 전면 장애 → 기본 결정론 정책으로 진행해 **결과가 나온다**(FR-AI-013). `reductionRounds`에 실제 성공 라운드 수가 기록된다.
- AI가 `allowedMonths` 밖의 월을 제안 → 검증 실패 → 1회 재시도 → 폐기 후 기본 정책.
- AI가 잠긴 카드를 옮기라고 제안 → 검증 실패로 폐기.

### Edge Case

- `baselineRevenue`가 없음 + `KEEP_RESERVE` → `goalEvaluation.status=NOT_EVALUABLE`, `minimumGoalMargin=null`. **0원으로 채우지 않는다**(BR-007).
- `baselineRevenue`가 없음 + `MAX_REVENUE` → 목표선은 `storeReserveWish`로 만들어지지만 순위 평가가 불가하므로 그 사실이 `limitations`에 남는다.
- `storeReserveWish=0` + `MAX_REVENUE` → 목표선이 0원이라 비율 분모가 0. 0으로 나누지 않고 절대 금액 기준으로 전환한다(OQ-040 영향).
- Cash Gap 후보와 목표 미달 후보가 **섞여 있을 때** 전자만 제거되고 후자는 `TARGET_SHORTFALL`로 남는다(OQ-041).
- 월 순현금흐름이 음수지만 보유 현금으로 감당되는 후보가 **제외되지 않는다**(FR-SCN-028).
- `N_floor`가 `N_TARGET`보다 커서 목표에 도달할 수 없는 경우 → 축소를 중단하고 다양성을 지킨 채 전수 탐색으로 넘어간다.
- AI가 3라운드를 돌아도 `N`이 거의 안 줄면(축소율 하한 미만) 즉시 전수 탐색으로 전환한다.
- 60초 초과 → `resultState=BEST_SO_FAR`, `searchComplete=false`, 그때까지의 `evaluatedCandidates`가 기록된다.
- 실행 중 취소 → 부분 후보가 결과로 노출되지 않는다(FR-JOB-008).
- Twin 갱신이 실행 중에 발생 → 시작 시점 `twinVersion`으로 완료한다(BR-020).

### 회귀

- `optimization_run`에 컬럼을 추가해도 기존 `simulation_result`·`simulation_timeline` 조회가 깨지지 않는다.
- Worker의 `OPTIMIZATION` 분기를 해제해도 `SIMULATION`·`REEVALUATION`·`BACKTEST` 경로가 그대로 동작한다.
- 골든 데이터셋(`GoldenBaselineTest`·`GoldenScenarioRegressionTest`)의 기존 기대값이 바뀌지 않는다.

### 벤치마크 (값을 정하기 위해 실행한다)

- `SimulationEngine.runMonthly()` 1회 호출 비용을 `GoldenBaselineTest` 픽스처로 측정한다.
- `N_TARGET = 40초 ÷ (후보 1개 평가 시간)`으로 산출하고 **측정 근거를 문서에 남긴다.**
- 허용오차 `e = 0.05`는 확정값이다(§5). 실측 후 후보 분포에서 2단계 기준이 갈리지 않는 것으로 나오면 조정 여부를 재검토한다.
- **카드 효과 전개기가 없으면 측정할 수 없다.** 그 선행이 끝난 뒤 실행한다.
