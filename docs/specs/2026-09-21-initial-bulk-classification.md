# 최초 동기화에서 거래를 먼저 분류하고, 못 한 것만 미분류로 남긴다

작성일: 2026-09-21

근거 Requirement:
- FR-NORM-009 (**분류하지 못한** 거래는 미분류로 보존해야 한다 — 임의 분류하거나 숨기지 않는다)
- FR-NORM-013 (최초 분석 확인 화면은 **미분류·낮은 신뢰도** 거래를 우선 노출해야 한다)
- FR-NORM-011 (AI 분류 사용 시 신뢰도와 근거를 표시하고 사용자 확인을 받는다. **미확인 AI 추정은 확정 현금흐름에 반영하지 않는다**)
- FR-NORM-008 (사용자 확정 분류를 Rule·AI 추정보다 우선한다)

관련 API:
- 없음 (신규 엔드포인트 없음. TX-11/FIN-I37 단건 제안 경로는 그대로 둔다)

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-21-general-transaction-classification-320.md` (AI-007 / S15P21A308-320)

요구사항과 차이:
- **있음.** 이전 Spec 이 요구사항보다 좁은 범위를 택했다. §2 참조

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

DB 변경 여부:
- 없음 (`classification_confidence` · `review_status` · `classification_source` 컬럼이 이미 있다. Migration 불필요)

---

## 1. 증상

배포 후 운영(business 2) 상태다.

```
UNKNOWN    / UNCLASSIFIED / 미확정   339건
PAYROLL    / USER_INPUT   / 확정       1건   ← 사람이 손으로
FIXED_OPEX / USER_INPUT   / 확정       1건   ← 사람이 손으로
```

**AI 가 분류한 것은 0건이다.** 화면은 "확인할 거래 224건" 을 띄운다.

AI 자체는 정상이다. 운영 AI 서비스를 직접 호출해 확인했다.

```
POST /internal/ai/transaction-classifications/general
  {"direction":"OUT","memoKeywords":["급여"]}
  → {"category":"PAYROLL","confidence":0.95,"reason":"..."}   1.0초

  {"direction":"OUT","memoKeywords":["식자재"]}
  → {"category":"MATERIAL_COST","confidence":0.95,"reason":"..."}  1.0초
```

**불리지를 않는다.**

### 1-1. 일괄 분류의 실효 (운영 실측)

허용 어휘가 실제 거래 적요에 얼마나 잡히는지 운영 DB 에서 셌다.
키워드가 없으면 `suggest` 가 AI 를 부르지 않고 `UNKNOWN` 으로 끝나므로, 이 비율이 곧 상한이다.

```
business 2 미분류 339건 중 허용 키워드가 잡히는 건  224건 (66%)
```

나머지 115건은 이번 변경 후에도 미분류로 남는다 — 그것이 FR-NORM-009 가 말하는
"분류하지 못한 거래" 다.

## 2. 요구사항과 이전 Spec 의 차이

이전 Spec(320)은 범위를 이렇게 좁혔다.

> 기존 POS 및 일반 계좌 거래는 기존 분류 대화상자의 **명시적 제안 요청**으로 처리한다.
> **원장 조회만으로 LLM 을 호출하거나 일괄 갱신하지 않는다.**
> 프론트 제안 조회는 자동 실행 대신 **명시적 단건 요청으로 정했다.**

이유(사용자가 보지 않은 거래의 LLM 호출 방지)는 타당하다. 그러나 요구사항을 충족하지 못한다.

| Requirement | 요구 | 현재 |
|---|---|---|
| FR-NORM-009 | "분류하지 **못한**" 거래가 미분류 — 시도가 선행한다 | 시도 자체를 안 한다. 전부 "시도 안 함" |
| FR-NORM-013 | 확인 화면이 **낮은 신뢰도** 거래를 우선 노출 | `classification_confidence` 가 전 건 `null`. 정렬 기준이 없다 |
| FR-NORM-008 | 사용자 확정이 **Rule·AI 추정보다** 우선 | 비교 대상인 Rule·AI 추정이 존재하지 않는다 |

또한 사용자가 한 건씩 직접 분류할 것이라면 AI 를 경유할 이유가 없다 — 분류 대화상자에서 바로 고르는 것보다 클릭이 늘어난다.

> **이 Spec 은 320 의 결정을 뒤집는다.** 320 은 다른 담당자가 사용자 승인을 받아 정한 범위다.
> 2026-09-21 사용자 지시로 요구사항 우선 적용하되, **팀 확인이 남아 있다** (CLAUDE.md §1).

## 3. 결정

**최초 동기화(`INITIAL_SYNC`) 수집이 끝난 직후 미분류 거래를 1회 일괄 분류한다.**

판정은 **320 이 만든 `GeneralClassificationService.suggest` 를 그대로 호출**한다. 새 판정 로직을 만들지 않는다. 그 안에 이미 사다리가 있다.

```
사용자 확정 / 저장된 규칙  → 그대로 유지            (FR-NORM-008)
규칙 일치                  → MERCHANT_RULE, 신뢰도 1
허용 키워드 없음           → UNKNOWN                (FR-NORM-009)
AI 호출 → 검증 통과        → AI_INTERPRETED
AI 신뢰도 < 0.60 / UNKNOWN / 방향 불일치 → UNKNOWN  (FR-NORM-009)
```

임계값 `0.60` 은 320 이 정한 값을 그대로 쓴다. 새로 정하지 않는다.

### 3-1. 저장 규칙

`suggest` 는 읽기 전용이다. 일괄 경로만 결과를 원장에 쓴다.

| 컬럼 | 값 |
|---|---|
| `category` | 제안 분류. `UNKNOWN` 이면 그대로 `UNKNOWN` |
| `classification_source` | `MERCHANT_RULE` / `AI_INTERPRETED` / `UNCLASSIFIED` |
| `classification_confidence` | 제안 신뢰도 |
| `user_confirmed` | **항상 `false`** |
| `review_status` | **`NEEDS_REVIEW` 유지** |

`user_confirmed=false` 와 `review_status=NEEDS_REVIEW` 를 유지하는 것이 FR-NORM-011 의
"미확인 AI 추정은 확정 현금흐름에 반영하지 않는다" 를 지키는 지점이다.
**분류가 채워져도 확인 대상에서 빠지지 않는다.**

### 3-2. 쓰지 않는 대상

- `user_confirmed = true` 인 거래 — 사용자 결정을 덮지 않는다 (FR-NORM-008)
- `classification_source` 가 `USER` / `USER_INPUT` 인 거래
- 이미 `AI_INTERPRETED` / `MERCHANT_RULE` 로 채워진 거래 — **재실행해도 다시 부르지 않는다** (멱등)

### 3-3. 채택하지 않은 대안

| 대안 | 기각 사유 |
|---|---|
| 목록 조회 때마다 AI 호출 | 같은 거래를 화면 열 때마다 호출한다. 비용·지연이 사용자 행동에 비례해 늘어난다 |
| `user_confirmed=true` 로 저장 | FR-NORM-011 위반. AI 추정이 확정 현금흐름에 들어간다 |
| 신규 "일괄 제안" 화면·API | 화면·계약이 늘어난다. 최초 동기화에 이미 "거래 분류하기" 단계가 있다 |
| 320 을 되돌린다 | 320 의 단건 경로는 사후 수정에 여전히 필요하다. 없애지 않는다 |

## 4. 구현 범위

붙이는 자리는 `SyncJobWorker` 가 수집 완료 후 반복 탐지를 부르는 지점이다 (현재 565~570행).

```java
if (updated > 0 && counts.normalized + counts.normalizedAlready > 0) {
    try { recurring.afterCollection(job.businessId(), job.storeId()); }
    catch (RuntimeException failed) { log.warn("recurring.detection.skipped code=DETECTION_FAILED"); }
    // ← 여기에 일괄 분류를 같은 방식으로 붙인다
}
```

| 파일 | 변경 |
|---|---|
| `transaction/application/BulkClassificationPass.java` | **신규.** 미분류 조회 → `suggest` 호출 → 저장 |
| `transaction/infrastructure/GeneralClassificationReader.java` | 미분류 목록 조회 · 분류 결과 쓰기 추가 |
| `sync/application/SyncJobWorker.java` | 수집 완료 후 1회 호출 |

### 4-1. 지켜야 할 것

- **LLM 호출을 DB 트랜잭션 안에 두지 않는다.** 320 이 같은 원칙을 지킨다
  (`No long DB transaction around LLM`). 건별로 조회 → 호출 → 짧은 쓰기로 끊는다
- **실패해도 동기화를 실패시키지 않는다.** 반복 탐지와 같이 `catch` 후 경고 로그만 남긴다.
  분류는 보조 기능이고, 실패하면 전부 미분류로 남을 뿐 데이터가 깨지지 않는다
- **건수 상한을 둔다.** 한 Job 에서 처리할 최대 건수를 설정값으로 두고, 넘으면 남긴다.
  224건 × 1초 = 약 4분이다. 상한이 없으면 대량 계정에서 Job 이 lease 만료로 회수된다
- **사용자 결정 경합을 다시 확인한다.** `suggest` 가 이미 `CLASSIFICATION_SCOPE_CHANGED` 로
  검사한다. 저장 직전 `user_confirmed` 를 한 번 더 확인한다

## 5. 영향 범위

| 구분 | 영향 |
|---|---|
| 서비스 | financial-service (+ 내부 REST 로 ai-service 호출) |
| 무영향 | Gateway / Auth / Simulation / Notification |
| API 계약 · DB Schema · Kafka Topic · 인프라 | 변경 없음 |
| 신규 설정값 | 일괄 분류 최대 건수 (`.env.example` 반영) |
| 화면 | "확인할 거래 N건" 은 **줄지 않는다** (미확인 유지). 목록에 분류·신뢰도·근거가 채워진다 |
| 외부 비용 | 최초 동기화 1회당 미분류 건수만큼 LLM 호출 |

**Twin 숫자는 바뀌지 않는다.** 미분류 집계는 `category='UNKNOWN'` 기준인데, AI 가 분류에
성공한 건은 `UNKNOWN` 이 아니게 되므로 "확인할 거래" 수치는 내려간다.
`user_confirmed` 는 그대로라 확정 현금흐름·월평균에는 영향이 없다.

> 위 두 문장이 서로 다른 말을 한다. 화면의 "확인할 거래" 는 `unclassifiedCount`
> (= `category` 기준) 를 쓰므로 **줄어든다.** 미확인 건수를 보여주려면 별도 지표가 필요하다.
> 이번 범위에서 지표를 새로 만들지 않고, 줄어드는 동작을 그대로 둔다 — §7-1.

## 6. 검증

```bash
# 1. 신규 단위·통합 테스트
./gradlew :financial-service:test --tests "*BulkClassification*" --console=plain

# 2. 회귀 — 분류·동기화·Twin 경로
./gradlew :financial-service:test --tests "*Classification*" --tests "*SyncJob*" --tests "*Twin*" --console=plain

# 3. 운영 대조 (배포 후, 읽기 전용)
#    classification_source 분포가 UNCLASSIFIED 일변도에서 벗어났는지
select classification_source, count(*) from financial.cash_flow_event
 where business_id=2 group by 1;
```

덮어야 할 경우: 사용자 확정 거래를 덮지 않는다 / 재실행 시 AI 를 다시 부르지 않는다(멱등) /
AI 실패 시 동기화가 성공으로 끝난다 / 상한 초과 시 남은 건이 미분류로 보존된다 /
신뢰도 0.60 미만이 `UNKNOWN` 으로 남는다.

## 7. 남는 문제

1. **"확인할 거래" 수치의 의미가 바뀐다.** 지금은 `category='UNKNOWN'` 건수다. 일괄 분류 후에는
   "AI 가 제안했지만 사용자가 확인하지 않은" 건이 여기서 빠진다. FR-NORM-013 이 요구하는
   "미분류·낮은 신뢰도 우선 노출" 을 온전히 하려면 **미확인 건수**를 쓰는 편이 맞다.
   지표 정의 변경이라 이번 범위에 넣지 않는다.
2. ~~허용 키워드에 `임대료` 가 없다~~ — **확인 결과 문제 없다.** `CLASSIFICATION_SAFE_KEYWORDS`
   에 `임대` 가 있다 (`임대료` 가 아니라 `임대`). 어휘는 두 집합의 합이라 충분하다.
3. **MOCK 소스가 실계좌와 섞여 있다** (이전 Spec 에서 이월).
