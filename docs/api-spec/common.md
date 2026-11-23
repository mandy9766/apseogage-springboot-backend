# API 공통 규약

## 1. 기본 정보

| 항목 | 내용 |
| --- | --- |
| 서비스 | 소상공인 AI 현금흐름 시뮬레이션 |
| API 유형 | REST / JSON |
| Base URL (운영) | `https://{운영-domain}/api/v1` |
| Base URL (개발) | `https://{개발-domain}/api/v1` |
| Base URL (로컬) | `http://localhost:8080/api/v1` |
| 요청 형식 | `application/json;charset=UTF-8` · 파일 업로드만 `multipart/form-data` |
| 응답 형식 | 리소스 객체 직접 반환 · 성공/실패는 HTTP status로 판단 |
| 엔드포인트 수 | 등록 122개 · 구현 검토 111개 · DEPRECATED 11개 |

**진입점** — 클라이언트는 Nginx → Gateway API만 호출합니다. Auth · Financial · Simulation · AI · Notification 서비스는 Private 영역이라 직접 호출할 수 없습니다. 서비스 경계는 고정 아키텍처 `아키텍쳐_v2.html`을 따릅니다.

```
Client → Nginx(443) → Gateway API ─┬→ Auth Service
                                 ├→ Financial Service
                                 ├→ Simulation Service
                                 ├→ AI Service
                                 └→ Notification Service
```

**URL 규칙** — 사업장에 속한 모든 업무 리소스는 `/businesses/{businessId}` 하위에 둡니다. Gateway API가 경로의 businessId에 대한 현재 사용자의 접근 권한을 검증합니다.

---

## 1.5 매장(Store) 계층

### 두 개의 단위

| 구분 | 역할 | 예 |
| --- | --- | --- |
| `businessId` | **권한 경계.** 이 사용자가 접근할 수 있는가 | 사업자등록번호 단위 |
| `storeId` | **분석 단위.** 어느 매장의 데이터인가 | 강남점 / 역삼점 |

`financial_twin`에 `UNIQUE(store_id)`가 걸려 있습니다. **Twin은 사업장이 아니라 매장마다 하나입니다.**

### store_id가 NOT NULL인 테이블

```
financial_twin    store_id NOT NULL
scenario          store_id NOT NULL
simulation_job    store_id NOT NULL
pos_daily_sales   store_id NOT NULL
```

매장이 없으면 이 4개 테이블에 아무것도 넣을 수 없습니다. **온보딩에서 매장 등록이 빠지면 그 뒤 전부 막힙니다.**

```
회원가입 → 사업장 등록 → 대표 매장 등록 → 데이터 연결·확정                         → Twin 생성 → 이용 시작
AUTH-02    BIZ-01        STORE-01         계좌: DS-07→DS-08→DS-02 / POS: POS-05→POS-06→POS-08   TWIN-01
```

### URL 규칙

> POS 순서는 설치·사업장 소유 매칭을 보완할 REVIEW 초안이다. 공식 코드 방향과 차단 조건은 [연결 흐름 검토](connection-flow-review.md)를 따른다. 계좌 소유 확인은 그대로 유지한다. Initial Sync는 최대 36개월 수집이며 화면의 12개월 표시와 다르다.

| 대상 | 경로 |
| --- | --- |
| 사업장 단위 | `/businesses/{businessId}/...` |
| **매장 단위** | `/businesses/{businessId}/stores/{storeId}/...` |
| 전역 | `/auth/...`, `/card-presets` |

**매장 단위 리소스** — Twin, 시나리오, 카드, 시뮬레이션, 결과, 거래·분류, 반복 탐지, 정산·대사, 예정 수입·지출, 파일 Import, 백테스트, POS 연결. 명세를 쓸 때 `storeId`가 빠지지 않았는지 반드시 확인하세요.

### 대표 매장

```
CREATE UNIQUE INDEX uq_store_primary_per_business
    ON core.store (business_id) WHERE is_primary;
```

사업장당 대표 매장은 하나입니다. 대표 전환(`STORE-05`)은 **기존 대표 해제와 새 지정을 한 트랜잭션에서** 처리해야 합니다. 순서가 바뀌면 `409`가 아니라 DB 제약 위반으로 `500`이 납니다.

### 매장 상태

```
PREPARING ──개업──> ACTIVE ──폐업──> CLOSED     (역방향 불가)
```

### MVP 범위

6주 MVP는 **1 사업자 + 1 매장**입니다. `STORE-01`은 2개째 매장 생성을 `409 STORE_LIMIT_EXCEEDED`로 막습니다. 화면에서만 막으면 API 직접 호출로 뚫립니다.

---

## 2. 인증 · 권한

| 항목 | 내용 |
| --- | --- |
| 방식 | `Authorization: Bearer {accessToken}` (JWT) |
| Access Token | 30분 · RS256 JWT. 세션 유효성은 Auth DB의 현재 버전 조회, 사업장 권한만 Redis TTL Cache |
| Refresh Token | 14일 · 원문 대신 해시 영속 저장 |
| 로그인 수단 | 토스 소셜 · 카카오 소셜 · 서비스 자체 이메일/비밀번호 (3종) |
| 계정 연결 | PortOne V2 본인인증의 **서버 검증** 결과와 CI 일치 + 사용자 동의 |

**Public 엔드포인트 — 8개**

| 엔드포인트 | 인증 방식 |
| --- | --- |
| `GET /health` | 없음 |
| `POST /auth/signup` · `POST /auth/login` · `POST /auth/social/login` · `POST /auth/token/refresh` · `GET /auth/email-availability` | 없음 (Body·Query로 검증) |
| `POST /auth/password-reset-requests` · `POST /auth/password-resets` | 없음. 계정 존재 여부 은닉·일회용 Token 검증 |

**권한 규칙**

- 모든 업무 데이터는 `businessId` 기준으로 격리합니다.
- 타 사업장 자원은 존재 여부를 노출하지 않기 위해 `403`이 아니라 **`404`를 우선** 반환합니다.
- 송금·대출 실행 기능은 일반 사용자와 AI에게 제공하지 않습니다.
- CI는 어떤 응답에도 포함하지 않습니다. 본인인증 완료 여부만 노출합니다.

**토큰 만료 처리 흐름**

2026-09-19 BE-040 사용자 승인 설계: Access JWT의 `sv`는 0 이상 정수인 사용자 세션 버전이다.
Gateway는 서명·만료 검증 후 **모든 보호 API 요청마다** private AUTH-I17을 호출해 활성 사용자와
현재 버전 일치를 확인한다. Redis 권한 캐시가 남아 있어도 세션 버전 검사를 생략하지 않는다.
로그아웃·전체 세션 종료·Refresh 재사용·로그인 수단 해제 시 버전을 증가시키고, 발급과 무효화는
같은 사용자 행 잠금으로 직렬화한다. 같은 초의 기존 토큰은 거절하며 무효화 후 재로그인한 토큰은 허용한다.

- `sv` 누락(구형 토큰)·버전 불일치·비활성 사용자: `401 ACCESS_TOKEN_EXPIRED`.
- `sv` 문자열·소수·음수·범위 초과: `401 UNAUTHORIZED`.
- Auth 조회 장애·잘못된 응답: `503 SERVICE_UNAVAILABLE`. 캐시로 우회 허용하지 않는다.
- 무효화 커밋 이후 수행되는 검사부터 적용한다. 이미 인증을 통과한 진행 중 요청을 취소하는 것은 아니다.
- 배포 순서: Auth DB 마이그레이션·AUTH-I17·새 토큰 발급 → Gateway 검사. 구형 Access는 아래
  기존 1회 재발급 흐름으로 전환한다. 자세한 계약은 [내부 인증 API](internal/auth.md)를 따른다.

```
① 요청 → 401 ACCESS_TOKEN_EXPIRED
② POST /auth/token/refresh (refreshToken)
③ 새 accessToken으로 원래 요청 1회 재시도
④ refreshToken도 만료면 → 로그인 화면
```

---

## 3. 공통 요청 헤더

| key | 설명 | value 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| Authorization | 액세스 토큰 | String | O (Public 제외) | `Bearer eyJhbGciOi...` |
| Content-Type | 요청 본문 형식 | String | Body 있을 때 O | `application/json` |
| X-Request-Id | 요청 추적 ID. 없으면 서버 생성 | String(UUID) | X | `9f1c3a5e-2b41-...` |
| Idempotency-Key | 중복 실행 방지. 비동기 Job 접수(202)와 자원 생성 POST에 필수 | String(UUID) | 조건부 O | `4e2b8c1a-...` |
| If-Match | 낙관적 락. 응답 `ETag` 값 사용 | String | 사업장·Twin 가정·시나리오·카드 수정 시 O | `"7"` |

**공통 응답 헤더**

| key | 설명 | 언제 |
| --- | --- | --- |
| `Location` | **생성된 리소스의 canonical URI 또는 Job 상태 조회 URL** | `201`, `202` 필수. 계정 존재 은닉이 필요한 Public `AUTH-13`만 예외 |
| `ETag` | 리소스 현재 버전 | 낙관적 락 대상 |
| `X-Request-Id` | 요청 추적 ID | 항상 |
| `Retry-After` | 재시도 권장 초 | `429`, `503`, 진행 중 조회 |

> `AUTH-13` 비밀번호 재설정 메일 요청은 계정 존재 여부와 내부 발송 Job을 숨겨야 하므로 `202`이지만 `Location`을 반환하지 않는 유일한 보안 예외다. 이 예외는 다른 비동기 API에 확대 적용하지 않는다.
>
> **`statusUrl`을 응답 Body에 넣지 않습니다.** `Location` 헤더가 그 역할입니다. 같은 정보를 두 곳에 두면 언젠가 어긋납니다.
>

---

## 4. 응답 형식

`success` 같은 래핑 필드를 두지 않습니다. **HTTP 상태 코드로 성공/실패를 판단**하고, 본문은 리소스 객체 그대로입니다.

```json
{
  "businessId": "biz_01JAV8",
  "name": "로컬카페 역삼점",
  "minimumReserveAmount": 3000000
}
```

목록만 페이지 정보로 감쌉니다. (Spring Pageable 규약)

```json
{
  "content": [{}],
  "page": { "number": 0, "size": 20, "totalElements": 132, "totalPages": 7 }
}
```

| key | 설명 | value 타입 | 기본값 | 예시 |
| --- | --- | --- | --- | --- |
| page | 페이지 번호 (0부터) | number | 0 | 0 |
| size | 페이지 크기 (최대 100) | number | 20 | 20 |
| sort | 정렬 기준 | String | 리소스별 | `occurredAt,desc` |

---

## 5. 데이터 표기 규약

| 구분 | value 타입 | 형식 | 예시 |
| --- | --- | --- | --- |
| 시각 | String | ISO-8601 offset (KST 고정) | `2026-09-05T10:23:11+09:00` |
| 날짜 | String | `yyyy-MM-dd` | `2026-09-05` |
| 금액 | number(int64) | **원 단위 정수** | `2500000` |
| 비율 | number | 소수 (0.15 = 15%) | `0.15` |
| 식별자 | String | `{접두어}_{ULID}` | `scn_01JG2` |

**식별자 접두어**

| 접두어 | 리소스 | 접두어 | 리소스 |
| --- | --- | --- | --- |
| `usr_` | 사용자 | `scn_` | 시나리오 |
| `aid_` | 로그인 수단(AuthIdentity) | `card_` | 의사결정·충격 카드 |
| `iv_` | 본인인증 | `res_` | 시뮬레이션 결과(FINAL) |
| `biz_` | 사업장 | `prv_` | 미리보기 결과(PREVIEW) |
| **`str_`** | **매장** | **`pls_`** | **POS 연결 확인 세션** |
| `ds_` | 데이터 소스 | `opt_` / `pln_` | 탐색 / Rescue Plan |
| `job_` | 비동기 Job | `eval_` | 시나리오 평가 |
| `cfe_` | 현금흐름 이벤트 | `bsl_` | 기준 미래 |
| `rp_` / `rc_` | 반복 패턴 / 반복 후보 | `alt_` | 알림 |
| `sch_` | 예정 수입·지출 | `bt_` | 백테스트 |
| `imp_` / `val_` | Import / 파일 검증 | `snp_` | Snapshot |
| `rule_` | 분류 규칙 | `stl_` / `rcn_` | 정산 건 / 대사 |
| `conv_` / `msg_` | AI 대화 / 메시지 | `sug_` | Engine 기반 개선 제안 |
| `preset_` | 카드 프리셋 | `acc_` | 외부 계좌(연결 전) |
| `av_` | 계좌 소유 확인 | `effect_` | 카드 효과 (`effectId`) |
| `txn_` | 외부 원본 거래 식별자 (**아래 예외 참조**) | `rt_` | 리프레시 토큰 저장 행 |
| `prt_` | 비밀번호 재설정 토큰 저장 행 |  |  |

`txn_`은 **예외다.** TX-01 의 `sourceId` 는 제공자가 준 원본 거래 ID 를 그대로 내며
`{접두어}_{ULID}` 형식을 따르지 않는다 — `source_record` 에 `public_id` 컬럼이 없어서다.
우리가 발급한 식별자가 아니므로 이 값으로 API 를 다시 호출하지 않는다. 원본이 없는 이벤트에서는
`null` 이다. 공개 식별자로의 전환은 값의 성격이 바뀌는 의미 변경이라 별도 전환 계약에서 다룬다
([TX 저장 계약 5절](endpoints/tx.md)).

`rt_`·`prt_`는 Auth 저장 행을 지목하는 식별자이며 클라이언트에 보내는 비밀 토큰 원문이 아니다.
`effect_`는 저장 카드 효과의 기존 식별자를 유지한다. 같은 논리 효과의 버전 복사에서 ID를
유지하는 범위는 CARD 계약과 저장 제약을 따른다.

구현된 `PublicId.Prefix` 레지스트리는 Auth·Financial·Gateway·Notification·Simulation에
동일하게 보관하며, 변경 시 다섯 복제본을 함께 갱신한다. `validate-ai-contract-parity.cjs`가
패키지를 정규화해 일치를 검사한다(S15P21A308-423 / NFR-026). 이 규약 표의 미구현 리소스를
이번 동기화만으로 구현 완료로 간주하지 않는다.

---

## 5.5 카드 실행 월 계약

카드의 실행 시점은 `startAt`·`endAt` 연속 기간으로 표현하지 않는다. 다음 공통 구조를 사용한다.

| 필드 | 의미 | 규칙 |
| --- | --- | --- |
| `scheduleMode` | `USER_SELECTED` 또는 `AUTO_PLACED` | 카드마다 필수 |
| `executionMonths` | 확정 실행 월 배열 | `YYYY-MM`, 1개 이상, 중복 금지, 비연속 허용 |
| `allowedMonths` | 자동 배치 허용 월 배열 | `AUTO_PLACED`에서 필수, 비연속 허용 |
| `locked` | 자동 이동 금지 | true이면 확정 실행 월을 탐색에서 변경하지 않음 |
| 효과 상대 시점 | 각 실행 월 기준 효과 시작·지속 규칙 | `startOffsetMonths`, `durationMonths`, `recurrence` 사용 |

```json
{
  "scheduleMode": "USER_SELECTED",
  "executionMonths": ["2026-10", "2026-12", "2027-02"],
  "allowedMonths": [],
  "locked": false
}
```

서버는 배열을 정렬할 수 있지만 사용자가 선택하지 않은 중간 월을 채우면 안 된다. `AUTO_PLACED` 결과 역시 사용자가 승인한 ScenarioVersion에 `executionMonths`로 고정한다.

## 5.6 시나리오 재평가 계약

기본 예상·공헌이익·나비효과의 단위·비용 연동·원본 버전·결과 해상도는 [계산 보완 계약](financial-calculation.md)도 확인한다. 새 필드 이행은 REVIEW이며 기존 필드를 다른 의미로 조용히 재사용하지 않는다.

- 신규 확정 Twin 데이터가 반영되면 `ACTIVE` 계획만 자동 재평가한다.
- `SAVED` 계획은 저장 당시 결과를 보존하고, 사용자가 히스토리를 열거나 재계산을 요청할 때 `RES-04`로 최신 결과를 생성한다.
- `SCN-01` 목록 조회는 재평가 Job을 만들지 않는다. `stale`과 기존 최신 결과만 반환한다.
- SAVED 재평가 멱등 기준은 최소 `scenarioId + scenarioVersion + twinVersion + engineVersion`을 포함한다.
- 저장 당시 결과(`SAVED_SNAPSHOT`)와 최신 재평가(`LATEST_REEVALUATION`)는 별도 참조로 유지한다.

---

## 6. 명세서 읽는 법 — `필수` 열

Request와 Response 표 모두 **`필수` 열 하나만** 씁니다. 의미가 양쪽에서 동일합니다.

| 표기 | Request에서 | Response에서 |
| --- | --- | --- |
| `O` | 반드시 보내야 함 | 서버가 항상 채워서 내려줌 |
| `X` | 안 보내도 됨 | 없거나 `null`일 수 있음 |
| `△` | 조건부 필수 (괄호 안 조건 참조) | - |

`△` 표기 예시

- `△ (excluded=true일 때 O)` — 다른 필드 값에 따라 필수
- `△ (recurrence 전달 시 O)` — 상위 객체를 보낼 때만 필수
- `△ (셋 중 최소 하나 필수)` — PATCH에서 변경할 필드를 하나도 안 보내면 400

> `X`가 많은 건 정상입니다. 응답 필드 대부분은 서버가 항상 채우는 값이라 `O`이고, `X`는 "아직 발생하지 않은 이벤트", "선택 입력값", "조건부 존재" 같은 이유가 있는 필드에만 붙습니다.
>

---

## 7. HTTP 상태 코드 사용 기준

| 코드 | 사용 상황 |
| --- | --- |
| `200` | 조회·수정 성공, 계산 결과 반환 (**해 없음 포함**) |
| `201` | 생성 성공 (`Location` 헤더 필수) |
| `202` | 비동기 작업 접수 |
| `204` | 삭제·읽음 처리 등 본문 없는 성공 |
| `400` | 형식·타입 오류, 필수 파라미터·일반 입력 헤더 누락 (인증·내부 문맥 헤더 제외) |
| `401` | 토큰 없음·만료 |
| `403` | 권한 없는 기능 |
| `404` | 자원 없음 (타 사업장 포함) |
| `409` | 버전 충돌, 중복 업로드, 상태 충돌 |
| `422` | 형식은 맞으나 업무 규칙 위반 |
| `429` | Rate limit 초과 |
| `500` / `502` / `503` | 서버 오류 / 외부 연동 이상 / 일시 중단 |

**`400`과 `422` 구분** — 요청을 파싱조차 못 하면 `400`, 파싱은 됐지만 업무 규칙상 실행할 수 없으면 `422`입니다.

**필수 헤더 누락** — `Idempotency-Key` 같은 일반 입력 헤더를 필수로 선언한 API에서
헤더가 빠지면 `400 VALIDATION_ERROR`를 반환합니다. Controller의
`MissingRequestHeaderException`도 같은 공통 오류로 변환하며 500으로 처리하지 않습니다.
인증 헤더와 내부 문맥 헤더는 별도 인증 검증을 유지합니다. 인증 실패는 기존
`401` 정책, 내부 문맥 누락·형식 오류는 §13.4를 따릅니다.

**`200`으로 처리하는 "실패"** — 조건을 만족하는 개선안이 없는 경우는 정상 계산 결과이므로 `4xx`가 아니라 `200` + `feasible: false`로 반환합니다. 임의 대안을 만들지 않는 것이 업무 규칙(BR-014)이기 때문입니다.

```json
{
  "feasible": false,
  "plans": [],
  "conflicts": [{ "constraints": ["채용일 10월 고정", "신규 대출 제외"], "reason": "동시에 만족하는 조합이 없습니다." }],
  "minimumRelaxations": [{ "constraint": "장비 연기 한도", "suggestedValue": "3개월", "expectedEffect": "최저 잔액 +1,240,000원" }]
}
```

---

## 8. 에러

### 8.1 공통 에러 응답 Body

모든 에러는 이 구조 하나만 씁니다. **클라이언트는 `message`가 아니라 `code`로 분기**합니다.

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 422,
  "code": "INCOMPLETE_CARD_EXISTS",
  "message": "필수값이 입력되지 않은 카드가 있어 실행할 수 없습니다.",
  "details": [{ "field": "monthlySalary", "reason": "필수값 누락", "value": null }],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

| key | 설명 | value 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| timestamp | 발생 시각 | String | O | `2026-09-05T10:23:11+09:00` |
| status | HTTP status | number | O | 422 |
| code | 분기용 오류 코드 | String | O | `INCOMPLETE_CARD_EXISTS` |
| message | 사용자에게 그대로 노출 가능한 문구 | String | O | `필수값이 입력되지 않은...` |
| details | 필드 단위 오류. 없으면 빈 배열 | Array | O | `[{}]` |
| requestId | 로그 추적 ID | String | O | `9f1c3a5e-...` |

> 오류 코드는 한 번 쓰면 다른 의미로 재사용하지 않습니다. 새 조건이 생기면 새 코드를 추가합니다.
>

### 8.2 공통 에러 코드

개별 API의 Status 표에서는 이 코드를 반복하지 않습니다.

| status | code | 상황 | 클라이언트 처리 |
| --- | --- | --- | --- |
| 400 | `VALIDATION_ERROR` | 형식·타입 오류, 필수 파라미터·일반 입력 헤더 누락 | `details` 필드별 사유 표시 |
| 401 | `UNAUTHORIZED` | 토큰 없음 | 로그인 화면 |
| 401 | `ACCESS_TOKEN_EXPIRED` | 토큰 만료 | 재발급 후 1회 재시도 |
| 403 | `FORBIDDEN_BUSINESS` | 권한 없음 | 홈으로 이동 |
| 403 | `IDENTITY_VERIFICATION_REQUIRED` | 로그인은 했으나 본인인증(CI) 전. `/auth/**` 밖 사업 데이터 API 에만 난다 | 재발급 후 1회 재시도 (방금 인증한 토큰·배포 전 토큰이 풀린다). 여전히 403 이면 본인인증 화면 |
| 404 | `RESOURCE_NOT_FOUND` | 자원 없음 | 목록 새로고침 |
| 409 | `VERSION_CONFLICT` | `If-Match` 불일치 | 최신 조회 후 재시도 |
| 429 | `RATE_LIMITED` | 요청 과다 | `Retry-After` 후 재시도 |
| 500 | `INTERNAL_ERROR` | 서버 오류 | `requestId` 안내 |
| 503 | `SERVICE_UNAVAILABLE` | 일시 중단 | 재시도 |

일반 필수 헤더 누락 시 `details`는
`[{"field":"Idempotency-Key","reason":"필수값 누락","value":null}]`처럼 반환합니다.
헤더 값이나 예외 원문을 노출하지 않으며, 응답 `X-Request-Id`와 본문 `requestId`는 같습니다.

### 8.3 인증 · 계정 연결 에러

| status | code | 상황 |
| --- | --- | --- |
| 401 | `INVALID_CREDENTIALS` | 이메일 로그인 실패. 이메일·비밀번호 중 무엇이 틀렸는지 구분하지 않음 |
| 401 | `SOCIAL_AUTH_FAILED` | 소셜 인가 코드 만료·위조. 사용자가 다시 시도하면 풀린다 (`AUTH-04`) |
| 502 | `SOCIAL_PROVIDER_UNAVAILABLE` | 소셜 제공자 장애·타임아웃·미연동. **내부 세션을 임의 생성하지 않고** 다른 로그인 방식 또는 재시도 안내 (`AUTH-04`) |
| 409 | `EMAIL_ALREADY_EXISTS` | 이미 가입된 이메일. 새 계정을 만들지 않고 기존 로그인 또는 계정 연결 안내 |
| 422 | `VERIFICATION_FAILED` | 본인인증 실패·취소·만료, 또는 인증사가 CI 를 주지 않음. 계정을 연결하지 않고 기존 로그인 상태 유지 |
| 404 | `VERIFICATION_NOT_FOUND` | 본인인증 식별자가 없거나·만료됐거나·**남의 것**. 셋을 구분하지 않는다 — 구분하면 식별자 존재를 알려준다 (`AUTH-09`) |
| 409 | `VERIFICATION_NOT_COMPLETED` | 사용자가 아직 인증 창을 마치지 않음. 다시 시도 (`AUTH-09`) |
| 502 | `PORTONE_UNAVAILABLE` | PortOne 장애·타임아웃·미설정. **계정을 연결하지 않고** 기존 로그인 유지 (`AUTH-08`·`09`) |
| 409 | `CI_MISMATCH` | CI 불일치. 자동 병합하지 않고 별도 계정임을 안내 |
| 409 | `LAST_IDENTITY_NOT_REMOVABLE` | 마지막 로그인 수단은 해제 불가 |
| 401 | `REAUTH_REQUIRED` | 민감 변경 전 재인증 필요 |
| 401 | `EXTERNAL_TOKEN_EXPIRED` | 외부 API Access Token 만료·폐기. Cache 삭제 후 재인가 필요 |
| 401 | `REFRESH_TOKEN_EXPIRED` | Refresh Token 만료(14일). 재로그인 필요 (`AUTH-05`) |
| 401 | `REFRESH_TOKEN_INVALID` | 위조·폐기된 Refresh Token. 이미 재발급에 쓴 Token 재사용도 포함 (`AUTH-05`) |
| 410 | `RESET_TOKEN_EXPIRED` | 비밀번호 재설정 Token 만료(30분). **존재하지 않는 Token도 같은 코드로 답해** 유효한 Token을 찾을 수 없게 한다 (`AUTH-14`) |
| 409 | `RESET_TOKEN_ALREADY_USED` | 이미 사용했거나 재발급으로 폐기된 재설정 Token (`AUTH-14`) |

### 8.4 주요 업무 에러 코드

| status | code | 상황 |
| --- | --- | --- |
| 409 | `TWIN_NOT_READY` | Twin 생성 전에 계산 요청 |
| 409 | `IDEMPOTENCY_KEY_REUSED` | 같은 Idempotency-Key를 다른 요청 내용에 재사용 |
| 409 | `PLANNED_CASHFLOW_REFERENCED` | 과거 Twin·감사 이력이 참조하는 사용자 예정 항목 삭제 제한. 원본과 과거 분석은 보존하고 TX-02 분석 제외를 안내 (S15P21A308-250 사용자 승인) |
| 404 | `ALERT_NOT_FOUND` | 선택 사업장·현재 사용자에게 없는 알림. 타 사용자/사업장의 존재 여부도 공개하지 않음 (ALT-02·03, S15P21A308-411 / BE-045 선행 계약) |
| 422 | `IMPORT_NO_VALID_ROWS` | IMP-02 실행할 정상 행이 없음. BE-009 사용자 승인 저장·완료 계약에 따라 구현. Job/Outbox를 생성하지 않음 |
| 409 | `SCENARIO_DRAFT_LIMIT_EXCEEDED` | 시나리오 초안 6개 초과 |
| 409 | `SIMULATION_ALREADY_RUNNING` | 동일 시나리오 중복 실행 |
| 409 | `DUPLICATE_IMPORT` | 동일 파일 재업로드 |
| 409 | `SEED_SOURCE_NOT_COLLECTED` | 시연 정산 불러오기 — 은행 수집의 시드 근거가 아직 없음. 은행 수집 뒤 재시도 |
| 422 | `INCOMPLETE_CARD_EXISTS` | 필수값 미확정 카드 존재 |
| 422 | `CARD_LOCKED` | 잠긴 카드 이동·변경 시도 |
| 422 | `SEARCH_SPACE_TOO_LARGE` | 탐색 조합 상한 초과 |
| 422 | `FILE_COLUMN_MISSING` | 업로드 파일 필수 열 누락 |
| 422 | `PREVIEW_RESULT_NOT_SAVABLE` | 미리보기 결과로 저장 시도 |
| 503 | `ENGINE_UNAVAILABLE` | 계산을 수행할 수 없음 — Twin 조회 실패·Engine 실행 실패 (CARD-08). 공통 `SERVICE_UNAVAILABLE`과 나눠 쓴다 — 화면은 미리보기 그래프를 직전 값으로 유지한다 |
| 503 | `AI_UNAVAILABLE` | AI 장애. **직접 카드 편집 경로는 유지** |
| 422 | `AI_CAPABILITY_UNAVAILABLE` | 질문에 필요한 데이터가 없거나 연결·허용되지 않음 |
| 429 | `AI_RATE_LIMITED` | AI 질의응답 사용량 제한. `Retry-After` 후 재시도 |
| 422 | `INVALID_EXECUTION_MONTHS` | 확정 실행 월 중복·회차 겹침·허용 월 위반 (계산 기간 밖 효과는 오류가 아니다 — BR-047 · OQ-062). 일정 미정 초안은 INCOMPLETE로 보존하고 실행 시 `INCOMPLETE_CARD_EXISTS`로 안내 |
| 422 | `LEGACY_CARD_RECONFIRMATION_REQUIRED` | 구형 카드의 유형·분모·기간을 현재 정책으로 복원할 수 없음. [v6 §5](prototype-v6.md#5-오류동시성이행)에 따라 사용자 재확인 |
| 409 | `BANK_ACCOUNT_VERIFICATION_ALREADY_USED` | 연결에 사용한 계좌 소유 확인 ID를 다시 사용 |
| 409 | `DATA_SOURCE_NOT_RECONNECTABLE` | 같은 사업장·매장 범위의 재연결 대상이 실패·연결 해제 상태가 아니거나 기존 소스의 유형·adapterMode·provider·외부 자원과 새 자격 증명이 일치하지 않음 |
| 410 | `BANK_ACCOUNT_VERIFICATION_EXPIRED` | 계좌 소유 확인 또는 연결 사용 기한 만료 |
| 422 | `BANK_ACCOUNT_NOT_VERIFIED` | 계좌 소유 확인을 완료하지 않고 연결·재연결 시도 |
| 422 | `BANK_ACCOUNT_VERIFICATION_FAILED` | 계좌 소유 확인 값 불일치 |
| 429 | `BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED` | 계좌 소유 확인 허용 시도 횟수 초과 |
| 502 | `EXTERNAL_PROVIDER_UNAVAILABLE` | 외부 금융·POS 제공자 일시 장애 |
| 422 | `INSUFFICIENT_DATA_PERIOD` | BT-01 12개월 미만 데이터로 백테스트 요청. Job·Outbox를 생성하지 않음 |
| 404 | `BACKTEST_NOT_FOUND` | BT-02 조회 대상 백테스트가 없거나 타 사업장 자원 |
| 409 | `BACKTEST_NOT_COMPLETED` | BT-02를 `SUCCEEDED` 아닌 상태에서 조회. 상태·실패 원인은 JOB-01에서 확인 |

### 8.5 매장 · POS 연결 확인

`ErrorCode` enum 등록이 필요합니다.

| status | code | message |
| --- | --- | --- |
| 409 | `STORE_LIMIT_EXCEEDED` | 6주 MVP에서는 매장을 하나만 등록할 수 있습니다. |
| 409 | `STORE_ALREADY_PRIMARY` | 이미 대표 매장입니다. |
| 422 | `STORE_STATUS_INVALID_TRANSITION` | 폐업한 매장은 다시 열 수 없습니다. |
| 409 | `STORE_HAS_ACTIVE_RESOURCES` | 진행 중인 시나리오가 있어 폐업 처리할 수 없습니다. |
| 409 | `POS_LINK_SESSION_ALREADY_ACTIVE` | 확인 중인 POS 연결 후보가 있습니다. |
| 409 | `POS_ALREADY_CONNECTED` | 동일 POS가 이미 연결되어 있습니다. |
| 409 | `POS_LINK_SESSION_ALREADY_COMPLETED` | 이미 연결이 완료되어 취소할 수 없습니다. |
| 409 | `POS_BUSINESS_SNAPSHOT_CHANGED` | 확인한 사업장 정보가 변경되었습니다. 최신 정보를 다시 확인해 주세요. |
| 410 | `POS_LINK_SESSION_EXPIRED` | 사업장 정보 확인 시간이 만료되었습니다. 서비스 코드를 다시 입력해 주세요. |
| 410 | `POS_LINK_SESSION_CANCELLED` | 취소된 POS 연결 후보입니다. |
| 422 | `POS_SERVICE_CODE_INVALID` | POS 서비스 코드를 확인할 수 없습니다. |
| 422 | `POS_SERVICE_CODE_EXPIRED` | POS 서비스 코드가 만료되었습니다. 새 코드를 발급해 주세요. |
| 422 | `POS_BUSINESS_INFO_UNAVAILABLE` | 연결 전에 확인할 사업장 정보를 가져올 수 없습니다. |
| 409 | `POS_RECONNECT_REQUIRES_CONFIRMATION` | POS는 새 연결 확인 세션에서 사업장 정보를 다시 확인해야 합니다. |

---

## 9. 비동기 처리 (202 + Job 폴링)

동기화 · 파일 Import · Twin 생성 · Simulation · 탐색 · 재평가 · 백테스트 · AI 답변 생성에 적용합니다.

```
POST .../stores/{storeId}/simulations
→ 202 { jobId }  ·  Location: /api/v1/businesses/{bizId}/jobs/{jobId}
GET  .../jobs/{jobId}             → 200 { status: "RUNNING", progress: 45 }   ← 2초 간격
GET  .../jobs/{jobId}             → 200 { status: "SUCCEEDED", resultRef }
GET  .../simulation-results/{id}  → 200 결과
```

| 규칙 | 내용 |
| --- | --- |
| 접수 성공 경계 | Simulation 서비스의 장기 Job(`SIMULATION`·`OPTIMIZATION`·`REEVALUATION`·`BACKTEST`)은 영속 Job·요청 해시·Outbox를 같은 DB 트랜잭션으로 commit한 뒤에만 Gateway가 최초 `202`를 반환. DB commit 미확인 시 성공 응답·`jobId` 반환 금지 |
| 중복 요청 | 사업장·연산 범위·Idempotency-Key가 같으면 요청 해시를 검사해 기존 Job을 200으로 반환. 다른 본문은 409 IDEMPOTENCY_KEY_REUSED |
| 키가 다른 중복 요청 | Simulation 서비스 장기 Job은 키가 달라도 `(businessId, operationScope, requestHash)`가 같은 `QUEUED`·`RUNNING` Job이 있으면 새 Job을 만들지 않고 그 키를 기존 canonical Job에 매핑해 200 `reused=true`로 반환. 최종 상태 이후의 새 키는 새 실행 (FR-JOB-006) |
| 새로고침 복원 | `GET .../jobs?status=QUEUED,RUNNING`으로 진행 중 Job 복원 |
| 실행 중 데이터 변경 | 시작 시점 버전으로 완료하고 `staleTwin: true`로 재실행 안내 |
| 실패 재시도 | `retryable: true`인 Job만 `/retry` 호출 가능. 중복 거래를 만들지 않음 |
| Job 조회 | 권한이 확인된 영속 접수 기록이 있을 때만 QUEUED를 반환한다. 접수 성공 전에는 공개 `jobId`가 없으며 임의/타 사업장 ID는 404 (FR-JOB-004, NFR-007) |
| Kafka 발행 장애 | DB commit 후 Outbox가 남아 있으면 접수 Job은 유지하고 발행을 재시도. Gateway가 Kafka 발행 성공을 기다리거나 직접 발행하지 않음 |

> 편집기 미리보기(CARD-06·08)와 저장 전 영향 요약(CARD-09)은 동기 처리합니다. 계산 미리보기는 `resultKind: "PREVIEW"`이며 저장·비교·알림 판정에는 쓰지 않습니다. CARD-09의 AI 설명은 확정 계산 결과가 아닙니다.
>

---

## 10. 공통 Enum

아래 값은 **화면 · API · DB가 최종적으로 맞춰야 하는 목표 문자열**입니다. API가 `REVIEW`이거나 ERD·Migration 미반영 항목이면 현재 DB 적용이 끝났다고 가정하지 않습니다.

| 구분 | 값 |
| --- | --- |
| 현금흐름 상태 | `OBSERVED`(실제) \| `EXPECTED`(정산 예정) \| `PLANNED`(사용자 예정) \| `SCENARIO`(가정) |
| 데이터 소스 상태 | `CONNECTING` \| `CONNECTED` \| `PARTIAL` \| `FAILED` \| `DISCONNECTED` |
| Job 상태 | `QUEUED` \| `RUNNING` \| `SUCCEEDED` \| `FAILED` \| `CANCELLED` |
| Job 유형 | `INITIAL_SYNC` \| `INCREMENTAL_SYNC` \| `IMPORT` \| `TWIN_BUILD` \| `SIMULATION` \| `OPTIMIZATION` \| `LIMIT_ANALYSIS` \| `REEVALUATION` \| `BACKTEST` \| `AI_CFO` |
| Simulation 서비스 Operation Scope | `SIMULATION` \| `OPTIMIZATION` \| `REEVALUATION` \| `BACKTEST` |
| Job 결과 유형 | `SIMULATION_RESULT` \| `OPTIMIZATION` \| `IMPORT` \| `TWIN` \| `LIMIT_ANALYSIS` \| `BACKTEST` \| `AI_CFO` |
| AI 근거 유형 | `STORE` \| `PLAN` \| `EXTERNAL` |
| AI Capability 상태 | `AVAILABLE` \| `DEGRADED` \| `UNAVAILABLE` \| `DISABLED_BY_USER` |
| AI Capability 비가용 사유 | `EXTERNAL_SOURCE_CONSENT_REQUIRED` \| `CAPABILITY_NOT_INTEGRATED` \| `NO_DATA_AVAILABLE` \| `DATA_SOURCE_DISCONNECTED` \| `DATA_STALE` \| `EXTERNAL_PROVIDER_UNAVAILABLE` |
| 시나리오 상태 | `DRAFT` \| `SAVED` \| `ACTIVE` \| `ARCHIVED` |
| 카드 실행 방식 | `USER_SELECTED` \| `AUTO_PLACED` |
| 시나리오 평가 종류 | `SAVED_SNAPSHOT` \| `LATEST_REEVALUATION` |
| 반복 후보 상태 | `DETECTED` \| `CONFIRMED` \| `MODIFIED` \| `EXCLUDED` |
| 결과 종류 | `PREVIEW` \| `FINAL` \| `REEVALUATED` \| `BACKTEST` |
| 알림 심각도 | `INFO` \| `WARNING` \| `CRITICAL` |
| 로그인 제공자 | `LOCAL` \| `TOSS` \| `KAKAO` |
| 로그인 수단 상태 | `ACTIVE` \| `UNLINKED` |
| 본인인증 상태 | `READY` \| `VERIFIED` \| `FAILED` \| `EXPIRED` |
| **매장 상태** | `PREPARING` \| `ACTIVE` \| `CLOSED` |
| **계좌 소유 확인 상태** | `PENDING` \| `VERIFIED` \| `FAILED` \| `EXPIRED` (일회 소비는 별도 `usedAt`) |
| **POS 연결 유형** | `NEW` \| `RECONNECT` |
| **POS 연결 확인 세션 상태** | `AWAITING_CONFIRMATION` \| `COMPLETED` \| `EXPIRED` \| `CANCELLED` |

> 계좌 소유 확인과 POS 연결 확인 관련 값은 현재 `REVIEW` 계약이다. 검토용 ERD에는 반영했고 Backend·운영 Migration은 미반영 상태다. API 담당자와 ERD 담당자가 이름·제약을 합의해 `READY`로 전환한 뒤 화면·API·DB에 함께 적용한다.

**시나리오 상태 전이** — 사업장에 `ACTIVE`는 최대 1개만 존재합니다.

```
DRAFT ──저장──> SAVED ──활성 선택──> ACTIVE ──새 활성 선택──> SAVED
                  │                                  │
                  └──────── 보관 ────────> ARCHIVED <─┘
```

---

## 11. 구현 시 반드시 지킬 것

요구사항 정의서의 핵심 업무 규칙 중 **API 응답에 직접 드러나는 것**만 뽑았습니다.

| No | 규칙 | 근거 |
| --- | --- | --- |
| 1 | 금융 숫자의 최종 기준은 Simulation Engine·허용된 조회 Tool. AI `metrics[].value`는 표시용 Snapshot으로만 반환하고 반드시 결과 ID와 sourceId를 참조하며 별도 정본으로 사용하지 않음 | BR-013 |
| 2 | 모든 금액은 원 단위 정수. 소수점·문자열 금액 금지 | FR-NORM-003 |
| 3 | **Cash Gap(잔액 0원 미만)과 최소 유지 잔액 위반은 다른 상태.** `firstCashGapAt` / `firstReserveBreachAt`를 끝까지 분리 | BR-005, BR-006 |
| 4 | 양수 잔액을 "부족"으로 표시하지 않음 | FR-RES-014 |
| 5 | POS 매출을 계좌 현금 유입으로 합산하지 않음 | BR-001 |
| 6 | `PREVIEW` 결과는 저장·비교·알림 판정에 사용 불가 | BR-016 |
| 7 | 이메일·이름·전화번호 일치만으로 계정을 자동 병합하지 않음. CI 일치 + 사용자 동의 모두 필요 | BR-025, BR-026 |
| 8 | 유효 대안이 없으면 임의 Rescue Plan을 생성하지 않고 불가능 사유를 반환 | BR-014 |
| 9 | 계좌번호는 항상 마스킹. 외부 토큰·비밀번호 원문은 응답·로그 어디에도 남기지 않음 | NFR-006, NFR-008 |
| 10 | CI는 어떤 응답에도 노출하지 않음 | NFR-032 |

---

## 12. 성능 · 용량 목표

| 대상 | 목표 | 제한 |
| --- | --- | --- |
| 일반 조회 API | P95 2초 이내 | 사용자당 120 req/min |
| Simulation | 후보 1,000개 이하 10초 이내 | 사업장당 10 req/min |
| Import | 10,000행 이하 30초 이내 | 파일 20MB |
| AI 설명·질의응답 | 15초 타임아웃 | 사업장당 20 req/min |

---

## 13. 내부 호출 규약 (Internal REST)

> 결정: 2026-09-09 · `OQ-012`(계약 위치) · `OQ-013`(문맥 전달) `RESOLVED`
>
> 계약 목록은 [`internal/README.md`](internal/README.md)에 있다. 이 절은 **그 계약들이 공통으로 지키는 규칙**이다.

### 13.1 경로와 노출

| 항목 | 규약 |
|---|---|
| 경로 | `/internal/...` (`ApiPaths.INTERNAL`) |
| 버전 | **붙이지 않는다.** 소비자가 같은 저장소 안에 있어 함께 배포된다 |
| Nginx | **라우팅하지 않는다.** `/api/v1`만 Gateway로 보낸다 |
| Compose | 내부 서비스에 `ports:`를 **선언하지 않는다.** 현재 prod에서 포트를 여는 것은 Nginx(80/443)뿐이다 |

`NFR-009`·`NFR-010`이 내부 서비스를 private으로 요구하고, 배포가 그것을 실제로 강제한다.

### 13.2 사용자·사업장 문맥 전달

2026-09-19 S15P21A308-289 / BE-041 승인 예외: 사용자 없는 자동 재평가 Worker는
[FIN-I01 시스템 전용 읽기](internal/financial.md)의 별도 경로·서비스 자격증명을 사용한다.
기존 사용자 문맥 헤더를 생략할 수 있는 일반 예외가 아니다. 시스템 읽기는 지정된 사업장·매장·고정
Twin 조회만 허용하며, 사용자/제공자 키 재사용·임의 사용자 ID·공개 Gateway 노출은 금지한다.

**Gateway가 Ownership을 판정하고, 그 결과를 헤더로 넘긴다.** 도메인 서비스는 그 값을 신뢰한다.

| 헤더 | 필수 | 내용 |
|---|---|---|
| `X-User-Id` | O | 판정된 사용자 ID (내부 숫자 ID) |
| `X-Business-Id` | 사업장 범위 호출에 O | 판정된 사업장 ID |
| `X-Business-Public-Id` | Gateway→Financial 금융 계좌 연결 경로에 O | Auth 권한 결과의 공개 사업장 ID; 사용자 헤더를 복사하지 않음 |
| `X-Store-Id` | 매장 범위 호출에 O | 판정된 매장 ID |
| `X-Request-Id` | O | 요청 추적 ID. **호출 체인 전체에서 같은 값을 쓴다** |
| `X-Internal-Caller` | O | 호출한 서비스 이름 (`gateway` / `simulation` / `financial` / `notification`) |

2026-09-18 BE-004 승인: Gateway는 DS 및 수집 Job 경로에 검증된 숫자·공개 사업장 ID를 전달한다. Financial은 SSAFY 계좌 조회·인증 시작·신규 연결에서 공개 ID를 필수 검증하고, 확인·재연결에서도 전달된 바인딩의 충돌을 거절한다. MOCK 내부 호출의 기존 선택적 헤더 계약은 유지한다. 수집 Worker는 영속 바인딩을 사용한다. 이 바인딩은 제공자 계정 식별용이며 Auth 권한 사본이 아니다.

**JWT를 그대로 전달하지 않는다.** Gateway가 로컬 검증(RS256 공개키)을 하는 이점이 사라지고 인증이 이중화된다.

#### 신뢰 경계는 네트워크 격리다

이 헤더를 위조하려면 **먼저 docker 네트워크 안에 들어와야 한다.** 그 지점이면 PostgreSQL에도 직접 닿으므로, 서명 토큰을 추가해도 신뢰 경계가 실질적으로 바뀌지 않는다. 대신 오설정 시 전면 `401`이 되는 실패 모드가 생긴다.

**따라서 서명 토큰·공유 키를 쓰지 않는다.** 대신 아래 두 조건이 반드시 유지돼야 한다.

1. 내부 서비스는 **공개 포트를 갖지 않는다** (§13.1)
2. 도메인 서비스는 **필수 헤더가 없으면 거절한다** (fail-closed, §13.4)

#### 승급 조건 — 이 중 하나라도 생기면 서명 토큰으로 바꾼다

- 내부 서비스가 서로 다른 호스트·서브넷으로 흩어진다 (수평 확장으로 EC2가 늘어날 때)
- 내부 서비스가 공개 포트를 갖게 된다
- 팀 외부 시스템이 `/internal`을 부르게 된다

이때의 방식은 Gateway가 `(userId, businessId, storeId, 만료)`를 서명한 짧은 수명의 토큰을 발급하고, 도메인 서비스가 공개키로 검증하는 것이다. **지금 만들지 않는다** — 위 조건이 생기기 전에는 복잡도만 늘린다.

### 13.3 문맥 없는 호출

Gateway → Auth의 권한 캐시 채우기처럼 **사용자 문맥 자체가 조회 대상**인 호출이 있다. 그때는 `X-Business-Id`·`X-Store-Id`를 넣지 않고, 요청 본문·경로에 대상을 담는다. `X-Request-Id`·`X-Internal-Caller`는 여전히 필수다.

### 13.4 오류 형식

**공개 API와 같은 형식을 쓴다** (§8). 코드도 같은 `ErrorCode`를 쓴다 — 내부 전용 코드를 따로 만들지 않는다.

```json
{ "code": "RESOURCE_NOT_FOUND", "message": "요청하신 정보를 찾을 수 없습니다." }
```

내부 호출에만 적용되는 판정:

| HTTP | code | 조건 |
|---|---|---|
| `401` | `UNAUTHORIZED` | §13.2·§13.3의 해당 호출에 필수인 인증·내부 문맥 헤더 누락 또는 형식 오류. **fail-closed** |
| `404` | `RESOURCE_NOT_FOUND` | 대상이 없거나 그 사업장 소유가 아님 |

**`403`을 쓰지 않는다.** 남의 사업장 자원은 `404`다 — `403`은 "그 자원이 존재한다"를 알려준다 (§7과 같은 이유).

위 `401` 규칙은 일반 입력 헤더까지 포함한다는 뜻이 아닙니다. 예를 들어 해당 API에
필수인 `Idempotency-Key` 누락은 §7·§8의 `400 VALIDATION_ERROR`입니다.
인증·내부 문맥 헤더 검증을 일반 `@RequestHeader` 입력 오류 처리로 대체하지 않습니다.

호출자는 내부 오류를 **사용자에게 그대로 전달하지 않는다.** 무엇을 부르다 실패했는지가 응답에 드러나면 내부 구조가 노출된다.

### 13.5 타임아웃과 예산

**호출자가 타임아웃을 정한다.** 제공자가 정하면 소비자의 응답 예산을 지킬 수 없다.

| 호출 | 상한 | 근거 |
|---|---|---|
| Gateway → Auth (권한·세션 상태) | 각 조회 1초 | AUTH-I17은 매 보호 요청, AUTH-I01은 권한 캐시 miss 시 추가 조회 |
| Gateway → Notification (ALT-01~06) | 2초 | 알림 영역의 전체 호출 예산. GET 재시도 최대 1회를 포함 (`NOTI-I01~03`, S15P21A308-411 / BE-045) |
| Simulation → Financial (Twin) | 3초 | `AI-11` 40초 예산 안의 조회 단계 |
| 소유 서비스 → AI Service | 20초 | `AI-11`·`AI-15`의 LLM 단계 |

Nginx `proxy_read_timeout 60s`가 전체 상한이다. **서버가 Nginx보다 먼저 끊는다.**

타임아웃 시 호출자의 처리:

| 경계 | 처리 |
|---|---|
| Gateway → Auth | **fail-closed.** AUTH-I17 장애는 `503 SERVICE_UNAVAILABLE`. Redis 권한 캐시가 정상이어도 세션 확인을 건너뛰지 않는다 |
| Gateway → Notification | `503 SERVICE_UNAVAILABLE`. 프론트는 알림 영역의 오류·재시도와 나머지 렌더링을 분리. 빈 목록 `200`/읽음 성공으로 대체 금지 ([내부 계약](internal/notification.md)) |
| Simulation → Financial | 해당 조회 기능만 `UNAVAILABLE`. 나머지 답변은 계속 만든다 |
| → AI Service | `200` + `UNAVAILABLE`. **AI 장애가 화면을 막지 않는다** (`FR-AI-013`, `OQ-016`) |

### 13.6 재시도

**멱등한 조회만 재시도한다.** 최대 1회, 즉시.

Kafka 소비 경로에는 재시도를 두지 않는다 — 그쪽은 Consumer의 Retry/DLT가 담당한다 ([`event-contract.md`](../event-contract.md)).

### 13.7 Base URL

환경변수로 주입한다. 기존 `AUTH_INTERNAL_BASE_URL` 패턴을 따른다.

```
AUTH_INTERNAL_BASE_URL=http://auth-service:8084
FINANCIAL_INTERNAL_BASE_URL=http://financial-service:8081
NOTIFICATION_INTERNAL_BASE_URL=http://notification-service:8083
AI_INTERNAL_BASE_URL=http://ai-service:8000
```

`.env.example`에만 예시를 둔다. 실제 값·Secret은 커밋하지 않는다 (CLAUDE.md §9).

### 13.8 로그

`X-Request-Id`를 호출 체인 전체에 전파해 하나의 요청을 추적할 수 있게 한다.

**남기지 않는 것**: 계좌번호·CI·Token 원문, AI 프롬프트와 응답 본문, Safe Context의 금액 상세.
**남기는 것**: `requestId`, 호출자, 대상 경로, 상태 코드, 소요 시간.
---

## 14. Simulation Job 상세 계약

2026-09-09 승인한 내부 접수·503·진행률·재시도·취소 계약은 [Simulation Job 상세 계약](simulation-job-contract.md)을 따른다. Simulation·Optimization·재평가·Backtest의 해당 항목은 이 계약으로 구체화한다.
