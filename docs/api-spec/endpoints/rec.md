# 반복 거래 API

> ID 접두사: `REC` · 등록 3건 · 기준 버전: v1.5

반복 후보 확인·수정·확정 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `REC-01` | 반복 거래 후보 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/recurring-candidates` | `구현됨` | 박상은 |
| `REC-02` | 반복 후보 확인·수정·제외 | `PATCH` | `/businesses/{businessId}/stores/{storeId}/recurring-candidates/{candidateId}` | `구현됨` | 박상은 |
| `REC-03` | 반복 후보 일괄 확정 | `POST` | `/businesses/{businessId}/stores/{storeId}/recurring-candidates/bulk-confirm` | `구현됨` | 박상은 |

## 상세 명세

> 상태: `구현됨` · 담당자: 박상은 · Notion 상세 계약 이관본

## [REC-01] 반복 거래 후보 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-NORM-004, FR-NORM-005, FR-NORM-007, FR-NORM-008, FR-NORM-009, FR-NORM-011 |
| 관련 이벤트 | 없음 |

거래일 · 금액 · 상대방 · 적요 · 주기로 탐지한 반복 후보를 분류 · 주기 · 평균 금액 · 근거 거래와 함께 제시합니다. 직원 수는 확정하지 않고 급여성 반복 수취인 수만 후보로 제시합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/recurring-candidates
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Query Parameter

`/api/v1/businesses/biz_01JAV8/stores/str_01JAV8/recurring-candidates?status=DETECTED`

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| status | 후보 상태 필터. `DETECTED` \| `CONFIRMED` \| `MODIFIED` \| `EXCLUDED` | String(ENUM) | X | `DETECTED` |
| page | 페이지 번호 (0부터). [공통 규약](../common.md#4-목록--페이지네이션) | number | X | 0 |
| size | 페이지 크기 (기본 20, 최대 100). [공통 규약](../common.md#4-목록--페이지네이션) | number | X | 20 |

정렬 기준은 클라이언트가 지정하지 않는다. **서버가 고정 순서로 내린다** — 아래 참조.

---

#### 정렬 — 확인이 필요한 후보를 먼저 내린다

`FR-NORM-013` 이 *"미분류·낮은 신뢰도 거래를 우선 노출"* 을 요구한다. 필드를 주는 것만으로는 부족하다. **전체 대상을 정렬한 뒤 페이지로 자른다** — 필터 → 정렬 → 페이지 순서다. 페이지 안에서만 정렬하면 확인할 후보가 뒤 페이지에 남는다.

| 순위 | 기준 | 방향 | 왜 |
| --- | --- | --- | --- |
| 1 | `needsReview` | `true` 먼저 | 확인이 필요한 것이 첫 화면에 온다 |
| 2 | `suggestedCategory == UNCLASSIFIED` | 미분류 먼저 | `FR-NORM-013` 이 미분류를 먼저 적었다 |
| 3 | `categoryConfidence` | 오름차순 | 덜 확실한 분류부터 확인한다. `null` 은 가장 먼저 |
| 4 | `detectionConfidence` | 내림차순 | 반복성이 확실한데 분류만 못 정한 후보가 확인 가치가 높다 |
| 5 | `candidateId` | 오름차순 | **동점 처리.** 이것이 없으면 같은 요청이 다른 순서를 낸다 |

5 번을 규칙에 넣은 이유는 결정론이다. 앞의 네 기준이 모두 같은 후보들의 순서가 정렬 구현에 따라 흔들리면, 페이지 경계에 걸린 후보가 어느 페이지에도 안 나오거나 두 번 나올 수 있다.

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| content | 후보 목록 | Array | O | `[{}]` |
| candidateId | 후보 ID | String | O | `rp_01JD1` |
| status | 후보 상태. `DETECTED` \| `CONFIRMED` \| `MODIFIED` \| `EXCLUDED` | String(ENUM) | O | `DETECTED` |
| suggestedCategory | 시스템 추정 분류. `RENT` \| `PAYROLL` \| `LOAN` \| `LEASE` \| `UTILITY` \| `SUBSCRIPTION` \| `SUPPLY` \| `OTHER` \| `UNCLASSIFIED` | String(ENUM) | O | `RENT` |
| confirmedCategory | 사용자 확정 분류. `REC-02`에서 설정. 없으면 `null`. `suggestedCategory`는 탐지값 그대로 남는다 | String(ENUM) | X | `LEASE` |
| classificationSource | 분류 출처. 사용자 확정이 Rule·AI보다 우선. `USER_INPUT` \| `MERCHANT_RULE` \| `AI_INTERPRETED` | String(ENUM) | O | `MERCHANT_RULE` |
| categoryConfidence | 분류 신뢰도. 0.0~1.0. Rule은 0.85 이상 자동 제안, 0.60~0.85 검토 필요, 0.60 미만 `UNCLASSIFIED`. **AI는 점수와 무관하게 사용자 확인이 필요**하며 탐지 신뢰도와 구분한다 | number | △ (`USER_INPUT`이 아니면 O) | 0.88 |
| categoryReason | 분류 근거. Rule·AI 모두 채운다. **Rule/사용자 규칙의 `PAYROLL`은 규칙 낱말을 숨긴 고정 문구**로 표시한다. 비식별 특징만으로 생성한 AI 근거는 출처와 함께 표시하며 Rule 근거로 바꾸지 않는다 | String | △ (`USER_INPUT`이 아니면 O) | `급여성 반복 규칙과 일치합니다.` |
| needsReview | 검토 필요 표시 | boolean | O | false |
| reviewReason | 검토 사유. `LOW_CONFIDENCE` \| `PAYEE_COUNT_UNCERTAIN` \| `UNCLASSIFIED` \| `MIXED_AMOUNTS` \| `EVIDENCE_CHANGED` | String(ENUM) | △ (`needsReview`가 참이면 O) | `UNCLASSIFIED` |
| alternativeCategories | **규칙이 걸렸으나 채택하지 않은 분류.** 화면 선택지가 아니다 — 아래 구현 규칙 참조. 없으면 빈 배열. **사용자가 확인·수정·제외한 뒤에는 빈 배열** | Array | O | `["RENT","UTILITY"]` |
| frequency.type | 반복 주기. `MONTHLY` \| `WEEKLY` \| `BUSINESS_DAY` | String(ENUM) | O | `MONTHLY` |
| frequency.dayOfMonth | 반복 일자. 1~31 | number | X | 5 |
| averageAmount | 평균 금액(원). 탐지값이며 사용자 수정으로 바뀌지 않는다 | number | O | 2500000 |
| confirmedAmount | 사용자 확정 금액(원). `REC-02`에서 설정. 없으면 `null` | number | X | 743200 |
| amountVariance | 금액 편차(원). 표본표준편차다 | number | X | 0 |
| counterparty | 거래 상대방 | String | X | `김○○` |
| label | 사용자 지정 명칭. `REC-02`에서 설정 | String | X | `커피머신 리스료` |
| occurrenceCount | 반복 발생 횟수 | number | O | 12 |
| payeeCount | 급여성 반복 수취인 수 (직원 수 아님) | number | X | 6 |
| detectionConfidence | 반복성 탐지 신뢰도. 분류 신뢰도(`categoryConfidence`)와 구분한다 | number | O | 0.94 |
| evidenceTransactions | 근거 거래 목록 | Array | O | `[{}]` |
| evidenceTransactions[].transactionId | 근거 거래 ID | String | O | `cfe_01JC1` |
| evidenceTransactions[].occurredAt | 발생 시각 | String | O | `2026-08-05T09:12:00+09:00` |
| evidenceTransactions[].amount | 금액(원) | number | O | 2500000 |
| expectedNextAt | 다음 예상 발생일 | String | X | `2026-10-05` |
| endsAt | 반복 종료 예정일. `REC-02`에서 설정한 값 | String | X | `2027-06-30` |
| reflectedTwinVersionNo | 이 후보가 반영된 Twin 버전 번호. 미반영이면 `null` | number | X | 7 |
| note | 판단 불가 시 사용자 확인 요청 문구 | String | X | `급여성 반복 수취인 6명으로 추정됩니다.` |
| page | 페이지 정보. [공통 규약](../common.md#4-목록--페이지네이션) | Object | O | `{}` |
| page.number | 현재 페이지 (0부터) | number | O | 0 |
| page.size | 페이지 크기 | number | O | 20 |
| page.totalElements | 전체 건수 | number | O | 9 |
| page.totalPages | 전체 페이지 수 | number | O | 1 |

```json
{
  "content": [
    {
      "candidateId": "rp_01JD7",
      "status": "DETECTED",
      "suggestedCategory": "UNCLASSIFIED",
      "alternativeCategories": [],
      "reviewReason": "UNCLASSIFIED",
      "frequency": { "type": "MONTHLY", "dayOfMonth": 12 },
      "averageAmount": 310000,
      "occurrenceCount": 4,
      "detectionConfidence": 0.81,
      "classificationSource": "MERCHANT_RULE",
      "categoryConfidence": 0.0,
      "categoryReason": "상대방·적요에 일치하는 규칙이 없음",
      "needsReview": true,
      "evidenceTransactions": [
        { "transactionId": "cfe_01JD0", "occurredAt": "2026-08-12T14:20:00+09:00", "amount": 310000 },
        { "transactionId": "cfe_01JCZ", "occurredAt": "2026-07-12T14:18:00+09:00", "amount": 310000 }
      ],
      "reflectedTwinVersionNo": null
    },
    {
      "candidateId": "rp_01JD2",
      "status": "DETECTED",
      "suggestedCategory": "PAYROLL",
      "alternativeCategories": [],
      "reviewReason": "PAYEE_COUNT_UNCERTAIN",
      "frequency": { "type": "MONTHLY", "dayOfMonth": 25 },
      "averageAmount": 5820000,
      "occurrenceCount": 6,
      "payeeCount": 6,
      "detectionConfidence": 0.92,
      "classificationSource": "MERCHANT_RULE",
      "categoryConfidence": 0.60,
      "categoryReason": "상대방 6인에게 매월 25일 반복 이체",
      "needsReview": true,
      "evidenceTransactions": [
        { "transactionId": "cfe_01JC7", "occurredAt": "2026-08-25T09:03:00+09:00", "amount": 2400000 },
        { "transactionId": "cfe_01JC8", "occurredAt": "2026-08-25T09:03:00+09:00", "amount": 1800000 }
      ],
      "reflectedTwinVersionNo": null,
      "note": "급여성 반복 수취인 6명으로 추정됩니다. 직원 수는 확정하지 않습니다."
    },
    {
      "candidateId": "rp_01JD1",
      "status": "DETECTED",
      "suggestedCategory": "RENT",
      "alternativeCategories": [],
      "frequency": { "type": "MONTHLY", "dayOfMonth": 5 },
      "averageAmount": 2500000,
      "amountVariance": 0,
      "counterparty": "가나부동산",
      "occurrenceCount": 12,
      "detectionConfidence": 0.94,
      "classificationSource": "MERCHANT_RULE",
      "categoryConfidence": 0.95,
      "categoryReason": "상대방·적요에서 '부동산' 일치",
      "needsReview": false,
      "evidenceTransactions": [
        { "transactionId": "cfe_01JC1", "occurredAt": "2026-08-05T09:12:00+09:00", "amount": 2500000 },
        { "transactionId": "cfe_01JC0", "occurredAt": "2026-07-05T09:08:00+09:00", "amount": 2500000 }
      ],
      "expectedNextAt": "2026-10-05",
      "reflectedTwinVersionNo": 7
    }
  ],
  "page": { "number": 0, "size": 20, "totalElements": 9, "totalPages": 1 }
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 404 | `RESOURCE_NOT_FOUND` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "RESOURCE_NOT_FOUND",
  "message": "요청하신 정보를 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores/{storeId}/recurring-candidates
→ 200

PATCH /stores/{storeId}/recurring-candidates/{candidateId}
→ [REC-02] 반복 후보 확인·수정·제외

POST /stores/{storeId}/recurring-candidates/bulk-confirm
→ [REC-03] 반복 후보 일괄 확정
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| 데이터 3개월 미만이면 확정 표현을 쓰지 않고 신뢰 수준을 함께 내린다 | FR-TWIN-008 |
| 분류하지 못하면 `OTHER`가 아니라 `UNCLASSIFIED`로 내린다. 임의 분류하거나 숨기지 않는다 | FR-NORM-009 |
| `classificationSource`는 `USER_INPUT` > `MERCHANT_RULE` > `AI_INTERPRETED` 우선순위를 그대로 반영한다. 사용자 확정이 있으면 Rule·AI 판정으로 덮지 않는다 | FR-NORM-008, BR-004 |
| 반복성 판정(`detectionConfidence`)은 결정론이다. 같은 입력이면 같은 후보·같은 값이 나온다 | FR-NORM-004 |
| 분류 신뢰도·근거는 금액·주기와 분리한다. AI는 `suggestedCategory`만 제안하고 `averageAmount`·`frequency`를 만들지 않는다 | FR-NORM-011, BR-043 |
| AI 제안은 `classificationSource = AI_INTERPRETED`와 `categoryConfidence`를 기존 근거 영역에 표시한다. 높은 점수도 사용자 확정 또는 검증된 정확도를 뜻하지 않는다. 미확인 AI 제안은 `DETECTED`·`needsReview=true`로 남는다 | FR-NORM-011 |
| AI 분류 이후에도 `PAYEE_COUNT_UNCERTAIN`·`MIXED_AMOUNTS` 등 더 강한 기존 검토 사유를 보존한다. AI의 분류 점수가 금액/수취인 불확실성을 해소하지 않는다 | FR-NORM-007, FR-NORM-013 |
| 정산 입금을 반복 유입 후보로 만들지 않는다. `settlement_expectation` → `cash_flow_event(EXPECTED)` 경로와 같은 돈을 두 번 세게 된다 | FR-REC-001, FR-REC-006 |
| 후보는 **유출(`direction = OUT`) 반복만** 만든다. `FR-NORM-005`가 제시하는 6개(임대료·급여·대출/리스·공과금·구독·식자재)가 전부 유출이고, 반복 유입 탐지를 요구하는 요구사항이 없다. `recurring_pattern.direction` 컬럼은 유지하므로 요구사항이 생기면 확장할 수 있다 | FR-NORM-005, CLAUDE.md §8 |
| `RecurringCategory`와 Twin의 enum은 **같은 집합이 아니다.** `TWIN-02`의 `recurringInflows`에는 `CARD_SETTLEMENT`가 대사 경로의 정당한 값으로 남아 있다 | TWIN-02 |
| `needsReview`와 `reviewReason`은 **한쪽만 있을 수 없다.** 검토가 필요하면 사유가 있고, 필요 없으면 사유가 없다 | FR-NORM-013 |
| 후보는 **거래처·주기당 하나**다. 한 거래처에 성격이 다른 반복이 함께 있으면 `averageAmount`가 두 흐름의 혼합이 된다 — 매주 10만원 13건과 매월 100만원 3건이면 268,750원이다. `amountVariance / averageAmount`가 **50% 이상**이면 그 평균을 확정값으로 제시하지 않고 `needsReview: true` · `reviewReason: MIXED_AMOUNTS`로 내린다 | FR-NORM-013, BR-013 |
| `MIXED_AMOUNTS`는 **판별식이 아니라 휴리스틱**이다. *"금액 변동이 커 확인이 필요하다"*는 뜻이며 **서로 다른 거래가 섞였다고 단정하지 않는다.** 오탐(단일 공과금의 큰 변동)과 미탐(금액이 비슷한 두 흐름)이 둘 다 있다. 화면도 단정하지 않는다 | FR-NORM-013 |
| `alternativeCategories`는 **엔진이 함께 걸었던 후보**다. 교정 UI 의 선택 목록이 아니다 — 화면은 `RecurringCategory` 전체(`OTHER` 포함)를 제시하고, 이 배열은 *"엔진도 이것들을 의심했다"* 는 힌트로만 쓴다 | FR-NORM-009, FR-NORM-011 |
| **수정 → 재조회가 이어진다.** `REC-02`로 바꾼 값은 `confirmedCategory`·`confirmedAmount`·`label`로 돌려주고, `suggestedCategory`·`averageAmount`는 탐지값을 유지한다 — 되돌리기의 원본이다. 저장만 하고 재조회에서 예전 값을 보여주면 사용자에게는 수정이 안 된 것처럼 보인다 | FR-NORM-008, FR-NORM-010 |
| **사용자가 결정하면 해소된 검토 사유를 지운다.** 분류를 정했으면 `UNCLASSIFIED`·`LOW_CONFIDENCE`는 사라지고, `MIXED_AMOUNTS`·`PAYEE_COUNT_UNCERTAIN`은 **남는다** — 분류와 다른 질문이다. `EXCLUDED`는 모두 사라진다. 남겨 두면 이미 답한 후보가 확인 목록 맨 위로 다시 올라오고 재처리는 `409`로 막힌다. **구 데이터 승급도 같은 규칙을 따른다** — 상태를 보지 않고 미분류 행에 검토 사유를 채우면 이미 제외한 후보가 그렇게 되살아난다 | FR-NORM-013 |
| **`PAYROLL` 후보의 `categoryReason`은 저장된 문장을 쓰지 않고 고정 문구로 바꾼다.** 규칙 낱말이 사람 이름일 수 있어, 상대방만 가리면 이 필드로 원문이 나간다. 문장을 파싱해 일부만 가리면 낱말에 따옴표나 `$`가 있을 때 새거나 터진다 — 통째로 갈아치운다. 어떤 규칙이 걸렸는지는 `TX-03` 규칙 목록에서 본다 | NFR-006, CLAUDE.md §9 |
| **구 데이터(`V2` 이전 행)는 `categoryConfidence`·`categoryReason`이 없다.** 근거를 지어내지 않는다 — 두 필드를 생략해 내린다. 재분석 정책은 별도 작업이다 | BR-013 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  사업장 또는 매장에 접근할 수 없습니다. → `404` `RESOURCE_NOT_FOUND`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가
- [ ]  분류 실패 후보가 `UNCLASSIFIED`로 오는가 (`OTHER` 아님)
- [ ]  `categoryConfidence` 0.60~0.85 구간에서 `needsReview: true`인가
- [ ]  `needsReview: true`면 `reviewReason`이 있고, `false`면 없는가
- [ ]  분류를 확정한 후보의 `alternativeCategories`가 빈 배열로 오는가 (화면 선택지가 아니다)
- [ ]  분류를 정한 뒤 `needsReview`가 `false`가 되는가 (금액 혼합·수취인 수는 남는가)
- [ ]  이미 제외한 후보가 구 데이터 승급 뒤에도 확인 목록에 없는가 (분류가 `NULL`이든 문자열 `UNCLASSIFIED`이든)
- [ ]  `PAYROLL` 후보의 `categoryReason`에 규칙 낱말이 없는가 (따옴표·`$`가 든 낱말 포함)
- [ ]  `$`로 시작하는 낱말의 후보가 섞여도 목록 응답이 만들어지는가
- [ ]  `needsReview: true` 후보가 첫 페이지에 오는가 — **전체 정렬 후 페이지 분할**인가
- [ ]  같은 요청을 두 번 보내면 순서가 같은가 (`candidateId` 동점 처리)
- [ ]  `classificationSource`가 `USER_INPUT`이면 `categoryConfidence`·`categoryReason`이 없어도 되는가
- [ ]  `detectionConfidence`와 `categoryConfidence`가 서로 다른 값으로 내려오는가
- [ ]  `page`·`size` 요청이 `page` 응답 객체와 일치하는가
- [ ]  미반영 후보의 `reflectedTwinVersionNo` 가 `null` 인가
- [ ]  `suggestedCategory` 에 `CARD_SETTLEMENT`·`DELIVERY_SETTLEMENT` 가 없는가
- [ ]  유입 거래(`direction = IN`)가 반복적이어도 후보로 만들어지지 않는가
- [ ]  `REC-02`로 `MODIFIED`한 후보를 다시 조회하면 `confirmedCategory`·`confirmedAmount`·`label`이 보이고 `suggestedCategory`·`averageAmount`는 그대로인가

---

> 상태: `구현됨` · 담당자: 박상은 · Notion 상세 계약 이관본

## [REC-02] 반복 후보 확인·수정·제외

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-NORM-006 |
| 관련 이벤트 | 없음 |

탐지 후보를 확인 · 수정 · 제외합니다. 사용자의 결정이 Twin 생성에 반영됩니다.

**2026-09-19 S15P21A308-247 승인 보완:** 근거 거래의 일회성 여부는 TX-02에서 변경한다.
REC-02 `EXCLUDED`로 거래를 일회성 처리한 것처럼 표시하지 않는다. 일회성 여부가 실제 바뀐
거래에 연결된 제외 상태가 아닌 후보는 `DETECTED`, `needsReview=true`,
`reviewReason=EVIDENCE_CHANGED`가 된다. 기존 금액·분류·근거는 이전 판단 정보이며
자동으로 최신 사실이 된 것이 아니다. 현재 유효 근거를 확인하고 단건으로 다시 결정해야 한다.
유효한 근거가 없으면 확인·수정 확정을 거절하고 후보 제외 또는 거래 재확인을 안내한다.
기존 Twin은 불변이며 재확정 전 후보는 새 반복 기준선에 복사하지 않는다.

---

### 1. Request

```
PATCH /api/v1/businesses/{businessId}/stores/{storeId}/recurring-candidates/{candidateId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `candidateId` | 반복 후보 ID | String | O | `rp_01JD1M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| status | 처리 결과. `CONFIRMED` \| `MODIFIED` \| `EXCLUDED` | String(ENUM) | O | `MODIFIED` |
| category | 수정할 분류. RecurringCategory | String(ENUM) | △ (`MODIFIED`일 때 O) | `LEASE` |
| amount | 금액 보정. **원 단위 정수만.** 소수는 자르지 않고 `400` | number | X | 743200 |
| frequency | 주기 보정 | Object | X | `{}` |
| endsAt | 반복 종료 예정일 | String | X | `2027-06-30` |
| label | 사용자 지정 명칭. **최대 100자** | String | X | `커피머신 리스료` |

```json
{
	"status": "MODIFIED",
	"category": "LEASE",
	"amount": 743200,
	"label": "커피머신 리스료"
}
```

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| candidateId | 후보 ID | String | O | `rp_01JD3` |
| status | 처리 결과. `CONFIRMED` \| `MODIFIED` \| `EXCLUDED` | String(ENUM) | O | `MODIFIED` |
| category | 확정 분류. RecurringCategory | String(ENUM) | O | `LEASE` |
| amount | 확정 금액(원) | number | O | 743200 |
| label | 표시 명칭 | String | X | `커피머신 리스료` |
| twinRebuildRequired | **현재 Twin이 낡았다는 상태 표시.** 즉시 재생성 지시가 아니다 | boolean | O | true |

```json
{
  "candidateId": "rp_01JD3",
  "status": "MODIFIED",
  "category": "LEASE",
  "amount": 743200,
  "label": "커피머신 리스료",
  "twinRebuildRequired": true
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 처리 성공 |
| 400 | `VALIDATION_ERROR` · `MODIFIED`인데 category 누락 |
| 404 | `CANDIDATE_NOT_FOUND` |
| 409 | `CANDIDATE_ALREADY_PROCESSED` |

247 후속: `EVIDENCE_CHANGED` 후보의 단건 재확정 시 유효 근거가 없으면
`400 VALIDATION_ERROR`다. `REC-03`에서는 재확인 후보의 확인 요청을 항목별 실패로 반환한다.
재확인 후보에 대한 AI 분류 요청은 `409 CANDIDATE_ALREADY_PROCESSED`로 막아
사용자 재확인을 자동 분류 성공으로 대체하지 않는다.

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "인데 category 누락",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
PATCH /stores/{storeId}/recurring-candidates/{candidateId}
→ 200

POST /stores/{storeId}/twins
→ [TWIN-01] Financial Twin 생성·재생성
   후보 확정을 모두 마친 뒤 1회만 호출한다.
   2026-09-22 승인 변경: 미확인 후보만으로 TWIN-01을 차단하지 않는다. 후보 확정은 별도 사용자 선택이며 분석에서 자동 확정하지 않는다.
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  처리 성공 → `200`
- [ ]  인데 category 누락 → `400` `VALIDATION_ERROR`
- [ ]  반복 거래 후보를 찾을 수 없습니다. → `404` `CANDIDATE_NOT_FOUND`
- [ ]  이미 처리한 후보입니다. → `409` `CANDIDATE_ALREADY_PROCESSED`
- [ ]  `label` 101자 → `400` (100자는 통과, `500` 아님)
- [ ]  `amount` 소수(`100.9`) → `400` (잘라서 확정하지 않는가)
- [ ]  `CONFIRMED`(수정 없음) 후 `REC-01`의 `classificationSource`가 `USER_INPUT`인가
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가

---

> 상태: `구현됨` · 담당자: 박상은 · Notion 상세 계약 이관본

## [REC-03] 반복 후보 일괄 확정

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-NORM-006, SCR-04 |
| 관련 이벤트 | 없음 |

여러 후보를 한 번에 확정하거나 제외합니다. 자동 탐지 확인 화면의 일괄 적용 버튼에 사용합니다.

`EVIDENCE_CHANGED` 후보의 일괄 확인은 성공으로 처리하지 않는다. 해당 후보는 실패 항목으로
반환하고 단건 근거 재확인을 안내한다. 일괄 제외는 허용하며 과거 거래는 삭제하지 않는다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/recurring-candidates/bulk-confirm
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Idempotency-Key` | 중복 실행 방지 | String(UUID) | O | `4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| candidateIds | 대상 후보 ID 목록. **최대 100건.** 중복은 서버가 제거한다 | Array | O | `["rp_01JD1","rp_01JD2"]` |
| status | 일괄 적용할 상태. `CONFIRMED` \| `EXCLUDED` | String(ENUM) | O | `CONFIRMED` |

> **중복 ID를 보내면 한 번만 처리합니다.** 따라서 `confirmedCount + failedCount`가 요청한 개수보다 적을 수 있습니다. 같은 후보를 두 번 세면 사용자가 없는 후보를 확정한 것처럼 보이기 때문입니다.
>
> **최대 100건**입니다. `REC-01`이 페이지를 100으로 자르므로 화면이 한 번에 보여주는 것도 100개이고, 상한이 없으면 한 트랜잭션이 행 잠금을 그만큼 쥡니다.

```json
{
	"candidateIds": ["rp_01JD1", "rp_01JD2", "rp_01JD4"],
	"status": "CONFIRMED"
}
```

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| confirmedCount | 성공 건수 | number | O | 3 |
| failedCount | 실패 건수 | number | O | 0 |
| failures | 실패 목록 | Array | O | `[]` |
| failures[].candidateId | 실패 후보 ID | String | O | `rp_01JD5` |
| failures[].reason | 실패 사유 | String | O | `이미 처리된 후보입니다.` |
| twinRebuildRequired | **현재 Twin이 낡았다는 상태 표시.** 즉시 재생성 지시가 아니다 | boolean | O | true |

```json
{
	"confirmedCount": 3,
	"failedCount": 0,
	"failures": [],
	"twinRebuildRequired": true
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 일괄 처리 완료 (부분 실패는 `failures`로 반환) |
| 400 | `VALIDATION_ERROR` · `candidateIds` 빈 배열·100건 초과·형식 오류(`rp_` + 영숫자, 40자 이내), `Idempotency-Key` 누락·UUID 형식 오류 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "`candidateIds` 빈 배열",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /stores/{storeId}/recurring-candidates/bulk-confirm
→ 200

POST /stores/{storeId}/twins
→ [TWIN-01] Financial Twin 생성·재생성
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  일괄 처리 완료 (부분 실패는 `failures`로 반환) → `200`
- [ ]  `candidateIds` 빈 배열 → `400` `VALIDATION_ERROR`
- [ ]  `candidateIds` 101건 → `400` (100건은 통과)
- [ ]  `candidateId`가 40자 초과·개행 포함 → `400` (`500` 아님)
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
