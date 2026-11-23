# Internal — Notification Service

> S15P21A308-411 · 후속 S15P21A308-290 / BE-045 · 2026-09-15
>
> 제공: Notification · 소비: Gateway · **READY — 2026-09-15 사용자 계약 승인. 구현·연동 검증은 별도**
>
> 기준: [공통 §13](../common.md#13-내부-호출-규약-internal-rest), [공개 ALT](../endpoints/alt.md),
> [FR-ALERT-001~011](../../requirements/FR-ALERT.md), BR-005·006·016·019·033·048,
> NFR-009·010·011·019·020·024.
> [승인 Spec](../../specs/2026-09-15-notification-internal-contract.md)의 A/B/C와 OQ-050·051을 반영한다.

## 1. 경계와 호출 목록

고정 아키텍처의 Kafka Consumer → Notification 소유 DB/Redis → Internal REST → Gateway 경계를 따른다.
알림 생성은 이벤트 소비 경로에서 수행한다. 생성 REST나 다른 서비스의 DB 직접 조회를 추가하지 않는다.
공개 경로의 접두사는 `/api/v1`이며 내부 경로에는 버전을 붙이지 않는다.

| 내부 ID | 공개 ID | Method | 공개 경로 (`/api/v1` 이후) | 내부 경로 |
|---|---|---|---|---|
| `NOTI-I01` | `ALT-01` | `GET` | `/businesses/{businessId}/alerts` | `/internal/alerts` |
| `NOTI-I01` | `ALT-02` | `GET` | `/businesses/{businessId}/alerts/{alertId}` | `/internal/alerts/{alertId}` |
| `NOTI-I02` | `ALT-03` | `PATCH` | `/businesses/{businessId}/alerts/{alertId}` | `/internal/alerts/{alertId}` |
| `NOTI-I02` | `ALT-04` | `POST` | `/businesses/{businessId}/alerts/read-all` | `/internal/alerts/read-all` |
| `NOTI-I03` | `ALT-05` | `GET` | `/businesses/{businessId}/notification-preferences` | `/internal/notification-preferences` |
| `NOTI-I03` | `ALT-06` | `PUT` | `/businesses/{businessId}/notification-preferences` | `/internal/notification-preferences` |

세 ID를 업무 그룹으로 유지하며 총 6개 operation을 정의한다. 이전 골격의 ALT 번호 범위를 정정했다.
`ALT-07 POST /devices`는 FR-ALERT-009의 Push Stretch이며 NOTI-I03에 연결하지 않는다.

## 2. 인증·문맥·입출력

브라우저는 공개 JWT 인증 경로만 호출한다. Gateway는 JWT와 AUTH-I01 권한 판정으로 선택 사업장의
공개 ID를 내부 ID로 해석한다. 클라이언트가 보낸 내부 문맥 헤더는 버리고 검증한 값으로 다시 구성한다.

| 헤더 | 필수 | 값 |
|---|---|---|
| `X-User-Id` | O | Auth로 확인한 양수 64비트 정수 |
| `X-Business-Id` | O | Auth로 확인한 선택 사업장의 양수 64비트 정수 |
| `X-Request-Id` | O | Gateway가 검증/발급한 UUID |
| `X-Internal-Caller` | O | `gateway`. **예외 하나** — `simulation` 은 `NOTI-I01`(`GET /internal/alerts`, `GET /internal/alerts/{alertId}`)만 부를 수 있다 (2026-09-26, 아래 절) |
| `Content-Type` | body가 있는 요청 | `application/json` |

사업장 전체 알림이므로 `X-Store-Id`는 범위를 결정하지 않는다. JWT·쿠키·공유키를 전달하지 않는다.
`NOTIFICATION_INTERNAL_BASE_URL`을 사용하며 Nginx에 `/internal`이나 Notification 공개 포트를 열지 않는다.
Notification은 필수 문맥을 검증하고 **모든 조회/갱신에 사업장과 승인된 수신자 범위**를 적용한다(§8).

body/query 필드명과 공개 ID는 ALT와 같다. Gateway는 허용된 6개 경로·필드를 명시적으로 매핑하며
임의 프록시나 엔티티 직렬화를 하지 않는다. 원 단위 금액은 정수, 비율은 소수, 시각은 offset 포함 ISO-8601이다.
응답 헤더 `X-Request-Id`와 오류 body `requestId`는 현재 요청의 값으로 일치시킨다.

## 3. NOTI-I01 — 목록·상세

### 목록 `GET /internal/alerts`

| query | 타입 | 기본값·허용 범위 |
|---|---|---|
| `severity` | 콤마 구분 enum | 전체. `INFO`, `WARNING`, `CRITICAL` |
| `read` | boolean | 전체. `true` 또는 `false` |
| `type` | 콤마 구분 enum | 전체. ALT-01의 9개 AlertType |
| `page` | 정수 | 0, 최소 0 |
| `size` | 정수 | 20, 1~100 |
| `sort` | 문자열 | `createdAt,desc` 또는 `createdAt,asc` |

중복 enum은 정규화한다. 빈/미등록 필터·잘못된 타입·범위·sort는 `400 VALIDATION_ERROR`다.
동일 시각은 저장된 `alert_id`를 같은 방향의 보조 정렬로 사용하되 응답에는 노출하지 않는다.
페이지 사이 새 알림 유입은 offset pagination의 한계다.

`200`은 ALT-01의 `{content, page, unreadCount}`다. `totalElements`는 필터 적용 개수,
`unreadCount`는 **같은 수신자/사업장 전체 미읽음 개수**로 필터·페이지에 영향받지 않는다.
목록·개수는 한 조회 스냅샷 기준이다. 정상 빈 목록은 아래와 같고 장애와 구분한다.

```json
{
  "content": [],
  "page": { "number": 0, "size": 20, "totalElements": 0, "totalPages": 0 },
  "unreadCount": 0
}
```

### 상세 `GET /internal/alerts/{alertId}`

`alertId`는 공개 `alt_` ID다. 잘못된 형식은 `400 VALIDATION_ERROR`, 정상 형식이나 없는 ID,
타 사업장/수신자의 ID는 모두 `404 RESOURCE_NOT_FOUND`다. Gateway는 후자를 `ALERT_NOT_FOUND`로 변환한다.
`200`은 ALT-01 단건 전체 필드 + ALT-02의 `detector`, `evidence`, `twinVersion`이다.
GET은 읽음 상태를 바꾸지 않으며 읽음 변경은 별도 ALT-03으로 요청한다.

| 응답 | 소유 데이터·의미 |
|---|---|
| `alertId` | `alert.public_id`; 내부 `alert_id` 노출 금지 |
| `type`, `severity`, `title`, `body` | 저장된 `alert_type`, `severity`, `title`, `message` |
| `previousValue`, `currentValue` | 생성 당시 표시 값 `{label,amount}`. 재평가의 최저 월말 잔액(원)을 쓰고 미제공이면 생략. 전체 판정·월·금액 변화는 `changes`에 보존하며 조회 시 최신 Twin으로 바꾸지 않음 |
| `changeRate` | 실제 기준과 단위로 계산. 기준값 0 등 계산 불가 시 생략, 0으로 대체 금지 |
| `causeEventIds` | 원인 도메인의 공개 ID 배열. Kafka UUID인 `source_event_id`와 다름 |
| `relatedRef` | 대상 유형·공개 ID. 내부 scenario/run PK를 넣지 않음 |
| `relatedRef.available` | 대상 소유 서비스가 확인한 존재/접근 가능 여부. ID만 보고 true로 만들지 않음 |
| `dedupKey` | 게시된 알림의 중복 키. 내부 사용자/사업장 PK 노출 금지 |
| `read`, `createdAt` | 승인된 수신자 범위의 읽음 상태 및 알림 생성 시각 |
| `detector`, `evidence`, `twinVersion` | 생성 당시 근거 스냅샷. 현재 Event/저장소 보완 필요 |

현재 V1 DB 및 이벤트만으로 모든 필수 필드를 만들 수 없다. §8의 승인된 보완을 적용하며,
샘플이나 다른 스키마 직접 조회로 채우지 않는다.

## 4. NOTI-I02 — 읽음

### 단건 `PATCH /internal/alerts/{alertId}`

```json
{ "read": true }
```

MVP는 미읽음 되돌리기를 제공하지 않는다. 누락/null/false/문자열 및 미등록 body 필드는
`400 VALIDATION_ERROR`다. 대상 판정은 상세와 같으며 최초 성공 때만 읽음 시각을 기록한다.

```json
{ "alertId": "alt_01JAV8Q3M7XKPZ9WY2RTBCDEFG", "read": true, "unreadCount": 2 }
```

반복 요청은 `200`, `read:true`이며 최초 읽음 시각·알림 생성·쿨다운을 바꾸지 않는다.
`unreadCount`는 처리 시점 값이므로 다른 요청/신규 알림 때문에 달라질 수 있다.
`Idempotency-Key`는 요구하지 않는다. Gateway의 변경 요청 자동 재시도는 금지한다.

### 전체 `POST /internal/alerts/read-all`

```json
{ "before": "2026-09-15T12:00:00+09:00" }
```

body 생략 또는 `{}`를 허용한다. 명시한 `before`는 offset 시각이며 null은 거절한다.
대상은 **같은 수신자/사업장의 `createdAt < before`인 미읽음 전체**이며 필터·페이지와 무관하다.
생략하면 서버가 요청 시작 시각을 cutoff로 고정한다.

```json
{ "updatedCount": 3, "unreadCount": 0 }
```

조건부 갱신과 실제 변경 건수 계산을 한 트랜잭션에서 수행하고 최초 읽음 시각은 유지한다.
같은 cutoff로 반복해도 이미 처리한 알림은 다시 갱신하지 않는다. 다만 늦게 저장된 과거 시각 알림은
새 대상이 될 수 있다. cutoff 생략 재요청은 새 cutoff이므로 신규 알림도 대상이 될 수 있다.
**POST 응답 전체가 동일하다고 보장하지 않으며** Gateway 자동 재시도는 금지한다.

## 5. NOTI-I03 — 설정

### 조회 `GET /internal/notification-preferences`

`200`은 ALT-05와 같은 Preference DTO다. 사용자/사업장 범위와 최초 미설정 응답은 §8을 따른다.
GET이 동의 레코드를 만들거나 동의 상태로 전환하지 않는다. 아래는 기존 설정이 있는 응답 예시다.
매출 CRITICAL은 별도 승인된 기본값이 없으므로 null이다. 운영값은 저장된 정책 버전에서 조회한다.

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
    "scenarioCashDropWarning": -0.30,
    "cooldownMinutes": 1440
  },
  "updatedAt": "2026-09-15T12:00:00+09:00"
}
```

### 변경 `PUT /internal/notification-preferences`

```json
{ "autoReevaluationEnabled": true, "inAppAlertEnabled": false, "pushEnabled": false }
```

`autoReevaluationEnabled`·`inAppAlertEnabled`는 필수 boolean, `pushEnabled`는 생략 시 false다.
MVP는 `pushEnabled:true` 또는 `thresholds` 입력(빈 객체 포함), 미등록 필드를 `400 VALIDATION_ERROR`로
거절한다. Stretch 미구현 값을 저장한 것처럼 성공 처리하지 않는다.

`200`은 ALT-05 DTO + `appliedFrom:"NEXT_DETECTION"`이다. 같은 동의값은 변경 이력/updatedAt을
갱신하지 않는다. 운영 threshold는 조회 시점 값이다. 설정 변경과 이력 기록은 같은 트랜잭션으로 처리한다.
게시 트랜잭션과 철회 요청을 직렬화하여 철회 성공 뒤 해당 수신자의 새 알림을 게시하지 않는다.
이미 받은 알림은 유지하고 재동의 시 억제했던 과거 알림을 재발송하지 않는다.

`inAppAlertEnabled=false`는 모든 새 인앱 수신, `autoReevaluationEnabled=false`는 새 재평가 알림을 막는다.
**OQ-048의 기존 MVP 결정에 따라 Simulation 재평가 Job 자체를 중단하는 계약은 아니다.**

## 6. 오류·예산·프론트 연결

오류 body는 [공통 오류 규약](../common.md#8-에러)을 따른다. Gateway는 허용된 오류 코드/안내만
매핑하고 upstream body·주소·스택을 그대로 전달하지 않는다.

| 조건 | 내부 응답 | 공개 응답 |
|---|---|---|
| 잘못된 query/path/body | `400 VALIDATION_ERROR` | `400 VALIDATION_ERROR` |
| 필수 문맥 누락·형식 오류·caller 불일치 | `401 UNAUTHORIZED` | `503 SERVICE_UNAVAILABLE` |
| 없는/타 사업장/다른 수신자의 알림 | `404 RESOURCE_NOT_FOUND` | `404 ALERT_NOT_FOUND` |
| 장애·잘못된 응답·네트워크 실패·timeout | `5xx` 또는 응답 없음 | `503 SERVICE_UNAVAILABLE` |

공개 JWT 오류/미소유 사업장은 호출 전에 Gateway/Auth 규약으로 처리한다. 내부 401을 사용자 로그아웃으로
바꾸지 않으며 Auth의 `BUSINESS_NOT_FOUND`와 Alert 없음을 혼합하지 않는다.

- Notification 총 호출 예산은 **2초**다. GET만 최대 1회 재시도하되 두 시도/연결/응답이 모두 2초 안이다.
  Auth 권한 조회 1초는 별도다. 변경 요청은 자동 재시도하지 않는다.
- 정상 빈 목록은 `200`, 장애는 `503`이다. 장애를 빈 목록/샘플/읽음 성공으로 바꾸지 않는다.
- 대시보드 나머지는 렌더링하고 알림 영역에 실패·재시도 상태를 보여준다.
- 현재 연동 대상은 `frontend/src/pages/ui/alerts.tsx`의 `AlertPanel`, `diagnostics.tsx`의
  `FirstDashboard` + `features/alerts/AlertCards`, 현재 MyPage의 동의 제어다. 레거시 `AlertCenter`와
  `AnomalyDetail`은 활성 연동 대상이 아니다. LF_DATA/로컬 읽음은 API 연동 증거가 아니며 기존
  프로토타입과 loading/empty/error, 사업장 전환 요청 취소/캐시 분리를 유지한다. 알림 결과 링크는
  대응 공개 결과 경로가 아직 없어 명시적인 unavailable 상태로 남기는 선행 의존성이다.

## 7. 억제·운영 기본값

REST는 **게시된 알림만** 반환한다. dedup/cooldown/동의로 억제된 이벤트는 가상 Alert로 만들거나
목록/미읽음 개수에 포함하지 않는다. 별도 억제 내역 API는 MVP 범위 밖이다.

| 항목 | 기준 |
|---|---|
| 동일 원인·버전 | BR-019, FR-ALERT-005. 기존 processed_event와 business/dedup 유일성 재사용 |
| 기본 Cooldown | **24시간 = 1440분**. 180분 예시는 정정 |
| 매출 | -15% (`-0.15`) |
| 재료비 비중 | +3%p (비중 소수 기준 `+0.03`, 상대 증가율과 다름) |
| 정산 지연 | +1일 |
| 고정비 | +5% (`+0.05`) |
| ACTIVE 계획 잔여 현금 | -30% (`-0.30`); SAVED/Preview 자동 알림으로 확대 금지 |

Redis의 쿨다운과 별개로 PG의 게시/중복 기록을 영속 기준으로 유지한다. 운영 설정 변경 이력 및
알림 생성 시 실제 적용 기준을 보존해야 한다. REST 문서 작성이 Financial 탐지 생산자 구현을 뜻하지 않는다.
쿨다운은 사용자+사업장+유형+관련 시나리오별 마지막 실제 수신 생성 시각부터 적용하며 높은 심각도도 우회하지 않는다.
PG 수신 이력으로 재시작/Redis 장애 시에도 중복 억제를 유지하고 Redis는 commit 이후만 갱신한다.

## 8. 승인된 DTO·저장 범위 보완

2026-09-15 사용자 승인으로 다음을 공개 ALT와 함께 적용한다. nullable 필드는 JSON에 null을 명시한다.

| DTO 항목 | 계약 |
|---|---|
| Preference 범위 | `(user_id,business_id)`. 기존 business 없는 설정은 legacy로 보존, 자동 동의 이전 금지 |
| 수신·읽음 | Alert 본문은 business/dedup 단위, 개인 수신은 `(alert_id,user_id)` 단위. 다른 사용자의 read는 영향 없음 |
| 최초 Preference | auto/inApp/push 모두 false, updatedAt null. GET은 저장하지 않음 |
| `causeEventIds` | 실제 원인 공개 ID만. 미제공은 `[]` |
| `relatedRef` | 대상 없으면 null; ID는 있으나 현재 존재/권한 미확인은 available null. 진입 후 공개 API 404도 안전하게 처리 |
| `detector` | 재평가처럼 통계 탐지기 없는 원천은 null. 있는 경우 name/version 필수, 기타 메타데이터는 원천이 제공한 값만 |
| `evidence`, `twinVersion` | 근거 배열 필수(없으면 []), 미제공 버전은 null. 재평가 원천 버전은 보존 |
| `changes` | 아래 타입의 변화 스냅샷 배열. 실제 제공된 변화만 포함 |
| `appliedRule` | `{version,conditions:[{metric,operator,value,unit}]}`. 현재 설정으로 과거 알림 규칙을 다시 만들지 않음 |

기존 재평가 `changes`의 metric/unit은 `VERDICT/VERDICT`, `MINIMUM_MONTH_END_BALANCE/KRW`, `CASH_GAP/MONTH`다.
before/after 타입은 각각 `SAFE|RESERVE_BREACH|CASH_GAP` 문자열, 원 단위 정수, `YYYY-MM` 또는 null이다.
초기 appliedRule 버전은 `notification-default-v1`; 조건 operator는 `CHANGED_TO`, `APPEARED`,
`MOVED_EARLIER`, `RELATIVE_DROP_AT_LEAST`다. value/unit은 각각 목적 판정/VERDICT,
변경 월/MONTH, 변경 월/MONTH, `0.30`/RATIO다.

새 Cash Gap·더 이른 Cash Gap·CASH_GAP으로 악화는 CRITICAL, RESERVE_BREACH로 악화 또는 양수 기준
최저 월말 잔액 30% 이상 감소는 WARNING이다. 호전만으로는 게시하지 않고, 기준값 0 이하는 감소율로 평가하지 않는다.
여러 조건이 해당해도 같은 원인 버전은 한 알림으로 저장하며 최고 심각도를 사용한다.
Financial의 ANOMALY_DETECTED 상세 payload/통계 metadata는 아래 2026-09-19 승인 계약으로 추가한다.

현재 Auth의 멤버십 생성 외 철회/재가입 흐름은 미구현이다. 실제 인앱 공개는 기존 Gateway 권한 캐시/검사를 따르며
로컬 수신 레코드는 권한 부여가 아니다. 향후 멤버십 변경 또는 Push 추가 시 수신 자격 동기화를 함께 구현해야 한다.
Notification→Auth 또는 다른 스키마/권한 캐시 직접 접근을 추가하지 않는다.

## 9. 후속 구현 검증

ALT·내부 DTO·ERD 문서·신규 migration·Gateway·기존 프론트를 함께 맞춘다. 기존 V1 및 고정 아키텍처는 보존한다.

후속 구현 검증 조건(이번 문서 작업에서 실행한 테스트가 아님):

- [ ] 6개 공개 operation의 Gateway → Notification 실제 HTTP, 문맥/ID/오류 매핑
- [ ] 다른 사업장 및 같은 사업장 다른 사용자의 조회/읽음/설정 격리
- [ ] 필터/정렬/페이지/unreadCount/빈 목록/없는 대상
- [ ] 중복 PATCH·cutoff POST·동시 읽음·신규 게시 경합
- [ ] 최초 미설정·동의 철회 경합·재동의·변경 이력·Stretch 거절
- [ ] timeout/내부 401/잘못된 payload의 공개 503과 UI 재시도
- [ ] 이벤트 dedup/24시간 경계/REPLAY 무발송/재시작·Redis 장애의 중복 방지
- [ ] 근거·규칙 스냅샷·대상 삭제/접근 불가 안내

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

## 2026-09-26 · 챗봇 최근 알림 조회 (NOTI-I01 소비자 추가)

Spec `docs/specs/2026-09-26-ai-chat-demo-upgrade.md` C2. 챗봇의 읽기 전용 Tool `ALERT_READ`
(Simulation)가 "어제 매출 왜 줄었어?" 에 답하려고 최근 알림을 읽는다. `notification` 스키마를
직접 조회하지 않는다 (CLAUDE.md §6).

| 항목 | 값 |
|---|---|
| 호출자 | Simulation (`X-Internal-Caller: simulation`) |
| 허용 | `GET /internal/alerts?size=5&sort=createdAt,desc`, `GET /internal/alerts/{alertId}` (비교 기준 `detector.baselineWindow` 확인용, 최근 3건까지) |
| 거절 (`401`) | `PATCH`/`POST read-all`/Preference 전부 — 챗봇은 읽음 상태·설정을 바꾸지 않는다 (FR-AI-020) |
| 범위 | 다른 호출과 같다. `X-User-Id`·`X-Business-Id` 는 Gateway 가 검증해 Simulation 에 넘긴 요청 문맥이고, 같은 수신자 범위가 적용된다 |

응답 모양은 바뀌지 않는다. Simulation 은 `type`·`severity`·`title`·`createdAt`·`previousValue.amount`·
`currentValue.amount`·`changeRate`·`detector.baselineWindow` 만 옮기고 `body`·`causeEventIds`·`dedupKey` 는 버린다.
