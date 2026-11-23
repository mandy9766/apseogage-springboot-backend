# 시스템 API

> ID 접두사: `SYS` · 등록 1건 · 기준 버전: v1.5

서비스 상태 확인 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `SYS-01` | 서비스 상태 조회 | `GET` | `/health` | `REVIEW` | 박재명 팀장 |

## 상세 명세

> 상태: `REVIEW` · 담당자: 박재명 팀장 · Notion 상세 계약 이관본

## [SYS-01] 서비스 상태 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Edge API |
| 소유 스키마 | 없음 |
| 요구사항 | Architecture v34, NFR-015 |
| 관련 이벤트 | 없음 |

Financial · Scenario · AI · Notification 서비스 상태를 집계해 반환합니다. 배포 후 Health Check에 사용합니다.

---

### 1. Request

```
GET /api/v1/health
```

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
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
| status | 전체 상태. 하나라도 DOWN이면 DOWN. `UP` \| `DEGRADED` \| `DOWN` | String(ENUM) | O | `UP` |
| services | 서비스별 상태 | Object | O | `{}` |
| services.auth | 인증·계정 연결 서비스. `UP` \| `DOWN` | String(ENUM) | O | `UP` |
| services.financial | 금융 데이터 서비스. `UP` \| `DOWN` | String(ENUM) | O | `UP` |
| services.scenario | 시뮬레이션 서비스. `UP` \| `DOWN` | String(ENUM) | O | `UP` |
| services.ai | AI 서비스. `UP` \| `DEGRADED` \| `DOWN` | String(ENUM) | O | `DEGRADED` |
| services.notification | 알림 서비스. `UP` \| `DOWN` | String(ENUM) | O | `UP` |
| checkedAt | 확인 시각 | String | O | `2026-09-05T10:23:11+09:00` |

```json
{
  "status": "UP",
  "services": {
    "auth": "UP",
    "financial": "UP",
    "scenario": "UP",
    "ai": "DEGRADED",
    "notification": "UP",
    "kafka": "UP",
    "postgresql": "UP",
    "redis": "UP"
  },
  "checkedAt": "2026-09-05T10:23:11+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 상태 집계 결과 |
| 503 | 전체 중단. 동일 본문에 `status: "DOWN"` |

---

---

### 4. 이후 흐름

```
GET /health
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

- [ ]  상태 집계 결과 → `200`
- [ ]  전체 중단. 동일 본문에 `status: "DOWN"` → `503`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
