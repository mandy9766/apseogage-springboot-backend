# 지키기형 목표를 월말 누적 잔액에서 월 순현금 유보로 전환

Jira: [S15P21A308-474](https://ssafy.atlassian.net/browse/S15P21A308-474) (BE-047)

작성일: 2026-09-21

근거 Requirement:
- FR-SCN-027 (지키기형은 **기준 월 순현금흐름 × 비율을 그 달의 순현금 유보 목표**로 사용한다 — 2026-09-21 개정)
- FR-SCN-028 (월 순현금흐름이 음수여도 후보를 제외하지 않는다. 제외는 Cash Gap 뿐이다)
- FR-SCN-031 (지키기형 순위 = 미달 합계 → 최저 월말 잔액 → 미달 월 수 — 2026-09-21 신설)
- FR-OPT-010 (Hard Constraint 만족 후보가 없으면 불가능 상태와 충돌 조건을 반환한다)
- BR-007 (분모가 없으면 0으로 추정하지 않는다)
- NFR-002 (골든 데이터 결과는 수작업 정답과 일치한다 — 결정론)

이전 Spec: `docs/specs/2026-09-11-dashboard-goal-metrics.md`(BE-024),
`docs/specs/2026-09-14-be032-operating-policy-and-card-schedule-storage.md`(BE-032),
`docs/specs/2026-09-18-optimization-search-capacity.md`(실측 배경)

관련 OQ: `OQ-031`(월별 전망을 누가 만드는가) — **이 변경으로 지키기형이 그 의존에서 풀린다**(§6)

---

## 배경 — 현금이 넉넉하면 목표가 아무 말도 안 한다

지금 지키기형의 목표선은 이렇다.

```
월말 누적 통장 잔액  ≥  그 달 예상매출 × 비율
```

비교 대상이 **누적 잔액**이라, 통장에 돈이 쌓여 있으면 비율을 아무리 올려도 자동 달성된다.

| 통장 잔액 | 목표선(매출 1,500만의 30%) | 판정 |
|---|---|---|
| 2억 | 450만 | 44배 초과 — 무조건 달성 |
| 2억 | 1,050만 (비율 70%, 최대치) | 19배 초과 — 여전히 달성 |

`reserveRatio` 를 허용 최대치인 0.70 으로 올려도 목표선은 1,050만이다. 2억 앞에서는 어떤 비율도 의미가 없다.

### 실측 — 순위가 통째로 무너진다

2026-09-21, 카드 20장 × 허용월 12개 × 효과 3종(`ONE_TIME` + `SALES_RATE` + `COST_RATE`),
통장 2억, 매출 1,500만/월, 목표 비율 30%로 전수 탐색했다.

```
generated=786,432  evaluated=786,432  rejected=0  state=BEST_IN_REDUCED

[TOP10]  순위   미달합계  미달월수        최저잔액   배치(달: 카드수)
           1       0원       0     198,450,000원   09:2 10:1 11:2 12:1 02:1 04:13
           2       0원       0     198,450,000원   09:2 10:1 11:2 12:1 02:1 04:13
           …      (10등까지 세 기준이 전부 동일)
```

1~10등이 **세 기준 모두 동점**이다. 순위를 가를 신호가 없다.

그 여파가 축소기까지 간다. 미달이 전부 0원이면 쌍별 충돌표
(`SearchSpaceTrimmer`)의 모든 값이 0이 되고, 그러면 "어느 슬롯이 위험한가"를 판단할 근거가
사라져 **동점 깨기(카드 ID·월 오름차순)로만 잘라낸다.**

```
[1등 상세] card_00 ~ card_12 → 전부 2027-04   ← 13장이 한 달에
           card_13            → 2027-02
           card_14~19         → 2026-09 ~ 12
```

사용자에게 **"13개 계획을 4월에 한꺼번에 하세요"**라고 답하는 셈이다. 현금은 남으니 틀린 답은
아니지만 쓸모없는 답이다. 허용오차 밴드에도 78만 개가 전부 들어와 버퍼(10,000) 초과 경고가 떴다.

### 사용자가 기대하는 것은 흐름이다

> "이번 달에 순현금이 1,000만원 남으면 300만원은 남겨두겠다"

이것은 **누적 잔액이 아니라 그 달의 흐름**이다. 2억이 통장에 있든 없든, 이번 달 번 것의 30%는
남기고 싶다는 뜻이다. 지금 규칙은 그 말을 표현하지 못한다.

---

## 목표

1. 지키기형 목표를 **그 달 순현금 유보**로 바꿔, 보유 현금과 무관하게 작동하게 한다
2. 음수(적자) 달에서 **부호가 뒤집히지 않게** 한다
3. 흐름 기준으로 옮기면서 **보유 현금이 순위에서 사라지지 않게** 한다
4. 이미 저장된 시나리오의 점수를 **말없이 바꾸지 않는다**

---

## 구현 범위

### 1. 목표선 계산식 — `MonthlyGoals`

```
baselineNetCashflow[m] ≥ 0  →  target[m] = baselineNetCashflow[m] × reserveRatio
baselineNetCashflow[m] <  0  →  target[m] = baselineNetCashflow[m]
```

**음수에 비율을 곱하지 않는 이유.** 곱하면 목표선이 0 쪽으로 올라가는 게 아니라 **아래로
내려간다.**

```
−200만 × 30% = −60만
→ "−60만까지 허용" → 적자를 60만 더 내도 된다  ← 의미가 거꾸로 선다
```

기준값 자체를 목표로 두면 **적자 유지는 달성, 악화는 미달**이 된다. 1년을 돌리면 이렇다.

| 달 | 기준 순현금 | 목표 | 카드 지출 | 실제 순현금 | 미달 |
|---|---|---|---|---|---|
| 9월 | +500만 | +150만 | −300만 | +200만 | 0원 ✅ |
| 10월 | +500만 | +150만 | −400만 | +100만 | 50만 ⚠️ |
| 11월 | −200만 | −200만 | 0 | −200만 | **0원 ✅** |
| 12월 | −200만 | −200만 | −100만 | −300만 | 100만 ❌ |
| 1월 | −200만 | −200만 | −500만 | −700만 | 500만 ❌❌ |

11월은 **비수기라 원래 적자인데 미달 0원**이다. 12월과 1월은 같은 적자 달에 카드를 놨지만
**덜 쓴 쪽이 덜 미달**이라 순위가 갈린다.

**덤으로 생기는 성질** — 매출을 올리는 나비효과(`SALES_RATE`)를 적자 달에 놓으면 실제
순현금이 기준보다 좋아져 `shortfall = 0` 이 된다. **"비수기에는 돈 쓰는 카드 말고 돈 버는 카드를
놓아라"**가 별도 규칙 없이 이 식에서 나온다.

#### 버린 대안

| 안 | 적자 −200만일 때 | 왜 버렸나 |
|---|---|---|
| `max(0, 기준) × 비율` | 목표 0원 | 비수기에 순현금 0 이상을 요구 → **카드를 절대 못 놓는다** |
| `기준 × (1−비율)` | 목표 −140만 | 적자를 **줄이라**는 요구인데 카드는 돈을 쓰는 것이라 대부분 불가능 |
| **`기준 그대로`** ✅ | 목표 −200만 | 유지는 통과, 악화만 감점 |

### 2. 기준 순현금의 정의 — **잠금 카드를 포함한다**

```
기준 순현금 = Twin 기준 현금흐름
            + 잠금·USER_SELECTED 카드의 효과
            − (자동 배치 대상 카드는 제외)
```

**왜 포함하나.** 잠긴 카드는 사용자가 못 옮긴다. 그걸 빼고 목표를 세우면 **바꿀 수 없는 것
때문에 감점**하게 된다.

3월에 잠긴 인테리어 2,000만이 있다고 하자.

| | 3월 기준 순현금 | 3월 목표 | 결과 |
|---|---|---|---|
| 잠금 제외 | +500만 | +150만 | 이미 확정된 2,000만을 못 본 척 → **3월은 무조건 미달** |
| **잠금 포함** ✅ | −1,500만 | −1,500만 | "이 달은 이미 이렇게 됐다. 더 키우지만 마라" |

자동 배치가 할 일은 **옮길 수 있는 카드를 어디에 놓느냐**이고, 목표선은 그 판단에만 쓰여야 한다.

### 3. 순위 기준 — 최저 잔액을 2순위로

```
지금 : 미달액  →  미달 월수  →  최저 월말 잔액
바꿈 : 미달액  →  최저 월말 잔액  →  미달 월수
```

유보 목표가 흐름 기준이 되면 **통장에 얼마가 있는지가 1순위에서 빠진다.** 그대로 두면 통장
100만인 가게와 2억인 가게가 같은 점수를 받는다 — 2억 때문에 생긴 문제를 고치려다 반대로
**2억인지 100만인지 안 보는** 상태가 된다.

미달액이 같을 때 **현금이 더 두둑하게 남는 배치**가 앞서도록 잔액을 2순위로 올린다. "얼마나
자주 미달인가"(월 수)보다 "얼마나 위험한가"(잔액)가 먼저다.

사전식이며 가중합이 아니다. 1단계 기준(미달액)에만 허용오차 밴딩 5%를 적용하는 규칙은 그대로다.

### 4. `storeReserveWish` 를 흐름 목표에서 뺀다

지금은 `max(storeReserveWish, 매출 × 비율)` 로 하한을 하나 더 끼고 있다.

```java
Money target = storeReserveWish.isLessThan(revenueTargetMoney) ? revenueTargetMoney : storeReserveWish;
```

희망 잔액은 **잔액**, 새 목표는 **흐름**이다. 단위가 다른 둘을 `max` 로 묶으면
"희망 잔액 1,000만" 이 "매달 순현금 1,000만 이상" 이 돼 버린다.

→ 흐름 목표에서 뺀다. 희망 잔액은 잔액 지표(최저 잔액·Cash Gap 안내)로만 남는다.

### 5. 계약 리터럴과 버전

| 항목 | V6 (기존) | V7 (신규) |
|---|---|---|
| `basis` | `BASELINE_REVENUE` | `BASELINE_NET_CASHFLOW` |
| `targetMetric` | `MONTH_END_CASH_BALANCE` | `MONTH_NET_CASHFLOW` |
| `policyVersion` | `V6_20260908` | `V7_20260921` |
| `reserveRatio` 범위 | 0.10~0.70 | **그대로** |
| `MAX_REVENUE` | 비율 항 없음 | **안 건드림** |

두 리터럴은 `scenario_version_operating_policy_ck` CHECK 제약에 박혀 있어 **Flyway
마이그레이션이 따라온다.** `OperatingPolicy` 의 compact 생성자도 리터럴을 고정 검사하므로 같이 푼다.

**버전별 조합을 섞을 수 없다.** `V7` + `BASELINE_REVENUE` 같은 조합은 거부한다.

### 6. `V6` 저장분은 옛 규칙으로 계산한다

**이게 이 작업에서 제일 조심할 곳이다.** 버전을 안 올리면 사용자가 이미 승인한 계획의 점수가
말없이 바뀐다.

```
policyVersion = V6_20260908  →  월말 누적 잔액 vs 매출 × 비율   (옛 규칙)
policyVersion = V7_20260921  →  월 순현금       vs 기준 순현금 × 비율
```

엔진이 두 규칙을 다 아는 것은 부담이지만, **기존 결과를 재현할 수 있어야 한다**는 요구
(`NFR-002` 골든 회귀, 저장된 `optimization_run`·`simulation_result` 조회)가 더 무겁다.

### 7. OQ-031 의존이 풀린다 — 이 변경의 가장 큰 실익

현재 `MonthlyGoals.of` 는 `baselineRevenue` 가 없으면 **목표를 아예 만들지 않는다.**

```java
// KEEP_RESERVE — baselineRevenue 는 필수 입력이다. 없으면 추정하지 않고 null 을 반환한다.
if (baselineRevenue == null || baselineRevenue.size() != 12) {
    return null;
}
```

그 전망은 `OQ-031` 결정대로 **Financial(FIN-I01)이 만들기로 했으나 아직 주지 않는다.** 그래서
프로덕션에서 지키기형은 모든 후보가 `goalEvaluable=false` 가 되고 결과가 **항상 `INFEASIBLE`**
이다 — CARD-06 자동 배치가 사실상 아무 답도 못 내는 상태다.

**순현금은 우리가 이미 갖고 있다.** Twin 스냅샷의 현금흐름에서 엔진이
`Month.cashIn − cashOut` 으로 바로 계산한다. 남의 서비스를 기다릴 필요가 없다.

> 이 전환으로 **CARD-06 이 실제로 동작하기 시작한다.**

`BR-007`(0으로 추정하지 않는다)은 그대로 지킨다 — 순현금은 추정이 아니라 우리가 가진
현금흐름에서 나온 값이다.

---

## 제외 범위

- **`MAX_REVENUE`.** 비율 항이 없어 영향이 없다. `targetBalance = 0` 으로 둔다
  (V6 에서 `storeReserveWish` 를 쓰던 자리를 비운다)
- **Cash Gap(0원 방어).** Hard Constraint 는 월말 잔액 < 0원 고정 그대로다(`OQ-042` `RESOLVED`).
  유보 목표 미달은 `TARGET_SHORTFALL` 이고 후보를 제외하지 않는다
- **탐색공간 축소(`SearchSpaceTrimmer`).** 미달 금액을 원 단위로 받아 쓸 뿐이라 **코드가 그대로
  돈다.** 목표 정의가 바뀌면 숫자만 달라진다
- **FE-013 화면 문구.** "월말 보유 목표" 표현을 바꿔야 하지만 박상은 담당이라 별도 협의
- **큰 투자가 항상 미달인 것 / 분할 납부 편향.** §위험 ②③ 으로 수용한다

---

## 핵심 설계

### 결정론 (NFR-002)

계산식이 바뀌어도 결정론은 그대로다 — 입력이 같으면 기준 순현금이 같고, 목표도 같다.
**골든 데이터셋은 전면 재작성한다.** `NFR-002` 가 "수작업 정답과 일치"를 요구하므로 정답지를
새 규칙으로 다시 만들어야 한다. 기존 정답지는 V6 회귀용으로 남긴다(§6).

### 두 층은 그대로 분리돼 있다

```
월말 잔액 < 0원   →  후보 탈락 (Hard Constraint, 계산에서 제외)
유보 목표 미달     →  탈락 아님. 순위에서 밀릴 뿐 (TARGET_SHORTFALL)
```

`FR-SCN-028` 1항("월 순현금흐름이 음수여도 보유 현금으로 감당하면 무조건 제외하지 않는다")은
**제외에 관한 조항**이다. 흐름 기준으로 목표를 매겨도 탈락시키지 않으므로 충돌하지 않는다 —
요구사항 문구에 이 해석을 명시했다.

### 유보 목표를 현금흐름에 넣지 않는다

`FR-SCN-028` 2항("매월 저축 출금으로 중복 처리하지 않는다")은 그대로다. 목표는 **비교선**이지
실제로 빠져나가는 돈이 아니다. 매달 30%를 차감하면 12개월에 없는 돈이 빠져나간다.

---

## 계약 변경

| 문서 | 내용 | 상태 |
|---|---|---|
| `docs/requirements/FR-SCN.md` | FR-SCN-027 개정 · FR-SCN-028 개정 · **FR-SCN-031 신설** | ✅ 반영 |
| `docs/requirements/README.md` | FR-SCN 27→28, 합계 292→293 | ✅ 반영 |
| `docs/api-spec/prototype-v6.md` | OperatingPolicy 리터럴 · GoalEvaluation 필드 · **§3-1 계산식** 신설 | ✅ 반영 |
| `docs/api-spec/endpoints/card.md` | CARD-06 §4 평가 규칙 · 희망 잔액 문단 · 검증 항목 3줄 | ✅ 반영 |
| `docs/ERD.sql` · Flyway | `scenario_version_operating_policy_ck` CHECK 리터럴 | ⬜ 미착수 |
| `docs/FRONTEND_PROTOTYPE_CONTRACT.md` · FE-013 | 화면 문구 | ⬜ 박상은 협의 |

**신설 응답 필드 2개** — `monthly[].baselineNetCashflow`(목표선 분모, 음수 가능),
`monthly[].netCashflow`(계획 반영 후 그 달 순현금, 미달 판정 대상).

---

## 검증 (2026-09-21 구현·통과)

### 계산식

- [x] 기준 순현금 ≥ 0 인 달의 목표가 `기준 × reserveRatio` 다 (`MonthlyGoalsTest.v7PositiveMonthMultipliesByRatio`)
- [x] **기준 순현금 < 0 인 달의 목표가 기준값 그대로다** — 비율을 곱하지 않는다 (`v7NegativeMonthKeepsRawValue`)
- [x] 목표가 흐름 기준(V7)일 때 미달 판정 대상이 `netCashflow`이지 `endingBalance`가 아니다
      (`GoalEvaluationTest.shortfallComparesNetCashflowNotEndingBalance` — 누적 잔액이 목표를
      훌쩍 넘겨도 그 달 순현금흐름이 미달이면 `shortfall > 0`)
- [ ] 적자 달에 `SALES_RATE` 카드를 놓아 실제 순현금이 기준보다 좋아지면 `shortfall = 0` —
      계산식은 검증했으나(음수 목표 = 기준값) `CardEffectExpander`의 `SALES_RATE` 전개와
      결합한 통합 테스트는 별도로 작성하지 않았다. 후속 과제.
- [x] `storeReserveWish` 가 흐름 목표에 섞이지 않는다 (`v7DoesNotMixStoreReserveWish`)
- [x] `MAX_REVENUE` 의 `targetBalance` 가 0 이다 (`v7MaxRevenueTargetIsZero`)

### 기준 순현금

- [x] 잠금·`USER_SELECTED` 카드의 효과가 기준에 **반영된다** — 자동 배치 카드는 뺀다
      (`OptimizationJobExecutorTest.v7BaselineReflectsLockedCardBurden` — 잠금 카드로 이미
      붐빈 달보다 깨끗한 달이 낫거나 같음을 종단으로 확인)
- [x] `baselineRevenue` 가 `null` 이어도 목표가 만들어진다 (**OQ-031 무관하게 동작**,
      `v7RanksWithoutBaselineRevenue`)

### 순위

- [x] 미달 합계가 같은 두 후보는 **최저 월말 잔액이 큰 쪽**이 앞선다
      (`LexicographicRankingTest.toleranceBandPrefersHigherCashBufferWithinBand`)
- [x] 미달 합계·최저 잔액이 같으면 미달 월 수가 적은 쪽이 앞선다
      (`toleranceBandFallsBackToShortfallMonthCountWhenBufferTies`)
- [x] 허용오차 밴딩 5% 가 1단계 기준에만 걸린다 (기존 회귀 그대로 통과)

### 버전 분기

- [x] `V6_20260908` 저장분이 옛 규칙으로 계산돼 **기존 결과가 재현된다**
      (`MonthlyGoalsTest.v6IgnoresBaselineNetCashflowEvenIfPresent`,
      `SimulationStorageMigrationTest.v6PolicyStillAcceptedAfterV29`)
- [x] `V7_20260921` + `BASELINE_REVENUE` 같은 섞인 조합이 거부된다 — Java 레벨
      (`OperatingPolicyTest` mixed-literal 테스트 4개) · DB CHECK 레벨
      (`SimulationStorageMigrationTest.rejectsMixedV6V7Literals`)
- [x] 기존 `scenario_version` 행이 마이그레이션 후에도 읽힌다
      (`upgradesWithoutRewritingLegacyDataOrV1Checksum` — V29 포함 28개 마이그레이션 후 V1 체크섬 불변)

### 제외 규칙

- [x] 월 순현금흐름이 음수인 후보가 **제외되지 않는다** — Cash Gap 판정은 V7 에서도
      `endingBalance` 기준 그대로다 (`hardConstraintStaysEndingBalanceBasedEvenInV7`)
- [x] 유보 목표 미달이 `TARGET_SHORTFALL` 이지 `INFEASIBLE` 이 아니다
      (`shortfallComparesNetCashflowNotEndingBalance`)

### 회귀

- [ ] **골든 데이터셋 재작성.** 손대지 않았다 — §위험 ⑥에서 이미 별도 병목으로 분리했다.
      기존 V6 골든 정답지는 그대로 유지되고(§버전 분기 항목들이 이를 확인), V7 전용 골든은
      아직 없다
- [x] simulation-service 전체 회귀 — **1,904건 통과**(실패 0, skip 2 = 수동 측정 도구),
      새로 추가한 테스트 24개 포함
- [ ] 2026-09-18 최대 부하 fixture(카드 20장 × 12개월, 통장 2억)를 V7 정책으로 다시 돌려
      1~10등이 갈리는지 재확인 — 인프라(`OptimizationMaxLoadTest`)는 이미 있고 정책 리터럴만
      바꾸면 되는 낮은 비용의 후속 검증이지만 이번 구현에서는 돌리지 않았다

---

## 구현 범위 (2026-09-21 완료)

| 파일 | 변경 |
|---|---|
| `OperatingPolicy.java` | V7 리터럴 3종, `isNetCashflowGoal()`, 버전 혼용 거부 |
| `MonthlyGoals.java` | `baselineNetCashflow` 필드, V7 계산식(§1) |
| `GoalEvaluation.java` | `targetMetric` 필드, `MonthlyGoal.baselineNetCashflow`/`netCashflow`,
  V6/V7 비교 대상 분기. `minimumGoalMargin` 을 `MonthlyRisk` 인용 대신 직접 재계산으로
  바꿨다 — `SimulationEngine`/`MonthlyProjectionInput` 코어는 건드리지 않는다(§핵심설계) |
| `LexicographicRanking.java` | KEEP_RESERVE 순위 2·3단계 교체(§3) |
| `CardMonthScorer.java`·`CandidateEvaluator.java` | `baselineNetCashflow` 파라미터 추가 |
| `AutoPlacementSearch.Input`·`SearchSpaceTrimmer.Input` | `baselineNetCashflow` 필드 추가 |
| `OptimizationJobExecutor.java` | `computeBaselineNetCashflow`(신규, Twin+고정카드 → 순현금흐름
  12칸) · `splitFixedCards`(신규) · `evaluateWinner`가 독립적으로 같은 값을 재계산(§2) |
| `SimulationJobWorker.java`·`OperatingProfileService.java`·`ScenarioPreviewService.java` | 각자
  맥락에 맞는 baselineNetCashflow 공급(탐색 맥락은 Twin+고정, 그 외는 Twin-only) + 응답 JSON에
  `baselineNetCashflow`/`netCashflow` 필드 추가 |
| `OperatingProfileController.MonthlyGoalDto` | 응답 DTO에 두 필드 추가(Swagger 문서 포함) |
| `CardOpenApiCustomizer.java`(gateway-api) | `CardOperatingPolicy` Swagger enum 에 V7 리터럴 추가 |
| `V29__keep_reserve_net_cashflow_policy.sql` | CHECK 제약을 V6 OR V7 로 확장 |
| `docs/ERD.sql` | 위 마이그레이션 반영 |

### 손대지 않은 것 (의도적)

- `SimulationEngine`·`MonthlyProjectionInput`·`MonthlyRisk` — 코어 엔진은 그대로다.
  `GoalEvaluation.minimumGoalMargin` 을 독립 재계산으로 바꿔 우회했다(§핵심설계 참조).
  `MonthlyRisk.minimumGoalMargin`(SIM-02/TWIN-05 계약의 별도 필드)은 V7 에서도 여전히
  `endingBalance` 기준이다 — Hard Constraint(Cash Gap)와 같은 축이라 문제가 되지 않는다
- FE-013 화면 문구 — 박상은 담당, 별도 협의
- 골든 데이터셋 재작성 — §회귀 참조

---

## 위험

**① 목표선이 달마다 요동친다.** 매출이 ±10% 흔들리면 순현금은 ±30% 흔들린다 — 고정비가 고정이라
차액의 변동이 증폭된다. 목표선도 105만~195만으로 움직여 "이 달은 왜 목표가 낮지?"를 사용자가
이해하기 어렵다. **완화하지 않는다** — 평균으로 평탄화하면 "이번 달 번 것의 30%"라는 사용자의
말과 어긋난다. 화면에서 그 달 기준 순현금을 함께 보여주는 것으로 설명한다.

**② 큰 투자는 어느 달에 놓아도 미달이다.** 인테리어 3,000만 vs 월 순현금 500만이면 12개월
전부 미달이라 화면이 온통 빨간불이 된다. **수용한다** — 실제로 그 달 현금흐름이 나빠지는 게
맞고 숨기면 거짓말이다. 다만 "어디에 놔도 미달"일 때 **불가능이라고 말하지 않는다**
(`FR-OPT-010` 은 "왜 불가능한지"를 요구하지, 계산 거부를 요구하지 않는다).

**③ 분할 납부가 구조적으로 유리해진다.** 3,000만 일시불(그 달 −3,000만)보다 6개월 분할(매달
−500만)이 항상 이긴다. 이자가 붙어 총액이 더 비싸도 그렇다. **수용한다** — 현금흐름 관점에서는
분할이 실제로 안전하다. 총 비용은 순위가 아니라 **별도 표시**로 알린다.

**④ 1년 누적 관점이 약해진다.** 매달 아슬아슬하게 목표를 지켜도 통장은 안 쌓이고, 한 달 크게
쓰고 나머지 잘 벌면 연말 통장은 두둑한데 그 한 달 때문에 크게 깎인다. §3(잔액을 2순위로)이
상당 부분 완화하지만 완전히 없애지는 못한다.

**⑤ 엔진이 두 규칙을 안다.** V6/V7 분기가 `MonthlyGoals`·`GoalEvaluation` 양쪽에 생긴다.
분기를 한 곳(`MonthlyGoals.of`)에 모으고 나머지는 계산된 목표만 받게 해 확산을 막는다.

**⑥ 골든 데이터셋 재작성이 병목이다.** 수작업 정답지를 새 규칙으로 다시 만들어야 하고, 그동안
`NFR-002` 회귀가 비어 있는 구간이 생긴다. V6 정답지를 남겨 두어 최소한 옛 경로는 계속 검증한다.
