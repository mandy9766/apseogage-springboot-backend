# 낡은 Twin 버전에 갇히지 않게 한다

작성일: 2026-09-22

Jira: 없음 — 운영 실측 대응 (2026-09-22)

근거 Requirement:
- FR-TWIN-003 (Twin 생성 기준 시점과 **버전을 관리**해야 한다. SimulationRun 에서 **사용 버전을 식별**한다)
- FR-TWIN-004 (신규 데이터나 사용자 수정 반영 시 새 버전을 생성해야 한다. 과거 Simulation 입력이 보존된다)
- FR-TWIN-009 (사용자는 가정을 **확인·수정할 수 있어야** 한다)
- FR-TWIN-011 (출처를 **색상 외 텍스트로도** 구분한다)

관련 API:
- TWIN-04 가정 저장 (`PUT .../twins/current/assumptions`) — **계약 불변.**
  `docs/api-spec/endpoints/twin.md:715` : "`If-Match` 불일치는 `409 VERSION_CONFLICT`.
  **조용히 덮어쓰지 않는다**"
- TWIN-01 현재 Twin 조회 (`GET .../twins/current`) — 읽기만. 계약 불변

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-22-assumption-form-prefill.md`

요구사항과 차이:
- 없음

API 변경 여부:
- **없음**

Event Contract 변경 여부:
- 없음

DB 변경 여부:
- 없음

---

## 1. 무슨 일이 있었나 — 2026-09-22 운영 실측

사장님이 가정을 확인·저장했는데 **화면이 계속 "가정 확인하고 준비하기" 로 되돌아갔다.**
아무리 저장해도 넘어가지 않았다.

nginx 로그 20분 집계:

```
16  twins/6                              200   ← 브라우저가 Twin 6 을 읽는다
16  baseline?twinVersion=6               200
 3  twins/current/assumptions            409   ← 저장이 거부된다
 1  baseline?twinVersion=8               200
```

`twins/current` 요청이 **0건**이다. 그리고 `sessionStorage` 를 직접 확인했다:

```
apseogage:twin-version:v1:["usr_...]    6
```

**최신은 Twin 8 인데 브라우저가 6 에 고정돼 있었다.** 그래서 저장이 `If-Match: 6` 을 보내고
서버가 `409 VERSION_CONFLICT` 로 거부했다. 계약대로 동작한 것이다 — 낡은 기준으로 만든
입력을 조용히 덮어쓰지 않았다.

### 고정은 어디서 박히나

`TwinAnalysis.tsx:103` — 분석(Sync)이 끝나면 그 결과 버전을 고정한다.

```js
onDone={(result) => {
  const version = Number(result.id)
  versionCursor(scope, version)
```

**이 자체는 의도된 기능이다.** 분석 결과를 그 버전 그대로 보여주기 위한 것이다
(`selection.ts` 주석: "Restored Jobs remain readable at their exact version").

### 진짜 문제는 둘이다

| 문제 | 결과 |
|---|---|
| **고정을 놓지 않는다** | 그 탭에서는 계속 낡은 버전만 읽는다. `sessionStorage` 라 탭을 닫아야 풀린다 |
| **낡았다는 사실이 화면에 없다** | 사장님이 "왜 또 확인하라고 하지?" 로만 경험한다 |

그리고 409 의 안내 문구가 이렇다:

> "다른 버전과 충돌했어요. 입력은 유지돼요. **최신 버전을 확인한 뒤** 내용을 다시 검토해 주세요."

**확인할 방법을 주지 않는다.** 실제로 사장님이 개발자도구로 `sessionStorage` 를 손으로
지워야 했다. 그건 사용자가 할 일이 아니다.

## 2. 결정

### ① `409 VERSION_CONFLICT` 를 받으면 고정을 놓고 최신을 다시 읽는다

**409 의 원인은 둘이다.** `docs/api-spec/endpoints/twin.md:680` :

> `409` | `VERSION_CONFLICT` **또는** 같은 키·다른 요청의 `IDEMPOTENCY_KEY_REUSED`

Gateway 도 둘을 함께 허용한다 (`RestTwinClient.java:20-22`). 처음에는 상태 코드만 보고
409 전부에서 고정을 놓게 만들었고, **기존 테스트가 깨졌다** —
`opens approved assumptions with unknown groups, keeps draft and idempotent retry after errors`
가 "409 뒤 같은 입력이면 **같은 멱등성 키로** 재시도한다" 를 단정한다. 그건 의도된 보호다.

**그래서 `code === 'VERSION_CONFLICT'` 일 때만 고정을 놓는다.** 다른 409 는 기존 문구와
멱등 재시도를 그대로 유지한다.

```
[확인하고 저장]
   ↓ 409 VERSION_CONFLICT
고정 해제 → 최신(Twin 8) 재조회
   ↓
"최신 기준으로 다시 불러왔어요. 내용을 확인하고 저장해 주세요."
입력값은 그대로 → 사용자가 다시 [확인하고 저장]
```

**자동으로 다시 저장하지 않는다.** 계약이 "조용히 덮어쓰지 않는다" 를 요구한다.
낡은 기준으로 만든 값을 새 기준에 그대로 밀어 넣으면 사용자가 보지 못한 변화를 승인하게 된다.
사용자가 한 번 더 누르는 것이 이 계약의 값이다.

### ② 고정된 버전을 보고 있으면 화면이 말해준다

```
지금은 분석 결과(Twin 6) 기준으로 보고 있어요.    [최신 기준으로 보기]
```

- **고정이 있을 때 띄운다.** 최신 번호는 함께 보여주지 않는다
- 글로 적는다 (FR-TWIN-011 — 색상 외 텍스트로도 구분)

**최신 번호를 안 보여주는 이유 — 구현 중 발견.** 처음에는 "(최신은 8)" 까지 넣으려고
고정 중에도 `twins/current` 를 한 번 읽게 했다. **기존 테스트가 깨졌다** —
`twin.test.tsx` 의 `keeps the completed version in memory if identifier storage is denied` 가
`expect(requests.some(r => r.url.endsWith('/twins/current'))).toBe(false)` 로
**"고정된 동안 current 를 부르지 않는다" 를 단정**한다. 분석 결과는 그 버전 그대로 읽혀야
한다는 계약이다.

**남의 불변식을 더 친절한 문구를 위해 깨지 않는다.** 어느 버전을 보고 있는지와 빠져나올
길만 있으면 사용자가 갇히지 않는다. 최신 번호는 눌러서 이동한 뒤 화면이 보여준다.

**이번 사고의 본질은 "조용히 낡은 것을 보여준 것"이다.** 숫자가 틀린 것이 아니라
어느 시점의 숫자인지 말하지 않은 것이다. FR-TWIN-003 이 "사용 버전을 식별한다" 고 요구한다.

### 채택하지 않은 대안

| 대안 | 기각 사유 |
|---|---|
| 고정 기능을 없앤다 | 분석 결과를 그 버전으로 읽는 의도된 기능이다. 없애면 Job 복원이 깨진다 |
| 409 뒤 자동 재저장 | **조용한 덮어쓰기.** `api-spec/endpoints/twin.md:715` 위반 |
| 고정에 만료 시간을 준다 | 분석 결과를 보는 중에 갑자기 화면이 바뀐다. 시간은 사용자 의도가 아니다 |
| 화면을 떠날 때 자동 해제 | 타당하나 Job 복원 의도와 부딪힌다. 확인이 필요해 §6 으로 분리 |
| 저장 시 `If-Match` 를 항상 최신으로 | 낡은 화면의 입력이 최신을 덮는다. 409 는 보호 장치다 |

## 3. 구현 범위

| 파일 | 변경 |
|---|---|
| `frontend/src/features/twin/selection.ts` | 고정 해제 함수 추가 (메모리 `Map` + `sessionStorage` 둘 다) |
| `frontend/src/features/twin/useTwin.ts` | 해제·재조회를 노출하고 "낡음" 을 판정한다 |
| `frontend/src/features/twin/TwinAssumptionsDialog.tsx` | 409 분기에서 ① 수행 |
| `frontend/src/features/twin/TwinReport.tsx` | `TwinNotice` 에 ② 배너. 모든 Twin 화면이 이것을 쓴다 |
| `frontend/src/features/twin/twin.test.tsx` | 테스트 6개 |

새 파일·컴포넌트·설정 항목·Migration·환경변수를 만들지 않는다.
기존 `versionCursor` · `useTwin` · `TwinNotice` 를 그대로 쓴다.

## 4. 제외 범위

| 제외 | 이유 |
|---|---|
| **고정 기능 제거** | 의도된 기능이다 (§2 대안표) |
| **화면 이탈 시 자동 해제** | `TwinAnalysis` 와 `job-cursor` 의 원래 의도를 건드린다. 작성자 확인이 필요하다 — §6 |
| **`job-cursor` 변경** | 같은 이유. 분석 Job 을 그 버전으로 읽는 용도가 있다 |
| **409 뒤 자동 재저장** | 계약 위반 (§2) |
| **백엔드 변경** | 서버는 계약대로 409 를 냈다. 고칠 것이 없다 |

## 5. 핵심 설계

**해제는 두 곳을 같이 지운다.** `versionCursor` 는 메모리 `Map` 을 먼저 읽고 없을 때만
`sessionStorage` 를 본다. `sessionStorage` 만 지우면 `Map` 의 값이 계속 이긴다.

**최신 재조회는 기존 조회 경로를 쓴다.** 고정이 풀리면 `queryKey` 의 버전이 `'current'` 로
바뀌어 `twins/current` 를 읽는다. 새 요청 경로를 만들지 않는다.

**고정된 동안 `twins/current` 를 부르지 않는다.** 기존 테스트가 단정하는 계약이다.
그래서 배너는 최신 번호를 말하지 않고 "어느 버전을 보고 있는지" 만 말한다.

**트랜잭션·동시성·멱등성.** 저장은 기존 TWIN-04 경로(`If-Match` + `Idempotency-Key`)를
그대로 쓴다. 409 복구가 멱등성 키를 재사용하지 않는다 — 기준 버전이 달라졌으므로 다른 요청이다.

## 6. 예외 상황

| 상황 | 동작 |
|---|---|
| `409 VERSION_CONFLICT` | 고정 해제 → 최신 재조회 → 안내. **자동 저장 안 함** |
| `409 IDEMPOTENCY_KEY_REUSED` 등 | 고정을 놓지 않는다. 같은 멱등성 키로 재시도하는 기존 동작 유지 |
| 해제 후 재조회 실패 | 고정은 이미 풀렸다. 새로고침하면 최신을 읽는다 |
| 재조회 사이에 다른 탭이 또 저장 | 다시 409 → 같은 흐름. 자동 재저장이 없으므로 무한 루프가 아니다 |
| `sessionStorage` 접근 거부 | 메모리 `Map` 만 지운다. 읽기 우선순위가 `Map` 이라 효과가 있다 |
| 고정이 없음 | 배너를 띄우지 않는다 |

## 7. API · DB · Event 영향

| 구분 | 영향 |
|---|---|
| API 계약 | **없음** |
| `schema.d.ts` | **재생성 불필요** → contract CI 무영향 |
| DB · Event · 인프라 · 환경변수 | 없음 |
| 백엔드 서비스 | **없음** |

## 8. 테스트 기준

파일: `frontend/src/features/twin/twin.test.tsx`

**정상 흐름**
1. 고정돼 있으면 `분석 결과(Twin N) 기준으로 보고 있어요` 와 `최신 기준으로 보기` 가 보인다
2. `최신 기준으로 보기` 를 누르면 고정이 풀리고 `twins/current` 를 읽는다
3. 고정이 없으면 그 안내가 **보이지 않는다**

**실패 흐름**
4. 저장이 `VERSION_CONFLICT` 면 고정이 풀리고 최신을 다시 읽는다
5. 그 뒤 **저장 요청이 다시 나가지 않는다** (자동 덮어쓰기 금지)
6. 그 뒤에도 입력값이 남아 있다

실행:

```bash
cd frontend
npx tsc --noEmit
npm run lint
npm test
npm run build
```

**베이스라인을 먼저 확립한다** — 착수 전 `133파일 / 1529개 통과` 확인 (2026-09-22).
2026-09-21 에 베이스라인 없이 고쳐서 실패 55개의 원인을 가르지 못했다.

## 9. 남는 문제

1. **분석 화면을 떠나도 고정이 남는다** — 이번 사고의 발생 원인 자체다. `TwinAnalysis.tsx:103`
   과 `job-cursor` 의 의도를 확인한 뒤 별도 Spec 으로 정리한다.
2. **`simulationReady` 와 `readiness` 이중화** —
   `docs/specs/2026-09-22-assumption-form-prefill.md` §10-1 에서 이어진다.
   가정 확인 없이도 시뮬레이션이 열린다 (`FR-TWIN.md:20-21` 위반).
3. **`availableCash` · `taxReserve` · `remainingFixedCost` 계산 로직 없음.**
4. **로그인 후 원래 보려던 화면으로 돌아오지 않는다.**
