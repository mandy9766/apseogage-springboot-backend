# 연결된 로그인 수단 조회·해제 (FE-023)

작성일: 2026-09-13

Jira: S15P21A308-251 (FE-023)

근거 Requirement:
- FR-AUTH-011 — 사용자는 마이페이지에서 연결된 로그인 수단을 조회하고 **안전하게 해제**할 수 있어야 한다
- NFR-008 — 계좌번호·개인정보·CI·Token 원문을 로그·화면·API 응답에 남기지 않는다

관련 API:
- `AUTH-11` 연결된 로그인 수단 조회 · `AUTH-12` 로그인 수단 해제
- (이번 범위 아님) `AUTH-08`·`AUTH-09`·`AUTH-10` 본인인증·계정 연결

관련 Event:
- 없음

이전 Spec:
- [2026-09-13-local-auth-screens-fe001-1.md](2026-09-13-local-auth-screens-fe001-1.md) — 세션·`authFailure`·`Input` 사용 규칙을 그대로 따른다.
- [2026-09-11-portone-identity-verification.md](2026-09-11-portone-identity-verification.md) · 428 — 이 화면이 부르는 `AUTH-11`·`12` 를 만든 작업.

선행 의존성:
- S15P21A308-427·428 병합. 프론트 타입(`schema.d.ts`)에 `IdentitiesResponse`·`IdentityItem`·
  `IdentityUnlinkRequest`·`IdentityUnlinkResponse`·`Reauth` 가 그 커밋에서 생겼다.

## 고친 것

마이페이지 '연결' 탭의 로그인 수단 구획이 **통째로 하드코딩**이었다.

```
이메일   chulsoo.kim@example.com   사용 중   [비밀번호 바꾸기]
카카오   kakao_8842****            연결됨    [해제]
토스     연결하면 토스로도 …                  [연결]
...
본인인증  휴대폰 인증 · 2026.08.24   확인됨
```

이걸 `AUTH-11` 응답으로 바꾸고, '해제'를 `AUTH-12` 에 실제로 연결했다.

## 요구사항과 차이

- **'연결' 버튼은 채우지 않고 사유와 함께 비활성한다.** `AUTH-10` 계정 연결은 `AUTH-09` 에서
  `VERIFIED` 된 `identityVerificationId` 를 요구하고, 그 값을 받으려면 PortOne 브라우저 SDK 의
  `storeId`·`channelKey` 가 있어야 한다. **Secret 이라 임의로 만들지 않는다** (CLAUDE.md §9).
  버튼을 지우지도, 눌리는 것처럼 두지도 않는다 — `features/result-comparison/README.md` 가 세운
  선례("연동 전 버튼은 사유와 함께 비활성")를 따른다. 가짜 성공을 만들지 않는다.
- **'비밀번호 바꾸기' 액션을 뺐다.** 대응하는 계약이 없다. `AUTH-13`·`14` 는 메일 링크를 쓰는
  *재설정* 이지 로그인 상태에서의 *변경* 이 아니다. 없는 동작의 버튼을 남기지 않는다.
- **본인인증 줄에서 날짜를 지웠다.** `AUTH-11` 은 `identityVerified`(불리언)만 준다. 인증 *일시* 는
  계약에 없으므로 `2026.08.24` 같은 값을 만들지 않는다. `확인됨` / `미완료` 만 표시한다.
- **재인증은 `PASSWORD` 만 쓴다.** 계약은 `IDENTITY_VERIFICATION` 도 받지만 그쪽은 위와 같은
  이유로 막혀 있다. 비밀번호가 없는 계정(소셜 전용)은 해제 버튼을 누르면 **비밀번호를 묻는 대신**
  먼저 사유를 말한다.
- **해제 확인은 모달이 아니라 그 줄 아래로 펼쳐지는 입력이다.** 원본에 모달 컴포넌트가 없고,
  `Line` 이 이미 한 줄 단위라 그 아래로 여는 것이 기존 구조를 덜 흔든다.

API 변경 여부:
- 없음. Gateway·Auth 코드를 건드리지 않았다. 타입은 428 이 만든 것을 그대로 쓴다.

Event Contract 변경 여부:
- 없음.

## 목표

사장님이 마이페이지에서 **실제로 연결된** 로그인 수단을 보고, 쓰지 않는 수단을 비밀번호 확인을
거쳐 안전하게 뗄 수 있다. 뗄 수 없는 경우에는 그 이유를 그 자리에서 안다.

## 화면 규칙

- 식별자는 서버가 준 `maskedIdentifier` 를 **그대로** 쓴다. 화면에서 원문을 복원하지 않는다 (NFR-008).
- 비밀번호 입력값은 이 화면 state 에만 둔다. `authFailure` 는 서버 `message`·`details` 만 읽으므로
  입력값이 오류 문구에 섞이지 않는다.
- 해제 가능 여부의 화면 판정(`unlinkBlockedReason`)은 **안내일 뿐이고 판정은 서버가 한다.**
  화면이 막지 못한 경우도 서버가 `409 LAST_IDENTITY_NOT_REMOVABLE`·`401 REAUTH_REQUIRED` 로 거절한다.
- 목록을 못 불러오면 그 사실을 말한다. 샘플로 채우지 않는다.
- 같은 화면의 계좌·카드 구획에도 '해제' 가 있어, 로그인 수단 목록에 `role="group"` +
  `aria-label="로그인 수단"` 을 줬다. 확인 버튼은 보이는 글자("해제")를 유지하되
  `aria-label` 로 어느 수단인지 구분한다.

## 미결 — 해제 후 세션

`AUTH-12` 응답에는 새 토큰이 없다 (`AUTH-10` 은 준다). **지금 로그인에 쓴 수단을 해제했을 때
세션이 어떻게 되는지 계약이 정하지 않았다.**

이번 구현은 **세션을 임의로 끊지 않고 목록만 다시 읽는다.** 정해지지 않은 것을 화면이 먼저
결정하지 않는다. 계약이 정해지면 그때 맞춘다.

## 변경 파일

- 생성 `frontend/src/features/identity/{api.ts,useIdentity.ts,index.ts}`
- 생성 `frontend/src/features/identity/__tests__/{useIdentity.test.tsx,identity-screen.test.tsx}`
- 수정 `frontend/src/pages/ui/diagnostics.tsx` — MyPage 로그인 수단 구획과 본인인증 줄만

## 검증 기록

2026-09-13. 브랜치 `feature/fe-identity-management-S15P21A308-251`.

```
cd frontend && npx tsc --noEmit          # 통과
cd frontend && npm run lint              # 통과 (oxlint)
cd frontend && npm run test -- --run     # 39 files · 459 tests, 실패 0
```

`src/features/identity` 만: **14개 통과**.

`diagnostics.tsx` 는 파일 전체가 `@ts-nocheck` 라 타입 검사가 닿지 않는다. 화면 동작은
`#mypage` 렌더 테스트로 잡았다 — 마스킹 식별자 표시, 데모 값 부재, 본인인증 여부, 비활성 안내,
해제 요청 본문, 재인증 실패, 마지막 수단 차단, 목록 조회 실패.

**실행 중인 실제 서버로는 검증하지 않았다.** 서버는 전부 `fetch` 스텁이다. 시각 대조도 하지 않았다.

---

## 2026-09-13 (2) — 본인인증·계정 합치기 (AUTH-08·09·10)

위 1차 작업은 **조회·해제만** 했고 '연결'을 비활성으로 남겼다. 그 결과
**PortOne CI 통합이 한 번도 실행되지 않는 상태**였다 — `SocialAccountResolver.createAndOpen()`
주석대로 "이메일이 같아도 붙이지 않고, 합치려면 본인인증·CI 확인을 거친다"(BR-025·026)인데,
그 유일한 통로를 여는 화면이 없었기 때문이다. 이번에 그 통로를 연다.

근거 Requirement: `FR-AUTH-007`·`FR-AUTH-008`·**`FR-AUTH-009`**·**`FR-AUTH-010`**

### 설계 결정

- **'연결' 버튼을 제공자 줄마다 두지 않는다.** `AUTH-10` 은 제공자를 골라 붙이는 것이 아니라
  **CI 가 같은 계정을 합치는 것**이다. 시작점은 '본인인증' 하나이고 합칠 대상은 서버가 CI 로 찾는다.
  제공자 줄은 "본인인증으로 합칠 수 있어요" 안내만 단다.
- **동의를 미리 켜두지 않는다** (`FR-AUTH-009`). 병합은 되돌릴 수 없고 계약도 `consent` 없이는
  `422 CONSENT_REQUIRED` 로 거절한다. 334 에서 약관 자동 동의를 제거한 것과 같은 이유다.
- **SDK 성공을 인증 성공으로 보지 않는다.** 판정은 `AUTH-09` 가 PortOne 서버에 물어서 한다.
  `422 VERIFICATION_FAILED` 면 합치기 화면을 열지 않는다 (`FR-AUTH-010`).
- **취소와 실패를 구분한다.** 사용자가 창을 닫으면 `AUTH-09` 를 부르지 않고 끝낸다 — 취소는 오류가 아니다.
  `verificationFailureMessage` 가 `authFailure` 와 달리 SDK 사유를 살려 보여준다.
- **`linkable: false` 는 실패가 아니다.** "본인인증을 마쳤어요. 합칠 다른 계정은 없었어요."
- **연결 성공 시 재발급 토큰으로 세션을 바꾼다.** 해제(AUTH-12)와 달리 `AUTH-10` 은 토큰을 주고
  "기존 계정의 세션은 모두 끊긴다"고 계약이 정해 두었다. 응답에 `user` 가 없어 기존 사용자 정보는 유지한다.
- **키를 번들에 박지 않는다.** `storeId`·`channelKey` 는 `AUTH-08` 응답이 준다 (CLAUDE.md §9).
  `portone.ts` 가 SDK 경계를 격리하고 `setIdentityVerifier` 로 테스트가 갈아끼운다.

### 검증 한계

**실제 PortOne 인증 창은 사람이 휴대폰 번호를 입력해야 해 자동화할 수 없다.** SDK 경계까지는
호출 인자를 단언하고, 그 뒤(성공·취소·실패·`linkable` 양쪽·`CI_MISMATCH`)는 스텁으로 검증했다.
**실물 휴대폰 인증은 수행하지 않았다.**

### 검증 기록 (2차)

```
cd frontend && npx tsc --noEmit          # 통과
cd frontend && npm run lint              # 통과
cd frontend && npm run test -- --run     # 40 files · 467 tests, 실패 0
```

`src/features/identity` 만: **22개 통과**. 브라우저(headless Chrome)로 마이페이지에
'본인인증' 버튼과 제공자 안내가 뜨는 것을 확인했다.

---

## 2026-09-13 (3) — 본인인증의 자리를 가입 직후로 옮김

2차에서 본인인증 시작점을 **마이페이지에만** 두었다. 잘못된 자리였다. 같은 사람이 이메일로 가입한 뒤
카카오로 처음 들어오면 그 순간 계정이 둘이 되는데, 마이페이지는 그 사람이 나중에 찾아가야 하는 곳이다.
그 사이 두 번째 계정 위에 사업장·데이터가 쌓인다. **합칠 기회는 계정이 만들어진 직후, 사업장을 만들기
전에** 주어야 한다.

`AUTH-08` 이 `Authorization: Bearer` 를 요구하므로 세션이 열린 *뒤*에만 부를 수 있다 — 그래서
가입 *전*이 아니라 가입 *직후* 다.

### 흐름

```
signup ──→ verify ──→ business ──→ guide
login  ──────────────→ business          (기존 사용자, 이미 인증했거나 건너뛴 사람)
social first login (isNewUser) ──→ verify   ← FE-001-2(335) 가 버튼을 붙일 때 이 자리로 보낸다
```

- `#verify` — `prototypeWindow.VerifyScreen`. SignupScreen 과 같은 마크업(폼 420 · Button lg full · 동의 체크).
- 세 단계: 시작(본인인증하기 / 나중에 할게요) → 합칠 계정 없음(계속하기) / 있음(동의 → 계정 합치고 계속하기 / 합치지 않고 따로 쓸게요).
- 마이페이지의 본인인증은 **건너뛴 사람의 fallback** 으로 남긴다. 두 자리가 같은 훅(`useIdentityVerification`·`useLinkIdentity`)을 쓴다.

### 브랜치

251 을 336 위로 리베이스했다. `verify` 가 `business` 앞에 와야 하는데 `business` 는 336 에만 있었다.
251 의 기존 커밋은 `PrototypeV7App`·`onboarding.tsx` 를 건드리지 않아 충돌 없이 올라갔다.
**MR 은 336 병합 뒤에 낸다.**

### 검증 (3차)

```
cd frontend && npx tsc --noEmit && npm run lint   # 통과
cd frontend && npm run test -- --run             # 43 files · 490 tests, 실패 0
```

`#verify` 테스트 7건: 초기 상태에서 서버 호출 없음 · 건너뛰기 → `#business` · 합칠 계정 없음 → 계속하기 ·
동의 전 합치기 비활성 · 동의 후 AUTH-10 → 새 토큰 → `#business` · 따로 쓰기 → 연결 미호출 · 취소 → AUTH-09 미호출.
334 의 가입 흐름 단언을 `#business` → `#verify` 로 갱신했다(로그인은 그대로 `#business`).

**여전히 실물 휴대폰 인증은 수행하지 않았다.** 소셜 첫 로그인 → `#verify` 연결은 335 가 버튼을 만들 때 붙인다.

---

## 2026-09-13 (4) — 모달·로딩 장면 · "합치기 404"의 진짜 원인

### 화면

`#verify` 를 **한 화면 + 모달 세 개**로 바꿨다. 1번 화면(본인인증을 해주세요)은 항상 깔려 있고,
그 위에 상태별 모달이 뜬다. 모달은 simulation 의 확인 다이얼로그(`PrototypeDialog` · scrim · 460 ·
radius 20 · `lfRise`)와 같은 오버레이·카드를 그대로 쓴다.

| 상태 | 모달 | 닫기 |
|---|---|---|
| 인증 창 열림 (`verify.isPending`) | 3D 장면 + "본인인증을 진행하고 있어요" | **불가** — PortOne 창을 끝내거나 취소해야 돌아온다 |
| 인증 완료 · 합칠 계정 없음 | "본인인증을 마쳤어요" → 계속하기 | 닫으면 계속하기와 같다 |
| 인증 완료 · 합칠 계정 있음 | 후보(마스킹 이메일·제공자) + 동의 + 합치기 / 따로 쓰기 | 닫으면 따로 쓰기와 같다 |

3D 장면은 simulation 의 기존 문법(`perspective` · `lfDisc` · `lfOrbit` · `lfFloatCard`)만 쓴다 —
새 키프레임·라이브러리 없음. 장식이라 `aria-hidden` 이고 상태는 `role="status"` 문장이 전한다.
`prefers-reduced-motion` 은 기존 `.prototype-dialog-overlay *` 규칙이 이미 끈다.

### "합치기를 누르면 요청하신 정보를 찾을 수 없습니다"의 원인

**코드 버그가 아니었다.** 로컬에 서버가 두 세트 떠 있었고 브라우저(5173 → 8080 → 8084)가
**428 이전 Auth 빌드**를 봤다. 그 빌드에는 `AUTH-08·09`(427)는 있고 `AUTH-10 /internal/auth/identities/link`(428)가
없어, Spring `NoResourceFound` → `RESOURCE_NOT_FOUND` "요청하신 정보를 찾을 수 없습니다." 가 그대로
Gateway 를 지나 화면에 왔다. 화면의 `por***@example.com` 은 더미가 아니라 이니시스 **테스트 채널이 모든
사용자에게 같은 테스트 CI** 를 돌려줘 user 1(427 실연동 계정)과 일치한 실제 결과다.

조치: 8080·8084 를 현재 트리로 재시작하고 별도로 띄웠던 8090·8094·5199 를 내려 스택을 하나로 만들었다.

### 남긴 관찰 (LOW, 428 몫)

Auth 버전이 다른 두 프로세스가 Redis 를 공유하면, 옛 빌드가 쓴 `auth:iv:*` 기록(`verified:true`, `ownCiConfirmed` 없음)을
새 빌드가 `boolean ownCiConfirmed` 로 읽지 못해 `503 SERVICE_UNAVAILABLE` 이 난다. 운영은 단일 버전이라
발생하지 않지만, 롤링 배포 중에는 같은 상황이 된다. `ownCiConfirmed` 를 `Boolean`(기본 false) 로 받거나
`FAIL_ON_NULL_FOR_PRIMITIVES` 를 끄는 것이 맞다 — 428 MR 코멘트로 넘긴다.

### 검증 (4차)

```
cd frontend && npx tsc --noEmit && npm run lint   # 통과
cd frontend && npm run test -- --run             # 아래 실행 기록
```

모달·로딩 테스트 2건 추가: 인증 중 닫을 수 없는 모달 + `role=status` + 뒤 화면 유지 · 후보 발견 시 모달.
**모달 상태는 headless 로 클릭할 수 없어 스크린샷을 찍지 못했다.** 오버레이·카드 스타일은 승인된 다이얼로그에서 그대로 복제했다.

실행 기록 (4차): `tsc`·`oxlint` 통과 · **44 files · 496 tests, 실패 0** (`#verify` 9건 포함).
로딩 모달의 `label` 은 제목과 같게 둔다 — Radix `Dialog.Title` 이 있으면 접근성 이름은 제목 텍스트가 되어
`aria-label` 이 밀린다. 둘이 다르면 스크린리더가 듣는 이름과 코드가 적은 이름이 갈린다.

---

## 2026-09-13 (5) — 필수 인증 · 로그인 후 분기 · 같은 방식 충돌 · 로그아웃

- **"나중에 할게요"를 뺐다.** 본인인증은 최초 1회 필수다. 이미 인증한 계정은 `VerifyScreen` 이 AUTH-11 의
  `identityVerified` 를 보고 묻지 않고 통과시킨다 — 그래서 마운트 때 AUTH-11 을 한 번 읽는다.
- **로그인 → `#verify-login`.** 미인증 계정에는 "본인인증이 필요해요 · 최초 1회만 하면 돼요"를 띄우고, 인증한
  계정은 바로 `#business` 다. 가입 → `#verify` 는 항상 인증한다.
- **같은 방식 충돌.** 후보 계정에 내 로그인 방식(예: 이메일)이 이미 있으면 한 사람에게 같은 방식이 둘 붙을 수
  없어 합칠 수 없다(서버 `409 ALREADY_LINKED`). 죽은 합치기 버튼을 두지 않고 **"기존 계정으로 로그인하기"** 를
  안내한다. 화면이 미리 판정하고(내 수단 ∩ 후보 수단), 서버 409 도 같은 안내로 바꾼다.
  이니시스 테스트 채널은 모든 사용자에게 같은 CI 를 주므로 **이메일로 가입한 모든 계정이 user 1 과 이 상황**이다.
  CI 행은 사람당 하나라 두 번째 계정의 `identityVerified` 는 `false` 로 남는다 — 마이페이지 "미완료"는 정상이다.
- **로그아웃 (AUTH-07).** 마이페이지 헤더에 버튼. 서버 응답과 무관하게 메모리 세션을 지우고 `#login` 으로 간다.
  Access Token 은 무상태 JWT 라 폐기되지 않고 만료(30분)까지 유효하다 — 계약이 그렇게 적혀 있다.

### 검증 (5차)

`tsc`·`oxlint` 통과 · **44 files · 498 tests, 실패 0**. `#verify`/`#verify-login` 11건: 건너뛰기 없음 · 인증 완료 모달 ·
동의 전 차단 · 동의 후 세션 교체 · 따로 쓰기 · 취소 · 방식 충돌 안내 · 서버 409 → 같은 안내 · 인증된 계정 자동 통과 ·
미인증 최초 1회 안내 · 로딩 모달. 334 의 로그인 흐름 단언을 `#business` → `#verify-login` 으로 갱신했다.

---

## 2026-09-13 (6) — 충돌 안내에 비밀번호 재설정 · 마이페이지 프로필을 로그인 사용자로

- **충돌 모달에 "그 계정의 비밀번호를 잊으셨나요? 재설정하기"** 를 더했다 (→ `#reset`, AUTH-13). 이메일 계정이
  이미 있는데 여기 왔다면 대개 비밀번호를 잊은 경우다. 마스킹 이메일만 알기에 주소는 사용자가 직접 넣는다.
- **마이페이지 프로필 헤더**의 `김철수 사장님 · chulsoo.kim@example.com · 010-1234-5678` 데모 값을 로그인 응답의
  `user.nickname`·`user.email` 로 바꿨다. 전화번호는 어느 계약도 주지 않아 표시하지 않는다. 이메일이 없는(소셜)
  계정은 "이메일 미등록" 이다 — 값을 지어내지 않는다. `AUTH-06 /users/me` 없이도 세션 값으로 충분하다.

### 왜 `por***@example.com` 이 계속 나오는가 (코드 문제 아님)

KG이니시스 통합인증 **테스트 모드는 공용 테스트 상점**이라 (427 Spec 326행) 누가 인증해도 **같은 CI** 가 온다.
그 CI 의 소유자는 427 실연동 때 만든 user 1(`portone-check-…@example.com`) 이므로, 이메일로 가입한 모든 계정이
user 1 과 "같은 사람"으로 잡히고, 둘 다 이메일 방식이라 합칠 수 없다. 사용자 데이터가 아니며 실제 채널에서는
본인 휴대폰 CI 로만 매칭된다. **카카오↔이메일 합치기는 카카오 로그인(FE-001-2 · 335)이 붙어야 볼 수 있다.**

### 검증 (6차)

`tsc`·`oxlint` 통과 · **45 files · 501 tests, 실패 0**. 추가: 충돌 → 재설정 이동 1건, 마이페이지 프로필 2건
(로그인 사용자 표시·데모 값 부재 / 이메일 없음 → 미등록).

---

## 2026-09-14 — 본인인증을 회원가입 폼 안으로 (AUTH-15·16 신설)

가입이 **끝난 뒤** 별도 화면에서 인증하던 것을, 회원가입 폼 **안에서** 마치고 인증해야
[가입하고 시작하기]가 열리게 바꿨다. 흔한 가입 폼의 "이메일 인증" 자리와 같은 구조다.

막고 있던 것: `AUTH-08` 이 `Authorization` 필수라 가입 전에 부를 수 없었다. **서버를 고쳐 열었다.**
`AUTH-02`·`AUTH-08` 모두 최주연 담당(BE-002·BE-046)이라 계약 변경 권한이 있다.

### 계약 변경

- **신설 `AUTH-15`** `POST /auth/signup-verifications` (공개) — 본문 없음. purpose 는 경로가 `SIGNUP` 으로 고정
- **신설 `AUTH-16`** `POST /auth/signup-verifications/{id}/verify` (공개)
- **`AUTH-02`** 본문에 선택 필드 `identityVerificationId`, 새 오류 `409 CI_ALREADY_REGISTERED`

### 설계 결정

- **경로를 나눴다.** `AUTH-08·09` 를 공개로 바꾸면 로그인 상태의 `ACCOUNT_LINK` 까지 인증이 풀린다.
  `SIGNUP` purpose 는 `PURPOSES` 집합에 넣지 않아 `AUTH-08` 로는 만들 수 없고, 기록은 사용자 없음이라
  `AUTH-10`·`12` 가 쓸 수 없다.
- **CI 보호값을 10분 기록에 담는다** (`Pending.ciHash`). 가입 전에는 붙일 사용자가 없어 CI 행을 만들 수 없고,
  가입 트랜잭션 안에서 PortOne 을 다시 부르면 네트워크가 멈추는 동안 행 잠금을 쥔다. 원문이 아니라
  DB `identity_hash` 와 같은 HMAC 이다.
- **CI 주인이 이미 있으면 계정을 만들지 않는다** (`409`). 만든 뒤 합치는 것보다 안전하다 (FR-AUTH-009).
  화면은 로그인·비밀번호 재설정으로 보낸다.
- **`identityVerificationId` 는 선택 필드다.** 필수로 만들면 소셜 가입·기존 클라이언트가 한꺼번에 깨진다.
  강제는 화면이 한다.
- 한 번의 인증은 한 번만 쓴다 — 가입 성공 시 기록을 지운다.

### 흐름

```
signup(폼 안에서 본인인증) ──→ business ──→ guide
login ──→ verify-login(미인증이면 최초 1회) ──→ business
social first login ──→ verify (기존 화면 유지 — 소셜은 첫 로그인에 이미 세션이 생긴다)
```

### 처리율 제한 — 넣지 않았다 (의도)

`AUTH-15` 는 토큰 없이 부를 수 있고 PortOne 본인인증은 건당 과금이다. **지금은 이니시스 테스트
모드라 호출이 무료**여서 넣지 않기로 했다(사용자 결정). `IdentityVerificationService.startForSignup`
에 `ponytail:` 주석으로, API 문서에 경고로 남겼다. **실 채널 전환 전 IP 당 제한이 반드시 필요하다.**

### 검증

```
./gradlew :auth-service:test :gateway-api:test   # auth 363 · gateway 190, 실패 0
cd frontend && npx tsc --noEmit && npm run lint  # 통과
cd frontend && npm run test -- --run             # 45 files · 502 tests, 실패 0
```

기존 테스트 갱신: 가입 흐름 3건이 인증 단계를 거치도록, Auth 단위·통합 테스트의 `signupIdempotent`
호출부가 새 파라미터를 받도록. **실물 휴대폰 인증은 여전히 수행하지 않았다** — SDK 경계는 스텁이고
서버 판정은 실제 코드로 검증했다.

### 실서버 확인에서 잡은 버그 (2026-09-14)

`startForSignup` 이 `start()` 를 거쳐 `requireSupported` 에 걸렸다 — `SIGNUP` 을 `PURPOSES` 에서
**일부러 뺐는데** 그 검사를 우회하지 않아 공개 경로가 `400 지원하지 않는 값입니다` 로 죽었다.
발급 본체를 `issue()` 로 분리해 공개 경로만 그것을 직접 부르게 고쳤다.

**단위 테스트가 이 경로를 덮지 않아 전부 통과한 채로 나갔다.** 5건을 추가했다: 사용자 없이 발급 ·
`AUTH-08` 로는 `SIGNUP` 을 만들 수 없음 · 가입 전 검증이 CI 행을 만들지 않고 보호값만 남김 ·
로그인용 건을 가입에 못 씀 · `VERIFIED` 아닌 건에서 CI 를 못 꺼냄.

실서버 확인 (8080 → 8084, 현재 트리):

| 요청 | 결과 |
| --- | --- |
| `AUTH-15` 토큰 없이 | **201** · `iv_…`·`storeId`·`channelKey` |
| `AUTH-08` 토큰 없이 | **401** — 기존 경로는 그대로 보호된다 |
| `AUTH-16` (SDK 인증 전) | `502 PORTONE_UNAVAILABLE` — PortOne 이 모르는 식별자라 정상이다.
  427 이 정한 대로 PortOne 의 400·401·403·404 는 모두 502 로 닫는다. curl 만으로는 여기까지다 |

---

## 2026-09-14 (2) — 테스트 채널·메일 부재를 우회하는 임시 플래그 2개

실서버로 가입을 처음부터 끝까지 밟아 보니 **두 군데서 길이 끊겼다.** 둘 다 코드 결함이
아니라 외부 조건이다 — PortOne 이 테스트 채널이고, 메일 발송이 아직 없다.

여기서 추가한 것은 **요구사항을 만족시키는 구현이 아니라 그것을 일시적으로 비활성화하는
플래그**다. 둘 다 기본값이 꺼짐이고 `application-local.yml` 에서만 켠다. 운영으로
나가면 안 되는 부채이므로 아래에 지울 조건을 함께 적는다.

### (1) 공용 CI — 두 번째 가입이 막힌다

`apseogage.auth.identity.shared-ci-test-mode` (env `PORTONE_SHARED_CI_TEST_MODE`)

> 외부 조건이라 연동 미결 목록에도 남겼다 — `docs/integration/open-issues.md` **OI-041**.
> 실채널 발급 시 그 항목을 닫으면서 플래그를 지운다.

PortOne **테스트 채널은 누가 인증하든 같은 CI 를 준다.** 그래서 팀원이 다른 이메일로
가입해도 `registerNewUser` 의 `ownerOfCi` 검사에 걸려 `CI_ALREADY_REGISTERED` 가 났고,
화면은 계약대로 "이미 가입된 계정" 을 띄우며 제출을 막았다 (화면 동작은 정상이다).

켜면 `IdentityVerificationService.protect(rawCi, scope)` 가 원문에 scope 를 섞는다.
scope 는 경로마다 다르다 — 로그인 상태의 검증(AUTH-09·12)은 `userId` 라 같은 사용자의
재인증이 계속 같은 값이 되고, 가입 전 검증(AUTH-16)은 `identityVerificationId` 라
가입마다 새 값이 된다. **본인인증 자체(PortOne 서버 조회 · `VERIFIED` 확인)는 그대로
강제한다.** 완화 대상은 CI 의 유일성뿐이다.

**켜진 동안 성립하지 않는 것**
- `FR-AUTH-009` 1 CI = 1 사람. 같은 사람이 계정을 여러 개 만들 수 있다
- `AUTH-10` 계정 연결 후보가 **절대 잡히지 않는다** — 남의 CI 가 존재할 수 없다.
  연결 기능을 확인하려면 잠깐 꺼야 한다
- 플래그를 끄면 이때 만든 계정의 CI 는 옛 scope 라 `AUTH-12` 재인증에 쓸 수 없다

**지울 조건** — 실채널 전환. 플래그·`scope` 파라미터를 함께 지우고 테스트 계정을 버린다.

### (2) 메일 미발송 — 재설정 링크를 받을 수 없다

`apseogage.auth.password-reset.expose-token-test-mode`
(env `PASSWORD_RESET_EXPOSE_TOKEN_TEST_MODE`)

`PasswordResetController` 의 메일 발송 자리는 `S15P21A308-416` 몫이라 비어 있다. Token 은
정상 발급돼 Hash 로 저장되지만 원문은 응답에도 로그에도 남기지 않고 버린다. 그래서
"메일을 보냈어요" 다음이 없고, [비밀번호 바꾸고 로그인]은 토큰이 없어 눌리지 않았다.

켜면 202 응답에 `resetToken` 을 담는다. 화면은 그것을 받으면 **메일 단계를 건너뛰고**
곧바로 새 비밀번호 단계로 간다 (`go(issued ? 'new' : 'sent')`). 메일 링크 토큰이 항상
우선이라 발송이 붙으면 이 경로는 저절로 죽는다.

**켜진 동안 성립하지 않는 것**
- `AUTH-13 §2` 계정 열거 방지. `resetToken` 의 유무가 계정 존재를 드러낸다
- **아무 이메일이나 넣어 그 계정의 비밀번호를 바꿀 수 있다.** 운영에서 켜지면 전 계정 탈취다

**지울 조건** — `S15P21A308-416` 메일 발송. 플래그·컨트롤러 분기·응답 필드·프론트
`useResetRequest.token` 을 함께 지운다.

### 계약 이탈

`docs/api-spec/endpoints/auth.md` AUTH-13 응답에 `resetToken` 은 없다. 운영 기본값에서는
`null` 이라 직렬화에서 빠지므로 계약과 같은 본문이고, 켰을 때만 필드가 는다.
명세에는 "테스트 모드 전용" 각주로만 적고 정식 필드로 올리지 않는다 — 지울 것이기 때문이다.

### 화면 문구

첫 화면이 "재설정 링크를 보내드려요" · [재설정 링크 받기] 였는데, 링크를 보내지 않는
경로에서는 거짓말이다. **모드에 따라 문구가 갈리지 않도록** 둘 다 맞는 말로 바꿨다 —
본문 "가입할 때 쓴 이메일을 알려주세요." · 버튼 [비밀번호 재설정하기]. "메일을 보냈어요"
단계의 문구는 그대로다. 그 화면은 실제로 메일을 보낸 경로에서만 보인다.

### 변경 파일

| 파일 | 변경 |
| --- | --- |
| `auth/application/IdentityVerificationService.java` | `protect(rawCi, scope)` · 기동 WARN |
| `auth/presentation/PasswordResetController.java` | 플래그 분기 · 기동 WARN |
| `auth/presentation/PasswordResetAcceptedResponse.java` | `resetToken` (NON_NULL) · `withToken` |
| `auth/resources/application{,-local}.yml` | 플래그 2개 — 기본 꺼짐 · `expose-token` 만 local 에서 켜짐 (2026-09-14 (3) 정정) |
| `.env.example` · `docker-compose.{local,prod}.yml` | local 만 env 전달 (기본 `false`) · prod 는 전달하지 않음 |
| `frontend/features/auth/{api,useLocalAuth}.ts` | `resetToken` 수신 · 스토어 보관 |
| `frontend/pages/ui/onboarding.tsx` | 메일 단계 건너뛰기 · 토큰 우선순위 · 문구 |

### 검증

```
./gradlew :auth-service:test :gateway-api:test   # 실패 0
cd frontend && npx tsc --noEmit                  # 통과
cd frontend && npx vitest run                    # 45 files · 503 tests, 실패 0
```

추가한 테스트 3건 — 같은 CI 라도 가입마다 다른 보호값(단위) · 테스트 모드면 `resetToken`
이 담기고 계정이 없으면 안 담김(API 경계) · 응답에 `resetToken` 이 오면 메일 단계를
건너뛰고 그 토큰으로 재설정(화면). **끈 상태의 기존 단언은 그대로 둔다** — 계정이 있든
없든 응답이 같다는 `resetRequestLooksIdenticalEitherWay` 가 곧 "꺼짐" 테스트다.

실서버 확인 (8080 → 8084, 로컬 profile):

| 요청 | 결과 |
| --- | --- |
| 기동 로그 | WARN 2건 — `shared-ci-test-mode` · `expose-token-test-mode` |
| `AUTH-13` 가입된 이메일 | **202** · `resetToken` 포함 |

**실물 휴대폰 인증으로 두 번째 가입을 끝까지 밟는 것은 수행하지 않았다** — 서버 판정은
실제 코드로 확인했고 SDK 경계는 스텁이다.

---

## 2026-09-14 (3) — 정정: "테스트 채널은 모두에게 같은 CI" 는 검증된 사실이 아니다 (S15P21A308-433)

위 2026-09-13 (5)·(6) 과 2026-09-14 (2) §(1) 의 "이니시스 테스트 채널은 누가 인증하든
같은 CI 를 준다" 는 **한 사람이 자기 휴대폰으로 여러 이메일을 가입하려다 막힌 관찰**에서
나온 추정이다. 같은 사람 → 같은 CI 는 FR-AUTH-009 의 정상 동작이고, 다른 사람의 휴대폰으로는
아무도 확인하지 않았다. 정본은 `docs/integration/open-issues.md` OI-041 (정정판) 이다.

이에 따라 바뀐 것:

| 항목 | 이전 | 현재 |
| --- | --- | --- |
| `shared-ci-test-mode` 기본값 | `application-local.yml` 에서 `true` | 어디서도 켜지 않음. env 로만 켠다 |
| 운영 차단 | `docker-compose.prod.yml` 이 env 전달, 기본 `false` | `application-prod.yml` 이 두 플래그를 `false` 로 고정 · compose 는 전달하지 않음 |
| `expose-token-test-mode` | `.env.example` 이 `false` 를 써서 dev 스크립트로 띄우면 local 기본값(`true`)이 덮였다 | `.env.example` 은 주석 처리 — local 기본값이 그대로 적용된다 |
| 기동 로그 | WARN 2건 | local 은 `expose-token-test-mode` WARN 1건 |

같은 이유로 2026-09-13 (6) "이메일로 가입한 모든 계정이 user 1 과 이 상황" 은 **개발자 본인의
계정들**에 한해 맞는 말이다. 다른 팀원은 각자 폰으로 가입하면 `201` 이어야 하며, 그렇지
않으면 OI-041 을 다시 연다.

### 함께 고친 것

- 가입 폼: AUTH-16 이 후보를 못 잡았는데 AUTH-02 가 `409 CI_ALREADY_REGISTERED` 를 돌려주면
  (사이에 같은 CI 로 가입된 경합) 오류를 숨기지 않고 안내를 띄운다.
- 계약 문서: `AUTH-02` 에 `identityVerificationId`·`409 CI_ALREADY_REGISTERED`, Internal
  `AUTH-I15`·`I16` 등록, `AUTH-I03`·`I07` 주석. 공개 등록 건수 16.
