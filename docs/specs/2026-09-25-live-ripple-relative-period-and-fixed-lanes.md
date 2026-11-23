# 배치 화면(live) — 나비효과 상대 기간 입력 · 카드 따라가기 · 1년 밖 효과 계산 제외 · 카드 줄 순서 고정

작성일: 2026-09-25
Jira: 미정 (사용자 확인 필요 — 시뮬레이션 배치 화면 수정 계열은 S15P21A308-259)

근거 Requirement:
- FR-SCN-014 — 켠 나비효과의 단일 비율과 적용 기간을 사용자가 직접 입력·확정한다. 미입력과 0을 구분한다
- FR-SCN-020 — 직접 효과와 나비효과를 구분해 비율·분모·기간 기준·출처·켜짐 상태를 저장하고, 카드 클릭·뒤로 가기·복원에서 같은 값이 유지된다
- FR-SCN-021 — 나비효과는 배치 카드 클릭 모달로 제공한다. 매출/비용 분모·기간·켜짐을 복원한다
- FR-SCN-019 — 타임라인에서 실행 월을 이동하고 배치·잠금 변경을 되돌리거나 다시 실행할 수 있다
- BR-047 — v6 나비효과는 FIRST_EXECUTION 기준 기간에 한 번 적용한다. **12개월 계산 기간 밖으로 나간 부분은 계산하지 않는다** (2026-09-25 변경)
- FR-AI-004 — AI 입력 요약은 **입력된** 카드 효과를 요약한다 (제외 범위 판단 근거)
- NFR-023 — 색상만으로 구분하지 않는다 (안내 칩·잘림 표시에 문구 병행)

관련 API:
- CARD-03 카드 수정 (`effects[]` 전체 교체 · 실행 월 이동) — 요청·응답 형식 변경 없음
- SIM-01 시뮬레이션 실행 접수 — 요청·응답 형식 변경 없음. `422 INVALID_EXECUTION_MONTHS`가 나는 조건 하나가 사라진다

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-25-live-placement-pointer-drag-and-lanes.md — live 카드별 줄·나비효과 연결선. **§B-1 줄 순서(시작 달 → 끝 달 → 카드 순서)를 이 Spec이 대체한다**
- docs/specs/2026-09-25-live-ripple-modal-layout.md — 나비효과 모달. **§4 기간 셀렉트(시작 달 ~ 끝 달 절대 월)를 이 Spec이 대체한다**
- docs/specs/2026-09-25-card-single-run-candidate-months.md — 카드 한 번 실행 · 기간 초과는 잘라 계산 (OQ-059)

요구사항과 차이:
- **OQ-062 (신규 등록 필요 — 사용자 방향 확인됨, 등록 승인 대기)**: `docs/api-spec/card-effect.md` §"카드 실행 월이 바뀌면 효과 구간 확정을 해제한다 — 2026-09-18 (S15P21A308-462)"은 "절대 월을 유지하고 확정을 해제한다. 구간을 카드와 함께 옮기는 선택안은 채택하지 않았다"로 결정했다. 이번 요청(2026-09-25 사용자)은 **효과가 카드와 함께 움직인다**이다. 상세는 §Living Document 수정 제안 1·2
  - 9/18 결정의 두 근거가 모두 사라졌다. ① "사용자가 달을 직접 골랐다는 것은 절대 월에 대한 의도일 수 있다" — 이 Spec부터 입력이 "첫 실행 후 N달 뒤부터 M달 동안"이라 사용자의 의도가 곧 상대 기간이다. ② "BR-047의 겹침·기간 초과를 확인 없이 수정하지 않는다" — 2026-09-25 BR-047 개정으로 그 문구가 삭제됐다
  - 현재 live 경로는 이미 사실상 "따라가기"다. 배치 저장(`placementChanges`)은 실행 월만 보내고 효과의 `startOffsetMonths`·`confirmedByUser`는 그대로 남는다. 9/18 결정(확정 해제)은 데모 모드 지문(`rippleFingerprint`)에만 구현돼 있다
- OQ-059 (`RESOLVED`, D3 "계산 기간 밖 부분은 계산하지 않는다")를 따른다. `CardExecutionValidator`의 "효과 시작 월이 기간 밖이면 422"는 D3과 어긋나는 잔여 규칙이다

API 변경 여부:
- 없음 (필드·형식 변경 없음. SIM-01 오류 조건 축소는 `docs/api-spec/card-effect.md` 문구 수정으로 반영 — §Living Document 수정 제안)

Event Contract 변경 여부:
- 없음

## 목표

배치 화면에서 카드를 옮기면 그 카드의 나비효과(매출 %·지출 %)가 **같은 간격으로 따라온다**. 사장님은 나비효과 기간을 달력 달이 아니라 **"카드 시작 후 N달 뒤부터 M달 동안"**으로 정한다. 카드를 뒤로 옮겨 효과가 1년 계산 기간을 벗어나도 **막지 않고**, 벗어난 부분은 화면에서 잘라 보이고 계산에서 빠진다. 카드를 옮겨도 타임라인 줄 순서는 **고른 카드 순서 그대로**다.

현재 문제 (코드 확인):

| # | 문제 | 원인 |
|---|---|---|
| 1 | 모달이 `12월`~`2월` 같은 절대 달로 입력받는다 | `LiveCardEffects` 시작/종료 달 셀렉트 → 저장 시 `from − first`로 상대 월 변환 |
| 2 | 끌어 옮겨도 노란 띠가 원래 자리에 남는다 | `storedEffectBands(card, months)`가 **저장된** `executionMonths`로 절대 칸을 계산하고, `SimPlace`는 그 칸을 그대로 그린다. 연결선 세로선만 현재 `span`을 본다 |
| 3 | 뒤로 옮기면 띠가 통째로 사라진다 | `storedEffectBands`가 `to >= months.length`면 빈 배열을 돌려준다. 서버 엔진은 넘친 달만 버린다 |
| 4 | 1년 밖에서 시작하는 효과는 미리보기는 되는데 실행은 422 | CARD-03·CARD-08은 효과 시작 월을 검사하지 않는다. `CardExecutionValidator.checkPeriod`(SIM-01 접수 `SimulationJobIntake`)만 `from >= 12`를 거절한다 |
| 5 | 카드를 옮기면 줄 순서가 바뀐다 | `SimPlace` `lanes`가 시작 달 → 끝 달 순으로 정렬한다 |
| 6 | 모달을 다시 열면 저장된 기간이 조용히 줄어들 수 있다 | `LiveCardEffects` 복원 시 `from`을 `months.length − 1`로, `to`를 기간 끝으로 자른다 |

## 구현 범위

### A. 나비효과 모달 입력 — 상대 기간 (`frontend/src/features/card-effect/LiveCardEffects.tsx`)

1. 매출·지출 칸마다 `[시작 달] ~ [끝 달]` 셀렉트를 두 셀렉트로 바꾼다.
   - **시작**: `카드 시작 후 [N ▼]` — 선택지 `0`~`11`. 표기는 `0` → `시작한 달부터`, `n` → `n달 뒤부터`
   - **기간**: `[M ▼] 동안` — 선택지 `1`~`12`. 표기 `M달`
2. 칸 상태는 `{ pct, offset, months }`다. 저장값은 그대로다: `startOffsetMonths = offset`, `durationMonths = months`. `periodAnchor=FIRST_EXECUTION` 등 나머지 필드 규칙은 이전 Spec(`live-ripple-modal-layout`) §저장 그대로다.
3. **복원** — 저장된 `startOffsetMonths`·`durationMonths`를 **자르지 않고** 그대로 올린다(문제 6 제거). 저장값이 선택지 범위(0~11, 1~12)를 넘으면 그 값을 선택지에 한 개 추가해 보여준다 — 값을 바꾸지 않는다.
4. **새 칸 기본값** — `offset = 0`, `months = max(1, months.length − first)` (현재 기본값 "첫 실행 달 ~ 마지막 달"과 같은 길이).
5. 두 셀렉트 아래에 **지금 배치 기준 실제 기간**을 참고 문구로 보인다.
   - 전부 기간 안: `지금 배치로는 {시작 M월}~{끝 M월}`
   - 일부가 기간 밖: `지금 배치로는 {시작 M월}~{마지막 달 M월}까지 계산돼요 · 이후는 1년 밖이라 빠져요`
   - 시작부터 기간 밖: `지금 배치로는 1년 밖에서 시작해 이번 계산에서 빠져요`
   - `M월` 표기는 기존 `monthLabel` 규칙.
6. **1년 합계 어림값**(`total`)은 기간 안 달만 더한다. 기간 안 달이 하나도 없으면 `0원`이 아니라 `—`로 보인다(계산에 들어가지 않는다는 뜻이며 기존 "모르면 `—`" 규칙과 같은 표기).
7. 저장을 막는 조건은 기존 그대로다(첫 실행 달 없음 `first < 0`, % 형식). **효과가 1년 밖이라는 이유로 저장을 막지 않는다.**

### B. 띠 계산 — 상대 오프셋으로 넘긴다 (`frontend/src/features/card-effect/storedEffects.ts`)

1. `storedEffectBands(card, months)`의 반환을 **첫 실행 월 기준 상대값**으로 바꾼다: `{ id, startOffset, endOffset, label }`.
   - `startOffset = effect.startOffsetMonths`, `endOffset = startOffset + durationMonths − 1`
   - 일회 지출 결제 방식 보정(일시불 `endOffset = startOffset`, 할부 `endOffset = startOffset + count − 1`, 선납 0%면 `startOffset += 1`)은 **상대값에 그대로** 적용한다
   - 기존의 "첫 실행 월을 못 찾으면 `[]`", 켜짐·확정·`FIRST_EXECUTION`·값 존재 조건은 유지한다
   - `from < 0 || to >= months.length`로 버리는 조건을 **삭제**한다(잘라 보이기는 C가 한다)
2. `label` 문구는 그대로다(`매출 13% 증가` 등).
3. 호출처는 `LiveScenarioEditor` 한 곳이다(`effectBands` 전달). 형식만 바뀌고 전달 경로는 그대로다.

### C. 배치 화면 — 띠가 카드를 따라가고 기간 끝에서 잘린다 (`frontend/src/pages/ui/simulation.tsx` · live 분기)

1. 띠의 절대 칸은 **화면에 지금 보이는 카드 시작 칸**에서 계산한다: `a = runsOf(shownSpan, card)[0][0]`, `from = a + startOffset`, `to = a + endOffset`. `shownSpan`은 끄는 중 미리보기 위치를 포함한다 — 끄는 도중에도 띠와 연결선이 카드와 함께 움직인다.
2. **잘라 보이기** — `to > 11`이면 `to = 11`로 그리고, 화살표는 타임라인 오른쪽 끝에서 끝난다. `aria-label` 끝에 `, 8월 이후는 계산에서 빠져요`(마지막 달 표기는 `WHEN_MONTHS[11]` 기준)를 붙인다.
3. **시작부터 밖** — `from > 11`인 효과는 띠를 그리지 않는다. 대신 그 카드 줄의 띠 자리(첫 번째 띠 행)에 **회색 안내 칩** 하나를 둔다: 나비 아이콘 + `나비효과가 1년 밖에서 시작돼 이번 계산에서 빠져요`. 칩은 카드 첫 실행 칸에서 시작하고, 누르면 기존 띠와 같이 `editLiveEffects(card)`를 부른다. 한 카드에 이런 효과가 여럿이어도 칩은 하나다. 색만으로 구분하지 않도록 문구를 칩 안에 쓴다(NFR-023).
4. 줄 높이 계산(`laneH`)은 **그려지는 띠 수 + 안내 칩(있으면 1)** 기준이다.
5. `ripOnOf`(live)는 "그릴 띠 또는 안내 칩이 있다"로 판정한다.
6. **드래그 범위는 바꾸지 않는다.** `clampStart`는 카드 자체가 0~11 안에 있게만 한다. 나비효과 때문에 끌기를 막지 않는다.

### D. 카드 줄 순서 고정 (`simulation.tsx` `lanes`)

1. live 모드에서 `lanes`는 **`CARDS` 순서 그대로** 카드 하나당 한 줄이다. 시작 달 정렬을 하지 않는다. `CARDS`는 왼쪽 "고른 카드" 목록과 같은 배열(`picked` = 활성 `draft.cards` 순서)이다.
2. 데모 모드는 기존 정렬·줄 모으기를 유지한다.
3. `LANE_CAP`·`더 보기` 동작은 그대로다(보이는 줄은 앞에서부터 `LANE_CAP`개 = 고른 순서 앞쪽).

### E. 서버 — 효과 시작 월이 기간 밖이어도 오류가 아니다 (`backend/simulation-service/.../card/domain/CardExecutionValidator.java`)

1. `checkPeriod`에서 `from >= 12`를 `INVALID_EXECUTION_MONTHS`로 올리는 조건을 삭제한다. `FIRST_EXECUTION`(나비효과)과 `EACH_EXECUTION`(직접 효과) 모두 같다 — BR-047은 둘을 구분하지 않는다.
2. `offset < 0`, `duration < 1`, 누락(null) 검사는 그대로다(기존 INCOMPLETE/필수값 경로).
3. 계산 엔진(`CardEffectExpander`)은 변경하지 않는다. 이미 `latestCoveredMonth`를 넘는 달을 버리며, 통째로 밖인 효과는 항목 0개로 `true`를 돌려준다.
4. 매우 큰 오프셋(`Integer.MAX_VALUE`)도 예외 없이 "계산에서 빠짐"으로 끝나야 한다 — 검증기는 이미 `long` 산술이고, 엔진의 `YearMonth.plusMonths`는 이 범위에서 연도 한도를 넘지 않는다. 테스트로 고정한다(§테스트 기준).

## 제외 범위

- **AI 카드 요약(CARD-09 · `CardImpactMetricAssembler`)의 1년 밖 효과 처리** — 제외. FR-AI-004상 이 요약은 **입력된** 효과를 요약하며, 요청에 계산 기간(기준월)이 없어 "기간 밖"을 판정하려면 API 계약을 바꿔야 한다. 입력값(사용자 확정값)을 그대로 말하는 것은 AI Boundary 위반이 아니다. 필요하면 별도 작업으로 다룬다
- 데모(프로토타입) 모드의 나비효과(`ripRange`·`rippleFingerprint` 절대 월 모델)·줄 모으기 — 변경 없음
- 저장 안 한 배치의 그래프 미리보기·자동 잠금·버전 칩 — `docs/specs/2026-09-25-placement-recommendation-flow.md`(F-6·F-7·F-11) 범위
- 배치를 저장하기 전 나비효과 모달 열기 제한(`liveEffectsBlocked`) — 변경 없음
- 추천 배치 탐색의 후보 비교 규칙(BR-047 "기간 안에 끝나는 후보끼리 비교") — 변경 없음
- 직접 효과(DIRECT)의 입력 화면 — 변경 없음(E의 검증 완화만 적용)
- DB·Migration·Event — 없음

## 핵심 설계

1. **기간의 원본은 상대값이다.** 계약(`startOffsetMonths`·`durationMonths`, `periodAnchor=FIRST_EXECUTION`)이 이미 상대값이라 저장 형식·기존 초안은 그대로 쓴다. 화면은 입력도 표시도 이 상대값에서 출발하고, 절대 칸은 **그릴 때만** 현재 카드 위치로 푼다. 절대 월을 상태로 들고 있지 않으므로 카드 이동과 효과 기간이 어긋날 곳이 없다(문제 1·2·6).
2. **확정은 유지된다.** 카드를 옮겨도 사장님이 정한 "N달 뒤부터 M달 동안"은 그대로이므로 `confirmedByUser`를 풀지 않는다. 이 판단이 9/18 결정을 대체한다(OQ-062).
3. **잘림 판정은 한 규칙이다.** 화면(C-2·C-3)·모달 문구(A-5)·서버(E)·엔진 모두 "기간 안 달만 계산, 밖은 버림"(BR-047 · OQ-059 D3)을 쓴다. 화면은 금액을 새로 계산하지 않는다 — 모달의 1년 합계는 기존 어림값 표시 규칙 안에서 기간 안 달만 더한다(제1원칙: 판정 숫자는 CARD-08 미리보기·엔진).
4. **막지 않고 알린다.** 1년 밖 효과는 드래그·저장·실행 어디서도 막지 않는다. 대신 사장님이 "넣었는데 왜 반영이 안 되지?"를 겪지 않도록 띠 대신 안내 칩(C-3)과 모달 문구(A-5)로 보인다.
5. **동시 작업과의 경계.** `placement-recommendation-flow` 작업이 같은 파일(`simulation.tsx` 드래그 영역, `CardExecutionValidator` 실행 월 검사, `LiveScenarioEditor`)을 수정 중이다. 이 Spec은 **그 변경이 Develop에 들어간 뒤 그 위에서** 구현한다. 수정 줄은 겹치지 않게 한다(검증기는 `checkPeriod`만, 화면은 `lanes`와 live 띠 렌더만).
6. 트랜잭션·동시성·멱등성·Retry: 해당 없음(저장 경로·요청 형식 변경 없음).

## API 영향

- 형식 변경 없음.
- SIM-01 접수에서 "효과 시작 월이 12개월 밖" 조건의 `422 INVALID_EXECUTION_MONTHS`가 사라진다. 클라이언트가 이 오류를 기대하는 곳은 없다(live는 이 조건을 만들지 못하게 막지 않았고, 오류 문구도 따로 없다).
- 문서 반영은 §Living Document 수정 제안.

## DB 영향

- 없음. 기존 `start_offset_month`·`duration_months` 값을 그대로 쓴다.

## Event 영향

- 없음.

## 예외 상황

| 상황 | 동작 |
|---|---|
| 카드를 끌어 효과 끝이 8월을 넘음 | 띠를 8월에서 잘라 그림. 저장·미리보기·실행 정상, 넘친 달은 계산 제외 |
| 카드를 끌어 효과 시작까지 8월을 넘음 | 띠 대신 안내 칩. 저장·미리보기·실행 정상(**422 없음**), 효과는 계산 제외 |
| 끌다가 원위치(Esc·되돌리기) | 띠도 원위치 — 상대값이라 별도 처리 없음 |
| 저장된 오프셋·기간이 셀렉트 범위를 넘는 옛 초안 | 값을 자르지 않고 선택지에 추가해 보여줌 |
| 첫 실행 달이 없는 카드 | 기존대로 모달 저장 막힘(`실행 월을 먼저 정해 주세요`), 띠 없음 |
| 매출·지출 두 효과 중 하나만 1년 밖 | 안에 있는 쪽은 띠, 밖인 쪽은 안내 칩 — 한 줄에 함께 |
| 카드 7장 이상 | `LANE_CAP`까지 고른 순서 앞쪽 줄만 보이고 `더 보기` 동작 그대로 |
| 비활성(INACTIVE) 카드 | 기존대로 줄에서 제외 — 순서는 남은 카드끼리 고른 순서 |

## 테스트 기준

### 프론트 (Vitest · RTL)

`features/card-effect/__tests__/storedEffects.test.ts`
- 오프셋 3·기간 3 효과 → `{ startOffset: 3, endOffset: 5 }`. 첫 실행 월 위치와 무관하게 같다
- 첫 실행 월이 10번째 칸이고 오프셋 0·기간 6 → 여전히 반환된다(예전에는 `[]`)
- 일시불 일회 지출 → `endOffset = startOffset`, 할부 3회·선납 0% → `startOffset + 1 ~ startOffset + 2`
- 꺼짐·미확정·값 없음 → `[]` (기존 단언 유지)

`features/card-effect/__tests__/LiveCardEffects.test.tsx`
- 저장된 `startOffsetMonths=3, durationMonths=3` → 셀렉트가 `3달 뒤부터`, `3달`로 복원
- `2달 뒤부터`·`4달`로 적용 → `onSave` 인자의 해당 효과가 `startOffsetMonths: 2, durationMonths: 4, confirmedByUser: true`
- 첫 실행 달이 끝쪽이라 효과가 일부 넘침 → 참고 문구 `…까지 계산돼요 · 이후는 1년 밖이라 빠져요`, 적용 버튼 활성
- 효과 시작이 1년 밖 → 참고 문구 `1년 밖에서 시작해 이번 계산에서 빠져요`, 1년 합계 `—`, 적용 버튼 활성
- 저장된 기간이 기간 끝을 넘는 옛 효과 → 열고 그대로 적용해도 `durationMonths`가 줄지 않는다

`features/scenario-draft/__tests__/live-placement.test.tsx`
- 카드 A(오프셋 2 띠)를 키보드 →로 3칸 옮기면 띠 버튼의 `left`가 3칸 오른쪽이고, `aria-label`의 시작·끝 달이 3달 뒤로 바뀐다
- pointer 드래그 중(`pointermove` 후 `pointerup` 전) 띠가 미리보기 위치를 따른다
- 카드 A(시작 달 가장 늦음)·B·C 순서로 고른 초안 → 줄 순서 A·B·C. B를 A보다 뒤로 옮겨도 A·B·C 그대로
- 효과 끝이 8월을 넘는 배치 → 띠가 12번째 칸에서 끝나고 `aria-label`에 `8월 이후는 계산에서 빠져요`
- 효과 시작이 8월을 넘는 배치 → 띠 없음, 안내 칩 문구 표시, 누르면 `onEditEffects(card)` 호출
- 데모 모드 같은 배치 → 기존 줄 모으기·정렬 유지(기존 테스트 통과)

### 백엔드 (JUnit)

`CardExecutionValidatorTest`
- `effectRunningPastHorizonIsNotAnErrorButEffectStartingPastItIs` → 이름·단언 변경: 시작이 기간 밖인 나비효과(오프셋 11)도 **이슈 없음**
- `eachExecutionEffectOffsetCannotEscapeHorizonOrOverflow(1, Integer.MAX_VALUE)` → 이름·단언 변경: **이슈 없음, 예외 없음**
- 오프셋 음수·기간 0·누락은 기존대로 이슈(기존 테스트 유지)

`CardEffectExpanderTest`
- 비율 나비효과 시작이 `latestCoveredMonth` 다음 달 → `true`, 항목 0개
- 오프셋 `Integer.MAX_VALUE` → 예외 없이 `true`, 항목 0개
- 일부만 넘는 효과 → 기간 안 달만 항목 생성(기존 테스트가 있으면 유지 확인)

SIM-01 접수(`SimulationJobIntakeTest`)
- 효과 시작이 기간 밖인 카드가 있는 초안 → `422` 없이 접수된다

### 실행

- `frontend`: `npm run test -- storedEffects LiveCardEffects live-placement` · `npm run typecheck` · `npm run lint`
- `backend/simulation-service`: `./gradlew test --tests "*CardExecutionValidatorTest" --tests "*CardEffectExpanderTest" --tests "*SimulationJobIntakeTest"` 후 전체 `./gradlew test`
- 실제 화면: live 초안에서 카드 3장 → 커피머신을 5월로 끌기(줄 순서 유지·띠 따라옴) → 7월로 끌기(띠 잘림/안내 칩) → `지금 배치 저장` → 새로고침 후 동일 → `결과 보기`가 422 없이 시작

## Living Document 수정 제안 (사용자 승인 후 수정)

1. **`docs/open-questions.md` — OQ-062 신규**
   - 제목: 카드를 옮기면 나비효과 기간이 카드를 따라간다 (2026-09-18 S15P21A308-462 결정 대체)
   - 관련 요구사항: FR-SCN-014 · FR-SCN-020 · FR-SCN-021 · BR-047
   - 문제: 9/18 결정은 절대 월 유지 + 확정 해제였으나, live 입력을 상대 기간으로 바꾸면 사용자 의도가 상대 기간이 되고, 근거였던 BR-047 문구는 9/25 개정으로 삭제됐다
   - 결정(2026-09-25 사용자): 효과 기간은 첫 실행 월 기준 상대값이며 카드와 함께 움직이고 확정을 유지한다. 1년 밖 부분은 막지 않고 계산에서 뺀다
   - 관련 Spec: 이 파일
2. **`docs/api-spec/card-effect.md`**
   - §"카드 실행 월이 바뀌면 효과 구간 확정을 해제한다 — 2026-09-18" 머리에 `2026-09-25 대체 — OQ-062` 표기와 새 결정 3줄(상대 기간 유지·카드와 함께 이동·확정 유지) 추가. 기존 본문은 이력으로 남긴다
   - 필드 표 `startOffsetMonths`: `… 0 이상. 계산 기간 밖 시작은 오류가 아니며 계산에서 빠진다 (BR-047)` 추가
   - 필드 표 `durationMonths`: `v6 모달은 시작/종료 월을 확인해 정수 저장` → `v6 모달은 "첫 실행 후 N달 뒤부터 M달 동안"을 입력해 정수 저장`
3. **`docs/api-spec/common.md:429`** `INVALID_EXECUTION_MONTHS` 설명의 `허용 월/기간 위반` → `허용 월 위반 (계산 기간 밖 효과는 오류가 아니다 — BR-047)`
4. Requirement(`docs/requirements/**`) 수정: **없음** — BR-047 현행 문구가 이미 이 동작을 정한다
