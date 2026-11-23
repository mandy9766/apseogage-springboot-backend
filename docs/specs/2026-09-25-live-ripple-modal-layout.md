# 저장 초안 나비효과 모달 — 자동 추천 칩 · 매출%/지출% 두 칸으로 개편

작성일: 2026-09-25
Jira: 미정 (사용자 확인 필요)

근거 Requirement:
- FR-SCN-008 — 나비효과의 비율·분모·시작/종료 월·적용 여부를 구분해 수정한다. 매출 변화는 기본 예상 매출, 지출 변화는 기본 예상 운영비 기준
- FR-SCN-014 — 켠 나비효과의 단일 비율과 적용 기간을 사용자가 직접 입력·확정한다. AI 자동 수치 입력 없음. 미입력과 0을 구분
- FR-SCN-020 — 직접 효과와 나비효과를 구분해 비율·분모·기간 기준·출처·켜짐 상태를 저장한다
- FR-SCN-021 — 나비효과는 배치 카드 클릭 모달로 제공한다
- FR-SCN-029 — 카드 상세는 매장 맥락의 정성 나비효과를 보여주고 사용자가 필요한 효과만 선택한다. CARD-10은 숫자·기간을 생성하지 않는다
- FR-AI-004 — 정성 추천은 사용자 선택과 수치·기간 확정 전 카드에 반영하지 않는다
- FR-AI-013 — AI 장애 시에도 나비효과 직접 입력과 저장 경로를 유지한다
- BR-034 — 지출 나비효과는 기본 예상 대상 운영비 기준이며 매출·카드 직접 지출을 분모에 넣지 않는다
- BR-035 — 정성 나비효과 추천은 사용자 확인 전 카드·금융 입력을 바꾸거나 근거 없는 금액·비율·날짜를 만들지 않는다
- BR-042 — 선택·입력 확정 후에만 반영한다. 겹치는 동일 대상 효과를 확인 없이 합산하지 않는다
- BR-047 — v6 나비효과는 FIRST_EXECUTION 기준 기간에 한 번 적용한다. 12개월 계산 기간 밖은 계산하지 않는다

관련 API:
- CARD-10 카드 나비효과 정성 추천 (`docs/api-spec/endpoints/card.md`) — 소비만 한다. 계약 변경 없음
- CARD-03 카드 수정 (`docs/api-spec/endpoints/card.md`) — 기존 `patchCard(..., { effects })` 경로 그대로. 계약 변경 없음
- TWIN 기본 예상 조회 — `LiveScenarioEditor`가 이미 받은 응답을 분모로 재사용한다. 새 호출 없음

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-17-card-effect-modal-fe011.md — 나비효과 모달(프로토타입)·저장 효과 편집 원안
- docs/specs/2026-09-16-card-effect-recommendations.md — CARD-10 정성 추천

요구사항과 차이:
- **추천 출처 표기 제외 (사용자 결정, 2026-09-25)** — BR-042 "프리셋·내 가게 데이터·일반 가설의 출처와 한계를 구분", FR-SCN-029 "이유·출처·한계를 보여준다"와 다르게, live 모달의 추천 칩에는 `sourceRefs`·`limitations` 표기를 하지 않는다. 사용자의 현재 명시 요청(Source of Truth 1순위)을 따른다. Requirement 문구는 수정하지 않는다 — 팀 공유 대상.
- **종합 영향 요약(CARD-09, FR-SCN-022) live 모달에서 제외 (사용자 결정, 2026-09-25)** — 화면을 원하는 모양(추천 칩 + 두 칸)으로 맞춘다. FR-AI-013에 따라 요약 없이도 저장·실행 경로는 유지된다. 데모(프로토타입) 모달의 요약은 그대로 둔다.
- 관련 OQ: 없음 (`.claude/harness/open-questions.md` OQ-001~013 확인)

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

## 목표

저장된 초안(live)에서 배치 카드를 누르면 뜨는 `LiveCardEffects` 모달을, 데모 모달(`simulation.tsx` 프로토타입 나비효과 모달)과 같은 모양·흐름으로 바꾼다.

- 지금: "AI 추천 확인" 버튼을 눌러야 추천이 오고, 효과를 "직접 추가" 버튼으로 하나씩 만들어 체크박스·셀렉트 폼으로 입력한다.
- 바뀐 뒤: 모달이 열리면 CARD-10 추천을 자동으로 불러와 칩으로 보여주고, 사장님은 **매출 %**, **지출 %** 두 칸과 각 기간만 정해 "시뮬레이션에 적용하기"를 누른다.

## 구현 범위

1. **자동 추천** — `LiveCardEffects`가 마운트되면(카드가 바뀌면) `useRecommendation().request()`를 한 번 호출한다. `unavailable`이면 호출하지 않는다. "AI 추천 확인" 버튼을 없앤다.
2. **추천 칩** — "이 카드를 하면 따라올 수 있는 일" 아래에 `suggestions`를 칩으로 나열한다.
   - 부호: `(effectType === 'REVENUE_RATE_CHANGE' || effectType가 _INCOME으로 끝남) === (direction === 'INCREASE')`이면 `+`(초록 `#EDF7F2`/`var(--money-in)`), 아니면 `−`(빨강 `#FDF0EE`/`#D92D20`).
   - 칩 글자는 `title`만 쓴다. `reason`은 칩의 `title` 속성(툴팁)으로만 둔다. **`sourceRefs`·`limitations`·근거 버전은 표시하지 않는다.**
   - 칩은 누를 수 없다(보여주기 전용). 누른다고 효과가 추가되거나 값이 채워지지 않는다 (FR-AI-004, BR-035).
   - 상태 안내: `REQUESTING` → "추천을 확인하고 있어요." / `UNAVAILABLE_AI` → "지금은 추천을 만들지 못했어요. 직접 입력해도 되고, [다시 시도] 해도 돼요." / `UNAVAILABLE_BASIS` 또는 `unavailable` → "매장 기준 정보를 확인할 수 없어요. 비율은 계속 직접 입력할 수 있어요." (프로토타입 문구 재사용)
3. **두 칸 (매출이 늘어요 / 지출이 늘어요)** — 프로토타입 `renderSide`와 같은 레이아웃.
   - 큰 금액: 1년 합계 어림값(§핵심 설계 3). 아래 줄 `1년 합계 · {시작}~{끝}`.
   - "기본 예상 매출의 몇 %만큼" / "기본 예상 대상 운영비의 몇 %만큼": `[−] 값 [+]`, 정수 0~60, 직접 타이핑 가능(1~2자리 숫자). **처음 값은 비어 있다(`—`)** — 단, 이미 저장된 해당 효과가 있으면 그 값을 보여준다.
   - "효과가 이어지는 기간" + `N달` + `[시작 달] ~ [끝 달]` 셀렉트. 달 표기는 `M월`.
4. **헤더** — `나비효과` + 배지(`적용 중`/`적용 안 함`) + 제목 `{카드명}을 하면 따라오는 일` + 설명 한 줄 + 닫기(×). **카드 고정 버튼은 넣지 않는다.**
5. **하단 버튼** — `[적용 안 하기]` `[🦋 시뮬레이션에 적용하기]` (§핵심 설계 2).
6. **보존 안내** — 두 칸으로 표현할 수 없는 기존 BUTTERFLY 효과가 있으면 "다른 나비효과 N개는 그대로 유지돼요." 한 줄을 보여준다.
7. **분모 전달** — `LiveScenarioEditor`가 이미 가진 `selectedBaseline`을 `readRippleBasis`로 바꿔 `LiveCardEffects`에 새 prop(`basis: RippleBasis | null`)으로 넘긴다.
8. **제거** — "매출/지출/일회성/반복 지출 직접 추가" 버튼 4개, 효과별 fieldset 폼(체크박스·방향·기준·결제 방식·분할·확인 체크), "종합 영향 요약" 영역과 `useCardImpact` 사용, "취소"/"계획에 적용" 버튼.

## 제외 범위

- Backend·AI 서비스·API 계약·DB·Event — 변경 없음
- 데모(프로토타입) 나비효과 모달(`simulation.tsx` 내부) — 변경 없음
- 카드 고정(`locked`) 토글 — live 모달에 넣지 않음
- 추천 칩 클릭으로 효과 추가·값 채우기 — 하지 않음
- 프리셋 가설값으로 % 미리 채우기 — 하지 않음 (사용자 결정: 비워 둠)
- 일회성·반복 지출, 입금 지연 등 금액형/일수형 나비효과 입력 UI — 새 모달에서 만들 수 없음. 기존 저장값은 보존만 함
- `useCardImpact`·`impactApi`·`storedEffects`의 결제 조건 로직 삭제 — 다른 곳에서 쓰는지 확인 전 파일은 남긴다(모달에서 import만 제거)
- Requirement·API 명세 문서 수정

## 핵심 설계

### 1. 두 칸 ↔ 저장 효과 대응

| 칸 | 대응하는 BUTTERFLY 효과 |
|---|---|
| 매출이 늘어요 | `effectType=REVENUE_RATE_CHANGE`, `direction=INCREASE`, `valueUnit=RATE`, `rateBasis=BASELINE_REVENUE` |
| 지출이 늘어요 | `effectType=EXPENSE_RATE_CHANGE`, `direction=INCREASE`, `valueUnit=RATE`, `rateBasis=BASELINE_OPERATING_EXPENSE` |

- 모달을 열 때 `card.effects`에서 위 조건 + `editableEffect()`를 만족하는 **첫 번째** 효과를 각 칸에 올린다. 값(`value*100`)·기간(`startOffsetMonths`/`durationMonths`)·`enabled`를 칸 상태로 복원한다.
- 조건에 맞지 않는 BUTTERFLY 효과(금액형, DECREASE 방향, 비용 항목 분모, 같은 칸의 두 번째 이후 효과 등)와 모든 DIRECT 효과는 **손대지 않고 그대로** 저장 배열에 남긴다. 저장 배열은 CARD-03이 통째로 교체하므로 누락하면 삭제가 된다.
- 같은 칸 효과를 합산해 하나로 만들지 않는다 (BR-042).

### 2. 버튼 동작 (CARD-03 `effects` 교체)

- **시뮬레이션에 적용하기**
  - % 칸이 비어 있지 않은 쪽: 기존 효과가 있으면 그 효과를 갱신, 없으면 새 BUTTERFLY 효과를 만든다. `value = pct/100`, `enabled=true`, `confirmedByUser=true`(버튼 클릭이 확정 — FR-SCN-014), `inputMode=DIRECT`, `periodAnchor=FIRST_EXECUTION`, `startOffsetMonths = 시작 달 index − 첫 실행 달 index`, `durationMonths = 끝 − 시작 + 1`, `valueOperation=DELTA`, `recurrence=NONE`, `scope={type:'STORE', referenceKey:null}`. 새 효과의 `source`는 `USER_INPUT`, `changeCause`는 매출 칸 `USER_ESTIMATE` / 지출 칸 `COST_CHANGE` (현재 `add()`와 같은 값).
  - % 칸이 비어 있는 쪽: 기존 효과가 있으면 `enabled=false`, 없으면 아무것도 만들지 않는다. 비어 있음은 0이 아니다 — 0을 입력하면 0으로 저장한다 (FR-SCN-014).
  - 두 칸이 모두 비어 있으면 버튼을 막고 "매출이나 지출 중 하나 이상 %를 넣어 주세요."를 보여준다.
  - 저장 성공 시 모달을 닫는다. 실패 시 입력을 유지하고 기존 오류 문구와 "입력 버리고 최신 초안 확인"(`onReload`)을 보여준다.
- **적용 안 하기** — 두 칸에 대응하는 기존 효과를 `enabled=false`로 저장하고 닫는다. 대응 효과가 하나도 없으면 저장 없이 닫는다.
- **× / 바깥 클릭** — 저장 없이 닫는다. `busy` 동안은 닫지 않는다(현행 유지).
- 배지 `적용 중`: 두 칸 중 하나라도 저장 상태에서 `enabled=true`이면. 아니면 `적용 안 함`.

### 3. 1년 합계 어림 금액

- 칸마다 `Σ(m = 시작..끝) rippleAmount(basisAmount(basis, m, rateBasis), pct)` (원 정수, `rippleBasis.ts` 기존 함수 재사용). 화면은 만원으로 표기(`+1,959만원` / `−782만원`) — 프로토타입 `manWon`과 같은 형식.
- `pct`가 비었거나, `basis`가 `null`이거나, 구간 중 한 달이라도 분모가 `null`이면 `—`를 표시한다. 0으로 메우지 않는다 (BR-034, `rippleBasis.ts` 규칙).
- 이 값은 미리보기 어림값이다. 판정 숫자는 저장 후 Engine 결과가 기준이다 (CLAUDE.md 제1원칙). AI가 만든 숫자가 아니며 AI 응답에 숫자는 없다.

### 4. 기간 셀렉트

- 선택지는 `months`(12개월) 중 **첫 실행 달 이후**만. 끝 달은 시작 달 이후만.
- 기본값(저장값 없을 때): 시작 = 첫 실행 달, 끝 = `months` 마지막 달.
- 첫 실행 달을 `months`에서 찾지 못하면(자동 배치 전 등) 두 칸과 적용 버튼을 막고 "실행 월을 먼저 정해 주세요."를 보여준다.

### 5. 늦은 응답·재오픈

- 추천 요청 취소·늦은 응답 폐기·STALE은 기존 `useRecommendation`이 담당한다. `LiveCardEffects`는 `key={cardId}`로 카드마다 새로 마운트된다(현행).

## API 영향

- 없음. CARD-10(`useRecommendation`)·CARD-03(`scenarioEditorApi.patchCard`) 기존 요청 형식을 그대로 쓴다. CARD-09 호출은 live 모달에서 더 이상 나가지 않는다.

## DB 영향

- 없음

## Event 영향

- 없음

## 예외 상황

| 상황 | 동작 |
|---|---|
| 매장 문맥 없음(`unavailable`) | 추천 호출 안 함, 안내 문구, 두 칸 입력·저장은 가능 |
| CARD-10 실패 / 추천 0개 | `UNAVAILABLE_AI`/`UNAVAILABLE_BASIS` 안내, 다시 시도 링크(AI 실패만), 입력·저장 가능 (FR-AI-013) |
| 기본 예상(분모) 없음 | 1년 합계 `—`, 입력·저장 가능 |
| 첫 실행 달을 모름 | 두 칸·적용 버튼 비활성 + 안내 |
| 기존에 같은 칸 효과가 2개 이상 | 첫 번째만 편집, 나머지 보존 + 보존 안내 |
| 기존 금액형/일수형/비용항목 분모 나비효과 | 보존 + 보존 안내 |
| CARD-03 412/충돌/네트워크 실패 | 입력 유지, 오류 문구 + 최신 초안 확인 버튼 (현행) |
| % 입력 61 이상 / 숫자 아님 | 입력 무시(60 상한), 프로토타입과 동일 |

## 테스트 기준

`frontend/src/features/card-effect/__tests__/LiveCardEffects.test.tsx`를 새 화면 기준으로 교체한다.

정상 흐름
- 모달이 열리면 추천 어댑터가 **버튼 클릭 없이 1회** 호출된다.
- 추천이 오면 칩이 `title`로 보이고, 부호·색이 규칙대로 나온다(매출 INCREASE `+`, 매출 DECREASE `−`, 지출 INCREASE `−`).
- 칩에 출처 문구(`프리셋 가설`·`내 가게 데이터`·`일반 가설`)와 `limitations`가 **보이지 않는다**.
- 저장 효과가 없는 카드: 두 칸 % 가 `—`로 시작한다.
- 매출 15%, 기간 11월~8월로 적용 → `onSave` 인자에 `REVENUE_RATE_CHANGE/INCREASE/BASELINE_REVENUE/value 0.15/startOffsetMonths/durationMonths/confirmedByUser true/enabled true` 효과 1개가 추가되고 DIRECT 효과는 그대로다.
- 분모가 주어지면 1년 합계가 `rippleAmount` 합과 같은 만원 값으로 표시된다.
- 저장된 매출·지출 % 효과가 있는 카드는 값·기간이 칸에 복원되고 배지가 `적용 중`이다.
- 적용 안 하기 → 대응 효과가 `enabled=false`로 저장된다.

실패 흐름
- 추천 실패 시 안내가 나오고 % 입력·저장이 된다.
- 문맥 없음이면 추천 호출이 0회다.
- `onSave`가 `false`면 모달이 닫히지 않고 입력이 유지되며 오류가 보인다.

주요 Edge Case
- 두 칸 모두 비면 적용 버튼 비활성.
- 한 칸만 입력하면 빈 칸은 새 효과를 만들지 않는다. 빈 칸에 기존 효과가 있으면 `enabled=false`.
- 0% 입력은 0으로 저장된다(미입력과 구분).
- 기존 `ONE_TIME_EXPENSE` BUTTERFLY 효과와 두 번째 매출 % 효과가 저장 배열에 **값 그대로** 남고 보존 안내가 보인다.
- 시작 달 셀렉트에 첫 실행 달 이전 달이 없다.
- 분모 `null`이면 1년 합계 `—`.

회귀
- `npx vitest run src/features/card-effect src/features/scenario-draft src/app/prototype src/app/integration/qa004`
- `npm run typecheck`, `npm run lint`, `npx vitest run`
- 실제 화면: live 초안에서 배치 카드를 눌러 데모 모달과 같은 모양으로 뜨고, 적용 후 타임라인 나비효과 띠(`storedEffectBands`)가 기간대로 그려지는지 확인
