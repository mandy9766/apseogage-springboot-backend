# 카드 미리보기를 막는 세 가지를 푼다 — 지급 조건·실행 월 안내·입력 기준 12개

작성일: 2026-09-22

Jira: 없음 — 운영 실측 대응 (2026-09-22)

근거 Requirement:
- **FR-SCN-004** (카드 필수값 누락 시 폼 검증으로 **누락 항목과 입력 방법을 안내**해야 한다.
  필수값이 입력되지 않으면 Simulation 을 실행하지 않는다)
- **FR-SCN-007** (카테고리·검색 기반 카드 라이브러리에서 여러 카드를 선택하고 **목록 안에서
  직접 금액을 입력·수정**할 수 있어야 한다)
- **FR-SCN-003** (직접 편집 화면에서 고정 조건과 **추천 가능한 시점 범위**를 구분해 입력할 수 있어야 한다)
- **FR-TWIN-008** (모르는 값을 임의값으로 채우지 않는다 — §C 의 결정 원칙)

관련 API:
- CARD-08 미리보기 (`POST .../scenarios/{id}/preview`) — **계약 불변.**
  `422 INCOMPLETE_CARD_EXISTS` 조건이 좁아진다
- CARD-07 타임라인 (`PATCH .../scenarios/{id}/timeline`) — **계약 불변**
- CARD 프리셋 카탈로그 조회 — **스키마 불변.** 값만 채운다

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-22-stale-twin-version-recovery.md`
- `docs/specs/2026-09-22-assumption-form-prefill.md`

요구사항과 차이:
- 없음

API 변경 여부:
- **없음** (`schema.d.ts` 재생성 불필요 → contract CI 무영향)

Event Contract 변경 여부:
- 없음

DB 변경 여부:
- 없음

---

> 세 변경을 한 MR 로 낸다 (SDD §10). **셋 다 simulation-service 재배포가 필요하거나 그와
> 같은 화면을 고친다.** 따로 내면 배포를 세 번 한다.

---

# A. 매월 나가는 지출에 지급 조건을 요구하지 않는다

## A-1. 증상 — 미리보기가 항상 실패한다

운영 실측 (2026-09-22, nginx):

```
POST .../scenarios/scn_.../preview   422   (3회 연속)
```

DB 를 확인했다:

| 카드 | 상태 | `payment_terms` |
|---|---|---|
| 커피머신 구매 (`ONE_TIME`) | `READY` | `{mode: LUMP_SUM, installmentMonths: 1, upfrontRate: 0}` |
| **직원 채용 (`RECURRING`)** | **`INCOMPLETE`** | **`NULL`** |

## A-2. 원인 — 프론트와 백엔드가 다른 말을 한다

**백엔드** `CardPaymentTerms.java:17` :

```java
boolean required = "AMOUNT".equals(effect.unit()) && "OUT".equals(effect.direction());
```

돈이 나가는 금액 효과면 **전부** 지급 조건을 요구한다.

**프론트** `cardDraft.ts:149` · `editorInput.ts:42` :

```js
paymentTerms: allowsInstallment(preset) ? LUMP_SUM : null
// allowsInstallment = effectType === 'ONE_TIME_EXPENSE' && ...
```

**일회 지출에만 채운다. 매월 지출은 항상 `null` 을 보낸다.**

그래서 **매월 나가는 지출 카드를 하나라도 담으면 미리보기가 무조건 422** 다.
사용자가 화면에서 채울 방법도 없다.

## A-3. 결정 — 백엔드가 요구를 푼다

**매월 나가는 돈에는 일시불/할부 개념이 없다.** 같은 파일 `:30` 이 이미 그것을 안다:

```java
if ("INSTALLMENT".equals(mode) && ("RECURRING".equals(effect.effectType()) || ...)) invalid();
```

**할부가 불가능하다는 걸 알면서 지급 조건은 요구하는 모순**을 없앤다.

### ⚠️ 그냥 `required` 만 풀면 새로 깨진다 — 구현 전 발견

`:19` 에 이런 줄이 있다:

```java
if (raw == null) return !required;
if (!required) invalid();        // ← 값이 있는데 필수가 아니면 거부한다
```

그리고 프론트 `storedEffects.ts:164-172` 는 **매월 지출에도 `LUMP_SUM` 을 실어 보낸다**:

```js
if (!isAmountExpense(effect)) return { ...original, ...fields, enabled: true }
if (input.paymentMode === 'LUMP_SUM')
  return { ..., paymentTerms: { mode: 'LUMP_SUM', installmentMonths: 1, upfrontRate: 0 } }
// INSTALLMENT 만 ONE_TIME_EXPENSE 로 제한한다 (:174)
```

`required` 만 풀면 **이 편집 경로가 새로 422 가 된다.** 그래서 **"필수"와 "허용"을 나눈다**:

```java
boolean amountOutflow = "AMOUNT".equals(effect.unit()) && "OUT".equals(effect.direction());
boolean required = amountOutflow && !"RECURRING".equals(effect.effectType());
if (raw == null) return !required;
if (!amountOutflow) invalid();   // 금액 지출이 아닌데 지급 조건이 있으면 계약 위반
```

| 경우 | 지급 조건 없음 | 지급 조건 있음 |
|---|---|---|
| 일회 지출 (`ONE_TIME`, 금액, 유출) | **미완결** (기존과 같다) | 검증 후 통과 |
| **매월 지출 (`RECURRING`, 금액, 유출)** | **통과 (변경점)** | **통과** — 모양은 검증하고 `INSTALLMENT` 는 `:30` 이 계속 막는다 |
| 그 외 (비율·유입 등) | 통과 | **거부** (기존과 같다) |

### 운영 데이터 확인

```
effect_type | total | with_terms
ONE_TIME    |   183 |        183
RECURRING   |   101 |          0
```

**`RECURRING` + 지급 조건 조합이 운영에 0건**이다. 이번 변경으로 기존 데이터가 재해석되지 않는다.

### 채택하지 않은 대안

| 대안 | 기각 사유 |
|---|---|
| 프론트가 매월 지출에도 `LUMP_SUM` 을 보낸다 | 더 빠르지만 **"매월 나가는 돈의 일시불"** 은 뜻이 없는 값이다. 저장된 데이터에 거짓이 남는다 |
| `required` 만 풀고 `:19` 는 둔다 | 편집 경로(`storedEffects.ts:167`)가 새로 깨진다 |
| 미리보기에서 카드 검증을 건너뛴다 | 필수값 없는 카드로 계산한 그래프가 나간다. FR-SCN-004 위반 |

---

# B. 여러 시작 달을 후보로 주는 길을 보이게 한다

## B-1. 증상

3개월짜리 카드로 **1월·2월을 고르면** 프론트가 막는다 —
`editorInput.ts:73` : `같은 카드의 실행 기간이 겹쳐요.`

사용자 기대: *"1월부터 3개월 할지, 2월부터 3개월 할지 골라줘."*

## B-2. 확인 — 규칙은 맞고, 길이 안 보인다

**겹침 금지 자체는 옳다.** 1월·2월을 **시작 달**로 고르면 그것은 "1월에 한 번, 2월에 또 한 번"
이고, 3개월씩이면 2·3월에 효과가 **두 번 계산**된다.

사용자가 원하는 "후보 중 택1" 은 **이미 구현돼 있다** — `simulation.tsx:575` :

```js
const si = (choosingAllowed ? allowed[n] : p.starts).indexOf(mk)
```

`알아서 정해주세요` 를 켜면 왼쪽 달력이 **허용 월**을 고르는 칸으로 바뀌고,
허용 월에는 **겹침 검사가 없다** (`editorInput.ts:76-78` 은 범위만 본다).

```
1. 기간 3달        2. 시작 달 1개만 (2027-01)
3. 알아서 정해주세요 켜기   4. 2027-02 추가 (겹쳐도 통과)
```

## B-3. 결정 — 규칙은 두고 안내를 고친다

**겹침 금지를 풀지 않는다.** 풀면 효과가 중복 계산된다.

**① 칸 머리글이 모드를 따라간다** (`simulation.tsx:720` 이 지금 고정 문구다)

```
맡기기 꺼짐 → 시작 달 · 여러 번 고를 수 있어요
맡기기 켜짐 → 허용 월 · 이 중에서 골라드려요
```

**② 겹침 오류가 해결 방법을 말한다** (`editorInput.ts:73`)

```
지금 : 같은 카드의 실행 기간이 겹쳐요.
고친 뒤: 같은 카드의 실행 기간이 겹쳐요. 한 달만 고른 뒤
        '알아서 정해주세요'를 켜면 여러 달 중에서 골라드려요.
```

FR-SCN-004 가 요구하는 **"누락 항목과 입력 방법을 안내"** 가 지금은 앞부분만 있다.

### 채택하지 않은 대안

| 대안 | 기각 사유 |
|---|---|
| 겹침 금지를 없앤다 | 같은 카드가 두 번 실행되며 효과가 중복 계산된다. 서버도 `422 INVALID_EXECUTION_MONTHS` 로 막는다 |
| 겹치면 자동으로 맡기기로 바꾼다 | 사용자가 고르지 않은 모드로 조용히 넘어간다 |

---

# C. 입력 기준 미정 12개를 확정한다

## C-1. 증상

카드 라이브러리에서 **26개 중 12개가 담기지 않는다.** 화면에 `입력 기준 확인 필요` 가 뜬다
(`publicCatalog.ts:82`). 카탈로그가 `UNRESOLVED` 를 들고 있어서다.

## C-2. 결정 — 사용자가 12개를 확정했다 (2026-09-22)

각 카드의 미정 사유는 `StaticCardPresetCatalog.java` 에 문장으로 남아 있었다.
**12개 중 7개가 "두 의미 중 어느 쪽이냐"** 였고, **한 카드에 한 의미만 담는** 원칙으로 정했다.

| # | 카드 | 효과 종류 | 단위 | 금액 기준 | 방향 | 비율 기준 |
|---|---|---|---|---|---|---|
| 1 | 급여 인상 · 보너스 | `RECURRING_EXPENSE` | `KRW` | `MONTHLY` | `INCREASE` | — |
| 2 | 근무시간 변경 | `RECURRING_EXPENSE` | `KRW` | `MONTHLY` | `INCREASE` | — |
| 3 | 리모델링 · 유지보수 | `ONE_TIME_EXPENSE` | `KRW` | `TOTAL` | `INCREASE` | — |
| 4 | 광고비 집행 | `RECURRING_EXPENSE` | `KRW` | `MONTHLY` | `INCREASE` | — |
| 5 | 신메뉴 출시 | `ONE_TIME_EXPENSE` | `KRW` | `TOTAL` | `INCREASE` | — |
| 6 | 가격 인상 | `REVENUE_RATE_CHANGE` | `RATE` | `MONTHLY` | `INCREASE` | `BASELINE_REVENUE` |
| 7 | 멤버십 · 쿠폰 | `REVENUE_RATE_CHANGE` | `RATE` | `MONTHLY` | `DECREASE` | `BASELINE_REVENUE` |
| 8 | 배달앱 입점 | `EXPENSE_RATE_CHANGE` | `RATE` | `MONTHLY` | `INCREASE` | `BASELINE_REVENUE` |
| 9 | 보험 · 세금 정리 | `RECURRING_EXPENSE` | `KRW` | `MONTHLY` | `DECREASE` | — |
| 10 | 원재료 거래처 변경 | `EXPENSE_RATE_CHANGE` | `RATE` | `MONTHLY` | `DECREASE` | `BASELINE_OPERATING_EXPENSE` |
| 11 | 재고 관리 개선 | `ONE_TIME_EXPENSE` | `KRW` | `TOTAL` | `INCREASE` | — |
| 12 | 원재료비 상승 | `EXPENSE_RATE_CHANGE` | `RATE` | `MONTHLY` | `INCREASE` | `BASELINE_OPERATING_EXPENSE` |

### 결정 원칙

**한 카드에 한 의미만 담는다.** 둘 다 담으면 입력할 때 헷갈리고, 결과에서 어느 쪽으로
계산됐는지 추적할 수 없다.

**두 번째 의미는 이미 확정된 카드로 흘려보낸다.**

| 흘려보낸 의미 | 받는 카드 |
|---|---|
| 일회성 보너스 · 거래처 전환 비용 · 단발 이벤트비 | `돌발 지출` (`ONE_TIME_EXPENSE`/`TOTAL`) |
| 정기 유지비 · 월 사용료 | `장비 렌탈` (`RECURRING_EXPENSE`/`MONTHLY`) |

**서로 반대인 카드는 짝을 맞췄다.**

```
가격 인상 (매출 +%)      ↔  멤버십·쿠폰 (매출 −%)
원재료비 상승 (원가 +%)  ↔  원재료 거래처 변경 (원가 −%)
```

### 사용자에게 알린 한계 (이의 없음)

1. **근무시간 변경을 `INCREASE` 로 고정한다.** 시간을 **줄이는** 시나리오에는 맞지 않는다
2. **배달앱 입점은 수수료만 받는다.** 매출 증가 효과는 이번 범위 밖 — 필요하면 `가격 인상`
   카드를 함께 배치해 표현한다
3. **카드 이름 `급여 인상 · 보너스` 를 바꾸지 않는다.** 추천값은 월 증액만이라 이름과
   어긋나지만, 이름 변경은 사용자가 지시하지 않았다

## 3. 구현 범위

| 파일 | 변경 |
|---|---|
| `backend/.../card/domain/CardPaymentTerms.java` | **A** — 필수와 허용을 나눈다 |
| `backend/.../card/infrastructure/StaticCardPresetCatalog.java` | **C** — 12개를 `resolved` 로 |
| `frontend/src/pages/ui/simulation.tsx` | **B** — 칸 머리글이 모드를 따라간다 |
| `frontend/src/features/scenario-draft/editorInput.ts` | **B** — 겹침 오류에 해결 방법 |
| 백엔드·프론트 테스트 | 아래 §6 |

새 파일·클래스·테이블·설정 항목·Migration·환경변수를 만들지 않는다.

## 4. 제외 범위

| 제외 | 이유 |
|---|---|
| **겹침 금지 규칙 제거** | 효과가 중복 계산된다. 서버도 같은 이유로 막는다 |
| **배달앱 매출 증가 효과** | 사용자가 예측할 수 없는 값이다. 넣으라고 하면 찍어 넣게 된다 |
| **`급여 인상 · 보너스` 이름 변경** | 사용자 지시 없음 |
| **프론트가 매월 지출에 `LUMP_SUM` 을 보내기** | 뜻이 없는 값을 저장하게 된다 (§A-3 대안표) |
| **`min`/`max` 등 입력 범위 신설** | `InputDefinition` 에 그 필드가 없다. 프론트 `editable` 판정이 여전히 막히면 별도 작업 — §7 |

## 5. 핵심 설계

**A 는 "필수"와 "허용"을 분리한다.** 요구를 푸는 것과 값을 거부하는 것은 다른 판단이다.
둘을 한 불리언으로 묶어 두어서, 요구를 푸는 순간 멀쩡한 입력이 거부되는 구조였다.

**B 는 규칙이 아니라 안내를 고친다.** 사용자가 원하는 동작이 이미 있는데 보이지 않았다.
없는 기능을 만드는 것이 아니라 있는 길에 표지판을 세운다.

**C 는 값만 바꾼다.** `unresolved(...)` 를 `resolved(...)` 로 바꾸면 `mappingResolved` 가
`true` 가 되고 `rateBasis` 를 받는다. 구조·계약·스키마는 그대로다.

**트랜잭션·동시성·멱등성.** 해당 없음 — 순수 검증 로직과 정적 카탈로그다.

## 6. 테스트 기준

### 백엔드 `simulation-service`

**A — 정상 흐름**
1. `RECURRING` + 금액 유출 + 지급 조건 **없음** → 완결로 판정 *(이번 변경점)*
2. `RECURRING` + 금액 유출 + `LUMP_SUM` → 완결로 판정 *(편집 경로 회귀 방지)*

**A — 실패 흐름**
3. `ONE_TIME` + 금액 유출 + 지급 조건 없음 → **여전히 미완결** (규칙 유지)
4. `RECURRING` + `INSTALLMENT` → **여전히 거부** (`:30` 유지)
5. 비율 효과에 지급 조건이 있으면 → **여전히 거부**

**C**
6. 카탈로그 26개 전부 `PresetInputValidator` 를 통과한다
7. `UNRESOLVED` 를 가진 프리셋이 **0개**
8. 비율 카드 4개(가격 인상·멤버십·배달앱·거래처 변경·원재료비 상승)에 `rateBasis` 가 있다
9. §C-2 표의 12개 값이 그대로 저장돼 있다

### 프론트엔드

10. 맡기기가 꺼져 있으면 머리글이 `시작 달 · 여러 번 고를 수 있어요`
11. 맡기기를 켜면 머리글이 `허용 월 · 이 중에서 골라드려요`
12. 겹치는 시작 달을 넣으면 오류 문구에 `알아서 정해주세요` 안내가 포함된다
13. 시작 달 1개 + 겹치는 허용 월 여러 개 → **통과한다** (사용자가 원한 흐름)

### 실행

```bash
./gradlew :simulation-service:test --console=plain
cd frontend && npx tsc --noEmit && npm run lint && npx vitest run && npm run build
```

**착수 전 베이스라인을 확립한다.** 2026-09-21 에 베이스라인 없이 고쳐서 실패 55개의
원인을 가르지 못한 적이 있다.

## 7. 남는 문제

1. **프론트 `editable` 판정이 `min`/`max` 를 본다** (`publicCatalog.ts:78`). `InputDefinition`
   에는 그 필드가 없어 Gateway DTO 어딘가에서 채워진다. C 를 적용한 뒤에도 담기가 막히면
   그 경로를 따로 확인해야 한다 — **구현 중 반드시 실측한다**
2. **근무시간 변경의 감소 방향** — 한 카드로 양방향을 표현할 수 없다
3. **배달앱 입점의 매출 증가 효과** — 별도 설계 필요
4. **분석 화면을 떠나도 Twin 버전 고정이 남는다** —
   `docs/specs/2026-09-22-stale-twin-version-recovery.md` §9-1 에서 이어진다
5. **`simulationReady` 와 `readiness` 이중화** — 가정 확인 없이도 시뮬레이션이 열린다
