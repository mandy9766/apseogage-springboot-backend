# 시나리오 API

> 2026-09-19 · 311 후속: 기존 히스토리 관리 창에 SCN-06 복제/복제 편집과 SCN-05 삭제를 연결한다.
> SAVED/ACTIVE 원본의 Twin·입력·결과는 보존하고 새 DRAFT를 연다. 사용자·사업장·매장별
> DRAFT 한 개 제한은 SCN-02 생성과 같은 잠금으로 검사한다. 교체 확인 후 SCN-03에서 받은
> ETag를 SCN-05의 선택적 `If-Match`로 전달하여 확인 중 바뀐 초안 삭제를 거절한다.
> 아래 2026-09-10의 If-Match 미추가 메모는 당시 상태이며 이 후속으로 대체한다.
> [이번 범위](../../specs/2026-09-19-saved-plan-management-fe311.md). REVIEW 유지, 배포 인수는 별도다.
> 2026-09-17 S15P21A308-306 / FE-013 후속: SCN-01(DRAFT)/02/03/05 공개 Gateway adapter와
> 저장형 편집기를 구현했다. DRAFT 제한은 사용자·사업장·매장별 1개이며 생성 멱등 영수증은 V26이다.
> 생성 readiness는 Financial 동결 baseline과 Simulation의 동일 근거 SUCCEEDED 결과를 함께 검증한다.
> 공개 계약의 REVIEW 표시는 유지한다. 이번 Develop 통합 후 실제 DB/HTTP 재검증은 Docker 시작 오류로 미완료다.
> [구현 범위·정책](../../specs/2026-09-17-scenario-public-execution-fe013.md),
> [이번 검증](../../verification/2026-09-17-fe306-develop-integration.md). 아래 날짜별 기록은 당시 상태다.

> 2026-09-17 · S15P21A308-311 / FE-017: 아래 285 기준 미구현 메모 이후, 공개 SCN-01의 명시적 SAVED/ACTIVE/ARCHIVED 상태 조회와 실제 저장 이력 연결을 구현했다. 시즌 필터는 아직 400이며 DRAFT 경로는 별도 306 작업이다. [311 Spec](../../specs/2026-09-17-saved-history-public-fe017.md)과 검증 기록을 따르며 전체 SCN 계약을 READY로 전환하지 않는다.

> 2026-09-11 · S15P21A308-285 / BE-038: Simulation 내부 저장 계층에 빈 DRAFT 생성,
> scope별 조회/페이지, DRAFT 이름 변경, SAVED/ACTIVE 복제와 삭제 표시를 구현했다.
> 버전·카드·효과·정책·제약·과거 결과 참조를 보존한다. [285 Spec](../../specs/2026-09-11-scenario-storage-be038.md)을 따른다.
> **공개 계약은 REVIEW 유지**다. AUTH-I01은 Develop에 READY 구현이 있지만 공개 SCN Gateway 경로는 없다.
> SCN-02 생성 멱등성/초안 제한/검증된 Twin 선택, SCN-03 전체 입력 복원·ETag,
> SCN-06 응답 불명 복구의 합의와 공개 adapter가 남아 있다. 내부 저장 타입은 HTTP DTO가 아니며
> 저장·활성 상태 전환(286 / BE-043), 실제 프론트 연결·공유 DB 적용 완료를 뜻하지 않는다.

> 최종 UI의 세션 배치 메모/undo·redo는 서버 시나리오·최종 결과 저장과 다르다. [저장 경계](../prototype-v6.md#7-최종-오프라인-ui-추가-계약)를 적용한다. 메모 삭제는 RES-03 호출이 아니며 성공한 최종 결과만 RES-01/02로 저장·활성화한다.

2026-09-08 v6 반영: [카드·배치·결과 연결 규칙](../prototype-v6.md)의 OperatingPolicy·GoalEvaluation과 [CardEffect](../card-effect.md)를 따른다. API 상태는 REVIEW이며 코드/저장소 반영 완료를 뜻하지 않는다.

> ID 접두사: `SCN` · 등록 6건 · 기준 버전: v1.5

초안·히스토리·상세·복제 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

### FE-016 연결 확인 — 2026-09-10 / S15P21A308-307

FR-RES-007·010 / FR-SCN-016에 대한 FE 관리 창과 내부 adapter 경계를 구현했다. 시작 시 확인한 Develop `4851dd5`에는 공개 Gateway SCN CRUD 및 Simulation SCN Controller가 없어 실제 HTTP로 연결하지 않았다. 아래 REVIEW 상태·경로·필드·서비스 경계는 변경하지 않는다.

- SCN-04는 본문에 `초안 이름`만 명시한다. SAVED/ACTIVE 이름 변경 허용 여부와 버전/저장 결과 영향이 확정되기 전 FE는 DRAFT와 실제 조회 ETag가 있는 경우만 허용한다.
- SCN-06 성공 후 원본/새 ID, 새 카드 ID, DRAFT, 평가 없음 및 조회된 값을 대조한다. 편집기 adapter는 SCN-03의 전체 효과·제약·가정을 복원해야 하며 히스토리 요약 카드만으로 이를 대체하지 않는다.
- SCN-05는 ACTIVE 삭제를 차단하며 현재 명시되지 않은 If-Match를 추가하지 않는다. 공통 클라이언트의 204 본문 없는 응답 처리도 실제 연결 때 확인해야 한다.
- SCN-06의 응답 유실에 대한 생성 멱등성/접수 복구 계약은 아직 없다. FE는 결과 불명 실패를 자동 재제출하지 않고 조회 후 사용자가 목록에서 확인하도록 한다.
- SCN-01은 페이지형 계약이다. 현재 FE 전체 목록 모델에 연결할 때 서버 페이지/전체 개수 범위를 처리해야 한다. 한 페이지를 전체 목록으로 간주하지 않는다.

구현과 검증 범위: [S15P21A308-307 / FE-016 Spec](../../specs/2026-09-10-saved-plan-management-fe016.md). 위 내용은 실연동·배포·계약 승인 완료를 뜻하지 않는다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `SCN-01` | 시나리오 목록·히스토리 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/scenarios` | `REVIEW` | 박재명 팀장 |
| `SCN-02` | 시나리오 초안 생성 | `POST` | `/businesses/{businessId}/stores/{storeId}/scenarios` | `REVIEW` | 박재명 팀장 |
| `SCN-03` | 시나리오 상세 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}` | `REVIEW` | 박재명 팀장 |
| `SCN-04` | 시나리오 이름 변경 | `PATCH` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}` | `REVIEW` | 박재명 팀장 |
| `SCN-05` | 시나리오 삭제 | `DELETE` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}` | `REVIEW` | 박재명 팀장 |
| `SCN-06` | 시나리오 복제 | `POST` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/copy` | `REVIEW` | 박재명 팀장 |

## 상세 명세

## [SCN-01] 시나리오 목록·히스토리 조회

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 박재명 팀장 |
| 담당 서비스 | Scenario |
| 요구사항 | FR-RES-005, FR-RES-007, FR-RES-008, FR-RES-010, FR-RES-020, FR-RES-021 · BR-017, BR-048 |
| 인증 | Bearer Access Token |

초안·저장·활성·보관 시나리오를 조회한다. 히스토리 화면에서는 저장 당시 결과와 이미 존재하는 최신 재평가 결과를 함께 반환하되 목록 조회만으로 SAVED 재평가 Job을 만들지 않는다.

### 1. Request

`GET /api/v1/businesses/{businessId}/stores/{storeId}/scenarios`

Query: `status`, `season`, `page`, `size`, `includeEvaluationSummary`, `includeCardTimeline`.

요청 본문 없음.



### 2. Response — 200 OK

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| content | 시나리오 목록 | array |
| content[].status | DRAFT, SAVED, ACTIVE, ARCHIVED | enum |
| content[].active | 현재 적용 계획 여부 | boolean |
| content[].snapshotId | RES-01이 별도 보존한 불변 Snapshot ID. 도입 전 저장 행은 null | String\|null |
| content[].savedAt | **저장 시각** (`FR-RES-020`) | datetime |
| content[].savedEvaluation | 저장 당시 결과 요약. 생산자는 **BE-039** | object\|null |
| content[].savedEvaluation.resultId | 저장 당시 결과 ID | String |
| content[].savedEvaluation.twinVersion | 저장 당시 Twin 버전 | number |
| content[].savedEvaluation.minimumMonthEndBalance | **12개월 중 가장 적은 월말 잔액(원).** `SIM-02 monthlyRisk.minimumMonthEndBalance`와 같은 값·같은 해상도다 (2026-09-14 OQ-047 — 옛 이름 `minimumBalance`는 일별 축 `dailyRisk.minimumBalance`와 겹쳐 `OQ-035`가 폐기했다) | number |
| content[].savedEvaluation.firstCashGapMonth | 돈이 처음 마르는 달(`YYYY-MM`). 없으면 `null` | String\|null |
| content[].latestReevaluation | 이미 완료된 최신 재평가 요약. 생산자는 **BE-039** | object\|null |
| content[].latestReevaluation.resultId | 재평가 결과 ID | String |
| content[].latestReevaluation.twinVersion | 재평가 기준 Twin 버전 | number |
| content[].latestReevaluation.minimumMonthEndBalance | 위와 같은 정의 | number |
| content[].latestReevaluation.firstCashGapMonth | 위와 같은 정의 | String\|null |
| content[].latestReevaluation.minimumMonthEndBalanceDelta | **변화량 ①** — 최신 − 저장 당시(원). 음수면 줄었다 | number |
| content[].latestReevaluation.cashGapChange | **변화량 ②** — `NONE`(양쪽 다 없음) \| `APPEARED`(없다가 생김) \| `RESOLVED`(있다가 사라짐) \| `MOVED`(달이 바뀜) | String(ENUM) |
| content[].stale | 최신 Twin보다 오래된 결과인지. `latest_twin_version_id`와 평가 Twin 버전 비교로 판정한다 | boolean |
| content[].lastReevaluatedAt | 마지막 재평가 시각 | datetime\|null |
| content[].cardTimeline | 카드명·실행 월·완료 여부. 실행 완료 사실 생산자가 없으면 completed=null이며 과거 월만으로 완료를 추정하지 않음 | array |
| page | 페이지 정보 | object |

```json
{
  "content": [
    {
      "scenarioId": "scn_01",
      "name": "겨울 확장 계획",
      "status": "SAVED",
      "active": false,
      "savedAt": "2026-03-15T14:20:00+09:00",
      "savedEvaluation": {
        "resultId": "res_old",
        "twinVersion": 12,
        "minimumMonthEndBalance": 4700000,
        "firstCashGapMonth": null
      },
      "latestReevaluation": {
        "resultId": "res_new",
        "twinVersion": 14,
        "minimumMonthEndBalance": 4200000,
        "firstCashGapMonth": "2027-01",
        "minimumMonthEndBalanceDelta": -500000,
        "cashGapChange": "APPEARED"
      },
      "stale": false,
      "lastReevaluatedAt": "2026-09-02T10:00:00+09:00",
      "cardTimeline": [
        {
          "cardId": "card_01",
          "title": "광고",
          "executionMonths": [
            "2026-10",
            "2026-12"
          ],
          "completed": false
        }
      ]
    }
  ],
  "page": {
    "number": 0,
    "size": 20,
    "totalElements": 1,
    "totalPages": 1
  }
}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·대상 리소스가 없거나 접근할 수 없음 |
| 409 | VERSION_CONFLICT | If-Match 또는 기준 버전 충돌 |

### 4. 프런트 처리

- ACTIVE 계획을 상단에 분리하고 SAVED는 저장·재평가 결과의 기준 시각을 구분한다.
- stale=true이면 `최신 데이터로 다시 계산`을 제공하며 RES-04를 명시적으로 호출한다.

### 5. 백엔드·데이터 구현 메모

- 목록 GET은 어떤 Simulation Job도 생성하지 않는다.
- SAVED_SNAPSHOT과 LATEST_REEVALUATION을 별도 평가 레코드로 조회한다.

### 6. 검증 항목

- [ ] 목록 조회만 반복해도 Job 수가 증가하지 않는다.
- [ ] 다른 매장의 시나리오가 섞이지 않는다.


---

## [SCN-02] 시나리오 초안 생성

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 박재명 팀장 |
| 담당 서비스 | Scenario |
| 요구사항 | FR-SCN-015, FR-SCN-016 · FR-RES-005 |
| 인증 | Bearer Access Token |

선택 매장과 기준 Twin으로 비어 있는 DRAFT를 생성한다. 이후 카드는 자연어가 아니라 CARD-01 선택과 CARD-02 직접 입력으로 추가한다.

### 1. Request

`POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios`



| 필드 | 설명 | 타입 | 필수 |
| --- | --- | --- | --- |
| name | 시나리오 이름, 1~40자 | string | O |
| horizonMonths | 예측 기간, MVP 12개월 | integer | X(기본 12) |
| baseTwinVersion | 기준 Twin 버전 | integer | X(기본 최신) |

```json
{
  "name": "겨울 확장 계획",
  "horizonMonths": 12,
  "baseTwinVersion": 14
}
```

### 2. Response — 201 Created

#### Header

| Header | 설명 |
| --- | --- |
| `Location` | `/api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}` · `SCN-03` 상세 조회 |
| `X-Request-Id` | 요청 추적 ID |

#### Body

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| scenarioId | 생성된 시나리오 ID | string |
| name | 시나리오 이름 | string |
| status | DRAFT | enum |
| scenarioVersion | 초기 버전 1 | integer |
| baseTwinVersion | 기준 Twin 버전 | integer |
| horizonMonths | 예측 기간 | integer |
| cards | 빈 배열 | array |
| createdAt | 생성 시각 | datetime |

```json
{
  "scenarioId": "scn_01",
  "name": "겨울 확장 계획",
  "status": "DRAFT",
  "scenarioVersion": 1,
  "baseTwinVersion": 14,
  "horizonMonths": 12,
  "cards": [],
  "createdAt": "2026-09-02T10:00:00+09:00"
}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·대상 리소스가 없거나 접근할 수 없음 |
| 409 | VERSION_CONFLICT | If-Match 또는 기준 버전 충돌 |
| 409 | SCENARIO_DRAFT_LIMIT_EXCEEDED | 초안 개수 제한 초과 |
| 409 | TWIN_NOT_READY | 기준 Twin 미생성 |

### 4. 프런트 처리

- 생성 후 카드 라이브러리로 이동하고 CARD-01을 조회한다.
- 자연어 카드 입력 또는 AI-01 링크를 노출하지 않는다.

### 5. 백엔드·데이터 구현 메모

- Idempotency-Key 재요청은 같은 DRAFT를 반환한다.
- 현재 매장의 baseTwinVersion을 검증하고 다른 매장 Twin을 참조하지 않는다.

### 6. 검증 항목

- [ ] 생성 직후 cards가 빈 배열이다.
- [ ] 동일 멱등 키로 DRAFT가 하나만 생성된다.


---

## [SCN-03] 시나리오 상세 조회

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 박재명 팀장 |
| 담당 서비스 | Scenario |
| 요구사항 | FR-SCN-005, FR-SCN-016, FR-SCN-017, FR-SCN-020, FR-SCN-030 · FR-RES-010, FR-RES-020 |
| 인증 | Bearer Access Token |

시나리오 현재 버전, 카드 복수 효과, 실행 월, 운영 유형과 평가 상태를 한 번에 조회한다.

### 1. Request

`GET /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}`



요청 본문 없음.



### 2. Response — 200 OK

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| scenarioId | 시나리오 ID | string |
| name/status | 이름과 상태 | string/enum |
| scenarioVersion | 현재 버전 | integer |
| twinVersion | 입력 기준 Twin 버전 | integer |
| operatingPolicy | v6 OperatingPolicy Snapshot | object |
| cards[].runDurationMonths | 실행 회차 길이 | integer |
| cards[].effects[].rateBasis/periodAnchor/enabled | 분모·기간 기준·켜짐 상태를 공통 효과 계약으로 완전 복원 | object |
| cards | 카드 목록 | array |
| cards[].effects | 복수 효과 | array |
| cards[].scheduleMode | 실행 방식 | enum |
| cards[].executionMonths | 확정 실행 월 | array<string> |
| cards[].allowedMonths | 자동 배치 허용 월 | array<string> |
| evaluation | 저장·최신 평가 요약과 stale. **하위 필드는 `SCN-01`의 `savedEvaluation`·`latestReevaluation`과 같은 이름을 쓴다** (2026-09-14 OQ-047 — 두 API가 서로 다른 구조였다) | object |
| evaluation.saved | `SCN-01` `savedEvaluation`과 동일 구조 | object\|null |
| evaluation.latest | `SCN-01` `latestReevaluation`과 동일 구조 | object\|null |
| evaluation.stale | 최신 Twin보다 오래된 결과인지 | boolean |
| evaluation.lastReevaluatedAt | 마지막 재평가 시각 | datetime\|null |

```json
{
  "scenarioId": "scn_01",
  "name": "겨울 확장 계획",
  "status": "SAVED",
  "scenarioVersion": 5,
  "twinVersion": 14,
  "operatingPolicy": {
    "profileType": "KEEP_RESERVE",
    "reserveRatio": 0.3,
    "basis": "BASELINE_REVENUE",
    "targetMetric": "MONTH_END_CASH_BALANCE",
    "policyVersion": "V6_20260908"
  },
  "cards": [
    {
      "cardId": "card_01",
      "title": "광고",
      "locked": false,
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
        "2026-12"
      ],
      "allowedMonths": [],
      "runDurationMonths": 1
    }
  ],
  "evaluation": {
    "savedResultId": "res_old",
    "latestResultId": "res_new",
    "stale": false
  }
}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·대상 리소스가 없거나 접근할 수 없음 |
| 409 | VERSION_CONFLICT | If-Match 또는 기준 버전 충돌 |

### 4. 프런트 처리

- 편집 진입 전 scenarioVersion과 ETag을 보관한다.
- 카드 클릭 시 나비효과 모달을 열어 저장된 비율·분모·기간·켜짐을 복원한다. 직접 금액·회차 길이는 선택/기간 단계에서도 같은 값을 사용한다.

### 5. 백엔드·데이터 구현 메모

- 카드·효과·실행 월·평가는 한 ScenarioVersion 기준으로 조합한다.
- SAVED 상세 GET 자체는 자동 재평가를 강제하지 않으며 화면이 stale일 때 RES-04를 호출한다.

### 6. 검증 항목

- [ ] 비연속 실행 월 순서와 값이 저장값과 일치한다.
- [ ] stale 판정이 currentTwinVersion과 평가 Twin 버전 비교와 일치한다.


---

> 상태: `REVIEW` · 담당자: 박재명 팀장 · Notion 상세 계약 이관본

## [SCN-04] 시나리오 이름 변경

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Scenario |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-SCN-016 |
| 관련 이벤트 | 없음 |

초안 이름을 변경합니다. 재접속·불러오기 후에도 내용이 유지됩니다.

---

### 1. Request

```
PATCH /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}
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
| `If-Match` | 낙관적 락. 조회 응답의 `ETag` 값 | String | O | `"7"` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| name | 새 시나리오명 (1~40자) | String | O | `안전 우선안` |

```json
{ "name": "안전 우선안" }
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
| scenarioId | 시나리오 ID | String | O | `scn_01JG2` |
| name | 변경된 이름 | String | O | `안전 우선안` |
| version | 증가된 버전 | number | O | 8 |
| updatedAt | 수정 시각 | String | O | `2026-09-05T11:40:00+09:00` |

```json
{
  "scenarioId": "scn_01JG2",
  "name": "안전 우선안",
  "version": 8,
  "updatedAt": "2026-09-05T11:40:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 수정 성공 |
| 400 | `VALIDATION_ERROR` · 이름 길이 위반 |
| 404 | `SCENARIO_NOT_FOUND` |
| 409 | `VERSION_CONFLICT` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "이름 길이 위반",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
PATCH /stores/{storeId}/scenarios/{scenarioId}
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `If-Match` 불일치는 `409 VERSION_CONFLICT`. 조용히 덮어쓰지 않는다 | [API 공통 규약](../common.md#3-공통-요청-헤더) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  수정 성공 → `200`
- [ ]  이름 길이 위반 → `400` `VALIDATION_ERROR`
- [ ]  시나리오를 찾을 수 없습니다. → `404` `SCENARIO_NOT_FOUND`
- [ ]  오류 조건 → `409` `VERSION_CONFLICT`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 박재명 팀장 · Notion 상세 계약 이관본

## [SCN-05] 시나리오 삭제

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Scenario |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-RES-007 |
| 관련 이벤트 | 없음 |

시나리오를 삭제합니다. 활성(ACTIVE) 시나리오는 삭제할 수 없습니다.

2026-09-19: 자기 사용자·사업장·매장 범위의 DRAFT/SAVED/ARCHIVED를 삭제 표시한다.
과거 버전·결과 행을 물리 삭제하지 않는다. 선택 헤더 `If-Match: "7"`를 보내면 잠금 안에서
초안 교체 요청으로 처리하며 **DRAFT 상태와 현재 버전 모두** 대조한다. 버전이 다르거나
다른 탭에서 이미 SAVED 등으로 전환했다면 `409 VERSION_CONFLICT`로 거절하고 계획·평가를 보존한다.
초안 교체 시에는 확인한 SCN-03 응답의 ETag를 보낸다. 일반 SAVED/ARCHIVED 삭제는
헤더 없이 호출하는 기존 계약을 유지한다.

---

### 1. Request

```
DELETE /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}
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
| 404 | `RESOURCE_NOT_FOUND` · 대상 없음 또는 다른 소유 범위 |
| 409 | `VERSION_CONFLICT` · If-Match를 보낸 초안 교체에서 버전 불일치 또는 더 이상 DRAFT가 아님 |
| 409 | `ACTIVE_SCENARIO_NOT_DELETABLE` · 활성 시나리오 삭제 시도 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "RESOURCE_NOT_FOUND",
  "message": "시나리오를 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
DELETE /stores/{storeId}/scenarios/{scenarioId}
→ 204
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  삭제 성공 → `204`
- [ ]  시나리오를 찾을 수 없습니다. → `404` `SCENARIO_NOT_FOUND`
- [ ]  활성 시나리오 삭제 시도 → `409` `ACTIVE_SCENARIO_NOT_DELETABLE`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

## [SCN-06] 시나리오 복제

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 박재명 팀장 |
| 담당 서비스 | Scenario |
| 요구사항 | FR-RES-007, FR-RES-010 · FR-SCN-017, FR-SCN-020, FR-SCN-030 |
| 인증 | Bearer Access Token |

저장 또는 활성 계획의 카드·효과·실행 월·운영 유형을 새 DRAFT로 복제한다. 결과와 평가 이력은 복제하지 않는다.

2026-09-19 구현 범위: `useLatestTwin`은 생략/false만 지원한다. true는 `400 VALIDATION_ERROR`로
거절하며 묵시적으로 원본 Twin을 쓰지 않는다. 다른 DRAFT가 있으면 `409 SCENARIO_DRAFT_LIMIT_EXCEEDED`.
기존 초안 교체는 프런트 확인→조건부 삭제→복제 순서다. 두 요청은 단일 트랜잭션이 아니므로
삭제 후 복제 실패 시 기존 초안이 복구됐다고 표시하지 않는다. 복제 POST 응답이 유실되면
자동 재전송하지 않으며 시뮬레이션 편집기의 현재 초안을 조회해 확인한다.

복제 확인은 SAVED/ACTIVE 목록에 DRAFT가 나타날 것으로 가정하지 않는다. 원본 목록 재조회와
새 SCN-03 전체 상세(효과·일정·정책·ETag·평가 없음)를 별도로 확인한 뒤 기존 편집기를 연다.

### 1. Request

`POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/copy`



| 필드 | 설명 | 타입 | 필수 |
| --- | --- | --- | --- |
| name | 복제본 이름 | string | X |
| useLatestTwin | 현재 구현은 원본 Twin 보존(false)만 지원. true는 400 거절 | boolean | X(기본 false) |

```json
{
  "name": "겨울 확장 계획 복사본",
  "useLatestTwin": false
}
```

### 2. Response — 201 Created

#### Header

| Header | 설명 |
| --- | --- |
| `Location` | `/api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{newScenarioId}` · `SCN-03` 복제본 상세 조회 |
| `X-Request-Id` | 요청 추적 ID |

`newScenarioId`는 응답 Body의 `scenarioId` 값이다.

#### Body

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| scenarioId | 새 DRAFT ID | string |
| status | DRAFT | enum |
| sourceScenarioId | 원본 ID | string |
| scenarioVersion | 초기 버전 | integer |
| cards | 복제된 카드·효과·scheduleMode·executionMonths | array |
| evaluation | 항상 null | null |

```json
{
  "scenarioId": "scn_copy",
  "status": "DRAFT",
  "sourceScenarioId": "scn_01",
  "scenarioVersion": 1,
  "cards": [
    {
      "cardId": "card_copy",
      "title": "광고",
      "scheduleMode": "USER_SELECTED",
      "executionMonths": [
        "2026-10",
        "2026-12"
      ],
      "effects": []
    }
  ],
  "evaluation": null
}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | 형식·필수값·허용 범위 위반 |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·대상 리소스가 없거나 접근할 수 없음 |
| 409 | VERSION_CONFLICT | If-Match 또는 기준 버전 충돌 |
| 422 | ARCHIVED_COPY_NOT_ALLOWED | 정책상 복제할 수 없는 보관 계획 |
| 409 | SCENARIO_DRAFT_LIMIT_EXCEEDED | 같은 사용자·사업장·매장에 기존 DRAFT가 있음 |

### 4. 프런트 처리

- 복제본을 편집 중 초안으로 열고 결과 재실행 전임을 표시한다.
- 원본과 복제본의 카드 ID가 다름을 전제로 상태를 관리한다.

### 5. 백엔드·데이터 구현 메모

- 평가·SimulationResult·Job·알림은 복제하지 않는다.
- 비연속 실행 월과 복수 효과는 값만 깊은 복사하고 새 public_id를 발급한다.

### 6. 검증 항목

- [ ] 원본 수정이 복제본 카드·효과를 변경하지 않는다.
- [ ] 복제 직후 evaluation이 없다.
