# 반복 거래 탐지와 분류 확인

작성일: 2026-09-09

- 담당자: 박상은
- Jira: [S15P21A308-244](https://ssafy.atlassian.net/browse/S15P21A308-244) (`AI-001`) · [S15P21A308-237](https://ssafy.atlassian.net/browse/S15P21A308-237) (`BE-012`) · Sprint 3
- 근거 Requirement: FR-NORM-001, FR-NORM-002, FR-NORM-003, FR-NORM-004, FR-NORM-005, FR-NORM-006, FR-NORM-007, FR-NORM-008, FR-NORM-009, FR-NORM-010, FR-NORM-011, FR-NORM-012, FR-NORM-013, FR-TWIN-021, FR-REC-001, FR-REC-006 / BR-004, BR-029, BR-043
- 관련 API: [REC-01](../api-spec/endpoints/rec.md) · [REC-02](../api-spec/endpoints/rec.md) · [REC-03](../api-spec/endpoints/rec.md) · [TX-02](../api-spec/endpoints/tx.md) · [TX-03](../api-spec/endpoints/tx.md) · [TX-04](../api-spec/endpoints/tx.md)
- 관련 Event: 없음 (2026-09-09 확인 완료 — §Event 영향)
- 이전 Spec: 없음
- 요구사항과 차이: 없음. `AI-001` 의 `기술·연동` 표기를 `Python Service` → `Financial Service` 로 정정해 이 Spec 의 Financial(Java) 전제와 일치시켰다 (`요구사항 정의서.md` 1656행). 근거는 §핵심 설계 1. 업무 코드 `AI-001` 과 `Part: AI` 는 `AI-002`·`AI-007` 의 선행 참조 때문에 그대로 둔다.
- API 변경 여부: 있음(완료). `REC-01` 은 커밋 `e37a14a` 에서 보완하고 2026-09-09 구현 결과에 맞춰 `reviewReason` 을 더했다. `REC-02`·`REC-03` 은 2026-09-09 확인으로 확정했다. 상태는 모두 `REVIEW` 를 유지한다.
- Event Contract 변경 여부: 없음

## 목표

거래 원본에서 **반복 후보를 결정론적으로 탐지**하고, 사용자가 **확인·수정·제외**해 Financial Twin 기준선에 반영되게 한다. 카테고리 판정은 Rule 이 1차로 하고, 판정하지 못한 것은 `UNCLASSIFIED` 로 보존한다.

`AI-001` 과 `BE-012` 를 한 Spec 으로 쓰는 이유는 근거 요구사항 15개가 겹치고(차이는 `FR-NORM-013` 하나), 같은 테이블을 다루며, 탐지 결과의 끝단 검증이 확인 API 없이는 불가능하기 때문이다 ([SDD 가이드](../SDD%20가이드.md) §8).

## 구현 범위

**① 반복성 탐지 (`AI-001`)**

- 거래일·금액·상대방·적요·주기로 반복 후보 생성 (`FR-NORM-004`)
- 주기 `MONTHLY` / `WEEKLY` / `BUSINESS_DAY`, 평균 금액, 금액 편차, 발생 횟수, 근거 거래, 다음 예상 발생일 산출
- 급여성 반복 **수취인 수**를 후보로 제시. 직원 수로 확정하지 않는다 (`FR-NORM-007`)
- 같은 입력이면 같은 후보·같은 값이 나오는 **결정론** 보장

**② Rule 카테고리 1차 판정 (`AI-001`)**

- 상대방 정규화명·적요 키워드·방향으로 `RENT` `PAYROLL` `LOAN` `LEASE` `UTILITY` `SUBSCRIPTION` `SUPPLY` 판정 (`FR-NORM-005`)
- 판정하지 못하면 `UNCLASSIFIED`. `OTHER` 로 내리지 않는다 (`FR-NORM-009`)
- `classificationSource = MERCHANT_RULE`, `categoryConfidence`, `categoryReason` 산출

**③ 확인·수정·제외 API (`BE-012`)**

- `REC-01` 후보 목록 조회 (상태 필터·페이지네이션)
- `REC-02` 단건 확인·수정·제외, `REC-03` 일괄 확정 (`Idempotency-Key`)
- `TX-02` 거래 분류 변경·분석 제외, 적용 범위 선택 (`FR-NORM-010`)
- `TX-03` 분류 규칙 목록, `TX-04` 규칙 되돌리기
- 사용자 확정 분류를 Rule·AI 판정보다 우선 적용 (`FR-NORM-008`, `BR-004`)
- 미분류·낮은 신뢰도 거래 우선 노출 (`FR-NORM-013`)

**④ 반복비 / 일회성 구분 (`BE-012`)**

- 일회성으로 확정한 지출을 다음 기간 반복 기준선에서 제외 (`BR-029`, `FR-NORM-012`)
- **과거 거래 자체는 보존한다.** 삭제·숨김이 아니다

## 제외 범위

- **AI 카테고리 추정** — `classificationSource = AI_INTERPRETED` 는 [`AI-007`](https://ssafy.atlassian.net/browse/S15P21A308-320)(Medium) 범위다. 이번에 LLM 을 쓰지 않는다
- **화면** — `FE-006` (`ClassifyModal`·`TwinReport`). [프론트엔드 화면 구현 계약](../FRONTEND_PROTOTYPE_CONTRACT.md) 참조
- **Twin 생성·재생성** — `TWIN-01` 범위. 이 Spec 은 후보 확정까지만 다룬다
- **거래 수집·정규화** — `BE-005`(증분 동기화)·`BE-007`(POS Import)·`BE-013`(CashFlowEvent 정규화)이 선행이다
- **반복 유입 탐지** — `REC` 는 **유출(`direction = OUT`) 반복만** 다룬다. `FR-NORM-005` 가 제시하는 6개가 전부 유출이고 반복 유입 탐지를 요구하는 요구사항이 없다 (`docs/requirements/` 전체 확인). `CLAUDE.md` §8 최소 변경에 따라 요구사항이 요구하지 않는 범위를 만들지 않는다.
  Twin 의 `recurringInflows` 는 비지 않는다 — 정산 유입은 대사 경로(`source: FINANCIAL_DATA`)가 채우고 `REC` 책임이 아니다 (`TWIN-02`). `recurring_pattern.direction` 컬럼은 유지하므로, 비정산 반복 유입(임대 수입·정기 납품 대금 등)을 요구하는 요구사항이 생기면 스키마 변경 없이 확장할 수 있다.
- **DB Migration 작성** — §DB 영향의 컬럼 부족을 기록만 한다. 스키마 변경은 소유자 합의 후 별도 작업
- **`REC-02`·`REC-03` 계약 확정** — 2026-09-09 확인으로 완료. §API 영향
- Jira 상태 변경·브랜치 조작·푸시·MR 생성

## 핵심 설계

### 1. 구현 위치는 Financial 이다

`AI-001` 의 표기는 `Python Service` 였으나 아래 근거로 **Financial(Java)** 에 둔다. 2026-09-09 `요구사항 정의서.md` 1656행을 `Financial Service` 로 정정했다. 업무 코드와 `Part: AI` 는 `AI-002`·`AI-007` 의 선행 참조 때문에 유지한다.

| 근거 | 확인 |
| --- | --- |
| `architecture-guard` 책임 귀속표에서 **정규화·Deterministic 탐지는 Financial**. AI 행에는 패턴 탐지가 없다 | 하네스 Skill |
| `recurring_pattern`·`recurring_pattern_event`·`classification_rule` 이 `financial` 스키마 | `ERD.sql`, `schema-ownership.md` |
| Flyway 마이그레이션이 `backend/financial-service` 에 있다 | `db/migration/` |
| `ai-service` 에 DB 드라이버가 없다. `CLAUDE.md` §6 상 AI 는 DB 계정도 없다 | `pyproject.toml` |
| `financial/pattern/{domain,application,infrastructure,presentation}` 골격이 이미 있다 | `.gitkeep` |
| 티켓의 `관련 API 범주: TX, TWIN, DASH` 가 전부 Financial 소유 | Jira |
| `FR-NORM-004` 가 **재현 가능성**을 인수 기준으로 요구한다. LLM 이 필요하지 않다 | `FR-NORM.md` |

### 2. 4층 분리 — 숫자 판정은 Backend, 의미 해석은 AI

```text
① 반복성 탐지    Financial 결정론   detectionConfidence · frequency · averageAmount   AI-001
② Rule 카테고리  Financial 결정론   classificationSource = MERCHANT_RULE              AI-001
③ AI 의미 판정   AI Service         classificationSource = AI_INTERPRETED             AI-007
④ 사용자 확정    Financial API      classificationSource = USER_INPUT                 BE-012
```

우선순위는 `④ > ② > ③` 이다 (`FR-NORM-008`, `BR-004`). `BR-043` 이 *"금액·평소 범위·발생 시점은 Rule 또는 분석 결과로 계산하고 AI 설명과 구분한다"* 를 요구하므로 **AI 는 `suggestedCategory` 만 제안하고 `averageAmount`·`frequency` 를 만들지 않는다** (`CLAUDE.md` §7).

`AI-007`(Medium)이 없어도 ①②만으로 `REC-01` 이 성립한다. Rule 이 못 잡으면 `UNCLASSIFIED` 가 정상 상태다 (`FR-NORM-009`). **Highest 기능이 Medium 기능에 의존하지 않는다.**

### 3. 결정론 보장 (`FR-NORM-004`)

`scenario/engine/domain` 을 레퍼런스로 삼는다. 탐지 도메인은 순수 계산으로 유지한다.

- 계산 경로에 `HashMap` 등 순회 순서가 보장되지 않는 자료구조를 두지 않는다
- `LocalDate.now()` 를 부르지 않는다. 기준일을 인자로 주입받는다
- 금액은 원 단위 정수. `double`·`BigDecimal` 을 쓰지 않는다 (`FR-NORM-003`)
- 같은 `(businessId, storeId, 기준일, 거래 집합)` 이면 같은 후보 집합·같은 값·같은 순서

### 4. 요구사항에 없어 이 Spec 에서 고정한 산식

세 가지 모두 요구사항에 값이 없다. `FR-NORM-004` 의 재현성을 위해 하나로 고정한다.
**다른 구현자가 같은 값을 내려면 평가 순서까지 같아야 하므로** 정수 연산의 순서를 함께 적는다.

**(1) `amountVariance` — 표본표준편차, 원 단위**

```text
n >= 2 :  amountVariance = round( sqrt( sum((xi - mean)^2) / (n - 1) ) )
n  = 1 :  amountVariance = 0
```

**정수 평균을 먼저 만들어 편차를 재면 안 된다 (2026-09-09 리뷰 반영).** 처음에 이 절은
`mean` 을 반올림한 뒤 그 정수 기준으로 편차를 재고 `sumSq / (n-1)` 도 정수화하는 순서를
적었다. 그 순서는 표본표준편차의 정의와 맞지 않는다 — 간격 `[7, 7, 7, 8]` 의 참값은
`0.5`(반올림 `1`)인데 그 순서로는 **`0`** 이 나오고, 서로 다른 간격이 "완전히 일정" 으로
평가된다.

평균을 소거한 항등식을 써서 **나눗셈 없이** 계산하고 마지막에 한 번만 반올림한다.

```text
sum((xi - S/n)^2) = Q - S^2/n            S = sum xi,  Q = sum xi^2

variance = (n*Q - S^2) / (n * (n - 1)) = A / B

k = floor( sqrt( A / B ) )                floor(sqrt(floor(x))) = floor(sqrt(x))
결과 = 4A >= (2k+1)^2 * B  ?  k + 1  :  k   sqrt(A/B) >= k + 0.5 의 정수 형태
```

- `A`·`B` 는 `BigInteger` 다. `Q` 는 금액 제곱의 합이라 `long` 을 쉽게 넘고, 넘친 값은 **예외 없이** 음수가 되어 편차가 0 으로 보고된다
- **무작위 표본 20,000 건에서 실수 연산 참값의 반올림과 완전히 일치**하는 것을 확인했다
- `averageAmount` 는 여전히 반올림한 정수다 (`BIGINT` 컬럼). 다만 **편차 계산에 쓰지 않는다**
- 최대−최소(range)가 아니라 표준편차를 쓰는 이유는 이상치 1건이 편차를 과대 표시하지 않게 하기 위해서다
- `n = 1` 이면 반복 후보로 만들지 않으므로 실제로는 `n >= 2` 만 존재한다

**(2) 주기 판정 — 간격의 중앙값**

```text
BUSINESS_DAY : 중앙값 간격 1~3 일   최소 5 회
WEEKLY       : 중앙값 간격 5~9 일   최소 3 회
MONTHLY      : 중앙값 간격 25~35 일 최소 3 회
그 외        : 후보로 만들지 않는다
```

- **평균이 아니라 중앙값**이다. 매달 5일에 나가던 임대료가 한 번 밀려 두 달 만에 나가면 평균 간격이 38 일이 되어 월 주기 판정을 놓친다. 중앙값은 그 한 건을 무시한다
- 구간 사이(4 일, 15 일 등)가 비어 있는 것은 의도적이다. 억지로 한쪽에 넣으면 *"이게 왜 월 반복인가"* 에 답할 근거가 없다
- 최소 3 회인 이유는 간격이 2 개 있어야 일관성을 **측정**할 수 있기 때문이다. 2 회면 우연히 30 일 떨어진 두 지출과 구분되지 않는다. `BUSINESS_DAY` 는 간격이 짧아 우연이 겹치기 쉬워 5 회로 둔다
- `expectedDay` 는 발생일의 월 중 일자 중앙값이다. `MONTHLY` 에만 둔다

**(3) `detectionConfidence` — 정수 basis point (0~10000)**

```text
간격일관성 = clamp( 10000 - 간격표본표준편차 x 10000 / 중앙값간격,  0, 10000 )
횟수요소   = min(발생횟수, 6) x 10000 / 6
신뢰도     = (7 x 간격일관성 + 3 x 횟수요소) / 10
```

- 간격 일관성에 더 큰 몫을 준 이유는 반복인지 아닌지를 가리는 것이 **간격의 규칙성**이기 때문이다. 횟수는 그 판단을 얼마나 믿을 수 있는지를 보탠다
- **정수 basis point 로 계산**하고 `DECIMAL(5,4)` 노출 지점에서만 소수로 바꾼다. `double` 을 계산 경로에 두면 같은 입력에서 같은 값이 나온다는 것을 증명하는 대신 오차 범위를 논의하게 된다

**(4) `categoryConfidence` — Rule 일치 점수**

```text
사용자 규칙 일치        10000
내장 · 상대방명 일치     9000
내장 · 적요 일치         7500
내장 · 양쪽 일치         9500

후보 분류가 N 개면      점수 / N
일치 없음                0
```

임계값은 **계약이 준 값**이다 (`REC-01` 필드 설명) — `0.85` 이상 자동 적용, `0.60~0.85` 검토 필요, `0.60` 미만 `UNCLASSIFIED`.

- **사용자 규칙을 먼저 해석한다 (2026-09-09 리뷰 반영).** 사용자 규칙과 내장 낱말을 같은 점수표에 넣으면 모호성 나눗셈에 걸려 `10000 / 2 = 5000` 이 되고, 사용자가 교정한 거래처가 다시 미분류로 제시된다 (`FR-NORM-008`·`BR-004` 위반). 층을 나눠 **사용자 규칙이 하나라도 걸리면 그 층 안에서만** 결론을 낸다. 나눗셈은 같은 층 안에서만 적용한다
- **모호하면 고르지 않는다.** `관리비` 는 임대료에도 공과금에도 쓰인다. 둘이 걸리면 `7500 / 2 = 3750` 으로 임계값 아래로 떨어져 `UNCLASSIFIED` 가 되고, 걸렸던 분류는 `alternativeCategories` 로 남는다. 하나를 임의로 고르면 틀렸을 때 사용자가 알아차릴 방법이 없다 (`FR-NORM-009`)
- **일치가 없으면 신뢰도는 0 이다.** 어떤 분류에도 근거가 없으므로 0 이 아닌 값은 무엇의 신뢰도인지 설명할 수 없다 (`BR-013` — 모든 숫자는 추적 가능해야 한다)
- **넓은 낱말은 적요에서만 본다.** `상사`·`유통`·`도매` 는 상호에 흔하다. `가나상사` 를 `SUPPLY` 로 단정하면 무관한 지출이 식자재가 된다
- **사용자 규칙이 내장 사전보다 강하다.** 사용자가 만든 규칙이 키워드보다 약할 이유가 없다

### 4-1. 거래처당 후보 하나 — 흐름 분리를 시도했다가 되돌렸다

건물관리 업체에 **매월 월세**와 **매주 청소료**를 함께 보내면 후보가 하나 나오고
`averageAmount` 가 두 흐름의 혼합이 된다 — 매주 10 만원 13 건과 매월 100 만원 3 건이면
`4,300,000 / 16 = 268,750원` 이다.

1 차 리뷰가 이것을 지적해 날짜 구조로 흐름을 나누는 분리기를 넣었으나 **2 차 리뷰에서
다섯 갈래로 깨졌다.**

| 실패 | 내용 |
| --- | --- |
| 같은 요일의 월세가 주간에 흡수 | 월세일이 5 일이고 그날이 월요일이면 주간 청소료 묶음에 들어간다. 후보가 주간 하나가 되고 평균이 164,286 원이 된다 |
| 주간 거래가 가짜 월간을 만듦 | 매주 월요일의 일자 `5, 12, 19, 26, 2, 9, 16, 23` 중 일부가 달을 넘겨 두 번씩 나타나 28 일 간격 세 건이 월 주기를 통과한다 |
| 평일 매일 반복이 주간 다섯 개 | 요일별로 나뉘어 `BUSINESS_DAY` 에 도달하지 못한다 |
| 말일 반복 소멸 | `1/31·2/28·3/31` 은 정확 일자 3 회 조건을 못 채워 후보가 없어진다. **분리기 도입 전에는 중앙값 30 일로 잡혔다 — 회귀였다** |
| 앵커 탐색 중단 | 첫 앵커가 실패하면 다른 정상 월간 앵커를 찾지 않았다 |

**되돌렸다.** 한 거래처의 흐름을 가르는 실제 신호는 날짜가 아니라 **금액**이다 —
청소료 100,000 과 월세 1,000,000 은 날짜로는 섞이지만 금액으로는 10 배 차이다. 금액 군집을
결정론적으로 나누는 규칙에도 사슬 함정이 있고, 그 정확도는 `AI-001` 의 인수조건
(*"월 단위 반복 후보가 재현 가능하게 생성된다"*, `FR-NORM-004`)이 요구하는 범위를 넘는다
(`CLAUDE.md` §8).

대신 **확정적인 평균으로 제시하지 않는다.** 1 차 리뷰가 제시한 대안이다.

```text
amountVariationBasisPoints = amountVariance * 10000 / averageAmount   (10000 상한)
50% 이상이면  needsReview: true · reviewReason: MIXED_AMOUNTS
```

임계값 5000bp 는 아래 사례로 정했다.

| 사례 | 변동계수 | 경고 |
| --- | --- | --- |
| 완전 정액 | 0.0 % | 아니오 |
| 임대료 인상 (2.5M 3 회 → 2.6M 3 회) | 2.1 % | 아니오 |
| 공과금형 변동 | 6.9 % | 아니오 |
| 상여 있는 급여 (2M 5 회 + 4M 1 회) | 35.0 % | 아니오 |
| 월세와 청소료 혼합 | 100 % (상한) | **예** |

**이것은 판별식이 아니라 휴리스틱이다 (2026-09-09 3 차 재검토).** 위 표는 임계값을 정한
근거이며 *"50 % 를 넘으면 서로 다른 반복이 섞였다"* 를 보증하지 않는다. 오탐과 미탐이 둘 다
있다.

| 유형 | 입력 | 비율 | 실제 |
| --- | --- | --- | --- |
| 미탐 | 주간 10 만원 13 건 + 월간 15 만원 3 건 | 1842bp · 경고 없음 | 실제로 두 흐름인데 금액이 비슷해 걸리지 않는다 |
| 오탐 | 한 공과금의 `[10만, 10만, 10만, 40만]` | 8571bp · 경고 | 단일 비용의 변동인데 걸린다 |

그래서 이 값은 *"금액 변동이 커 확인이 필요한 후보"* 를 고르는 신호이고, **서로 다른
거래가 섞였다고 단정하지 않는다.** 화면도 그렇게 표시해야 한다.

이 판정은 **1 층에 둔다.** *"금액이 흩어져 있다"* 는 데이터에서 나오는 사실이고 의미 해석이
아니다. `detectionConfidence` 는 건드리지 않았다 — 그것은 주기 규칙성을 재는 값이고 금액
혼합은 별개 사실이다 (`BR-043`).

**남는 한계 — 키 충돌 제거와 탐지 범위 축소는 다르다 (2026-09-09 3 차 재검토).**

거래처당 후보 하나로 돌아가 `CandidateKey` 충돌은 사라졌다. 그러나 **혼합 거래처가 검토
후보 하나로 전환되는 것은 아니다** — 다음 두 경우는 후보가 **0 개**다.

| 경우 | 왜 |
| --- | --- |
| 같은 거래처에 **월간 흐름이 둘** (매월 5 일 월세 + 20 일 보험료) | 간격이 15·16 일로 번갈아 나와 중앙값이 어느 주기 구간에도 들지 않는다. **일회성 거래가 전혀 없어도 발생한다** |
| 일회성 지출이 많고 그 사이에 월간 반복이 섞인 경우 | 같은 이유다 |

둘 다 분리기가 만든 회귀가 아니라 **"거래처당 후보 하나" 설계의 한계**이며 도입 전에도
같았다. `RecurringDetectorTest.twoMonthlyStreamsToSameMerchantYieldNothing` 이 이 한계를
관측으로 고정한다 — **통과가 기능 인수를 뜻하지 않는다.**

### 5. 후보 동일성과 재동기화

재동기화 때 같은 패턴이 새 후보로 다시 뜨면 사용자가 같은 확인을 반복한다.

- 후보 동일성 키: `(businessId, storeId, direction, merchant_name_normalized, frequency)`
- 같은 키의 기존 후보가 있으면 **새로 만들지 않고 갱신**한다
- `status` 가 `CONFIRMED`·`MODIFIED`·`EXCLUDED` 인 후보는 **Rule 재판정으로 덮지 않는다** (`FR-NORM-008`)
- 사용자 확정 이후 금액·주기가 달라지면 후보를 갱신하되 `classificationSource = USER_INPUT` 과 확정 카테고리는 보존한다

### 6. 일회성 확정은 삭제가 아니다

`BR-029` 는 *"다음 기간의 반복 기준선에 자동 포함하지 않는다"* 이고 `FR-NORM-012` 는 *"해당 과거 거래 자체는 보존된다"* 이다.

- `EXCLUDED` 는 후보 상태 변경이며 `cash_flow_event` 를 지우거나 숨기지 않는다
- 기준선 산출 시 `EXCLUDED` 후보만 제외한다
- 사용자가 다시 반복으로 되돌릴 수 있어야 한다 (`FR-NORM-010`) — **`REC` 에 되돌리기 경로가 없다.** §예외 상황 참조

### 7. 트랜잭션·멱등성

- `REC-02` 단건 처리는 단일 트랜잭션. 후보 상태와 `classification_rule` 생성을 함께 커밋한다
- `REC-03` 일괄 확정은 `Idempotency-Key` 로 중복 실행을 막는다. **건별 실패가 나머지를 막지 않고** `failures` 로 반환한다
- 이미 처리한 후보에 `REC-02` 재요청은 `409 CANDIDATE_ALREADY_PROCESSED`

### 8. 후보와 패턴은 단일 테이블이다

선결 질문으로 제기됐고 (2026-09-09) 대조 결과 **단일**로 확정했다.

| 근거 | 확인 |
| --- | --- |
| `financial.recurring_pattern` 하나. 후보 전용 테이블이 없다 | `ERD.sql` |
| `pattern_status` 가 `DETECTED / CONFIRMED / MODIFIED / EXCLUDED` 를 담는다 | `ERD.sql` `COMMENT ON COLUMN` — `FR-NORM-006` 근거까지 명시 |
| `public_id` 가 하나뿐이라 `rc_` 와 `rp_` 를 동시에 발급할 수 없다 | `ERD.sql` |
| 요구사항 9장 개념 모델에 `RecurringPattern` 하나 | `요구사항 정의서.md` 621행 |
| 계약은 `candidateId` 가 전부. `recurringPatternId` 는 `REC-02` 응답 한 곳, 필수도 아니었다 | `rec.md` |

→ `recurringPatternId` 는 이전 설계의 흔적으로 보고 제거했다.

**접두사는 `rp_` 다 (2026-09-09 리뷰 반영).** 처음에 이 문단은 *"`rc_` 접두사가 `recurring_pattern.public_id` 다"* 라고 적었는데, 코드는 그렇지 않았다 — `PublicId.RECURRING_PATTERN` 이 `rp_` 하나만 정의하고 그 Javadoc 이 *"후보(`rc_`)도 같은 테이블이고 status 로 구분한다"* 고 적혀 있다. `TWIN-02` 의 `recurringOutflows[].patternId` 도 `rp_` 다.

단일 테이블·단일 `public_id` 로 정리하는 판단은 맞았지만 **접두사를 어느 쪽으로 통일할지는 끝나지 않은 상태였고, 이 Spec 이 그 불일치를 확정된 규칙처럼 남겼다.** `rec.md` 의 `rc_` 13 곳을 `rp_` 로 고쳐 코드에 맞췄다 — 반대 방향은 `PublicId` 를 5 개 서비스에서 고쳐야 하고 `twin.md` 와도 어긋난다.

같은 행의 ID 가 `DETECTED` 에서 `CONFIRMED` 로 바뀔 때 접두사가 달라지면 `REC-02` 가 `candidateId` 로 PATCH 하는 경로와 Twin 이 같은 행을 부르는 이름이 갈린다. 하나여야 한다.

단일 테이블이므로 **추정값과 확정값을 같은 컬럼에 덮어쓰지 않는다** — §DB 영향.

## API 영향

`REC-01` 은 커밋 `e37a14a` 에서 보완을 마쳤다 — `UNCLASSIFIED` 추가, `classificationSource`·`categoryConfidence`·`categoryReason`·`needsReview` 추가, `confidence` → `detectionConfidence` 개명, `endsAt`·`page` 추가. 필드명과 신뢰도 임계값은 같은 파일의 `TX-01` 을 따랐다.

`REC-02`·`REC-03` 은 **2026-09-09 확인으로 확정**했다.

| 결정 | 근거 |
| --- | --- |
| `twinRebuildRequired` 유지. 의미는 **"현재 Twin 이 낡았다"는 상태 표시**이며 즉시 재생성 지시가 아니다 | `TWIN-01` 이 `422 UNCONFIRMED_CANDIDATES_EXIST` 로 미확인 후보를 게이트한다. 후보마다 재생성하는 모델이 아니다 |
| `REC-02` 이후 흐름에 `TWIN-01` 추가. **후보 확정을 모두 마친 뒤 1회**만 호출한다 | 단건마다 호출하면 위 422 로 막힌다. `TWIN-01` `reason` enum 의 `USER_CONFIRMATION`·`CLASSIFICATION_CHANGED` 도 같은 맥락 |
| `reflectedInTwin`(boolean) → **`reflectedTwinVersionNo`**(미반영 시 `null`). `REC-01` 에만 둔다 | boolean 으로는 *"그 뒤 Twin 이 재생성됐는데 이 후보는 그때 제외됐다"* 를 표현할 수 없다. `REC-02` 시점은 Twin 재생성 전이라 항상 `false` 였고, `REC-03` 에는 원래 없어 비대칭이었다 |
| `recurringPatternId` 제거. `candidateId` 하나로 통일 | 후보와 패턴이 **단일 테이블**이다 — §핵심 설계 8 |
| `CARD_SETTLEMENT`·`DELIVERY_SETTLEMENT` 를 `REC` enum 에서 제거 | `FR-REC-001`·`FR-REC-006`(Highest). 정산 입금을 반복 유입 후보로 확정하면 `settlement_expectation` → `cash_flow_event(EXPECTED)` 경로와 같은 돈을 두 번 센다 |

**2026-09-09 구현 후 `REC-01` 추가 조정 (사용자 결정)**

| 결정 | 근거 |
| --- | --- |
| **`reviewReason` 응답 필드 추가** (`LOW_CONFIDENCE` / `PAYEE_COUNT_UNCERTAIN` / `UNCLASSIFIED`) | §DB 영향이 `review_reason` 을 저장하기로 한 근거가 *"사유를 저장하지 않으면 화면이 왜 확인해야 하는지 말할 수 없다"* 였는데, 응답에 없으면 화면이 받지 못해 그 근거가 성립하지 않았다. `FR-NORM-013` 이 미분류와 낮은 신뢰도를 **구분해서** 우선 노출하라고 요구한다. 다른 필드로 파생은 가능하지만, 서버가 저장할 만큼 중요하다고 판단한 값을 클라이언트가 재조립하면 두 곳이 어긋난다 |
| **`alternativeCategories` 의미를 "규칙이 걸렸으나 채택하지 않은 분류" 로 정정** | 기존 설명은 *"화면 선택지 (대출/리스/기타)"* 였다. 화면 선택지로 읽으면 확신한 후보에도 유사 분류를 채워야 하고 그러려면 유사도 지도가 필요한데 요구사항에 근거가 없다 (`CLAUDE.md` §8). 교정 UI 는 `RecurringCategory` 전체(`OTHER` 포함)를 프론트가 그리고, 이 배열은 엔진이 함께 의심한 후보라는 힌트로만 쓴다 |
| `needsReview` 와 `reviewReason` 은 한쪽만 있을 수 없다는 규칙 명시 | 도메인의 `CategoryJudgement` 생성자가 이미 그 조합을 거부한다. 계약과 코드가 같은 규칙을 갖는다 |

`TX-01` 에는 `reviewReason` 을 넣지 않았다. `cash_flow_event` 에 이름이 비슷한 `review_status` 가 있지만 성격이 다르고, `TX-01` 은 거래 단위·`REC-01` 은 후보 단위라 사유 집합이 같지 않다. 필요해지면 그때 각자의 집합으로 정의한다.
| **Twin 의 enum 은 건드리지 않는다** | `TWIN-02` 의 `recurringInflows` 에 `CARD_SETTLEMENT` / `source: FINANCIAL_DATA` 가 대사 경로의 정당한 값이다. `REC` 와 Twin 의 enum 은 같은 집합이 아니다 |

`TX-02`·`TX-03`·`TX-04` 는 이번에 계약을 바꾸지 않는다. `TX-01` 은 이미 `classificationSource`·`needsReview` 를 갖고 있다.

**어느 API 도 `READY` 로 올리지 않는다.** 담당자 합의 전이다.

## DB 영향

**스키마 변경이 필요하다. 컬럼 안은 2026-09-09 확정됐다. 이번 Spec 에서는 Migration 을 쓰지 않는다** — `financial` 스키마 소유 범위이기 때문이다.

`financial.recurring_pattern` 현재 컬럼으로는 보완된 `REC-01` 계약을 저장할 수 없다. 검토 의견대로 **추정값과 확정값을 같은 컬럼에 덮어쓰지 않는 구조**로 정리했다 — 덮어쓰면 `FR-NORM-010` 되돌리기의 원본이 사라진다.

| 컬럼 | 타입 | 성격 |
| --- | --- | --- |
| `confidence` | 기존 유지 | **반복성 탐지** 신뢰도 (`FR-NORM-004`) |
| `suggested_category` | `VARCHAR(50) NULL` | Rule/AI **추정** 분류 |
| `category_source` | `VARCHAR(20) NOT NULL` | `MERCHANT_RULE` / `AI_INTERPRETED` |
| `category_confidence` | `DECIMAL(5,4) NULL` | **분류** 신뢰도 (`FR-NORM-005`·`011`) |
| `category_reason` | `VARCHAR(500) NULL` | 분류 근거. **저장 직전 앱 레이어에서 자른다** (§예외 상황) |
| `confirmed_category` | `VARCHAR(50) NULL` | **사용자 확정** 분류 |
| `needs_review` | `BOOLEAN NOT NULL` | 검토 필요 |
| `review_reason` | `VARCHAR(50) NULL` | `LOW_CONFIDENCE` / `PAYEE_COUNT_UNCERTAIN` / `UNCLASSIFIED` / `MIXED_AMOUNTS` |
| `ends_at` | `DATE NULL` | 반복 종료 예정일 |
| `occurrence_count` | `INT NOT NULL` | 발생 횟수 |

기존 `category` 컬럼이 `suggested_category` / `confirmed_category` 로 나뉘고, 응답의 `classificationSource` 는 저장값에서 파생한다.

```text
confirmed_category IS NOT NULL  ->  USER_INPUT
그 외                            ->  category_source
```

`FR-NORM-008` 의 3단 우선순위가 **저장 구조로 강제**된다. `confirmed_category` 가 채워져도 `category_source` 는 원래 추정 출처를 유지해 *"Rule 은 임대료라 했는데 사용자가 리스로 고쳤다"* 는 이력이 남는다.

`needs_review` 는 파생이 아니라 저장한다. `category_confidence` 임계값만이면 파생 가능하지만 `FR-NORM-007`(급여성 수취인 수 판단 불가)은 신뢰도로 잡히지 않고 `FR-NORM-013` 도 미분류·낮은 신뢰도를 함께 요구하므로 사유가 둘 이상이다. 그래서 `review_reason` 을 함께 둔다.

**확정 3건 (2026-09-09, 스키마 소유 담당 회신)**

| 항목 | 결과 |
| --- | --- |
| `NOT NULL` 3개 기존 행 기본값 | **불필요.** `recurring_pattern` 에 데이터가 없어 backfill 없이 `NOT NULL` 로 추가한다 |
| `category_reason` 500자 | **충분.** 무제한 `TEXT` 보다 낫다. 대신 앱 레이어 절단이 필요하다 |
| `category_source` `NOT NULL` | **유지.** 근거는 아래 |

`category_source` 는 AI 실패 시 폴백을 쓸지 재시도 큐로 넘길지 **고르지 않아도** `NOT NULL` 이 성립한다. §핵심 설계 2 의 층 순서 때문이다.

행을 만드는 것은 ①② (Financial 결정론) 이고, ② 는 *"일치 항목 없음"* 을 포함해 **항상** 판정을 낸다. ③ AI 는 이미 있는 행을 갱신할 뿐 행을 만들지 않는다. 그래서

- Rule 값으로 남기면 → `MERCHANT_RULE`
- 재시도 큐로 넘기면 → 큐에 들어가는 행이 **이미** `MERCHANT_RULE` 을 갖고 있다

어느 쪽이든 `category_source` 가 빈 행은 생기지 않는다. "AI 판정을 아직 못 받았다" 는 중간 상태는 `category_source` 가 아니라 `needs_review` 로 표현된다.

덧붙여 **이번 범위에는 LLM 호출이 없다.** `AI-001` 은 티켓 코드만 `AI` 이고 구현은 Financial 결정론이다 (§핵심 설계 1 의 근거 7개, 요구사항 9장 `기술·연동` 을 `Financial Service` 로 정정). LLM 은 `AI-007`(Medium) 에서 처음 생기고 그것은 제외 범위다. 따라서 AI 호출 실패 창은 이 Spec 의 구현 범위에 존재하지 않는다.

`financial.classification_rule` 은 현재 컬럼으로 `FR-NORM-010`·`TX-03`·`TX-04` 를 충족한다. 변경 없음.

**`docs/ERD.sql` 과 요구사항 9장 621행의 `RecurringPattern` 행은 `financial` 스키마·요구사항 정본 소유 범위라 이번에 수정하지 않았다.** 계약이 ERD 보다 앞서 나간 상태가 유지된다. 컬럼은 확정됐으니 **반영 주체만 정하면 된다.**

## Event 영향

**없음. 2026-09-09 확인 완료.**

`REC-01~03` 모두 `관련 이벤트: 없음` 을 유지한다. `FINANCIAL_TWIN_UPDATED` 의 Producer 가 **Financial `batch`** 이고 ([Event Contract](../event-contract.md) 75행), *"`api` 프로파일이 발행하면 같은 현실 변화가 두 경로로 전파된다"* 는 경고가 있다(94행). `REC` 는 `api` 프로파일이므로 발행하지 않고, Twin 재생성(`batch`)이 발행한다.

`twin.md` 의 *"`TWIN-01` 완료 시 발행"* 표기는 `TWIN-01` 이 202 접수만 하고 실제 빌드는 Job 이 하므로 부정확하다. **Twin 문서 담당이 정리하기로 했다.**

이 Spec 은 **새 Topic 을 만들지 않는다.** `BR-021` 에 해당하는 변경도 없다.

## 예외 상황

- **판정 불가** — Rule 이 카테고리를 못 정하면 `UNCLASSIFIED` + `needsReview: true`. `OTHER` 로 내리지 않는다
- **데이터 부족** — 3개월 미만이면 확정 표현을 쓰지 않고 신뢰 수준을 낮춘다 (`FR-TWIN-008`)
- **주기 경계** — 28·30·31일 월과 영업일 기준이 섞이면 `MONTHLY` 판정이 흔들린다. 일자 오차 허용폭을 고정하고 그 값을 결정론 입력으로 다룬다
- **금액 변동** — 공과금처럼 매달 금액이 다른 반복은 편차가 크다. 편차만으로 반복성을 부정하지 않는다
- **사용자 확정 보호** — 재동기화·재탐지가 `USER_INPUT` 을 덮으면 `BR-004` 위반이다
- **되돌리기 원본은 보존된다 (2026-09-09 해소)** — `FR-NORM-010` 이 *"이후 되돌릴 수 있다"* 를 요구하는데, `suggested_category` 와 `confirmed_category` 를 분리하면 되돌릴 원본이 남는다. 다만 **후보 상태를 `DETECTED` 로 되돌리는 API 경로는 아직 계약에 없다** — `REC-02` 는 처리 완료 후보에 `409` 를 내고 `TX-04` 는 규칙만 되돌린다. 경로 추가는 별도 검토 대상이다
- **분류 근거 길이** — PostgreSQL 은 `VARCHAR(500)` 초과를 잘라주지 않고 `22001` 오류를 낸다. **저장 직전 앱 레이어에서 500자로 자른다.** 자르기는 방어선이고, `AI-007` 도입 시 구조화 출력 스키마에서 길이를 먼저 제한한다 — 문장 중간에서 끊긴 근거는 `FR-NORM-011` 의 근거 표시 품질을 떨어뜨린다
- **부분 실패** — `REC-03` 일괄 확정에서 일부 실패해도 나머지는 처리하고 `failures` 로 반환한다
- **타 사업장 자원** — `403` 이 아니라 `404` ([API 공통 규약](../api-spec/common.md))

## 테스트 기준

**결정론 (`FR-NORM-004`)**

- 같은 거래 집합·같은 기준일로 두 번 탐지 → 후보 ID·값·순서가 완전히 같다
- 거래 입력 순서를 섞어도 결과가 같다
- `LocalDate.now()` 미사용을 ArchUnit 으로 강제한다

**산식**

- `amountVariance` 표본표준편차·원 단위 반올림. `[100, 100, 100]` → `0`, `[100, 200, 300]` → `100`
- 중간 반올림이 없는지 원 단위로 검증한다

**분류 우선순위 (`FR-NORM-008`, `BR-004`)**

- 사용자 확정(`USER_INPUT`) 후 재동기화 → 카테고리·출처가 유지된다
- Rule 판정이 있는 후보에 사용자가 다른 카테고리를 지정 → `USER_INPUT` 이 이긴다

**미분류 (`FR-NORM-009`)**

- Rule 미일치 → `UNCLASSIFIED` (`OTHER` 아님), `needsReview: true`
- `categoryConfidence` 0.60~0.85 구간 → `needsReview: true`

**일회성 (`BR-029`, `FR-NORM-012`)**

- `EXCLUDED` 확정 후 기준선에서 빠진다
- **`cash_flow_event` 원본이 남아 있다**

**저장 제약**

- `category_reason` 이 500자를 넘는 입력 → 잘려서 저장되고 `INSERT` 가 실패하지 않는다
- 새로 만든 후보는 `category_source` 가 항상 채워져 있다. `UNCLASSIFIED` 여도 `MERCHANT_RULE` 이다

**API**

- `REC-01` 상태 필터·페이지네이션이 `page` 응답과 일치
- `REC-02` `MODIFIED` 인데 `category` 누락 → `400 VALIDATION_ERROR`
- `REC-02` 처리 완료 후보 재요청 → `409 CANDIDATE_ALREADY_PROCESSED`
- `REC-03` 동일 `Idempotency-Key` 재요청 → 자원 1개
- `REC-03` 부분 실패 → `200` + `failures`
- 타 사업장 `storeId` → `404`

**실행 명령**

```bash
./gradlew :financial-service:test
```

```bash
./gradlew test
```

## 구현 검증 기록

**2026-09-09 (1) — 구현 범위 ① 중 주기·금액·결정론**

> 최초에 이 항목을 *"① 완료"* 로 적었으나 **틀렸다.** ① 의 네 항목 중 `FR-NORM-007`
> 급여성 수취인 수를 구현하지 않은 상태였다. 아래 (2) 에서 보완했다.

`financial/pattern/domain` 에 결정론 탐지를 구현했다. **② Rule 카테고리 판정은 아직이다.**
후보에 분류 필드가 없는 것은 의도적이다 — §핵심 설계 2 의 1 층 산출물이며, 아직 돌지 않은
Rule 의 결과를 `UNCLASSIFIED` 로 채워두면 *"Rule 이 판정했으나 못 정했다"* 와 *"Rule 이 아직
돌지 않았다"* 를 구분할 수 없다.

| 파일 | 역할 |
| --- | --- |
| `Direction` · `Frequency` | 방향·주기 값 집합. `DAILY` 는 탐지가 만들지 않는다 |
| `CashFlowSample` | 탐지 입력. Entity 가 아니라 `cash_flow_event` 에서 필요한 것만 뽑은 값 |
| `MerchantGroup` · `CandidateKey` | 묶음과 동일성 키 (§핵심 설계 5) |
| `SampleStatistics` | 정수 평균·표본표준편차. 금액과 간격에 함께 쓴다 |
| `Periodicity` | 주기 판정과 간격 일관성 |
| `DetectedCandidate` | 1 층 산출물 |
| `RecurringDetector` | 묶기·정렬·조립 |

실행 결과다. Docker 가 없어 Testcontainers 테스트는 돌리지 못했고, 이 범위는 순수 계산이라
필요하지 않다.

```text
./gradlew :financial-service:test --rerun-tasks   --tests '*SampleStatisticsTest' --tests '*RecurringDetectorTest' --tests '*ArchitectureRulesTest'

SampleStatisticsTest                 tests=12  failures=0
RecurringDetectorTest$Detection      tests=5   failures=0
RecurringDetectorTest$NotDetected    tests=8   failures=0
RecurringDetectorTest$Determinism    tests=5   failures=0
ArchitectureRulesTest                tests=3   failures=0
합계 33건 · 2 회 연속 실행 결과 동일
```

- 테스트 기대값은 **구현을 호출해 얻지 않았다.** 실수 연산으로 참 표본표준편차를 따로 구해 반올림한 값이다. 구현을 그대로 불러 비교하면 산식이 틀려도 통과한다
- `LocalDate.now()` 금지 ArchUnit 규칙을 추가했고, **임시로 위반을 넣어 실제로 실패하는 것을 확인한 뒤 되돌렸다.** 통과만 보고 넘어가면 무력한 규칙일 수 있다
- 이 시점에 빠져 있던 것: `FR-NORM-007` 급여성 수취인 수, 계약의 `alternativeCategories`(필수) · `payeeCount` · `note`

**2026-09-09 (2) — 구현 범위 ① 중 `FR-NORM-007` 수취인 묶기**

계약의 `rp_01JD2` 예시가 후보 하나로 **상대방 6인**을 덮는다. ① 은 `merchantNameNormalized`
로 묶으므로 이 경우 후보 6 개가 나온다. 급여는 사람마다 계좌가 다르고 사람 이름(`박○○`)
에는 걸릴 키워드가 없어서 **날짜 구조가 유일한 신호**다. ① 의 출력을 입력으로 받는
후처리로 얹었다 — `RecurringDetector` 를 고치지 않았다.

| 파일 | 역할 |
| --- | --- |
| `PayeeClusterKey` | 묶음 키. `merchantNameNormalized` 가 **없는** 것이 요점이다 |
| `PayeeCluster` | 같은 날 여러 수취인 묶음. `payeeCount` 와 총액 |
| `ClusteringResult` | 원본 후보 전체 + 묶음. 비파괴 |
| `PayeeClusterer` | 묶기 |

설계 판단 네 가지다.

- **묶음은 카테고리를 말하지 않는다.** `PAYROLL` 판정은 ② 의 몫이다. *"같은 날 N 명에게 나간다"* 는 숫자이고 *"그것이 급여다"* 는 의미다. 여기서 단정하면 `category_source NOT NULL` 을 정당화한 층 분리가 무너진다
- **원본을 지우지 않는다.** 5 일에 나가는 임대료와 공과금도 *"같은 날 2 명"* 이라 오탐이 흔하다. 상대방별 후보를 지우면 사용자가 묶음을 거절했을 때 되돌릴 것이 없다. 무엇을 저장할지는 급여 판정 후에 정한다
- **금액 유사성을 요구하지 않는다.** 점장 500 만원과 알바 80 만원은 둘 다 급여다. 유사성을 조건에 넣으면 실제 급여가 잡히지 않는다
- **날짜에 허용 오차를 두지 않는다.** 25 일 급여가 주말이면 밀리므로 오차를 두고 싶어지지만, 25·26·27 이 사슬로 이어져 어디서 끊는지가 입력 순서에 달리고 묶기가 **비결정적**이 된다 (`FR-NORM-004`). 정확 일치로 두고 놓치는 경우는 사용자 확인에 맡긴다

```text
./gradlew :financial-service:test --rerun-tasks   --tests '*SampleStatisticsTest' --tests '*RecurringDetectorTest'   --tests '*PayeeClustererTest' --tests '*ArchitectureRulesTest'

SampleStatisticsTest                                12건
RecurringDetectorTest$Detection                      5건
RecurringDetectorTest$NotDetected                    8건
RecurringDetectorTest$Determinism                    5건
PayeeClustererTest$Clustered                         7건
PayeeClustererTest$NotClustered                      5건
PayeeClustererTest$NonDestructiveAndDeterministic    4건
ArchitectureRulesTest                                3건
합계 49건 실패 0 · 2 회 연속 실행 결과 동일
```

**2026-09-09 (3) — 구현 범위 ② Rule 카테고리 1차 판정**

| 파일 | 역할 |
| --- | --- |
| `RecurringCategory` | 7 종 + `OTHER` + `UNCLASSIFIED` |
| `ReviewReason` · `ClassificationSource` | 검토 사유 · 분류 출처 |
| `MerchantRule` | 낱말 하나를 분류에 잇는 규칙. 내장/사용자 · 상대방명/적요 |
| `MerchantRuleSet` | 내장 사전 + 주입된 사용자 규칙 |
| `CategoryJudgement` | 판정 결과. 임계값 상수를 들고 있다 |
| `CategoryClassifier` | 판정 |

- **내장 사전은 코드가 정본이다.** `classification_rule` 은 `business_id` 와 `created_by_user_id` 가 둘 다 `NOT NULL` 인 **사용자별** 저장소이고 `rule_status` 로 되돌리기를 표현한다 (`TX-03`·`TX-04`, `FR-NORM-010`). `FR-NORM-005` 여섯 항목을 잡는 사전은 사업장마다 다르지 않고 엔진 버전에 묶이는 지식이다. 사용자 규칙은 도메인이 **주입받고** 테이블 읽기는 infrastructure 로 미뤘다 — 그래서 판정 로직이 Docker 없이 검증된다
- **`OTHER` 는 판정 결과가 될 수 없다.** enum 에는 있지만 사용자가 *"기타"* 를 **고른** 결과이며 Rule 이 판정 실패로 내리는 값이 아니다 (`FR-NORM-009`). `MerchantRule`·`CategoryJudgement` 생성자가 막고 테스트가 잠근다
- **`FR-NORM-007` 묶음 판정** — 구조 신호만으로는 급여를 확정할 수 없어 신뢰도를 자동 적용 임계값 아래로 두고 `PAYEE_COUNT_UNCERTAIN` + `note` 를 붙인다

```text
./gradlew :financial-service:test --rerun-tasks   --tests '*pattern.domain*' --tests '*ArchitectureRulesTest'

SampleStatisticsTest                                12건
RecurringDetectorTest (3 묶음)                       18건
PayeeClustererTest (3 묶음)                          16건
CategoryClassifierTest$Classified                     3건
CategoryClassifierTest$Unclassified                   5건
CategoryClassifierTest$OtherIsNotAVerdict             4건
CategoryClassifierTest$PayeeClusterJudgement          2건
CategoryClassifierTest$DeterminismAndContract         5건
ArchitectureRulesTest                                 3건
합계 68건 실패 0 · 2 회 연속 실행 결과 동일
```

**계약 예시 정리 완료 (2026-09-09)**

구현은 Spec 의 *"상대방 정규화명·적요 키워드로 판정"* 을 따랐고 `REC-01` 예시는 그보다 먼저 쓰였다. 예시 3 건을 구현이 실제로 내는 값으로 맞췄다. 필드 표·enum·상태·구현 규칙의 임계값은 건드리지 않았다.

| 예시 | 고친 것 | 왜 |
| --- | --- | --- |
| `rc_01JD1` | 상대방 `김○○` → `가나부동산`, 신뢰도 `0.91` → `0.95`, `alternativeCategories` → `[]` | 사람 이름에는 걸릴 낱말이 없어 내장 사전으로 재현되지 않았다. `부동산` 이 상대방명·적요 양쪽에 걸려 9500 이다. 사용자 규칙 경로는 별도로 존재하며 테스트가 덮는다 |
| `rc_01JD2` | `needsReview` `false` → `true`, `reviewReason` 추가, 신뢰도 `0.88` → `0.60` | 수취인 묶음은 구조 신호만이라 확정할 수 없다 (`FR-NORM-007`) |
| `rc_01JD7` | 신뢰도 `0.42` → `0.0`, `alternativeCategories` → `[]`, `reviewReason` 추가 | 일치가 없으면 어떤 분류에도 근거가 없다. 0 이 아닌 값은 무엇의 신뢰도인지 설명할 수 없다 (`BR-013`) |

예시 JSON 8 블록 전체를 파싱해 확인했고, `needsReview` 와 `reviewReason` 이 세 예시에서 짝을 이룬다.

**2026-09-09 (4) — MR 리뷰 반영**

리뷰가 재현 테스트와 함께 6 건을 지적했고 **전부 사실이었다.** 직접 재현한 뒤 고쳤다.

| # | 문제 | 고친 방법 |
| --- | --- | --- |
| P1 | 사용자 규칙이 내장 낱말과 충돌하면 `10000/2 = 5000` 으로 임계값 아래로 떨어져 `UNCLASSIFIED` 가 됐다. 사용자가 교정한 거래처가 다시 미분류로 제시된다 (`FR-NORM-008`·`BR-004` 위반) | `CategoryClassifier` 를 **층으로 나눴다.** 사용자 규칙이 걸리면 그 층에서만 결론을 내고, 모호성 나눗셈은 같은 층 안에서만 적용한다. 사용자 규칙끼리 충돌하면 그때는 미분류가 맞다 |
| P1 | 같은 상대방의 월간·주간 지출이 하나로 합쳐졌다. 매주 10 만원 13 건 + 매월 100 만원 3 건 → 평균 268,750 원 | 흐름 분리기를 만들었으나 **2 차 리뷰에서 되돌렸다.** 아래 (5) 와 §핵심 설계 4-1 |
| P2 | 지급 기간이 겹치지 않는 수취인을 묶었다. A 1~4 월 · B 5~8 월(직원 교체) → `payeeCount=2, total=400만`. 실제 월 급여는 200 만원 | `PayeeClusterer` 에 **동시성 판정**을 넣었다. 기간이 겹치는 시점의 구성원만 센다 |
| P2 | 사용자가 명시적으로 고른 `OTHER` 를 규칙으로 표현할 수 없었다 | `MerchantRule` 은 `Origin.USER` 일 때만 `OTHER` 를 허용한다. 내장 사전 금지는 유지. `CategoryJudgement` 의 일괄 금지는 **`UNCLASSIFIED` 는 `needsReview` 가 참이어야 한다**는 불변식으로 바꿨다 |
| P2 | 중간 반올림으로 표본표준편차를 잃었다. 간격 `[7,7,7,8]` 의 참값은 0.5 인데 0 이 나와 서로 다른 간격이 일관성 만점으로 평가됐다 | §핵심 설계 4 의 평가 순서를 **폐기하고** 정확한 산식으로 바꿨다 |
| P2 | `classifyPayeeCluster` 가 `alternatives=[SUPPLY]` 를 고정으로 냈다. 날짜 구조만 보는 함수가 식자재 판정 근거를 만들 수 없다 | 빈 배열로 고쳤다 |

**#5 는 제 테스트 설계 실패였다.** 골든 케이스 5 개를 *"참값을 따로 구해 반올림했다"* 고 내세웠는데 **다섯 개 모두 정수 평균이 딱 맞는 입력**이었다. 평균에 소수가 남는 입력을 하나도 넣지 않아 결함이 통과했다. 참값 대조라는 방법은 맞았지만 입력 선택이 결함을 피해 갔다.

**계약도 3 건 정리했다.**

| 항목 | 처리 |
| --- | --- |
| `rc_` / `rp_` 불일치 | `rec.md` 13 곳을 `rp_` 로 통일. §핵심 설계 8 참조 |
| `FR-NORM-013` 우선 노출 | `REC-01` 에 **서버 정렬 5 단계**를 명시했다. 필터 → 정렬 → 페이지 순서이며 `candidateId` 동점 처리를 포함한다. 필드만 주는 것으로는 우선 노출이 보장되지 않았다 |
| 예시 필수 필드 누락 | `rp_01JD2` 에 `occurrenceCount`·`evidenceTransactions`, `rp_01JD7` 에 `evidenceTransactions` 를 채웠다. **JSON 파싱 통과를 검증으로 내세운 것이 약했다** — 파싱은 필수 필드를 검사하지 않는다. 필수 필드 검사를 검증 절차에 추가했다 |

**2026-09-09 (5) — 2차 리뷰 반영**

1 차 반영에서 만든 흐름 분리기가 **다섯 갈래로 깨졌고 전부 재현됐다.** 되돌리고 금액
혼합을 알리는 방향으로 바꿨다 — 상세는 §핵심 설계 4-1.

| # | 문제 | 처리 |
| --- | --- | --- |
| P1 | 월세일이 5 일이면 월요일 월세가 주간에 흡수. 후보 1 개 · 평균 164,286 원 | 분리기 폐기. 후보 1 개 + `MIXED_AMOUNTS` 표시 |
| P1 | 같은 거래처의 5 일·20 일 후보가 `CandidateKey` 를 공유해 재동기화에서 구별 불가 | 거래처·주기당 후보 하나로 복귀. 키 충돌이 사라진다 |
| P2 | 평일 매일 반복이 `WEEKLY` 다섯 개 | 단일 패스로 `BUSINESS_DAY` 하나 |
| P2 | `1/31·2/28·3/31` 과 `1/25·2/26·3/25` 가 후보 없음 | 정확 일자 조건이 없어져 중앙값 30 일로 잡힌다. **이것은 분리기가 만든 회귀였다** |
| P2 | 첫 앵커 실패 시 다른 월간 앵커 미탐색 | 앵커 루프가 사라졌다 |

**계약·문서 3 건도 남아 있었다.** 1 차 회신에서 반영했다고 답했으나 실제로 고치지 않은
것이 있다.

| 항목 | 상태 | 처리 |
| --- | --- | --- |
| `REC-01` 예시 순서 | 정렬 규칙 1 순위가 *"`needsReview` true 먼저"* 인데 예시는 `needsReview: false` 가 첫 번째였다 — **계약이 자기모순** | 정렬 규칙대로 재배치하고 순서 검증을 절차에 추가 |
| 급여 예시 `alternativeCategories` | 코드는 빈 배열로 고쳤는데 **예시를 안 고쳤다.** 절반만 고치고 완료로 답했다 | `[]` 로 수정 |
| `INF-003` 일괄 `needs_review = false` | 1 차 회신에 *"Spec 에 반영했습니다"* 라고 썼으나 **반영하지 않았다.** 지적을 이해한 것과 문서를 고친 것을 구분하지 않았다 | 컬럼별 값 표로 대체하고 일괄 기본값 금지를 명시 |

**계약 변경**: `reviewReason` 에 `MIXED_AMOUNTS` 를 추가했다. 기존 3 값으로는 *"금액이
섞였다"* 를 표현할 수 없었다. `REC-01` 이 `REVIEW` 이고 소비자가 0 건이라 비용은 없으나
`BE-012` 인수조건에 반영해야 한다.

**2026-09-09 (6) — 3차 재검토 반영**

방향(분리기 폐기 + 금액 경고)은 수용됐고 `P2` 두 건과 부수 지적 3 건을 고쳤다.

| # | 문제 | 처리 |
| --- | --- | --- |
| P2 | `amountVariance * 10000` 이 `long` 을 넘어 음수로 감싸였다. 편차 1.5×10^15 에서 기대 8571bp 대신 **-1969bp** 가 나오고 `Math.min` 이 복구하지 못해 `amountsLookMixed()` 가 `false` — **거짓 안전 판정**이다 | `BigInteger` 로 곱한다. 결과를 0 으로 보정하지 않는다 — 그것은 잘못된 판정을 숨긴다. `SampleStatistics` 가 같은 이유로 `BigInteger` 를 쓴다 |
| P2 | 새 `INF-003` 표가 `category_source` 를 *"분류가 정해진 행에만"* 이라 했는데, 같은 Spec §DB 영향과 `noMatch()` 는 **미분류도 `MERCHANT_RULE`** 이다. 표대로 하면 `NOT NULL` 계약을 못 채운다 | 출처는 *"누가 판정했는가"* 이고 *"분류에 성공했는가"* 가 아니라고 명시. `needs_review` 조건에 금액 혼합을 추가하고, `review_reason` 컬럼 목록도 4 개로 맞췄다 |
| 관측 | `candidateKeysAreUnique` 가 후보 0 개일 때 `0 == 0` 으로 **공허하게 통과**했다. 5 일·20 일 입력이 실제로 후보 0 개여서 *"보존했다"* 의 근거가 못 됐다 | 입력을 후보가 나오는 것(서로 다른 두 거래처)으로 바꾸고 `isNotEmpty()` 를 앞에 뒀다. 5 일·20 일 한계는 별도 관측 테스트로 분리 |
| 관측 | 한계를 *"일회성 지출이 많은 경우"* 로만 적었다. **일회성이 전혀 없어도** 같은 거래처에 월간 흐름이 둘이면 후보가 0 개다 | 두 경우를 표로 나눴다. **키 충돌 제거와 탐지 범위 축소를 구분**했다 |
| 관측 | 임계값을 *"정상은 35 % 아래, 섞인 경우만 50 % 초과"* 로 일반화해 적었다 | **판별식이 아니라 휴리스틱**으로 재서술하고 오탐·미탐 반례를 표로 넣었다 |

**반례 (리뷰 제시, 검산 일치)**

| 유형 | 입력 | 비율 |
| --- | --- | --- |
| 미탐 | 주간 10 만원 13 건 + 월간 15 만원 3 건 | 1842bp · 경고 없음 |
| 오탐 | 한 공과금의 `[10만, 10만, 10만, 40만]` | 8571bp · 경고 |

**`BE-012` 로 넘기는 것** — `amountsLookMixed()` 를 최종 `needsReview` 로 합성하는 경로가
아직 없다. ① 이 사실을 알리고 `ReviewReason`·API 문구는 갖췄으나 행을 조립하는 코드는
`BE-012` 범위다. 미분류·급여 불확실성·금액 경고가 동시에 있을 때 **단일 `reviewReason` 선택
규칙**도 그때 정한다. 사용자 확인 이후의 해제·재동기화 정책과 함께 검증한다.

**남은 것**
- **묶음 거절 시 상대방별 후보로 되돌릴 경로가 계약에 없다.** 비파괴 설계라 데이터는 남지만 `REC-02` 가 그것을 표현하지 못한다. §예외 상황의 *"`DETECTED` 로 되돌리는 경로가 없다"* 와 같은 뿌리다
- **마이그레이션은 `financial-service` 의 `V2` 다 (2026-09-09 확인)** — `S15P21A308-413` 이 Flyway 를 **서비스별 `V1` 하나로 재구성**했다 (`V2`·`V3` 삭제, `public_id` 를 `V1` 에 통합). `financial-service` 에는 `V1__init_financial.sql` 하나만 있으므로 다음은 `V2` 다.

  ```text
  backend/financial-service/src/main/resources/db/migration/V2__recurring_pattern_classification.sql
  ```

  **번호는 서비스마다 따로 센다.** `S15P21A308-224` 가 `simulation-service` 에 `V2__add_v6_storage_mapping.sql` 를 올렸지만 그것은 이 번호를 잡아먹지 않는다 — 디렉터리가 서비스별로 나뉘어 있고 이력 테이블도 `flyway_schema_history_{core,financial,simulation,notification}` 로 분리돼 있다. 같은 번호를 서비스별로 각자 쓴다.

  Docker 는 확보됐다 (Engine 29.7.2). `FlywayMigrationTest` 5건이 재구성된 `V1` 에서 통과하는 것도 확인했다.

  **파일을 만들기 직전에 `ls backend/financial-service/src/main/resources/db/migration/` 로 번호를 다시 확인한다.** 원격 브랜치 조회는 **푸시된 작업만** 보여주므로 계획 단계의 예약을 놓친다 — 실제로 이 Spec 을 쓰는 동안 번호가 `V4` → `V3` → `V2` 로 두 번 바뀌었다.

  `S15P21A308-224` 의 `SimulationStorageMigrationTest` 와 `src/test/resources/db/v1-storage-mapping-fixture.sql` 가 **기존 DB 에서 업그레이드하는 검증 패턴**을 만들어 뒀다. 같은 방식을 쓴다

## 남은 작업 및 인계

- **`INF-003` 골든 데이터셋 조율 (확인 필요)** — 스키마 소유 담당이 *"골든 데이터셋이 이 테이블에 행을 넣는다면 그쪽도 같이 갱신돼야 한다"* 고 지적했다. 이 Spec 은 `INF-003` 이 **거래를 공급하고 탐지가 패턴을 만든다**고 전제한다 — `recurring_pattern` 에 직접 INSERT 하면 `FR-NORM-004` 의 재현성 검증 대상을 우회한다. `FR-DATA-022` 는 Seed 에 *"반복비"* 포함만 요구하고 거래인지 패턴 행인지는 정하지 않았다. 직접 INSERT 하고 있다면 새 컬럼을 채워야 한다. 다만 **일괄 기본값을 넣으면 안 된다** (2026-09-09 리뷰 지적).

| 컬럼 | 값 |
| --- | --- |
| `category_source` | Rule 판정으로 만든 행이면 **성공·미분류 모두 `MERCHANT_RULE`** 이다. 출처는 "누가 판정했는가" 이고 "분류에 성공했는가" 가 아니다 — Rule 이 *"일치 항목 없음"* 을 판정한 것도 Rule 판정이며, 그래서 이 컬럼이 `NOT NULL` 로 성립한다 (§DB 영향, `CategoryClassifier.noMatch()`) |
| `occurrence_count` | 그 행의 근거 거래 수. 상수로 채우지 않는다 |
| `needs_review` | **행마다 다르다.** 다음 중 하나라도 해당하면 `true` — ① `suggested_category` 가 `UNCLASSIFIED` ② `category_confidence` 가 0.85 미만 ③ 급여 수취인 수가 불확실 ④ **금액 변동이 커 확인이 필요** (§핵심 설계 4-1) |
| `review_reason` | `needs_review` 가 참인 행에만. `UNCLASSIFIED` / `LOW_CONFIDENCE` / `PAYEE_COUNT_UNCERTAIN` / `MIXED_AMOUNTS`. 둘 이상 해당하는 행의 단일 값 선택 규칙은 `BE-012` 에서 정한다 |

**일괄 `needs_review = false` 는 미분류나 불확실한 급여 후보까지 확정된 것처럼 만든다** — `FR-NORM-009`·`FR-NORM-013` 이 확인 대상으로 남기라고 요구한 행들이 확인 목록에서 빠진다.

탐지 검증용 데이터셋과 화면·조회 검증용 fixture 는 **목적을 분리한다.** 조회 API 나 화면만 검증하는 테스트에서 패턴 행을 직접 넣는 것 자체는 문제가 아니지만, 그 fixture 로 탐지 정확도·재현성을 검증했다고 하지 않는다
- **DDL 적용 시점** — "데이터가 없어 backfill 불필요" 는 현재 상태 기준이다. `BE-005`·`BE-007` 이 거래를 넣기 전에 적용하는 편이 안전하다
- **`docs/ERD.sql` 컬럼 10개 반영** — 컬럼은 확정됐다. `financial` 스키마 소유 범위라 **반영 주체만 정하면 된다**
- **요구사항 9장 621행 `RecurringPattern` 행 갱신** — 현재 *"분류, 주기, 평균 금액, 근거 거래, 상태"* 뿐이라 위 컬럼들이 없다. 요구사항 정본 소유 범위
- **후보 상태 되돌리기 API 경로** — `FR-NORM-010` 충족을 위해 `REC-02` 계약에 추가 검토. 저장 원본은 컬럼 분리로 확보됐다
- **선행 대기** — `BE-005`·`BE-007` 거래 데이터, `BE-001` 공통 구조. 도착 전에는 골든 거래셋으로 규칙을 검증한다
- 이번 Spec 시점에는 구현·테스트를 실행하지 않았다. 구현 검증 기록은 작업 후 이 문서에 추가한다
