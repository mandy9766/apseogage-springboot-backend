# 카드·편집기 API

v6의 직접 금액·나비효과 분모·기간·두 운영 유형은 [효과 공통 계약](../card-effect.md)과 [v6 연결 규칙](../prototype-v6.md)을 따른다. 아래 요청·응답 예시도 해당 필드를 반영했다. 정성 추천은 CARD-10, 입력 요약은 CARD-09로 분리한다.

> ID 접두사: `CARD` · 등록 10건 · 기준 버전: v1.5

의사결정 카드, 실행 월, 운영 유형, 미리보기 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `CARD-01` | 기본 카드 프리셋 조회 | `GET` | `/card-presets` | `REVIEW` | 박상은 |
| `CARD-02` | 카드 추가 | `POST` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/cards` | `REVIEW` | 박상은 |
| `CARD-03` | 카드 수정·비활성·잠금 | `PATCH` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/cards/{cardId}` | `REVIEW` | 박상은 |
| `CARD-04` | 카드 삭제 | `DELETE` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/cards/{cardId}` | `REVIEW` | 박상은 |
| `CARD-05` | 탐색 정책 수정 | `PUT` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/search-policy` | `REVIEW` | 박상은 |
| `CARD-06` | 운영 유형 적용·자동 배치 | `POST` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/operating-profile` | `REVIEW` | 박상은 |
| `CARD-07` | 타임라인 실행 월 편집 | `PATCH` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/timeline` | `REVIEW` | 박상은 |
| `CARD-08` | 편집기 미리보기 | `POST` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/preview` | `REVIEW` | 박상은 |
| `CARD-09` | 저장 전 직접 카드 영향 요약 | `POST` | `/businesses/{businessId}/stores/{storeId}/card-impact-summary` | `REVIEW` | 박상은 |
| `CARD-10` | 카드 나비효과 정성 추천 | `POST` | `/businesses/{businessId}/stores/{storeId}/card-effect-recommendations` | `REVIEW` | 박상은 |

## 상세 명세

## [CARD-01] 기본 카드 프리셋 조회

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 박상은 |
| 담당 서비스 | Scenario |
| 요구사항 | FR-SCN-007, FR-SCN-010, FR-SCN-011, FR-SCN-012, FR-SCN-021, FR-SCN-029 |
| 인증 | Bearer Access Token |

카드 선택 화면에 필요한 프리셋을 반환한다. 목록에는 아이콘·이름·카테고리를 간결하게 표시하고 선택 단계에서 directInputSchema로 금액·단위를 입력하고 상세에서 안내를 본다. 배치 단계의 나비효과 모달은 별도로 제공한다.

### 1. Request

`GET /api/v1/card-presets`

Query: `category=ALL|STAFF|FACILITY|MARKETING|FINANCE|OPERATION|EXTERNAL`, `industry`(선택. `CAFE|RESTAURANT|BAKERY|BAR|OTHER`, biz.md 와 같은 Enum), `page`, `size`.

`industry` 를 주면 공통 프리셋과 그 업종 프리셋을 함께 돌려주고, 생략하거나 `OTHER` 이면 공통 프리셋만 돌려준다 (FR-SCN-025 — 업종 정보가 없어도 공통 흐름은 동작). **2026-09-10 FE-012 제안, 미승인.**

요청 본문 없음.

현재 구현의 `page`는 0 이상, `size`는 1 이상이며 최대 100으로 제한한다. 전체 범위를 넘는
페이지(예: `page=2147483647&size=20`)는 `200`과 빈 `content`를 반환하며 전체 개수는 유지한다.



### 2. Response — 200 OK

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| content | 카드 프리셋 목록 | array |
| content[].presetId | 프리셋 ID | string |
| content[].title/icon/category | 선택 카드 표시 정보 | string |
| content[].actionType | CARD-02에 전달할 서버 정의 카드 유형. 기존 ERD 유형과 명확히 대응하지 않으면 null이며 프리셋 저장 불가. 값이 있어도 directInputSchema의 UNRESOLVED 의미를 확정하지는 않음 | string 또는 null |
| content[].directInputSchema | 직접 금액/일수/비율, 적용 단위·필수값·검증 범위. 예시를 확정값으로 채우지 않음 | object |
| content[].effectSchemas | 추가 가능한 긍정·부정 효과 입력 Schema | array |
| content[].scheduleSchema | 지원 실행 방식·월 범위 | object |
| content[].relatedPresetIds | 함께 쓰기 좋은 카드 | array<string> |
| content[].conflictPresetIds | 충돌 가능 카드 | array<string> |
| content[].industries | 이 프리셋을 보여줄 업종. `ALL` 은 공통. **2026-09-10 제안, 미승인** | array<string> 또는 `"ALL"` |
| page | 페이지 정보 | object |

```json
{
  "content": [
    {
      "presetId": "preset_marketing",
      "title": "광고 집행",
      "icon": "megaphone",
      "category": "MARKETING",
      "effectSchemas": [
        {
          "effectRole": "DIRECT",
          "effectType": "ONE_TIME_EXPENSE",
          "required": true,
          "valueModes": [
            "DIRECT"
          ],
          "valueUnit": "KRW"
        },
        {
          "effectRole": "BUTTERFLY",
          "effectType": "REVENUE_RATE_CHANGE",
          "required": false,
          "valueModes": [
            "DIRECT"
          ],
          "valueUnit": "RATE",
          "rateBasis": "BASELINE_REVENUE"
        },
        {
          "effectRole": "BUTTERFLY",
          "effectType": "EXPENSE_RATE_CHANGE",
          "required": false,
          "valueModes": [
            "DIRECT"
          ],
          "valueUnit": "RATE",
          "rateBasis": "BASELINE_OPERATING_EXPENSE"
        }
      ],
      "scheduleSchema": {
        "modes": [
          "USER_SELECTED",
          "AUTO_PLACED"
        ],
        "monthFormat": "YYYY-MM",
        "nonContiguousAllowed": true,
        "runDurationMonths": {
          "min": 1,
          "max": 12
        }
      },
      "relatedPresetIds": [],
      "conflictPresetIds": [],
      "directInputSchema": {
        "effectType": "ONE_TIME_EXPENSE",
        "valueUnit": "KRW",
        "amountBasis": "PER_EXECUTION",
        "required": true,
        "min": 0,
        "max": 1000000000000,
        "defaultValue": null
      }
    }
  ],
  "page": {
    "number": 0,
    "size": 4,
    "totalElements": 16,
    "totalPages": 4
  }
}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | INVALID_CATEGORY | 지원하지 않는 카테고리 |
| 401 | UNAUTHORIZED | 인증 실패 |

### 4. 프런트 처리

- ALL·카테고리·검색의 페이지 크기는 FE 요청값을 사용한다. 4개 고정은 제품 필수조건이 아니다.
- 목록에서 직접 금액과 적용 단위를 입력하고 선택 상태를 확인한다. 설명·AI 근거는 상세를 펼쳐 확인한다.

### 5. 백엔드·데이터 구현 메모

- 프리셋은 입력 Schema와 정성 안내만 제공한다. 금액은 defaultValue=null이며 사용자 입력이다.
- 예상 연쇄 효과는 사용자 확정 전 Simulation 입력으로 사용하지 않는다.
- 중첩 Schema도 공개 어휘로 변환한다. `directInputSchema`는 `effectType`·`valueUnit`·`amountBasis`,
  `effectSchemas`는 `effectRole`·`effectType`·`valueModes`·`valueUnit`을 사용한다.
  내부 `effectMeaning`·`unit`·`role`·`amountMeaning`은 응답 필드가 아니다.
- `effectSchemas`에는 직접 효과를 먼저, 추가 나비효과를 그다음에 포함한다.
  `scheduleSchema`는 `monthFormat="YYYY-MM"`과 `runDurationMonths.min/max`를 제공한다.
- **현재 카탈로그 의미를 그대로 보존한다.** `amountBasis`의 `TOTAL`·`MONTHLY`·`PER_EXECUTION`은
  서로 다르며 일괄 변환하지 않는다. 미합의 `UNRESOLVED`는 계산 가능한 값으로 간주하지 않는다.
  방향은 `direction`(`INCREASE`·`DECREASE`·`NONE`), 분모는 `rateBasis`로 제공한다.
- `defaultValue`는 항상 명시적 `null`이다. KRW 입력 범위는 위 예시의 `0~1000000000000`을 제공하고,
  상한이 미합의인 RATE·DAY는 `max=null`, 단위도 미합의이면 `min/max=null`이다.
  `null` 범위를 승인된 무제한 범위나 기본 0으로 해석하지 않는다. 카탈로그의 DAY 안내가 있어도
  현재 카드 CRUD 어댑터의 `SETTLEMENT_DELAY`·`DAY` 지원이 추가되는 것은 아니다.
- 위 예시는 응답 구조 예시이며 실제 `run-ads`의 미합의 의미를 확정하지 않는다. 업종 제안·계약 상태는
  기존과 같이 미승인·`REVIEW`다.

### 6. 검증 항목

- [ ] ALL과 각 카테고리 Pagination이 같다.
- [ ] 모든 프리셋에 directInputSchema·scheduleSchema와 1개 이상의 effectSchema가 있다.
- [ ] 직접 금액 미입력과 확정 0을 구분하고 정산 지연 등에 불필요한 금액을 요구하지 않는다.
- [ ] 내부 필드명 없이 중첩 공개 필드·직접 효과·기간 범위가 존재하고, NON_NULL 환경에서도 defaultValue=null이 유지된다.
- [ ] 큰 양수 페이지가 정수 오버플로우 없이 빈 페이지로 반환된다.


---

## [CARD-02] 카드 추가

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 박상은 |
| 담당 서비스 | Scenario |
| 요구사항 | FR-SCN-005, FR-SCN-007, FR-SCN-008, FR-SCN-013, FR-SCN-020, FR-SCN-030 · BR-047 |
| 인증 | Bearer Access Token |

효과의 요청·응답·편집 복원은 [효과 공통 계약](../card-effect.md)을 따른다. 프리셋 또는 직접 입력으로 복수 효과를 가진 카드를 추가한다. 카드의 실행 시점은 연속 기간이 아니라 직접 선택한 월 집합 또는 자동 배치 제약으로 저장한다.

### 1. Request

`POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/cards`



| 필드 | 설명 | 타입 | 필수 |
| --- | --- | --- | --- |
| kind | DECISION 또는 SHOCK | enum | O |
| actionType | 카드 유형 | string | O |
| presetId | 프리셋 ID | string | X |
| title | 카드 표시명 | string | O |
| effects | CardEffect 공통 계약의 직접/나비효과 목록 | array | O(1개 이상) |
| effects[].effectType | ONE_TIME_EXPENSE, RECURRING_EXPENSE, REVENUE_RATE_CHANGE, EXPENSE_RATE_CHANGE 등 | enum | O |
| effects[].effectRole/enabled/valueUnit/direction/valueOperation | 직접/파급, 적용, 단위, 대상 증감, 변화량/대체 | 공통 계약 | O |
| effects[].rateBasis/scope/changeCause/periodAnchor/source/confirmedByUser | 분모·대상·원인·기간 기준·출처·확정. 응답에서도 복원 | 공통 계약 | O |
| effects[].inputMode | v6 기본 DIRECT, RANGE는 고급 REVIEW | enum | O |
| effects[].value/rangeMin/rangeMax | 금액·비율 입력값 | int64/number | 조건부 O |
| effects[].startOffsetMonths | periodAnchor 기준 상대 시작 월 | integer/null | 켠 효과는 사용자 확인, 미입력은 null |
| effects[].durationMonths | 효과 지속 개월 수. 켠 효과는 확인 필요, 미입력은 null | integer/null | 조건부 O |
| effects[].recurrence | NONE, WEEKLY, MONTHLY. 반복 효과는 WEEKLY 또는 MONTHLY 필수 | enum | 조건부 O |
| effects[].paymentTerms | [효과 공통 계약](../card-effect.md)의 일시불·분할 결제 조건 | object 또는 null | 조건부 O |
| scheduleMode | USER_SELECTED 또는 AUTO_PLACED | enum | O |
| executionMonths | 회차 시작 월 집합. 선택 단계는 []/INCOMPLETE, 실행 전에 1개 이상 | array<string> | O |
| allowedMonths | 자동 배치가 사용할 수 있는 시작 월. 미정이면 INCOMPLETE | array<string> | O |
| runDurationMonths | 한 번 실행이 이어지는 개월 수 1~12, 선택 단계 미입력은 null. 12개월 계산 기간 밖 부분은 계산하지 않는다(2026-09-25) | integer/null | O |
| locked | 자동 이동 금지 여부 | boolean | X |

```json
{
  "kind": "DECISION",
  "actionType": "MARKETING_CAMPAIGN",
  "presetId": "preset_marketing",
  "title": "겨울 광고 집행",
  "effects": [
    {
      "effectRole": "DIRECT",
      "effectType": "ONE_TIME_EXPENSE",
      "enabled": true,
      "inputMode": "DIRECT",
      "value": 1000000,
      "valueUnit": "KRW",
      "direction": "INCREASE",
      "valueOperation": "DELTA",
      "rateBasis": null,
      "scope": {
        "type": "STORE",
        "referenceKey": null
      },
      "changeCause": "COST_CHANGE",
      "costLink": {
        "driver": "FIXED"
      },
      "periodAnchor": "EACH_EXECUTION",
      "startOffsetMonths": 0,
      "durationMonths": 1,
      "recurrence": "NONE",
      "paymentTerms": {
        "mode": "LUMP_SUM",
        "installmentMonths": 1,
        "upfrontRate": 0
      },
      "source": "USER_INPUT",
      "confirmedByUser": true
    },
    {
      "effectRole": "BUTTERFLY",
      "effectType": "EXPENSE_RATE_CHANGE",
      "enabled": true,
      "inputMode": "DIRECT",
      "value": 0.1,
      "valueUnit": "RATE",
      "direction": "INCREASE",
      "valueOperation": "DELTA",
      "rateBasis": "BASELINE_OPERATING_EXPENSE",
      "scope": {
        "type": "STORE",
        "referenceKey": null
      },
      "changeCause": "COST_CHANGE",
      "costLink": null,
      "periodAnchor": "FIRST_EXECUTION",
      "startOffsetMonths": 0,
      "durationMonths": 3,
      "recurrence": "NONE",
      "paymentTerms": null,
      "source": "USER_INPUT",
      "confirmedByUser": true
    }
  ],
  "scheduleMode": "USER_SELECTED",
  "executionMonths": [
    "2026-10",
    "2026-12",
    "2027-02"
  ],
  "allowedMonths": [],
  "locked": false,
  "runDurationMonths": 1
}
```

선택 단계에서는 금액을 먼저 저장하고 executionMonths=[], runDurationMonths=null인 INCOMPLETE 카드를 만들 수 있다. missingFields에 일정 누락을 반환한다. 형식이 틀린 금액/분모는 400이며 미완성과 다르다. 서버 확정 시각/ID/ETag을 반환하고 동일 Idempotency-Key 재시도는 기존 카드/응답을 재사용한다.

### 2. Response — 201 Created

#### Header

| Header | 설명 |
| --- | --- |
| `Location` | `/api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/cards/{cardId}` |
| `X-Request-Id` | 요청 추적 ID |

#### Body

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| cardId | 생성된 카드 ID | string |
| status | INCOMPLETE, READY, INACTIVE | enum |
| effects | 정규화된 효과 배열 | array |
| scheduleMode | 실행 방식 | enum |
| executionMonths | 확정 실행 월 | array<string> |
| runDurationMonths | 한 번 실행이 이어지는 개월 수, 미선택 초안은 null | integer/null |
| allowedMonths | 자동 배치 허용 월 | array<string> |
| missingFields | 누락 필드 | array<string> |
| scenarioVersion | 증가한 버전 | integer |

```json
{
  "cardId": "card_01JH1",
  "status": "READY",
  "effects": [
    {
      "effectRole": "DIRECT",
      "effectType": "ONE_TIME_EXPENSE",
      "enabled": true,
      "inputMode": "DIRECT",
      "value": 1000000,
      "valueUnit": "KRW",
      "direction": "INCREASE",
      "valueOperation": "DELTA",
      "rateBasis": null,
      "scope": {
        "type": "STORE",
        "referenceKey": null
      },
      "changeCause": "COST_CHANGE",
      "costLink": {
        "driver": "FIXED"
      },
      "periodAnchor": "EACH_EXECUTION",
      "startOffsetMonths": 0,
      "durationMonths": 1,
      "recurrence": "NONE",
      "paymentTerms": {
        "mode": "LUMP_SUM",
        "installmentMonths": 1,
        "upfrontRate": 0
      },
      "source": "USER_INPUT",
      "confirmedByUser": true,
      "effectId": "effect_01"
    },
    {
      "effectRole": "BUTTERFLY",
      "effectType": "EXPENSE_RATE_CHANGE",
      "enabled": true,
      "inputMode": "DIRECT",
      "value": 0.1,
      "valueUnit": "RATE",
      "direction": "INCREASE",
      "valueOperation": "DELTA",
      "rateBasis": "BASELINE_OPERATING_EXPENSE",
      "scope": {
        "type": "STORE",
        "referenceKey": null
      },
      "changeCause": "COST_CHANGE",
      "costLink": null,
      "periodAnchor": "FIRST_EXECUTION",
      "startOffsetMonths": 0,
      "durationMonths": 3,
      "recurrence": "NONE",
      "paymentTerms": null,
      "source": "USER_INPUT",
      "confirmedByUser": true,
      "effectId": "effect_02"
    }
  ],
  "scheduleMode": "USER_SELECTED",
  "executionMonths": [
    "2026-10",
    "2026-12",
    "2027-02"
  ],
  "allowedMonths": [],
  "missingFields": [],
  "scenarioVersion": 2,
  "runDurationMonths": 1
}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | 형식·필수값·허용 범위 위반 |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·대상 리소스가 없거나 접근할 수 없음 |
| 409 | VERSION_CONFLICT | If-Match 또는 기준 버전 충돌 |
| 409 | IDEMPOTENCY_KEY_REUSED | 같은 Idempotency-Key로 다른 본문이 접수됨 ([공통 규약](../common.md) §8.2) |
| 422 | INVALID_EXECUTION_MONTHS | 확정 일정의 실행 월 2개 이상·허용 범위 위반(카드는 한 번 실행, 여러 달은 `AUTO_PLACED`+`allowedMonths` 후보 — 2026-09-25). 일정 미선택 초안은 INCOMPLETE로 저장 |

> **2026-09-15 · `422 CARD_LIMIT_EXCEEDED` 를 이 표에서 제거했다** (S15P21A308-300 Spec 결정 ⑨).
> 시나리오당 카드 **개수** 상한을 정한 요구사항이 `docs/requirements/**`·`요구사항 정의서.md`·`기획서.md`
> 어디에도 없고, `FR-SCN-007`은 "여러 카드를 선택"이라고만 하며 상한을 두지 않는다. 저장 계층
> (`CardStorageService.add`)도 개수를 세지 않는다. `FR-OPT-002`·`FR-OPT-003`·`NFR-013`이 정하는 상한은
> **카드 개수가 아니라 탐색공간·후보 수**이고, 그쪽은 `CARD-06`이 담당한다 — 접수에서 거부하는 것이
> 아니라 **탐색공간을 줄여서** 지킨다(2026-09-21). 개수 상한이 필요해지면 요구사항을 먼저 정하고
> 이 표에 다시 넣는다 — 계약이 구현을 앞서 만들지 않는다.

### 4. 프런트 처리

- 선택 단계에서는 직접 금액을 저장하고 기간 단계에서 실행 월을 다중 선택한다. 배치 모달은 나비효과를 편집하며 비연속 월을 몰래 채우지 않는다.
- `AUTO_PLACED` 선택 시 직접 실행 월 대신 허용 월을 입력받는다.
- INCOMPLETE이면 누락 필드를 강조하고 Simulation 실행을 막는다.

### 5. 백엔드·데이터 구현 메모

- `executionMonths`는 중복 제거 후 정렬하되 사용자가 고르지 않은 중간 월을 채우지 않는다.
- 직접 효과는 EACH_EXECUTION, v6 나비효과는 FIRST_EXECUTION 기준으로 상대 기간을 확장한다. 나비효과를 회차 수만큼 복제하지 않는다.
- 같은 대상·기간의 효과는 확인 없이 합산·복리 적용하지 않는다. 반복 집행과 지속형 원가 변경을 구분하며 겹침 처리 규칙이 없는 활성 입력은 INCOMPLETE로 유지한다.
- Idempotency-Key와 If-Match를 검증하고 카드·효과·실행 월을 한 트랜잭션으로 저장한다.
- **카드 수준 확정 (2026-09-15, S15P21A308-300 Spec 결정 ⑦)**: 켠 효과가 전부 `confirmedByUser=true`면 카드도 확정이다. 하나라도 미확인이면 `missingFields`에 `confirmedByUser`가 남아 `INCOMPLETE`다. 카드 수준의 별도 필드는 두지 않는다.
- **멱등성 (2026-09-15, S15P21A308-300 Spec 결정 ⑧)**: `Idempotency-Key`는 `(scenarioId, key)` 범위로 durable 저장된다(`simulation.scenario_card_idempotency`, V20).
  - 최초 생성은 **`201 Created`**, 같은 키·같은 본문 재시도는 **`200 OK`** 이며 **기존 카드와 현재 `ETag`** 를 돌려준다. `Location`은 두 경우 모두 그 카드를 가리킨다.
  - **멱등 판정이 `If-Match` 비교보다 앞선다.** 201 응답을 못 받아 화면을 새로 읽고(= 새 `scenarioVersion`으로) 재시도해도 `409`가 아니라 `200`이다 — 그 경로가 바로 중복 카드가 생기던 자리다.
  - 같은 키에 **다른 본문**이면 `409 IDEMPOTENCY_KEY_REUSED`. 본문 해시는 요청 본문만으로 계산하며 **`If-Match`/`expectedVersion`은 재료에서 제외**한다(넣으면 위 재시도가 "다른 본문"이 된다).
  - 그 카드가 `CARD-04`로 삭제된 뒤 같은 키가 오면 `404 RESOURCE_NOT_FOUND`다 — 지운 카드를 되살리지 않는다.
  - 멱등 범위는 **시나리오**다. 다른 시나리오에 같은 키를 쓰면 별개 카드가 만들어진다.

### 6. 검증 항목

- [ ] 10월·12월·2월 선택 시 11월·1월이 생성되지 않는다.
- [ ] AUTO_PLACED의 allowedMonths가 미정이면 INCOMPLETE 초안으로 보존하고 실행 전 필수값 점검에서 안내한다. 숫자·형식 오류와 구분한다(v6 §4).
- [x] 동일 Idempotency-Key 재요청에서 카드가 하나만 생성된다. (2026-09-15 구현 — `CardIdempotencyTest` 8건이 같은 키·같은 본문 재시도, ETag 새로 읽은 재시도, 동시 4건, 다른 본문 409, 시나리오 범위, 삭제 후 404 를 검증한다)


---

## [CARD-03] 카드 수정·비활성·잠금

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 박상은 |
| 담당 서비스 | Scenario |
| 요구사항 | FR-SCN-006, FR-SCN-009, FR-SCN-017, FR-SCN-019, FR-SCN-030 · BR-047 |
| 인증 | Bearer Access Token |

최종 프로토타입의 선택 목록 금액 편집도 이 API를 사용한다. UI 만원을 정수 원으로 환산하여 DIRECT 효과 value(절댓값)를 보내고 유출/유입은 효과 방향으로 표현한다. 다른 카드·초안·프리셋 원본은 변경하지 않는다.

카드 효과, 상태, 잠금과 실행 월 정책을 부분 수정한다. 전달하지 않은 필드는 유지한다. effects 전체 교체는 [효과 공통 계약](../card-effect.md)의 recurrence·paymentTerms를 포함하며, 각 기존 효과의 effectId를 유지한다.

### 1. Request

`PATCH /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/cards/{cardId}`



| 필드 | 설명 | 타입 | 필수 |
| --- | --- | --- | --- |
| title | 표시명 | string | X |
| effects | 전체 교체할 효과 배열 | array | X |
| status | READY 또는 INACTIVE | enum | X |
| locked | 자동 이동 금지 | boolean | X |
| scheduleMode | USER_SELECTED 또는 AUTO_PLACED | enum | X |
| executionMonths | 직접 선택한 비연속 실행 월 | array<string> | 조건부 |
| runDurationMonths | 한 번 실행이 이어지는 개월 수, 미선택 초안은 null | integer/null | X |
| allowedMonths | 자동 배치 허용 월 | array<string> | 조건부 |

```json
{
  "scheduleMode": "USER_SELECTED",
  "executionMonths": [
    "2026-11",
    "2027-01"
  ],
  "locked": true
}
```

### 2. Response — 200 OK

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| cardId | 카드 ID | string |
| status | 카드 상태 | enum |
| locked | 잠금 여부 | boolean |
| effects | 확정 효과 | array |
| scheduleMode | 실행 방식 | enum |
| executionMonths | 확정 실행 월 | array<string> |
| scenarioVersion | 수정 후 버전 | integer |

```json
{
  "cardId": "card_01JH1",
  "status": "READY",
  "locked": true,
  "effects": [
    {
      "effectRole": "DIRECT",
      "effectType": "ONE_TIME_EXPENSE",
      "enabled": true,
      "inputMode": "DIRECT",
      "value": 1000000,
      "valueUnit": "KRW",
      "direction": "INCREASE",
      "valueOperation": "DELTA",
      "rateBasis": null,
      "scope": {
        "type": "STORE",
        "referenceKey": null
      },
      "changeCause": "COST_CHANGE",
      "costLink": {
        "driver": "FIXED"
      },
      "periodAnchor": "EACH_EXECUTION",
      "startOffsetMonths": 0,
      "durationMonths": 1,
      "recurrence": "NONE",
      "paymentTerms": {
        "mode": "LUMP_SUM",
        "installmentMonths": 1,
        "upfrontRate": 0
      },
      "source": "USER_INPUT",
      "confirmedByUser": true,
      "effectId": "effect_01"
    },
    {
      "effectRole": "BUTTERFLY",
      "effectType": "EXPENSE_RATE_CHANGE",
      "enabled": true,
      "inputMode": "DIRECT",
      "value": 0.1,
      "valueUnit": "RATE",
      "direction": "INCREASE",
      "valueOperation": "DELTA",
      "rateBasis": "BASELINE_OPERATING_EXPENSE",
      "scope": {
        "type": "STORE",
        "referenceKey": null
      },
      "changeCause": "COST_CHANGE",
      "costLink": null,
      "periodAnchor": "FIRST_EXECUTION",
      "startOffsetMonths": 0,
      "durationMonths": 3,
      "recurrence": "NONE",
      "paymentTerms": null,
      "source": "USER_INPUT",
      "confirmedByUser": true,
      "effectId": "effect_02"
    }
  ],
  "scheduleMode": "USER_SELECTED",
  "executionMonths": [
    "2026-11",
    "2027-01"
  ],
  "scenarioVersion": 3,
  "runDurationMonths": 1
}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | 형식·필수값·허용 범위 위반 |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·대상 리소스가 없거나 접근할 수 없음 |
| 409 | VERSION_CONFLICT | If-Match 또는 기준 버전 충돌 |
| 422 | INVALID_EXECUTION_MONTHS | 실행 월 2개 이상·실행 월 규칙 위반 (기간 초과는 오류가 아니다 — 2026-09-25) |
| 422 | OVERLAPPING_EFFECTS_REQUIRE_CONFIRMATION | 비용 연동/나비효과 중복. **BR-042 근거 · 판정 미구현 — 후속 이슈** (2026-09-15) |
| 422 | LEGACY_CARD_RECONFIRMATION_REQUIRED | 구형 분모/기간 재확인 필요 |
| 422 | CARD_LOCKED | 잠긴 카드의 일정을 같은 요청에 `locked` 없이 바꾸려 함. `locked` 를 함께 보내면 잠긴 카드도 옮긴다 — 잠금은 자동 이동 금지다 (2026-09-25) |

### 4. 프런트 처리

- 응답 ETag과 scenarioVersion을 갱신한다.
- Enter/유효한 blur로 저장하고 Escape/취소는 원래 값으로 복원한다. 취소 후 blur 재저장을 막고 실패한 입력을 저장 완료로 표시하지 않는다.
- 금액 수정과 카드 선택 이벤트를 분리하며 입력 변경 뒤 이전 Preview/추천을 STALE로 표시한다.
- 비연속 실행 월을 그대로 렌더링하고 저장 실패 시 이전 선택을 보존한다.

### 5. 백엔드·데이터 구현 메모

- PATCH 필드만 반영하되 scheduleMode가 바뀌면 반대 방식 필드를 비운다.
- 잠금·효과·실행 월 변경을 하나의 ScenarioVersion으로 저장한다.

### 6. 검증 항목

- [ ] USER_SELECTED와 AUTO_PLACED 전환 시 상충 필드가 남지 않는다.
- [ ] If-Match 불일치가 409를 반환한다.


---

> 상태: `REVIEW` · 담당자: 박상은 · Notion 상세 계약 이관본

## [CARD-04] 카드 삭제

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Scenario |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-SCN-009 |
| 관련 이벤트 | 없음 |

카드를 삭제합니다. 계산에서 일시 제외만 원하면 CARD-03의 `status: INACTIVE`를 사용합니다.

---

### 1. Request

```
DELETE /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/cards/{cardId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `scenarioId` | 시나리오 ID | String | O | `scn_01JG2M7XKPZ9WY2RTBCDEF` |
| `cardId` | 카드 ID | String | O | `card_01JH1M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `If-Match` | 낙관적 락. 조회 응답의 `ETag` 값 | String | O | `"7"` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

---

### 2. Response — 204 No Content

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

본문 없음 (`204 No Content`)

---

### 3. Status

| status | response content |
| --- | --- |
| 204 | 삭제 성공 |
| 404 | `CARD_NOT_FOUND` |
| 409 | `VERSION_CONFLICT` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "CARD_NOT_FOUND",
  "message": "카드를 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
DELETE /stores/{storeId}/scenarios/{scenarioId}/cards/{cardId}
→ 204
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `If-Match` 불일치는 `409 VERSION_CONFLICT`. 조용히 덮어쓰지 않는다 | [API 공통 규약](../common.md#3-공통-요청-헤더) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  삭제 성공 → `204`
- [ ]  카드를 찾을 수 없습니다. → `404` `CARD_NOT_FOUND`
- [ ]  오류 조건 → `409` `VERSION_CONFLICT`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

## [CARD-05] 탐색 정책 수정

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 박상은 |
| 담당 서비스 | Scenario/Optimization |
| 요구사항 | FR-SCN-003, FR-SCN-017, FR-SCN-023, FR-SCN-030 · FR-OPT-001, FR-OPT-005, FR-OPT-007 |
| 인증 | Bearer Access Token |

자동 배치와 개선안 탐색이 변경할 수 있는 카드·실행 월·금액 범위, 고정 조건과 선호를 명시한다.

### 1. Request

`PUT /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/search-policy`



| 필드 | 설명 | 타입 | 필수 |
| --- | --- | --- | --- |
| fixedCardIds | 변경 금지 카드 | array<string> | O |
| searchableSchedules | 자동 배치 대상과 허용 월 | array | O |
| searchableSchedules[].cardId | 카드 ID | string | O |
| searchableSchedules[].allowedMonths | 비연속 허용 실행 월 | array<string> | O |
| searchableVariables | 금액·분할 개월 등 탐색 변수 | array | X |
| preferences | 안전마진·비용·지연 선호 | object | X |
| excludedOptions | 대출 등 제외 조건 | array | X |
| operatingPolicy | v6 OperatingPolicy. 월별 목표는 서버 계산 | object | O |

```json
{
  "fixedCardIds": [
    "card_locked"
  ],
  "searchableSchedules": [
    {
      "cardId": "card_auto",
      "allowedMonths": [
        "2026-10",
        "2026-12",
        "2027-02"
      ]
    }
  ],
  "searchableVariables": [
    {
      "cardId": "card_auto",
      "field": "effects.0.value",
      "min": 500000,
      "max": 900000,
      "step": 100000
    }
  ],
  "preferences": {
    "prioritizeSafety": true
  },
  "excludedOptions": [
    "NEW_LOAN"
  ],
  "operatingPolicy": {
    "profileType": "KEEP_RESERVE",
    "reserveRatio": 0.3,
    "basis": "BASELINE_REVENUE",
    "targetMetric": "MONTH_END_CASH_BALANCE",
    "policyVersion": "V6_20260908"
  }
}
```

### 2. Response — 200 OK

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| searchPolicyId | 정책 ID | string |
| fixedCardIds | 고정 카드 | array<string> |
| searchableSchedules | 허용 실행 월 | array |
| searchableVariables | 탐색 변수 | array |
| operatingPolicy | 저장된 OperatingPolicy | object |
| scenarioVersion | 수정 후 버전 | integer |

```json
{
  "searchPolicyId": "policy_01",
  "fixedCardIds": [
    "card_locked"
  ],
  "searchableSchedules": [
    {
      "cardId": "card_auto",
      "allowedMonths": [
        "2026-10",
        "2026-12",
        "2027-02"
      ]
    }
  ],
  "searchableVariables": [],
  "operatingPolicy": {
    "profileType": "KEEP_RESERVE",
    "reserveRatio": 0.3,
    "basis": "BASELINE_REVENUE",
    "targetMetric": "MONTH_END_CASH_BALANCE",
    "policyVersion": "V6_20260908"
  },
  "scenarioVersion": 4
}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | 형식·필수값·허용 범위 위반 |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·대상 리소스가 없거나 접근할 수 없음 |
| 409 | VERSION_CONFLICT | If-Match 또는 기준 버전 충돌 |
| 422 | SEARCH_SPACE_TOO_LARGE | 조합 상한 초과 |
| 422 | LOCKED_CARD_SEARCHABLE | 잠긴 카드를 탐색 대상으로 지정 |

### 4. 프런트 처리

- 사용자가 맡긴 항목과 고정한 항목을 화면에서 구분한다.
- 허용 월은 연속 범위로 자동 확대하지 않는다.

### 5. 백엔드·데이터 구현 메모

- USER_SELECTED 또는 locked 카드는 searchableSchedules에 넣지 않는다.
- 탐색 조합 수를 저장 전 계산하고 상한 초과 시 422를 반환한다.

### 6. 검증 항목

- [ ] 잠긴 카드가 탐색에서 바뀌지 않는다.
- [ ] 비연속 allowedMonths가 그대로 보존된다.


---

## [CARD-06] 운영 유형 적용·자동 배치

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 박상은 |
| 담당 서비스 | Scenario/Simulation |
| 요구사항 | FR-SCN-018, FR-SCN-023, FR-SCN-027, FR-SCN-028, FR-SCN-030, FR-OPT-004, FR-OPT-005, FR-OPT-007, FR-OPT-008 |
| 인증 | Bearer Access Token |

지키기형/최고 매출형 정책에 따른 배치 후보와 월별 현금 보유 목표를 계산한다. 후보 조회는 PREVIEW이고 카드·정책·ScenarioVersion을 저장하지 않는다. **`autoPlace=true` 한 번의 탐색이 두 유형의 상위 10개를 함께 낸다**(2026-09-24, [OPT-02](opt.md) `plans[]`) — 유형별로 다시 호출하지 않는다. 사용자가 한 안을 선택하면 CARD-07로 승인한다.

**2026-09-21 결정(Spec `2026-09-18-optimization-search-capacity`) — 분기는 `N`이 아니라 `autoPlace`다.**

비활성 카드(`enabled=false`, CARD-03 `INACTIVE`)는 `autoPlace=false` 정책 평가, 탐색공간 `N`, 동기/비동기 후보 평가와 축소 입력에서 제외한다(FR-SCN-009). 카드 효과·일정 저장값은 보존한다. 기준월 카드의 현금 반영일은 [공통 계산 정책 §2](../../FINANCIAL_SIMULATION_POLICY.md#2-범위와-용어)를 따른다.

| 조건 | 응답 | 처리 |
| --- | --- | --- |
| `autoPlace=false` | `200 OK` + 결과 | 탐색 없이 **현재 배치 그대로** 평가. Twin 조회 1회 + 12개월 투영 1회 |
| `autoPlace=true` | `202 Accepted` + `jobId` | **탐색공간 `N`과 무관하게** Job 접수. Worker가 필요하면 줄인 뒤 전수 탐색한다 |

`202` 경로는 `jobType=OPTIMIZATION`이며 접수·멱등성·진행 정보(`unit=CANDIDATE`)·취소는 [Simulation Job 상세 계약](../simulation-job-contract.md)을 따른다. 완료 후 결과는 [OPT-02](opt.md)로 조회하며, **동기 `200`은 Preview 객체, OPT-02는 후보 목록 객체다** (2026-09-19 FE-010 사용자 승인 정정). 프론트는 `jobId` 존재로 재사용 `200`도 Job으로 구분하고, 동기 `optimizationId` 또는 완료 Job의 `resultRef`로 OPT-02를 조회해 후보별 승인 자료를 얻는다.

> **이전 계약(2026-09-14 BE-033)에서 바뀐 것.** 예전에는 `N ≤ N_TARGET`(200)이면 요청 스레드가 그 자리에서 전수 탐색해 동기 `200`을 돌려줬다. 그 경로는 응답 전에 `jobId`가 없어 **취소 버튼을 달 수 없었고**(`FR-JOB-008` 미충족), 그러면서도 `simulation_job`을 최대 60초 `RUNNING`으로 붙잡아 같은 사업장의 다른 Job을 막았다. Track A도 어차피 `simulation_job` 행을 만들고 있었으므로 **그 `jobId`를 사용자에게 돌려주는 쪽으로 통일**했다. `N_TARGET`·`sync-timeout-seconds` 설정은 제거됐다.

폐기된 [OPT-01](opt.md)이 담당하던 접수 경로를 이 API가 승계했다.

**2026-09-21 — 축소 주체가 AI에서 Backend로 바뀐다.** 예전에는 `202` 경로의 축소를 [`AI-I04`](../internal/ai.md)(`POST /internal/ai/search-reductions`)에 맡겼다. 실측(2026-09-18, gpt-4o-mini)에서 **1.5조 조합이 2라운드 18.2초에 20%만 줄어 목표에 도달하지 못했고, 같은 입력 재실행 편차가 약 1만 배**였다. 조합 수는 카드별 후보 수의 곱인데 모델이 곱셈 결과를 틀리는 것이 원인이다. 축소는 "어느 달을 남기면 조합 수가 목표 이하가 되는가"라는 **숫자 판정**이므로 제1원칙상 Backend의 일이다 — 쌍별 충돌표와 결정론적 슬롯 제거로 대체했다. `AI-I04` 계약 자체는 남기되 **Simulation이 호출하지 않는다.** API 요청·응답 형태는 바뀌지 않는다.

### 1. Request

`POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/operating-profile`

| 필드 | 타입 | 필수·설명 |
| --- | --- | --- |
| operatingPolicy | object | O. [OperatingPolicy](../prototype-v6.md)의 두 유형·비율·분모·버전 |
| autoPlace | boolean | O. true면 위임 카드의 허용 시작 월 안에서 후보 탐색. false면 현재 배치의 목표만 평가 |
| expectedScenarioVersion | integer | O. 현재 초안 버전 |
| expectedTwinVersion | integer | O. 비교할 기본 예상 버전. 두 유형 비교에 동일값 사용 |

```json
{
  "operatingPolicy": {
    "profileType": "KEEP_RESERVE",
    "reserveRatio": 0.3,
    "basis": "BASELINE_REVENUE",
    "targetMetric": "MONTH_END_CASH_BALANCE",
    "policyVersion": "V6_20260908"
  },
  "autoPlace": true,
  "expectedScenarioVersion": 3,
  "expectedTwinVersion": 14
}
```

### 2. Response — 202 Accepted (`autoPlace=true`)

| 필드 | 타입 | 설명 |
| --- | --- | --- |
| jobId | String | Job ID. `Location` 헤더에 상태 조회 URL |
| type | String(ENUM) | `OPTIMIZATION` |
| status | String(ENUM) | `QUEUED` |

```json
{ "jobId": "job_01JL1", "type": "OPTIMIZATION", "status": "QUEUED" }
```

같은 `Idempotency-Key` 재요청, 또는 키가 달라도 `(businessId, operationScope=OPTIMIZATION, requestHash)`가 같은 `QUEUED`·`RUNNING` Job이 있으면 새 Job을 만들지 않고 `200 reused=true`로 기존 Job을 반환한다([상세 계약](../simulation-job-contract.md)).

### 2-1. Response — 200 OK (`autoPlace=false`)

탐색을 하지 않으므로 감사용 `optimization_run`을 만들지 않는다 — 응답의 `optimizationId`는 `null`이다.

| 필드 | 타입 | 설명 |
| --- | --- | --- |
| resultKind | PREVIEW | 최종 저장 결과 아님 |
| operatingPolicy | object | 요청 정책의 확인된 Snapshot |
| source | object | scenarioVersion/twinVersion/engineVersion/policyVersion. 승인 시 재검증 |
| placements | array | 카드 ID·회차 시작 월·길이·근거. **현재 저장된 실행 월 그대로**이며 이 경로는 배치를 바꾸지 않는다 |
| goalEvaluation | object | 월별 목표·잔액·미달과 연매출/운영손익. [GoalEvaluation](../prototype-v6.md) 참조 |
| searchEvidence | object | 탐색 근거. 부분 탐색을 전역 최적이라고 표시하지 않음 |
| searchEvidence.generatedCandidates | integer | 생성 후보 수 (FR-OPT-002). 이 경로는 항상 `1`(현재 배치 하나) |
| searchEvidence.evaluatedCandidates | integer | 실제 평가 후보 수 (FR-OPT-002). 이 경로는 항상 `1` |
| searchEvidence.rejectedByConstraint | integer | Cash Gap 등 하드 제약으로 제거된 수. 이 경로는 항상 `0` — 거를 후보가 없다 |
| searchEvidence.retryCount | integer | 축소 재시도 횟수(`FR-OPT-003`). 이 경로는 항상 0. **`FR-OPT-009`(제한 재탐색)는 MVP 제외라 이 필드가 세지 않는다** (2026-09-14 OQ-044) |
| searchEvidence.searchComplete | boolean | 대상 공간을 끝까지 봤는지. 이 경로는 항상 `true` |
| searchEvidence.selectionBasis | String(ENUM) | `KEEP_RESERVE` \| `MAX_REVENUE` |
| searchEvidence.resultState | String(ENUM) | `OPTIMAL` \| `BEST_IN_REDUCED` \| `BEST_SO_FAR` \| `INFEASIBLE`. 아래 표 참조. 이 경로는 항상 `OPTIMAL` |
| searchEvidence.reductionRounds | integer | 탐색공간 축소 횟수. 이 경로는 항상 0 |
| scenarioVersion | integer | 원본 버전, 조회로 증가하지 않음 |

```json
{
  "resultKind": "PREVIEW",
  "operatingPolicy": {
    "profileType": "KEEP_RESERVE",
    "reserveRatio": 0.3,
    "basis": "BASELINE_REVENUE",
    "targetMetric": "MONTH_END_CASH_BALANCE",
    "policyVersion": "V6_20260908"
  },
  "source": {
    "scenarioVersion": 3,
    "twinVersion": 14,
    "engineVersion": "engine-v6-review",
    "policyVersion": "V6_20260908"
  },
  "placements": [
    {
      "cardId": "card_02",
      "executionMonths": [
        "2026-11"
      ],
      "runDurationMonths": 1,
      "reason": "탐색 없이 현재 배치를 그대로 평가함(autoPlace=false)"
    }
  ],
  "goalEvaluation": {
    "monthly": [
      {
        "month": "2026-09",
        "baselineRevenue": 10000000,
        "storeReserveWish": 2000000,
        "targetBalance": 3000000,
        "endingBalance": 4000000,
        "shortfall": 0
      }
    ],
    "shortfallMonthCount": 0,
    "totalShortfall": 0,
    "minimumGoalMargin": 1000000,
    "totalRevenue": 120000000,
    "totalOperatingResult": 24000000,
    "hardConstraintsSatisfied": true,
    "status": "MET",
    "riskResolution": "MONTHLY",
    "limitations": [
      "월말 자료 기반이며 월중 자금 부족을 배제할 수 없습니다."
    ]
  },
  "searchEvidence": {
    "generatedCandidates": 1,
    "evaluatedCandidates": 1,
    "rejectedByConstraint": 0,
    "retryCount": 0,
    "searchComplete": true,
    "selectionBasis": "KEEP_RESERVE",
    "resultState": "OPTIMAL",
    "reductionRounds": 0
  },
  "scenarioVersion": 3,
  "optimizationId": null
}
```

monthly는 첫 월만 발췌한 예시이며 실제 응답은 12개월이다. 합계·최솟값은 전체 12개월 기준이다. 월별 목표가 있으므로 reserveFloor 한 숫자나 평균값으로 대체하지 않는다.

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | 유형/비율/분모 조합 오류 |
| 401 | UNAUTHORIZED | 인증 실패 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·시나리오 없음/권한 없음 |
| 409 | VERSION_CONFLICT | Scenario/Twin이 요청 기준과 다름 |
| 422 | INCOMPLETE_CARD_EXISTS | 금액·기간·켠 효과의 기준값 미확정, 또는 **실행 월 미선택**. 저장은 허용하고 접수에서 거부해 Job을 만들지 않는다 (BE-034) |
| 422 | INVALID_EXECUTION_MONTHS | 실행 월 2개 이상·형식 오류, `AUTO_PLACED` 카드의 허용 월 밖 배치 (BE-034, 2026-09-25 회차 겹침 삭제) |
| 422 | CARD_LOCKED | 잠긴 카드를 이동하려 함 |
| 422 | OVERLAPPING_EFFECTS_REQUIRE_CONFIRMATION | 동일 비용/기간 효과 중복. **BR-042 근거 · 판정 미구현 — 후속 이슈** (2026-09-15) |
| 422 | NO_SEARCHABLE_VARIABLE | 모든 카드가 잠겨 탐색 변수 없음 |
| 503 | SIMULATION_INTAKE_UNAVAILABLE | `202` 경로에서 접수 commit을 확인하지 못함. `jobId`를 반환하지 않는다 |

**2026-09-21 — 이 표에서 세 개가 빠졌다.**

| 빠진 것 | 왜 |
| --- | --- |
| `422 NO_VALID_PLACEMENT` | `autoPlace=true`가 전부 `202`가 되면서 **던질 자리가 없다.** 유효 후보 0건은 실패가 아니라 Job 결과다 — Job은 `SUCCEEDED`이고 `resultState=INFEASIBLE` + `conflicts`·`minimumRelaxations`를 담는다(`FR-OPT-010`). 프론트는 재시도 버튼이 아니라 제약 완화 안내를 보여준다 |
| `422 SEARCH_SPACE_TOO_LARGE` | **상한 자체를 없앴다.** `FR-OPT-003`은 "상한을 넘으면 범위 축소를 적용하라"이지 거절하라가 아니다. 줄여도 목표에 못 미치면 그대로 전수 탐색하고, 예산이 다하면 좋은 조합부터 본 만큼으로 `BEST_SO_FAR`를 낸다.<br>한동안 "조합 수를 셀 수 없음"(`long` 오버플로)만 남겨 뒀는데 그것도 2026-09-21 에 뺐다 — **하필 그 구간이 최대 부하 그 자체**였기 때문이다. 카드 20장 × 12개월이면 `12²⁰ ≈ 38해`로 `long` 한계의 416배라, 남겨 두면 축소가 가장 필요한 요청을 접수에서 막는다. 서버는 이제 정확한 조합 수를 세지 않고 "상한을 넘었나"만 본다 |
| `409 OPTIMIZATION_ALREADY_RUNNING` | 요청 스레드가 Job을 직접 선점하지 않으므로 **선점 실패라는 사건이 없다.** 같은 사업장에 `RUNNING` Job이 있어도 거절하지 않고 `202 QUEUED`로 받는다 — "사업장당 `RUNNING` 하나"(INF-004)는 워커의 선점 조건이 계속 지키며, 사용자에게는 거절 대신 대기이고 `jobId`가 있으니 취소도 된다 |

#### 결과 상태

| resultState | 의미 | 사용자에게 |
| --- | --- | --- |
| `OPTIMAL` | 전체 탐색공간을 전수 탐색해 끝냄 | 최적안이라고 말해도 된다 |
| `BEST_IN_REDUCED` | 줄인 공간 안에서의 최적 | **최적이라고 부르지 않는다.** "탐색 범위를 줄여 찾은 안"으로 표기 (FR-AI-009) |
| `BEST_SO_FAR` | 탐색 예산(60초) 소진. 그때까지 본 것 중 최선 | 남은 공간이 있음을 표시 |
| `INFEASIBLE` | 하드 제약을 만족하는 후보 0건 | 충돌 조건과 최소 완화 조건을 표시 (FR-OPT-010) |

### 4. 처리 규칙

- 지키기형은 **유보 목표 미달 합계 → 12개월 최저 월말 잔액** 순, 최고 매출형은 **12개월 계획 매출 합계 → 12개월 최저 월말 잔액** 순으로 평가한다. **사전식(lexicographic)이며 가중합이 아니다** (`FR-OPT-007`, `FR-SCN-031`). 2026-09-24에 지키기형 `미달 월 수`와 최고 매출형 `운영손익`을 순위 기준에서 뺐다 — 두 값은 `goalEvaluation`에 표시용으로 남는다.
- **2026-09-21 — 지키기형 목표가 "월말 누적 잔액"에서 "그 달 순현금 유보"로 바뀌었다** (`FR-SCN-027`, `policyVersion=V7_20260921`). `targetBalance`는 이제 **그 달 기준 순현금흐름 × 비율**이고 비교 대상은 **월말 잔액이 아니라 그 달 순현금흐름**이다. 계산식과 음수 달 처리는 [prototype-v6 §3-1](../prototype-v6.md)에 있다. `V6_20260908`으로 저장된 시나리오는 옛 규칙 그대로 계산한다.
- **순위 2순위가 "최저 월말 잔액"인 이유.** 유보 목표가 흐름 기준으로 바뀌면서 *통장에 얼마가 있는지*가 1순위에서 빠졌다 — 그대로 두면 통장 100만인 가게와 2억인 가게가 같은 점수를 받는다. 미달 합계가 같을 때 **현금이 더 두둑하게 남는 배치**가 앞서도록 잔액을 2순위로 올린다.
- **허용오차 밴딩은 폐기한다 (2026-09-24).** 예전(2026-09-14, BE-033)에는 1등 값의 5% 안을 동점으로 묶어 2단계로 재정렬했는데, 묶음에 누가 들지는 전체 1등이 정해져야 알 수 있어 후보를 1만 개까지 들고 있어야 했고, 1등 미달이 0원이면 묶음이 "미달 0원 전부"가 되어 그마저 넘쳤다. 이제 기준을 차례대로 엄격히 비교한다.
- 최종 동점은 실행 월 오름차순 → 카드 ID 오름차순으로 깬다. 같은 입력은 항상 같은 결과를 낸다.
- **유형별 상위 10개만 유지한다 (2026-09-24).** 유형마다 크기 10의 우선순위 큐를 두고 맨 앞에 10개 중 가장 낮은 순위를 둔다. 10개 미만이면 넣고, 차 있으면 맨 앞과 비교해 새 후보가 더 좋을 때만 맨 앞을 빼고 넣는다. 기준이 엄격한 순서라 10등 밖 후보는 끝까지 10등 안에 들 수 없어 버려도 순위가 틀어지지 않는다. 탐색이 끝나면 각 큐를 순위대로 정렬해 저장한다. 유형 안에서 지표가 같은 후보를 중복으로 묶지 않는다 — 배치가 다르면 다른 안이다.
- 목표만 못 맞추면 200 / goalEvaluation.status=TARGET_SHORTFALL로 가장 가까운 유효 후보와 미달 금액을 보여준다. 현금 음수(Cash Gap) 후보는 제외한다.
- 일별 자료가 없는 구간은 MONTHLY/MIXED와 한계를 표시한다. 날짜별 안전을 확정하지 않는다.
- 금액·나비효과 비율·기간을 추천을 위해 임의 변경하지 않는다. 잠금·직접 선택 월·허용 월·회차 간격/길이를 유지한다.
- 사용자 희망 잔액(storeReserveWish)과 명시 Hard Constraint는 별개다. 이 API(CARD-06 기본 흐름)에서 명시 Hard Constraint는 월말 잔액 < 0원(Cash Gap) 고정 규칙이며, 희망 잔액 미달은 하드 제약 위반이 아니라 TARGET_SHORTFALL이다. **월 순현금흐름이 음수인 것만으로 후보를 제거하지 않는다** — V7 에서 유보 목표 미달은 순위에서 밀릴 뿐이고 제외는 Cash Gap 뿐이다(`FR-SCN-028`). **V7 에서 희망 잔액은 유보 목표(흐름)에 섞지 않는다** — 단위가 달라 `max` 로 묶으면 "희망 잔액 1,000만"이 "매달 순현금 1,000만 이상"이 돼 버린다. 희망 잔액을 하드 제약으로 승격하는 기능은 **MVP 범위 밖이다 (2026-09-14 확정, OQ-042 `RESOLVED`).** OQ-041이 지정했던 [OPT-01](opt.md)의 `goal=KEEP_MINIMUM_RESERVE`가 `DEPRECATED`가 되었고 대체 입력 필드를 신설하지 않는다. **Hard Constraint는 Cash Gap 하나로 고정**한다. `docs/open-questions.md` OQ-042 참조.
- 계산량은 `n-max`(완전탐색이 감당하는 최대 조합 수)로 제한한다. `N`이 그보다 크면 **`n-max` 이하가 될 때까지 탐색공간을 줄인 뒤** 전수 탐색한다. **`n-max`·`n-floor`는 Backend가 정한다**(제1원칙, `NFR-013`). `n-max = 1,000,000`은 2026-09-18 실측값이다 — 카드 15장·카드당 효과 2개 기준으로 40초에 1,021,670개, 60초에 2,584,124개를 평가했다.
- **줄여도 `n-max`에 못 미치면 거절하지 않는다.** 그대로 전수 탐색하고, 예산이 다하면 `resultState=BEST_SO_FAR`를 낸다. 열거가 랭크합 순서로 돌기 때문에 중간에 끊겨도 "각 카드 최선안에서 k칸 이내로 양보한 조합은 전부 봤다"가 성립한다 (`FR-OPT-003`, `FR-AI-013`).
- **축소는 Backend가 결정론적으로 한다 (2026-09-21 도입, 2026-09-24 V2로 기준 변경, `FR-OPT-003`).** 여유액은 모두 **해당 월**의 유보 목표 대비 금액이다(남으면 +, 부족하면 −).
  - ⓪ **등급.** 계산 기간 안에 효과가 온전히 들어가고 단독 Cash Gap이 없는 월만 남긴다. **그런 월이 하나도 없는 카드는 원래 후보를 그대로 둔다** — 기간을 넘치는 달을 무조건 막지 않는다.
  - ① **단독 여유액.** 카드·월 후보마다 그 카드만 그 달에 놓았을 때의 해당 월 여유액을 잰다.
  - ② **후보 점수.** 같은 달 후보가 있는 다른 카드와 둘을 함께 놓은 해당 월 여유액을 잰다(쌍별 표는 한 번만 만든다 — 두 슬롯만의 값이라 다른 슬롯을 지워도 변하지 않는다). 후보 점수는 짝 중 음수가 있으면 **음수만 합산**, 모두 0 이상이면 **최솟값**, 같은 달에 아직 남은 짝이 없으면 **①의 단독 여유액**이다. 점수 하위 최대 3개를 제거 후보로 추린다(동점은 카드 ID → 월).
  - ③ **대체 비교.** 제거 후보마다 같은 카드의 남은 월 중 가장 좋은 달로 옮길 때 ①의 단독 여유액이 얼마나 줄어드는지 잰다(그 후보가 카드의 최선 월이 아니면 감소 0). 감소액 작은 순 → 후보 점수 낮은 순 → 카드 ID → 월 순으로 첫 번째 하나를 지운다.
  - 지운 뒤 남은 후보로 ②부터 다시 계산하고 `N ≤ n-max`가 될 때까지 반복한다. 카드당 마지막 1개는 빼지 않는다 — 매 반복 하나씩 지우고 모든 카드가 1개가 되면 멈추므로 무한 반복은 없다. 같은 입력은 항상 같은 축소 결과를 낸다.
  - **한계.** 축소는 배치 월 한 달만 본다 — 반복 비용·지연 매출처럼 다른 달에 걸친 효과는 최종 전수 탐색에서만 반영된다. 같은 달 3장 이상이 겹치는 부담도 쌍으로는 잡지 않고 전수 탐색이 걸러낸다. 축소 기준이 유보 목표 여유액이므로 최고 매출형 1등은 줄인 공간 안의 최선이다(`BEST_IN_REDUCED`).
- **축소 단계의 진행률은 내보내지 않는다 (2026-09-21).** `JOB-01`의 `phase`는 `PREPARING → CALCULATING`으로 바로 넘어간다 — Backend 축소가 1초 미만이라 진행률 바가 뜰 시간이 없다. 진행 정보는 `CALCULATING` 단계의 `unit=CANDIDATE`(실제 평가 후보 수)만 쓴다. `searchEvidence.reductionRounds`는 **화면용이 아니라 감사값**이며, 뺀 (카드, 달) 슬롯 수를 담는다 — 예전 "AI 라운드 수 0~3" 범위 가정은 더 이상 성립하지 않는다.
- **탐색 예산은 60초, Job 마감은 70초다 (2026-09-21).** 차액 10초는 저장 몫이다 — 1등 후보 평가·추천안 선정·DB 쓰기가 여기서 돈다.
  탐색은 주어진 예산을 끝까지 쓰므로(후보를 하나씩 평가하며 마감을 확인한다) 마감을 그대로 주면 `BEST_SO_FAR`를 들고 돌아온 순간이 이미 마감이라
  **부분 결과가 저장도 못 되고 `JOB_EXECUTION_TIMEOUT`으로 버려진다** — 2026-09-21 E2E(카드 20장 × 효과 3개)에서 실제로 그랬다.
  예전에는 이 예산을 `AI 축소 20초 + 탐색 40초`로 나눠 써서 저장 시간이 우연히 남아 있었고, 축소를 Backend로 옮기며(1초 미만) 그 칸막이가 사라진 것이 원인이다.
  탐색 예산 초과 시 `resultState=BEST_SO_FAR`로 반환하며 부분 결과임을 표시한다. NFR-013(1,000 후보 10초)은 **계산 완료 시간**이지 HTTP 응답 시간이 아니다.
- CARD-07 승인 시 원본 source와 현재 버전을 검증한다. 변경되었다면 409이고 입력/정책을 부분 저장하지 않는다.

### 5. 검증 항목

- [ ] 유형만 바꾸고 배치/입력이 같으면 매출·비용·현금 계산값이 같다.
- [ ] KEEP_RESERVE의 월별 목표가 `baselineNetCashflow`와 `reserveRatio`로 복원된다(V7). `V6_20260908` 저장분은 `baselineRevenue` 기준으로 복원된다.
- [ ] 기준 순현금이 음수인 달은 목표가 그 값 그대로다 — 카드를 안 놓으면 `shortfall=0`, 놓으면 지출액만큼 미달.
- [ ] 미달 합계가 같은 두 후보는 **최저 월말 잔액이 큰 쪽**이 앞선다(`FR-SCN-031`).
- [ ] MAX_REVENUE 순위가 잔액 합계가 아니라 계획 매출 합계를 사용한다.
- [ ] 목표 미달 후보와 하드 제약 실패를 구분한다.
- [ ] 취소하면 정책/카드/버전이 바뀌지 않고 승인 시 최신 source를 검증한다.
- [ ] `autoPlace=false` → `200` + `resultState=OPTIMAL`, `generatedCandidates=1`, `optimizationId=null`.
- [ ] `autoPlace=true` → **탐색공간이 2든 298만이든** `202` + `jobId`, `Location` 헤더 존재.
- [ ] 같은 `Idempotency-Key` 재요청 → 자원이 1개. 다른 키·같은 요청 해시 → `200 reused=true`.
- [ ] 같은 사업장에 `RUNNING` Job이 있어도 `409`가 아니라 `202 QUEUED`로 받는다.
- [ ] 카드 20장 × 허용월 12개(`12²⁰`, `long`으로 셀 수 없는 크기)도 **거부 없이 접수**되고 축소를 거쳐 계산된다.
- [ ] 하드 제약 만족 후보 0건 → Job은 `SUCCEEDED` + `resultState=INFEASIBLE`. `422`가 아니다.
- [ ] 축소가 목표에 못 미쳐도 Job이 실패하지 않는다 → `BEST_SO_FAR` 또는 완주.
- [ ] 계산 기간을 넘치는 달밖에 없는 카드가 후보에서 사라지지 않는다.
- [ ] 같은 입력을 두 번 호출하면 `placements`와 순위가 완전히 동일하다(결정론).
- [ ] 후보 입력 순서를 섞어도 유형별 상위 10개와 순서가 바뀌지 않는다(허용오차 밴딩 없음).
- [ ] 미달 합계가 같은 지키기형 후보, 계획 매출이 같은 최고 매출형 후보는 최저 월말 잔액이 큰 쪽이 앞선다. 미달 월 수·운영손익은 순위에 영향을 주지 않는다.
- [ ] 유효 후보가 10개를 넘어도 유형별 결과는 정확히 10개이며, 전체를 정렬해 자른 상위 10개와 같다.
- [ ] `policyVersion=V8_20260924`의 MAX_REVENUE 실행에서도 지키기형 상위 10개가 함께 나온다.
- [ ] 미달이 전혀 없는 입력에서도 축소가 해당 월 여유액으로 슬롯을 구분해 지운다(카드 ID 순으로만 지우지 않는다).
- [ ] 축소 예시(카드 4장: 8~12월 기본 여유 +480/+500/+450/+460/+800만) 첫 반복이 `인테리어@12월`을 지운다.
- [ ] 탐색 예산(60초) 초과 → **Job 은 `SUCCEEDED`** 이고 `resultState=BEST_SO_FAR`, `searchComplete=false`. 실패가 아니며 부분 결과가 저장된다.
- [ ] `searchEvidence`의 `generatedCandidates`·`evaluatedCandidates`·`rejectedByConstraint`가 응답에 있다(FR-OPT-002).

---

### 2026-09-19 FE-010 승인 흐름 보완

추천 조회는 초안을 변경하지 않는다. OPT-02의 `plans[].approval`에 고정된 `source`·`operatingPolicy`·`moves`를 사용자가 확인한 뒤 CARD-07로 제출한다. `expectedScenarioVersion`은 해당 source의 scenarioVersion이다. 현재 초안/Twin과 충돌하면 409이며 새 값을 추정하여 재제출하지 않는다.

AUTO_PLACED의 허용 월은 사용자 명시 선택이다. 반복 회차의 전체 executionMonths·회차 간격·기간을 계산과 승인에서 동일하게 사용한다. 기존 결과 중 요청 정책/전체 회차 계산 근거가 보존되지 않은 결과는 approval이 없으며 표시만 가능하다.

## [CARD-07] 타임라인 실행 월 편집

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 박상은 |
| 담당 서비스 | Scenario |
| 요구사항 | FR-SCN-017, FR-SCN-019, FR-SCN-030 · BR-047 |
| 인증 | Bearer Access Token |

타임라인에서 여러 카드의 실행 월을 한 번에 변경한다. 카드마다 시작 월 하나와 runDurationMonths를 보존한다(2026-09-25 — 여러 달은 `AUTO_PLACED` 후보로 보낸다). FIRST_EXECUTION 나비효과는 첫 실행 월 이동에 따라 함께 이동하며 기간 초과 시 오류/재확인을 반환한다.

### 1. Request

`PATCH /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/timeline`



| 필드 | 설명 | 타입 | 필수 |
| --- | --- | --- | --- |
| operatingPolicy | CARD-06에서 확인한 OperatingPolicy 객체. 유형/비율 승인 시 함께 반영 | object | X |
| source | 승인 후보의 scenarioVersion/twinVersion/engineVersion/policyVersion | object | 유형/자동 후보 승인 시 O |
| moves | 사용자 승인한 카드별 실행 월. 정책만 변경할 때 빈 배열 허용 | array | O |
| moves[].cardId | 카드 ID | string | O |
| moves[].scheduleMode | USER_SELECTED 또는 AUTO_PLACED | enum | O |
| moves[].runDurationMonths | 한 번 실행이 이어지는 개월 수 1~12. 기존 값과 함께 검증 | integer | O |
| moves[].executionMonths | 직접 선택 또는 확정된 실행 월 | array<string> | 조건부 |
| moves[].allowedMonths | 자동 배치 허용 월 | array<string> | 조건부 |
| expectedScenarioVersion | 현재 버전 | integer | O |

```json
{
  "moves": [
    {
      "cardId": "card_01",
      "scheduleMode": "USER_SELECTED",
      "executionMonths": [
        "2026-10",
        "2026-12"
      ],
      "runDurationMonths": 1
    },
    {
      "cardId": "card_02",
      "scheduleMode": "AUTO_PLACED",
      "executionMonths": [
        "2026-11"
      ],
      "allowedMonths": [
        "2026-11",
        "2027-01"
      ],
      "runDurationMonths": 1
    }
  ],
  "expectedScenarioVersion": 4,
  "operatingPolicy": {
    "profileType": "KEEP_RESERVE",
    "reserveRatio": 0.3,
    "basis": "BASELINE_REVENUE",
    "targetMetric": "MONTH_END_CASH_BALANCE",
    "policyVersion": "V6_20260908"
  },
  "source": {
    "scenarioVersion": 4,
    "twinVersion": 14,
    "engineVersion": "engine-v6-review",
    "policyVersion": "V6_20260908"
  }
}
```

### 2. Response — 200 OK

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| cards | 변경된 카드별 실행 정책 | array |
| previewStatus | STALE 또는 READY | enum |
| scenarioVersion | 수정 후 버전 | integer |

```json
{
  "cards": [
    {
      "cardId": "card_01",
      "scheduleMode": "USER_SELECTED",
      "executionMonths": [
        "2026-10",
        "2026-12"
      ],
      "runDurationMonths": 1
    }
  ],
  "previewStatus": "STALE",
  "scenarioVersion": 5,
  "operatingPolicy": {
    "profileType": "KEEP_RESERVE",
    "reserveRatio": 0.3,
    "basis": "BASELINE_REVENUE",
    "targetMetric": "MONTH_END_CASH_BALANCE",
    "policyVersion": "V6_20260908"
  }
}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | 형식·필수값·허용 범위 위반 |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·대상 리소스가 없거나 접근할 수 없음 |
| 409 | VERSION_CONFLICT | If-Match 또는 기준 버전 충돌 |
| 422 | CARD_LOCKED | 잠긴 카드 이동 |
| 422 | INVALID_EXECUTION_MONTHS | 실행 월 2개 이상·형식·범위 오류 |

### 4. 프런트 처리

- 드래그뿐 아니라 키보드·체크박스 방식으로 월 추가·해제를 지원한다.
- 수정 후 이전 Preview가 오래되었음을 표시하고 다시 계산한다.

### 5. 백엔드·데이터 구현 메모

- 승인된 operatingPolicy와 source·moves를 최신 Twin·ScenarioVersion 및 잠금·허용 월·제약으로 다시 검증하고 한 트랜잭션에서 반영한다. AUTO_PLACED의 승인 요청에는 executionMonths와 allowedMonths가 모두 필요하다.
- 요청 전체를 원자적으로 검증·반영한다.
- 카드 실행 월과 효과 적용 시점을 혼동해 덮어쓰지 않는다.

### 6. 검증 항목

- [ ] 카드 2개 일괄 변경 중 하나가 실패하면 전체 롤백한다.
- [ ] 잠긴 카드가 포함되면 422를 반환한다.


---

> 상태: `REVIEW` · 담당자: 박상은 · Notion 상세 계약 이관본

## [CARD-08] 편집기 미리보기

> **2026-09-14 확정 (OQ-046).** 배선 담당은 **BE-044**(`S15P21A308-287`, 최태선)다 — 5개 Spec이 "CARD-08 Preview 배선은 BE-044"로 인계했다.
> **Preview 결과를 저장하지 않는다.** 계산해서 응답만 주고 끝이며 `resultId`를 발급하지 않는다(`prv_` 접두사는 이 API에서 쓰지 않는다). 편집 중 그래프는 화면이 들고 있고 재조회 경로가 없으므로 만료(TTL)도 없다 — `SIM-02`의 `410 RESULT_EXPIRED`는 이 결정으로 삭제됐다.
> 대신 **`previewStatus`·`inputVersion`으로 응답 순서 역전을 막는다.** 카드를 빠르게 여러 번 옮기면 늦게 도착한 과거 응답이 최신 그래프를 덮어쓸 수 있다.

매출·변동비·공헌이익과 실제 현금 영향을 분리하고 기본 예상 대비 전체 변화와 직접 효과만 대비 나비효과를 구분한다. 세부 응답 필드·위험 해상도는 [계산 보완안](../financial-calculation.md)의 REVIEW 사항이며 미완성 효과를 AI 가정으로 채워 실행하지 않는다.

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Scenario |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-SIM-016, FR-SIM-017, BR-016 |
| 관련 이벤트 | 없음 |

편집기 상단 `예상 월말 잔액` 그래프에는 이 응답의 `monthly[].endingBalance`와 같은 월 목표선을 사용한다. `netCashFlow`를 잔액으로 대신 표시하지 않는다. 입력 변경 시 STALE로 처리하고 클라이언트 요청 순서/입력 버전이 지난 응답은 적용하지 않는다.

편집 중 즉시 확인용 계산입니다. **동기 응답**이며 결정론적 규칙을 사용해 같은 입력이면 결과가 변하지 않습니다. Preview 결과는 저장 · 비교 · 알림 판정에 사용하지 않습니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/preview
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `scenarioId` | 시나리오 ID | String | O | `scn_01JG2M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| inputVersion | 편집 세션의 입력 버전. **서버는 해석하지 않고 응답에 그대로 돌려준다** — 프론트가 자기 최신 값과 다른 응답을 버려 늦게 도착한 과거 응답이 최신 그래프를 덮지 않게 한다 | integer | O | 7 |
| scenarioVersion | 이 요청이 딛고 선 시나리오 버전. 실제 계산 버전과 다르면 `previewStatus=STALE` 이다. 없으면 대조하지 않는다 | number | X | 6 |
| twinVersion | 기준 Twin 버전. 미지정 시 최신 확정 Twin | number | X | 18 |
| placements | **저장하지 않은 배치.** 목록에 있는 카드만 저장된 시작 월 대신 이 달로 계산한다. 없으면 저장된 배치 그대로다. 결과를 저장하지 않는다 | Array | X | `[{}]` |
| placements[].cardId | 이 초안의 계산 대상 카드 ID. 없는 카드·꺼 둔 카드·중복이면 `400 VALIDATION_ERROR` | String | O | `card_01JG2M7XKPZ9WY2RTBCDEF` |
| placements[].executionMonth | 계산할 시작 월 `YYYY-MM`. 기준 12개월 밖이면 `422 INVALID_EXECUTION_MONTHS`. **후보 월 포함 여부는 보지 않는다** — 잠긴 카드는 후보 밖에 있을 수 있다(BR-041) | String | O | `2026-11` |

```json
{ "inputVersion": 7, "scenarioVersion": 6, "twinVersion": 18 }
```

```json
{ "inputVersion": 7, "scenarioVersion": 6, "twinVersion": 18,
  "placements": [{ "cardId": "card_01JG2M7XKPZ9WY2RTBCDEF", "executionMonth": "2026-11" }] }
```

> **2026-09-25 추가 (Spec 2026-09-25-placement-recommendation-flow B-1).** 배치 화면에서 카드를 끌 때마다 저장하지 않고 그래프를 다시 그린다. 계산 경로는 저장된 배치와 같다 — 저장된 카드의 복사본에 시작 월만 바꿔 끼운다.

> **2026-09-14 추가 (BE-044).** `inputVersion`·`scenarioVersion` 행이 없어 응답의 `inputVersion`·`previewStatus`가 돌려줄 값의 출처를 갖지 못했다 — 계약 자체의 모순이었다.

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| resultKind | 결과 종류. `PREVIEW` 고정 | String(ENUM) | O | `PREVIEW` |
| previewStatus | `READY` \| `STALE`. 요청의 `inputVersion`이 서버가 아는 최신과 다르면 `STALE` | String(ENUM) | O | `READY` |
| inputVersion | **요청에 실린 입력 버전을 그대로 돌려준다.** 프론트는 자기 최신 값과 다르면 이 응답을 버린다 — 늦게 도착한 과거 응답이 최신 그래프를 덮지 않게 한다 | integer | O | 7 |
| monthly | 12개월 배열. 편집기 상단 `예상 월말 잔액` 그래프의 원천 | Array | O | `[{}]` |
| monthly[].month | `YYYY-MM` | String | O | `2026-11` |
| monthly[].endingBalance | **월말에 통장에 남는 돈(원).** 그래프는 이 값으로 그린다 | number | O | 4120000 |
| monthly[].netCashFlow | 그 달 유입 − 유출(원). **`endingBalance`와 다른 값이며 잔액 대신 표시하지 않는다** | number | O | -320000 |
| monthly[].baselineRevenue | 그 달 기본 예상 매출(원, 카드 0장). **매출 축이며 현금 유입이 아니다**(BR-001). 분모가 없으면 응답에서 빠진다 — 0원으로 채우지 않는다 (2026-09-27) | number | X | 24000000 |
| monthly[].plannedRevenue | 카드 매출 효과를 반영한 그 달 계획 매출(원). **최고 매출형 순위(`CARD-06`)와 같은 계산**이다. 계산하지 못하면 응답에서 빠진다 (2026-09-27) | number | X | 25200000 |
| scenarioVersion | 계산한 시나리오 버전 | number | O | 6 |
| twinVersion | 기준 Twin 버전 | number | O | 18 |
| engineVersion | 엔진 버전 | String | O | `sim-1.2.0` |
| operatingPolicy | 계산한 v6 운영 목표 Snapshot | object | O | 공통 계약 참조 |
| goalEvaluation | 월별 목표·미달·성과·해상도. `totalRevenue`·`totalOperatingResult`는 `monthly[].plannedRevenue`와 같은 계산으로 채운다 — 분모가 없으면 `null` (2026-09-27) | object | O | 공통 계약 참조 |
| summary.firstCashGapAt | 잔액 0원 미만 최초일. **미리보기는 일별 축을 계산하지 않아 항상 없다** (아래 해상도 주석) | String | X | `2027-02-25` |
| summary.firstReserveBreachAt | 최소 유지 잔액 미달 최초일. **미리보기에서는 항상 없다** | String | X | `2027-01-18` |
| summary.minimumBalance | 최저 예상 잔액(원). **월말 기준**(`SIM-02` `monthlyRisk.minimumMonthEndBalance`와 같은 해상도) | number | O | -840000 |
| summary.safetyMargin | 안전마진(원) = 최저 월말 잔액 − 최소 유지 잔액 | number | O | -3840000 |
| summary.recoveryAt | 회복 시점. **미리보기에서는 항상 없다** | String | X | `2027-02-28` |
| summary.endingBalance | 기간 말 예상 잔액(원) | number | O | 4120000 |
| diffFromBaseline | 기준 미래 대비 차이 | Object | O | `{}` |
| notice | 미리보기 안내 문구 | String | O | `미리보기 결과입니다.` |
| computedAt | 계산 시각 | String | O | `2026-09-05T11:20:00+09:00` |

```json
{
  "resultKind": "PREVIEW",
  "previewStatus": "READY",
  "inputVersion": 7,
  "monthly": [
    { "month": "2026-11", "endingBalance": 4120000, "netCashFlow": -320000 }
  ],
  "scenarioVersion": 6,
  "twinVersion": 18,
  "engineVersion": "sim-1.2.0",
  "summary": {
    "firstCashGapAt": "2027-02-25",
    "firstReserveBreachAt": "2027-01-18",
    "minimumBalance": -840000,
    "minimumBalanceAt": "2027-02-25",
    "maximumShortfall": 840000,
    "safetyMargin": -3840000,
    "recoveryAt": "2027-02-28",
    "endingBalance": 4120000
  },
  "diffFromBaseline": {
    "minimumBalance": -3250000,
    "endingBalance": -4000000
  },
  "notice": "미리보기 결과입니다. 저장·비교·알림 판정에는 사용되지 않습니다.",
  "computedAt": "2026-09-05T11:20:00+09:00",
  "operatingPolicy": {
    "profileType": "KEEP_RESERVE",
    "reserveRatio": 0.3,
    "basis": "BASELINE_REVENUE",
    "targetMetric": "MONTH_END_CASH_BALANCE",
    "policyVersion": "V6_20260908"
  },
  "goalEvaluation": {
    "monthly": [
      {
        "month": "2026-09",
        "baselineRevenue": 10000000,
        "storeReserveWish": 2000000,
        "targetBalance": 3000000,
        "endingBalance": 4000000,
        "shortfall": 0
      },
      {
        "month": "2027-02",
        "baselineRevenue": 10000000,
        "storeReserveWish": 2000000,
        "targetBalance": 3000000,
        "endingBalance": -840000,
        "shortfall": 3840000
      }
    ],
    "shortfallMonthCount": 1,
    "totalShortfall": 3840000,
    "minimumGoalMargin": -3840000,
    "totalRevenue": 120000000,
    "totalOperatingResult": 24000000,
    "hardConstraintsSatisfied": false,
    "status": "INFEASIBLE",
    "riskResolution": "MIXED",
    "limitations": [
      "월중 위험은 일자별 원장을 확보한 구간만 판정했습니다."
    ]
  }
}
```

---

monthly는 첫 월과 현금 부족 월만 발췌했다. 실제는 12개월이고, 합계와 최솟값은 전체 기간 기준이다. 일자형 위험은 원장을 확보한 구간에서만 반환한다.

> **해상도 (2026-09-14, BE-044).** 미리보기는 **월별 12개월 축 하나만 계산한다.** 카드 효과 전개가 월 단위 앵커라 일별 원장에 실을 수 없고, 그대로 일별 축을 돌리면 "카드를 반영하지 않은 날짜 지표"가 편집 화면에 섞인다. 그래서 날짜형 세 필드(`firstCashGapAt`·`firstReserveBreachAt`·`recoveryAt`)는 **응답에서 빠지고**(`null`), 사유를 `goalEvaluation.limitations`에 싣는다 — 월 해상도 값을 날짜로 바꿔 채우지 않는다(BR-001, FR-TWIN-008). 금액 지표는 전부 월말 기준이다.

### 3. Status

| status | response content |
| --- | --- |
| 200 | 계산 성공 |
| 400 | `VALIDATION_ERROR` · `placements` 형식 오류, 없는·꺼 둔·중복 카드 |
| 409 | `TWIN_NOT_READY` |
| 422 | `INCOMPLETE_CARD_EXISTS` · `details`에 `cardId`와 누락 필드 / `INVALID_EXECUTION_MONTHS` · `placements` 의 달이 기준 12개월 밖 |
| 503 | `ENGINE_UNAVAILABLE` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 409,
  "code": "TWIN_NOT_READY",
  "message": "요청을 처리할 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /stores/{storeId}/scenarios/{scenarioId}/preview
→ 200

POST /stores/{storeId}/scenarios/{scenarioId}/simulations
→ [SIM-01] 시뮬레이션 실행
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| `PREVIEW` 결과는 저장·비교·알림 판정에 쓰지 않는다 | [API 공통 규약](../common.md#11-구현-시-반드시-지킬-것) |
| Cash Gap(잔액 < 0)과 Reserve Breach(최소 유지 잔액 미만)를 분리해 내린다 | [API 공통 규약](../common.md#11-구현-시-반드시-지킬-것) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  계산 성공 → `200`
- [ ]  오류 조건 → `409` `TWIN_NOT_READY`
- [ ]  `details`에 `cardId`와 누락 필드 → `422` `INCOMPLETE_CARD_EXISTS`
- [ ]  계산 서버에 연결하지 못했습니다. → `503` `ENGINE_UNAVAILABLE`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가


## [CARD-09] 저장 전 직접 카드 영향 요약

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 박상은 |
| 담당 서비스 | Scenario Tool Gateway / AI |
| 요구사항 | FR-SCN-022, FR-AI-004, BR-035, NFR-034 |
| 인증 | Bearer Access Token. 사업장·매장 권한 검증 |

### 1. Request

`POST /api/v1/businesses/{businessId}/stores/{storeId}/card-impact-summary`

Content-Type: application/json. X-Request-Id는 공통 규약을 따른다. 저장·Job 접수가 없는 동기 설명 요청이다.

| 필드 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| title | string | O | 직접 작성한 카드명 1~100자 |
| effects | array | O | 1개 이상. [효과 공통 계약](../card-effect.md)의 직접 입력값 |
| scheduleMode | enum | O | USER_SELECTED 또는 AUTO_PLACED |
| executionMonths / allowedMonths | array<string> | 조건부 | 공통 실행 월 계약 |

```json
{
  "title": "직원 채용",
  "effects": [
    {
      "effectRole": "DIRECT",
      "effectType": "ONE_TIME_EXPENSE",
      "enabled": true,
      "inputMode": "DIRECT",
      "value": 1000000,
      "valueUnit": "KRW",
      "direction": "INCREASE",
      "valueOperation": "DELTA",
      "rateBasis": null,
      "scope": {
        "type": "STORE",
        "referenceKey": null
      },
      "changeCause": "COST_CHANGE",
      "costLink": {
        "driver": "FIXED"
      },
      "periodAnchor": "EACH_EXECUTION",
      "startOffsetMonths": 0,
      "durationMonths": 1,
      "recurrence": "NONE",
      "paymentTerms": {
        "mode": "LUMP_SUM",
        "installmentMonths": 1,
        "upfrontRate": 0
      },
      "source": "USER_INPUT",
      "confirmedByUser": true
    },
    {
      "effectRole": "BUTTERFLY",
      "effectType": "EXPENSE_RATE_CHANGE",
      "enabled": true,
      "inputMode": "DIRECT",
      "value": 0.1,
      "valueUnit": "RATE",
      "direction": "INCREASE",
      "valueOperation": "DELTA",
      "rateBasis": "BASELINE_OPERATING_EXPENSE",
      "scope": {
        "type": "STORE",
        "referenceKey": null
      },
      "changeCause": "COST_CHANGE",
      "costLink": null,
      "periodAnchor": "FIRST_EXECUTION",
      "startOffsetMonths": 0,
      "durationMonths": 3,
      "recurrence": "NONE",
      "paymentTerms": null,
      "source": "USER_INPUT",
      "confirmedByUser": true
    }
  ],
  "scheduleMode": "USER_SELECTED",
  "executionMonths": [
    "2026-10"
  ],
  "allowedMonths": []
}
```

### 2. Response — 200 OK

```json
{"status":"AVAILABLE","summary":"선택한 실행 월부터 3개월간 매달 입력한 인건비가 추가되는 계획입니다. 실제 잔액과 자금 부족 여부는 시뮬레이션 결과에서 확인합니다.","limitations":["직접 입력 효과 설명이며 금융 예측 결과가 아닙니다."]}
```

| 필드 | 타입 | 설명 |
| --- | --- | --- |
| status | enum | AVAILABLE 또는 UNAVAILABLE |
| summary | string 또는 null | 요약. 장애 또는 입력과 불일치한 출력이면 null |
| limitations | array<string> | 직접 입력·예측 미실행이라는 한계 |

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | 효과·실행 월 형식 또는 범위 위반 |
| 401 | UNAUTHORIZED | 인증 실패 |
| 404 | RESOURCE_NOT_FOUND | 매장 없음·접근 불가 |
| 429 | TOO_MANY_REQUESTS | 공통 AI 요청 제한 초과 |

### 4. 처리 규칙

- 서버가 검증한 직접 입력 최소 필드만 전달한다. AI는 카드 생성·수정, 금융 숫자 계산, Tool 탐색을 실행하지 않는다.
- AI 타임아웃·장애·입력값과 불일치한 출력은 200, status=UNAVAILABLE, summary=null로 반환한다. FE는 입력 내용과 저장/Simulation 경로를 유지한다.
- 결과를 금융 입력으로 사용하지 않으며 미저장 카드·대화·Job·ScenarioVersion을 생성하지 않는다.

### 5. 검증 항목

- [ ] 아직 저장하지 않은 카드의 복수 효과를 설명할 수 있다.
- [ ] 입력에 없는 금융 숫자를 추가하거나 카드·시나리오를 변경하지 않는다.
- [ ] AI 장애 시 요약만 비가용이고 카드 저장과 Simulation은 계속 가능하다.

### 6. 구현 메모 — 2026-09-16 (S15P21A308-292 / AI-002)

HTTP 계약은 바뀌지 않았다. 구현된 경로는 Gateway `CardImpactGatewayController` →
Simulation [`SIM-I03`](../internal/simulation.md#sim-i03-저장-전-카드-영향-요약) →
AI Service [`AI-I02`](../internal/ai.md#ai-i02-문장-생성) `purpose=CARD_IMPACT_SUMMARY`다.
Spec은 `docs/specs/2026-09-15-ai002-card-impact-summary.md`.

**검증 기준 수치는 사용자 입력값 그 자체다.** 요약 문장의 금액·비율을 `effects[].value`에서
만든 목록과 대조해 하나라도 어긋나면 문장 전체를 버린다. 그래서 "AI가 새 금액·날짜·예측값을
생성하지 않는다"(`FR-SCN-022`)가 문구가 아니라 코드로 강제된다.

> [!NOTE]
> **기간 주장은 용도 전용 가드가 대조한다** (2026-09-16, S15P21A308-292).
>
> 공용 추출기(`FigureExtractor`)는 일(日)까지 있는 날짜만 잡고 개월 패턴이 없다. 그래서
> `2026-12` 같은 연-월과 `3개월` 같은 적용 개월이 대조 밖에 있었다. **실행 월이 바로 그
> 표기라 공백이 정확히 겹쳤고**, 프롬프트는 모델에게 바로 그 둘을 말하라고 지시한다.
>
> 공용 추출기를 고치면 챗봇(`AI-11`)·결과 설명(`AI-06`)의 "지난 3개월" 같은 정상 문장이
> 무더기로 폐기된다. 그래서 공용 계층은 그대로 두고 `CardPeriodGuard`가 이 용도에서만
> 대조한다.
>
> | 표기 | 판정 |
> |---|---|
> | `2026-10` · `2026년 10월` · `10월` | 프롬프트가 보여준 실행 월 목록과 대조 |
> | `3개월` · `3달` · `1000개월` | 입력한 적용 개월과 대조 (콤마 유무 무관) |
> | `1,0000개월` 처럼 자리 구분이 잘못된 표기 | 읽지 못한 주장이므로 불일치로 본다 |
> | `2026-12-01` · `9월 10일` | 공용 검증기가 판정 (확정 시점을 주지 않으므로 폐기) |
>
> **허용 집합은 "모델에게 준 것" 뿐이다.** 지표의 기간(`from`·`to`)은 프롬프트에 렌더링되지
> 않으므로 허용하지 않는다. 그래서 종료 월을 계산해 쓰거나 기간을 더한 합계를 말하면
> 폐기된다 — AI가 기간을 계산하는 것을 합법화하지 않는다.
>
> 남은 한계: 카드 제목을 **변형해** 인용한 월(제목 "12월 프로모션" → "12월의 프로모션")은
> 막지 못한다. 그리고 `startOffsetMonths`는 모델에게 전달되지 않아, 오프셋이 있는 카드에서
> 모델이 효과의 시작 월을 정확히 말할 수단이 없다. 둘 다 별도 작업으로 남긴다(이슈 미생성).

> [!NOTE]
> **비율은 입력 정밀도를 보존하고, `%`와 `%p`를 구분한다** (2026-09-16, S15P21A308-292).
>
> 공용 지표 팩터리는 비율을 `double`로 받아 소수점 첫째 자리로 반올림한다. 그대로 쓰면
> `RATE 0.0004`(=`0.04%`)가 `0.0%`가 되고, **바뀐 값이 프롬프트와 대조 기준 양쪽**에 들어가
> 사용자가 입력하지 않은 숫자가 통과한다. 이 계약은 그런 소수 입력을 거절하지 않으므로,
> 지표에 `BigDecimal`을 그대로 실어 보내고 프롬프트도 정확 표기를 쓴다. 공유 팩터리는
> 다른 소비자가 써서 그대로 둔다.
>
> `RATE`(비율)와 `RATE_POINT`(퍼센트포인트)는 뜻이 다르지만 둘 다 `PERCENT` 지표가 되고,
> 공용 추출기의 퍼센트 패턴(`([+-]?\d+(?:\.\d+)?)\s*%p?`)이 `%`와 `%p`를 **같은 단위로
> 잡는다.** 그래서 원가율 `2%p` 인상을 "2% 인상"으로 쓴 문장은 숫자가 맞아 교차검증을
> 통과했다. 효과 문맥에 `valueUnit`을 실어 프롬프트가 `%p`를 쓰게 하고,
> `CardRateUnitGuard`가 문장의 표기를 입력 단위와 대조한다. 공유 `MetricUnit`은 바꾸지
> 않는다 — financial·simulation 양쪽에 복제된 parity 대상이고 챗봇·결과 설명이 같이 읽는다.
>
> **같은 수치가 두 단위에 모두 있으면 폐기한다.** 운영비 `2%`와 원가율 `2%p`를 함께 입력하면
> 문장의 `2%`가 어느 효과의 것인지 숫자만으로는 알 수 없다 — 가드는 한국어 명사를 읽지
> 않는다. 판정할 수 없으면 불일치로 본다. 대가는 **두 비율 효과의 크기가 같을 때 그 값을
> 언급한 정상 문장도 폐기**되는 것이다. 값을 효과에 잇는 구조화 주장은 응답 계약을 바꿔야
> 해서 별도 작업으로 남긴다(이슈 미생성).
>
> AI Service는 확정 수치를 **JSON 파서 단계에서 `Decimal`로** 읽는다. `float`로 디코딩하면
> `12.3456789012345678` 같은 값이 수신에서 잘리고, 모델이 프롬프트의 값을 정확히 인용해도
> 이쪽 교차검증에서 어긋나 요약이 폐기된다 — 숫자를 만들지 않았는데 요약이 사라진다.

> [!NOTE]
> **프롬프트로 나가는 문자열 필드** (2026-09-16, S15P21A308-292).
>
> `effectType`은 계약이 "…등"으로 열어 둔 집합이라 허용목록으로 닫지 않는다. 대신 형식
> (`^[A-Z][A-Z0-9_]{0,49}$`)으로만 검증한다 — 한글·공백·문장부호가 막혀 이 필드를 통한
> 지시문 주입이 불가능해지고 계약은 좁아지지 않는다. 프롬프트는 **알려진 유형의 한국어
> 라벨만** 싣고, 모르는 유형은 유형 절을 통째로 생략한다.
>
> `rateBasis`는 계약이 열거한 세 값(`BASELINE_REVENUE` · `BASELINE_OPERATING_EXPENSE` ·
> `BASELINE_COST_ITEM`)만 받는다. 프롬프트도 조회에 실패하면 분모 절을 생략한다 — 예전에는
> 원문이 그대로 실렸다.

> [!WARNING]
> **`429`는 계약에만 있고 구현이 없다.** 위 오류 계약의 "공통 AI 요청 제한 초과"를 거는
> 코드가 Gateway·Simulation 어디에도 없다. Gateway 가 `@ApiResponse(429)`로 공개 계약에
> 싣고 있고 상류 `429`를 옮기기는 하지만, 그 상류에도 제한이 없다. 현재 backend 에서
> `RATE_LIMITED`를 실제로 발생시키는 곳은 로그인 시도 제한뿐이다.
>
> CARD-10 이 "요청 제한과 타임아웃은 CARD-09와 동일한 공통 AI 설정을 사용한다"고 적어
> 두었으므로 **CARD-09가 그 공통 설정의 첫 구현처**다. 292는 타임아웃(20초)만 구현했다.
>
> 같은 줄기로 `effects[]`에 **개수 상한이 없다.** 인증된 사용자가 효과를 많이 담아 반복
> 호출하면 요청마다 LLM 호출이 나가고 프롬프트가 그만큼 커진다. 20초 타임아웃은 응답을
> 끊을 뿐 토큰 소비를 막지 않는다. 저장소 어디에도 효과 개수 상한의 선례가 없어
> 이 구현이 임의로 숫자를 정하지 않았다.
>
> **범위 결정이 필요하다** — 공통 제한을 구현할지, 계약에서 `429`를 내릴지, 아니면
> 미구현 조항으로 남길지. 담당자 합의 전까지 이 구현은 계약을 바꾸지 않는다.

상태값은 담당자 합의로 올린다. 이 구현이 `REVIEW`를 임의로 바꾸지 않는다.


---

## [CARD-10] 카드 나비효과 정성 추천

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 박상은 |
| 담당 서비스 | Scenario → AI |
| 요구사항 | FR-SCN-029, FR-AI-004, FR-AI-010, FR-AI-013, BR-035, BR-042, NFR-034 |
| 인증 | Bearer Access Token |

선택한 카드와 권한이 확인된 매장 맥락으로 예상되는 변화의 이유를 제안한다. CARD-09는 입력 완료 후 요약이고, 이 API는 입력 전 후보 안내다. 자연어 카드 생성/확인 질문 API를 재사용하지 않는다.

### 1. Request

`POST /api/v1/businesses/{businessId}/stores/{storeId}/card-effect-recommendations`

| 필드 | 타입 | 필수·설명 |
| --- | --- | --- |
| presetId | string 또는 null | presetId 또는 customTitle 중 하나 필수 |
| customTitle | string 또는 null | 사용자 정의 카드명. 1~100자, 명령 실행 입력이 아니라 데이터로 처리 |
| directEffects | array<CardEffect> | O, 미입력 시 []. 확인된 직접 효과만 포함 |
| twinVersion | integer | O, 매장 소유 Snapshot |
| useExternalContext | boolean | O. 기본 false. true는 외부 데이터 이용 동의/허용 출처가 있어야 함 |

```json
{"presetId":"preset_marketing","customTitle":null,"directEffects":[],"twinVersion":14,"useExternalContext":false}
```

### 2. Response — 200 OK

| 필드 | 타입 | 설명 |
| --- | --- | --- |
| status | AVAILABLE / UNAVAILABLE | 관련 후보 없음/AI 실패는 UNAVAILABLE + 빈 배열 |
| context | object 또는 **null** | twinVersion, dataAsOf. **확인된 근거가 있을 때만 채운다.** 매장 Twin 을 조회하지 못했으면 `null` 이다 — 요청에서 온 `twinVersion` 이나 현재 시각을 채우지 않는다. 그 값은 우리가 확인한 것이 아니라 사용자가 보낸 것이다. 이 구분이 `UNAVAILABLE` 두 경우를 가른다: `context` 가 있으면 **매장 기준은 확인됐고 AI 만 실패**, `null` 이면 **기준 자체를 확인하지 못함** |
| suggestions | array | 서로 다른 근거가 있으면 2~3개, 강제 개수 채우기 없음 |
| suggestions[].suggestionId | string | 응답 내부 식별자. 카드 ID가 아니며 저장 승인 토큰 아님 |
| suggestions[].title/reason | string | 변화 항목과 발생 가능 이유 |
| suggestions[].effectType/direction/rateBasis | enum | 선택 시 입력할 효과 종류·방향·분모 후보 |
| suggestions[].sourceRefs | array | type/referenceId/label/asOf, 외부 자료는 provider/region/period/url 포함 |
| suggestions[].limitations | array<string> | 가설·데이터 부재·정량 추정 불가 등 |
| classification | object 또는 null | **2026-09-10 제안, 미승인.** `customTitle` 요청에만 채운다. `suggestedCategory`(STAFF/FACILITY/MARKETING/FINANCE/OPERATION/EXTERNAL), `suggestedEffectType`(ONE_TIME_EXPENSE/RECURRING_EXPENSE/ONE_TIME_INCOME 등), `limitations`. 비구속 제안이며 사용자가 카드 목록에서 확정한다. AI 실패 시 null |
| limitations | array<string> | 전체 추천 한계 |

```json
{
  "status":"AVAILABLE",
  "context":{"twinVersion":14,"dataAsOf":"2026-09-08T10:00:00+09:00"},
  "suggestions":[
    {
      "suggestionId":"suggestion_01",
      "title":"신규 고객 유입으로 매출이 늘 수 있어요",
      "reason":"광고 노출로 주문이 늘어나는 경우를 비교해 볼 수 있어요.",
      "effectType":"REVENUE_RATE_CHANGE",
      "direction":"INCREASE",
      "rateBasis":"BASELINE_REVENUE",
      "sourceRefs":[{"type":"PRESET","referenceId":"preset_marketing","label":"광고 집행의 일반적 가설","asOf":null}],
      "limitations":["증가율과 기간은 예측한 값이 아니며 사용자가 직접 입력해야 합니다."]
    }
  ],
  "limitations":["매출 증가나 광고 성과를 보장하지 않습니다."]
}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | 카드/직접 입력 형식 오류 |
| 401 | UNAUTHORIZED | 인증 실패 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·Twin 접근 불가 |
| 409 | VERSION_CONFLICT | 지정 Twin을 현재 조건으로 사용할 수 없음 |
| 422 | EXTERNAL_CONTEXT_CONSENT_REQUIRED | 외부 자료 이용 동의 없음 |
| 429 | TOO_MANY_REQUESTS | 공통 AI 요청 제한 초과 |

### 4. 구현·장애·보안

- 금액·비율·기간·발생 확률을 응답 필드로 생성하지 않는다. 추천 클릭만으로 confirmedByUser=true를 만들지 않는다.
- `classification` 은 사용자 정의 카드의 카테고리와 일회/반복 여부를 **제안**할 뿐이다. 클라이언트는 이를 초안으로 보여주고 사용자가 바꿀 수 있게 하며, `UNAVAILABLE`/null 이면 로컬 규칙으로 초안을 만들고 직접 선택하게 한다 (FR-AI-013). 자연어 카드 생성이 아니다 — 카드 효과 값은 여전히 사용자 입력이다.
- 선택하면 클라이언트가 빈 값의 효과 폼을 열고 사용자가 비율·기간·분모를 확인해 CARD-02/03으로 저장한다. 추천 response는 저장 가능한 영속 카드를 만들지 않는다.
- 비공개 계좌번호·인증정보는 전달하지 않는다. Tool에서 사업장/매장 권한을 다시 확인한다.
- AI 타임아웃/정합성 검증 실패는 status=UNAVAILABLE, suggestions=[]와 한계로 반환한다. 직접 입력 흐름은 유지한다.
- 결과가 도착하기 전에 카드 입력이 바뀌면 클라이언트는 요청 컨텍스트가 다른 응답을 폐기한다.
- Job/대화/ScenarioVersion을 생성하지 않는 동기 보조 요청이다. 요청 제한과 타임아웃은 CARD-09와 동일한 공통 AI 설정을 사용한다.

#### 구현 메모 (2026-09-16, S15P21A308-445 / `SIM-I05`)

계약이 정하지 않고 구현이 결정한 것들이다. 계약을 좁히지 않으며, 현재 무엇이 동작하는지를 밝힌다.

- **추천할 수 있는 `effectType` 은 7종이다** — `ONE_TIME_EXPENSE` · `RECURRING_EXPENSE` · `ONE_TIME_INCOME` · `RECURRING_INCOME` · `REVENUE_RATE_CHANGE` · `EXPENSE_RATE_CHANGE` · `SETTLEMENT_DELAY`. 효과 공통 계약은 *"…등 프리셋 Schema의 유형"* 으로 열려 있고 이 목록은 **이 구현이 지금 열 수 있는 폼**의 범위다. 프론트 `EffectType` 과 갈라지면 `CardRecommendationContractTest` 가 잡는다.

- **지원 범위 밖 유형이 하나라도 오면 응답 전체가 `UNAVAILABLE` 이다.** 생략하지 않는다 — 이 출력은 사용자가 고르면 효과 입력 폼으로 이어져, 유형이 없으면 열 폼이 없다. `CARD-09` 는 `effectType` 이 프롬프트 **입력**이라 생략해도 설명이 성립하지만 여기는 반대다.

- **`suggestionId` 는 서버가 순서대로 채운다** (`suggestion_01`, `suggestion_02` …). 모델이 만들면 없는 자료를 가리키는 값이 나온다.

- **`sourceRefs` 는 서버가 조립한다.** AI 는 허용된 출처 **키를 고르기만** 하고 `referenceId` · `label` · `asOf` 는 서버가 채운다 (`BR-042`). 허용 키는 요청마다 다르다 — 프리셋 요청이면 `PRESET`, 전달한 관찰 사실마다 `STORE_TWIN:<사실>` 하나씩, 그리고 항상 `GENERAL_HYPOTHESIS`. **사실마다 키를 나누는 이유**는 하나로 묶으면 *"카드 정산 흐름이 있음"* 이 *"광고로 신규 고객이 늘 것"* 의 근거처럼 붙어도 검증이 구분하지 못하기 때문이다. 목록에 없는 키를 고르면 응답 전체가 폐기된다.

- **정량 표현은 응답 모양과 문장 검사 둘로 막는다.** 응답 스키마에 수치 필드를 두지 않고, `title` · `reason` · **추천별 `limitations`** · **전체 `limitations`** 전부를 검사해 아라비아 숫자나 한국어 수량 표현(`두 배`, `세 달`, `절반`)이 있으면 폐기한다 (`FR-AI-010`). *정도* 부사(`크게`, `조금`)는 정성 표현이라 통과한다. 이 검사는 마지막 그물이지 유일한 그물이 아니다 — 프롬프트도 수치를 말하지 말라고 지시한다.

- **`422` 는 `useExternalContext` 전용이다.** AI 계층이 빈 추천이나 미지원 유형으로 실패해도 그것을 `422` 로 올리지 않고 `200 UNAVAILABLE` 로 바꾼다. 같은 코드로 내보내면 클라이언트가 *"동의가 필요하다"* 와 *"AI 가 실패했다"* 를 구분할 수 없다.

- **거절 응답에 입력값을 담지 않는다** (`NFR-034`). 형식 위반의 `FieldError` 는 어긋난 자리(`directEffects[1].rateBasis`)와 사유만 싣고 `value` 는 비운다. 오류 응답은 로그로도 남고, 남기면 로그가 곧 입력 기록이 된다.

- **`classification` 은 구현하지 않았다.** 위 응답 표에 **2026-09-10 제안, 미승인** 으로 적힌 그대로다. 현재 응답에 이 필드가 없다.

- **`429` 는 아직 없다.** 공통 AI 요청 제한이 `CARD-09` 와 함께 미구현 항목이다.

- **`409 VERSION_CONFLICT` 는 내지 않는다.** Twin 을 쓸 수 없으면 `UNAVAILABLE` + `context: null` 이고, 접근 자체가 불가하면 `404` 다.

### 5. 검증 항목

- [ ] 조회·추천 외 데이터 변경, 자연어 카드 생성, 임의 숫자/기간 확정이 없다.
- [ ] 미선택 추천과 AI 실패가 카드 저장·시뮬레이션을 차단하지 않는다.
- [ ] 지출 후보의 rateBasis가 BASELINE_REVENUE가 아니며 외부 출처/동의를 검증한다.
- [ ] AI 실패가 `5xx` 로 새지 않는다 — `200 UNAVAILABLE` 이다 (`FR-AI-013`).
- [ ] Twin 미확인 응답의 `context` 가 `null` 이다 — 요청에서 온 `twinVersion` 을 근거 시점으로 채우지 않는다.
- [ ] `title` · `reason` · 추천별 `limitations` · 전체 `limitations` 어디에도 수치·기간 표현이 없다 (`FR-AI-010`).
- [ ] `sourceRefs` 의 `referenceId` · `label` · `asOf` 를 서버가 채웠다. 전달하지 않은 관찰 사실의 키가 응답에 없다 (`BR-042`).
- [ ] 지원 범위 밖 `effectType` 이 섞이면 생략이 아니라 응답 전체가 `UNAVAILABLE` 이다.
- [ ] 거절 응답과 그 로그에 사용자 입력 원문이 없다 (`NFR-034`).
- [ ] 서버 지원 `effectType` 목록이 프론트 `EffectType` 과 같다.
