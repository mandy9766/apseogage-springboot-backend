# 자체 회원가입·로그인·비밀번호 재설정 화면 연결 (FE-001-1)

작성일: 2026-09-13

Jira: S15P21A308-334 (FE-001-1)

근거 Requirement:
- FR-AUTH-001
- FR-AUTH-002
- FR-AUTH-003
- FR-AUTH-012
- NFR-008

관련 API:
- `AUTH-01` 이메일 중복 확인 · `AUTH-02` 회원가입 · `AUTH-03` 로그인
- `AUTH-13` 재설정 메일 요청 · `AUTH-14` 재설정 확정
- (소비 준비만) `AUTH-05` 재발급 — 세션 저장 모양을 맞춘다. 호출은 앱 셸(FE-002)이 한다

관련 Event:
- 없음

이전 Spec:
- [2026-09-13-gateway-local-auth-routing.md](2026-09-13-gateway-local-auth-routing.md) — 이 화면이 부르는
  공개 경로를 Gateway가 열었다. **이 작업은 그 브랜치(S15P21A308-431) 위에 스택한다.**
- [2026-09-09-local-auth-foundation.md](2026-09-09-local-auth-foundation.md) — Auth 계약·비밀번호 정책.

선행 의존성:
- S15P21A308-431 병합. 프론트 타입(`schema.d.ts`)에 `login`·`emailAvailability`·`requestPasswordReset`·
  `confirmPasswordReset` operation이 그 커밋에서 생겼다.

요구사항과 차이:
- **회원가입 화면에 "표시 이름" 입력을 추가한다.** 프로토타입 `SignupScreen`에는 이메일·비밀번호·확인·동의만
  있는데 `AUTH-02`는 `nickname`(1~20자)이 필수다. 같은 `Input` 컴포넌트·같은 간격으로 이메일 아래에 둔다.
  사용자 지시: "연결해야 하는데 화면에 없으면 유사 디자인 폼에 맞춰 생성".
- **비밀번호 규칙 문구를 서버 정책으로 맞춘다.** 프로토타입은 "영문·숫자 포함"이지만 서버는
  "8~64자, 영문·숫자·특수문자 중 2종 이상"이다. 화면 체크 표시는 안내일 뿐이고 **판정은 서버**다 —
  `400 VALIDATION_ERROR`의 `details[].field`를 해당 입력 아래에 표시한다.
- **로그인 성공 후 `guide`(연결 안내)로 간다.** 계약의 `onboardingStep`을 서버가 아직 주지 않아
  (`endpoints/auth.md` 상단 주석) 기존 사용자와 신규를 구분할 수 없다. 프로토타입 흐름 그대로다.
  구분은 FE-002 앱 셸이 사업장 목록(BIZ-04)으로 판정한다.
- **재설정 메일은 아직 발송되지 않는다.** Auth `PasswordResetController`에 발송 자리만 있다
  (S15P21A308-416 미반영). "새 비밀번호" 화면은 링크 URL의 `token`을 읽도록 연결하되, 링크가 오지
  않는 동안은 "메일 확인했어요" 버튼이 토큰 없는 화면으로 가고 그 화면은 "메일의 링크로 들어와야
  한다"고 안내한다. 가짜 성공을 만들지 않는다 (프로토타입 계약 §공통 3).
- **회원가입에는 비밀번호 규칙 체크리스트를 넣지 않는다.** 원본 `SignupScreen`에 없던 구획이다(원본은 재설정 `new`에만 있음).
  정책 안내는 placeholder("8자 이상, 영문·숫자·특수문자 중 2종")로 충분하고, 판정은 서버가 한다.
- 세 폼은 `noValidate`다. `type="email"`의 브라우저 네이티브 검증 툴팁이 Enter 경로에만 끼면 서버 판정과 규칙이 두 곳이 된다.
  제출 경로는 `form onSubmit` 하나(버튼 클릭·Enter 동일).
- 프로토타입의 기본값 `chulsoo.kim@example.com`·`agree=true`·`keep=true`는 데모 값이다. 이메일 기본값과
  약관 자동 동의는 **제거**한다(동의는 사용자가 눌러야 한다, BR·NFR-008). "로그인 상태 유지"는 기본 켜짐 유지.

API 변경 여부:
- 없음.

Event Contract 변경 여부:
- 없음.

## 목표

사용자가 프로토타입과 같은 화면에서 실제로 가입·로그인·비밀번호 재설정을 수행하고, 실패 이유를 그 자리에서
본다. 로그인 결과(토큰·사용자)는 이후 화면이 쓸 수 있는 한 곳(세션 스토어)에 남는다.

## 구현 범위

- `features/auth/`
  - `api.ts` — 5개 호출. 타입은 생성된 `schema.d.ts`의 `components["schemas"]`를 쓴다. 손으로 DTO를 만들지 않는다.
  - `session.ts` — zustand 스토어. `{ accessToken, refreshToken, user }`. **refreshToken만** 저장소에 남긴다:
    "로그인 상태 유지" 켬 → `localStorage`, 끔 → `sessionStorage`. accessToken은 메모리.
  - `useLocalAuth.ts` — TanStack `useMutation` 5개 + `ApiError` → 사용자 문구·필드 오류 매핑.
  - `authFailure(error)` — `{ message, fields }`. 서버 `message`는 사용자 노출용으로 작성돼 있어(`ErrorCode` 주석) 그대로 쓴다.
- `pages/ui/onboarding.tsx`의 `LoginScreen`·`SignupScreen`·`ResetPassword`에 훅 연결. 구획·순서·폭(420/400)·
  폰트·간격은 그대로. 추가되는 것은 (a) 표시 이름 입력, (b) 입력 아래 오류 한 줄(`--fs-xs`, 붉은색), (c) 제출 중
  버튼 비활성 + 문구("로그인 중…"), (d) 회원가입 이메일 blur 시 중복 확인 힌트.

## 제외 범위

- 소셜 로그인 버튼 동작(FE-001-2), 사업장 온보딩(FE-001-3), 앱 셸·새로고침 세션 복원·Bearer 주입·자동 재발급(FE-002),
  로그아웃 버튼(마이페이지 FE-022).
- 메일 발송(S15P21A308-416), 요청 제한 429 표시(서버 미구현·문구만 매핑).

## 핵심 설계

### 화면은 그대로, 판정은 서버

세 컴포넌트는 `@ts-nocheck` 프로토타입 원본이다. 여기에 로직을 쓰지 않고 **typed 훅을 호출만** 한다 —
`SyncStatus`(FE-020)가 같은 파일에 주입된 선례를 따른다. 훅이 `{ submit, pending, error, fieldErrors }`를 주고,
컴포넌트는 그것을 프로토타입 마크업 사이에 끼운다.

이메일 정규화·비밀번호 정책·중복 여부는 **서버가 판정**한다. 화면의 규칙 체크 표시는 입력 도움일 뿐,
켜졌다고 제출을 허용하거나 꺼졌다고 막지 않는다 — 막으면 서버와 규칙이 두 곳에 생긴다.
예외는 동의 체크(미동의 시 버튼 비활성, 원본과 같음)와 비밀번호 확인 불일치(서버로 보내기 전에 막는다,
서버가 알 수 없는 값이다).

### 회원가입 `Idempotency-Key`

"가입하고 시작하기"를 누를 때 `crypto.randomUUID()`로 만들어 **그 시도가 끝날 때까지 유지**한다.
네트워크 실패 후 재시도는 같은 키로 보내야 계정이 둘 생기지 않는다. 성공·계약 오류(4xx) 뒤에는 새 키다.

### 세션 저장

| 항목 | 위치 | 이유 |
| --- | --- | --- |
| accessToken | 메모리(zustand) | 30분 무상태 JWT. 저장소에 두면 XSS 시 바로 유출 |
| refreshToken | `localStorage`(유지 켬) / `sessionStorage`(끔) | "로그인 상태 유지"의 실제 의미. 탭을 닫으면 끊길지 결정 |
| user(`userId`·`email`·`nickname`) | 메모리 + refreshToken과 같은 저장소 | 새로고침 뒤 셸이 이름을 바로 그릴 수 있게 |

**잔여 위험**: refreshToken은 XSS 한 번에 유출되면 새 accessToken을 계속 받을 수 있는 자격증명이다 — accessToken보다 값이
크다. 그래도 저장소에 두는 이유는 "로그인 상태 유지"가 그것을 요구하고, HttpOnly 쿠키는 Gateway가 쿠키를 발급하지 않는
현 아키텍처(`client.ts` "Cookie 전송만으로 인증됐다고 보지 않는다")와 충돌하기 때문이다. 의존하는 서버 완화: AUTH-05
Rotation(사용된 토큰 즉시 폐기), 비밀번호 재설정 시 전체 세션 폐기. 소비된 토큰 재제시 시 전체 세션 차단은 BE-040.
가입 직후는 토글이 없어 항상 "유지"로 저장한다 — 온보딩이 이어진다.

키 하나 `apseogage.session`, JSON `{ refreshToken, user }`. 두 저장소 중 한쪽만 쓴다 — 저장할 때 다른 쪽을 지운다.
저장소 접근은 `try/catch`(차단·용량). 실패하면 메모리 세션만 남고 화면은 그대로 진행한다.

### 오류 문구

| 코드 | 위치 | 문구 |
| --- | --- | --- |
| `INVALID_CREDENTIALS` | 로그인 폼 아래 | 서버 message ("이메일 또는 비밀번호가 올바르지 않습니다.") — 어느 쪽인지 구분하지 않는다 |
| `EMAIL_ALREADY_EXISTS` | 이메일 입력 아래 | 서버 message + "로그인" 링크는 원본 위치(하단) 그대로 |
| `VALIDATION_ERROR` | `details[].field`가 있는 입력 아래, 없으면 폼 아래 | `details[].reason` |
| `RESET_TOKEN_EXPIRED`·`RESET_TOKEN_ALREADY_USED` | 새 비밀번호 폼 아래 | 서버 message + "재설정 링크 다시 받기" |
| `SERVICE_UNAVAILABLE`·네트워크 | 폼 아래 | "잠시 후 다시 시도해 주세요." |
| `RATE_LIMITED` | 폼 아래 | 서버 message (서버 미구현이지만 계약에 있다) |

비밀번호·토큰 값은 오류 문구·콘솔에 넣지 않는다 (NFR-008).

### 재설정 흐름

`ask`(이메일 입력) → `AUTH-13` 202 → `sent`(원본 안내) → 메일 링크 `/?token=…#reset-new`(해시에 쿼리를 붙이면 프로토타입 화면 판정이 깨진다) → `new` → `AUTH-14` 204 →
`login`으로. `sent`의 "다시 보내기"는 같은 이메일로 `AUTH-13` 재호출. `new`에 `token`이 없으면 제출 비활성 + 안내.
`new`는 마운트 때 토큰을 한 번 읽고 **주소창에서 지운다**(`history.replaceState`) — 일회용 토큰이 히스토리·공유 PC·Referer에
남을 이유가 없다 (NFR-008). 값은 컴포넌트 state에만 있다.
`sent` 안내 문구는 "계정이 있으면 재설정 링크를 … 보냈어요"로 바꿨다 — 원본 "보냈어요"는 계정 존재를 단정한다 (AUTH-13 202 규칙).

## API 영향

없음. 프론트가 계약 그대로 소비한다.

## DB 영향

없음.

## Event 영향

없음.

## 예외 상황

- 저장소 차단(사파리 프라이빗 등): 세션은 메모리에만. 콘솔 오류 없이 진행.
- 더블클릭: `pending` 동안 버튼 비활성. 회원가입은 같은 `Idempotency-Key`.
- `200`(멱등 재시도)과 `201` 모두 성공으로 다룬다.
- 로그인 성공 뒤 이동 중 언마운트: 상태는 스토어에 있으므로 손실 없음.

## 테스트 기준

| 테스트 | 확인하는 것 |
| --- | --- |
| `session.test.ts` | 유지 켬/끔에 따라 저장소 선택·다른 쪽 삭제, accessToken 미저장, 저장소 예외 무해 |
| `useLocalAuth.test.tsx` | 코드→문구·필드 매핑, 회원가입 재시도 시 같은 Idempotency-Key, 성공 뒤 새 키 |
| `auth-screens.test.tsx` | `/#login` 성공 → `#guide` 이동·세션 저장 / 401 문구 / `/#signup` 닉네임 포함 전송·동의 없이 비활성·409 표시 / `/#reset` 202 → sent / `#reset-new?token=` 204 → login / token 없음 비활성 |
| 시각 | 원본과 같은 420px 폼·간격. 추가 입력 1개와 오류 줄 외 구획 변화 없음 (구현 후 브라우저 확인 기록) |

## 검증 기록

- `vitest run`: 37 파일 / **443 테스트 통과** (신규 18: 세션 저장 3 · 훅·헬퍼 7 · 화면 흐름 8). `tsc -b`·`oxlint`·`vite build` 통과.
- 기존 `PrototypeV7App.test.tsx`의 두 기대를 바꿨다 — "회원가입 버튼이 처음부터 활성"(약관 자동 동의)과
  "로그인 버튼만 누르면 연결 안내로 이동"(서버 없는 가짜 성공). 둘 다 §요구사항과 차이에서 제거한 데모 동작이다.
  렌더 헬퍼에 `QueryClientProvider`를 감쌌다 — 앱과 같은 Provider 구성이다.
- 디자인 시스템 `Input`에 `useId`로 라벨-입력 연결(`htmlFor`/`id`)을 추가했다. 스크린리더·라벨 클릭·테스트 조회가
  이것에 의존한다 (FE-018 접근성 범위이지만 이 화면을 테스트하려면 필요했다). `onFocus`/`onBlur`를 consumer 것과
  함께 호출하도록 고쳤다 — 이전에는 consumer의 `onBlur`가 내부 포커스 상태 갱신을 덮어썼다.
- **브라우저 시각 대조 미수행.** 이 세션에는 브라우저가 없다. 마크업 변화는 (a) 회원가입에 "표시 이름" `Input` 1개,
  (b) 입력 아래 오류 한 줄(`--fs-xs`, `--danger-text`), (c) `div`→`form`(같은 style), (d) 버튼 문구의 진행 중 표시다.
  구획·폭(420/400)·간격·폰트는 원본 그대로다. MR 전에 `/#login`·`/#signup`·`/#reset`·`/?token=x#reset-new`를
  원본과 같은 viewport로 대조하고 결과를 여기 추가한다.
- 실제 Gateway→Auth 왕복은 미수행. fetch 스텁으로 계약 응답(200/201/202/204/401/409/410)만 확인했다.

## 독립 리뷰 반영 (2026-09-13)

요구사항·보안·테스트 3개 관점을 따로 돌렸다. CRITICAL·HIGH 없음. 고친 것:

| 지적 | 조치 |
| --- | --- |
| 재설정 토큰이 성공 후에도 주소창·히스토리에 남는다 (NFR-008) | `takeResetTokenFromLocation()` — 마운트 때 한 번 읽고 `history.replaceState`로 쿼리 제거 |
| `EMAIL_ALREADY_EXISTS`가 Spec은 "이메일 아래", 코드는 폼 아래 | `authFailure`가 그 코드를 `fields.email`로 매핑. 위치를 테스트로 고정 |
| 회원가입 규칙 체크리스트는 원본에 없던 구획 (프로토타입 계약 §공통 1) | 제거. 정책 안내는 placeholder에 남는다 |
| 버튼 `onClick`+`form onSubmit` 이중 배선 — Enter만 네이티브 검증이 끼어든다 | `onClick` 제거, 세 폼에 `noValidate`. 제출 경로는 `onSubmit` 하나 |
| refreshToken 저장의 잔여 위험이 Spec에 없다 | §세션 저장에 3줄 추가 (유출 영향·서버 완화 의존·HttpOnly 쿠키를 택하지 않은 이유) |
| 더블클릭·"다시 보내기"·필드 오류 위치·`keep=false` 미검증 | 화면 테스트 4개 추가 (총 445 통과) |
| `PrototypeV7App.test.tsx`의 `unstubAllGlobals`가 본문 끝에 있어 누출 가능 | `afterEach`로 이동 |

남은 권고(이 브랜치 밖): AUTH-01 요청 제한은 서버 미구현(S15P21A308-230). Refresh Token 저장 위치(FE 저장소 vs
HttpOnly 쿠키)는 Gateway가 쿠키를 발급하지 않는 현 구조와 묶인 결정이라 BE-040에서 다룬다.
