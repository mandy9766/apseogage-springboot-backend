# 확정된 비용으로 예상 비용·순현금흐름을 보여주고, 한국어 접미사에 막힌 분류를 푼다

작성일: 2026-09-21

근거 Requirement:
- FR-NORM-009 (분류하지 못한 거래는 미분류로 보존 — 임의 분류하거나 숨기지 않는다)
- FR-NORM-005 (임대료·급여·대출/리스·공과금·구독·식자재 후보를 제시해야 한다)
- FR-TWIN-008 (3개월 미만 자료에서 확정 표현 금지 — 불완전함을 감추지 않는다)

관련 API:
- TWIN-05 부분 기본 예상 (`baseline?include=monthly`) — 기존 필드에 값이 채워진다. 스키마 불변

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-21-baseline-complete-months.md`
- `docs/specs/2026-09-21-classification-coverage-completion.md`

요구사항과 차이:
- 없음

API 변경 여부:
- **없음** (응답 필드 그대로. `netCashFlow` 가 항상 `null` 이던 것이 값을 갖는다)

Event Contract 변경 여부:
- 없음

DB 변경 여부:
- 없음

---

## 1. A — 한국어 접미사에 막힌 분류 (67건)

### 증상

운영 business 2 의 남은 미분류를 전수 조사했다. **67건이 같은 원인이다.**

| 건수 | 적요 | 목록에 있는 단어 | 왜 못 잡나 |
|---|---|---|---|
| 51 | `현금매출 입금` | `매출` | 앞에 `금` 이 붙음 |
| 11 | `임대료 이체` | `임대` | 뒤에 `료` 가 붙음 |
| 4 | `예금이자` | `이자` | 앞에 `금` 이 붙음 |
| 1 | `주방설비 구매` | `설비` | 앞에 `방` 이 붙음 |

### 원인

`GeneralClassificationPolicy.keywords` 가 영어식 단어 경계를 쓴다.

```java
Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(word) + "(?![\\p{L}\\p{N}])")
```

**한국어는 조사·접미사가 붙어 나온다.** `임대료`·`현금매출`·`예금이자` 가 전부 그렇다.
영어에서는 `rent` 와 `rental` 을 구분해야 하지만, 한국어 적요에서 `임대료` 는
`임대` 의 다른 말이 아니라 **바로 그것**이다.

AI 는 이 단어들을 다 맞춘다 (2026-09-21 실측: `임대`→FIXED_OPEX 0.9, `매출`→SALES 0.95,
`이자`→FINANCE_INCOME 0.9). **단어를 못 뽑아서 부르지 못할 뿐이다.**

### 결정 — `contains` 로 바꾼다

경계 조건을 없애고 포함 여부만 본다.

**오탐 검토.** 현재 어휘 46개 중 다른 뜻으로 쓰일 여지가 있는 짧은 말은 `수도`·`가스`·`통신`·
`장비`·`기계`·`정산`·`원금` 정도다. 운영 적요 전수(13종)에 그런 오탐은 없다.
그리고 **오탐이 나도 확정되지 않는다** — 규칙이 후보를 좁힐 뿐이고 AI 도 `user_confirmed=false`
로 제안만 남긴다. 사용자가 확인 화면에서 바로잡을 수 있다 (FR-NORM-008).

거꾸로 지금은 **미탐이 67건**이다. 못 잡아서 미분류로 두는 쪽이 더 나쁘다.

### 채택하지 않은 대안

| 대안 | 기각 사유 |
|---|---|
| 어휘를 계속 늘린다 (`임대료`·`현금매출`·`예금이자`…) | 조합이 끝이 없다. `임대료·임대비·임차료…` 를 전부 넣어야 한다 |
| 형태소 분석기 도입 | 신규 의존성. 이 문제에 비해 과하다 |
| 접미사 화이트리스트 (`료`·`비`·`금`) | 규칙이 또 하나 늘고 여전히 앞쪽 접두사를 못 잡는다 |

## 2. B — 예상 비용·순현금흐름이 항상 "자료 부족"

### 증상

12개월 예상 표에서 **예상 매출만 나오고 예상 비용·예상 순현금흐름은 12행 전부 "자료 부족"** 이다.

### 원인 — 셋이 겹쳐 있다

**① `costCoverage`·`revenueCoverage` 가 하드코딩이다.**
`BaselineInputReader:80` 이 `Coverage.INCOMPLETE` 를 그대로 넘긴다.

```java
actual, scheduled, Coverage.INCOMPLETE, Coverage.INCOMPLETE, Coverage.INCOMPLETE,
//                 revenueCoverage     costCoverage         cashCoverage
```

`BaselineAssembler:43` 이 그 둘을 보고 `costsComplete` 를 정하므로 **구조적으로 항상 false** 이고,
`Long cost = costsComplete ? 합계 : null` 이 항상 `null` 이다.
`completeCashMonths` 와 같은 자리에서 같은 이유로 비어 있던 값이다.

**② `netCashFlow` 를 `null` 로 박아서 내려준다.**
`TwinViewService:85` 가 응답을 만들 때 `"netCashFlow", null` 이다. 계산 결과가 있어도 버린다.
`MonthlyBaseline` 레코드에 그 필드 자체가 없다.

**③ 확정된 비용이 2건뿐이다.** 운영 business 2 의 반복 비용 2건, 승인 가정 0건, 정산 가정 0건.

### 결정 — "계산 가능" 과 "완전" 을 분리한다

> 사용자 결정 (2026-09-21): 확정된 것만으로 보여주고, 항목이 추가되면 반영한다.
> 단 **빠진 비용이 있을 수 있다는 것을 화면에 같이 표시한다.**

`costsComplete` 하나로 "계산할 수 있는가" 와 "전부 아는가" 를 겸하던 것을 둘로 나눈다.

| 개념 | 뜻 | 쓰임 |
|---|---|---|
| **계산 가능** | 쓸 수 있는 비용 항목이 하나라도 있다 | 금액을 계산할지 |
| **완전** | 출처가 완전성을 진술했고 버려진 항목이 없다 | `dataStatus` 에 싣는다 |

- 쓸 수 있는 항목 = 운영성 분류 + 그 달 전체를 덮음 + 출처가 `USER_APPROVED` / `CONFIRMED_RECURRING`
- **하나도 없으면 `null` 을 유지한다.** 항목이 0건인데 `0원` 을 쓰면 "비용이 없다" 는 거짓이 된다
- `dataStatus.cost` 는 완전할 때만 `AVAILABLE`. 불완전하면 `INCOMPLETE` 로 남겨 화면이 경고를 띄운다

**왜 이렇게 하나.** 비용이 적게 잡히면 순현금흐름이 실제보다 좋게 나온다.
이 서비스는 "언제 돈이 부족한가" 를 계산하므로 **위험을 감추는 방향**이다.
숫자를 보여주되 불완전 표시를 반드시 함께 남긴다 (FR-TWIN-008).

### 채택하지 않은 대안

| 대안 | 기각 사유 |
|---|---|
| `costCoverage` 를 `AVAILABLE` 로 바꾼다 | "전부 안다" 는 거짓 진술이 된다. 화면이 경고를 못 띄운다 |
| 사용자가 "비용 확인 끝" 을 눌러야만 계산 | 정확하나 누르기 전까지 시연에서 아무것도 안 나온다 |
| 항목이 0건이어도 `0원` 으로 계산 | "비용 0원" 은 명백한 거짓이다 |

### `cashCoverage` 는 이번에 건드리지 않는다

`cashCoverage` 도 같은 자리에서 하드코딩돼 있으나 월말 잔액(`endingBalance`)·잔여 현금과 엮여 있다.
`netCashFlow`(= 예상 매출 − 예상 비용) 와는 다른 축이므로 이번 범위에서 분리한다 — §6.

## 3. 구현 범위

| 파일 | 변경 |
|---|---|
| `transaction/domain/GeneralClassificationPolicy.java` | `keywords` 를 `contains` 로 |
| `twin/domain/BaselineProjection.java` | `MonthlyBaseline` 에 `netCashFlow` 추가 |
| `twin/domain/BaselineAssembler.java` | 계산 가능/완전 분리, `netCashFlow` 계산 |
| `twin/application/TwinViewService.java` | `"netCashFlow", null` 을 실제 값으로 |

새 클래스·테이블·설정 항목·Migration 을 만들지 않는다.

## 4. 영향 범위

| 구분 | 영향 |
|---|---|
| 서비스 | financial-service 만 |
| 무영향 | Gateway / Auth / Simulation / AI / Notification |
| **시뮬레이션** | **무영향.** simulation-service 는 `availableCash`·`remainingFixedCost`·`taxReserve` 를 쓰지 않고 `currentCashBalance` 에서 출발한다 (검색 0건 확인) |
| API 계약 · DB · Kafka · 인프라 | 변경 없음 |
| 화면 | 12개월 예상 표의 비용·순현금흐름 열, 미분류 67건 감소 |

## 5. 검증

**이번 작업에서는 테스트를 실행하지 않았다** — 사용자 지시(2026-09-21). 컴파일만 확인했다.
아래는 머지 전에 반드시 실행해야 할 목록이다.

```bash
./gradlew :financial-service:test --tests "*Baseline*" --tests "*Classification*" --console=plain
cd frontend && npm run typecheck && npm test
```

**오탐 확인이 특히 필요하다.** `contains` 전환은 기존 골든 데이터셋의 분류 결과를 바꿀 수 있다.

## 6. 남는 문제

1. **`cashCoverage` 하드코딩** — 월말 잔액·잔여 현금이 여전히 비어 있다.
2. **`remainingFixedCost` · `taxReserve` · `availableCash`** — `BaselineAssembler:117` 이 `null` 세 개를
   박아 넘긴다. **계산 로직 자체가 없다.** 특히 `availableCash`("지금 쓸 수 있는 돈")는 이 서비스가
   파는 값에 가장 가깝다. 시뮬레이션에는 영향이 없어 이번 범위에서 뺐다.
3. **`교육용 테스트 거래` 3건** — 시드 데이터. 분류 규칙이 아니라 시드에서 정리할 일.
