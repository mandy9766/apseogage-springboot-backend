# 기본 예상·계획 1개 비교와 카드별 원인 기여도 계산

작성일: 2026-09-11

Jira: S15P21A308-263 (Sprint 2)

근거 Requirement:
- FR-TWIN-013 — 비교 보기는 직전 12개월 실제와 향후 12개월 결과를 같은 12개월 축에 두 선으로 겹쳐 표시하고, 과거와 미래를 24개월 연속 시간축으로 연결하지 않는다
- FR-TWIN-014 — Dashboard의 KPI·차트는 동일한 기준월·SimulationResult 버전을 사용
- FR-SIM-001 / FR-SIM-002 — 입력 Snapshot 저장 · 동일 엔진 버전·동일 입력은 동일 결과
- FR-SIM-003 — 30일 일별과 기준월 포함 12개월 월별을 같은 입력으로 계산하되 별도 조회·표시
- FR-SIM-004 — 날짜별 시작 잔액·수입·지출·종료 잔액
- FR-SIM-005 ~ FR-SIM-010 — Cash Gap·최소 유지 잔액 위반·최저 잔액·최대 부족액·안전마진·회복 시점 (이 Spec은 **계산하지 않고 인용**한다 — §제외 범위)
- FR-SIM-011 — 기본 예상과 사용자 계획 1개의 잔액·매출·변동비·공헌이익·운영비·현금흐름·일정 차이. 공헌이익은 매출-변동비이고 순이익·현금잔액과 구분한다. 같은 변동비를 두 번 차감하지 않으며 정산·지급 시점 차이를 반영한다
- FR-SIM-012 — 카드·요인별 결과 기여도를 계산하고 직접 효과와 나비효과의 비교 기준을 표시한다. 전체 계획의 기본 예상 대비 변화와 나비효과의 직접 효과만 대비 변화를 구분하고 **상호작용을 각 카드에 중복 귀속하지 않는다**
- FR-SIM-014 — AI가 생성한 숫자를 금융 입력으로 사용하지 않는다
- FR-SIM-015 / FR-SIM-018 — 엔진 버전 저장 · Result의 기준 시점·기간·품질·가정 추적
- FR-RES-002 — 기본 예상과 사용자 계획을 동일 기간 축에서 비교
- FR-RES-017 — MVP 결과 비교는 `기본 예상`과 현재 실행한 계획 1개가 기본 단위이며 **같은 기준월·기간·Twin 버전**으로 나란히 표시
- FR-RES-018 — 연간 누적·월평균 순현금흐름·최저 잔액과 시점·순현금흐름 음수 월 수·Cash Gap·최소 유지 잔액 위반 표시
- NFR-001 — 동일 엔진 버전·동일 입력은 동일 결과
- NFR-002 — 골든 데이터의 결과는 수작업 정답과 일치
- NFR-004 — 데이터 시점·기간·품질·Twin·입력·가정·예측 모델·엔진 버전과 비용 연동 근거를 추적
- NFR-035 — 현재 잔액·지금 사용 가능한 현금·순현금흐름·최저 월말잔액을 서로 다른 개념으로 표시
- BR-013 — AI의 모든 금액·날짜는 Engine 또는 승인 입력으로 추적 가능
- BR-028 — Dashboard KPI·차트·유입/유출·결과 비교는 동일 SimulationResult와 기준월 사용
- BR-037 — Dashboard는 ACTIVE 계획이 있으면 그 최종 결과를, 없으면 기본 예상 결과를 표시

관련 API:
- SIM-02 (시뮬레이션 결과 리포트 조회) — `scenarioMonthly`, `baselineMonthly`, `comparisonMetrics`, `causeContributions`
- RES-06 (시나리오 비교) — `columns[].series`, `columns[].metrics`
- DASH-01 (대시보드 조회) — 비교 보기·전망 보기가 같은 Result를 쓴다
- AI-06 (시뮬레이션 결과 설명) — **소비자.** `why[]`가 이 작업의 산출물을 읽는다
- 하위 호환 확인만: RES-05

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-10-daily-cashflow-engine.md` (BE-021 — `DailyLedger`·`DailyRisk`)
- `docs/specs/2026-09-10-monthly-projection-engine.md` (BE-022 — `MonthlyProjection`·`MonthlyRisk`)
- `docs/specs/2026-09-10-simulation-result-persistence.md` (BE-023 — 두 해상도 영속 저장. 워킹트리 진행 중)
- `docs/specs/2026-09-11-dashboard-goal-metrics.md` (BE-024 — 파생 지표. 미확인)
- `docs/specs/2026-09-10-simulation-result-explanation.md` (AI-06 — `why[]` 소비자. 구현 완료)
- `docs/specs/2026-09-09-simulation-storage-mapping.md` (v6 저장 매핑)

요구사항과 차이:
- `OQ-036` `OPEN` — 엔진이 `revenue`·`operatingExpense`를 만들지 않아 **`FR-SIM-011`의 손익 축(매출·변동비·공헌이익·운영비 차이)과 `effectImpacts[]`를 생산할 수 없다.** `cashIn`으로 대체하지 않는다(`BR-001`, `sim.md` §4). 이 Spec은 **현금 축 비교만** 만들고 손익 축을 §제외 범위로 명시한다.
- `OQ-039` `OPEN` — `simulation_run.scenario_version_id`가 항상 NULL이라 `SimulationResultReadTool`의 INNER JOIN이 한 행도 매칭하지 않는다. **이 Spec이 만드는 `causeContributions`를 `AI-06`이 읽으려면 그 경로가 살아 있어야 한다.** 이 Spec은 그 결함을 고치지 않고 의존 사실만 기록한다.
- `OQ-021` `OPEN` — 골든 Fixture의 기준월 실제 누적이 0이라 기준월 칸이 섞인 비교를 실제 경로로 검증할 수 없다.
- **기여도 배분 방식이 미합의다.** `financial-calculation.md` §4가 "복수 카드 상호작용의 기여도 배분 방식은 별도 합의한다"고 남겨 뒀다. 이 Spec은 §핵심 설계 3에서 **leave-one-out + 잔차 비귀속**을 제안한다 — `FR-SIM-012`와 `CauseContribution` javadoc이 이미 그 전제로 쓰여 있기 때문이다. **팀 확인 항목이다.**
- **`historicalActualMonthly`의 생산자가 문서 사이에서 붕 떠 있다.** SIM-02 필수 필드인데 `FIN-I01`에 없고, BE-022 Spec은 "Financial 소유. BE-024"라 적었으나 BE-024의 요구사항 목록에 `FR-TWIN-013`이 없다. `FR-TWIN-013`은 **BE-025에만** 있다. 이 Spec은 그 값을 만들지 않고(§제외 범위) 소유 확인을 요청한다.
- **선행 작업 표기와 실제가 다르다.** 정의서·Jira의 선행 작업은 `BE-024` 하나지만, 비교 대상인 `SCENARIO` Run을 만들려면 카드 전개(BE-028~BE-033)가 필요하다. 2026-09-11 문서 정정에서 본문에 명시했고 의존 간선 수는 바꾸지 않았다.

API 변경 여부:
- 없음 — `SIM-02`의 `comparisonMetrics` 추가와 `causeContributions` 4키 확정은 2026-09-11 문서 정정에서 끝났다. 이 작업은 그 계약을 **채우는 계산 계층**이다.

Event Contract 변경 여부:
- 없음

---

## 목표

한 `SimulationRun` 안에서 **같은 Twin Snapshot으로 BASELINE과 SCENARIO를 각각 계산**하고, 두 결과의 월별 순현금흐름 차이와 **카드별 귀속**을 만들어 `simulation_result`의 이미 존재하는 컬럼을 채운다.

`SIM-02`·`RES-06`·`DASH-01`이 같은 `resultId`에서 재계산 없이 같은 비교값을 읽고, `AI-06`의 `why[]`가 빈 배열을 벗어난다.

지금 막혀 있는 것은 넷이다.

1. **비교 대상이 없다.** `SimulationJobWorker`에 카드·효과를 `CashflowEntry`로 전개하는 코드가 0건이고 `SimulationTimeline`이 항상 `"BASELINE"`을 쓴다.
2. **`SimulationResult` Entity가 `cause_contributions`·`comparison_metrics`·`comparison_summary`를 매핑하지 않는다.** 컬럼은 `V1`에 있다.
3. **`AI-06`의 `why[]`가 항상 비어 있다.** `CauseContribution` javadoc이 그 사실과 이유(생산자는 BE-025)를 이미 적어 뒀다.
4. **`data_type`을 쓰는 코드가 한 값만 쓴다.** `ACTUAL`/`BASELINE`/`SCENARIO` 세 값이 V1 COMMENT에 정의돼 있는데 Worker는 `"BASELINE"`만 쓴다.

## 구현 범위

1. **한 Run에서 엔진 2회** — `SimulationJobWorker`가 같은 `TwinSnapshot`·같은 `engineVersion`으로 `runMonthly`를 두 번 부른다. 하나는 `scenarioEntries` 없이(BASELINE), 하나는 포함해서(SCENARIO). 일별 축(`runDaily`)은 **SCENARIO만** 계산한다 — `SIM-03`·`dailyRisk`는 계획 결과 하나만 노출한다.
2. **`ComparisonDelta`** (`engine/domain`, 순수) — 두 `MonthlyProjection`을 받아 월별 `cashIn`·`cashOut`·`netCashFlow`·`endingBalance` 차이 12칸과 연간 합계 차이를 만든다.
3. **`CauseAttribution`** (`engine/domain`, 순수) — leave-one-out으로 카드별 `impactAmount`·`share`를 만든다 (§핵심 설계 3). 출력은 `AI-06` `why[]`와 같은 4키다.
4. **`comparisonMetrics` 산출** — 추가 금융비용·신규 부채·일정 지연·계획 변경량. `V1` COMMENT(`FR-SIM-011 추가 금융비용 / 신규 부채 / 일정 지연 / 계획 변경량`)가 정한 네 항목이다.
5. **Timeline 저장 확장** — `data_type`을 `BASELINE`/`SCENARIO`로 분기하고 MONTHLY 12행을 계열마다 저장한다. 한 Run의 행 수는 `DAILY 30(SCENARIO) + MONTHLY 12(SCENARIO) + MONTHLY 12(BASELINE) = 54`다.
6. **`SimulationResult` 컬럼 매핑 추가** — `cause_contributions`(JSONB, 4키 배열)·`comparison_metrics`(JSONB)·`comparison_summary`(JSONB). BE-023이 여는 **같은 트랜잭션**에 얹는다.

## 제외 범위

- **손익 축** — `profitabilityMonthly[]`·`effectImpacts[]`·공헌이익·`comparisonBasis`(`BASELINE`/`DIRECT_ONLY`). 엔진에 `revenue`·`operatingExpense`가 없어 **만들 수 없다** (`OQ-036`). `FR-SIM-011`의 현금 축 부분만 이번에 충족하고, 손익 축은 `OQ-036` 결정 후 별도 Spec으로 붙인다. **`cashIn`을 매출로 대체하지 않는다.**
- **`historicalActualMonthly`(전년도 실제 12개월)** — 관측값이고 Financial 소유다. 이 Spec은 만들지 않는다. `FR-TWIN-013`에서 BE-025가 지는 몫은 **두 선이 같은 12개월 축 위에 놓이도록 축을 맞추는 것**이지 과거 실적을 생산하는 것이 아니다.
- **Decision Card 효과를 `CashflowEntry`로 전개하는 것** — BE-028·BE-029·BE-030·BE-031·BE-033. 이 Spec은 전개된 `scenarioEntries`를 **입력으로 받는다.**
- **일별·월별 원장과 위험 지표의 계산 자체** — BE-021·BE-022(구현 완료). `DailyRisk`·`MonthlyRisk`를 **인용하고 재계산하지 않는다.**
- **진단·Dashboard 파생 지표와 운영 목표 평가** — BE-024 (`summary`·`goalEvaluation`·`operatingPolicy`).
- **Result 영속 저장 골격과 조회 Controller** — BE-023.
- **개선안 후보 재계산** — BE-035·BE-036 (`improvementSuggestions`).
- **AI 설명 문장 생성과 숫자 교차검증** — AI-06(구현 완료)·BE-027.
- **`simulation_run.scenario_version_id` NULL 문제** — `OQ-039`. BE-023·AI 조회 경로 소유.
- **DB Migration** — 필요 없다. 세 컬럼과 `data_type`이 모두 `V1__init_simulation.sql`에 있다.
- **화면 구현** — FE-009·FE-014.

## 핵심 설계

### 1. 두 계열은 같은 Snapshot에서, 한 Run 안에서

`FR-RES-017`이 "같은 기준월·기간·**Twin 버전**"을 요구하고 `BR-028`이 "동일 SimulationResult"를 요구한다. BASELINE을 별도 Run으로 돌리면 그 사이 Twin이 바뀔 수 있고, 두 `resultId`를 짝지어 주는 계약도 없다.

**`1 SimulationRun = 1 TwinSnapshot`**(CLAUDE.md §6)을 그대로 지키면 답이 나온다 — Run 시작 시 받은 Snapshot 하나로 엔진을 두 번 돌린다. 두 호출의 차이는 `scenarioEntries`가 비었는지뿐이므로, **차이에 Twin 변화가 섞일 수 없다.**

저장 형태도 이미 준비돼 있다. `simulation_timeline.data_type`의 V1 COMMENT가 `ACTUAL / BASELINE / SCENARIO — FR-TWIN-011 실제·기본 예상·계획 구분`이다. 새 테이블도 새 컬럼도 만들지 않는다.

일별 축을 BASELINE까지 두 벌 계산하지 않는 이유: `SIM-03`과 `SIM-02.dailyRisk`가 **계획 결과 하나만** 노출한다. 쓰지 않을 30행을 계산해 저장할 이유가 없다.

### 2. 비교 지표는 순현금흐름이 중심, 잔액은 보조

`FR-RES-017`·`FR-RES-018`·`sim.md` §4가 일관되게 순현금흐름을 비교 축으로 삼는다. `endingBalance` 차이는 누적값이라 **어느 달의 결정 때문인지 말해 주지 못한다** — 12월에 한 번 지출하면 12월부터 8월까지 아홉 칸이 전부 음의 차이로 물든다.

그래서 `ComparisonDelta`는 월별 `netCashFlow` 차이를 정본으로 두고 `cashIn`·`cashOut`·`endingBalance` 차이를 함께 담되, **연간 합계는 `netCashFlow` 차이로만 만든다.** `endingBalance` 차이를 12개 더하면 같은 지출을 아홉 번 세게 된다.

`NFR-035`에 따라 이 네 값은 화면에서도 서로 다른 이름으로 나가야 한다.

### 3. 기여도 = leave-one-out, 잔차는 어느 카드에도 귀속하지 않는다 (**팀 확인 필요**)

`FR-SIM-012`는 "상호작용을 각 카드에 중복 귀속하지 않는다"이고, `CauseContribution` javadoc은 "상호작용을 여러 카드에 중복 귀속하지 않으므로 합이 `1.0`이 아닐 수 있다"이다. 두 문장이 **leave-one-out을 전제**한다.

```
totalDelta      = Σ(plan.netCashFlow - baseline.netCashFlow)          … 12개월 합
impact(card_i)  = totalDelta - Σ(planWithout_i.netCashFlow - baseline.netCashFlow)
residual        = totalDelta - Σ impact(card_i)                        … 상호작용
```

`impact(card_i)`는 "이 카드를 빼면 전체 차이가 얼마나 줄어드는가"다. 카드가 서로 영향을 주면 `Σ impact ≠ totalDelta`이고 그 잔차가 `residual`이다. **`residual`을 카드에 나눠 붙이지 않는다** — 그것이 `FR-SIM-012`가 금지한 중복 귀속이다.

`share`의 분모에 `|residual|`을 포함한다.

```
share(card_i) = |impact(card_i)| / ( Σ|impact(card_j)| + |residual| )
```

절댓값을 쓰는 이유: 계약이 `share`를 `0.0 ~ 1.0`으로 정의한다. `impact / totalDelta`로 하면 유입 카드와 유출 카드가 섞일 때 **음수 `share`**가 나와 계약을 깬다. 분모에 `|residual|`을 넣는 이유: 그래야 `Σ share ≤ 1.0`이 되어 "합이 `1.0`이 아닐 수 있다"는 계약 문구가 **실제로 성립**한다. 잔차를 빼면 합이 항상 정확히 `1.0`이 되어 상호작용이 없었던 것처럼 보인다.

분모가 `0`이면(모든 카드가 순현금에 영향 없음) `share = 0`으로 두고 `impactAmount = 0`을 그대로 싣는다. 항목을 빼지 않는다 — "영향 0"과 "계산 안 함"은 다르다.

**비용**: 카드 `N`장이면 엔진을 `N + 2`회 돈다(BASELINE 1 + SCENARIO 1 + LOO N). 전부 순수 계산이고 같은 Snapshot을 쓰므로 Twin 재조회는 없다. `NFR-013`의 후보 탐색 예산과는 별개 경로다.

**이 절이 `financial-calculation.md` §4의 "별도 합의" 대상이다.** 팀이 다른 배분(Shapley·순차 귀속)을 택하면 §3만 바꾸면 되도록 `CauseAttribution`을 한 클래스에 가둔다.

### 4. 가정에서 온 원인은 `cardId = null`이다

`CauseContribution` javadoc: *"가정에서 온 원인이면 `null` 이며 **그 자체가 의미다**"*. 겨울 매출 감소 가정처럼 카드가 아닌 원인이 있다. leave-one-out은 카드에만 적용되므로, 가정 원인의 `impactAmount`는 **BASELINE 자체에 이미 반영돼 있어 이 차이에 나타나지 않는다.**

그래서 이번 범위에서 `cardId = null` 항목은 **만들지 않는다.** 타입은 그 값을 허용하되, 가정 원인의 귀속은 BASELINE 내부 분해가 필요해 별도 작업이다. 빈 값 대신 없는 항목으로 둔다 — 0원짜리 가정 원인을 지어내지 않는다.

### 5. 순수성과 결정론 (NFR-001)

`ComparisonDelta`·`CauseAttribution`은 `engine/domain`에 둔다. Spring·Repository·`LocalDate.now()`를 쓰지 않고 `ArchitectureRulesTest`가 이미 막는다. 금액은 전부 `Money`(원 단위 정수)다.

leave-one-out 순회는 **카드의 안정적인 정렬 순서**로 돈다(`cardPublicId` 오름차순). `HashMap`·`HashSet` 순회를 계산 경로에 두지 않는다 — 순서가 흔들리면 `share`의 분모 누적 순서가 달라져 원 단위에서 갈릴 수 있다.

### 6. 트랜잭션 경계

엔진 `N+2`회는 전부 순수 함수라 트랜잭션 **밖**에서 돈다. 저장만 BE-023이 이미 만든 `SimulationRun`·`SimulationResult`·`SimulationTimeline` 한 트랜잭션에 얹는다. Timeline 54행은 기존 batch insert 한 번으로 넣는다.

## API 영향

응답 계약 변경은 없다. 이미 정의된 필드를 **채운다.**

| API | 채워지는 필드 | 지금 상태 |
|---|---|---|
| SIM-02 | `baselineMonthly[]`, `comparisonMetrics`, `causeContributions[]` | 계약만 있고 생산자 없음 |
| SIM-02 | `scenarioMonthly[]` | BE-022가 계산하나 카드가 반영되지 않아 BASELINE과 같은 값 |
| RES-06 | `columns[].series`, `columns[].metrics.totalCost`·`scheduleDelayDays` | 같음 |
| DASH-01 | 비교 보기·전망 보기가 같은 Result를 쓴다 | 같음 |
| AI-06 | `why[]` | **항상 빈 배열.** 이 작업이 채운다 |

`causeContributions[]`의 키는 `cardId`·`label`·`impactAmount`·`share` 넷이며 **`AI-06` `why[]`와 같은 저장값**이다. `ResultExplanationReader`가 그 이름으로 읽고 있으므로 다른 이름으로 저장하면 이미 배포된 설명이 금액을 `0`으로 읽는다.

**Living Document 수정 필요: 없음.** SIM-02·RES-06 정정은 2026-09-11에 끝났다.

## DB 영향

**Migration 없음.** 대상이 전부 `V1__init_simulation.sql`에 있다.

| 컬럼 | 담을 값 | 현재 |
|---|---|---|
| `simulation_result.cause_contributions` (JSONB) | `[{cardId, label, impactAmount, share}]`. 없으면 빈 배열 | Entity 미매핑 |
| `simulation_result.comparison_metrics` (JSONB) | 추가 금융비용·신규 부채·일정 지연·계획 변경량 | Entity 미매핑 |
| `simulation_result.comparison_summary` (JSONB) | 기본 예상과의 차이 요약 (`FR-RES-002`/`FR-RES-017`) | Entity 미매핑 |
| `simulation_timeline.data_type` | `BASELINE` / `SCENARIO` 분기 | 항상 `"BASELINE"` |
| `simulation_timeline.axis_month_offset` | 12개월 축 위치 `0~11` | BE-023이 MONTHLY에 채운다 |

`financial`·`core`·`notification` 스키마는 건드리지 않는다.

## Event 영향

없음.

## 예외 상황

1. **카드가 0장이다** — `scenarioEntries`가 비면 SCENARIO와 BASELINE이 같은 값이다. 엔진을 두 번 돌리지 않고 같은 결과를 두 계열로 저장하며, `causeContributions`는 **빈 배열**, `comparisonMetrics`의 네 값은 `0`이다. Job을 실패시키지 않는다.
2. **`totalDelta = 0`인데 카드가 있다** — 카드가 순현금에 순영향을 주지 않는 경우다(예: 같은 달 유입·유출 상계). `share` 분모가 `0`이면 모든 `share = 0`으로 두고 `impactAmount`는 계산값 그대로 싣는다. 항목을 빼지 않는다.
3. **두 계열의 `baseMonth`·`twinVersion`·`engineVersion`이 다르다** — 있을 수 없는 상태다(같은 Snapshot·같은 상수). 방어적으로 `ComparisonDelta` 생성자에서 검사하고 다르면 `IllegalStateException`. 입력 오류가 아니라 계산 경로 결함이므로 `INVALID_JOB_INPUT`이 아니라 **`ENGINE_ERROR`** 로 옮긴다.
4. **금액 overflow** — 12개월 차이 합산에서 `Math.addExact`가 던지면 `IllegalArgumentException`으로 감싸 `INVALID_JOB_INPUT`으로 옮긴다. BE-021·BE-022와 같은 처리다.
5. **카드가 많아 LOO 비용이 커진다** — `N + 2`회다. 상한을 넘으면 계산을 건너뛰고 `causeContributions`를 빈 배열로 두되 `limitations`에 사유를 남긴다. **부분 기여도를 만들어 전체인 것처럼 싣지 않는다.** 상한값은 구현 시 설정으로 외부화한다.
6. **BE-023 미Merge 상태에서 착수** — `SimulationResult`·`SimulationTimelineBatchWriter` 시그니처가 흔들린다. Merge 전에는 §구현 범위 2~3(순수 도메인 2개)까지만 만들고 1·4~6(배선·저장)은 Merge 후에 한다.
7. **카드 전개(BE-028~BE-033) 미완** — `scenarioEntries`가 항상 비어 예외 1로 흘러간다. **결함이 아니다.** 그 상태에서도 이 Spec의 저장 구조와 빈 배열 계약은 완결된다.

## 테스트 기준

### 정상 흐름

1. `ComparisonDelta` — 월별 `netCashFlow` 차이가 `plan - baseline`과 원 단위로 같고, 연간 차이가 **월별 차이 12개의 합**과 같다.
2. 연간 차이를 `endingBalance` 차이의 합으로 만들지 **않음**을 고정한다 — 한 달에만 지출이 있는 Fixture에서 두 값이 달라지는 것으로 검증한다(§핵심 설계 2).
3. `cashIn`·`cashOut`·`endingBalance` 차이가 각각 별도 필드로 나오고 `netCashFlow` 차이와 섞이지 않는다(NFR-035).
4. **같은 Snapshot 불변성** — 한 Run의 BASELINE과 SCENARIO가 같은 `twinVersion`·`baseMonth`·`engineVersion`을 갖는다.
5. `CauseAttribution` — 카드 1장이면 `impact = totalDelta`, `residual = 0`, `share = 1.0`이다.
6. **상호작용이 있는 2장** — `Σ impact ≠ totalDelta`이고 `residual ≠ 0`이며 **`Σ share < 1.0`**이다. 이것이 `FR-SIM-012`의 핵심 회귀다.
7. **상호작용이 없는 2장** — `residual = 0`이고 `Σ share = 1.0`이다.
8. 유입 카드와 유출 카드가 섞여도 모든 `share`가 `0.0 ~ 1.0`이다(음수가 나오지 않는다).
9. 출력 키가 `cardId`·`label`·`impactAmount`·`share` 넷이고, 저장 후 `ResultExplanationReader`가 읽었을 때 금액·비율이 보존된다 — **`AI-06` `why[]`와의 왕복 테스트.**
10. Timeline이 `DAILY 30(SCENARIO) + MONTHLY 12(SCENARIO) + MONTHLY 12(BASELINE) = 54`행이고 `data_type`이 계열별로 다르다.
11. **결정론** (NFR-001) — 같은 입력 2회 실행의 `comparisonMetrics`·`causeContributions`가 원 단위로 같고 **배열 순서까지 같다**(§핵심 설계 5).

### 실패 흐름

12. 카드 0장이면 `causeContributions`가 빈 배열, `comparisonMetrics` 네 값이 `0`, 두 계열 값이 같다. **Job은 성공한다.**
13. `totalDelta = 0`인데 카드가 있으면 모든 `share = 0`이고 항목이 빠지지 않는다.
14. 두 계열의 `twinVersion`이 다르면 `IllegalStateException` → `ENGINE_ERROR`(재시도 불가).
15. 카드 수가 상한을 넘으면 `causeContributions`가 빈 배열이고 `limitations`에 사유가 남는다. **부분 목록을 싣지 않는다.**
16. `cardId = null` 항목을 이번 범위에서 만들지 않음을 고정한다(§핵심 설계 4) — 0원짜리 가정 원인을 지어내지 않는다.

### 주요 Edge Case

17. **한 달에만 효과가 있는 카드** — 그 달 `netCashFlow` 차이만 0이 아니고 `endingBalance` 차이는 그 달부터 12월까지 이어진다. 두 배열이 다르다는 것을 단언한다.
18. **기준월(`months[0]`)에 걸친 카드** — 기준월 칸은 실제 누적이 섞여 있다. 차이가 `expectedCashIn`/`expectedCashOut` 쪽에만 생기고 `actualCashIn`/`actualCashOut`은 두 계열에서 같다.
19. `residual`이 `totalDelta`보다 큰 경우(강한 상호작용) — `Σ share`가 작아지지만 여전히 `0.0 ~ 1.0` 범위 안이다.
20. 차이가 전부 음수인 계획에서 `share`가 전부 양수다.

### 검증 불가 — 이유를 남긴다

- **손익 축 비교(`profitabilityMonthly`·`effectImpacts`)** — `OQ-036`. 생산자가 없어 값 자체를 만들 수 없다. `FR-SIM-011`의 손익 부분은 이번 범위에서 **미충족임을 명시**하고 `cashIn`으로 대체하지 않는다.
- **`AI-06` 왕복의 실제 HTTP 경로** — `OQ-039`. `simulation_run.scenario_version_id`가 NULL이라 조회 JOIN이 매칭되지 않는다. 테스트 9는 **Reader 단위**로 검증하고 End-to-End는 `OQ-039` 해소 후로 미룬다.
- **기준월 실제 누적이 섞인 비교** — `OQ-021`. 골든 Fixture의 기준월 실제 누적이 0이라 테스트 18을 실제 Fixture 경로로 검증할 수 없다. **Fixture를 고치지 않는다** — 단위 테스트용 입력으로 검증하고 그 한계를 남긴다.
- **`historicalActualMonthly`와의 축 정렬** — 생산자 미정(§요구사항과 차이). 값이 없으면 정렬을 검증할 대상이 없다.

### 실행 명령

```bash
./gradlew :simulation-service:test --tests '*ComparisonDeltaTest' \
                                   --tests '*CauseAttributionTest' \
                                   --tests '*ResultExplanationServiceTest' \
                                   --tests '*SimulationJobWorkerTest'
./gradlew :simulation-service:test      # Docker Desktop 필요 (DB 기반 111건)
./gradlew :simulation-service:javadoc
python infra/seed/tools/generate_seed.py --verify    # exit 0 — 골든 미변경
```
