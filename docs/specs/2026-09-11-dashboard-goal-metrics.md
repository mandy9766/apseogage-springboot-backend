# 진단·Dashboard·운영 목표 파생 지표 계산

작성일: 2026-09-11

Jira: S15P21A308-262 (Sprint 2)

근거 Requirement:
- FR-TWIN-014 — Dashboard의 KPI·차트·예상 유입/유출·최저 월은 동일한 기준월·SimulationResult 버전을 사용
- FR-TWIN-018 — 진단 요약은 이번 달 실제 유입·유출·순현금흐름과 오늘의 현금성 계좌 잔액을 구분해 표시 (**계산 소유는 Financial/BE-018.** 이 Spec은 표시 기준의 일관성만 진다 — §제외 범위)
- FR-TWIN-019 — `지금 사용 가능한 현금` (**계산 소유는 Financial/BE-018** — §제외 범위)
- FR-TWIN-020 — 향후 30일 예상 잔액과 주요 예정 유입·유출. 최소 유지 잔액 선과 최초 위반일
- FR-SCN-027 — KEEP_RESERVE / MAX_REVENUE. 지키기형은 기본 예상 월매출 × 확인한 비율을 월말 현금 보유 목표로 사용. 목표 미달과 자금 부족을 분리
- FR-SCN-028 — 운영 유형은 매출·비용 예측이나 나비효과 가정을 바꾸지 않고 배치 평가 기준에만 사용
- FR-SIM-001 / FR-SIM-002 — 입력 Snapshot 저장 · 동일 엔진 버전·동일 입력은 동일 결과
- FR-SIM-003 — 30일 일별과 기준월 포함 12개월 월별을 같은 입력으로 계산하되 별도 조회·표시
- FR-SIM-004 — 날짜별 시작 잔액·수입·지출·종료 잔액
- FR-SIM-005 / FR-SIM-006 — Cash Gap 최초 시점과 최소 유지 잔액 위반 최초 시점을 별도로
- FR-SIM-007 / FR-SIM-008 — 최저 예상 잔액과 시점 · 최대 부족액
- FR-SIM-009 — 월별 보유 목표 대비 안전마진 `min(월말 잔액 - 해당 월 목표)`. 목표가 없으면 `null`
- FR-SIM-010 — Cash Gap 회복 시점과 최소 유지 잔액 회복 시점을 **각각**
- FR-SIM-014 — AI가 생성한 숫자를 금융 입력으로 사용하지 않음
- FR-SIM-015 / FR-SIM-018 — 엔진 버전 저장 · Result의 기준 시점·기간·품질·가정 추적
- FR-SIM-016 / FR-SIM-017 — Preview 구분과 미리보기의 결정론
- FR-SIM-020 — 대출 효과는 현금 유입·부채 증가·상환 유출을 함께 계산
- FR-SIM-021 — 편집기 상단 12개월 예상 월말 잔액 막대·월별 보유 목표선·최저 잔액·목표 미달
- FR-RES-018 — 연간 누적 순현금흐름·월평균 순현금흐름·최저 잔액과 시점·순현금흐름 음수 월 수·Cash Gap·최소 유지 잔액 위반
- NFR-001 — 동일 엔진 버전·동일 입력은 동일 결과
- NFR-002 — 골든 데이터의 결과는 수작업 정답과 일치
- NFR-035 — 현재 잔액·지금 사용 가능한 현금·순현금흐름·최저 월말잔액을 서로 다른 개념으로 표시
- BR-005 / BR-006 — Cash Gap과 최소 유지 잔액 위반은 별도 상태
- BR-007 — 월별 보유 목표 안전마진은 `min(월말 잔액 - 해당 월 목표)`. 목표가 없으면 판정 불가이며 `null`
- BR-008 — 30일 일별과 12개월 월별은 겹치는 별도 구간
- BR-028 — Dashboard KPI·차트·유입/유출·결과 비교는 동일 SimulationResult와 기준월 사용
- BR-032 — 대출은 현금 유입·부채 증가·상환 유출을 함께 반영
- BR-036 — `향후 3개월 누적 순현금`은 기준월 **다음 달부터** 3개월의 순현금흐름 합계
- BR-039 — `지금 사용 가능한 현금`은 현금성 계좌 잔액에서 남은 고정비와 세금 준비금을 차감한 값 (**Financial 소유**)
- BR-040 — 운영 유형은 KEEP_RESERVE와 MAX_REVENUE. 기본 예측과 사용자 효과 가정은 바꾸지 않음
- BR-046 — 월말 보유 목표는 `max(사업장 최소 유지 희망 잔액, 기본 예상 해당 월 매출 × 확인한 비율)`. MAX_REVENUE의 비율 항은 0. 별도 저축 출금·누적 목표로 계산하지 않음

관련 API:
- SIM-02 (시뮬레이션 결과 리포트 조회) — `summary`, `monthlyRisk.minimumGoalMargin`, `operatingPolicy`, `goalEvaluation`
- SIM-03 (일별 상세 조회) — `dailyRisk` 값 재사용만. 계약 변경 없음
- DASH-01 (대시보드 조회) — `forecastSummary`, `operatingPolicy`, `goalEvaluation`
- TWIN-05 (기준 미래 조회) — `monthlyRisk.minimumGoalMargin`이 기본 예상에서 `null`
- CARD-08 (편집기 미리보기) — 같은 목표선·목표 미달 지표를 PREVIEW로 노출. 배선은 BE-044
- FIN-I01 (확정 Twin Snapshot 조회) — 입력. **`monthlyBaseline`이 아직 없다** (OQ-031)

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-10-daily-cashflow-engine.md` (BE-021 — `DailyLedger`·`DailyRisk` 생산)
- `docs/specs/2026-09-10-monthly-projection-engine.md` (BE-022 — `MonthlyProjection`·`MonthlyRisk`·`CurrentMonthBasis` 생산)
- `docs/specs/2026-09-10-simulation-result-persistence.md` (BE-023 — 두 해상도 영속 저장. 워킹트리 진행 중)
- `docs/specs/2026-09-09-simulation-storage-mapping.md` (v6 저장 매핑 · V2 Migration — `operating_policy`·`profile_evaluation` 자리를 만든 Spec)
- `docs/specs/2026-09-10-simulation-golden-regression.md` (QA-003 — Phase C가 이 작업을 기다린다)

요구사항과 차이:
- `OQ-031` `OPEN` — 12개월 월별 전망 숫자를 Financial이 만드는가 Simulation이 만드는가. **이 Spec의 핵심 입력인 `baselineRevenue`(BR-046 목표선의 분모)가 여기에 걸려 있다.** `docs/api-spec/internal/financial.md` §2가 `monthlyBaseline`을 "필요한데 현재 응답에 없다"고 명시한다. 결정 전 방침은 BE-022와 같다 — 필수 입력으로 요구하고 없으면 추정하지 않는다 (§핵심 설계 3).
- `OQ-036` **신설 제안** `OPEN` — 엔진이 `revenue`·`operatingExpense`를 생산하지 않아 `goalEvaluation.totalRevenue`·`totalOperatingResult`·`monthly[].baselineRevenue`의 생산자가 없다. `MAX_REVENUE`는 평가 기준(12개월 계획 매출 합계) 자체를 만들 수 없다. `cashIn`으로 대체하지 않는다 — `sim.md` §4가 "`revenue`/`operatingExpense`를 현금 유입/유출로 대신 쓰지 않음"으로 금지했다.
- `OQ-035` `OPEN` — DASH-01 `forecastSummary` 필드명. 잠정으로 SIM-02·`MonthlyRisk` 이름에 맞췄고 소유자 확인 대기. 이 Spec은 SIM-02 이름을 정본으로 쓴다.
- `OQ-021` `OPEN` — 고정 Seed 기준월과 실행 시점 `asOf`. 골든 Fixture의 기준월 실제 누적이 0이라 기준월 칸 결합 경로를 검증할 수 없다. §테스트 기준에 제외 사유로 남긴다.
- **요구사항 정의서 정정 필요** — `#work-be-024`의 상세 동작 첫 불릿이 `availableCash` 산식을 BE-024 몫으로 적고 있다. `FR-TWIN-018`·`FR-TWIN-019`·`BR-039`는 BE-018(Financial)에도 배정돼 있고 `remainingFixedCosts`·`taxReserve`는 `financial` 스키마 데이터라 Simulation이 계산할 수 없다 (CLAUDE.md §6). 사용자 승인 후 고친다 (§API 영향).

API 변경 여부:
- 없음 — SIM-02·DASH-01·TWIN-05의 필드는 2026-09-11 정정분을 그대로 쓴다. 이 작업은 그 계약을 **채우는 계산 계층**이다.

Event Contract 변경 여부:
- 없음

---

## 목표

BE-021·BE-022가 만든 두 해상도 결과 위에서 **파생 지표**를 계산해 `simulation_result`의 이미 존재하는
컬럼을 채운다. SIM-02·DASH-01·CARD-08이 같은 `resultId`에서 **재계산 없이** 같은 KPI·목표 평가를
읽게 만든다.

지금은 세 가지가 비어 있다.

1. `SimulationResult` Entity가 `three_month_net_cash_flow`·`annual_net_cash_flow`·
   `average_monthly_net_cash_flow`·`negative_net_cash_flow_month_count`·`profile_evaluation`·
   `reserve_source`를 **매핑하지 않는다.** 컬럼은 `V1__init_simulation.sql`에 이미 있다.
2. `SimulationEngine.runMonthly`가 `monthlyGoals`를 인자로 받는데 **주는 사람이 없다.**
   프로덕션 경로가 항상 `null`을 넘겨 `minimumGoalMargin`이 언제나 `null`이다.
3. `OperatingPolicy`·`GoalEvaluation`을 다루는 프로덕션 코드가 **0건**이다.
   저장 자리(`scenario_version.operating_policy`, `simulation_result.profile_evaluation`)만 V2에 있다.

## 구현 범위

1. **`TwelveMonthSummary`** (`engine/domain`, 순수) — `MonthlyProjection`을 입력으로
   `annualNetCashFlow`·`averageMonthlyNetCashFlow`·`negativeNetCashFlowMonthCount`·`endingBalance`·
   `nextThreeMonthsNetCashFlow`·`lowestNetCashFlowMonth`를 만든다.
2. **`OperatingPolicy`** (`engine/domain`, 순수 값 객체) — `profileType`·`reserveRatio`·`basis`·
   `targetMetric`·`policyVersion`. `KEEP_RESERVE`면 `reserveRatio`가 `0.10~0.70`, `MAX_REVENUE`면 `null`.
   V2의 `scenario_version_operating_policy_ck` 제약과 같은 규칙을 타입으로도 강제한다.
3. **`MonthlyGoals`** (`engine/domain`, 순수) — `OperatingPolicy` + `baselineRevenue` 12칸 +
   `storeReserveWish`로 `List<Money>` 12칸을 만든다 (BR-046). 이 값이 `runMonthly`의 `monthlyGoals`가 된다.
4. **`GoalEvaluation`** (`engine/domain`, 순수) — `MonthlyProjection` + `MonthlyGoals` + `MonthlyRisk`로
   `monthly[]`·`shortfallMonthCount`·`totalShortfall`·`minimumGoalMargin`·`status`·`riskResolution`·
   `limitations`를 만든다.
5. **Worker 배선** — `SimulationJobWorker`가 목표 12칸을 만들어 `runMonthly`에 주입하고, 계산된
   `TwelveMonthSummary`·`GoalEvaluation`을 `SimulationResult`에 실어 **BE-023이 이미 여는 트랜잭션**으로 저장한다.
6. **`SimulationResult` 컬럼 매핑 추가** — 위 6개 컬럼. `profile_evaluation`에는 `prototype-v6.md` §3의
   `goalEvaluation` 객체를 그대로 JSONB로 넣는다 (V2 COMMENT가 정한 구조).
7. **`effectiveReserveAmount`·`reserveSource` 확정** — 사용자가 직접 지정한 최소 유지 잔액이 사업장
   상속값보다 높으면 그 값이 유효 기준이고 `reserveSource`에 출처를 남긴다.

## 제외 범위

- **`availableCash`·`current.*`·`upcomingCashflows`** — `FR-TWIN-018`·`FR-TWIN-019`·`BR-039`.
  `remainingFixedCosts`·`taxReserve`는 `financial` 스키마 데이터이고 Simulation은 그 스키마에 접근하지
  않는다 (CLAUDE.md §6). **계산 소유는 BE-018(Financial)** 이다. BE-024는 이 값을 만들지 않고,
  DASH-01에서 잔액·가용 현금·순현금흐름이 섞이지 않는지만 계약·테스트로 지킨다 (NFR-035).
- **일별·월별 원장과 위험 지표의 계산 자체** — BE-021·BE-022. 이 Spec은 `DailyRisk`·`MonthlyRisk`를
  **입력으로 받고 재계산하지 않는다.**
- **SIM-02·SIM-03·DASH-01 Controller와 응답 조립·영속 저장 골격** — BE-023.
- **기본 예상과 계획 비교·카드별 기여도** — BE-025 (`FR-SIM-011`·`FR-SIM-012`. BE-024 목록에서 제외했다).
- **`riskVerdict`(안전·주의·위험 판정)** — `FR-RES-001`·`FR-RES-002`는 BE-024 목록에 없다. 현재 Worker의
  임시 판정식을 그대로 둔다.
- **OperatingPolicy 입력 API·저장·비연속 실행 월** — BE-032 (`CARD-06`). 이 Spec은 저장된 정책을 **읽는다.**
- **Hard Constraint Validator** — BE-034. `hardConstraintsSatisfied`는 `null`로 둔다.
- **`improvementSuggestions`·`causeContributions`** — BE-035·BE-025.
- **DB Migration** — 필요 없다. 대상 컬럼 6개가 모두 `V1__init_simulation.sql`에 있고 Entity가
  매핑하지 않고 있을 뿐이다. **새 Migration을 만들지 않는다.**
- **`DailyRisk.riskBasis`·`DailyLedger.engineVersion` 추가** — 계약 필수인데 코드에 없다 (§예외 상황 4).
  일별 축 소유는 BE-021·BE-023이다. 이 Spec은 **결함을 기록하고 넘긴다.**
- **AI 설명 문장 생성** — AI Service.

## 핵심 설계

### 1. `minimumGoalMargin`은 두 번 계산하지 않는다

`MonthlyRisk.minimumGoalMargin`은 이미 `SimulationEngine.computeMonthlyRisk`가
`min(월말 잔액 - 해당 월 목표)`로 계산한다. `GoalEvaluation`은 **그 값을 인용**하고 스스로 다시
구하지 않는다.

두 번 계산하면 같은 정의가 두 곳에 놓이고, 한쪽만 고쳤을 때 SIM-02 응답 **안에서**
`monthlyRisk.minimumGoalMargin`과 `goalEvaluation.minimumGoalMargin`이 갈린다. 계약은 두 값이
같다고 전제한다.

**대신 생성자에서 불변식을 검사한다** — `min(monthly[].endingBalance - monthly[].targetBalance)`가
인용값과 다르면 `IllegalArgumentException`이다. 인용이 조용히 어긋나는 것보다 Job이 실패하는 편이 낫다.

`shortfall`은 `max(0, targetBalance - endingBalance)`이고 `minimumGoalMargin`은 부호 있는 최소값이라
서로 다른 지표다. `totalShortfall = Σ shortfall`은 **대출 필요액도 최대 부족액도 아니다** — Jira
인수 기준 3항이 이것을 명시한다.

### 2. `averageMonthlyNetCashFlow`의 나눗셈

`Money`에는 `divide`가 없다 — 반올림 규칙 없는 나눗셈을 막으려고 일부러 뺐다. `TwelveMonthSummary`가
규칙을 **명시적으로 지고** 계산한다.

```
average = BigDecimal(annualNetCashFlow).divide(BigDecimal(12), 0, RoundingMode.HALF_UP)
```

`sim.md`가 "합계를 12로 나눈 뒤 원 단위 `HALF_UP`"으로 못박았다. 음수에서 `HALF_UP`은 절댓값 기준
반올림이라 `-1,000,006 / 12 = -83,334`다 — 0 방향 절사(`-83,333`)와 다르므로 테스트로 고정한다.

### 3. `baselineRevenue`가 없으면 목표를 만들지 않는다 (`OQ-031`·`OQ-036`)

BE-022의 `coverageThrough`와 같은 방식이다. **필수 입력으로 요구하고, 없으면 0원·추정으로 채우지 않는다.**

| 입력 상태 | `monthlyGoals` | `minimumGoalMargin` | `goalEvaluation` |
|---|---|---|---|
| `OperatingPolicy` 없음 (기본 예상 / BASELINE) | `null` | `null` | `null` |
| `MAX_REVENUE` | 12칸 = `storeReserveWish` (비율 항 0) | 산출됨 | `status=NOT_EVALUABLE` — 계획 매출 합계를 만들 수 없다 (`OQ-036`) |
| `KEEP_RESERVE` + `baselineRevenue` 12칸 있음 | `max(wish, revenue×ratio)` | 산출됨 | 완전 평가 |
| `KEEP_RESERVE` + `baselineRevenue` 없음 | `null` | `null` | `status=NOT_EVALUABLE` + `limitations`에 사유 |

`NOT_EVALUABLE`은 `prototype-v6.md` §3이 정의한 enum이고, 같은 절이 "NOT_EVALUABLE 상세 객체를
제공한다면 §3의 월 축·한계 규칙을 따른다"고 허용한다. **목표를 0원으로 가정하지 않는다** (BR-007).

`MAX_REVENUE`에서도 `targetBalance = storeReserveWish`를 만드는 이유: BR-046은 "MAX_REVENUE의 비율
항은 0"이라고 했지 목표가 없다고 하지 않았다. `max(wish, 0) = wish`다. 매출 합계를 못 만드는 것은
**순위 평가**(`totalRevenue`) 쪽이지 목표선 쪽이 아니다.

`storeReserveWish`를 따로 조달하지 않는다 — `STORE` API의 `minimumReserveAmount`가 그 값이고
엔진이 이미 `TwinSnapshot.minimumReserve`로 같은 값을 받고 있다.

### 4. 운영 유형은 예측을 바꾸지 않는다 (FR-SCN-028, BR-040)

`OperatingPolicy`는 `runMonthly`의 **입력 흐름(`entries`)에 어떤 영향도 주지 않는다.** 목표 12칸을
만들어 `monthlyGoals`로 넣을 뿐이다. 같은 배치에서 `KEEP_RESERVE`와 `MAX_REVENUE`를 바꿔 돌리면
`months[]`·`cashIn`·`cashOut`·`endingBalance`·`dailyRisk`가 **원 단위로 같아야** 한다.

월말 보유 목표를 매월 저축 출금으로 바꿔 `entries`에 넣지 않는다 — BR-046이 "별도 저축 출금·누적
목표로 계산하지 않는다"고 명시한다. 목표는 **평가선**이지 현금흐름이 아니다.

### 5. `nextThreeMonthsNetCashFlow`는 기준월을 뺀다 (BR-036)

`months[1]`·`months[2]`·`months[3]`의 `netCashFlow` 합계다. `months[0]`(기준월)은 `actualCashIn/Out`
실제 누적이 섞여 있어 다른 달과 성격이 다르고, BR-036이 "기준월 다음 달부터"라고 못박았다.
배열이 항상 12칸이므로 인덱스 1~3은 언제나 존재한다 — 자료 부족을 0원으로 채우는 경우가 없다.

### 6. 순수성과 결정론 (NFR-001)

새 타입 4개는 전부 `engine/domain`에 둔다. Spring 애노테이션·Repository·`LocalDate.now()`를 쓰지
않고 `ArchitectureRulesTest`가 이미 그것을 막는다. `reserveRatio`만 `BigDecimal`이고 **금액은 전부
`Money`(원 단위 정수)** 다. 비율 곱은 `BigDecimal(revenue).multiply(ratio).setScale(0, HALF_UP)`로
한 번에 원 단위로 떨어뜨린 뒤 `Money`로 되돌린다 — 중간값을 `double`로 두지 않는다.

### 7. 트랜잭션 경계

새 계산은 전부 순수 함수라 트랜잭션 **밖**에서 돈다. 저장만 BE-023이 이미 만든
`SimulationRun`·`SimulationResult`·`SimulationTimeline` 한 트랜잭션 안에 얹는다.
새 트랜잭션을 열지 않는다.

## API 영향

응답 계약 변경은 없다. 이미 정의된 필드를 **채운다.**

| API | 채워지는 필드 | 지금 상태 |
|---|---|---|
| SIM-02 | `summary.*`, `monthlyRisk.minimumGoalMargin`, `operatingPolicy`, `goalEvaluation` | 계약만 있고 생산자 없음 |
| DASH-01 | `forecastSummary.*`, `operatingPolicy`, `goalEvaluation` | 같음 |
| TWIN-05 | `monthlyRisk.minimumGoalMargin` (기본 예상은 `null`) | 엔진이 항상 `null`을 냄 — §핵심 설계 3이 그것을 계약대로 만든다 |
| CARD-08 | 목표선·목표 미달 (배선은 BE-044) | 범위 밖 |

**사용자 승인이 필요한 Living Document 정정 1건** — `docs/요구사항 정의서.md#work-be-024`의
상세 동작 첫 불릿이 `availableCash` 산식을 BE-024 몫으로 적고 있다. Financial(BE-018) 소유로
정정해야 한다. 이 Spec은 그 정정을 전제로 §제외 범위를 썼다.

## DB 영향

**Migration 없음.** 대상 컬럼이 전부 `V1__init_simulation.sql`에 있다.

| 컬럼 | 담을 값 | 현재 |
|---|---|---|
| `three_month_net_cash_flow` | `nextThreeMonthsNetCashFlow` (BR-036) | Entity 미매핑 |
| `annual_net_cash_flow` | `annualNetCashFlow` | Entity 미매핑 |
| `average_monthly_net_cash_flow` | `averageMonthlyNetCashFlow` (HALF_UP) | Entity 미매핑 |
| `negative_net_cash_flow_month_count` | 월 순현금흐름 `< 0`인 월 수 | Entity 미매핑 |
| `profile_evaluation` (JSONB) | `goalEvaluation` 객체 그대로. BASELINE은 SQL `NULL` | Entity 미매핑 |
| `reserve_source` | 유효 최소 유지 잔액의 출처 | Entity 미매핑 |
| `minimum_goal_margin` | `MonthlyRisk.minimumGoalMargin` | **BE-023(V8)이 추가·저장** |
| `assumption_snapshot.operatingPolicy` | 계산 당시 정책 복사본 | BE-023 소유 |

`scenario_version.operating_policy`는 **읽기만** 한다 — 쓰기는 BE-032(`CARD-06`)다.
`financial`·`core`·`notification` 스키마는 건드리지 않는다.

## Event 영향

없음.

## 예외 상황

1. **`baselineRevenue` 12칸이 없거나 개수가 다르다** — 목표를 만들지 않는다. `monthlyGoals=null`,
   `goalEvaluation.status=NOT_EVALUABLE`, `limitations`에 사유를 남긴다. Job은 **실패시키지 않는다** —
   현금 위험 지표(`dailyRisk`·`monthlyRisk`의 나머지)는 목표 없이도 유효하고, `prototype-v6.md`가
   "기본 예상의 현금 위험은 기존 summary로 제공한다"고 정했다.
2. **`OperatingPolicy.reserveRatio`가 `0.10~0.70` 밖이다** — `IllegalArgumentException`. V2의 CHECK
   제약이 이미 거부하는 값이라 DB에 있을 수 없지만, 타입에서도 막아 계산 경로에 들어오지 않게 한다.
3. **`GoalEvaluation`의 `minimumGoalMargin` 불변식 위반** — `IllegalArgumentException`.
   Worker가 `INVALID_JOB_INPUT`이 아니라 **`ENGINE_ERROR`** 로 옮긴다. 입력 오류가 아니라 계산
   불일치이므로 재시도로 낫지 않는다.
4. **일별 축에 `riskBasis`·`engineVersion`이 없다** — `DailyRisk`·`DailyLedger`가 SIM-02·SIM-03·
   TWIN-05의 필수 필드를 못 채운다. **이 Spec은 고치지 않는다** (BE-021·BE-023 소유).
   `docs/reviews/BE-022-HANDOFF-2026-09-10.md` §4-6과 요구사항 정의서 `#work-be-024`의
   `착수 전 확인` 절에 기록돼 있다. BE-024 구현 착수 시 해소 여부를 먼저 확인한다.
5. **금액 overflow** — 12개월 `Σ netCashFlow` 합산에서 `Math.addExact`가 던지면
   `IllegalArgumentException`으로 감싸 `INVALID_JOB_INPUT`으로 옮긴다. BE-021·BE-022와 같은 처리다.
6. **BE-023 미Merge 상태에서 착수** — `SimulationResult` 시그니처가 흔들려 두 번 고치게 된다.
   BE-023 Merge 전에는 §구현 범위 1~4(순수 도메인 4개)까지만 만들고 5~7(배선·저장)은 Merge 후에 한다.

## 테스트 기준

### 정상 흐름

1. `TwelveMonthSummary` — 골든 Fixture의 12개월 배열에서 `annualNetCashFlow`가
   `Σ(cashIn - cashOut)`과 원 단위로 같다.
2. `nextThreeMonthsNetCashFlow`가 `months[1..3]` 합계이고 **`months[0]`을 포함하지 않는다**
   (기준월 포함 버전과 값이 달라지는 Fixture로 고정한다).
3. `averageMonthlyNetCashFlow`가 `HALF_UP`이다. 음수 케이스(`-1,000,006 / 12 = -83,334`)와
   `.5` 올림 경계를 함께 단언한다.
4. `negativeNetCashFlowMonthCount`가 `netCashFlow < 0`인 월만 센다 — `= 0`인 월은 세지 않는다.
5. `MonthlyGoals` — `KEEP_RESERVE`에서 `targetBalance = max(wish, revenue×ratio)`다.
   `wish`가 더 큰 달과 `revenue×ratio`가 더 큰 달이 **같은 12칸 안에 섞여 있는** Fixture로 검증한다.
6. `MAX_REVENUE`에서 `targetBalance = wish` 12칸이다 (비율 항 0).
7. `shortfall = max(0, target - ending)`이고 목표를 넘긴 달은 `0`이다.
   `shortfallMonthCount`는 `shortfall > 0`인 월 수다.
8. `goalEvaluation.minimumGoalMargin`이 `monthlyRisk.minimumGoalMargin`과 같은 값이다.
9. **운영 유형 불변성** (FR-SCN-028, BR-040) — 같은 배치·같은 Twin Snapshot에서 `KEEP_RESERVE`와
   `MAX_REVENUE`를 각각 돌렸을 때 `months[]`·`dailyRisk`·`currentMonthBasis`가 원 단위로 동일하고
   `goalEvaluation`만 다르다. **QA-003 Phase C 15번 항목이 이것이다.**
10. **결정론** (NFR-001) — 같은 입력 2회 실행의 `summary`·`goalEvaluation`이 원 단위로 같다.

### 실패 흐름

11. `baselineRevenue`가 없으면 `minimumGoalMargin`이 `null`이고 `status=NOT_EVALUABLE`이며
    **`0`이 아니다** (BR-007).
12. `baselineRevenue`가 11칸·13칸이면 거부한다.
13. `reserveRatio`가 `0.09`·`0.71`이면 `IllegalArgumentException`.
14. `KEEP_RESERVE`인데 `reserveRatio`가 `null`이면 거부한다. `MAX_REVENUE`인데 `null`이 아니면 거부한다.
15. `GoalEvaluation`의 인용 `minimumGoalMargin`이 `monthly[]`에서 재계산한 값과 다르면 생성이 실패한다.
16. `OperatingPolicy`가 `null`(BASELINE)이면 `goalEvaluation`이 `null`이고 `profile_evaluation`
    컬럼이 SQL `NULL`이다. 빈 객체를 저장하지 않는다.

### 주요 Edge Case

17. **순현금흐름 음수 ≠ Cash Gap** — 월 순현금 `-2,000,000`·기초 현금 `5,000,000`이면 월말
    `3,000,000`이라 `firstCashGapMonth`가 `null`이고 `negativeNetCashFlowMonthCount`는 1이다
    (Jira 인수 기준 4항).
18. **목표 미달 ≠ Cash Gap** — `endingBalance > 0`이고 `< targetBalance`인 달에서
    `status=TARGET_SHORTFALL`이고 `firstCashGapMonth=null`이다 (FR-SCN-027, BR-005).
19. `targetBalance`와 `endingBalance`가 **정확히 같은** 달은 `shortfall=0`이고 미달이 아니다
    (BR-006의 "기준과 같은 잔액은 위반이 아니다"와 같은 방향).
20. 12개월 전부 목표 미달이면 `shortfallMonthCount=12`이고 `minimumGoalMargin`이 음수다.
21. `annualNetCashFlow=0`이면 `averageMonthlyNetCashFlow=0`이다.

### 검증 불가 — 이유를 남긴다

- **기준월 실제 누적이 섞인 목표 평가** — `OQ-021`. 골든 Fixture의 기준월 실제 누적이 0이라
  `months[0]`의 `targetBalance` 대비 평가를 실제 경로로 검증할 수 없다. **Fixture를 고치지 않는다.**
- **`totalRevenue`·`totalOperatingResult`** — `OQ-036`. 생산자가 없어 값 자체를 만들 수 없다.
  `null`로 두고 그 사실을 테스트로 고정한다 (0원으로 채우지 않음).
- **`hardConstraintsSatisfied`** — BE-034 미구현. `null`이 계약상 허용값임을 테스트로 고정한다.

### 실행 명령

```bash
./gradlew :simulation-service:test --tests '*TwelveMonthSummaryTest' \
                                   --tests '*MonthlyGoalsTest' \
                                   --tests '*GoalEvaluationTest' \
                                   --tests '*RunMonthlyTest'
./gradlew :simulation-service:test      # Docker Desktop 필요 (DB 기반 111건)
./gradlew :simulation-service:javadoc
python infra/seed/tools/generate_seed.py --verify    # exit 0 — 골든 미변경
```
