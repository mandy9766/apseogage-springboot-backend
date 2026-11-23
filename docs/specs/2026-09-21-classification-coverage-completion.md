# 미분류를 끝까지 줄인다 — 어휘·프롬프트·인증거래 제외·카테고리 2종 추가

작성일: 2026-09-21

근거 Requirement:
- FR-NORM-009 (분류하지 못한 거래는 미분류로 보존 — 임의 분류하거나 숨기지 않는다)
- FR-NORM-011 (AI 분류 시 신뢰도·근거 표시, 사용자 확인 전 확정 현금흐름 미반영)
- FR-NORM-005 (임대료·급여·대출/리스·공과금·구독·식자재 후보를 제시해야 한다)
- FR-NORM-013 (확인 화면은 미분류·낮은 신뢰도를 우선 노출)

관련 API:
- TX-01 · TX-02 · TX-11 (응답의 `category` 허용값 2개 추가)

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-21-general-transaction-classification-320.md`
- `docs/specs/2026-09-21-initial-bulk-classification.md`
- `docs/specs/2026-09-21-transaction-description-visible.md`

요구사항과 차이:
- 없음

API 변경 여부:
- **있음.** `TransactionCategory` 에 `DEBT_PRINCIPAL` · `FINANCE_INCOME` 추가 (기존 값 불변)

Event Contract 변경 여부:
- 없음

DB 변경 여부:
- **없음.** `cash_flow_event.category` 에 CHECK 제약이 없다 (2026-09-21 운영 DB 확인). Migration 불필요

---

## 1. 남은 미분류의 정체 (운영 business 2 실측)

앞선 두 작업(일괄 분류 + 어휘 6개)으로 미분류가 205 → 56 까지 줄었다. 남은 것을 전수 조사했다.

| 적요 | 건수 | 금액대 | 왜 못 하나 |
|---|---|---|---|
| `대출이자 상환` | 12 | 6.7만~11.4만 | **프롬프트.** "대출/상환만이면 UNKNOWN" 이 "이자면 FINANCE_COST" 를 이긴다 |
| `대출원금 상환` | 12 | 103만~108만 | **카테고리 없음.** 부채 원금 상환은 비용이 아니다 |
| `예금이자` (입금) | 4 | 1.44만 | **카테고리 없음.** 이자 *수익* 이 없다. `FINANCE_COST` 는 비용이라 IN 에 못 쓴다 |
| `앞서가게 NNNN` | 13 | **전부 1원** | 계좌 소유 확인용 1원 입금. 매출도 비용도 아니다 |
| `주방설비 구매` | 1 | 320만 | 어휘에 `설비` 가 없다 |
| `인테리어 보수` | 1 | 245만 | 어휘에 `인테리어` 가 없다 |
| `교육용 테스트 거래` | 3 | 1만~100만 | 시연용 더미 |

## 2. 결정

### 2-1. 프롬프트 우선순위 정정 (12건)

`이자`·`원금` 이 함께 올 때의 판정을 **"대출/상환만이면 UNKNOWN" 보다 먼저** 둔다.
지금은 뒤에 있어 모델이 앞 문장을 먼저 적용한다 (2026-09-21 실측: `대출+이자+상환` → UNKNOWN 0.5).

### 2-2. 어휘 `설비` · `인테리어` 추가 (2건)

둘 다 `FACILITY` 로 매핑한다. 일반 회계 용어이고 거래처 실명이 아니므로 Safe Context 를 깨지 않는다.

### 2-3. 1원 소유확인 입금 제외 (13건)

**분류하지 않고 분석에서 제외한다.** 매출도 비용도 아닌 시스템 거래다.

식별 조건 — 셋을 **모두** 만족할 때만:

```
amount = 1  AND  direction = 'IN'  AND  description 가 소유확인 문구로 시작
```

소유확인 문구는 `OwnershipAuthText.value()` 다. 이미 `AccountVerificationStartService:212` 가
입금을 찾을 때 같은 술어(`description().startsWith(authText.value())`)를 쓴다 —
**새 판정 기준을 만들지 않고 그 조건을 그대로 재사용한다.**

`is_excluded = true`, `exclude_reason = 'OTHER'` 로 표시한다. 숨기는 것이 아니라 제외 표시이며
사용자가 화면에서 되돌릴 수 있다 (FR-NORM-009 의 "숨기지 않는다" 를 지킨다).

> `교육용 테스트 거래` 3건은 **건드리지 않는다.** 금액이 1만~100만이라 실제 거래와 구분할
> 결정적 근거가 없다. 시드 데이터를 지우는 것이 맞지 분류 규칙이 할 일이 아니다.

### 2-4. 카테고리 2종 추가 (16건)

| 값 | 화면 라벨 | 왜 필요한가 |
|---|---|---|
| `DEBT_PRINCIPAL` | 부채 원금상환 | 원금 상환은 **비용이 아니라 부채 감소**다. 기존 12개 중 어디에 넣어도 비용이 부풀려진다 |
| `FINANCE_INCOME` | 금융수익 | 이자 *수익*. `FINANCE_COST` 를 IN 에 쓰면 `compatible()` 이 막고, 통과시키면 비용이 음수로 섞인다 |

**비용 집계에 섞이지 않는다.** 집계 코드가 `MATERIAL_COST` 처럼 **카테고리 이름을 개별 지정**해
합산한다 (`MetricAssembler` · `AnomalyDetectionService` · `FinancialContextReader`).
"SALES 가 아니면 비용" 같은 여집합 규칙이 없어 새 값이 조용히 비용이 되지 않는다.

`compatible()` 에 IN 허용 집합으로 `FINANCE_INCOME` 을 더한다.
`DEBT_PRINCIPAL` 은 OUT 전용이라 기존 규칙(IN 금지)에 자동으로 걸린다.

### 2-5. 채택하지 않은 대안

| 대안 | 기각 사유 |
|---|---|
| 원금 상환을 `FINANCE_COST` 로 | 원금은 비용이 아니다. 금융비용이 10배 부풀려진다 (원금 103만 vs 이자 6.7만) |
| 예금이자를 `SALES` 로 | 매출이 아니다. 매출 지표가 오염된다 |
| 1원 입금을 `INTERNAL_TRANSFER` 로 | 내부이체가 아니다. 의미가 틀린 분류는 미분류보다 나쁘다 |
| 금액 1원이면 무조건 제외 | 1원 거래가 전부 소유확인은 아니다. 문구·방향을 함께 본다 |

## 3. 구현 범위

| 파일 | 변경 |
|---|---|
| `transaction/domain/TransactionCategory.java` | `DEBT_PRINCIPAL` · `FINANCE_INCOME` 추가 |
| `transaction/domain/GeneralClassificationPolicy.java` | 어휘 `설비`·`인테리어`→`FACILITY`, `compatible()` IN 허용에 `FINANCE_INCOME` |
| `transaction/application/BulkClassificationPass.java` | 소유확인 1원 입금 제외 단계 |
| `transaction/infrastructure/GeneralClassificationReader.java` | 소유확인 입금 조회·제외 쓰기 |
| `gateway/transaction/TransactionContract.java` | `CATEGORIES` 에 2개 추가 |
| `ai/ai-service/app/api/schemas.py` | `GeneralCategory` 2개, 어휘 `설비`·`인테리어` |
| `ai/ai-service/app/api/routes.py` | 프롬프트 우선순위 정정 + 새 카테고리 안내 |
| `frontend/.../transaction-review/model.ts` | 카테고리 목록·라벨 |
| `docs/api-spec/endpoints/tx.md` | 허용값 2개 |
| `frontend/src/shared/api/schema.d.ts` | 생성 파일 재생성 |

## 4. 영향 범위

| 구분 | 영향 |
|---|---|
| 서비스 | financial-service · gateway-api · ai-service |
| 무영향 | Auth / Simulation / Notification |
| DB Schema · Migration · Kafka Topic · 인프라 | **변경 없음** |
| API | `category` 허용값 2개 추가. 기존 값·필드 불변 — 하위 호환 |
| 비용·매출 집계 | **불변.** 새 카테고리는 어떤 집계에도 포함되지 않는다 (§2-4) |

## 5. 검증

```bash
./gradlew :financial-service:test --tests "*Classification*" --tests "*BulkClassification*" --console=plain
./gradlew :gateway-api:test --tests "*Transaction*" --console=plain
cd ai/ai-service && uv run pytest tests/test_general_classification.py
git diff --exit-code -- frontend/src/shared/api/schema.d.ts
```

**실 AI 재확인** — 바뀐 프롬프트로 이미지를 빌드해 로컬에 띄우고 실제 조합을 호출한다.
목킹한 테스트만으로는 프롬프트 우선순위가 고쳐졌는지 증명되지 않는다 (2026-09-21 실측으로 확인한 문제다).

## 6. 남는 문제

1. **`교육용 테스트 거래` 3건** — 시드 데이터다. 분류 규칙이 아니라 시드에서 정리할 일.
2. **한국어 토큰 경계** — `임대료` 의 `임대` 처럼 접미사가 붙으면 정규식 경계가 막는다.
   현재는 어휘를 늘려 우회하고 있다. `contains` 로 바꾸면 근본 해결이지만 오탐 범위를
   따로 검증해야 한다.
3. **`DEBT_PRINCIPAL` 의 현금흐름 의미** — 원금 상환은 실제 현금 유출이라
   `affects_cash_balance` 는 true 가 맞다. 다만 손익 지표에서는 빠져야 한다.
   현재 집계가 카테고리를 개별 지정하므로 자동으로 빠지지만, 앞으로 "전체 비용" 류 지표를
   만들 때 이 값을 포함하지 않도록 주의해야 한다.
