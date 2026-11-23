# 가정 확인 폼을 시스템 추정으로 미리 채우고, 세션이 없으면 로그인 화면으로 보낸다

작성일: 2026-09-22

Jira: 없음 — 운영 실측 대응 (2026-09-22)

근거 Requirement:
- **A — 가정 프리필**
  - FR-TWIN-009 (사용자는 비용 가정과 연동 기준·적용 범위·효력 기간을 확인·수정할 수 있어야 한다. **시스템 추정과 사용자 승인값을 구분**한다)
  - FR-TWIN-011 (실제·예정·추정·사용자 가정 출처를 구분한다. **색상 외 텍스트로도** 출처가 구분된다)
  - FR-TWIN-008 (미확인 원가를 확정값으로 표현하지 않는다. 누락 금액을 0으로 채우지 않는다)
  - FR-REC-002 (매출에서 수수료·공제를 제외한 정산 예정액을 표시한다. 원본 정산 자료와 계산 결과가 일치한다)
  - FR-REC-004 (매출액·정산액·정산 차이·정산 시차를 표시한다)
- **B — 세션 가드**
  - FR-AUTH-003 (시스템은 로그인 갱신·로그아웃·**만료**와 제공자 연결 해제를 처리해야 한다. **만료·해지된 자격증명으로 민감 요청을 수행할 수 없다**)

관련 API:
- TWIN-01 현재 Twin 조회 (`GET .../twins/{version}`) — `recurringOutflows` **읽기만**. 계약 불변
- REC-01 정산 목록 조회 (`GET .../settlements`) — **읽기만**. 계약 불변
- TWIN-04 가정 저장 (`PUT .../twins/current/assumptions`) — 요청 스키마 불변
- B 는 관련 API **없음** (클라이언트 라우팅만)

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-21-cost-projection-and-token-boundary.md`
- `docs/specs/2026-09-21-baseline-complete-months.md`

요구사항과 차이:
- 없음

API 변경 여부:
- **없음**

Event Contract 변경 여부:
- 없음

DB 변경 여부:
- 없음

---

> **이 Spec 은 두 변경을 함께 담는다.** 서로 다른 관심사지만 한 MR 로 나간다 (SDD §10).
> A 는 잘못된 가정값이 저장되는 원인을, B 는 그 잘못을 **진단조차 못 하게 만든 원인**을 없앤다.
> 2026-09-22 오전에 B 때문에 A 의 증상을 Twin 계산 버그로 오진하고 몇 시간을 썼다.

---

# A. 가정 확인 폼 프리필

## A-1. 왜 하는가 — 운영 실측

기본 예상 가정 확인 폼은 **처음 열면 전부 빈칸**이다. `assumptions.ts:68-93`:

```js
costs:    saved?.costs.map(...)    ?? [],   // 빈 목록
receipts: saved?.receipts.map(...) ?? [],   // 빈 목록
confirmations: { operatingCosts: 'UNKNOWN', receipts: 'UNKNOWN', ... }
```

그런데 **시스템은 이미 그 값을 관측해 확정해 두었다** (운영 business 2, 2026-09-22 실측):

| 시스템이 가진 값 | 출처 | 상태 |
|---|---|---|
| 급여 매월 10일 6,900,000 | `financial_twin_pattern` (12회 관측) | `CONFIRMED` |
| 임대료 매월 25일 2,900,000 | `financial_twin_pattern` (12회 관측) | `CONFIRMED` |
| 수수료 2.5% · 입금 2일 | `settlement_assumption` | `MODIFIED` (확정) |

### 실제로 무슨 일이 벌어졌나

빈칸을 채워 관문을 통과시키려고 **0이 입력됐다.** Twin 8(`twin_version_id=12`)에 저장된 값:

```json
"receipts": [{ "share": 1, "feeRate": 0, "delayDays": 0 }]
```

**카드 매출이 수수료 없이 당일 입금된다는 가정으로 12개월이 계산돼 있다.** 매출이 2.5%
과대계상되고 입금 시점이 2일 앞당겨졌다. 이 서비스는 "언제 돈이 부족한가" 를 계산하므로
**위험을 감추는 방향**의 오차다.

빈칸이 FR-TWIN-008 위반을 유발했다 — "누락 금액을 0으로 채우지 않는다" 를 지키려고 만든
관문이, 빈칸 때문에 사용자 손으로 0을 채우게 만들었다.

## A-2. 결정 — 값은 제안하고, 확인은 사람이 한다

FR-TWIN-009 가 요구하는 "시스템 추정과 사용자 승인값을 **구분**" 은 **시스템이 먼저
제안한다는 전제**다. 지금은 제안을 하지 않으므로 오히려 요구사항을 덜 지킨 상태다.

| 개념 | 누가 | 이번 변경 |
|---|---|---|
| **제안** | 시스템 | 관측·확정된 값을 `시스템 추정` 으로 표시해 미리 채운다 |
| **승인** | 사용자 | 7개 확인 토글은 **그대로 사용자가 누른다** |

### 확인 관문은 건드리지 않는다

`ApprovedBaselineProjector:73` 의 `ready = blockers.isEmpty()` 와
`checkConfirmations` 의 7개 `UNKNOWN` 판정을 **변경하지 않는다.**

`docs/requirements/FR-TWIN.md:20-21` 이 명시로 요구한다 — "비용·지급 일정·위험 결과가
부족하면 FR-TWIN-008에 따라 부분 결과와 `simulationReady=false` 를 표시한다. 누락 금액을
0이나 샘플로 채우지 않으며 신규 실행은 제한한다."

그리고 시스템이 아는 것은 정확히 **"과거 12번 나갔다"** 까지다. **"앞으로도 나간다"** 는
계약을 가진 사용자만 안다. 12개월 내내 임대료가 나갔어도 계약이 끝났으면 시스템은 알 수 없다.
그 상태로 예상을 확정하면 **없는 위기를 근거로 자금 결정을 하게 된다.**

**고칠 것은 "확인을 받는다" 가 아니라 "빈칸으로 받는다" 다.**

## A-3. 제안값을 어떻게 만드는가

### A-3-a. 운영 비용 — `twin.recurringOutflows` 에서

응답에 이미 필요한 것이 전부 있다 (`TwinViewService:104-107`):
`patternId` · `category` · `amount` · `frequency.dayOfMonth` · `effectiveFrom` · `effectiveTo`.

| `CostDraft` 필드 | 제안값 |
|---|---|
| `category` | 패턴의 `category` |
| `driver` | `FIXED` (반복 지출은 고정 금액이다) |
| `amount` | 패턴의 `amount` |
| `paymentDay` | 패턴의 `frequency.dayOfMonth` |
| `paymentMonthOffset` | `0` |
| `effectiveFrom` | **기준월 1일** — 패턴값(`2026-09-18`)이 아니다 |
| `effectiveTo` | 승인 기간 종료일 (기준월 +11개월 말일) |
| `cashTreatment` | `SEPARATE_PAYMENT` |
| `currentMonthPayment` | 지급일이 기준일보다 **이전이면 `PAID`, 이후면 `PENDING`** |
| `replacesRecurringPatternId` | 패턴의 `patternId` |

**`effectiveFrom` 을 월초로 올리는 이유.** `ApprovedBaselineAssumptions` 가
`wholeMonths` 를 요구하고, Projector 가 월 중간 기간에 `UNSUPPORTED_PARTIAL_COST_PERIOD`
blocker 를 붙인다. 패턴의 `2026-09-18` 은 **수집 시작일**이지 비용 발생 시작일이 아니다.
실제로 저장된 승인값도 `2026-09-01` 이다.

제안에서 제외하는 패턴:
- `direction != 'OUT'`
- `frequency.type != 'MONTHLY'` 또는 `intervalValue != 1`
- `frequency.dayOfMonth == null` (`paymentDay` 를 만들 수 없다)
- `amount == null`

### A-3-b. 정산 조건 — `GET .../settlements` 에서 역산

| `ReceiptDraft` 필드 | 계산 |
|---|---|
| `feeRate` | 채널별 `Σ feeAmount / Σ grossSalesAmount` |
| `delayDays` | 채널별 `expectedSettlementDate − salesDate` 의 최빈값 |
| `share` | 채널 `Σ grossSalesAmount / 전체 Σ grossSalesAmount` |

운영 실측 검산 (`settlement_expectation`, business 2):

```
CARD  gross 1,200,000  deduction 30,000  →  30,000 / 1,200,000 = 0.025
      sales 2026-09-23  expected 2026-09-25  →  2일
```

제안에서 제외하는 건:
- `grossSalesAmount == 0` (0으로 나눌 수 없다)
- 전체가 제외되면 **정산 제안을 하지 않는다** (빈칸 유지)

`share` 합이 `1` 이 되도록 마지막 채널에서 잔여를 흡수한다 —
`ApprovedBaselineAssumptions` 가 `Receipt shares must sum to one` 을 강제한다.

### A-3-c. 저장된 가정이 이미 있으면

`createDraft` 는 `saved` 를 우선한다. **이 순서를 바꾸지 않는다** — 사용자가 고친 값을
제안이 덮으면 안 된다.

대신 정산 **섹션**에 시스템 값을 같이 보여주고 `[이 값으로 채우기]` 버튼을 둔다.

```
시스템 추정: 비중 100% · 수수료 2.5% · 입금 2일 (관측된 정산 3건에서 계산)  [이 값으로 채우기]
```

칸마다 붙이지 않고 섹션에 한 번 둔다. 채널이 둘 이상일 때 저장된 행과 제안 행을 짝지을
방법이 없고(id 가 다르다), 비중 합계는 채널 전체가 함께 100% 여야 하기 때문이다.
그래서 `AssumptionFields.tsx` 는 고치지 않는다.

저장값과 제안이 같으면 이 줄을 띄우지 않는다 — 고칠 것이 없을 때 안내가 쌓이면 읽지 않는다.

**이것이 이번 변경에 반드시 포함된다.** business 2 는 이미 0%/0일이 저장돼 있어
프리필만으로는 교정되지 않는다.

---

# B. 세션이 없으면 로그인 화면으로 보낸다

## B-1. 왜 하는가 — 2026-09-22 오전 실측

`App.tsx:18-32` 에 **로그인 여부를 확인하는 코드가 없다.**

```js
const { restoring } = useSessionRestore()
if (restoring) return null
// ↓ 세션이 없어도 보호 화면을 그대로 그린다
<Route path="*" element={<PrototypeV7App />} />
```

`PrototypeV7App:362` 의 `live` 도 항상 켜져 있다.

### 그래서 무슨 일이 일어나나

세션이 사라진 상태로 `#dash-plan` 같은 보호 화면에 들어가면:

1. 화면이 정상적으로 그려진다
2. 모든 보호 API 가 `401` 로 튕긴다
3. 화면 전체가 **"자료 부족"**, 시뮬레이션 버튼이 **회색**
4. **"로그인이 풀렸다" 는 말이 어디에도 없다**

2026-09-22 오전 nginx 로그 실측 — 브라우저가 부른 요청이 전부 401:

```
GET /api/v1/businesses                            401
GET /api/v1/businesses/biz_.../twins/6            401
GET /api/v1/businesses/biz_.../diagnostics/summary 401
```

이 증상을 **Twin 계산 버그로 오진**했다. 게이트웨이 계약 검증·폴링 종료 조건·비용 프로젝션을
차례로 파고 MR 을 올렸다. 화면이 진실을 말해주지 않아서다.

### 언제 재현되나

- Access Token 수명 **30분** (`JWT_ACCESS_TTL_SECONDS:1800`)
- "로그인 상태 유지" 를 끄면 Refresh Token 이 `sessionStorage` 에 들어간다
  (`session.ts:24`) → **탭을 닫으면 사라진다**
- Refresh 가 `401` 로 실패하면 `runRefresh` 가 `clear()` 를 호출해 세션을 버린다.
  **버린 다음 아무 곳으로도 보내지 않는다**

## B-2. 팀이 정해 둔 동작을 바꾼다 — 사용자 결정 필요했던 항목

구현 중에 **기존 설계와 충돌**을 발견했다 (SDD §8).

`src/features/dashboard/__tests__/routes.test.tsx` 가 로그아웃 동작을 이미 고정해 두었다 —
세션이 없어도 보호 화면을 그리고, 각 기능이 개별 안내를 띄우고 버튼을 잠근다.
그런 안내가 앱 전체에 6곳 있다 (`diagnostic-summary/scope.ts:27`,
`simulation-history/management.ts:185`, `recurring-review/failure.ts:6`,
`ai-chat/useAiChat.ts:134`, `pages/ui/simulation.tsx:385`, `twin/TwinReport.tsx:29`).

즉 **안내가 없던 것이 아니라, 카드 하나에 묻혀 있어 "자료 부족" 과 구분되지 않았다.**

> **사용자 결정 (2026-09-22): 로그인 화면으로 보낸다.**
> 개별 안내보다 확실하며, 헷갈릴 여지를 없앤다. 기존 테스트는 새 규칙에 맞게 고친다.
> **박재명님이 정한 동작을 바꾸는 것이므로 MR 본문에 명시한다.**

## B-3. 결정 — `App.tsx` 한 곳에서 막는다

새 컴포넌트·새 Route·새 Context 를 만들지 않는다. 판정은 **실제 앱 셸(`App.tsx`)에만** 둔다.

```
세션 있음        → 요청한 화면 그대로
세션 없음 + 공개 → 요청한 화면 그대로
세션 없음 + 보호 → 'login'
```

**공개 화면** (로그인 전에 들어가는 곳):
`intro` · `login` · `oauth` · `signup` · `reset` · `reset-sent` · `reset-new` ·
`verify` · `verify-login`

**나머지 전부 보호 화면** — `business` · `guide` · `connect-*` · `sync` · `twin` ·
`twin-review` · `transaction-review` · `settlement-review` · `planned` · `first*` ·
`month-detail` · `sim-*` · `saved` · `aichat` · `dash-plan` · `mypage`

판정 신호는 `useSession` 의 `user` 다. `accessToken` 이 아니다 — 재발급 사이에
`accessToken` 은 잠깐 비지만 세션은 살아 있다. `user` 는 `signIn` 에서 채우고
`clear` 에서만 비운다.

`useSession` 은 zustand store 라 **세션이 도중에 끊기면 화면이 바로 전환된다.**
복원 중 깜빡임은 `App.tsx` 의 `restoring` 가 이미 막고 있다 (`useSessionRestore`).

### 왜 `PrototypeV7App` 이 아니라 `App.tsx` 인가

처음에는 뷰를 결정하는 `PrototypeV7App.fromHash` 에 넣었다. **테스트 55개가 깨졌다**
(베이스라인 162개 전부 통과 → 55 실패). 구조적인 이유가 있다.

`PrototypeV7App` 은 **디자인 하네스 겸용**이다. 테스트 18개 파일이 이것을 직접 렌더하며,
**의도적으로 로그아웃 상태**로 돌려 화면 구성만 검증한다. 그래서 둘 다 막힌다.

- 가드를 켜면 → 그 테스트들이 로그인 화면을 받는다
- 세션을 만들어 주면 → 카드 목록·Twin 조회가 실제로 나가면서 `카드 목록 다시 불러오기`
  같은 실패 화면이 뜬다 (실측 확인)

`App.tsx` 는 `main.tsx` 가 렌더하는 **유일한 운영 진입점**이고, 디자인 테스트는 이것을
거치지 않는다. 그래서 판정을 여기 두면 운영은 보호하고 디자인 테스트 18개는 건드리지 않는다.

### 해시 없는 주소는 공개다

해시가 없으면 앱이 인트로를 그린다. 처음 온 사람을 로그인으로 밀지 않는다.
**소셜 콜백도 해시가 없다** — OAuth 리다이렉트 주소에는 `#fragment` 를 쓸 수 없어
경로로 판정한다. 이 규칙 하나가 두 경우를 같이 덮는다.

### 화면이 해시를 따라오게 알린다

`replaceHash` 로 주소를 바꾸지만 `replaceState` 는 `hashchange` 를 일으키지 않는다.
첫 렌더에서는 해시를 바꾼 뒤 앱이 mount 하므로 문제가 없고, **쓰는 중 만료된 경우**에만
`hashchange` 를 직접 보내 화면을 옮긴다.

로그인 **성공** 시에는 아무것도 하지 않는다 — 그때 화면을 다시 mount 시키면 로그인 화면이
이어서 하려던 이동(본인인증·연결 안내)이 사라진다.

### 5xx 로 재발급이 실패하면 보내지 않는다

`runRefresh` 는 서버 장애·네트워크 오류에서 **세션을 버리지 않는다** — 14일짜리 로그인을
일시적 장애로 날리지 않기 위한 의도된 동작이다. 그때는 `user` 가 남아 있으므로
리다이렉트하지 않고 화면이 조회 오류를 표시한다. **이 동작을 바꾸지 않는다.**

---

## 4. 구현 범위

| 파일 | 변경 |
|---|---|
| `frontend/src/features/twin/assumptions.ts` | (A) 제안 생성 함수 추가, `createDraft` 에 제안 인자 추가 |
| `frontend/src/features/twin/TwinAssumptionsDialog.tsx` | (A) 정산 조회, 제안 조립, 전달 |
| `frontend/src/features/twin/assumptions.test.ts` | (A) 제안 계산 테스트 11개 |
| `frontend/src/app/App.tsx` | (B) 공개 화면 목록 · `needsLogin` 판정 · 로그인 해시로 교체 |
| `frontend/src/features/dashboard/__tests__/routes.test.tsx` | (B) 새 규칙에 맞게 로그아웃 동작 재작성 + 가드 테스트 12개 |
| `frontend/src/features/business/__tests__/business-screen.test.tsx` | (B) `/#business` 는 로그인 후 화면이므로 세션 전제 추가 |

새 파일·클래스·컴포넌트·Route·테이블·설정 항목·Migration·환경변수를 만들지 않는다.
`settlementApi.settlements` 와 `useSession` 을 그대로 재사용한다.
테스트도 기존 파일에 추가한다 (`assumptions.test.ts`, `PrototypeV7App.test.tsx`).

## 5. 제외 범위

| 제외 | 이유 |
|---|---|
| **확인 관문 완화** (`checkConfirmations` · `ready`) | FR-TWIN.md:20-21 이 명시로 요구한다 |
| **7개 확인 토글 자동 켜기** | 승인은 사용자 행위다. 값 제안과 승인은 다르다 |
| **당일 남은 매출 자동 입력** | FR-TWIN-008 — 누락 금액을 0으로 채우지 않는다. 오늘 장사가 끝났는지는 시스템이 모른다 |
| **대출·세금·기타 지급 `NONE` 자동 제안** | "지급이 없다" 는 부재의 주장이다. 관측으로 증명되지 않는다 |
| **현금 범위·중복 대사 제안** | 통장이 전부인지는 사용자만 안다 |
| **`recurringOutflows[].label` 채우기** | `TwinViewService:105` 가 `null` 로 박아 보낸다. 고치면 API 계약 변경 + `schema.d.ts` 재생성 + contract CI. 카테고리 한글명으로 대체한다 |
| **만료 안내 문구** (B) | 기존 `socialNotice` 는 `SocialAuth` 안에 렌더돼(`onboarding.tsx:456`) 위치가 맞지 않고, 새 경로를 만들면 `onboarding.tsx` 까지 번진다. **로그인 화면 자체가 이미 명확한 안내**다 — 지금은 "자료 부족" 이 거짓말을 한다 |
| **로그인 후 원래 화면 복귀** (B) | 현재 로그인 흐름은 `verify-login` → `guide` 로 고정이다. 복귀 경로는 별도 작업 |
| **`/dashboard` 미리보기 경로** (B) | `DashboardPreview` 는 보호 API 를 호출하지 않는다 (검색 0건). 보호 대상이 아니다 |
| **`simulationReady` 와 `readiness` 이중화 정리** | 별도 사안 — §10 에 남긴다 |
| **Twin 8 의 잘못된 정산값 교정** | 데이터 교정이지 코드 변경이 아니다. 구현 후 화면에서 `[적용]` → 저장 |

## 6. 핵심 설계

**(A) 순수 함수로 만든다.** 제안 생성은 입력(패턴 목록, 정산 목록, 기준일)만 받아 초안을
돌려주는 순수 함수다. 네트워크·상태를 갖지 않아 테스트가 계산만 검증한다.

**(A) 제안 실패가 폼을 막지 않는다.** `/settlements` 가 실패하거나 비어 있으면 정산 제안 없이
폼을 연다. 가정 확인이 정산 조회에 의존하면, 정산 조회 장애가 시뮬레이션 진입을 막는다.

**(A) 소수 정밀도.** 수수료율·비중은 기존 `ExactDecimal` / `stringifyExact` 경로를 그대로 쓴다.
`feeAmount / grossSalesAmount` 를 부동소수로 계산하면 `0.025` 가 `0.0249999…` 로 저장될 수 있다.
정수 나눗셈 결과를 문자열로 만들어 기존 경로에 넣는다.

**(B) 판정은 한 곳에만 둔다.** 화면마다 `if (!user)` 를 넣으면 한 곳만 빠져도 오늘의 증상이
재현된다. 뷰를 결정하는 `fromHash` 한 곳에서만 판정한다.

**(B) 목록은 공개 화면 쪽을 적는다.** 보호 화면 목록을 적으면 **새 화면을 추가할 때 빠뜨리면
보호가 안 된다.** 공개 목록을 적으면 빠뜨렸을 때 로그인 화면으로 가서 **안전한 쪽으로 실패**한다.

**트랜잭션·동시성·멱등성.** 해당 없음 — 읽기 전용 조회와 클라이언트 상태 조립이다.
저장은 기존 TWIN-04 경로(`If-Match` + `Idempotency-Key`)를 그대로 쓴다.

## 7. API · DB · Event 영향

| 구분 | 영향 |
|---|---|
| API 계약 | **없음.** 기존 두 엔드포인트를 읽기만 한다 |
| `frontend/src/shared/api/schema.d.ts` | **재생성 불필요** → contract CI 영향 없음 |
| DB | 없음 |
| Event | 없음 |
| 백엔드 서비스 | **없음** — Gateway / Financial / Auth / Simulation / AI / Notification 전부 무변경 |
| 인프라·환경변수 | 없음 |

## 8. 예외 상황

### A — 프리필

| 상황 | 동작 |
|---|---|
| `/settlements` 401 · 5xx | 정산 제안 없음. 폼은 정상 개방. 조회 오류를 폼 오류로 표시하지 않는다 |
| 정산 0건 | 정산 제안 없음 |
| `grossSalesAmount` 전부 0 | 정산 제안 없음 |
| 반복 패턴 0건 | 비용 제안 없음. 기존과 동일하게 빈 목록 |
| `dayOfMonth == null` 패턴 | 그 패턴만 제외 |
| 저장된 가정 존재 | 제안을 **자동 적용하지 않는다.** `[적용]` 버튼만 노출 |
| `currentMonthPayment` 추정이 틀림 | Projector 가 blocker 를 올린다. 조용히 틀리지 않는다 |
| 채널이 2개 이상 | 채널별 행을 제안하고 `share` 합을 `1` 로 맞춘다 |

### B — 세션 가드

| 상황 | 동작 |
|---|---|
| 세션 없음 + 보호 화면 해시 | 로그인 화면 |
| 세션 없음 + 공개 화면 해시 | 요청한 화면 그대로 |
| 세션 없음 + **소셜 콜백 경로** | `oauth` 그대로 — 로그인 전이므로 공개다. `isSocialCallbackPath` 판정이 세션 판정보다 앞에 온다 |
| 복원 중 (`restoring`) | `App.tsx` 가 이미 아무것도 그리지 않는다. 가드가 개입하지 않는다 |
| 사용 중 만료 → `clear()` | zustand 구독으로 화면이 로그인으로 전환된다 |
| 5xx 로 재발급 실패 | 세션 유지 → **리다이렉트하지 않는다.** 화면은 조회 오류를 표시 |
| 알 수 없는 해시 | 기존과 동일하게 `intro` |

## 9. 테스트 기준

### A — `frontend/src/features/twin/assumptions.test.ts`

**정상 흐름**
1. 반복 패턴 2건(급여 10일 690만 · 임대료 25일 290만) → 비용 제안 2건. `effectiveFrom` 이 기준월 1일, `replacesRecurringPatternId` 가 패턴 ID
2. 정산 3건(gross 1,200,000 / fee 30,000, 판매 09-23 → 입금 09-25) → `feeRate` 가 정확히 `0.025`, `delayDays` 가 `2`, `share` 가 `1`
3. 지급일 10일 · 기준일 22일 → `currentMonthPayment` 가 `PAID`. 지급일 25일 → `PENDING`

**실패 흐름**
4. 정산 목록이 비었으면 정산 제안 없음. 비용 제안은 그대로
5. `grossSalesAmount == 0` 인 건은 역산에서 제외
6. `dayOfMonth == null` 인 패턴은 제안에서 제외

**Edge Case**
7. `saved` 가 있으면 제안이 **적용되지 않는다** (저장값 보존)
8. 제안 후에도 7개 확인 토글이 전부 `UNKNOWN`
9. 채널 2개 → `share` 합이 정확히 `1`
10. 제안으로 만든 초안이 `draftPayload` 를 통과해 `ApprovedBaselineAssumptions` 검증을 만족한다

### B — `frontend/src/features/dashboard/__tests__/routes.test.tsx`

**실패 흐름 (가드가 막는 경우)**
11. 세션 없음 + `#dash-plan` · `#first` · `#transaction-review` · `#mypage` · `#saved` ·
    `#sync` → **전부 해시가 `#login` 이 되고 로그인 폼이 그려진다.** 보호 화면의
    `다른 계획 만들기` 버튼이 아예 없다 (회색으로 남지 않는다)

**정상 흐름 (가드가 비켜야 하는 경우)**
12. 세션 없음 + `#login` · `#signup` · `#reset` · `#intro` → 해시가 그대로다
13. 세션 없음 + **해시 없는 주소** → 해시가 `''` 로 유지된다. 처음 온 사람과 소셜 콜백을
    로그인으로 가로채지 않는다
14. 세션 있음 + `#dash-plan` → 대시보드가 그려진다 (기존 테스트가 검증)
15. 세션 있음 + 별칭 경로(`/diagnosis` · `/me`) → 해시 처리가 기존과 같다 (기존 테스트)

**Edge Case**
16. 화면을 보는 중 `useSession.clear()` → 해시가 `#login` 으로 바뀌고 로그인 폼이 그려진다

### 실행

```bash
cd frontend
npx tsc --noEmit
npm run lint
npm test
npm run build
```

**테스트를 실제로 실행한다.** 2026-09-21 에 두 번 테스트 없이 올려 Develop CI 를 깨뜨렸고,
두 번째는 다른 팀원이 고쳤다 (MR !484).

## 10. 남는 문제

1. **`simulationReady` 와 `readiness` 가 이중화돼 있다.** `TwinViewService:111` 의
   `simulationReady` 는 월별 비용·순현금흐름 유무만 보고 7개 확인을 보지 않는다.
   `:112` 의 `readiness.monthly` 가 설계된 관문이다. 프론트(`useTwin.ts:185`)는
   느슨한 쪽만 본다 — **가정을 확인하지 않아도 시뮬레이션이 열린다.**
   Twin 6(`has_approval = false`)에서 실증됨. `FR-TWIN.md:20-21` 의 "신규 실행은 제한"
   위반이다. 별도 Spec 이 필요하다.
2. **`recurringOutflows[].label` 이 `null`** — 드롭다운에 `rp_01M2SG…` 원문 ID 가 보인다.
   API 계약 변경이 필요하다.
3. **`remainingFixedCost` · `taxReserve` · `availableCash` 계산 로직 없음** —
   `docs/specs/2026-09-21-cost-projection-and-token-boundary.md` §6 에서 이어진다.
   "지금 쓸 수 있는 돈" 카드가 영구히 "자료 부족" 이다.
4. **로그인 후 원래 보려던 화면으로 돌아오지 않는다** — B 가 로그인 화면까지만 보낸다.
5. **`cashCoverage` 하드코딩** — `BaselineInputReader:80`. 월말 잔액·잔여 현금이 비어 있다.
