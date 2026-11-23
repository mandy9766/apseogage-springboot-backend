# 결과 분석 — 최근 저장한 계획의 결과를 기본으로 · 저장은 팝업으로

작성일: 2026-09-25
Jira: 미정 (사용자 확인 필요)

> 2026-09-25 사용자 확인: 계획 단계의 결정 ①·② 모두 추천안으로 진행 ("ㅇㅇ spec 써봐").

근거 Requirement:
- FR-RES-006 — 이름을 지정해 저장하고, 저장 목록에 나타난다
- FR-RES-010 — 저장 당시 결과 Snapshot을 보존한다
- FR-RES-012 — 저장 당시 결과는 보존하고 최신 재평가 결과는 별도 이력으로 비교한다 (결정 ①의 근거)
- FR-RES-015 — Preview·최종·과거 결과를 구분하고 Result/Scenario ID는 사용자에게 표시하지 않는다
- FR-RES-017 — 결과 비교는 `기본 예상`과 계획 1개가 기본 단위다
- FR-RES-020 — 히스토리는 ACTIVE·SAVED를 구분하고 저장 시각·저장 당시 요약을 제공한다
- FR-SIM-019 — 결과 화면에 고정 예시값이 남지 않는다

확인: `grep -nE "^\| *(FR-RES-0(06|10|12|15|17|20)|FR-SIM-019) " docs/requirements/*.md`로 전부 실존을 확인했다.

관련 API:
- SCN-01 시나리오 목록·히스토리 조회 ([scn.md](../api-spec/endpoints/scn.md) `## [SCN-01]`) — 읽기만 한다 (변경 없음)
- RES-01 시나리오 저장 ([res.md](../api-spec/endpoints/res.md) `## [RES-01]`) — 변경 없음
- SIM-02 결과 조회 · AI-06 결과 설명 — 변경 없음 (`PublicResultReport`가 이미 쓴다)

관련 Event:
- 없음

이전 Spec:
- 없음 (결과 화면 실제 연결은 `frontend/src/features/result-comparison/README.md`에 기록돼 있다)

요구사항과 차이:
- 없음. 정본에 "결과 분석 메뉴가 어떤 결과를 기본으로 보여주는가"가 정해져 있지 않아 아래 결정 ①·②로 정한다. 둘 다 기존 요구사항과 부딪치지 않는다.

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

---

## 목표

지금 결과 화면에는 두 가지 문제가 있다.

1. **[이 계획 저장]을 누르면 스타일 없는 폼이 버튼 아래에 그냥 펼쳐진다.** 히스토리 쪽에는 이미 팝업 컴포넌트 `PlanDialog`가 있는데 쓰지 않는다 ([ResultSaveAction.tsx](../../frontend/src/features/result-comparison/ResultSaveAction.tsx)).
2. **저장한 뒤 다른 화면에 갔다가 "결과 분석" 메뉴로 돌아오면 "아직 분석할 결과가 없어요"가 뜬다.**
   - 메뉴는 `ran ? 'sim-result' : 'sim-empty'`로 이동한다. 그런데 `ran`은 서버 결과가 아니라 브라우저 안의 연습용 초안(`usePreviewDraft`)으로 정해진다. 서버 초안으로 계산하면 늘 `false`다 ([PrototypeV7App.tsx:135-137](../../frontend/src/app/prototype/PrototypeV7App.tsx#L135-L137)).
   - 결과 화면은 주소의 `?resultId=`만 보고 결과를 띄운다. 이 값이 없으면 샘플을 보여준다 ([result-comparison/index.tsx:19-21](../../frontend/src/features/result-comparison/index.tsx#L19-L21)).

이 Spec의 목표는 두 가지다.

1. [이 계획 저장]을 **기존 `PlanDialog` 팝업**으로 연다.
2. "결과 분석" 메뉴는 **가장 최근에 저장한 계획의 결과**를 띄운다. 다른 계획이 더 최근에 저장되면 그 결과로 바뀐다.

## 결정 (2026-09-25 사용자 확인)

- **① 최근 계획이 재평가된 적이 있어도 저장 당시 결과(`savedEvaluation`)를 띄운다.**
  사장님이 "이걸로 저장"한 화면과 같은 숫자여야 헷갈리지 않는다. 최신 재평가 결과는 히스토리에서 따로 비교한다 (FR-RES-012).
- **② 계산만 하고 저장하지 않은 결과는 메뉴 기본값이 되지 않는다.**
  [결과 보기] 직후에는 주소의 `?resultId`로 그 결과를 본다. 메뉴로 다시 들어오면 저장한 최신 결과를 본다. 그 화면에서 저장하면 그것이 최신이 된다.

## 구현 범위 (프론트만)

**F-1. 저장을 팝업으로** — `features/result-comparison/ResultSaveAction.tsx`
- 펼쳐지던 `<form>`을 `simulation-history/PlanDialog`로 감싼다. 히스토리의 `SavePlanDialog`와 같은 `sh-*` 모양을 쓴다.
- 제목은 "이 계획 저장"이다. 설명은 지금 문구("계산 당시의 입력과 결과를 저장해요. 목표 선택은 저장한 계획에서 할 수 있어요.")를 쓴다.
- 본문에는 `계획 이름` 라벨, `n/40자` 글자 수, 입력칸, 오류 문구, [취소]·[저장 확인]을 둔다.
- 저장 중에는 팝업을 닫을 수 없다 (`busy`).
- 저장에 성공하면 팝업 안에 "계획을 저장했어요."와 [저장한 계획 보기]·[닫기]를 보여준다. 팝업을 닫은 뒤 버튼 자리에는 지금처럼 "계획을 저장했어요." 상태를 보여준다.
- 요청(RES-01), 응답 검증(`savedSchema`, ETag 비교), 409 문구와 409 뒤 재시도 차단은 **바꾸지 않는다.**
- 저장에 성공하면 F-2의 "최근 저장 결과" 쿼리를 무효화한다.

**F-2. 최근 저장 결과 찾기** — `features/simulation-history/public-history-api.ts`
- `loadPublicHistory`의 페이지 순회와 검증(ACTIVE → SAVED, size 20, 페이지 불일치·누락·중복 거부)을 그대로 `loadHistoryRows(scope, signal)`로 떼어 낸다. `loadPublicHistory`는 이 함수를 불러 쓰고, 동작은 바뀌지 않는다.
- 새 함수 `loadLatestSavedResultId(scope, signal): Promise<string | null>`
  - `loadHistoryRows`의 행 중 `savedAt`과 `savedEvaluation`이 있는 것만 본다. 도입 전(legacy) 행은 건너뛴다.
  - `savedAt`이 가장 늦은 행의 `savedEvaluation.resultId`를 돌려준다. 같으면 `scenarioId`가 큰 쪽이다.
  - 행이 없으면 `null`이다.
  - 결과 상세(SIM-02)는 부르지 않는다. 결과는 `PublicResultReport`가 읽는다.
- 서버 목록은 `updated_at DESC` 순이다. 재평가·활성화에도 순서가 바뀌므로 첫 페이지만 보지 않고 전 페이지를 읽어 직접 고른다.

**F-3. 결과 화면이 무엇을 띄울지** — `features/result-comparison/index.tsx`
- `PrototypeResultReport`에 `live`와 `onEmpty`를 받는다.
- 선택 순서:
  1. 주소에 `?resultId`가 있으면 그 결과를 띄운다 (지금과 같다).
  2. `live`이고 `?resultId`가 없으면 F-2로 최근 저장 결과를 찾아 `PublicResultReport`로 띄운다.
     - 쿼리 키는 `['latest-saved-result', ...context.key]`이고, `retry: false`, `refetchOnWindowFocus: false`다.
     - 찾는 중이면 "최근 저장한 결과를 불러오고 있어요."를 보여준다.
     - 실패하면 "최근 저장한 결과를 불러오지 못했어요."와 [다시 불러오기]를 보여준다.
     - 결과가 `null`이면 `onEmpty()`를 부른다.
  3. `live`가 아니면(화면 미리보기) 지금처럼 샘플을 띄운다.
- `live`에서는 샘플 금액을 그리지 않는다 (FR-SIM-019).

**F-4. 메뉴 연결** — `app/prototype/PrototypeV7App.tsx` (`pages/ui/simulation-result.tsx`의 `SimReport`는 받은 값을 넘기기만 한다)
- 이 Spec의 `live`는 코드의 **`editorLive`**다. `ScreenView`의 `live`는 앱에서 늘 `true`라서 화면 미리보기(`editorLive={false}`)와 구분하지 못한다 (구현 시 확인, 2026-09-25).
- 저장한 계획이 없어 빈 화면으로 갈 때는 `replaceState`로 이동한다. 기록을 쌓으면 뒤로 가기가 결과 화면으로 돌아가 다시 빈 화면으로 튕긴다.
- `live`일 때 `SUB_HOME.result`는 늘 `'sim-result'`다. `live`가 아니면 지금의 `ran` 판정을 그대로 쓴다.
- "결과 분석" 메뉴를 누르면 주소에 남은 옛 `?resultId`를 `history.replaceState`로 지운 뒤 이동한다. 해시 이동은 쿼리를 그대로 두기 때문에, 지우지 않으면 예전 결과가 계속 뜬다.
- `sim-result`가 `SimReport`에 `live`와 `onEmpty={() => setView('sim-empty')}`를 넘긴다. 저장한 계획이 없으면 지금의 "아직 분석할 결과가 없어요" 화면을 그대로 쓴다.

## 제외 범위

- 서버·API·DB 변경. SCN-01에 "최근 저장 1건" 조회나 정렬 옵션을 추가하는 것도 하지 않는다.
- 히스토리 화면(`SavePlanDialog`, `HistoryScreen`)의 동작·문구
- 결과 화면 위의 5단계 진행 막대(`SimStepBar`) 표시 여부
- 최신 재평가 결과를 결과 분석에 띄우는 것 (결정 ①)
- 저장하지 않은 결과를 브라우저에 기억해 두는 것 (결정 ②)

## 핵심 설계

- **새 API 없이 SCN-01을 그대로 읽는다.** 이미 히스토리가 쓰는 조회이고, 목록 GET은 Job을 만들지 않는다 (SCN-01 §5).
- **"최신"의 기준은 `savedAt`이다.** 서버 목록 순서(`updated_at`)에 기대지 않는다.
- **주소의 `?resultId`가 늘 우선한다.** 히스토리에서 고른 결과, [결과 보기]로 온 결과, 대시보드 링크가 지금처럼 동작한다. 메뉴로 들어올 때만 이 값을 지워 기본값(최근 저장)으로 간다.

## API 영향

- 없음. SCN-01(읽기), RES-01·SIM-02·AI-06(기존 호출 그대로)만 쓴다.

## DB 영향

- 없음

## Event 영향

- 없음

## 예외 상황

| 상황 | 동작 |
|---|---|
| 저장한 계획이 없음 (ACTIVE·SAVED 0건, 또는 legacy 행뿐) | `sim-empty` 화면 |
| SCN-01 실패, 페이지 불일치 | "최근 저장한 결과를 불러오지 못했어요." + [다시 불러오기]. 샘플로 대체하지 않는다 |
| 가게 선택 전이거나 scope 없음 | `useReadScope`의 사유 문구 (지금 `PublicResultReport`와 같다) |
| 최근 저장 결과의 SIM-02가 404 | `PublicResultReport`의 기존 문구 "이 가게의 계산 결과를 찾을 수 없어요." |
| 저장 중 팝업 닫기 시도 | 닫히지 않는다 (`PlanDialog busy`) |
| 저장 409 | 지금 문구를 유지하고, [저장 확인]은 비활성 |
| 매장을 바꿈 | 쿼리 키에 `context.key`가 들어 있어 다른 매장의 결과를 보여주지 않는다 |

## 테스트 기준

- `result-comparison/__tests__/result-save.test.tsx` (고침)
  - [이 계획 저장]을 누르면 `role="dialog"`에 "이 계획 저장" 제목이 뜬다. 기존 저장·409·응답 불일치 케이스가 팝업 안에서 그대로 통과한다
  - 저장 중에는 Esc로 닫히지 않는다
  - 성공하면 `['latest-saved-result', …]`가 무효화된다
- `simulation-history/__tests__` (추가)
  - `loadLatestSavedResultId`: ACTIVE·SAVED가 섞여 있어도 `savedAt`이 가장 늦은 행의 `savedEvaluation.resultId`를 고른다. 서버 순서와 다른 경우도 포함한다
  - legacy 행은 건너뛰고, 0건이면 `null`이다
  - 페이지 불일치는 거부한다 (기존 `loadPublicHistory` 테스트가 계속 통과)
- `result-comparison/__tests__` (추가)
  - `live` + `?resultId` 없음: 최근 저장 결과 ID로 SIM-02를 부르고, 샘플 금액이 보이지 않는다
  - `live` + `?resultId` 있음: 그 ID를 쓰고, SCN-01을 부르지 않는다
  - `live` + 0건: `onEmpty`가 불린다
  - `live`가 아니면 샘플을 유지한다
- `app/prototype/PrototypeV7App.test.tsx` (추가)
  - `live`에서 "결과 분석" 메뉴를 누르면 `#sim-result`로 가고 주소의 `resultId`가 지워진다
- 전체: `npm run test`(vitest), `npm run typecheck`(tsc), `npm run lint`

## 완료 조건

- 저장 폼이 팝업으로 뜬다
- 저장 → 다른 화면 → "결과 분석" 순서로 가면 방금 저장한 결과가 보인다
- 다른 계획을 더 나중에 저장하면 "결과 분석"이 그 결과로 바뀐다
- 위 테스트가 통과한다
