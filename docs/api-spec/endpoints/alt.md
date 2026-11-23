# 알림 API

> ID 접두사: `ALT` · 등록 7건 · 기준 버전: v1.5

인앱 알림과 알림 설정 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

> 2026-09-15 · S15P21A308-411 / S15P21A308-290 (BE-045), FR-ALERT-001~011:
> 사용자가 사용자/사업장별 동의·수신·읽음, 현재 판정 3종, nullable 근거/대상 상태를 승인했다.
> ALT-01~06은 **READY(계약 승인)**이며 실제 배포·연동 검증 완료와는 별개다. ALT-07은 Stretch REVIEW다.
> 경로·문맥·입력 검증·읽음 반복/cutoff·오류·2초 예산 및 승인된 DTO 보완은
> [NOTI-I01~03](../internal/notification.md)을 함께 따른다. [승인 Spec](../../specs/2026-09-15-notification-internal-contract.md).

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `ALT-01` | 알림 목록 조회 | `GET` | `/businesses/{businessId}/alerts` | `READY` | 박재명 팀장 |
| `ALT-02` | 알림 상세 조회 | `GET` | `/businesses/{businessId}/alerts/{alertId}` | `READY` | 박재명 팀장 |
| `ALT-03` | 알림 읽음 처리 | `PATCH` | `/businesses/{businessId}/alerts/{alertId}` | `READY` | 박재명 팀장 |
| `ALT-04` | 알림 전체 읽음 처리 | `POST` | `/businesses/{businessId}/alerts/read-all` | `READY` | 박재명 팀장 |
| `ALT-05` | 알림 설정 조회 | `GET` | `/businesses/{businessId}/notification-preferences` | `READY` | 박재명 팀장 |
| `ALT-06` | 알림 설정 변경 | `PUT` | `/businesses/{businessId}/notification-preferences` | `READY` | 박재명 팀장 |
| `ALT-07` | 디바이스 토큰 등록 (Stretch) | `POST` | `/devices` | `REVIEW` | 박재명 팀장 |

## 상세 명세

> 상태: `READY` · 담당자: 박재명 팀장 · Notion 상세 계약 이관본

## [ALT-01] 알림 목록 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Notification |
| 소유 스키마 | `notification` |
| 요구사항 | FR-ALERT-002 ~ 005, FR-ALERT-003, FR-ALERT-005 |
| 관련 이벤트 | `ANOMALY_DETECTED` · `SCENARIO_RISK_CHANGED` 소비 결과 조회 |

판정 · Cash Gap · 최소 유지 잔액 · 최저 잔액의 유의미한 변화와 큰 지출 · 매출 감소 · 원재료비 상승 · 정산 지연 · 예측 경로 이탈을 인앱 알림으로 제공합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/alerts
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Query Parameter

`/api/v1/businesses/biz_01JAV8/alerts?severity=WARNING,CRITICAL&read=false`

| key | 설명 | 타입 | 기본값 | 필수 | 예시 |
| --- | --- | --- | --- | --- | --- |
| severity | 심각도 필터 (콤마 다중). `INFO` \| `WARNING` \| `CRITICAL` | String(ENUM) | 전체 심각도 | X | `CRITICAL` |
| read | 읽음 상태 필터 | boolean | 읽음·미읽음 모두 | X | false |
| type | 알림 유형 필터 (콤마 다중). AlertType | String(ENUM) | 전체 유형 | X | `SALES_DROP` |
| page / size / sort | 공통 페이지 파라미터 | - | `createdAt,desc` | X | `0` / `20` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| content | 알림 목록 | Array | O | `[{}]` |
| alertId | 알림 ID | String | O | `alt_01JK1` |
| type | 알림 유형. `SALES_DROP` \| `MATERIAL_COST_RATIO_SPIKE` \| `SETTLEMENT_AMOUNT_MISMATCH` \| `SETTLEMENT_DELAY` \| `RECURRING_COST_CHANGED` \| `LARGE_EXPENSE` \| `FORECAST_DEVIATION` \| `SCENARIO_RISK_CHANGED` \| `SCENARIO_SAFETY_MARGIN_DROPPED` | String(ENUM) | O | `SALES_DROP` |
| severity | 심각도. `INFO` \| `WARNING` \| `CRITICAL` | String(ENUM) | O | `CRITICAL` |
| title | 알림 제목 | String | O | `월요일 매출이 평소보다 크게 낮습니다` |
| body | 알림 본문 | String | O | `4주 평균 대비 22.8% 감소했습니다.` |
| previousValue | 변화 전 표시 값 `{label,amount}`; 미제공은 생략 | Object | X | `{"label":"최저 월말 잔액","amount":3200000}` |
| currentValue | 변화 후 표시 값 `{label,amount}`; 미제공은 생략 | Object | X | `{"label":"최저 월말 잔액","amount":-900000}` |
| changeRate | 변화율 | number | X | -0.228 |
| causeEventIds | 실제 근거 공개 ID, 미제공은 [] | Array | O | `["cfe_01JR1"]` |
| relatedRef | 연결 대상. 없으면 null | Object 또는 null | O | `{}` |
| relatedRef.type | 연결 대상 유형. `SCENARIO` \| `SIMULATION_RESULT` \| `TRANSACTION` | String(ENUM) | O | `TRANSACTION` |
| relatedRef.id | 연결 대상 공개 ID. relatedRef가 있을 때 필수 | String | O | `cfe_01JR1` |
| relatedRef.available | 확인된 존재/접근 여부, 미확인 null | boolean 또는 null | O | null |
| dedupKey | 중복 억제 키 | String | O | `SALES_DROP:2026-09-01:twin19` |
| read | 읽음 상태 | boolean | O | false |
| createdAt | 생성 시각 | String | O | `2026-09-05T09:05:00+09:00` |
| page | 페이지 메타데이터. number/size/totalElements/totalPages | Object | O | `{}` |
| unreadCount | 최상위 미읽음 총 개수. content 항목의 필드가 아님 | number | O | 2 |

```json
{
  "content": [
    {
      "alertId": "alt_01JK1",
      "type": "SALES_DROP",
      "severity": "CRITICAL",
      "title": "월요일 매출이 평소보다 크게 낮습니다",
      "body": "최근 4주 같은 요일 평균 대비 22.8% 감소했습니다.",
      "previousValue": {
        "label": "4주 평균 매출",
        "amount": 1450000
      },
      "currentValue": {
        "label": "이번 매출",
        "amount": 1120000
      },
      "changeRate": -0.228,
      "causeEventIds": [
        "cfe_01JR1"
      ],
      "relatedRef": {
        "type": "TRANSACTION",
        "id": "cfe_01JR1",
        "available": true
      },
      "dedupKey": "SALES_DROP:2026-09-01:twin19",
      "read": false,
      "createdAt": "2026-09-05T09:05:00+09:00"
    },
    {
      "alertId": "alt_01JK2",
      "type": "SCENARIO_SAFETY_MARGIN_DROPPED",
      "severity": "WARNING",
      "title": "활성 계획의 안전마진이 줄었습니다",
      "body": "활성 계획을 다시 계산한 결과 안전마진이 줄었습니다.",
      "previousValue": {
        "label": "안전마진",
        "amount": 3910000
      },
      "currentValue": {
        "label": "안전마진",
        "amount": 870000
      },
      "causeEventIds": [],
      "relatedRef": {
        "type": "SIMULATION_RESULT",
        "id": "res_01JQ1",
        "available": true
      },
      "dedupKey": "SCENARIO_RISK:scn_01JQ1:19",
      "read": false,
      "createdAt": "2026-09-05T09:06:00+09:00"
    }
  ],
  "page": {
    "number": 0,
    "size": 20,
    "totalElements": 2,
    "totalPages": 1
  },
  "unreadCount": 2
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 404 | `BUSINESS_NOT_FOUND` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "BUSINESS_NOT_FOUND",
  "message": "사업장을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /alerts
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  사업장을 찾을 수 없습니다. → `404` `BUSINESS_NOT_FOUND`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `READY` · 담당자: 박재명 팀장 · Notion 상세 계약 이관본

## [ALT-02] 알림 상세 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Notification |
| 소유 스키마 | `notification` |
| 요구사항 | FR-ALERT-004, FR-ALERT-006, SCR-15 |
| 관련 이벤트 | `ANOMALY_DETECTED` · `SCENARIO_RISK_CHANGED` 소비 결과 조회 |

알림의 근거 데이터 · 탐지 기준 · 변화 전후 값 · 연결 결과를 조회합니다. 연결 대상이 삭제된 경우 알림 내용은 유지하고 대상 없음을 안내합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/alerts/{alertId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `alertId` | 알림 ID | String | O | `alt_01JK1M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

ALT-01의 단건 구조에 아래 필드가 추가됩니다. 재평가 원천에 없는 통계 탐지기는 detector:null로 반환합니다. 원천 미제공을 샘플 값으로 채우지 않습니다.

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| detector | 원천 통계 탐지기. 재평가는 null | Object 또는 null | O | null |
| detector.name | 탐지기 이름 | String | O | `SALES_DROP` |
| detector.version | 탐지기 버전 | String | O | `anomaly-1.0` |
| detector.baselineWindow | 비교 기준 구간 | String | X | `최근 4주 동일 요일` |
| detector.minimumSamples | 최소 표본 수 | number | X | 3 |
| detector.sampleCount | 실제 표본 수 | number | X | 4 |
| detector.exceptionRule | 적용된 제외/보류 규칙 설명 | String[] | X | [] |
| detector.threshold.warning | WARNING 임계값 | number | X | -0.15 |
| detector.threshold.critical | CRITICAL 임계값 | number | X | -0.25 |
| evidence | 근거 데이터 | Array | O | `[{}]` |
| evidence[].label | 항목명 | String | O | `최근 4주 월요일 평균` |
| evidence[].amount | 금액(원) | number | O | 1450000 |
| twinVersion | 원천 Twin 버전. 미제공 null | number 또는 null | O | 19 |
| changes | 판정·잔액·Cash Gap·이상 지표 변화 스냅샷. 아래 보완 절 참조 | Array | O | [] |
| appliedRule | 생성 당시 적용 버전·조건 스냅샷 | Object | O | {} |

```json
{
  "alertId": "alt_01JAV8Q3M7XKPZ9WY2RTBCDEFG",
  "type": "SCENARIO_RISK_CHANGED",
  "severity": "CRITICAL",
  "title": "활성 계획에 현금 부족이 예상돼요",
  "body": "재평가 결과 현금이 부족해지는 달이 생겼어요.",
  "previousValue": {
    "label": "최저 월말 잔액",
    "amount": 3200000
  },
  "currentValue": {
    "label": "최저 월말 잔액",
    "amount": -900000
  },
  "causeEventIds": [],
  "relatedRef": {
    "type": "SIMULATION_RESULT",
    "id": "res_01JAV8Q3M7XKPZ9WY2RTBCDEFG",
    "available": null
  },
  "dedupKey": "SCENARIO_RISK:scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG:twin19",
  "read": true,
  "createdAt": "2026-09-15T13:00:00+09:00",
  "detector": null,
  "evidence": [
    {
      "label": "이전 최저 월말 잔액",
      "amount": 3200000
    },
    {
      "label": "현재 최저 월말 잔액",
      "amount": -900000
    }
  ],
  "twinVersion": 19,
  "changes": [
    {
      "metric": "VERDICT",
      "before": "SAFE",
      "after": "CASH_GAP",
      "unit": "VERDICT"
    },
    {
      "metric": "MINIMUM_MONTH_END_BALANCE",
      "before": 3200000,
      "after": -900000,
      "unit": "KRW"
    },
    {
      "metric": "CASH_GAP",
      "before": null,
      "after": "2027-01",
      "unit": "MONTH"
    }
  ],
  "appliedRule": {
    "version": "notification-default-v1",
    "conditions": [
      {
        "metric": "CASH_GAP",
        "operator": "APPEARED",
        "value": "2027-01",
        "unit": "MONTH"
      }
    ]
  }
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 404 | `ALERT_NOT_FOUND` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "ALERT_NOT_FOUND",
  "message": "알림을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /alerts/{alertId}
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  알림을 찾을 수 없습니다. → `404` `ALERT_NOT_FOUND`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가

---

> 상태: `READY` · 담당자: 박재명 팀장 · Notion 상세 계약 이관본

## [ALT-03] 알림 읽음 처리

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Notification |
| 소유 스키마 | `notification` |
| 요구사항 | FR-ALERT-004 |
| 관련 이벤트 | 없음 |

알림을 읽음으로 표시합니다. 처리 후 상태가 유지됩니다.

---

### 1. Request

```
PATCH /api/v1/businesses/{businessId}/alerts/{alertId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `alertId` | 알림 ID | String | O | `alt_01JK1M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| read | 읽음 여부 | boolean | O | true |

```json
{ "read": true }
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
| alertId | 알림 ID | String | O | `alt_01JK1` |
| read | 읽음 상태 | boolean | O | true |
| unreadCount | 남은 미읽음 수 | number | O | 1 |

```json
{
	"alertId": "alt_01JK1",
	"read": true,
	"unreadCount": 1
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 처리 성공 |
| 404 | `ALERT_NOT_FOUND` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "ALERT_NOT_FOUND",
  "message": "알림을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
PATCH /alerts/{alertId}
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  처리 성공 → `200`
- [ ]  알림을 찾을 수 없습니다. → `404` `ALERT_NOT_FOUND`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `READY` · 담당자: 박재명 팀장 · Notion 상세 계약 이관본

## [ALT-04] 알림 전체 읽음 처리

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Notification |
| 소유 스키마 | `notification` |
| 요구사항 | SCR-14 |
| 관련 이벤트 | 없음 |

미읽음 알림을 한 번에 읽음 처리합니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/alerts/read-all
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 기본값 | 필수 | 예시 |
| --- | --- | --- | --- | --- | --- |
| before | 이 시각 이전 알림만 처리 | String | 제한 없음 (미읽음 전체) | X | `2026-09-05T12:00:00+09:00` |

```json
{ "before": "2026-09-05T12:00:00+09:00" }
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
| updatedCount | 읽음 처리된 개수 | number | O | 12 |
| unreadCount | 남은 미읽음 수 | number | O | 0 |

```json
{ "updatedCount": 12, "unreadCount": 0 }
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 처리 성공 |
| 400 | `VALIDATION_ERROR` · 잘못된 시각 형식 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "잘못된 시각 형식",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /alerts/read-all
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  처리 성공 → `200`
- [ ]  잘못된 시각 형식 → `400` `VALIDATION_ERROR`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `READY` · 담당자: 박재명 팀장 · Notion 상세 계약 이관본

## [ALT-05] 알림 설정 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Notification |
| 소유 스키마 | `notification` |
| 요구사항 | FR-ALERT-001, FR-ALERT-007 |
| 관련 이벤트 | 없음 |

활성 시나리오 자동 재평가와 인앱 알림 동의 상태, 탐지 임계값을 조회합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/notification-preferences
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| autoReevaluationEnabled | 자동 재평가 동의 | boolean | O | true |
| inAppAlertEnabled | 인앱 알림 동의 | boolean | O | true |
| pushEnabled | Push 동의 (Stretch) | boolean | O | false |
| thresholds.salesDropWarning | 매출 감소 WARNING 임계값 | number | O | -0.15 |
| thresholds.salesDropCritical | 합의된 운영값 없으면 null | number 또는 null | O | null |
| thresholds.materialCostRatioRiseWarning | 재료비 비중 상승, 소수 비중 +0.03=+3%p | number | O | 0.03 |
| thresholds.settlementDelayDaysWarning | 정산 지연 일수 | number | O | 1 |
| thresholds.recurringCostRiseWarning | 고정비 증가율 | number | O | 0.05 |
| thresholds.scenarioCashDropWarning | ACTIVE 계획 잔여 현금 감소율 | number | O | -0.30 |
| thresholds.cooldownMinutes | 중복 알림 억제 시간(분), 기본 24시간 | number | O | 1440 |
| updatedAt | 최근 실제 동의 변경 시각. 최초 미설정 null | String 또는 null | O | `2026-09-05T12:10:00+09:00` |

```json
{
  "autoReevaluationEnabled": true,
  "inAppAlertEnabled": true,
  "pushEnabled": false,
  "thresholds": {
    "salesDropWarning": -0.15,
    "salesDropCritical": null,
    "materialCostRatioRiseWarning": 0.03,
    "settlementDelayDaysWarning": 1,
    "recurringCostRiseWarning": 0.05,
    "scenarioCashDropWarning": -0.3,
    "cooldownMinutes": 1440
  },
  "updatedAt": "2026-09-05T12:10:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 404 | `BUSINESS_NOT_FOUND` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "BUSINESS_NOT_FOUND",
  "message": "사업장을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /notification-preferences
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  사업장을 찾을 수 없습니다. → `404` `BUSINESS_NOT_FOUND`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `READY` · 담당자: 박재명 팀장 · Notion 상세 계약 이관본

## [ALT-06] 알림 설정 변경

카테고리: 알림
Method: PUT
URL: /businesses/{businessId}/notification-preferences
기타: FR-ALERT-007, FR-ALERT-008 (Stretch)
사용자: 유저
순번: 1020

## ALT-06] 알림 설정 변경

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Notification |
| 소유 스키마 | `notification` |
| 요구사항 | FR-ALERT-007, FR-ALERT-008 (Stretch) |
| 관련 이벤트 | 없음 |

자동 재평가와 인앱 알림 동의를 변경합니다. 철회 후에는 새 알림을 생성하지 않습니다. 임계값 편집은 Stretch입니다.

---

### 1. Request

```
PUT /api/v1/businesses/{businessId}/notification-preferences
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| autoReevaluationEnabled | 자동 재평가 동의 | boolean | O | true |
| inAppAlertEnabled | 인앱 알림 동의 | boolean | O | true |
| pushEnabled | Push 동의 (Stretch) | boolean | X | false |
| thresholds | 임계값·쿨다운 (Stretch) | Object | X | `{}` |

```json
{
	"autoReevaluationEnabled": true,
	"inAppAlertEnabled": true,
	"pushEnabled": false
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
| autoReevaluationEnabled | 자동 재평가 동의 | boolean | O | true |
| inAppAlertEnabled | 인앱 알림 동의 | boolean | O | true |
| pushEnabled | Push 동의 (Stretch) | boolean | O | false |
| thresholds.salesDropWarning | 매출 감소 WARNING 임계값 | number | O | -0.15 |
| thresholds.salesDropCritical | 합의된 운영값 없으면 null | number 또는 null | O | null |
| thresholds.materialCostRatioRiseWarning | 재료비 비중 상승, 소수 비중 +0.03=+3%p | number | O | 0.03 |
| thresholds.settlementDelayDaysWarning | 정산 지연 일수 | number | O | 1 |
| thresholds.recurringCostRiseWarning | 고정비 증가율 | number | O | 0.05 |
| thresholds.scenarioCashDropWarning | ACTIVE 계획 잔여 현금 감소율 | number | O | -0.30 |
| thresholds.cooldownMinutes | 중복 알림 억제 시간(분), 기본 24시간 | number | O | 1440 |
| appliedFrom | 변경값 반영 시점. `NEXT_DETECTION` | String(ENUM) | O | `NEXT_DETECTION` |
| updatedAt | 최근 실제 동의 변경 시각. 최초 미설정 null | String 또는 null | O | `2026-09-05T12:10:00+09:00` |

```json
{
  "autoReevaluationEnabled": true,
  "inAppAlertEnabled": true,
  "pushEnabled": false,
  "thresholds": {
    "salesDropWarning": -0.15,
    "salesDropCritical": null,
    "materialCostRatioRiseWarning": 0.03,
    "settlementDelayDaysWarning": 1,
    "recurringCostRiseWarning": 0.05,
    "scenarioCashDropWarning": -0.3,
    "cooldownMinutes": 1440
  },
  "appliedFrom": "NEXT_DETECTION",
  "updatedAt": "2026-09-05T12:10:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 변경 성공 |
| 400 | `VALIDATION_ERROR` · 임계값 범위 초과 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "임계값 범위 초과",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
PUT /notification-preferences
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  변경 성공 → `200`
- [ ]  임계값 범위 초과 → `400` `VALIDATION_ERROR`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 박재명 팀장 · Notion 상세 계약 이관본

## [ALT-07] 디바이스 토큰 등록 (Stretch)

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Notification |
| 소유 스키마 | `notification` |
| 요구사항 | FR-ALERT-009 (Stretch) |
| 관련 이벤트 | 없음 |

Push 발송을 위한 FCM 토큰을 등록·갱신합니다. 동의한 사용자에게만 발송합니다.

---

### 1. Request

```
POST /api/v1/devices
```

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| fcmToken | FCM 토큰 | String | O | `fcm_ey...` |
| platform | 플랫폼. `WEB` \| `IOS` \| `ANDROID` | String(ENUM) | O | `WEB` |
| deviceId | 기기 식별자 | String | O | `web-chrome-01` |

```json
{
	"fcmToken": "fcm_eyJhbGci...",
	"platform": "WEB",
	"deviceId": "web-chrome-01"
}
```

---

### 2. Response — 201 Created

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `Location` | 생성된 리소스 조회 URL | `/api/v1/businesses/biz_01JAV8.../...` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| deviceId | 기기 식별자 | String | O | `web-chrome-01` |
| registeredAt | 등록 시각 | String | O | `2026-09-05T12:11:00+09:00` |

```json
{
	"deviceId": "web-chrome-01",
	"registeredAt": "2026-09-05T12:11:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 201 | 등록 성공 |
| 200 | 기존 기기 토큰 갱신 |
| 400 | `INVALID_FCM_TOKEN` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "INVALID_FCM_TOKEN",
  "message": "기기 정보를 확인할 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /devices
→ 201
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 계좌번호는 마스킹. CI·Token·Secret은 응답과 로그 어디에도 남기지 않는다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  등록 성공 → `201`
- [ ]  기존 기기 토큰 갱신 → `200`
- [ ]  기기 정보를 확인할 수 없습니다. → `400` `INVALID_FCM_TOKEN`
- [ ]  `Location` 헤더가 있는가
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

## 2026-09-23 · 마이페이지 채널 선택 제거

공개 API 필드와 서버 기본값은 변경하지 않는다. 마이페이지 알림 탭은 ALT-05 조회 후 `inAppAlertEnabled=false`일 때 ALT-06에 현재 `autoReevaluationEnabled`, `inAppAlertEnabled=true`, `pushEnabled=false`를 전달한다. `typeSettings`는 생략해 기존 유형 선택을 보존한다. 사용자 설정 변경도 인앱 true·Push false를 유지한다. 조회 실패·범위 변경 시 저장하지 않고 저장 실패는 같은 화면에서 명시적으로 재시도한다. 성공 응답의 인앱 값이 true가 아니면 활성화 완료로 처리하지 않는다.

이미 인앱 true인 경우 진입만으로 PUT하지 않는다. 서버에서 일괄 기본값 변경/기존 행 갱신을 수행하는 정책이 아니며, 설정에 진입하지 않은 기존 OFF 계정의 전환은 이번 범위 밖이다. 미지원 Push·카카오·이메일과 인앱 토글은 화면에서 제거한다. 기존 dedup·쿨다운·과거 알림 보존·부분 유형 업데이트 계약은 유지한다.

## 2026-09-19 · 437 / FE-022-1 유형 선택 확장 (사용자 승인)

ALT-05·06 / NOTI-I03에 `typeSettings`를 추가한다. 사용자·사업장별 설정이며 Notification만 저장한다.
- GET/PUT 응답: 기존 9종 알림 코드 각각의 boolean 값을 가진 객체. 미설정 유형은 true, 전체 auto/inApp 동의 기본값은 기존 false다.
- PUT 요청: 선택적 부분 객체. 생략 또는 `{}`는 기존 유형 선택을 보존한다. 전달한 유형만 같은 동의 행 잠금 안에서 갱신한다. null·문자열·숫자 값·미등록 코드는 400. 동일한 유효 설정 재전송은 updatedAt/감사 이력을 늘리지 않는다.
- 코드: SALES_DROP, MATERIAL_COST_RATIO_SPIKE, SETTLEMENT_AMOUNT_MISMATCH, SETTLEMENT_DELAY, RECURRING_COST_CHANGED, SCENARIO_SAFETY_MARGIN_DROPPED, LARGE_EXPENSE, FORECAST_DEVIATION, SCENARIO_RISK_CHANGED.
- `SCENARIO_RISK_CHANGED` 수신에는 기존 autoReevaluationEnabled·inAppAlertEnabled와 해당 유형의 true가 모두 필요하다. 실제 원천 판정·공통 임계값·쿨다운은 유지한다.
- 과거 수신 이력 보존. 꺼진 동안 처리된 원천은 다시 켜도 소급 발송하지 않는다.
- `thresholds` 사용자 편집은 이번 승인 범위에서 제외한다. 기존 읽기 전용 운영값 반환은 호환성을 위해 유지한다.
- Gateway는 이전 Notification 응답에 typeSettings가 없으면 값을 만들지 않는다. 프론트도 누락된 유형 설정을 켜진 상태로 추정하지 않는다. 타입 설정을 쓰려면 Notification V3·서버를 먼저 반영한다.


## 2026-09-19 · BE-045 이상 탐지 상세 보완 (ALT-01/02, NOTI-I01/02)

승인된 `ANOMALY_DETECTED` 원천을 기존 목록·상세·읽음 API로 제공한다. 새 공개 경로는 없다.
기존 재평가 응답과 저장 스냅샷은 유지한다. 7개 이상 유형의 severity는 WARNING이며,
`dedupKey=ANOMALY:ano_<ULID>`, 관련 공개 상세가 없는 현재 원천의 relatedRef는 null이다.
`previousValue/currentValue`는 원래 label과 KRW 정수를 유지하며 미제공 시 응답에서 생략한다.
비율·일수를 금액 DTO에 넣거나 임의의 거래·시나리오 ID로 연결하지 않는다.

| 추가 changes.metric | unit | before / after |
| --- | --- | --- |
| SALES_AMOUNT | KRW | 정수 또는 null |
| MATERIAL_COST_RATIO | RATIO | 숫자 또는 null |
| SETTLEMENT_AMOUNT | KRW | 정수 또는 null |
| SETTLEMENT_DELAY_DAYS | DAYS | 0 이상 정수 또는 null |
| RECURRING_COST | KRW | 정수 또는 null |
| EXPENSE_AMOUNT | KRW | 정수 또는 null |
| NET_CASHFLOW | KRW | 정수 또는 null |

기존 VERDICT/VERDICT, MINIMUM_MONTH_END_BALANCE/KRW, CASH_GAP/MONTH는 그대로 지원한다.
추가 appliedRule operator는 `GREATER_THAN_OR_EQUAL / LESS_THAN_OR_EQUAL / NOT_EQUAL`이며
version은 `anomaly-1.0`이다. condition.value는 숫자이고 유형의 단위를 사용한다.
금액형 metric의 상대 조건에는 RATIO도 허용한다. MATERIAL_COST_RATIO의 0.03 조건은 비중 차이
3%p, EXPENSE_AMOUNT의 3 RATIO 조건은 중앙값 3배다. 화면도 %p/배/일/원으로 구분한다.
탐지 당시 적용한 조건을 보존하며 현재 운영 설정으로 과거 응답을 다시 계산하지 않는다.

`detector.name=alertType`, `detector.version=detectorVersion`으로 매핑한다.
기존 baselineWindow/minimumSamples에 `sampleCount`(0 이상 정수), `exceptionRule`(문자열 배열)을
선택 필드로 추가한다. 신규 원천은 모두 제공하고, 기존 스냅샷의 부재 값을 꾸며 넣지 않는다.
현재 신규 원천의 detector.threshold는 미제공이며 실제 조건은 appliedRule에 포함된다.
`evidence[].amount`는 계속 원 단위 정수이고, 실제 원인 ID가 없으면 causeEventIds는 빈 배열이다.
Gateway는 각 enum·단위 조합·JSON 토큰을 검사하며 잘못된 내부 응답을 성공으로 강제 변환하지 않는다.

수신 범위는 사용자+사업장 동의이며 이상 알림은 inApp만 필요하다. autoReevaluation은 기존 위험 알림
조건으로 유지한다. 437의 ALT-05/06 유형 설정과 Notification V3를 함께 적용하며
`type_settings` 컬럼이 존재하면 해당 키의 명시적 false를 존중하며 컬럼/키 부재는 기존 동의를 유지한다.
잘못된 설정 값은 수신하지 않는다. Cooldown은 사용자/사업장/매장/유형/scopeKey별 24시간이다.
자세한 원천 계약은 Event Contract의 BE-045 ANOMALY_DETECTED 절을 따른다. 이는 계약·로컬 구현
범위이며 공유 배포·브라우저 픽셀 인수 완료를 뜻하지 않는다.
