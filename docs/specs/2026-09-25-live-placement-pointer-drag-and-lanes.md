# 배치 화면(live) — pointer 드래그 · 카드별 줄 · 나비효과 연결선 · 표시 정리

작성일: 2026-09-25
Jira: 미정 (사용자 확인 필요 — 시뮬레이션 배치 화면 수정 계열은 S15P21A308-259)

근거 Requirement:
- FR-SCN-017 — 카드를 잠가 자동 배치와 탐색에서 변경되지 않게 한다. 잠금 해제 전까지 시점과 조건이 유지된다
- FR-SCN-019 — 타임라인에서 실행 월을 이동하고 배치·잠금 변경을 되돌리거나 다시 실행할 수 있다. 카드는 한 번 실행한다(2026-09-25 변경)
- FR-SCN-021 — 나비효과는 배치 카드 클릭 모달로 제공한다. 긴 타임라인만 가로 스크롤한다
- NFR-022 — 데스크톱·모바일에서 핵심 정보를 확인한다
- NFR-023 — 색상만으로 구분하지 않는다 (텍스트·아이콘 병행)
- BR-047 — 카드는 한 번 실행한다. v6 나비효과는 FIRST_EXECUTION 기준 기간에 한 번 적용한다

관련 API:
- 없음 (CARD-03 배치 저장 경로 `placementChanges` → `patchCard`는 그대로 쓴다. 계약·호출 변경 없음)

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-19-fe300-live-placement.md — live 배치 편집·저장 원안 (반복 회차 간격 이동 모델. 이번 Spec은 2026-09-25 단일 실행 모델을 따른다)
- docs/specs/2026-09-25-live-ripple-modal-layout.md — 카드 클릭 시 뜨는 나비효과 모달
- docs/specs/2026-09-25-card-single-run-candidate-months.md — 카드 한 번 실행·후보 월

요구사항과 차이:
- 없음
- 관련 OQ: 없음 (`.claude/harness/open-questions.md` OQ-001~013, `docs/open-questions.md` 배치·타임라인 항목 확인)

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

## 목표

저장된 초안(live)의 "카드 배치하기" 화면에서 사장님이 **카드를 끌어 다른 달로 옮길 수 있고**, 잠근 카드는 **안 옮겨지며**,
**어떤 노란 띠가 어느 카드의 나비효과인지** 한눈에 보이게 한다. 그래프·타임라인의 숫자와 달 표기를 읽기 쉽게 정리한다.

### 원인 (2026-09-25 실제 브라우저에서 확인)

| # | 증상 | 원인 | 확인 방법 |
|---|---|---|---|
| 1 | 카드를 끌어도 드래그가 시작되지 않는다 | 카드 버튼 인라인 스타일의 `all: unset`이 Chrome의 `-webkit-user-drag`까지 초기화해 `draggable=true`가 무력화된다 (`simulation.tsx` 타임라인 카드 버튼) | Console 이벤트 로그에 `dragstart` 없음 → `style.webkitUserDrag='element'`만 강제하자 끌리기 시작함 |
| 2 | 끌리더라도 다른 칸에 놓으면 이동하지 않는다 | `dragstart`가 버튼(document capture)까지는 오지만 React 핸들러에 닿지 않아 `drag` 상태가 비고, 칸의 `onDragOver`가 `preventDefault`하지 않아 drop이 허용되지 않는다 | `DS-capture BUTTON` 로그 O · window bubble 로그 X · `dragover prevented=false` |
| 3 | (테스트 환경) 놓으면 카드가 사라진다 | 칸과 레인이 **둘 다** `onDrop`을 처리해 `move`가 두 번 실행된다. 레인 폭이 0이면 두 번째 계산이 `NaN`이 된다 | jsdom 재현(임시 테스트, 삭제함) |
| 4 | 노란 띠가 어느 카드 것인지 모른다 | live 띠는 연결선 없이 그려지고, 겹치지 않는 카드를 한 줄에 모아 여러 카드의 띠가 섞인다 | 코드 확인 |

2번에서 이벤트를 멈추는 주체는 **광고차단 브라우저로 추정**한다(페이지 리스너 목록에 React 외 리스너 없음. 확장 코드는 이 목록에 보이지 않는다).
주체와 무관하게 HTML5 드래그 이벤트에 의존하지 않도록 **pointer 이벤트로 교체**한다 — 같은 로그에서 `pointerdown`은 항상 정상 도달했다.

## 구현 범위

모두 `frontend/src/pages/ui/simulation.tsx`의 `SimPlace` 안이며, 특별히 적지 않으면 live·데모 모드 공통이다.

### A. pointer 기반 드래그 (HTML5 DnD 대체)

1. 타임라인 카드 버튼에서 `draggable` · `onDragStart` · `onDragEnd` · `onDragOver`와 레인·칸의 `onDragOver` · `onDrop`, `drag` 상태를 **제거**한다.
2. 카드 버튼 `onPointerDown` — 주 버튼(`button === 0`)이고, 첫 회차(`ri === 0`)이고, 잠기지 않았고, 편집 가능(`!live || liveEditable`)할 때만 드래그 후보를 기록한다:
   `{ card, pointerId, startX, startSpan: span[card], colWidth: 레인 폭 / 12 }`. 레인 폭은 그 카드가 속한 레인 요소의 `getBoundingClientRect().width`. `setPointerCapture(pointerId)`.
3. `onPointerMove` — 누른 뒤 가로로 **4px 이상** 움직였을 때부터 드래그로 본다. 목표 시작 달 = `startSpan[0] + Math.round(dx / colWidth)`를 기존 `move`와 같은 범위(`0 ~ 11 − 기간 + 1`)로 자른다. 목표 달을 `dragPreview = { card, start }` 상태로 두고, 카드를 그 위치에 반투명(0.6)으로 그리며 목표 칸들의 배경을 진하게 한다.
4. `onPointerUp` — 드래그 중이었으면 `move(card, start)`를 **한 번** 호출하고, 바로 뒤따르는 `click`을 한 번 무시하도록 표시한다. 드래그가 아니었으면 아무것도 하지 않는다(기존 `onClick`이 그대로 나비효과 모달을 연다 — FR-SCN-021).
5. `onPointerCancel` · `lostpointercapture` · Escape 키 — 드래그를 취소하고 `dragPreview`를 비운다. 배치는 바뀌지 않는다.
6. 카드 버튼 스타일에 `touchAction: 'pan-y'`를 준다 — 모바일에서 세로 스크롤은 유지하고 가로 끌기는 드래그로 받는다.
7. 잠근 카드: 드래그를 시작하지 않는다. 클릭(모달 열기)은 그대로 된다. `cursor`는 기존대로 `default`.
8. 키보드 ← → 이동(`onKeyDown`)과 되돌리기/다시 실행, `지금 배치 저장` 흐름은 **변경하지 않는다**.
9. 안내 문구 `카드를 끌거나, 첫 회차 카드에서 ← → 키로 시작 달을 옮겨보세요.`는 유지한다.

### B. live — 카드마다 한 줄 + 나비효과 연결선

1. live 모드에서 `lanes`는 **카드 하나당 한 줄**이다. 순서는 시작 달 → 끝 달 → 카드 순서(기존 정렬 기준 유지). 데모 모드는 기존 줄 모으기를 유지한다.
2. 한 줄의 높이는 `max(62, 36 + 그 카드의 띠 수 × 24)` (기존 식을 카드 단위로 적용).
3. 그 카드의 `live.effectBands[card]` 띠 i번째는 `top = 36 + i × 24`, 높이 20에 그린다 (기존 좌표).
4. **연결선** — 카드 첫 실행 달 `a`의 칸 가운데 `x = (a + 0.5) / 12`에서 카드 아래(top 30)부터 띠 가운데 높이(`top + 10`)까지 세로 점선을 긋고,
   `band.from > a`이면 거기서 띠 왼쪽 끝(`band.from / 12`)까지 가로 점선으로 꺾는다. `band.from ≤ a`이면 띠 위쪽(`top`)까지 세로 점선만 긋는다.
   점선은 `1.5px dashed #C9B400`(기존 데모 연결선과 같은 모양), `aria-hidden`, `pointer-events: none`.
5. **띠 모양** — `band.from` 칸에서 시작하는 알약(글자 폭에 맞춤, 줄바꿈·말줄임 없음)에 나비 아이콘 + `band.label` 전체(예: `매출 13% 증가`)를 넣고,
   알약 뒤는 `band.to` 칸 끝까지 점선 + 화살표로 이어 기간을 표시한다(데모 띠와 같은 구조). 알약이 기간보다 길면 점선·화살표는 생략한다.
6. 선택된 카드(`sel`)의 띠와 연결선은 불투명, 나머지는 0.6 (데모와 동일 규칙).
7. 띠 버튼의 `aria-label`은 기존 문구(`{카드} 나비효과, {label}, {from}부터 {to}까지`)를 유지하고 클릭 시 기존대로 `editLiveEffects(card)`.

### C. 표시 정리

1. **그래프 금액** — 막대 위 라벨을 만원 단위 정수로 반올림해 표시한다(`Math.round(v).toLocaleString('ko-KR')`). 막대 높이·색·가장 적은/많은 달 판정은 반올림 전 값을 그대로 쓴다. 정확한 금액은 기존 `월별 금액 표 보기`에 남는다.
2. **달 표기** — live의 `YYYY-MM`을 화면에 표시할 때 `M월`로 바꾸고, **첫 칸과 1월에만** 앞에 `YYYY년 `을 붙인다(기간 정하기 화면의 기존 규칙과 동일). 적용 위치: 그래프 아래 달 눈금, 타임라인 달 머리글.
   카드 목록의 기간 줄은 `2027년 2월–5월 · 4개월`, 해가 바뀌면 `2026년 12월–2027년 1월 · 2개월`. 데모의 `9월` 형식은 그대로 둔다.
   `aria-label`과 저장·비교에 쓰는 달 값(`WHEN_MONTHS`)은 바꾸지 않는다.
3. **카드 목록 포커스 테두리** — 목록 카드 안쪽 버튼에 전역 `:focus-visible` 외곽선(2px, offset 3px)이 따로 그려져 선택 테두리와 겹치는 문제를 없앤다.
   `frontend/src/app/styles/responsive-accessibility.css`에서 `.placement-card` 안쪽 첫 버튼의 외곽선을 끄고, `.placement-card:has(> button:focus-visible)`에 카드 전체를 두르는 외곽선을 준다. 키보드 포커스 표시는 남는다.

## 제외 범위

- Backend · AI · API 계약 · DB · Event — 변경 없음
- 금액 계산 · 저장 방식(`placementChanges`, CARD-03) · Preview 조회 — 변경 없음
- 데모(프로토타입) 모드의 줄 모으기·예시 데이터·예시 추천 로직 — 변경 없음 (드래그 방식 교체 A와 포커스 C-3만 공통 적용)
- 드래그 중 타임라인 가장자리 자동 스크롤 — 넣지 않는다 (좁은 화면은 키보드 ← → 또는 두 번 나눠 옮기기)
- 레인 사이(위아래) 드래그로 순서 바꾸기 — 없음. 드래그는 가로(달) 이동만
- `storedEffects.ts`의 띠 라벨 형식 — 변경 없음
- `formatManWon` 등 공통 금액 유틸과 `PreviewBalanceTable` — 변경 없음
- 기간 정하기(`SimWhen`) 화면 — 변경 없음
- Requirement · API 명세 문서 수정

## 핵심 설계

1. **왜 pointer인가** — HTML5 드래그는 ① `all: unset` 같은 스타일 초기화 ② 확장 프로그램·브라우저 차이에 따라 이벤트가 사라질 수 있고, 테스트(jsdom)는 이벤트를 직접 발생시켜 이 문제를 잡지 못한다. pointer 이벤트는 브라우저가 항상 대상 요소에 보내고 터치도 같은 경로로 처리된다.
2. **클릭과 드래그 구분** — 4px 임계값. 드래그로 끝난 pointerup 뒤의 `click` 한 번만 무시한다(ref 플래그, 다음 click에서 해제). 드래그가 아닌 클릭은 기존 동작(모달 열기)을 그대로 탄다.
3. **이동은 한 번** — 목표 달 계산과 `move` 호출을 pointerup 한 곳에서만 한다. 칸·레인 두 곳의 drop 처리(원인 3)가 사라진다. 되돌리기 이력도 한 칸만 쌓인다.
4. **잠금·편집 가능 판정은 기존 함수 그대로** — `move`가 이미 `locks[n]`·`liveEditable`을 거르므로 pointer 경로도 `move`를 통해서만 배치를 바꾼다.
5. **연결선 좌표는 카드 줄 기준** — 카드마다 한 줄이라 띠·연결선이 항상 자기 카드 바로 아래에 있다. 띠 인덱스는 레인 전체가 아니라 그 카드의 띠 목록 기준이다.
6. **표시 반올림은 표시 위치에서만** — 금액 원천값(`live.monthly[].endingBalance`, 원 단위 정수)과 판정 로직은 건드리지 않는다 (CLAUDE.md §7, FR-NORM-003 계열 금액 규칙).

## API 영향

없음.

## DB 영향

없음.

## Event 영향

없음.

## 예외 상황

| 상황 | 동작 |
|---|---|
| 잠근 카드를 끌려고 함 | 드래그 시작 안 함. 위치 그대로. 클릭하면 모달은 열린다 |
| live 편집 불가 상태(`busy`·`error`·일정 미준비) | 기존처럼 버튼 `disabled` → pointerdown 무시 |
| 드래그 중 포인터가 레인 밖·창 밖으로 나감 | 포인터 캡처로 계속 추적. 목표 달은 0~마지막 가능 달로 잘림 |
| 드래그 중 pointercancel(터치 스크롤 전환 등)·Escape | 취소. 배치·이력 변화 없음 |
| 4px 미만으로 움직이고 뗌 | 클릭으로 처리 → 모달 열기 |
| 드래그로 옮긴 직후 click 이벤트 | 한 번 무시 (모달 안 열림) |
| 목표 달 = 원래 시작 달 | `move` 호출 안 함. 이력 추가 없음 |
| 레인 폭이 0(숨김·측정 불가) | 드래그 시작 안 함 (NaN 이동 방지) |
| 카드 7장 이상(live, 한 줄씩) | 기존 `LANE_CAP`(6)·`더 보기` 버튼 동작 그대로 |
| 효과 시작 달이 카드 첫 실행 달보다 앞(`band.from < a`) | 세로 점선만 띠 위쪽까지 |
| 띠 알약이 효과 기간보다 김 | 알약만 그리고 점선·화살표 생략 |

## 테스트 기준

`frontend/src/features/scenario-draft/__tests__/live-placement.test.tsx`에 추가·수정한다. jsdom은 레이아웃이 없으므로 레인 요소의 `getBoundingClientRect`를 폭 1200px로 stub한다.

정상 흐름
- live 카드(시작 0, 1개월)를 pointerdown(x=10) → pointermove(x=10+200) → pointerup 하면 시작 달이 2로 바뀌고(1200/12=100px/칸), 접근 이름이 새 달을 가리키며, `지금 배치 저장`이 활성화된다
- 위 드래그 후 `되돌리기` 한 번으로 원래 달로 돌아간다 (이력 1칸)
- 3px만 움직이고 떼면 이동하지 않고 `onEditEffects`가 호출된다(클릭)
- 드래그로 옮긴 직후에는 `onEditEffects`가 호출되지 않는다
- live 카드 3장(서로 안 겹침)이 **3줄**로 그려진다. 데모 모드의 같은 배치는 기존처럼 줄을 모은다
- 카드 A의 띠가 카드 A의 줄 안에 그려지고, 연결선 요소가 A의 첫 실행 달 가운데에서 시작한다
- 그래프 라벨에 `965.286` 대신 `965`가 보인다 (endingBalance 9,652,860원 입력)
- live 타임라인 머리글과 그래프 눈금이 `2026년 9월`, `10월` … `2027년 1월` … `8월`로 보인다. 카드 목록 기간 줄이 `2027년 2월–5월 · 4개월` 형식이다

실패 흐름
- 잠근 카드는 pointerdown → move → up 해도 시작 달이 그대로다
- live 편집 불가(`busy: true`)면 드래그가 무시된다
- pointercancel 후에는 시작 달·되돌리기 이력이 그대로다
- 레인 폭 0이면 드래그가 무시되고 카드가 사라지지 않는다

주요 Edge Case
- 목표 달이 범위를 넘으면 마지막 가능 달에서 멈춘다 (4개월 카드는 12칸 중 시작 8까지)
- 기존 키보드 ← → 이동 테스트가 그대로 통과한다
- 카드 버튼에 `draggable` 속성이 없다 (기존 `draggable='false'` 기대 테스트는 이 기준으로 바꾼다)

실행 명령
- `cd frontend && npx vitest run src/features/scenario-draft/__tests__/live-placement.test.tsx src/features/scenario-draft/__tests__/LiveScenarioEditor.test.tsx src/app/prototype/schedule-layout.test.tsx`
- `cd frontend && npx vitest run`
- `cd frontend && npx tsc -b && npx vite build`

수동 확인 (실제 브라우저 — jsdom이 잡지 못한 원인이므로 필수)
- 광고차단 브라우저와 일반 Chrome에서: 카드 끌어 옮기기, 잠근 카드 안 움직임, 짧은 클릭 시 나비효과 모달 열림, 옮긴 뒤 `지금 배치 저장` → 새로고침 후 위치 유지
- 390px 폭(모바일)에서 카드 가로 끌기와 페이지 세로 스크롤이 둘 다 되는지
