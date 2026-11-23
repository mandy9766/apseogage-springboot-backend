# 기준월 포함 12개월 월 단위 시뮬레이션 엔진

작성일: 2026-09-10

Jira: S15P21A308-260 (Sprint 2) — BE-022

상태: 구현 완료 · 팀원 확인 대기 (REVIEW 3라운드 반영. 남은 결정: OQ-031, OQ-034).

근거 Requirement:
- FR-TWIN-002
- FR-TWIN-005
- FR-TWIN-007
- FR-TWIN-008
- FR-TWIN-012
- FR-SIM-001
- FR-SIM-002
- FR-SIM-003
- FR-SIM-009
- FR-SIM-015
- FR-SIM-018
- NFR-001
- NFR-002
- NFR-004
- BR-007
- BR-008

관련 API:
- FIN-I01 (입력 경계 · 월별 축 입력 3개는 `REVIEW`)
- TWIN-05 (`monthlyRisk`·`currentMonthBasis`·`monthly` 계약. Controller 는 이번 범위가 아니다 — §제외 범위)
- SIM-02 (`monthlyRisk`·`currentMonthBasis`·`baselineMonthly` 계약. Controller 는 BE-023·024)

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-10-daily-cashflow-engine.md` (BE-021 · 30일 일별 축. 미Merge 상태이나 수정하지 않고 이어받는다)
- `docs/specs/2026-09-10-golden-seed-fixture-implementation.md` (INF-003 골든 정답. Merge 됨 — 수정하지 않는다)
- `docs/specs/2026-09-09-inf-004-simulation-job-worker-execution.md` (Worker 실행 경로. Merge 됨 — 수정하지 않는다)

요구사항과 차이:
- **OQ-031 `OPEN`** — 12개월 월별 전망 숫자를 Financial 이 만드는가 Simulation 이 만드는가.
  결정 전 구현 방침을 그대로 따른다: **월별 전망 입력을 필수로 요구하고 출처를 정하지 않는다.
  값이 없으면 0원이나 추정으로 채우지 않고 거부한다.** 프로덕션 배선은 §제외 범위
- **OQ-021 `OPEN`** — 고정 Seed 기준월(`2026-09`)과 실행 시점 `asOf` 어긋남.
  엔진은 `baseDate` 를 주입받으므로 이 Spec 의 계산에는 영향이 없다. 기준월을 **누가 고정하는가**는
  여전히 미결이며 BE-020/BE-024 쪽 결정을 기다린다
- **OQ-022 `RESOLVED`** — 프로덕션이 30일 뒤에 12개월을 붙여 13개월을 만든다. BE-023 이 고친다.
  이 Spec 은 `SimulationEngine.run()` 을 고치지 않고 월별 전용 진입점을 **추가**한다
- **신규 발견 — `PlanningPeriod` 는 캘린더 월을 만들지 못한다** (§핵심 설계 1). OQ 로 올리지 않는다.
  선택지가 아니라 FR-TWIN-007 인수조건이 이미 정한 것을 코드가 표현하지 못하는 구현 부채다

API 변경 여부:
- 없음. `TWIN-05`·`SIM-02` 의 `monthlyRisk`·`currentMonthBasis` 계약은 이미 `REVIEW` 로 확정된
  필드를 쓴다. 이 Spec 은 그 계약을 계산으로 채울 뿐 명세를 바꾸지 않는다
- `FIN-I01` 의 **월별 축 입력 3개**(`monthToDate`·`monthlyBaseline`·`debtSchedule`)는
  `docs/api-spec/internal/financial.md` 에 "BE-022 소비자 요구 · 담당자 확인 대상" 으로 이미 기재돼 있다.
  **이 Spec 은 그 항목을 확정하지 않는다** — OQ-031 결정 후 별도 MR

Event Contract 변경 여부:
- 없음

## 목표

기준월을 포함한 **12개 캘린더 월**을 계약이 정한 그대로 계산하는 순수 코어를 만든다.

BE-021 이 30일 일별 축을 `runDaily` 로 분리했다. 남은 축이 월별이고, 지금 코드에는 그 축이
**없다.** 있는 것은 `PlanningPeriod(baseDate, 30, 12)` 로 30일 뒤에 12개월을 이어 붙인
13개월짜리 타임라인뿐이다 (OQ-022).

| 계약이 요구하는 것 | 현재 코드 |
| --- | --- |
| 월별 12칸은 `baseMonth` ~ `baseMonth+11` 캘린더 월 | `PlanningPeriod` 가 `baseDate` 기점 롤링 1개월을 만든다 — `baseDate` 가 월중이면 캘린더 월이 아니다 |
| 30일 축과 **따로** 계산 | 한 번 호출로 이어 붙여 13개월을 만든다 |
| 기준월 칸 = 당월 실제 누적 + `asOf` 이후 잔여 예상 | 실제 누적 개념 자체가 없다. `openingBalance` 하나로 시작한다 |
| `monthlyRisk` 를 `MONTHLY` 해상도로 분리 반환 | `SimulationOutcome` 판정 한 벌뿐이라 두 축이 서로 덮어쓴다 |
| 월별 목표 없으면 `minimumGoalMargin = null` | 목표 개념이 없다 |
| 월말 자료로 월중 위험을 판정하지 않는다는 한계를 결과에 남긴다 | `limitations` 를 결과로 옮기지 않는다 |

마지막에서 두 번째 줄이 특히 중요하다. `minimumGoalMargin` 을 0원으로 채우면 목표가 없는
기본 예상에서 "목표를 정확히 맞췄다"로 읽힌다. 목표가 없다는 사실과 목표를 맞췄다는 사실은
다르다 (BR-007, FR-SIM-009).

## 구현 범위

### 1. 월별 축 입력 (`engine/domain`)

새 입력 레코드 `MonthlyProjectionInput` 을 둔다.

| 필드 | 의미 |
| --- | --- |
| `storeId`, `twinVersion` | 어느 매장·어느 Twin 버전의 계산인지 |
| `baseDate` | 계산 기준일. 접수 Snapshot 이 정한다. `baseMonth = YearMonth.from(baseDate)` |
| `balanceAsOf` | `openingBalance` 가 반영된 마지막 데이터 기준 시각 (FIN-I01 `asOf`) |
| `openingBalance` | `balanceAsOf` 시점 현금 잔액 |
| `monthStartBalance` | 기준월 1일 시작 잔액 (FIN-I01 `monthToDate.monthStartBalance`) |
| `actualCashIn` / `actualCashOut` | 기준월 1일 ~ `balanceAsOf` 의 당월 실제 유입·유출 누적 |
| `minimumReserve` | 접수 시 고정한 최소 유지 잔액. Optional 이 아니라 필수 |
| `monthlyGoals` | 월별 보유 목표 12개. 없으면 `null` (`Optional` 이 아니다 — `null` 자체가 계약값) |
| `coverageThrough` | `entries` 가 빠짐없이 채워진 마지막 날짜 (§2) |
| `confidenceLevel` | `HIGH` \| `MEDIUM` \| `LOW` |
| `limitations` | 구조화된 한계 목록 |
| `entries` | 정규화된 현금흐름 (Twin + 시나리오) |

`entries` 의 타입은 BE-021 이 넓혀 둔 `CashflowEntry` 를 **그대로 쓴다.** 두 축이 같은 입력
Snapshot 을 쓴다는 계약(BR-008)이 타입 수준에서 드러나야 한다. 월별 전용 흐름 타입을 새로
만들지 않는다.

### 2. `coverageThrough` — OQ-031 을 기계로 강제한다

OQ-031 의 결정 전 방침은 "월별 전망 입력을 필수로 요구하고, 없으면 거부한다"다. 문서에만 적으면
지켜지지 않는다. **입력 레코드가 스스로 거부하게 만든다.**

`coverageThrough` 는 `entries` 가 빠짐없이 채워진 마지막 날짜다. 호출자가 선언한다.

```
coverageThrough < baseMonth+11 의 말일  →  거부
```

지금 `RestTwinSnapshotClient` 는 `FIN-I01` 로 `baseDate + 29일` 까지만 채울 수 있다
(BE-021 §6 이 전개 상한을 그렇게 줄였다). 그러므로 **프로덕션 월별 경로는 이 검사에서 거부되고,
그 거부가 OQ-031 이 미결이라는 사실의 실행 가능한 증거로 남는다.** 골든 Fixture 는
`2027-08-31` 까지 채워져 있으므로 통과한다.

숫자를 지어내는 대신 거부하는 쪽을 고른 이유는 FR-TWIN-008 이다. 모르는 값을 0으로 채우면
"유출만 있고 유입이 없는 12개월" 이 나오고, 화면에는 그게 **파산 예측**으로 보인다.

### 3. 캘린더 월 축

`PlanningPeriod` 를 **쓰지 않는다.** 이유는 §핵심 설계 1.

**구현 정정 (리뷰 LOW).** 초안은 별도 공개 타입 `MonthlyPeriod` 를 신설한다고 적었으나,
구현은 `YearMonth` 계산을 `SimulationEngine.runMonthly` 안에 직접 인라인했다. 12칸 캘린더 월
규칙은 `RunMonthlyTest.CalendarMonthAxis` 로 회귀 고정돼 있고, 이 규칙만을 위해 별도 타입을
두는 것은 요구사항이 요구하지 않는 추상화다 (CLAUDE.md §8). 아래 식은 여전히 유효하다 — 다만
별도 클래스가 아니라 `runMonthly` 루프의 계산 규칙이다.

```
baseMonth  = YearMonth.from(baseDate)
buckets[i] = (baseMonth+i 의 1일, baseMonth+i 의 말일),  i = 0..11
```

`YearMonth.atEndOfMonth()` 로 말일을 얻는다. 2월·윤년·31일 없는 달을 직접 계산하지 않는다.

### 4. 월별 원장 계산 (`SimulationEngine.runMonthly`)

`runDaily` 와 같은 자리에 진입점을 **추가**한다. `run()` 은 손대지 않는다.

- `entries` 를 `DailyLedger.EVENT_ORDER` 로 정렬한다 (BE-021 이 만든 5단 키를 재사용한다).
  월별 축도 같은 전순서를 써야 두 축의 이벤트 해석이 갈라지지 않는다 (NFR-001)
- `date < balanceAsOf` 인 흐름은 버린다 — **방어적 하한**이지 계약 판정이 아니다.
  `asOf` 당일 경계는 시각이 있어야 가릴 수 있고 `CashflowEntry.date` 는 날짜뿐이라
  엔진에 그 정보가 없다. 그 판정은 두 시각을 모두 쥔 **정규화 어댑터가 이미 끝냈고**(§8),
  엔진은 도착한 `entries` 를 "`asOf` 이후 흐름"으로 본다 (§핵심 설계 5, OQ-034)
- `balanceAsOf <= date < 기준월 1일` 인 흐름은 **기준월 칸에 접는다.** `runDaily` 가 첫 칸에
  접는 것과 같은 규칙이다 (`asOf` 가 전월인 경우에 생긴다)
- 기준월 칸:

  ```
  시작 잔액 = monthStartBalance
  유입      = actualCashIn  + (기준월 칸에 들어온 entries 의 유입)
  유출      = actualCashOut + (기준월 칸에 들어온 entries 의 유출)
  월말 잔액 = 시작 잔액 + 유입 - 유출
  ```

- 기준월 다음 칸부터: `시작 잔액 = 전달 월말 잔액` (FR-TWIN-007)
- 각 칸: `순현금흐름 = 유입 - 유출`. **`매출 - 비용` 으로 대체하지 않는다** (BE-022 상세 동작)
- 각 칸에 `confidenceLevel` 을 싣는다 (FR-TWIN-008)

반환 타입 `MonthlyProjection`:

| 필드 | 내용 |
| --- | --- |
| `engineVersion` | `SimulationEngine.ENGINE_VERSION`. 재현에 필요하다 (FR-SIM-015, 리뷰 H-1 정정 —
  초안이 반환 타입 표에서 빠뜨렸던 필드) |
| `storeId`, `twinVersion`, `baseMonth` | 결과의 기준 |
| `months` | 12개. `(month, startingBalance, cashIn, cashOut, endingBalance, confidence)`.
  `netCashFlow` 는 저장 필드가 아니라 `cashIn - cashOut` 파생 메서드다 (리뷰 LOW 정정) |
| `risk` | `MonthlyRisk` — §5 |
| `currentMonthBasis` | §6 |
| `limitations` | 입력 `limitations` + `"월말 자료만으로 월중 위험을 판정하지 않습니다."` |

`months[].month` 의 타입은 `YearMonth` 다. `LocalDate` 로 두면 `2026-09-01` 이 그 달의 첫날인지
그 달 자체인지 호출부마다 달리 해석한다.

### 5. 월별 위험 지표 (`MonthlyRisk`)

`SIM-02` `monthlyRisk` · `TWIN-05` `monthlyRisk` 와 1:1 로 대응한다.

| 지표 | 정의 | 근거 |
| --- | --- | --- |
| `minimumMonthEndBalance` / `...Month` | 12개월 최저 월말 잔액과 **가장 이른** 월 | FR-SIM-007 |
| `firstCashGapMonth` | 월말 잔액 `< 0` 인 최초 월. 없으면 `null` | BR-005 |
| `firstReserveBreachMonth` | 월말 잔액 `< minimumReserve` 인 최초 월. 없으면 `null` | BR-006 |
| `reserveBreachMonthCount` | 월말 잔액 `< minimumReserve` 인 **월 수** | TWIN-05, SIM-02 |
| `maximumMonthEndShortfall` | `max(0, -minimumMonthEndBalance)` | FR-SIM-008 |
| `minimumGoalMargin` | `min(월말 잔액 - 해당 월 목표)`. 목표 없으면 **`null`** | BR-007, FR-SIM-009 |
| `cashGapRecoveryMonth` | Gap 발생 후 월말 잔액 `>= 0` 인 최초 월. 없으면 `null` | FR-SIM-010 |
| `reserveRecoveryMonth` | Breach 발생 후 `>= minimumReserve` 인 최초 월. 없으면 `null` | FR-SIM-010 |
| `riskBasis` | `from=baseMonth`, `to=baseMonth+11`, `resolution=MONTHLY`, `limitations`.
  별도 타입 `MonthlyRiskBasis` 로 구현한다 (리뷰 H-2 — 초안 작성 당시 구현에서 빠졌던 계약
  필수 필드를 되살렸다) | BR-008 |

`minimumReserveAmount` 는 `MonthlyRisk` 에 담지 않는다 — `dailyRisk` 가 이미 갖고 있고
한 Run 안에서 두 축이 같은 값을 쓰므로 중복해 싣지 않는다.

**`riskBasis.limitations` 의 내용 (리뷰 M-4 정정).** `MonthlyProjection.limitations`(→ 계약의
`dataBasis` 몫)와 `riskBasis.limitations`는 같은 값이 아니다. `sim.md` 예시가 `dataBasis`엔
데이터 출처 한계("실제 데이터 11개월")를, `riskBasis`엔 그 **해상도 고유의 평가 한계**만
("월말 자료만으로 월중 위험을 판정하지 않습니다.") 담는다. `MonthlyProjection.limitations`는
입력 `limitations` + 그 문구를 모두 갖지만, `riskBasis.limitations`는 그 문구 **하나만** 갖는다.

**판정식은 BE-021 이 확정한 것을 그대로 쓴다.** 월말 잔액이 음수인 달은 Gap 이면서 **동시에**
위반이다 (`-1,838,200 < 5,000,000` 이 참이므로). 골든 Fixture 의 `reserveBreach` 는
`0 <= 잔액 < 기준` 으로 음수를 제외하는데, 이 Fixture 에서는 두 규칙의 `firstOccurredOn`(2026-11)과
`recoveredOn`(2027-07)이 우연히 같다 — 첫 위반 월이 첫 음수 월보다 앞서기 때문이다.
`reserveBreachMonthCount` 는 갈린다: 계약 규칙 **8개월**, Fixture 규칙 4개월.
계약(`SIM-02`·`TWIN-05`)이 `minimumReserveAmount 미만인 월 수` 라고만 쓰므로 **8** 이 맞다.
`baseline-result.json` 은 이 필드를 갖고 있지 않으므로 골든과 충돌하지 않는다.

`minimumGoalMargin` 과 `minimumReserveMargin` 은 **다른 지표다.** 합치지 않는다 (BR-007).
전자는 월별 목표 대비, 후자는 30일 일별 최소 유지 잔액 대비다.

### 6. 기준월 결합 근거 (`CurrentMonthBasis`)

`SIM-02` `currentMonthBasis` · `TWIN-05` `currentMonthBasis` 와 1:1.

```
month, monthStartBalance, actualThrough(= balanceAsOf), actualCashIn, actualCashOut,
expectedCashIn, expectedCashOut
```

`months[0]` 이 이 값들의 합임을 화면과 테스트가 확인할 수 있어야 한다는 것이 이 객체의
존재 이유다 (FR-TWIN-007 "중복 없이 결합").

### 7. 거부 규칙

엔진은 입력을 고치지 않고 **거절한다.**

| 조건 | 근거 |
| --- | --- |
| `balanceAsOf` 가 `baseDate` 이후 | FIN-I01 §2 (호출자가 `409 TWIN_NOT_READY` 로 바꾼다) |
| `monthStartBalance + actualCashIn - actualCashOut != openingBalance` | §핵심 설계 2 — 이중 계산 방지 항등식 |
| `balanceAsOf` 가 기준월보다 이전인데 `actualCashIn`·`actualCashOut` 이 0 이 아님 | 당월 실제가 있을 수 없다 |
| `coverageThrough < baseMonth+11` 말일 | §2 (OQ-031) |
| `monthlyGoals` 가 `null` 이 아닌데 원소가 12개가 아님 | 월별 목표는 축과 길이가 같아야 한다 |
| 동일 `eventId` 중복 | FIN-I01, SIM-03 §5 |
| `minimumReserve` 누락 또는 음수 | FR-SIM-006, FR-TWIN-008 |
| `confidenceLevel` 누락 또는 미지원 값 | FR-TWIN-008 |
| 금액 overflow | FR-NORM-003 |

엔진은 도메인 예외를 던진다. HTTP 상태를 모른다 — `SimulationJobWorker` 가
`INVALID_JOB_INPUT` 또는 `TWIN_NOT_READY` 로 옮긴다 (BE-021 과 동일).

### 8. FIN-I01 어댑터 — 월별 전개 상한

`RestTwinSnapshotClient` 가 월별 축용 입력을 만들 때:

- `recurringFlows` 를 **기준월 1일**부터(`baseDate` 가 아니다) `effectiveFrom`~`effectiveTo` 안에서
  `baseMonth+11` 말일까지 전개한다. 일별 축의 하한은 `baseDate` 가 맞다 — 일별 축 첫 칸이
  `baseDate` 자체이기 때문이다. 월별 축 첫 칸은 기준월 1일부터 시작하므로 하한도 기준월 1일이어야
  한다(리뷰 M-1 정정 — 초안은 하한을 `baseDate` 로 잘못 적어 `baseDate` 가 월중이면
  `(asOf, baseDate)` 구간의 반복비가 빠지는 결함이 있었다 — `asOf` 이전은 계약상
  `monthToDate` 가 담당하므로 실제로 이 하한이 살려내는 것은 그 구간뿐이다). 상한은 여전히
  `baseDate + 29일` 상한과 별개의 값이다 — 두 축이 각자 필요한 만큼만 전개한다
- `dayOfMonth`·`invalidDayPolicy` 규칙은 일별 축과 **같은 코드**를 쓴다. 29~31일이 없는 달은
  `LAST_CALENDAR_DAY` 로 말일에 찍는다. 다음 달로 밀지 않고 건너뛰지도 않는다
- `expectedFlows[].reconciliationStatus == MATCHED` 는 버린다 (BR-002, BR-003)
- `coverageThrough` 를 **실제로 채운 마지막 날짜로 정직하게 선언한다.** `FIN-I01` 이 월별 전망을
  주지 않는 현재는 `baseDate + 29일` 이고, 따라서 §7 의 검사에 걸려 거부된다. 이 값을
  `baseMonth+11` 말일로 낙관적으로 적어 검사를 통과시키지 않는다
- `monthToDate` 가 응답에 없으면 **0원으로 채우지 않고 거부**한다 (OQ-031 방침)

### 9. Worker — 연결하지 않는다

`SimulationJobWorker` 는 이번에 고치지 않는다. 두 축 분리 호출과 `SimulationResult` 의
`granularity` 분리는 OQ-022 `RESOLVED` 가 **BE-023 소유**로 지정했다. 여기서 Worker 를 고치면
저장 구조 없이 호출부만 흔들려 BE-023 이 두 번 고친다.

## 제외 범위

- **`SimulationJobWorker` 두 축 분리 호출과 13개월 결합 제거** — OQ-022 `RESOLVED`, BE-023
- **`SimulationResult` `granularity` 컬럼과 Migration** — BE-023. 이 Spec 은 Migration 을 추가하지 않는다
- **`SimulationRun`·`Result` 영속 저장과 버전 일관성** — BE-023
- **`TWIN-05`·`SIM-02` Controller 와 공개 조회 API** — BE-023·BE-024
- **`summary`**(`annualNetCashFlow`·`averageMonthlyNetCashFlow`·`negativeNetCashFlowMonthCount`·
  `endingBalance`) — Dashboard 핵심 지표다. BE-024
- **`monthly[].revenue`·`operatingExpense`(손익 항목)** — 현금 축과 별개다. FR-TWIN-012 의
  계절성·추세 전망은 BE-020(Financial) 업무이고 OQ-031 미결이다
- **`OperatingPolicy`·`goalEvaluation` 과 월별 목표 산정 자체** — BE-024. 이 Spec 은 목표를
  입력으로 **받기만** 한다
- **`historicalActualMonthly`(전년도 실제 12개월)** — Financial 소유. BE-024
- **카드·계획 비교와 원인 기여도** — FR-SIM-011·012. BE-025
- **`PREVIEW`** — FR-SIM-016·017. BE-027
- **백테스트 실행** — FR-BT-*. BE-042
- **AI 설명 생성** — AI Service
- **`FIN-I01` 월별 축 입력 3개 계약 확정** — OQ-031 결정 후 별도 MR
- **`ENGINE_VERSION` 인상** — BE-021 과 같은 이유로 BE-023 이 판단한다. 여기서 올리면 두 번 올린다

## 핵심 설계

### 1. `PlanningPeriod` 로는 캘린더 월을 만들 수 없다

`PlanningPeriod.buckets()` 의 월단위 구간은 커서 기점 롤링 1개월이다.

```java
LocalDate end = cursor.plusMonths(1).minusDays(1);   // PlanningPeriod.java:53
```

`baseDate = 2026-09-01` 이면 `2026-09-01 ~ 2026-09-30` 이라 우연히 캘린더 월과 같다.
**`baseDate = 2026-09-05` 면 `2026-09-05 ~ 2026-10-04` 가 된다.** FR-TWIN-007 이 요구하는
"각 칸은 캘린더 월" 이 아니고, 기준월 칸이 9월 전체를 덮지 못해 `currentMonthBasis` 결합도
성립하지 않는다.

`GoldenBaselineTest.monthlyAxis()` 가 `new PlanningPeriod(baseDate, 0, 12)` 로 통과하는 것은
**Fixture 의 `baseDate` 가 월초(2026-09-01)이기 때문이지 규칙이 맞아서가 아니다.**
Fixture 자신이 이 한계를 `infra/seed/hand-check/1.0.0.md` §8 에 적어 뒀다 — "기준일이
2026-09-01(월초)이라 기준월 실제 누적이 0 이고 중복이 생기지 않는다."

그래서 월별 축은 `YearMonth` 기반 별도 구간 생성을 쓴다. `PlanningPeriod` 는 **고치지 않는다** —
`run()` 과 `runDaily` 가 쓰고 있고, 월단위 구간 의미를 바꾸면 OQ-022 가 BE-023 에서 고칠 대상까지
같이 흔들린다.

### 2. 이중 계산을 항등식으로 막는다

기준월 칸은 두 개의 잔액 기준점을 갖는다 — `monthStartBalance`(월 1일)와 `openingBalance`(`asOf`).
둘은 독립된 값이 아니라 다음을 만족해야 한다.

```
monthStartBalance + actualCashIn - actualCashOut = openingBalance
```

`asOf` 가 기준월 안이면 정의상 그렇고, `asOf` 가 기준월 이전이면 당월 실제가 0 이므로
`monthStartBalance = openingBalance` 로 역시 성립한다. 두 경우 모두 같은 식 하나로 검사된다.

이 항등식이 깨졌다는 것은 `monthStartBalance`·`actualCashIn`·`actualCashOut`·`openingBalance`
**네 필드 사이의 정합성이 깨졌다**는 뜻이다. 어긋나면 보정하지 않고 거부한다 — 어느 쪽이
옳은지 엔진은 알 수 없다.

**구현 정정 (리뷰 M-9).** 이 항등식은 `entries`를 보지 않으므로 `entries` 레벨의 이중 계산
(§핵심 설계 5, `balanceAsOf` 당일 흐름)은 원리적으로 검출하지 못한다. FR-TWIN-007의 "중복 없이
결합"을 실제로 강제하는 것은 이 항등식이 아니라 §핵심 설계 5의 `balanceAsOf` 당일 제외
규칙이다 — 초안이 "이 규칙이 FR-TWIN-007을 검사로 만들었다"고 적은 것은 과장이었다.

### 3. 두 축은 겹치지만 이어 붙지 않는다

같은 2026-09 를 일별 축은 "다음 30일 상세" 로, 월별 축은 "12개월 중 첫 달" 로 본다.
**겹치는 것이 정상이다** (BR-008, OQ-022).

이중 계산은 두 축 사이에서 생기는 것이 아니라 **한 축 안에서** 생긴다. 그래서 검사도 축 안에서 한다.

- 일별 축: 30칸 이벤트 합 = 입력 흐름 중 `[baseDate, baseDate+29]` 구간 합
- 월별 축: 12칸 유입·유출 합 = `actualCashIn/Out` + 입력 흐름 중
  `[balanceAsOf, baseMonth+11 말일]` 구간 합 (어댑터가 `asOf` 시각 이전을 이미 걸러 온다 — §핵심 설계 5)

두 축을 합산하는 코드는 어디에도 두지 않는다. 합산할 일이 없기 때문이다.

### 4. 순수성 (NFR-001)

`engine/domain` 은 Spring·JPA·시계에 의존하지 않는다. `ArchitectureRulesTest` 가 이미 막고 있고
새 타입도 같은 패키지에 둔다. `MonthlyProjectionInput` 이 `Clock` 이나 `YearMonth.now()` 를
받지 않는다는 점이 핵심이다 — 백테스트(FR-BT-003)는 `baseDate` 만 과거로 바꿔 같은 코드를 돌린다.

**구현 정정 (리뷰 LOW).** 초안은 "`YearMonth.now()` 금지를 `ArchitectureRulesTest` 에 추가한다"고
적었으나, 그 클래스의 `isNowCall()` predicate 는 이미 `java.time` 패키지 전체의 무인자 `now()`
호출을 잡는다 — `YearMonth` 도 `java.time` 패키지이므로 **이미 금지돼 있다.** 규칙을 추가하지
않은 것이 맞고, 초안 문장이 틀렸다.

### 5. `asOf` 경계 — 어댑터가 시각으로 가른다 (OQ-034, 리뷰 HIGH-1 최종)

이 절은 세 번 바뀌었다. 1차 "거부" → 2차 "보수적 포함(이중 계산 허용)" → 3차 "날짜 단위
당일 제외" → **최종: 시각 단위 판정을 어댑터로 옮긴다.** 앞의 세 안이 모두 틀린 이유는
하나다 — **경계 정보가 계약에 이미 있는데 구현이 버리고 있었다.**

- `docs/api-spec/internal/financial.md` §2 — `asOf`는 **datetime**이고 "첫 버킷은 **이 시각
  이후** 흐름부터 합산한다"고 못박는다. `expectedFlows[].expectedAt`도 datetime이다
- 같은 문서의 응답 예시 `asOf`는 `2026-09-01T09:00:00+09:00`·`2026-09-02T10:00:00+09:00` —
  **일 중간** 값이다. "`asOf`는 하루의 끝"이라는 전제는 성립하지 않는다
- 따라서 날짜 단위로 당일 전체를 버리면 `(asOf 시각, 당일 24:00]` 구간을 `actualCashIn/Out`도
  `entries`도 세지 않는 **누락**이 생긴다. FR-TWIN-007의 "잔액 기준 **시각** 이전 / 그 이후"를
  충족하지 못한다

**최종 구조 — 판정은 정보를 가진 층이 한다.**

| 층 | 하는 일 |
| --- | --- |
| 어댑터 `monthlyEntries` (§8) | 두 시각을 모두 쥐고 있다. `expectedAt <= asOf`면 버리고 그 이후면 남긴다 — 같은 날이어도 **원 단위로 정확**하다. 시각이 없는 `recurringFlows`는 `asOf` 당일 발생분을 버린다(아래) |
| 엔진 `runMonthly` (§4) | `CashflowEntry.date`가 날짜뿐이라 시각 판정을 할 수 없다. `date < balanceAsOf`만 **방어적 하한**으로 버리고, 도착한 `entries`를 "`asOf` 이후 흐름"으로 신뢰한다 |

엔진이 날짜 단위로 당일까지 잘라내면 어댑터가 정확히 살려 둔 **당일 `asOf` 이후** 흐름까지
함께 사라진다. 그래서 엔진의 하한을 `isBefore`로 되돌렸다.

**"제외가 안전한 방향"이라는 3차 서술은 틀렸다 (리뷰 HIGH-2).** 스킵은 부호를 보지 않아
당일 유입과 유출을 **함께** 버린다. 버려지는 쪽이 유입이면 잔액을 과소평가하지만 **유출이면
과대평가**해 Cash Gap·최소 유지 잔액 위반을 늦게 잡거나 놓친다. 어느 쪽으로 틀릴지는
그날의 순부호에 달렸고, 한쪽으로 안전하다고 말할 수 없다.
`RunMonthlyTest.ConservationIdentity.sameDayNetOutflowIsAlsoReflected`가 순유출 케이스를
회귀로 고정한다.

**남은 모호성은 `recurringFlows` 하나뿐이다.** `dayOfMonth`는 시각을 주지 않아 `asOf` 당일
발생분이 이미 실제 누적에 잡혔는지 가릴 방법이 계약에 없다. 계약상 `monthToDate`가
`[기준월 1일, asOf]`를 담당하므로(§2) 어댑터가 그 날 발생분을 **버린다** — 그 결과 그날 늦게
잡힌 반복비를 놓칠 수 있다. 이 잔여 범위가 **OQ-034**(`docs/open-questions.md`)의 남은 결정
사항이다.

## API 영향

없음. `TWIN-05`·`SIM-02` 명세를 바꾸지 않고 그 계약을 계산으로 채운다. Controller 가 없으므로
실제 HTTP 응답은 BE-023·BE-024 에서 나온다.

`FIN-I01` 의 월별 축 입력 3개는 이미 "담당자 확인 대상" 으로 명세에 기재돼 있고, 확정은
OQ-031 결정 후다. 이 Spec 은 그 항목을 확정하거나 형태를 바꾸지 않는다.

## DB 영향

없음. Migration 을 추가하지 않는다. `monthlyRisk` 를 `simulation_result` 에 저장하는 구조와
`granularity` 컬럼은 BE-023 이 소유한다 (OQ-022 `RESOLVED`).

## Event 영향

없음.

## 예외 상황

| 상황 | 처리 |
| --- | --- |
| `coverageThrough` 가 12개월을 못 채움 | 도메인 예외. **0원·추정으로 채우지 않는다** (OQ-031). 프로덕션 현재 경로가 여기 걸린다 |
| `monthToDate` 가 응답에 없음 | 도메인 예외. 기준월 실제 누적을 0 으로 가정하지 않는다 |
| 결합 항등식 불일치 | 도메인 예외. 어느 쪽으로도 보정하지 않는다 |
| `balanceAsOf` 가 `baseDate` 이후 | 도메인 예외 → `TWIN_NOT_READY` |
| `monthlyGoals` 가 `null` | **정상.** `minimumGoalMargin = null`. 0원으로 채우지 않는다 (BR-007) |
| `monthlyGoals` 길이가 12 가 아님 | 도메인 예외. 모자란 달을 0 으로 채우지 않는다 |
| `dayOfMonth = 31` 인 반복비, 2월 | 정상. 말일(2/28 또는 2/29)에 찍는다 |
| 기준일이 월초라 당월 실제가 0 | 정상. `currentMonthBasis.actualCashIn/Out = 0` |
| 12개월 안에 Gap 도 Breach 도 없음 | 정상. 네 개의 `firstXxx`·`xxxRecovery` 가 모두 `null` |
| Gap 발생 후 12개월 안에 미회복 | 정상. `cashGapRecoveryMonth` 만 `null` |
| 최저 월말 잔액이 여러 달 동률 | 가장 **이른** 달 |
| 흐름이 하나도 없음 | 정상. 12칸 전부 유입·유출 0원, 잔액이 평평하다 |
| 금액 overflow | `ArithmeticException` 을 도메인 예외로 감싸 입력 오류로 분류 |

## 테스트 기준

### 골든 대조 (INF-003 Fixture · `infra/seed/1.0.0/golden/baseline-result.json`)

- 월별 12칸의 `openingBalance`·`inflow`·`outflow`·`closingBalance` 가 `monthly.timeline` 과
  **원 단위로** 일치
- `periodStart = 2026-09-01`, `periodEnd = 2027-08-31`, 정확히 12칸
- 손검산 앵커를 **리터럴로** 단언 (`infra/seed/hand-check/1.0.0.md` §5·§6):
  - `months[0].endingBalance = 22,003,600원`
  - `minimumMonthEndBalance = -2,117,500원`, `...Month = 2027-03`
  - `maximumMonthEndShortfall = 2,117,500원`
  - `firstCashGapMonth = 2027-02`, `cashGapRecoveryMonth = 2027-06`
  - `firstReserveBreachMonth = 2026-11`, `reserveRecoveryMonth = 2027-07`
  - `reserveBreachMonthCount = 8` — 계약 규칙(`< minimumReserve`, 음수 포함).
    Fixture 의 `reserveBreach` 필드 규칙(음수 제외)과 다른 값이 나오는 유일한 지표이며,
    그 차이가 의도된 것임을 테스트 이름에 남긴다
  - `months[2].netCashFlow = -18,638,100원` (2026-11, 유입 18,193,300 - 유출 36,831,400)
- `minimumGoalMargin = null` — 골든에 `OperatingPolicy` 가 없다

### 기준월 결합 (FR-TWIN-007)

- `months[0].startingBalance = currentMonthBasis.monthStartBalance`
- `months[0].cashIn = actualCashIn + expectedCashIn`, `cashOut` 도 같다
- 항등식 `monthStartBalance + actualCashIn - actualCashOut = openingBalance` 성립
- 기준일이 **월중**(`2026-09-05`)인 입력으로 기준월 칸이 `2026-09-01 ~ 2026-09-30` 을 덮는다.
  `2026-09-05 ~ 2026-10-04` 가 **아니다** — §핵심 설계 1 의 회귀 고정. 실제 흐름(월말·다음 달
  초입)을 넣어 라벨만이 아니라 버킷 소속 자체를 검증한다 (리뷰 M-6 정정)
- `balanceAsOf` 당일 날짜의 흐름은 `entries`에서 **제외된다** — `actualCashIn`과 이중 계산되지
  않는다. `monthStartBalance + actualCashIn - actualCashOut = openingBalance`(위 항목)와
  별개로, entries 레벨의 이 회귀는 `sameDayAsBalanceAsOfIsExcludedToAvoidDoubleCounting`이
  고정한다 (OQ-034, 리뷰 H-3 최종 정정 — 1차 "거부" → 2차 "보수적 포함" → 최종 "제외")
- `balanceAsOf` 하루 다음날 흐름은 정상 반영된다 — 제외되는 것은 당일뿐이다

### 두 축 교차 검증 (BR-008 · BE-022 완료 기준)

- `runDaily` 30칸과 `runMonthly` 12칸을 **같은 입력**으로 계산했을 때 일별 30칸의 이벤트 집합이
  월별 기준월·다음 달 칸의 잔여 예상에 그대로 포함된다 (겹치는 것이 정상 — 두 축의 합을 따로
  만들지 않는다)
- 월별 축 마지막 칸의 말일이 `baseMonth+11` 말일이고 `baseDate + 29일 + 12개월` 이 **아니다**
- 월별 12칸에 들어간 `entries` 의 합이 `(balanceAsOf, baseMonth+11 말일]` 구간 입력 합과 같다
  (빠진 흐름도 두 번 센 흐름도 없다). `balanceAsOf` **당일**은 제외되므로 구간은 왼쪽이
  열려 있다 — 닫힌 구간이 아니다 (§핵심 설계 5, 리뷰 M-2·H-3)
- 두 축의 위험 지표 객체가 서로 다른 타입이고 한쪽이 다른 쪽을 덮어쓸 경로가 없다

### 월별 원장 항등식

- 12칸 전부 `startingBalance + cashIn - cashOut = endingBalance`
- 월 `n` 의 `endingBalance` 가 월 `n+1` 의 `startingBalance`
- `netCashFlow = cashIn - cashOut` (`revenue - cost` 가 아니다)
- 정확히 12칸이고 `baseMonth` ~ `baseMonth+11`, 빠진 달이 없다

### 달력 경계

- 연말 경계 — `baseMonth = 2026-12` 이면 12칸이 `2026-12 ~ 2027-11`, `2027-01` 로 정상 넘어간다
- `dayOfMonth = 31` 반복비가 **2월·4월·6월·9월·11월** 에서 각 달 말일에 찍힌다
- 윤년 — 축이 2028-02 를 포함할 때 `dayOfMonth = 29` 가 2/29 에 찍힌다
- `dayOfMonth = 29` 반복비가 평년 2월에 2/28 로 간다 (3/1 로 밀지 않는다)
- `effectiveTo` 가 축 중간에 끝나는 반복비가 그 이후 달에 찍히지 않는다
- `effectiveFrom` 이 축 중간에 시작하는 반복비가 그 이전 달에 찍히지 않는다

### 월별 목표 (BR-007, FR-SIM-009)

- `monthlyGoals = null` → `minimumGoalMargin = null`. **0 이 아니다**
- 월마다 목표가 다른 입력 → `min(월말 잔액 - 그 달 목표)`.
  `최저 월말 잔액 - 평균 목표` 가 **아님**을 두 값이 갈리는 입력으로 고정
- `minimumGoalMargin` 과 일별 `minimumReserveMargin` 이 서로 다른 값으로 각각 유지된다
- `monthlyGoals` 길이 11 또는 13 → 거부

### 위험 지표 경계

- 월말 잔액이 정확히 `0원` → `firstCashGapMonth` 에 잡히지 않는다
- 월말 잔액이 정확히 `minimumReserve` → `firstReserveBreachMonth` 에 잡히지 않는다
- 월말 잔액이 `minimumReserve - 1원` → 위반이다
- 월말 잔액이 음수인 달 → Gap 이면서 **동시에** 위반이고 `reserveBreachMonthCount` 에 포함된다
- 최저 월말 잔액이 여러 달 동률 → 가장 이른 달
- 12개월 안에 미회복 → 해당 `recoveryMonth` 만 `null`, 다른 지표는 값이 있다
- `riskBasis.resolution = MONTHLY`, `limitations` 에 월중 위험 한계 문구가 포함된다

### 결정론 (NFR-001, FR-SIM-002)

- 같은 입력 2회 실행 → 12칸·지표가 완전히 동일
- 입력 `entries` 순서를 뒤집어 넣어도 결과 동일
- `YearMonth.now()`·`LocalDate.now()`·`Instant.now()` 미사용 — `ArchitectureRulesTest`의 기존
  `isNowCall()`이 `java.time` 패키지 전체를 잡으므로 이미 검증된다 (§핵심 설계 4 정정)

### 거부 경로

- `coverageThrough = baseDate + 29일` → **거부** (프로덕션 현재 경로. OQ-031 미결의 증거)
- `monthToDate` 없음 → 거부
- 결합 항등식 불일치 → 거부
- `balanceAsOf` 가 `baseDate` 이후 → 거부
- 동일 `eventId` 중복 → 거부
- `minimumReserve` 음수 → 거부
- `Long.MAX_VALUE` 근처 합산 → overflow 거부
- 거부 시 **부분 결과를 만들지 않는다**

### FIN-I01 입력 경계

- 월별 전개 하한이 **기준월 1일**이다 — `baseDate` 가 월중이어도 그 이전 반복비가 빠지지
  않는다 (리뷰 M-1)
- 월별 전개 상한이 `baseMonth+11` 말일이다 (일별의 `baseDate + 29일` 과 별개)
- 어댑터가 `coverageThrough` 를 실제 채운 범위로 정직하게 선언한다
- `reconciliationStatus = MATCHED` 인 `expectedFlow` 가 월별 축에 없다
- 계좌번호·거래 상대방 실명이 `label`·`eventId`·`sourceType` 을 포함해 어디에도 없다
  (NFR-006). PII 값을 실제로 담은 입력으로 유출 경로가 없음을 직접 증명한다 (리뷰 M-6 정정 —
  이전 테스트는 body 에 PII 필드가 애초에 없어 자기충족적이었다)

### TWIN-05 · SIM-02 계약

- `MonthlyProjection.engineVersion` 이 `SimulationEngine.ENGINE_VERSION` 과 같다 (FR-SIM-015,
  리뷰 H-1)
- `monthlyRisk` 필드 10개(`riskBasis` 포함)가 계약 이름·타입과 일치 (리뷰 H-2 정정 — 이전은
  `riskBasis` 를 빼고 9개로 셌다)
- `monthlyRisk.riskBasis` 가 `from`·`to`·`resolution=MONTHLY`·`limitations` 를 담는다
- `currentMonthBasis` 필드 7개가 계약 이름·타입과 일치
- `minimumGoalMargin` 의 타입이 `number|null` 이고 목표가 없을 때 값이 사라지지 않는다
- 목표가 달마다 다를 때 `minimumGoalMargin` 이 정확히 같은 인덱스의 달과 짝지어진다 —
  잔액이 달마다 달라야 인덱스가 밀렸을 때 다른 값이 나와 구분된다 (리뷰 M-6 정정)
- 금액이 전부 원 단위 정수다 (CLAUDE.md §14)

### 회귀

- `simulation-service` 전체 테스트 통과. 특히 기존 `GoldenBaselineTest` 의 `run()` 경로 단언이
  그대로 남는다 (`run()` 을 고치지 않았음의 증거)
- `python infra/seed/tools/generate_seed.py --verify` 가 `exit 0` — 골든을 고치지 않았음을 확인

## 미결정 사항

### OQ-031 — 12개월 월별 전망 숫자의 출처

이 Spec 은 결정하지 않는다. 결정 전 방침대로 **필수 입력으로 요구하고 없으면 거부**한다
(§2, §7). 결정이 나면 반영 위치는 OQ-031 이 이미 적어 뒀다 —
`docs/api-spec/internal/financial.md` §FIN-I01, `docs/api-spec/endpoints/twin.md` §TWIN-05,
`docs/api-spec/endpoints/sim.md` §SIM-02, `docs/요구사항 정의서.md#work-be-022`, 그리고 **이 Spec**.

**추천은 OQ-031 의 1번**(Financial 이 월별 baseline 전망을 Snapshot 으로 넘긴다)이다.
`1 SimulationRun = 1 Twin Snapshot`(CLAUDE.md §6)과 맞고, FR-TWIN-012 의 계절성·추세 전망이
이미 BE-020(Financial) 업무이기 때문이다. 다만 이 Spec 의 엔진 코어는 **어느 선택지든 그대로
쓸 수 있다** — 전망이 Financial 에서 오든 Simulation 이 전개하든 `entries` + `coverageThrough`
형태로 들어오기만 하면 된다. 그래서 결정을 기다리지 않고 코어를 먼저 만든다.

### `coverageThrough` 를 계약 필드로 올릴 것인가

지금은 엔진 입력의 내부 필드다. OQ-031 이 1번으로 결정되면 `FIN-I01` 응답이 "이 Snapshot 이
어디까지 채워졌는가" 를 직접 말하는 편이 자연스럽다. 계약 필드로 올릴지는 OQ-031 결정과 함께
Financial 담당자와 정한다. **이 Spec 에서 `FIN-I01` 에 필드를 추가하지 않는다.**
