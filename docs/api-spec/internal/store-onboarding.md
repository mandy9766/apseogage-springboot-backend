# 매장 온보딩 내부 계약 — S15P21A308-333 / BE-002-3

관련: FR-AUTH-004·005·006, 공개 [STORE-01·02](../endpoints/store.md),
[Spec](../../specs/2026-09-16-store-onboarding-be002-3.md).
2026-09-16 사용자가 상속 정책과 Gateway의 실제 Financial 상태 합성을 승인한 구현 범위다.
팀 전체 READY 및 공유 환경 배포 승인을 의미하지 않는다.

## STORE-I01·02 — Auth 등록·목록

| ID | 요청 | 성공 |
| --- | --- | --- |
| STORE-I01 | `POST /internal/businesses/{businessId}/stores` | 신규 201, 멱등 재요청 200 |
| STORE-I02 | `GET /internal/businesses/{businessId}/stores?status=ACTIVE,PREPARING` | 200 |

- `businessId`는 공개 ID다. Auth는 `X-User-Id`의 활성 멤버십·사업장을 다시 확인한다. 타 사업장은 404다.
- 기존 Auth 경계처럼 `X-Internal-Caller: gateway`와 `X-Request-Id`가 필수다.
- 생성은 UUID `Idempotency-Key`가 필수이며 공개 STORE-01 요청 본문을 받는다.
- 상속값은 매장에 저장한다. BIZ-03 이후에는 상속 표시된 업종·최소 잔액만 함께 갱신한다.
  이미 확정된 Financial Twin의 Snapshot을 바꾸지 않는다.
- 사업장당 매장 1개 제한과 생성/멱등 기록을 같은 트랜잭션의 사업장 잠금으로 보호한다.
- STORE-I01 응답은 공개 STORE-01에서 Financial 필드(`twinVersion`, `dataSourceCount`)를 빼고
  `internalBusinessId`, `internalStoreId`를 추가한 private 객체다.
- STORE-I02 응답은 `{internalBusinessId, stores: [위 private 객체], primaryStoreId, storeLimit: 1}`다.
  대표 매장은 필터 결과에 있을 때만 `primaryStoreId`를 준다. 기본 필터는 ACTIVE·PREPARING이다.
- `address`, `openedAt`, `primaryStoreId`의 미설정 값은 null이다.
- private 숫자 ID는 Auth DB에서 읽는다. 클라이언트가 보낸 내부 ID를 사용하지 않는다.

## FIN-I20 — Financial 매장 온보딩 상태

```http
GET /internal/stores/{storeId}/onboarding-summary
X-Internal-Caller: gateway-api
X-Request-Id: <추적 ID>
X-User-Id: <인증된 내부 사용자 ID>
X-Business-Id: <Auth가 검증한 내부 사업장 ID>
X-Store-Id: <Auth가 검증한 내부 매장 ID>
```

여기서 path의 `storeId`는 내부 숫자 ID이며 `X-Store-Id`와 같아야 한다.
사용자·사업장·매장 문맥 누락/잘못된 값과 허용되지 않은 호출자는 401, 서로 다른 유효 매장 ID는 404다.
기존 Financial RequestIdFilter는 누락된 추적 ID를 생성하지만 Gateway는 항상 추적 ID를 전달한다.

```json
{"dataSourceCount": 2, "posLinked": true, "twinVersion": 7}
```

- `dataSourceCount`: 같은 사업장의 공용 소스(`store_id IS NULL`)와 해당 매장 소스 중
  CONNECTED/PARTIAL 상태의 개수. 다른 매장과 DISCONNECTED/FAILED/CONNECTING은 제외한다.
- `posLinked`: 위 범위·상태에 POS 소스가 있는지 여부.
- `twinVersion`: 같은 사업장·해당 매장 Financial Twin의 최신 `version_no`. 없으면 null.
  공용 Twin을 매장 Twin으로 대신 반환하지 않는다.
- 실제 자료가 없으면 `0 / false / null`. DB 또는 서비스 장애는 성공 응답으로 변환하지 않는다.
- 단일 조회에서 상태를 읽고 Financial 스키마만 사용한다. Auth와 core DB를 직접 읽지 않는다.

## Gateway 공개 변환

1. JWT 사용자와 AUTH-I01의 사업장 접근 권한을 확인한다.
2. Auth 등록·목록 응답의 사업장 범위를 다시 대조하고 검증된 내부 매장 ID로 FIN-I20을 조회한다.
3. 명시적 공개 DTO로 STORE-01·02 응답을 조합한다. 내부 숫자 ID는 노출하지 않는다.
4. Auth의 입력/권한/멱등 오류는 허용된 공개 오류만 전달한다. 내부 원문 오류를 노출하지 않는다.
5. Financial 실패·잘못된 내부 응답은 503이다. 등록이 이미 완료됐을 수 있으므로
   같은 생성 키·본문으로 재시도하면 기존 매장에서 조회를 다시 수행한다.

목록의 `onboardingComplete`는 기존 계약의 `dataSourceCount > 0 && twinVersion != null`이다.
STORE-03~05 구현과 과거 Twin 변경은 이번 계약 범위에 포함하지 않는다.
