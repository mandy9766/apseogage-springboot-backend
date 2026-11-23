# BE-035 — 추천 실행안 선정·유사 후보 표시·개선안 제공

Jira: S15P21A308-283 (Sprint 3)

작성일: 2026-09-14

근거 Requirement:
- FR-OPT-001 (허용된 Searchable Variable로 후보 생성, 고정 변수 불변)
- FR-OPT-002 (제한 전수조사, 생성·평가 후보 수 기록)
- FR-OPT-003 (탐색 상한 초과 시 축소·샘플링)
- FR-OPT-004 (모든 후보는 Simulation Engine으로 계산, AI가 결과 숫자를 쓰지 않는다)
- FR-OPT-007 (운영 유형의 목표로 유효 후보 순위 결정) — **선정·영속화 단계만. 순위 계산은 BE-033 완료**
- FR-OPT-008 (지키기형·최고 매출형 추천 배치 비교, 동일 배치는 중복 안내)
- FR-OPT-010 (유효 후보 0건이면 불가능 상태 반환, 목표 미달만으로 반환 금지)
- FR-AI-007 (두 관점 Rescue Plan 최대 2개, 동일 배치면 하나만 남기고 안내)
- FR-AI-009 (하나의 Plan을 절대적 최적안으로 강요하지 않는다)
- FR-RES-003 (최대 2개 Rescue Plan 동시 비교)
- FR-SIM-023 (개선 제안은 Engine으로 계산한 후보에서 생성, 재계산 결과 ID 존재)
- NFR-002 (골든 데이터 결과가 수작업 정답과 일치 — 결정론)
- NFR-007 (타 사업장 데이터 접근 차단)
- BR-007 (월별 보유 목표가 없으면 `null`, 0원으로 가정하지 않는다)
- BR-013 (AI의 모든 금액·날짜는 Engine 또는 승인 입력으로 추적 가능)
- BR-014 (유효 대안이 없으면 임의 Rescue Plan을 만들지 않는다)
- BR-016 (Preview 결과는 저장·비교·알림 판정에 쓰지 않는다)
- BR-040 (운영 유형 2종과 각각의 평가 기준)
- BR-041 (잠기거나 직접 선택한 카드는 이동하지 않는다)

관련 API:
- OPT-02 (탐색 결과 조회) — `plans[]`·`conflicts`
- SIM-02 (시뮬레이션 결과 조회) — `improvementSuggestions[]`
- SIM-I01 (내부 결과 조회) — SIM-02의 몸통
- CARD-06 (200 즉답) — OPT-02와 같은 필드 집합을 공유한다

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-14-be033-auto-placement-candidate-search.md (후보 생성·사전식 순위·영속화 골격)
- docs/specs/2026-09-14-be034-hard-constraint-validator.md (Cash Gap 판정·`conflicts`·`resultState`)
- docs/specs/2026-09-14-ai003-track-b-search-reduction.md (Track B 축소)
- docs/specs/2026-09-10-simulation-result-persistence.md (결과 영속화 기존 경로)
- docs/specs/2026-09-10-simulation-golden-regression.md (골든 회귀)

요구사항과 차이:
- **D1 — 후보별 SimulationResult 영속화의 생산자가 없다.** OQ-043은 "후보는 `optimization_candidate.simulation_result_id`로 이미 영속화된다"고 전제했으나, 현재 OPTIMIZATION Job 경로는 후보별 `simulation_run`/`simulation_result`를 **한 건도 저장하지 않는다**. `plans[].simulationResultId`·`plans[].metrics`·`improvementSuggestions[].candidateResultId`·`minimumBalance`·`minimumBalanceDelta`의 생산자가 비어 있다. **미해결 — 사용자 결정 필요** (신규 OQ 제기 대상, §결정 필요 D1)
- **D2 — `is_duplicate` 판정 규칙이 어느 문서에도 없다.** OQ-043이 다양성·유사도 계산을 범위에서 뺀 뒤 판정 규칙 자체가 공백으로 남았다. SIM-02가 `is_duplicate=false`로 필터하므로 값을 채우지 않으면 개선안이 같은 결과로 채워진다. **미해결 — 사용자 결정 필요** (신규 OQ 제기 대상, §결정 필요 D2)
- OQ-036(매출 축 부재)은 `OPEN`이다. OQ-043 결정에 따라 **해소를 기다리지 않고 착수**하며 `MAX_REVENUE` 순위 자리를 비워둔다(0원·추정 금지).
- OQ-040(`minimumReserve` 입력 경로 부재)은 `OPEN`이다. 목표 미달 감점은 0원 기준으로 동작한다 — BE-034와 같은 방침.
- OQ-039(`simulation_run.scenario_version_id` NULL)는 문서상 `OPEN`이나, 코드에서는 `SimulationRun`에 매핑이 추가돼(`8597d34`) 값이 채워진다. SIM-02 ↔ `optimization_run` 연결은 이 값을 쓴다.

API 변경 여부:
- **없음.** `opt.md` OPT-02와 `sim.md` SIM-02가 이미 정의한 필드를 채우는 작업이다. 새 필드·새 엔드포인트를 만들지 않는다. (D1이 3안으로 결정되면 계약 필드가 계속 비므로 그때 문서 주석 갱신이 필요하다 — §결정 필요 참조)

Event Contract 변경 여부:
- **없음.**

---

## 전제와 확정 사항

이 Spec은 2026-09-14 사용자 결정(`docs/open-questions.md` OQ-043 §결정 및 §함께 확정된 사항) 위에 선다.

| # | 확정 | 이 Spec에서의 의미 |
|---|---|---|
| 1 | 추천안은 **정확히 2개** — `KEEP_RESERVE` 1등, `MAX_REVENUE` 1등 | 관점 enum이 운영 유형 enum과 같다. 구형 `STABILITY`/`SCHEDULE`/`GROWTH`는 쓰지 않는다 |
| 2 | 두 유형의 1등이 **같은 배치면 하나로 합치고 중복 안내** | `duplicateAcrossProfiles=true` (FR-OPT-008) |
| 3 | **순위 계산은 BE-033이 완료** (`LexicographicRanking`, 사전식) | 이 업무는 재구현하지 않는다 |
| 4 | `optimization_candidate.score`는 **항상 `NULL`** | 후보당 점수 스칼라가 존재하지 않는다. 컬럼 삭제도 하지 않는다 |
| 5 | 허용오차 `e` **기본 5%**, 후보 유지 개수 `K` **20** | BE-033이 미정으로 남긴 값 |
| 6 | **매출 축 도착을 기다리지 않고 착수** | `MAX_REVENUE`는 도착 전까지 후보 0건. 0원·추정 금지(BR-007) |
| 7 | `improvementSuggestions`는 **상위 10개**, 서버는 순환 상태를 갖지 않는다 | 하나씩 보여주기는 FE-014 |
| 8 | **Rescue Plan 구성 소관은 BE-035** (BE-036 폐기, OQ-044) | `FR-AI-007`·`FR-RES-003`의 중복 배정이 이쪽으로 정리됐다 |

---

## 착수 시점의 코드 사실

구현 전에 확인한 현재 상태다. 이 Spec의 설계는 이 사실 위에 선다.

| 대상 | 현재 |
|---|---|
| `AutoPlacementSearch.run` | `policy.profileType()`에 따라 **한쪽 관점 후보만** 수집한다(`keepReserve` 분기). 반대편 리스트는 항상 빈 값이다 |
| `LexicographicRanking` | `rankKeepReserve`·`rankMaxRevenue` 둘 다 구현돼 있다 — 호출만 하면 된다 |
| `JdbcOptimizationRunRepository.save` | `rank_no`와 `selected=(rank_no==1)`만 쓴다. `perspective`·`selection_reason`·`score`는 미기입, `is_duplicate`는 **항상 `false` 하드코딩**, `simulation_result_id`는 미기입 |
| `OptimizationResultController` | `searchEvidence`·`candidates`·`conflicts`만 내린다. `plans[]`를 만들지 않는다 |
| `SimulationResultQuery` | `improvementSuggestions`를 **항상 빈 배열**로 내린다 |
| `simulation.simulation_run` | `run_type`에 `CANDIDATE` 값이, 컬럼에 `candidate_no`·`rank_no`·`is_representative`·`tradeoff_type`이 **이미 있다** — 후보 결과 저장에 Migration이 필요 없다 |
| `simulation.optimization_candidate` | `perspective`·`is_duplicate`·`selection_reason`·`rank_no`·`selected`·`simulation_result_id` 컬럼이 **이미 있다** — Migration 불필요 |

---

## 목표

BE-033이 순위를 매기고 BE-034가 걸러낸 후보 위에서 **어느 안을 추천으로 내놓을지 정하고, 그 근거를 저장해 재현 가능하게 만든다.**

이 업무가 만드는 것은 **선정과 그 근거 문장**이다. 후보 생성·순위·하드 제약 판정은 만들지 않는다. 선정 근거 문장은 **Backend가 결정론적으로 만든다** — AI가 채우면 Engine 결과의 추적성이 깨진다(CLAUDE.md §7, BR-013).

---

## 구현 범위

### 1. 한 번의 탐색에서 두 관점 순위를 모두 수집

`AutoPlacementSearch.run`의 평가 루프에서 후보 하나를 평가한 뒤, `goalEvaluable`이면 `KeepReserveCandidate`에, `revenueResolved`면 `MaxRevenueCandidate`에 **각각 담는다**(현재는 정책에 따라 한쪽만 담는다). 루프 종료 후 `rankKeepReserve`·`rankMaxRevenue`를 각각 호출한다.

- **Engine 호출 횟수는 늘지 않는다.** 후보 하나당 `CandidateEvaluator.evaluate` 1회는 그대로이고, 이미 반환되는 값을 두 리스트에 나눠 담을 뿐이다.
- 순위 함수는 기존 것을 그대로 부른다 — 순위 규칙을 새로 만들지 않는다(확정 3).
- `resultState` 판정은 **운영 정책의 관점** 기준을 유지한다. 사용자가 고르지 않은 관점의 후보가 0건인 것은 `INFEASIBLE` 사유가 아니다.

### 2. 추천안 선정 (관점별 1등)

각 관점 순위의 `rank_no=1` 후보를 추천안으로 선정한다.

| 상황 | 결과 |
|---|---|
| 두 관점 1등이 **서로 다른 배치** | 추천안 2개. 각각 `selected=true`, `is_duplicate=false` |
| 두 관점 1등이 **같은 배치** | `KEEP_RESERVE` 행만 `selected=true`. `MAX_REVENUE` 행은 `selected=false`·`is_duplicate=true`로 같은 `modified_conditions`를 갖는다 |
| 한 관점의 후보가 **0건** (프로덕션의 `MAX_REVENUE`, OQ-036) | 추천안 1개. 없는 쪽을 0원·추정으로 채우지 않는다(BR-007) |
| 두 관점 모두 0건 | 추천안 0개. `resultState=INFEASIBLE`이며 **실패가 아니다**(FR-OPT-010, BR-014) |

"같은 배치"의 판정은 `List<PlacementAssignment>`를 `(cardId, month)` 오름차순으로 정규화한 뒤의 **완전 일치**다. 임계값을 쓰지 않는다.

### 3. 유사 후보 표시 (`is_duplicate`)

같은 관점 순위 안에서, **순위 기준 튜플이 상위 후보와 완전히 같은** 후보를 `is_duplicate=true`로 표시한다.

- `KEEP_RESERVE` 튜플: `(shortfallTotal, shortfallMonthCount, minimumCashBuffer)`
- `MAX_REVENUE` 튜플: `(plannedRevenueTotal, operatingResult, minimumCashBuffer)`

같은 값이 여럿이면 **순위가 가장 높은 하나만** `false`로 남기고 나머지를 `true`로 만든다. 사용자 눈에 똑같은 결과를 개선안 10칸에 반복해 넣지 않기 위한 것이다. 임계값·유사도 점수를 도입하지 않는다 — OQ-043이 그 설계를 범위에서 뺐다.

> 이 규칙은 **§결정 필요 D2**의 추천안이다. 확정 전에는 구현하지 않는다.

### 4. 선정 근거 문장 (`selection_reason`)

Backend가 저장된 숫자만으로 결정론적으로 만든다. 템플릿은 고정이고 금액·월은 Engine 값을 그대로 넣는다.

| 경우 | 문장 |
|---|---|
| `KEEP_RESERVE` 1등(추천안) | `현금 부족 없이 월말 목표 미달이 가장 작음 (미달 {n}개월, 합계 {amount}원)` |
| `MAX_REVENUE` 1등(추천안) | `현금 부족 없이 12개월 계획 매출이 가장 큼 ({amount}원)` |
| `KEEP_RESERVE` 2~10위(개선안, `is_duplicate=false`) | `{rank}순위 대안 — 미달 {n}개월, 합계 {amount}원` |
| `MAX_REVENUE` 2~10위(개선안, `is_duplicate=false`) | `{rank}순위 대안 — 계획 매출 {amount}원` |
| 동일 배치로 합쳐져 제외된 행 | `두 운영 유형의 1등이 같은 배치` |
| `is_duplicate=true`(2~10위 중 중복) | `상위 후보와 지표가 같아 중복` |

(2026-09-15 리뷰 L-1 — 순위 2위 이하 개선안 행에 `{rank}순위 대안 —` 접두어가 붙는다는 사실이 최초 표에 빠져 있었다. 구현은 이미 이렇게 동작하고 있었고, 결정론(NFR-002)은 지켜지므로 표만 갱신한다.)

`VARCHAR(500)` 안에 들어간다. AI가 이 필드를 채우지 않는다.

### 5. 영속화

`JdbcOptimizationRunRepository.save`를 확장한다. **Migration은 없다** — 컬럼이 전부 있다.

- 관점별 상위 `K=20`을 저장한다. `rank_no`는 **관점 안에서의 순위**이며(OPT-02 `plans[].rank` 정의와 같다), `candidate_no`는 저장 순서 일련번호다(`(optimization_run_id, candidate_no)` UNIQUE를 지킨다).
- `perspective`에 `KEEP_RESERVE` | `MAX_REVENUE`를 쓴다. `is_duplicate` 하드코딩을 걷어낸다.
- `score`는 `NULL` 그대로 둔다(확정 4).
- 저장은 기존과 같이 **완료 시점 한 번**, Job의 SAVING 트랜잭션 안에서 일어난다.

### 6. OPT-02 `plans[]` 조립

`OptimizationResultController`가 `selected=true` 행에서 `plans[]`를 만든다.

| 필드 | 출처 |
|---|---|
| `planId` | `optimization_candidate.public_id` |
| `perspective` | `optimization_candidate.perspective` |
| `duplicateAcrossProfiles` | **다른 관점의 `rank_no==1`(관점 내 1등) 행**과 `modified_conditions`가 같으면 `true`. `selected`로 비교하지 않는다 — 두 관점이 실제로 같은 배치면 병합되어 한쪽 1등의 `selected`가 `false`로 낮아지므로(§구현범위 2), `selected`를 기준으로 삼으면 바로 그 병합 케이스를 못 찾는다(거짓 음성). 반대로 K=20 저장 상한 안에서 같은 배치가 다른 순위로 두 관점에 각각 나타나는 것은 정상이므로 "다른 관점의 아무 행"과 비교해도 안 된다(거짓 양성). `rank_no==1`만이 병합 여부와 무관하게 항상 "그 관점의 1등"을 가리킨다(2026-09-15 리뷰 H-1 → H-1′ 수정) |
| `selectionReason` | `optimization_candidate.selection_reason` |
| `rank` | `rank_no` (추천안은 항상 1) |
| `title` | 관점 표시명 — 지키기형 우선 / 최고 매출형 우선 |
| `changes` | `modified_conditions`와 카드의 원래 실행 월 차이. `field="executionMonths"`, `from`/`to`는 `YYYY-MM` 배열 |
| `kept` | 잠금·`USER_SELECTED` 카드 목록 (BR-041) |
| `tradeOff`·`actions` | **채우지 않는다** — 계약상 선택 필드(`X`)이며 생산자가 없다 |
| `simulationResultId`·`metrics` | **D1 결정에 종속** |

`resultState=INFEASIBLE`이면 `plans`는 빈 배열이고 `conflicts`는 BE-034가 저장한 값을 그대로 내린다. `notice`는 기존 문구를 유지한다(FR-AI-009).

### 7. SIM-02 `improvementSuggestions` 조립

`SimulationResultQuery`의 빈 배열 하드코딩을 걷어낸다.

- **연결 경로**: `simulation_result` → `simulation_run.scenario_version_id`·`twin_version_id` → 같은 값을 가진 `optimization_run` 중 `status='SUCCEEDED'`이고 `completed_at`이 가장 최근인 1건. 없으면 **빈 배열을 유지한다**(추정하지 않는다).
- **선별**: 그 Run의 후보 중 **운영 정책과 같은 관점**에서 `is_duplicate=false`인 상위 10개를 `rank_no` 오름차순으로 싣는다. 계약에 관점 지정이 없으므로 사용자가 고른 유형을 결과 화면의 기준으로 삼는다.
- **조회 시점에 Engine을 다시 돌리지 않는다** — 저장된 후보를 꺼낼 뿐이다(FR-SIM-023, OQ-043).
- 서버는 "몇 번째를 보여줬는지"를 갖지 않는다(확정 7).
- `change`는 `changes[].label`과 같은 규칙으로 만든 사용자 문구, `evidence`는 `selection_reason`에서 온다. `candidateResultId`·`minimumBalance`·`minimumBalanceDelta`는 **D1 결정에 종속**.

---

## 결정 필요 (구현 착수 전)

### D1 — 후보별 SimulationResult를 저장할 것인가

**문제.** OQ-043은 후보가 `optimization_candidate.simulation_result_id`로 이미 영속화된다고 전제했지만, 실제 코드는 OPTIMIZATION Job에서 후보별 `simulation_run`/`simulation_result`를 한 건도 만들지 않는다. 그 결과 `plans[].simulationResultId`(필수), `plans[].metrics.*`(대부분 필수), `improvementSuggestions[].candidateResultId`·`minimumBalance`·`minimumBalanceDelta`(전부 필수)의 생산자가 없다.

| 안 | 내용 | 영향 |
|---|---|---|
| **1 (추천)** | 추천안(최대 2개) + 개선안(최대 10개) = **Run당 최대 12개** 후보에 대해 `simulation_run(run_type=CANDIDATE, result_type=FINAL)` + `simulation_result`를 저장하고 `optimization_candidate.simulation_result_id`로 잇는다 | **Migration 불필요** — `candidate_no`·`rank_no`·`is_representative` 컬럼과 `CANDIDATE` 값이 이미 스키마에 있다. 계약 필드가 전부 채워진다. Job SAVING 트랜잭션에 최대 12 run + 12 result + 월별 약 144행이 추가된다 |
| 2 | 추천안 2개만 저장 | `plans[]`는 완성되지만 `improvementSuggestions`는 `candidateResultId`를 못 채워 계속 빈 배열이다 — BE-035 완료 기준의 절반이 빠진다 |
| 3 | 이번 Spec에서 전부 제외 | `plans[]`도 `metrics` 없이 나간다. 계약의 필수 필드가 계속 비어 `opt.md`·`sim.md`·`internal/simulation.md`에 "생산자 없음" 주석을 다시 달아야 한다 |

**추천: 1안.** 스키마가 이미 후보 Run을 전제로 설계돼 있어 Migration이 없고, `FR-SIM-023`의 인수 조건("재계산 결과 ID가 존재한다")을 충족하는 유일한 안이다. 비용은 Job 1회당 12개 결과 저장이며, 저장은 완료 시점 한 번뿐이라 진행 중 갱신 부하가 없다.

**1안 채택 시 함께 정할 것**: 후보 Run의 `result_type`은 `FINAL`이다 — `PREVIEW`는 비교에 쓸 수 없다(BR-016). `is_representative`는 추천안만 `true`다.

### D2 — `is_duplicate` 판정 규칙

**문제.** 규칙이 어느 문서에도 없다. SIM-02가 이 값으로 필터하므로 공백으로 두면 개선안 10칸이 같은 결과로 채워질 수 있다.

| 안 | 내용 | 영향 |
|---|---|---|
| **1 (추천)** | 같은 관점 안에서 **순위 기준 튜플이 상위 후보와 완전히 같으면** 중복 (§구현 범위 3) | 임계값·설정값이 없어 결정론이 보장된다. 사용자가 구분할 수 없는 결과만 접힌다 |
| 2 | `modified_conditions` 동일 시 중복 | 전수 열거라 같은 배정이 두 번 나오지 않는다 — 같은 관점 안에서는 **절대 걸리지 않는 규칙**이다 |
| 3 | 유사도 임계값 도입 | OQ-043이 "설계할 필요가 없어졌다"고 명시적으로 뺀 설계를 되살린다. 임계값이 새 튜닝 대상이 된다 |

**추천: 1안.**

---

## 제외 범위

- **순위 계산 로직** — BE-033(`LexicographicRanking`) 완료. 재구현하지 않는다.
- **하드 제약 판정·후보 제거·`conflicts` 생성** — BE-034.
- **제한 재탐색(`FR-OPT-009`)·확장형 검색 모듈(`FR-OPT-012`)** — BE-036 폐기와 함께 MVP 제외(OQ-044).
- **`minimumRelaxations`** — 생산자 없음. 항상 빈 배열(OQ-044).
- **`FR-OPT-011`(신규 대출 허용)** — MVP 제외. 입력 경로가 없다.
- **매출 축(`baselineRevenue`·`baselineOperatingExpense`) 공급** — Financial 소유, OQ-036. 이 업무는 도착을 기다리지 않고 자리만 비워둔다.
- **`minimumReserve` 입력 경로 신설** — OQ-040 `OPEN`, BE-034와 같은 방침.
- **개선안 화면 전환("하나씩 + 다음 보기")** — FE-014(박재명).
- **AI 설명 문장 생성** — AI-003·AI-06. 이 업무의 `selectionReason`은 Backend 산출물이다.
- **`plans[].tradeOff`·`actions`** — 선택 필드이며 생산자가 없다. 지어내지 않는다.
- **비교·기여도(`comparisonMetrics`·`causeContributions`)** — BE-025.
- **Gateway 공개 프록시 신설** — 기존 관례대로 내부 API까지만 만든다.

---

## 핵심 설계

**결정론 (NFR-002).** 같은 `(scenarioVersion, twinVersion, engineVersion, operatingPolicy, tolerance)`에서 추천안·`rank_no`·`is_duplicate`가 동일하게 재현돼야 한다. 그래서 판정은 전부 **완전 일치 비교**이며 임계값·난수·시각 의존이 없다. 순위 동률의 안정 정렬 기준은 BE-033의 `LexicographicRanking`이 이미 정한 것을 그대로 따른다.

**트랜잭션.** 추천 선정·후보 저장은 기존 SAVING 단계의 **같은 트랜잭션** 안에서 끝낸다. Job 완료 확정(`completeSuccess`)이 0행이면 함께 롤백된다 — 취소·lease 상실 시 후보 결과가 남는 것을 막는다. 새 트랜잭션 경계를 만들지 않는다.

**멱등성.** 저장은 Job 완료 시점 1회뿐이고 재시도는 Job 단위로 전체가 롤백된 뒤 다시 실행된다. 부분 저장 상태가 남지 않는다.

**Ownership (NFR-007).** OPT-02는 `optimization_run → simulation_job.business_id`로 재검증하는 기존 경로를 유지한다. SIM-02가 `optimization_run`으로 넘어갈 때도 **이미 Ownership을 확인한 `simulation_result`에서 출발**하며 `scenario_version_id`가 일치하는 Run만 본다 — 사업장 경계를 새로 뚫지 않는다.

**AI Boundary (CLAUDE.md §7, BR-013).** `selectionReason`·`evidence`·`change`는 저장된 Engine 값으로 Backend가 조립한다. AI는 이 필드를 만들지도 수정하지도 않는다.

**0원 금지 (BR-007).** 매출 축이 없으면 `MAX_REVENUE` 후보는 생기지 않고 추천안도 1개다. 빈 자리를 0원이나 추정치로 채우지 않는다.

---

## API 영향

- **OPT-02** — 기존 계약의 `plans[]`를 처음으로 채운다. 필드 추가·삭제 없음.
- **SIM-02 / SIM-I01** — `improvementSuggestions`를 처음으로 채운다. 필드 추가·삭제 없음. `internal/simulation.md`의 "항상 빈 배열 — BE-035 소유" 주석은 구현 완료 후 갱신 대상이다(Living Document, 사용자 승인 후).
- **CARD-06 200 응답** — OPT-02와 같은 필드 집합을 공유하므로 같은 조립 코드를 쓴다.
- 신규 엔드포인트 없음.

## DB 영향

- **Migration 없음.** `optimization_candidate`의 `perspective`·`is_duplicate`·`selection_reason`·`rank_no`·`selected`·`simulation_result_id`, `simulation_run`의 `candidate_no`·`rank_no`·`is_representative`가 모두 이미 존재한다.
- 지금까지 비어 있던 컬럼에 값이 들어간다. `score`는 계속 `NULL`이다.
- D1을 1안으로 결정하면 Run당 최대 12개 `simulation_run`+`simulation_result` 행이 늘어난다. `simulation_result_run_uq`(1 Run 1 Result)를 지킨다.
- 기존 인덱스로 충분하다 — 조회는 `optimization_run_id`·`rank_no` 기준이며 `fk_lookup_23`이 있다.

## Event 영향

- 없음. Topic·Payload·Consumer 어느 것도 바뀌지 않는다.

---

## 예외 상황

| 상황 | 처리 |
|---|---|
| 두 관점 모두 유효 후보 0건 | `resultState=INFEASIBLE`, `plans=[]`, `conflicts`는 BE-034 값. **Job은 `SUCCEEDED`** (FR-OPT-010) |
| `MAX_REVENUE` 후보만 0건 (프로덕션 기본) | 추천안 1개. `resultState`는 운영 정책 관점으로 판정하므로 `INFEASIBLE`이 되지 않는다 |
| 두 관점 1등이 같은 배치 | plan 1개 + `duplicateAcrossProfiles=true` |
| 예산 소진으로 탐색 중단 | `BEST_SO_FAR`. 본 만큼에서 추천안을 뽑되 `searchComplete=false`를 그대로 내린다 — "최적"이라 부르지 않는다(FR-AI-009) |
| `is_duplicate=false` 후보가 10개 미만 | 있는 만큼만 싣는다. 빈 칸을 중복 후보로 메우지 않는다 |
| SIM-02 결과에 대응하는 `optimization_run`이 없다 | `improvementSuggestions`는 빈 배열. "계산된 후보 없음"과 "실패"를 혼동하지 않는다 |
| 타 사업장 `optimizationId` 조회 | `404 OPTIMIZATION_NOT_FOUND` (§13.4 — `403`을 쓰지 않는다) |
| `selection_reason`이 500자를 넘는다 | 템플릿이 고정이라 발생하지 않는다. 방어적으로 자르지 말고 템플릿을 고친다 |

---

## 테스트 기준

### 정상 흐름

1. 두 관점 1등이 다른 배치 → `plans` 2개, 각 `rank=1`, `perspective`가 서로 다르고 `duplicateAcrossProfiles=false`.
2. 두 관점 1등이 같은 배치 → `plans` 1개, `duplicateAcrossProfiles=true`, `selected=true` 행 1건.
3. `selection_reason`이 관점별 템플릿과 Engine 금액으로 채워진다.
4. `optimization_candidate`에 `perspective`·`rank_no`·`selected`·`is_duplicate`가 기록되고 `score`는 `NULL`이다.
5. `improvementSuggestions`가 `is_duplicate=false` 상위 10개를 `rank` 오름차순으로 내려준다.
6. 같은 결과를 두 번 조회해도 같은 순서다 — 서버가 순환 상태를 갖지 않는다.

### 실패 흐름

7. 유효 후보 0건 → `resultState=INFEASIBLE`, `plans=[]`, Job은 `SUCCEEDED`, `conflicts` 유지.
8. `MAX_REVENUE` 후보 0건(매출 축 없음) → 추천안 1개이며 **0원 항목이 생기지 않는다**(BR-007).
9. 예산 소진 → `BEST_SO_FAR`이고 추천안이 "최적"으로 표기되지 않는다.
10. 대응 `optimization_run`이 없는 SIM-02 결과 → `improvementSuggestions=[]`.
11. 타 사업장 조회 → `404`, 후보 내용이 응답에 새지 않는다.

### Edge Case

12. `is_duplicate` — 순위 기준 튜플이 같은 후보가 3개면 최상위 1개만 `false`.
13. 저장 상한 `K=20`을 넘는 후보는 잘린다. 잘린 뒤에도 추천안 2개와 개선안 10개를 만들 수 있다.
14. 관점별 `rank_no`가 각각 1부터 시작한다 — 두 관점의 `rank_no=1`이 공존해도 `(optimization_run_id, candidate_no)` UNIQUE가 깨지지 않는다.
15. 취소·lease 상실이 저장보다 먼저 확정되면 후보·추천안이 **한 건도 남지 않는다**(트랜잭션 롤백).
16. 결정론 — 같은 입력으로 두 번 실행해 `rank_no`·`selected`·`is_duplicate`·`selection_reason`이 전부 같다(NFR-002).
17. 골든 회귀(`2026-09-10-simulation-golden-regression.md`)에 추천안 선정 케이스를 추가해도 기존 기대값이 바뀌지 않는다.

### 실행 명령

```
./gradlew :simulation-service:test
```

Testcontainers PostgreSQL로 `optimization_candidate` 저장·조회를, 순수 단위 테스트로 관점 선정·중복 판정·근거 문장을 검증한다.
