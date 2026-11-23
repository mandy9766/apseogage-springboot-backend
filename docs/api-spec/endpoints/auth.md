> 2026-09-19 FE-023 소비자 보완: AUTH-10의 기존 `userId`를 새 세션 주체로 사용하며,
> 미제공 이메일·닉네임은 이전 계정에서 복사하지 않는다. AUTH-06 REVIEW/미라우팅 상태와
> 기존 HTTP 필드는 유지한다. AUTH-05는 Web Locks로 직렬화하고, 14일 동안 최대 4096개의
> SHA-256 사용 기록(토큰 원문·사용자 정보 없음)을 보관해 복제 탭/불확실 응답 재사용을
> 로컬 차단한다. 자세한 지원 조건·검증은 [FE-023 검증 기록](../../verification/2026-09-19-fe251-session-boundaries.md).
# 인증 API

> ID 접두사: `AUTH` · 등록 16건 · 기준 버전: v1.5

자체·소셜 로그인, 본인인증, 계정 연결 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `AUTH-01` | 이메일 중복 확인 | `GET` | `/auth/email-availability` | `READY` | 최주연 |
| `AUTH-02` | 이메일 회원가입 | `POST` | `/auth/signup` | `READY` | 최주연 |
| `AUTH-03` | 이메일 로그인 | `POST` | `/auth/login` | `READY` | 최주연 |
| `AUTH-04` | 소셜 로그인 | `POST` | `/auth/social/login` | `READY` | 최주연 |
| `AUTH-05` | 토큰 재발급 | `POST` | `/auth/token/refresh` | `READY` | 최주연 |
| `AUTH-06` | 내 정보 조회 | `GET` | `/users/me` | `REVIEW` | 최주연 |
| `AUTH-07` | 로그아웃 | `POST` | `/auth/logout` | `READY` | 최주연 |
| `AUTH-08` | 본인인증 시작 | `POST` | `/auth/identity-verifications` | `READY` | 최주연 |
| `AUTH-09` | 본인인증 결과 검증 | `POST` | `/auth/identity-verifications/{identityVerificationId}/verify` | `READY` | 최주연 |
| `AUTH-10` | 계정 연결 | `POST` | `/auth/identities/link` | `READY` | 최주연 |
| `AUTH-11` | 연결된 로그인 수단 조회 | `GET` | `/auth/identities` | `READY` | 최주연 |
| `AUTH-12` | 로그인 수단 해제 | `DELETE` | `/auth/identities/{authIdentityId}` | `READY` | 최주연 |
| `AUTH-13` | 비밀번호 재설정 메일 요청 | `POST` | `/auth/password-reset-requests` | `READY` | 최주연 |
| `AUTH-14` | 비밀번호 재설정 확정 | `POST` | `/auth/password-resets` | `READY` | 최주연 |
| `AUTH-15` | 가입 전 본인인증 시작 | `POST` | `/auth/signup-verifications` | `READY` | 최주연 |
| `AUTH-16` | 가입 전 본인인증 검증 | `POST` | `/auth/signup-verifications/{identityVerificationId}/verify` | `READY` | 최주연 |

> **2026-09-09 — AUTH-01·02·03·05·07·13·14를 `READY`로 전환했다.** 자체 계정 인증
> ([S15P21A308-331](https://ssafy.atlassian.net/browse/S15P21A308-331)) 구현 기준으로 담당자가 확정한 것이며,
> 근거와 구현 범위는 [Spec](../../specs/2026-09-09-local-auth-foundation.md)에 있다. 전환하면서 고친 것:
>
> - `refreshToken` 예시를 `rt_{ULID}` 모양에서 불투명 문자열로 바꿨다. ULID는 앞 10자가 생성 시각이라
>   일부를 추측할 수 있어 비밀값에 쓰지 않는다. `rt_` 접두어는 `core.refresh_token.public_id`에만 쓴다.
>   **클라이언트는 이 값의 형식에 의존하지 말고 받은 그대로 보관·재전송한다.**
>   Token 형식은 발급 구현이 정하는 값이라 아직 `REVIEW`인 `AUTH-04`의 예시도 같이 맞췄다.
> - `AUTH-14`의 `PASSWORD_POLICY_VIOLATION`을 `VALIDATION_ERROR`로 바꿨다. 같은 비밀번호 정책을
>   `AUTH-02`가 이미 `VALIDATION_ERROR`로 적고 있어 코드 하나를 두 의미로 쓰지 않기 위해서다.
> - `RESET_TOKEN_EXPIRED`·`RESET_TOKEN_ALREADY_USED`·`REFRESH_TOKEN_EXPIRED`·`REFRESH_TOKEN_INVALID`를
>   [공통 규약 §8.3](../common.md) 표에 추가했다.
>
> `AUTH-06`(내 정보)·`AUTH-08`~`12`(본인인증·계정 연결)는 각각
> `S15P21A308-333`·`243` 담당 범위이므로 `REVIEW`를 유지한다.
>
> **2026-09-11 — `AUTH-04`를 `READY`로 전환했다.** 소셜 로그인
> ([S15P21A308-332](https://ssafy.atlassian.net/browse/S15P21A308-332)) 구현 기준이며
> 근거는 [Spec](../../specs/2026-09-11-social-login-auth04.md)에 있다. 전환하면서 정한 것:
>
> - `502 SOCIAL_PROVIDER_UNAVAILABLE`을 [공통 규약 §8.3](../common.md) 표에 추가했다.
>   이 문서에만 있고 공통 표에 없어 클라이언트가 분기 목록을 만들 수 없었다.
> - `user.businessId`·`onboardingStep`은 `AUTH-02`·`03`과 같은 이유로 Auth가 채우지 않는다.
>   대표 사업장은 `S15P21A308-333`이, 온보딩 단계는 Financial 연동이 채운다.
> - `deviceId`는 받지만 보관하지 않는다. 기기별 세션 구분은 `core.refresh_token`에
>   기기 컬럼이 필요해 보안 하드닝(`BE-040`) 범위다.
> - **이메일이 같아도 병합하지 않는다**(BR-025·026)를 구현이 강제한다 —
>   같은 이메일의 `core.app_user` 행이 둘 생길 수 있고 의도한 것이다.
>
> `AUTH-03`·`05` 응답의 `onboardingStep`은 Financial Service의 데이터 연결 상태까지 봐야 확정되므로,
> 계약은 `READY`지만 서버가 `CONFIRM_PATTERN`·`DONE`을 아직 판정하지 못한다.
>
> **2026-09-13 — Gateway가 `AUTH-01`·`03`·`05`·`07`·`13`·`14`를 공개 노출했다**
> ([S15P21A308-431](https://ssafy.atlassian.net/browse/S15P21A308-431) ·
> [Spec](../../specs/2026-09-13-gateway-local-auth-routing.md)). 프론트 타입(`schema.d.ts`)이 이때
> 확정됐으므로, 서버가 아직 주지 않는 것을 적어 둔다:
>
> - `AUTH-03` 요청의 `deviceId`는 Auth가 받지 않는다(보내면 무시). `AUTH-04`와 같이 기기별 세션은 `BE-040`.
> - `AUTH-05` 응답에 `user.*`가 없다. 재발급은 토큰 4필드(`accessToken`·`refreshToken`·`tokenType`·`expiresIn`)만 준다.
>   사용자 정보는 `AUTH-06`으로 조회한다.
> - `AUTH-05`는 `refreshToken` 누락 시 `400 VALIDATION_ERROR`다 (표에 없던 것을 추가).
> - 당시 `AUTH-07`의 Access Token 무효화는 미구현이었다. 이후 BE-040 보강으로 사용자
>   `sessionsInvalidatedAt`과 Gateway 발급 시각 비교·권한 캐시 삭제가 추가됐다. 현재 Refresh 재사용
>   처리와 세션 버전 후속은 아래 AUTH-05 및 내부 AUTH-I17을 따른다.
>
> **2026-09-13 — 프론트가 `AUTH-11`·`12`를 마이페이지에서 소비한다**
> ([S15P21A308-251](https://ssafy.atlassian.net/browse/S15P21A308-251) ·
> [Spec](../../specs/2026-09-13-identity-management-fe023.md)). 화면을 붙이며 드러난 것:
>
> - **`AUTH-12` 응답에 새 토큰이 없다** (`AUTH-10`은 준다). 지금 로그인에 쓴 수단을 해제했을 때 세션이
>   어떻게 되는지 계약이 정하지 않는다. 프론트는 **세션을 임의로 끊지 않고 목록만 다시 읽는다.**
>   계약이 정해지면 그때 맞춘다.
> - `AUTH-11`은 본인인증 **여부**(`identityVerified`)만 준다. 인증 *일시*가 없어 마이페이지에서
>   날짜 표시를 지웠다 — 없는 값을 화면이 만들지 않는다.
> - 로그인 상태에서의 **비밀번호 변경** 계약이 없다. `AUTH-13`·`14`는 메일 링크를 쓰는 *재설정*이다.
>   마이페이지의 '비밀번호 바꾸기' 액션을 뺐다.
> - `AUTH-10` 연결은 PortOne SDK의 `storeId`·`channelKey`가 있어야 시작할 수 있어, 마이페이지의
>   '연결' 버튼은 사유와 함께 비활성이다.

## 상세 명세

> 상태: `READY` · 담당자: 최주연 · Notion 상세 계약 이관본

## [AUTH-01] 이메일 중복 확인

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-002 |
| 관련 이벤트 | 없음 |

회원가입 화면에서 이메일 사용 가능 여부를 확인합니다. 계정 존재 여부가 노출되므로 IP·세션 단위 Rate Limit을 적용합니다.

---

### 1. Request

```
GET /api/v1/auth/email-availability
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
| email | 확인한 이메일 | String | O | `owner@example.com` |
| available | 사용 가능 여부 | boolean | O | false |
| reason | 사용 불가 사유. `ALREADY_REGISTERED` \| `INVALID_FORMAT` | String(ENUM) | X | `ALREADY_REGISTERED` |

```json
{
	"email": "owner@example.com",
	"available": false,
	"reason": "ALREADY_REGISTERED"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 확인 완료 (사용 불가도 200) |
| 400 | `VALIDATION_ERROR` · email 파라미터 누락 |
| 429 | `RATE_LIMITED` · 계정 열거 방지를 위한 제한 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "email 파라미터 누락",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /auth/email-availability
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  확인 완료 (사용 불가도 200) → `200`
- [ ]  email 파라미터 누락 → `400` `VALIDATION_ERROR`
- [ ]  계정 열거 방지를 위한 제한 → `429` `RATE_LIMITED`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `READY` · 담당자: 최주연 · Notion 상세 계약 이관본

## [AUTH-02] 이메일 회원가입

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-001, FR-AUTH-002 |
| 관련 이벤트 | 없음 |

서비스 자체 이메일·비밀번호로 회원가입합니다. 비밀번호 원문은 저장하지 않고 단방향 Hash로만 보관하며, 이미 가입된 이메일이면 새 계정을 만들지 않습니다.

---

### 1. Request

```
POST /api/v1/auth/signup
```

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Idempotency-Key` | 중복 실행 방지 | String(UUID) | O | `4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| email | 로그인 이메일. RFC 5322 형식 | String | O | `owner@example.com` |
| password | 비밀번호. 8~64자, 영문·숫자·특수문자 중 2종 이상 | String | O | `Example!2026` |
| nickname | 표시명 (1~20자) | String | O | `김사장` |
| termsAgreed | 이용약관 동의 | boolean | O | true |
| identityVerificationId | `AUTH-16` 으로 `VERIFIED` 된 가입 전 본인인증 식별자. 있으면 가입과 함께 CI 행을 만든다 | String | X | `iv_01J...` |

**요청 예시**

```json
{
  "email": "owner@example.com",
  "password": "Example!2026",
  "nickname": "김사장",
  "termsAgreed": true
}
```

---

### 2. Response — 201 Created

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

> 가입 직후에는 사업장이 없고 공개 사용자 단건 조회 URI도 확정되지 않았으므로 `Location`을
> 반환하지 않는다. 사용자 조회 자원 계약이 확정되면 해당 URI로 추가한다.

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| accessToken | 액세스 토큰 (30분) | String | O | `eyJhbGciOiJSUzI1NiJ9...` |
| refreshToken | 리프레시 토큰 (14일) | String | O | `8xKq2mVn...` |
| tokenType | 토큰 타입. `Bearer` | String | O | `Bearer` |
| expiresIn | 만료 초 | number | O | 1800 |
| user.userId | 내부 사용자 ID | String | O | `usr_01JAV7` |
| user.email | 가입 이메일 | String | O | `owner@example.com` |
| user.nickname | 표시명 | String | O | `김사장` |
| user.businessId | 대표 사업장. 미생성이면 null | String | X | `null` |
| linkedProviders | 연결된 로그인 수단. `LOCAL` \| `TOSS` \| `KAKAO` | Array | O | `["LOCAL"]` |
| onboardingStep | 다음 온보딩 단계. `CREATE_BUSINESS` \| `CONNECT_DATA` \| `CONFIRM_PATTERN` \| `DONE` | String(ENUM) | O | `CREATE_BUSINESS` |

```json
{
  "accessToken": "eyJhbGciOiJSUzI1NiJ9...",
  "refreshToken": "8xKq2mVnR4tZ7yBw1cLdE6sHgJfKpQnM3vXaYuTiObP",
  "tokenType": "Bearer",
  "expiresIn": 1800,
  "user": { "userId": "usr_01JAV7", "email": "owner@example.com", "nickname": "김사장", "businessId": null },
  "linkedProviders": ["LOCAL"],
  "onboardingStep": "CREATE_BUSINESS"
}
```

---

### 3. Response — 200 OK (중복 요청)

동일 `Idempotency-Key`와 동일 본문으로 다시 요청하면 **새 사용자를 만들지 않고 기존 사용자에
대한 새 Token 쌍을 반환**한다 ([API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).
Token 원문은 서버에 재생 가능한 형태로 저장하지 않는다. 같은 키에 다른 본문을 보내면
`409 IDEMPOTENCY_KEY_REUSED`다.

재시도 시에도 사용자 행을 잠그고 현재 LOCAL 로그인 수단과 비밀번호를 다시 확인한다.
가입 이후 비밀번호가 변경되었거나 로그인 수단이 해제·비활성화됐다면 과거 가입 요청으로
새 Token을 발급하지 않고 `409 IDEMPOTENCY_KEY_REUSED`로 거절한다.

Body 구조는 `201 Created`과 같다. 상태 값만 조회 시점의 실제 상태다.

---

### 4. Status

| status | response content |
| --- | --- |
| 201 | 회원가입 성공 |
| 400 | `VALIDATION_ERROR` · 이메일 형식 오류, 비밀번호 정책 위반 (`details`에 위반 규칙) |
| 409 | `EMAIL_ALREADY_EXISTS` · 새 계정을 만들지 않고 기존 로그인 또는 본인인증 기반 계정 연결 안내 |
| 409 | `CI_ALREADY_REGISTERED` · `identityVerificationId` 의 CI 로 가입한 계정이 이미 있다 (FR-AUTH-009). 새 계정을 만들지 않는다 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "이메일 형식 오류, 비밀번호 정책 위반 (`details`에 위반 규칙)",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /auth/signup
→ 201

GET /users/me
→ [AUTH-06] 내 정보 조회

POST /businesses
→ [BIZ-01] 대표 사업장 생성
```

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| 계좌번호는 마스킹. CI·Token·Secret은 응답과 로그 어디에도 남기지 않는다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 7. 검증 항목

- [ ]  회원가입 성공 → `201`
- [ ]  이메일 형식 오류, 비밀번호 정책 위반 (`details`에 위반 규칙) → `400` `VALIDATION_ERROR`
- [ ]  새 계정을 만들지 않고 기존 로그인 또는 본인인증 기반 계정 연결 안내 → `409` `EMAIL_ALREADY_EXISTS`
- [ ]  공개 사용자 조회 URI가 확정되기 전에는 `Location`을 반환하지 않는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `READY` · 담당자: 최주연 · Notion 상세 계약 이관본

## [AUTH-03] 이메일 로그인

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-001, FR-AUTH-002 |
| 관련 이벤트 | 없음 |

이메일·비밀번호로 로그인합니다. 실패 시 이메일과 비밀번호 중 무엇이 틀렸는지 구분하지 않습니다.

---

### 1. Request

```
POST /api/v1/auth/login
```

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| email | 로그인 이메일 | String | O | `owner@example.com` |
| password | 비밀번호 | String | O | `Example!2026` |
| deviceId | 세션 구분용 기기 ID | String | X | `web-chrome-01` |

**요청 예시**

```json
{
	"email": "owner@example.com",
	"password": "Example!2026",
	"deviceId": "web-chrome-01"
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
| accessToken | 액세스 토큰 (30분) | String | O | `eyJhbGciOiJSUzI1NiJ9...` |
| refreshToken | 리프레시 토큰 (14일) | String | O | `8xKq2mVn...` |
| tokenType | 토큰 타입. `Bearer` | String | O | `Bearer` |
| expiresIn | 만료 초 | number | O | 1800 |
| isNewUser | 신규 생성 여부. 이메일 로그인은 항상 false | boolean | O | false |
| user.userId | 내부 사용자 ID | String | O | `usr_01JAV7` |
| user.email | 로그인 이메일 | String | O | `owner@example.com` |
| user.nickname | 표시명 | String | O | `김사장` |
| user.businessId | 대표 사업장. 미생성이면 null | String | X | `biz_01JAV8` |
| linkedProviders | 연결된 로그인 수단. `LOCAL` \| `TOSS` \| `KAKAO` | Array | O | `["LOCAL","KAKAO"]` |
| onboardingStep | 온보딩 단계. `CREATE_BUSINESS` \| `CONNECT_DATA` \| `CONFIRM_PATTERN` \| `DONE` | String(ENUM) | O | `DONE` |

```json
{
  "accessToken": "eyJhbGciOiJSUzI1NiJ9...",
  "refreshToken": "8xKq2mVnR4tZ7yBw1cLdE6sHgJfKpQnM3vXaYuTiObP",
  "tokenType": "Bearer",
  "expiresIn": 1800,
  "user": { "userId": "usr_01JAV7", "email": "owner@example.com", "nickname": "김사장", "businessId": "biz_01JAV8" },
  "linkedProviders": ["LOCAL", "KAKAO"],
  "onboardingStep": "DONE"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 로그인 성공 |
| 400 | `VALIDATION_ERROR` |
| 401 | `INVALID_CREDENTIALS` · 이메일·비밀번호 불일치 (사유 구분하지 않음) |
| 429 | `RATE_LIMITED` · 연속 실패 시 제한 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "요청을 처리할 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /auth/login
→ 200

GET /users/me
→ [AUTH-06] 내 정보 조회
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 계좌번호는 마스킹. CI·Token·Secret은 응답과 로그 어디에도 남기지 않는다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  로그인 성공 → `200`
- [ ]  오류 조건 → `400` `VALIDATION_ERROR`
- [ ]  이메일·비밀번호 불일치 (사유 구분하지 않음) → `401` `INVALID_CREDENTIALS`
- [ ]  연속 실패 시 제한 → `429` `RATE_LIMITED`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 최주연 · Notion 상세 계약 이관본

## [AUTH-04] 소셜 로그인

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-001, FR-AUTH-008, BR-024 |
| 관련 이벤트 | 없음 |

토스 또는 카카오 인가 코드로 서비스 토큰을 발급합니다. 처음 로그인하는 제공자면 새 사용자를 생성하고, 이미 연결된 수단이면 같은 내부 사용자 ID를 반환합니다.

---

### 1. Request

```
POST /api/v1/auth/social/login
```

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| provider | 소셜 제공자. `TOSS` \| `KAKAO` | String(ENUM) | O | `KAKAO` |
| authorizationCode | 제공자 인가 코드 | String | O | `AC_7c9d2f1a8b` |
| redirectUri | 리다이렉트 URI | String | O | `https://app.example.com/oauth/callback` |
| deviceId | 세션 구분용 기기 ID | String | X | `web-chrome-01` |

**요청 예시**

```json
{
  "provider": "KAKAO",
  "authorizationCode": "AC_7c9d2f1a8b",
  "redirectUri": "https://app.example.com/oauth/callback",
  "deviceId": "web-chrome-01"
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
| accessToken | 액세스 토큰 (30분) | String | O | `eyJhbGciOiJSUzI1NiJ9...` |
| refreshToken | 리프레시 토큰 (14일) | String | O | `8xKq2mVn...` |
| tokenType | 토큰 타입. `Bearer` | String | O | `Bearer` |
| expiresIn | 액세스 토큰 만료 초 | number | O | 1800 |
| isNewUser | 이번 요청으로 새로 생성된 사용자인지 | boolean | O | true |
| user.userId | 내부 사용자 ID. 어떤 수단으로 로그인해도 동일 | String | O | `usr_01JAV7` |
| user.nickname | 표시명 | String | O | `김사장` |
| user.email | 대표 이메일. 제공자가 주지 않으면 null | String | X | `null` |
| user.businessId | 대표 사업장 ID. 미생성이면 null | String | X | `null` |
| linkedProviders | 현재 연결된 로그인 수단. `LOCAL` \| `TOSS` \| `KAKAO` | Array | O | `["KAKAO"]` |
| onboardingStep | 다음 온보딩 단계. `CREATE_BUSINESS` \| `CONNECT_DATA` \| `CONFIRM_PATTERN` \| `DONE` | String(ENUM) | O | `CREATE_BUSINESS` |

```json
{
  "accessToken": "eyJhbGciOiJSUzI1NiJ9...",
  "refreshToken": "8xKq2mVnR4tZ7yBw1cLdE6sHgJfKpQnM3vXaYuTiObP",
  "tokenType": "Bearer",
  "expiresIn": 1800,
  "isNewUser": true,
  "user": { "userId": "usr_01JAV7", "nickname": "김사장", "email": null, "businessId": null },
  "linkedProviders": ["KAKAO"],
  "onboardingStep": "CREATE_BUSINESS"
}
```

> 이메일이 같다는 이유로 기존 계정에 자동 병합하지 않습니다. 기존 계정과 합치려면 AUTH-08 ~ AUTH-10의 본인인증·CI 확인 절차를 거쳐야 합니다. (BR-025, BR-026)
>

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 토큰 발급 성공 |
| 400 | `VALIDATION_ERROR` · 미지원 provider, 필수값 누락 |
| 401 | `SOCIAL_AUTH_FAILED` · 인가 코드 만료·위조 |
| 502 | `SOCIAL_PROVIDER_UNAVAILABLE` · 제공자 장애. 내부 세션을 임의 생성하지 않고 다른 로그인 방식 또는 재시도 안내 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "미지원 provider, 필수값 누락",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /auth/social/login
→ 200

GET /users/me
→ [AUTH-06] 내 정보 조회
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 계좌번호는 마스킹. CI·Token·Secret은 응답과 로그 어디에도 남기지 않는다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  토큰 발급 성공 → `200`
- [ ]  미지원 provider, 필수값 누락 → `400` `VALIDATION_ERROR`
- [ ]  인가 코드 만료·위조 → `401` `SOCIAL_AUTH_FAILED`
- [ ]  제공자 장애. 내부 세션을 임의 생성하지 않고 다른 로그인 방식 또는 재시도 안내 → `502` `SOCIAL_PROVIDER_UNAVAILABLE`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `READY` · 담당자: 최주연 · Notion 상세 계약 이관본

## [AUTH-05] 토큰 재발급

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-003 |
| 관련 이벤트 | 없음 |

리프레시 토큰으로 액세스 토큰을 재발급합니다.

2026-09-19 BE-040 보완: 이미 rotation으로 소비된 Refresh Token을 다시 보내면 기존과 같은
`401 REFRESH_TOKEN_INVALID`를 반환하되 해당 사용자의 살아 있는 Refresh Token 전부와
`sessionsInvalidatedAt`을 같은 트랜잭션에서 폐기/갱신한다. 이 오류에서는 변경을 롤백하지 않는다.
같은 트랜잭션에서 `session_version`도 증가시킨다. DB 커밋 후 Auth가 권한 캐시를 삭제하며
Gateway는 매 보호 요청의 AUTH-I17 조회 결과와 JWT `sv`가 다른 Access Token을
`401 ACCESS_TOKEN_EXPIRED`로 거절한다. 정상 rotation·단순 만료·로그아웃으로만
폐기된 토큰은 재사용 감지로 간주하지 않는다. 원문 토큰·탈취 감지 여부를 응답에 추가하지 않는다.
세션 버전 검사는 발급 시각의 초 절삭이나 Redis 권한 캐시에 의존하지 않는다. 따라서 같은 초의
구형 토큰도 거절하며, 직후 재로그인은 현재 버전으로 발급한다. Auth 조회 실패는 503으로 닫힌다.
사업장 권한 캐시의 모든 경합을 해결하는 변경은 아니다. Auth 선배포 등 전환 조건은
[공통 인증 규약](../common.md#2-인증--권한)과 [승인 설계](../../specs/2026-09-19-session-version-revocation.md)를 따른다.

---

### 1. Request

```
POST /api/v1/auth/token/refresh
```

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| refreshToken | 리프레시 토큰 | String | O | `8xKq2mVn...` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| accessToken | 새 액세스 토큰 (30분) | String | O | `eyJhbGciOiJSUzI1NiJ9...` |
| refreshToken | 새 리프레시 토큰 (14일) | String | O | `Qn7vXaYuTiObP...` |
| tokenType | 토큰 타입. `Bearer` | String | O | `Bearer` |
| expiresIn | 만료 초 | number | O | 1800 |

> **응답은 이 4필드뿐이다. `user`·`onboardingStep`이 없다** — 위 2026-09-11 주석이 지적한 것을
> 2026-09-14에 표에 반영했다 ([S15P21A308-434](https://ssafy.atlassian.net/browse/S15P21A308-434) ·
> [Spec](../../specs/2026-09-14-session-restore-token-refresh.md)). 근거는 Gateway가 노출하는
> `RefreshTokenResponse`다. 사용자 정보가 필요한 클라이언트는 **로그인 때 받은 값을 들고 있어야 한다** —
> `AUTH-06`(`/users/me`)은 아직 Gateway에 라우팅이 없다.

```json
{
  "accessToken": "eyJhbGciOiJSUzI1NiJ9...",
  "refreshToken": "Qn7vXaYuTiObP3mVnR4tZ8xKq2cLdE6sHgJfKpBw1",
  "tokenType": "Bearer",
  "expiresIn": 1800
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 재발급 성공 |
| 401 | `REFRESH_TOKEN_EXPIRED` · 만료 → 재로그인 필요 |
| 401 | `REFRESH_TOKEN_INVALID` · 위조·폐기된 토큰 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 401,
  "code": "REFRESH_TOKEN_EXPIRED",
  "message": "로그인이 만료되었습니다. 다시 로그인해 주세요.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /auth/token/refresh
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 계좌번호는 마스킹. CI·Token·Secret은 응답과 로그 어디에도 남기지 않는다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  재발급 성공 → `200`
- [ ]  만료 → 재로그인 필요 → `401` `REFRESH_TOKEN_EXPIRED`
- [ ]  위조·폐기된 토큰 → `401` `REFRESH_TOKEN_INVALID`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 최주연 · Notion 상세 계약 이관본

## [AUTH-06] 내 정보 조회

카테고리: 인증
Method: GET
URL: /users/me
기타: FR-AUTH-005, FR-AUTH-008, FR-AUTH-011
사용자: 유저
순번: 70

## AUTH-06] 내 정보 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-005, FR-AUTH-008, FR-AUTH-011 |
| 관련 이벤트 | 없음 |

로그인 사용자와 연결된 로그인 수단, 대표 사업장, 온보딩 단계를 반환합니다. 클라이언트는 최초 진입 기본값으로 이 응답의 `businessId`를 사용합니다. 복수 사업장 선택은 BIZ-04의 접근 가능한 목록을 사용하며, 전환 후 업무 API는 선택한 businessId 기준으로 호출합니다.

---

### 1. Request

```
GET /api/v1/users/me
```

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
| userId | 내부 사용자 ID | String | O | `usr_01JAV7` |
| nickname | 표시명 | String | O | `김사장` |
| email | 대표 이메일 | String | X | `owner@example.com` |
| status | 사용자 상태. `ACTIVE` \| `SUSPENDED` | String(ENUM) | O | `ACTIVE` |
| identities | 연결된 로그인 수단 목록 | Array | O | `[{}]` |
| identities[].provider | 제공자. `LOCAL` \| `TOSS` \| `KAKAO` | String(ENUM) | O | `KAKAO` |
| identities[].maskedIdentifier | 마스킹 로그인 식별자 | String | O | `ka***@kakao` |
| identities[].linkedAt | 연결 시각 | String | O | `2026-08-30T09:12:00+09:00` |
| identityVerified | PortOne 본인인증 완료 여부 | boolean | O | true |
| business | 대표 사업장. 미생성이면 null | Object | X | `{}` |
| business.businessId | 사업장 ID | String | O | `biz_01JAV8` |
| business.name | 사업장명 | String | O | `로컬카페 역삼점` |
| business.industry | 업종. `CAFE` \| `RESTAURANT` \| `BAKERY` \| `BAR` \| `OTHER` | String(ENUM) | O | `CAFE` |
| business.minimumReserveAmount | 최소 유지 희망 잔액(원) | number | O | 3000000 |
| onboardingStep | 온보딩 단계. `CREATE_BUSINESS` \| `CONNECT_DATA` \| `CONFIRM_PATTERN` \| `DONE` | String(ENUM) | O | `CONNECT_DATA` |
| createdAt | 가입 시각 | String | O | `2026-08-30T09:12:00+09:00` |

> CI는 어떤 응답에도 포함하지 않습니다. 본인인증 완료 여부만 `identityVerified`로 노출합니다. (NFR-032)
>

```json
{
  "userId": "usr_01JAV7",
  "nickname": "김사장",
  "email": "owner@example.com",
  "status": "ACTIVE",
  "identities": [
    { "provider": "LOCAL", "maskedIdentifier": "own***@example.com", "linkedAt": "2026-08-30T09:12:00+09:00" },
    { "provider": "KAKAO", "maskedIdentifier": "ka***@kakao", "linkedAt": "2026-09-01T10:00:00+09:00" }
  ],
  "identityVerified": true,
  "business": {
    "businessId": "biz_01JAV8",
    "name": "로컬카페 역삼점",
    "industry": "CAFE",
    "minimumReserveAmount": 3000000
  },
  "onboardingStep": "CONNECT_DATA",
  "createdAt": "2026-08-30T09:12:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 401 | `UNAUTHORIZED` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 401,
  "code": "UNAUTHORIZED",
  "message": "요청을 처리할 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /users/me
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  오류 조건 → `401` `UNAUTHORIZED`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가

---

> 상태: `READY` · 담당자: 최주연 · Notion 상세 계약 이관본

## [AUTH-07] 로그아웃

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-003, NFR-008 |
| 관련 이벤트 | 없음 |

현재 세션을 종료하고 리프레시 토큰을 폐기합니다. `refreshToken`은 필수입니다.
BE-040 세션 버전 설계에서는 사용자 `session_version` 증가로 기존 Access Token들을 무효화하고,
Gateway가 매 보호 요청마다 AUTH-I17로 확인합니다. Access Token 자체를 Redis에 저장하거나
Redis 삭제 성공만으로 로그아웃을 보장하는 방식이 아닙니다. 공개 요청·응답 형식은 유지합니다.
사용자 잠금 후 미소비·미폐기·미만료 Refresh Token을 처음 폐기할 때만 버전 증가·캐시 삭제·
로그아웃 감사 기록을 수행합니다. 이미 폐기·회전·만료됐거나 없는 Refresh Token은 상태 변경 없는
204이며, 이후 정상 로그인한 Access/Refresh Token을 무효화하지 않습니다.
공개 경로의 유효 Access Token 인증은 여전히 필요합니다.

---

### 1. Request

```
POST /api/v1/auth/logout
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
| refreshToken | 폐기할 리프레시 토큰. 이 세션의 Refresh Token을 즉시 무효화 | String | O | `8xKq2mVn...` |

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
| 204 | 로그아웃 성공 |
| 400 | `VALIDATION_ERROR` · `refreshToken` 누락 |
| 401 | `UNAUTHORIZED` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "`refreshToken` 누락",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /auth/logout
→ 204
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 계좌번호는 마스킹. CI·Token·Secret은 응답과 로그 어디에도 남기지 않는다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  로그아웃 성공 → `204`
- [ ]  `refreshToken` 누락 → `400` `VALIDATION_ERROR`
- [ ]  오류 조건 → `401` `UNAUTHORIZED`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 최주연 · Notion 상세 계약 이관본

## [AUTH-08] 본인인증 시작

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-007, BR-024 |
| 관련 이벤트 | 없음 |

PortOne V2 본인인증을 시작하기 위한 식별자와 SDK 호출 정보를 발급합니다. PortOne은 로그인 제공자가 아니라 계정 연결을 위한 본인 확인 수단입니다.

---

### 1. Request

```
POST /api/v1/auth/identity-verifications
```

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
| purpose | 본인인증 목적. `ACCOUNT_LINK` \| `IDENTITY_CONFIRM` | String(ENUM) | O | `ACCOUNT_LINK` |
| redirectUrl | 인증 완료 후 복귀 URL | String | X | `https://app.example.com/mypage/link` |

**요청 예시**

```json
{
	"purpose": "ACCOUNT_LINK",
	"redirectUrl": "https://app.example.com/mypage/link"
}
```

---

### 2. Response — 201 Created

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `Location` | 이어지는 검증 경로 | `/api/v1/auth/identity-verifications/iv_01JT3K9.../verify` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

> `Location`이 조회 URL이 아니라 검증 경로다. 본인인증 자원에는 조회(GET) 계약이 없다.
> 이전 예시(`/api/v1/businesses/...`)는 다른 엔드포인트에서 복사된 오기였다
> ([S15P21A308-427](https://ssafy.atlassian.net/browse/S15P21A308-427)에서 정정).
>

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| identityVerificationId | PortOne 본인인증 식별자. **서버가 생성**해 SDK 호출에 넘긴다 | String | O | `iv_01JT3K9` |
| storeId | PortOne 상점 ID | String | O | `store-4a2b...` |
| channelKey | 본인인증 채널 키 | String | O | `channel-key-9f1c...` |
| status | 본인인증 상태. `READY` | String(ENUM) | O | `READY` |
| expiresAt | 인증 요청 만료 시각 (10분) | String | O | `2026-09-05T12:20:00+09:00` |

```json
{
  "identityVerificationId": "iv_01JT3K9",
  "storeId": "store-4a2b1c8d",
  "channelKey": "channel-key-9f1c3a5e",
  "status": "READY",
  "expiresAt": "2026-09-05T12:20:00+09:00"
}
```

---

### 3. Response — 200 OK (중복 요청)

동일 `Idempotency-Key`로 다시 요청하면 **새 자원을 만들지 않고 기존 것을 반환**한다 ([API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

Body 구조는 `201 Created`과 같다. 상태 값만 조회 시점의 실제 상태다.

---

### 4. Status

| status | response content |
| --- | --- |
| 201 | 발급 성공 |
| 400 | `VALIDATION_ERROR` · 지원하지 않는 purpose |
| 409 | `IDEMPOTENCY_KEY_REUSED` · 같은 `Idempotency-Key`를 다른 `purpose`에 재사용 ([공통 규약](../common.md#9-비동기-처리-202--job-폴링)) |
| 502 | `PORTONE_UNAVAILABLE` · 계약·채널 접근 불가. 계정 자동 연결을 중단하고 기존 로그인 유지 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "지원하지 않는 purpose",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /auth/identity-verifications
→ 201
```

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 7. 검증 항목

- [ ]  발급 성공 → `201`
- [ ]  지원하지 않는 purpose → `400` `VALIDATION_ERROR`
- [ ]  계약·채널 접근 불가. 계정 자동 연결을 중단하고 기존 로그인 유지 → `502` `PORTONE_UNAVAILABLE`
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---
> 상태: `READY` · 담당자: 최주연 · 구현: [S15P21A308-427](https://ssafy.atlassian.net/browse/S15P21A308-427) · Spec: [PortOne 본인인증](../../specs/2026-09-11-portone-identity-verification.md)

## [AUTH-09] 본인인증 결과 검증

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-007, FR-AUTH-009, NFR-032 |
| 관련 이벤트 | 없음 |

서버가 PortOne에 직접 조회해 `VERIFIED` 상태와 CI를 확인합니다. Client 응답만 신뢰하지 않으며, CI는 보호된 비교값으로만 저장하고 응답에 노출하지 않습니다.

---

### 1. Request

```
POST /api/v1/auth/identity-verifications/{identityVerificationId}/verify
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `identityVerificationId` | 본인인증 식별자 | String | O | `iv_01JT3K9M7XKPZ9WY2RTB` |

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
| identityVerificationId | 본인인증 식별자 | String | O | `iv_01JT3K9` |
| status | 서버 검증 결과. `VERIFIED` \| `FAILED` \| `EXPIRED` | String(ENUM) | O | `VERIFIED` |
| verifiedAt | 인증 완료 시각 | String | X | `2026-09-05T12:14:00+09:00` |
| linkable | 연결 가능한 기존 계정 존재 여부 | boolean | O | true |
| linkCandidate | CI가 일치하는 기존 계정 요약. 없으면 null | Object | X | `{}` |
| linkCandidate.userId | 연결 대상 사용자 ID | String | O | `usr_01JAV0` |
| linkCandidate.maskedEmail | 마스킹 이메일 | String | X | `own***@example.com` |
| linkCandidate.providers | 해당 계정의 로그인 수단. `LOCAL` \| `TOSS` \| `KAKAO` | Array | O | `["LOCAL"]` |
| linkExpiresAt | 연결 절차 유효 시각 (10분) | String | O | `2026-09-05T12:24:00+09:00` |

> CI 원문·해시는 응답에 포함하지 않습니다. 연결 가능 여부와 마스킹 정보만 제공합니다.
>

```json
{
  "identityVerificationId": "iv_01JT3K9",
  "status": "VERIFIED",
  "verifiedAt": "2026-09-05T12:14:00+09:00",
  "linkable": true,
  "linkCandidate": {
    "userId": "usr_01JAV0",
    "maskedEmail": "own***@example.com",
    "providers": ["LOCAL"]
  },
  "linkExpiresAt": "2026-09-05T12:24:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 검증 완료 (`linkable: false`도 200) |
| 400 | `VALIDATION_ERROR` · `identityVerificationId`가 `iv_` 형식이 아님 |
| 404 | `VERIFICATION_NOT_FOUND` |
| 409 | `VERIFICATION_NOT_COMPLETED` · 사용자가 아직 인증을 마치지 않음 |
| 422 | `VERIFICATION_FAILED` · 실패·취소·만료. 계정을 연결하지 않고 기존 로그인 상태 유지 |
| 502 | `PORTONE_UNAVAILABLE` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "VERIFICATION_NOT_FOUND",
  "message": "본인인증 정보를 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /auth/identity-verifications/{identityVerificationId}/verify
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

- [ ]  검증 완료 (`linkable: false`도 200) → `200`
- [ ]  본인인증 정보를 찾을 수 없습니다. → `404` `VERIFICATION_NOT_FOUND`
- [ ]  사용자가 아직 인증을 마치지 않음 → `409` `VERIFICATION_NOT_COMPLETED`
- [ ]  실패·취소·만료. 계정을 연결하지 않고 기존 로그인 상태 유지 → `422` `VERIFICATION_FAILED`
- [ ]  본인인증 서비스에 연결하지 못했습니다. → `502` `PORTONE_UNAVAILABLE`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---
> 상태: `READY` · 담당자: 최주연 · 구현: [S15P21A308-427](https://ssafy.atlassian.net/browse/S15P21A308-427) · Spec: [PortOne 본인인증](../../specs/2026-09-11-portone-identity-verification.md)

## [AUTH-10] 계정 연결

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-009, FR-AUTH-010, BR-025, BR-026 |
| 관련 이벤트 | 없음 |

CI가 일치하고 사용자가 명시적으로 동의한 경우에만 서로 다른 로그인 수단을 하나의 내부 사용자에게 연결합니다. 이메일·이름·전화번호 일치만으로는 병합하지 않습니다.

---

### 1. Request

```
POST /api/v1/auth/identities/link
```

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
| identityVerificationId | AUTH-09에서 `VERIFIED`된 식별자 | String | O | `iv_01JT3K9` |
| targetUserId | 연결할 기존 계정 ID (AUTH-09의 `linkCandidate.userId`) | String | O | `usr_01JAV0` |
| consent | 계정 연결 동의. true여야 진행 | boolean | O | true |

**요청 예시**

```json
{
	"identityVerificationId": "iv_01JT3K9",
	"targetUserId": "usr_01JAV0",
	"consent": true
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
| userId | 연결 후 사용할 내부 사용자 ID | String | O | `usr_01JAV0` |
| linkedProvider | 이번에 연결된 제공자. `LOCAL` \| `TOSS` \| `KAKAO` | String(ENUM) | O | `KAKAO` |
| identities | 연결 완료 후 전체 로그인 수단 | Array | O | `[{}]` |
| businessId | 연결 후 접근 가능한 대표 사업장 | String | X | `biz_01JAV8` |
| accessToken | 연결된 사용자 기준으로 재발급된 토큰 | String | O | `eyJhbGciOiJSUzI1NiJ9...` |
| refreshToken | 재발급 리프레시 토큰 | String | O | `rt_01JT4M2` |
| linkedAt | 연결 시각 | String | O | `2026-09-05T12:15:00+09:00` |

```json
{
  "userId": "usr_01JAV0",
  "linkedProvider": "KAKAO",
  "identities": [
    { "provider": "LOCAL", "maskedIdentifier": "own***@example.com", "linkedAt": "2026-08-30T09:12:00+09:00" },
    { "provider": "KAKAO", "maskedIdentifier": "ka***@kakao", "linkedAt": "2026-09-05T12:15:00+09:00" }
  ],
  "businessId": "biz_01JAV8",
  "accessToken": "eyJhbGciOiJSUzI1NiJ9...",
  "refreshToken": "rt_01JT4M2",
  "linkedAt": "2026-09-05T12:15:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 연결 성공 · 연결된 사용자 기준 토큰 재발급 |
| 404 | `VERIFICATION_NOT_FOUND` / `USER_NOT_FOUND` |
| 409 | `CI_MISMATCH` · 자동 병합하지 않고 별도 계정임을 안내 |
| 409 | `ALREADY_LINKED` · 이미 연결된 수단 |
| 422 | `CONSENT_REQUIRED` · `consent`가 false |
| 422 | `VERIFICATION_EXPIRED` · 연결 유효 시간 초과. 본인인증부터 재시도 |
| 409 | `VERIFICATION_NOT_COMPLETED` · 아직 AUTH-09 검증을 마치지 않은 식별자 |
| 404 | `IDENTITY_NOT_FOUND` · 옮길 로그인 수단이 없음 (이미 연결된 뒤의 재요청) |

> 성공한 연결은 본인인증 기록을 소비한다. 같은 `Idempotency-Key` 재요청은 수단을 두 번 옮기지 않으며 `404 VERIFICATION_NOT_FOUND`다 — 토큰이 든 응답은 재전송하지 않는다 (NFR-008). 호출자 계정의 사업장·데이터는 옮기지 않는다.

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "VERIFICATION_NOT_FOUND",
  "message": "본인인증 정보를 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /auth/identities/link
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| 계좌번호는 마스킹. CI·Token·Secret은 응답과 로그 어디에도 남기지 않는다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  연결 성공 · 연결된 사용자 기준 토큰 재발급 → `200`
- [ ]  / → `404` `VERIFICATION_NOT_FOUND`
- [ ]  자동 병합하지 않고 별도 계정임을 안내 → `409` `CI_MISMATCH`
- [ ]  이미 연결된 수단 → `409` `ALREADY_LINKED`
- [ ]  `consent`가 false → `422` `CONSENT_REQUIRED`
- [ ]  연결 유효 시간 초과. 본인인증부터 재시도 → `422` `VERIFICATION_EXPIRED`
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `READY` · 담당자: 최주연 · 구현: [S15P21A308-428](https://ssafy.atlassian.net/browse/S15P21A308-428) · Spec: [AuthIdentity 계정 연결·해제](../../specs/2026-09-13-authidentity-link-unlink.md)

## [AUTH-11] 연결된 로그인 수단 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-011 |
| 관련 이벤트 | 없음 |

마이페이지에서 현재 연결된 로그인 수단과 해제 가능 여부를 조회합니다.

---

### 1. Request

```
GET /api/v1/auth/identities
```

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
| identities | 연결된 로그인 수단 목록 | Array | O | `[{}]` |
| identities[].authIdentityId | 로그인 수단 ID | String | O | `aid_01JT5A` |
| identities[].provider | 제공자. `LOCAL` \| `TOSS` \| `KAKAO` | String(ENUM) | O | `KAKAO` |
| identities[].maskedIdentifier | 마스킹 로그인 식별자 | String | O | `ka***@kakao` |
| identities[].status | 연결 상태. `ACTIVE` \| `UNLINKED` | String(ENUM) | O | `ACTIVE` |
| identities[].linkedAt | 연결 시각 | String | O | `2026-09-05T12:15:00+09:00` |
| identities[].lastUsedAt | 마지막 로그인 시각 | String | X | `2026-09-05T12:15:00+09:00` |
| identities[].removable | 해제 가능 여부. 마지막 1개는 false | boolean | O | true |
| identityVerified | 본인인증 완료 여부 | boolean | O | true |

> 해제는 행 삭제라 해제된 수단은 목록에서 사라진다. 그래서 `status`는 항상 `ACTIVE`다 (Spec §요구사항과 차이).

```json
{
  "identities": [
    {
      "authIdentityId": "aid_01JT5A",
      "provider": "LOCAL",
      "maskedIdentifier": "own***@example.com",
      "status": "ACTIVE",
      "linkedAt": "2026-08-30T09:12:00+09:00",
      "lastUsedAt": "2026-09-04T21:03:00+09:00",
      "removable": true
    },
    {
      "authIdentityId": "aid_01JT5B",
      "provider": "KAKAO",
      "maskedIdentifier": "ka***@kakao",
      "status": "ACTIVE",
      "linkedAt": "2026-09-05T12:15:00+09:00",
      "lastUsedAt": "2026-09-05T12:15:00+09:00",
      "removable": true
    }
  ],
  "identityVerified": true
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 401 | `UNAUTHORIZED` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 401,
  "code": "UNAUTHORIZED",
  "message": "요청을 처리할 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /auth/identities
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

- [ ]  조회 성공 → `200`
- [ ]  오류 조건 → `401` `UNAUTHORIZED`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `READY` · 담당자: 최주연 · 구현: [S15P21A308-428](https://ssafy.atlassian.net/browse/S15P21A308-428) · Spec: [AuthIdentity 계정 연결·해제](../../specs/2026-09-13-authidentity-link-unlink.md)

## [AUTH-12] 로그인 수단 해제

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-003, FR-AUTH-011 |
| 관련 이벤트 | 없음 |

연결된 로그인 수단을 해제합니다. 마지막 하나 남은 수단은 해제할 수 없고, 재인증을 거친 경우에만 연결 상태를 변경합니다.

---

### 1. Request

```
DELETE /api/v1/auth/identities/{authIdentityId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `authIdentityId` | 로그인 수단 ID | String | O | `aid_01JT5AM7XKPZ9WY2RTB` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| reauth.type | 재인증 방식. `PASSWORD` \| `IDENTITY_VERIFICATION` | String(ENUM) | O | `PASSWORD` |
| reauth.password | 현재 비밀번호 | String | △ (`PASSWORD`일 때 O) | `Example!2026` |
| reauth.identityVerificationId | 본인인증 식별자 | String | △ (`IDENTITY_VERIFICATION`일 때 O) | `iv_01JT3K9` |

**요청 예시**

```json
{
	"reauth": { "type": "PASSWORD", "password": "Example!2026" }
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
| authIdentityId | 해제된 로그인 수단 ID | String | O | `aid_01JT5B` |
| provider | 해제된 제공자. `LOCAL` \| `TOSS` \| `KAKAO` | String(ENUM) | O | `KAKAO` |
| status | 변경된 상태. `UNLINKED` | String(ENUM) | O | `UNLINKED` |
| remainingIdentities | 남은 로그인 수단 수 | number | O | 1 |
| unlinkedAt | 해제 시각 | String | O | `2026-09-05T12:30:00+09:00` |

> 해제 시 해당 제공자의 외부 Access Token Cache를 삭제하고 저장된 연결정보를 폐기합니다. (NFR-031)
> **현재 미구현** — 외부 Token Cache 가 아직 없다. 캐시가 생길 때 함께 구현한다 (Spec §미결).
> 재인증 `IDENTITY_VERIFICATION` 은 `purpose = IDENTITY_CONFIRM` 으로 발급되고 **검증 전부터 이 계정의 CI 였던** 본인인증만 인정한다. 처음 등록하는 CI 는 본인 확인이 아니다.
>

```json
{
  "authIdentityId": "aid_01JT5B",
  "provider": "KAKAO",
  "status": "UNLINKED",
  "remainingIdentities": 1,
  "unlinkedAt": "2026-09-05T12:30:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 해제 성공 |
| 401 | `REAUTH_REQUIRED` · 재인증 실패 또는 미수행 |
| 404 | `IDENTITY_NOT_FOUND` |
| 409 | `LAST_IDENTITY_NOT_REMOVABLE` · 마지막 로그인 수단은 해제 불가 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 401,
  "code": "REAUTH_REQUIRED",
  "message": "재인증 실패 또는 미수행",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
DELETE /auth/identities/{authIdentityId}
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| 계좌번호는 마스킹. CI·Token·Secret은 응답과 로그 어디에도 남기지 않는다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  해제 성공 → `200`
- [ ]  재인증 실패 또는 미수행 → `401` `REAUTH_REQUIRED`
- [ ]  로그인 수단을 찾을 수 없습니다. → `404` `IDENTITY_NOT_FOUND`
- [ ]  마지막 로그인 수단은 해제 불가 → `409` `LAST_IDENTITY_NOT_REMOVABLE`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---



> 상태: `READY` · 담당자: 최주연 · 구현: [S15P21A308-428](https://ssafy.atlassian.net/browse/S15P21A308-428) · Spec: [AuthIdentity 계정 연결·해제](../../specs/2026-09-13-authidentity-link-unlink.md)

## [AUTH-13] 비밀번호 재설정 메일 요청

| 항목 | 내용 |
| --- | --- |
| 상태 | `READY` |
| 담당자 | 최주연 |
| 담당 서비스 | Auth/Identity |
| 요구사항 | FR-AUTH-012 · NFR-007, NFR-009 |
| 인증 | 불필요 |

LOCAL 계정 사용자가 비밀번호 재설정 링크를 요청한다. 계정 존재 여부를 노출하지 않기 위해 항상 동일한 202 응답을 사용한다.

### 1. Request

`POST /api/v1/auth/password-reset-requests`



| 필드 | 설명 | 타입 | 필수 |
| --- | --- | --- | --- |
| email | LOCAL 계정 이메일 | string(email) | O |

```json
{
  "email": "owner@example.com"
}
```

### 2. Response — 202 Accepted

> **공통 `202 Location` 규칙의 보안 예외:** 이 Public API는 계정 존재 여부와 내부 발송 Job ID를 노출하지 않기 위해 `Location`을 반환하지 않는다. 클라이언트가 조회할 수 있는 Job 리소스도 만들지 않으며, 존재·부재 이메일에 상태·본문·헤더 차이가 없어야 한다.

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| accepted | 요청 접수 여부 | boolean |
| message | 동일한 안내 문구 | string |

```json
{
  "accepted": true,
  "message": "계정이 존재하면 재설정 안내를 발송했습니다."
}
```

> **테스트 모드 전용 — 계약 필드가 아니다.** 메일 발송(`S15P21A308-416`)이 붙기 전까지
> `apseogage.auth.password-reset.expose-token-test-mode` 를 켜면 응답에 `resetToken`(string)이
> 는다. **켜진 동안 위 §2 계정 열거 방지는 성립하지 않는다** — 토큰의 유무가 계정 존재를
> 드러내고, 아무 이메일로나 남의 비밀번호를 바꿀 수 있다. 기본값은 꺼짐이고 `local`
> profile 에서만 켠다. 꺼진 상태에서는 필드가 직렬화에서 빠져 본문이 위와 완전히 같다.
> 발송이 붙으면 플래그·분기·필드를 함께 지운다
> (`docs/specs/2026-09-13-identity-management-fe023.md` 2026-09-14 (2)).

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | 이메일 형식 오류 |
| 429 | RATE_LIMITED | 이메일·IP 요청 제한 |

### 4. 프런트 처리

- 응답과 무관하게 같은 완료 안내를 표시한다.
- 메일을 받지 못한 경우 재요청 가능 시점과 스팸함 확인을 안내한다.

### 5. 백엔드·데이터 구현 메모

- 원문 Token은 저장하지 않고 Hash·만료·사용 시각만 저장한다.
- LOCAL 계정이 아니거나 없는 이메일도 같은 시간·본문으로 응답한다.

### 6. 검증 항목

- [ ] 존재·부재 이메일 응답 상태와 본문이 같다.
- [ ] 존재·부재 이메일 모두 `Location`과 내부 Job ID를 노출하지 않는다.
- [ ] 요청 제한과 감사 로그가 동작한다.


---

## [AUTH-14] 비밀번호 재설정 확정

| 항목 | 내용 |
| --- | --- |
| 상태 | `READY` |
| 담당자 | 최주연 |
| 담당 서비스 | Auth/Identity |
| 요구사항 | FR-AUTH-012 · NFR-007, NFR-009 |
| 인증 | 불필요 |

유효한 일회용 재설정 Token으로 LOCAL 계정의 새 비밀번호를 저장한다.

### 1. Request

`POST /api/v1/auth/password-resets`



| 필드 | 설명 | 타입 | 필수 |
| --- | --- | --- | --- |
| token | 메일 링크의 일회용 Token | string | O |
| newPassword | 비밀번호 정책을 만족하는 새 비밀번호 | string | O |

```json
{
  "token": "raw-one-time-token",
  "newPassword": "New-Password-2026!"
}
```

### 2. Response — 204 No Content

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| 본문 | 없음 | — |

```json
{}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | 비밀번호 정책 불충족 (`details`에 위반 규칙) |
| 410 | RESET_TOKEN_EXPIRED | Token 만료 |
| 409 | RESET_TOKEN_ALREADY_USED | Token 재사용 |

### 4. 프런트 처리

- 204 후 로그인 화면으로 이동하고 새 비밀번호 사용을 안내한다.
- 만료 시 AUTH-13 재요청 경로를 제공한다.

### 5. 백엔드·데이터 구현 메모

- Token Hash를 상수 시간 비교하고 성공 시 한 트랜잭션에서 사용 처리한다.
- 기존 Refresh Token을 모두 폐기하고 Redis 세션·인가 Cache를 제거한다.

### 6. 검증 항목

- [ ] 사용·만료 Token을 거부한다.
- [ ] 성공 후 기존 Refresh Token으로 재발급할 수 없다.

---

## [AUTH-15] · [AUTH-16] 가입 전 본인인증

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-001, FR-AUTH-007, FR-AUTH-009 |
| 인증 | **없음 (공개 엔드포인트)** |
| 구현 | [S15P21A308-251](https://ssafy.atlassian.net/browse/S15P21A308-251) · [Spec](../../specs/2026-09-13-identity-management-fe023.md) |

회원가입 폼 **안에서** 휴대폰 본인인증을 마치게 한다. 계정이 만들어지기 *전*에 확인해야 같은
사람이 방법을 바꿔 들어올 때 계정이 둘로 갈라지지 않는다 (BR-025·026).

### 왜 AUTH-08·09 와 경로를 나눴나

`AUTH-08` 은 `Authorization` 이 필수다. 가입 전에는 토큰이 없다. 그렇다고 **같은 경로를 공개로
바꾸면 로그인 상태의 계정 연결(`ACCOUNT_LINK`)까지 인증이 풀린다.** 그래서 경로를 나누고,
여기서 만든 기록은 `purpose=SIGNUP` · 사용자 없음으로 저장한다 — `AUTH-10`·`AUTH-12` 는
`X-User-Id` 로 주인을 확인하므로 이 기록을 쓸 수 없다.

### AUTH-15 시작

```
POST /api/v1/auth/signup-verifications
```

| key | 위치 | 설명 | 필수 |
| --- | --- | --- | --- |
| `Idempotency-Key` | Header | 중복 실행 방지 (UUID) | O |

**본문이 없다.** 목적은 경로가 `SIGNUP` 으로 고정한다 — 클라이언트가 고르게 두면 이 공개
경로로 계정 연결용 기록을 만들 수 있다.

응답은 `AUTH-08` 과 같다 (`identityVerificationId`·`storeId`·`channelKey`·`status`·`expiresAt`).
`201`, 같은 키 재요청은 `200`.

### AUTH-16 검증

```
POST /api/v1/auth/signup-verifications/{identityVerificationId}/verify
```

본문이 없다. 응답은 `AUTH-09` 와 같다. **이 CI 로 이미 가입한 계정이 있으면 `linkCandidate` 에
담아 `200`** 으로 준다 — 오류가 아니다. 화면은 그때 "이미 가입된 계정"으로 안내하고 로그인·비밀번호
재설정으로 보낸다.

| status | code |
| --- | --- |
| 200 | 검증 완료 (후보 없음도 200) |
| 400 | `VALIDATION_ERROR` · `iv_` 형식이 아님 |
| 404 | `VERIFICATION_NOT_FOUND` · 없거나 만료(10분), 또는 가입용이 아닌 건 |
| 409 | `VERIFICATION_NOT_COMPLETED` · 아직 인증을 마치지 않음 |
| 422 | `VERIFICATION_FAILED` · 실패·취소·만료, CI 미제공 |
| 502 | `PORTONE_UNAVAILABLE` |

### AUTH-02 변경 — `identityVerificationId`

가입 본문에 **선택** 필드가 늘었다. 필수로 만들면 소셜 가입·기존 클라이언트가 한꺼번에 깨진다 —
화면이 필수로 강제하고, 값이 오면 서버가 CI 행을 만든다.

| status | code | 조건 |
| --- | --- | --- |
| 409 | `CI_ALREADY_REGISTERED` | 그 CI 로 가입한 계정이 이미 있다. **새 계정을 만들지 않는다** |

한 번의 가입 전 본인인증은 **한 번만** 쓴다 (가입 성공 시 기록을 지운다).

> **⚠ 운영 전환 전 필수 — 처리율 제한.** `AUTH-15` 는 토큰 없이 부를 수 있고 PortOne 본인인증은
> **건당 과금**이다. 지금은 이니시스 **테스트 모드**라 호출이 무료여서 제한을 두지 않았다
> (`IdentityVerificationService.startForSignup` 의 `ponytail:` 주석). 실 채널로 바꾸기 전에
> IP 당 제한을 반드시 넣는다.
