# 카드 실행 월·운영 유형 선택·5단계 진행 화면 (FE-013)

작성일: 2026-09-17

Jira: S15P21A308-306 (Sprint 3)

상태: **확인 완료 (2026-09-17) → 구현 완료.** 확인 시 내려진 결정은 §확인 결과, 설계와 달라진 점은 §구현 결과에 적었다.

근거 Requirement:
- FR-SCN-005 — 저장·실행 전 카드명·실행 월·효과·금액·반복 여부·잠금 요약
- FR-SCN-008 — 직접 금액과 나비효과 비율·분모·기간을 구분해 수정
- FR-SCN-018 — 추천 실행 월 제시, 사용자가 실행 월 직접 선택 또는 `알아서 정해주세요` 명시 선택
- FR-SCN-019 — 실행 월 추가·해제·이동, 비연속 회차 유지, 새 변경은 이전 Preview/추천을 STALE
- FR-SCN-023 — 자동 배치 카드의 허용 실행 월 설정 (**이번 범위 제외** — §제외 범위)
- FR-SCN-026 — 5단계 진행, 이전 단계로 이동해도 입력 보존, 변경 후 STALE 표시
- FR-SCN-027 — 지키기형(KEEP_RESERVE) / 최고 매출형(MAX_REVENUE) 선택
- FR-SCN-030 — executionMonths(회차 시작 월 집합)와 runDurationMonths(회차 길이)를 별도 저장, USER_SELECTED / AUTO_PLACED 명시
- BR-040 — 운영 유형 두 값과 각각의 평가 기준. 기본 예측과 사용자 효과 가정은 바꾸지 않는다
- BR-041 — 자동 배치는 허용 실행 월 안에서만 선택
- BR-046 — 월말 보유 목표 = max(최소 유지 희망 잔액, 기본 예상 매출 × **확인한 비율**). MAX_REVENUE의 비율 항은 0
- BR-047 — executionMonths는 회차 시작 월, runDurationMonths는 회차 길이
- NFR-021 — 5개 주요 단계로 핵심 시뮬레이션 완료. 단계 표시·뒤로 가기·입력 보존

> 요청서가 인용한 `FR-SCN-028`은 `docs/requirements/FR-SCN.md:33`의 FE-013 행에 없다.
> BE-024·BE-032의 **Backend 배치 평가 규칙**이다. 이 Spec은 그것을 근거로 쓰지 않고,
> "프론트가 깨뜨리면 안 되는 제약"으로만 §핵심 설계 2에서 인용한다.

관련 API:
- CARD-09 `POST /businesses/{businessId}/stores/{storeId}/card-impact-summary` (상태 `REVIEW`) — **소비만**, 요청 모양 변경 없음
- CARD-06 / CARD-07 의 `operatingPolicy`·`moves[].executionMonths`·`allowedMonths`·`runDurationMonths` — **참조만**, 이번 범위에서 호출하지 않음

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-17-card-effect-modal-fe011.md` (S15P21A308-301) — 나비효과 확정 지문, CARD-09 요청 경계, scheduleMode 무효화 규칙의 정본
- `docs/specs/2026-09-14-be032-operating-policy-and-card-schedule-storage.md` — 서버 쪽 OperatingPolicy·회차 저장
- `docs/specs/2026-09-10-draft-workspace-fe021.md` — 초안 보존 모델

요구사항과 차이:
- `FR-SCN-023`(허용 월 설정 UI)을 이번 범위에서 제외한다. 사유는 §제외 범위. `docs/open-questions.md` **OQ-055** 로 기록했다.

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

---

## 목표

핵심 시뮬레이션 5단계가 **계약 값**으로 돌아가게 한다.

다섯 화면(`SimPick` / `SimWhen` / `SimType` / `SimPlace` / `SimReport`)과 `SimStepBar`는
프로토타입에서 이미 이식되어 있다. 비어 있는 것은 화면이 아니라 **초안이 들고 있는 값**이다 —
운영 유형이 한글 라벨이고, 실행 시작 월 집합과 회차 길이가 계약 형태로 공유되지 않으며,
운영 유형을 바꿔도 이전 미리보기가 그대로 남는다.

## 구현 범위

### 1. 운영 유형을 계약 값으로 (FR-SCN-027 · BR-040)

- `frontend/src/features/scenario-draft/operatingPolicy.ts` (신규)
  - `OperatingProfileType = 'KEEP_RESERVE' | 'MAX_REVENUE'` — **두 값뿐이다.**
  - `reserveRatio`: `KEEP_RESERVE`에서 0.10~0.70, `MAX_REVENUE`에서 `null` (`prototype-v6.md:26`)
  - 라벨 파생: `KEEP_RESERVE` → `지키기형`, `MAX_REVENUE` → `최고 매출형`.
    **방향은 코드 → 라벨 한 방향**이다. 화면 문구는 표시 전용이고 판정에 쓰지 않는다.
- 초안 입력에 `profileType`·`reserveRatio`를 둔다.
  **확인 결과 2에 따라 `simType`·`keepPct`는 남기지 않고 제거한다** — 화면으로 내려보낼 때만
  `PrototypeV7App`이 매핑한다.
- `prototypeWindow.PLACE_FLOORS`에 남은 `안정형` / `균형형` / `성장형`을 지운다.
  어느 화면도 이 세 값을 고를 수 없는 죽은 값이며, `prototype-v6.md:25`가
  "기존 STABLE/BALANCED/GROWTH는 역사 조회 전용"이라고 정했다.

### 2. 실행 시작 월과 실행 기간의 분리 (FR-SCN-030 · BR-047)

- `frontend/src/features/scenario-draft/executionSchedule.ts` (신규, 순수 함수)
  - 입력: `{ starts: number[], len: number }`(SimWhen 모델), `autos[card]`, 기본 예상 12개월의 `YYYY-MM`
  - 출력: `{ scheduleMode: 'USER_SELECTED' | 'AUTO_PLACED', executionMonths: string[], runDurationMonths: number }`
  - `executionMonths`는 **중복 없는 오름차순 회차 시작 월**이다. 회차 전체 월을 넣지 않는다.
  - 기본 예상 12개월을 확인하지 못했으면 `executionMonths`는 **빈 배열**이다. 월을 지어내지 않는다.
- `card-effect/impactSummary.ts`의 `impactRequest()`가 이미 같은 규칙으로 월을 만든다.
  **새 함수가 정본이 되고 `impactRequest`가 그것을 쓰도록 한 곳으로 모은다.** 규칙을 두 벌로 두지 않는다.

> **표현 정정 (재검토 반영).** 이 모듈을 `SimWhen`이 직접 호출하지는 않는다. 화면은 계속
> `{starts, len}`만 들고, 계약 값(`executionMonths`/`runDurationMonths`/`scheduleMode`)으로
> 옮기는 일은 이 모듈 **한 곳**에서만 일어난다. 그 모듈이 `SimWhen`의 회차와 `SimPlace`의 배치
> 위치를 **둘 다 입력으로 받는다**. §구현 결과 2를 따른다.

### 3. 단계 이동과 입력 보존 (FR-SCN-026 · NFR-021)

- `SimStepBar`의 다섯 단계(`at=0..4`)와 각 화면의 `이전` / `다음` 배선을 그대로 유지한다.
- 왕복 보존을 **테스트로 고정한다**: `sim-pick → sim-when → sim-type → sim-when → sim-type`을
  거쳐도 카드·금액·시작 월 집합·회차 길이·`알아서 정해주세요`·운영 유형·비율이 남는다.
- `SimWhen` / `SimType`의 지역 state는 `useState` 초기화라 props 변경을 다시 읽지 않는다.
  초안의 `sessionId`가 바뀌는 경우(새 계획 시작)에만 초기화되어야 한다 —
  현재 동작을 **바꾸지 않고 회귀 테스트만 추가한다.**

### 4. 변경 시 STALE (FR-SCN-019 · FR-SCN-026)

- **실행 월·회차 길이·자동 위임·배치·효과** 변경 → 기존과 동일하게 STALE.
  - 배치 Preview: `placementBasis`(카드별 `[spans, plans, autos]`)
  - CARD-09 요약: `impactKey(card, effects, months, scheduleMode)` — 301이 세운 것
- **운영 유형·비율** 변경 → **배치 Preview만** 이전 유형의 것이 남지 않게 한다. CARD-09 요약은 내리지 않는다.
  근거는 §핵심 설계 2. 실제 동작은 §구현 결과 4 를 따른다 — 목표선은 STALE 표시가 아니라 **즉시 재계산**이다.
- STALE 표시는 값을 **지우지 않는다**. 이전 입력의 설명이라는 것만 표시한다
  (301의 `invalidateImpact` 규칙).

### 5. 비율 확인 (BR-046 · prototype-v6.md:26)

- `reserveRatio` 기본 0.30은 **표시 기본값**이고 확정값이 아니다.
  사용자가 `지키기형` 카드를 명시적으로 선택했을 때만 "확인한 비율"로 본다.
- `MAX_REVENUE`를 고르면 `reserveRatio`는 `null`이다. 0.30을 남겨두지 않는다.

## 제외 범위

- **`FR-SCN-023` 허용 월(`allowedMonths`) 설정 UI.** 프로토타입 원본에 허용 월 입력 화면이 없고,
  `FRONTEND_PROTOTYPE_CONTRACT.md` 공통 인수 기준 1·5가 원본에 없는 화면 신설을 금지한다.
  대신 **301이 세운 차단을 유지한다** — `useCardImpact`의 `reason='AUTO_SCHEDULE'`이
  `AUTO_PLACED` 카드의 CARD-09 호출을 막고, 화면은 "직접 월을 고르면 요약을 만들어 드려요"를 표시한다.
  **`allowedMonths: []`를 보내 계약을 만족한 것처럼 처리하지 않는다.**
- CARD-06 / CARD-07 실제 호출, `operatingPolicy` 서버 저장, ScenarioVersion 생성.
  현재 `SimulationExecution`은 `UnconnectedExecution` 경로이고, 그 배선은 FE-010 / FE-021 범위다.
- 나비효과 모달 내부 동작, 확정 지문, CARD-10 추천 — 301(FE-011)이 소유한다. **건드리지 않는다.**
- `SimPlace`의 배치 도구·잠금·undo/redo — FE-010(300) 범위.
- `SimReport` 구성 — FE-014(303) 범위.
- 화면 문구·구획·색·여백 변경. 원본 대조 결과가 아니면 바꾸지 않는다.
- **`SimType` 의 기본 예상 매출 연결 (`SALES_M` 의존 제거).** `평균 387만원`·`적은 달
  303만원 / 많은 달 459만원`·막대 12개는 아직 `prototypeWindow.SALES_M` 하드코딩 배열에서 나온다.
  `FR-SCN-027`·`BR-046` 이 요구하는 **기본 예상 월매출**이 아니다.

  같은 `SALES_M` 을 `SimPlace` 의 목표선(`TGT`)도 쓰는데 그쪽은 FE-010(300) 소유다. 한쪽만
  실제 매출로 바꾸면 유형 화면의 "달마다 남길 돈" 과 배치 화면의 목표선이 어긋나 둘 다 샘플인
  지금보다 나쁘다. **2026-09-17 사용자 결정으로 두 화면을 묶어 후속 이슈에서 함께 처리한다** —
  `docs/open-questions.md` **OQ-057**. 주입 경로(`readRippleBasis`)는 301 이 이미 만들어 뒀다.

## 핵심 설계

### 1. 라벨과 코드의 방향은 하나다

한글 라벨을 코드로 되읽는 경로를 만들지 않는다. 초안은 `profileType`만 들고,
화면이 필요할 때 라벨을 파생한다. 역방향을 허용하면 `지키기형` 문자열이 판정 경로에 남아
문구를 고치는 순간 유형이 바뀐다.

`지키기형` 문자열 전역 치환을 하지 않는다 — 화면 문구·`aria-label`·프로토타입 외형이 함께 바뀐다.

### 2. 운영 유형은 평가 기준이지 예측이 아니다

`BR-040`과 `FR-SCN-028`이 "운영 유형은 기본 예측과 사용자 효과 가정을 바꾸지 않고 배치 평가
기준에만 쓴다"고 정했다. CARD-09 요청 payload(`card.md` §CARD-09)에도 `profileType`이 **없다**.

따라서 유형만 바꿨을 때:
- **배치 Preview는 STALE이다** — 월말 보유 목표선(`BR-046`)이 유형에 따라 달라지므로
  화면에 남은 목표선은 이전 유형의 것이다.
- **CARD-09 카드 요약은 STALE이 아니다** — 요약이 설명하는 입력(효과·실행 월)이 그대로다.
  여기서 STALE로 내리면 "유형이 요약을 바꾼다"는 없는 인과를 화면이 주장하게 된다.

이 갈래는 요청서의 "운영 유형이 바뀌면 미리보기/AI 요약을 STALE"와 어긋났다 →
**확인 결과 1에서 이 Spec 제안대로 확정됐다.**

### 3. Preview STALE과 배치 보존을 분리한다

`SimPlace`는 `key={draft.sessionId + placementBasis}`로 remount된다.
`placementBasis`에 유형을 그냥 넣으면 `SimPlace` 안에서 유형을 토글할 때마다
배치·잠금·undo 이력이 초기화된다(`SimPlace`는 `onType`으로 유형 변경을 자체 지원한다).

→ 유형은 `placementBasis`(remount 키)에 넣지 않는다. 배치·잠금은 남는다.

> 구현하며 확인한 결과 **유효성 키조차 필요 없었다** — 목표선은 저장된 값이 아니라 렌더마다
> 다시 계산된다. §구현 결과 4를 따른다.

### 4. 단위는 한 곳에서만 바꾼다

화면은 퍼센트(`30`), 계약은 비율(`0.30`)이다. 환산은 `operatingPolicy.ts` 한 곳에서만 한다.
301이 나비효과 비율에서 같은 사고를 겪었다(`01e49911` "CARD-09 payload를 계약에 맞춘다").

### 5. 트랜잭션·동시성·멱등성

해당 없음 — 프론트 지역 초안 상태이며 서버 쓰기가 없다.
늦게 도착한 CARD-09 응답 폐기(`requestId` 대조)는 301이 이미 처리했고 그대로 쓴다.

## API 영향

없음. CARD-09 요청 필드(`title` / `effects` / `scheduleMode` / `executionMonths` / `allowedMonths`)를
그대로 쓰고 새 필드를 만들지 않는다. CARD-06/07은 참조만 한다.

## DB 영향

없음.

## Event 영향

없음.

## 예외 상황

| 상황 | 처리 |
| --- | --- |
| 기본 예상 12개월을 확인하지 못함 | `executionMonths = []`. CARD-09는 `reason='NO_MONTHS'`로 호출하지 않고 안내를 표시한다. 입력·저장 경로는 살아 있다 |
| 카드가 `알아서 정해주세요`(자동 배치) | `scheduleMode='AUTO_PLACED'`. CARD-09 **호출 차단**(`reason='AUTO_SCHEDULE'`). `allowedMonths: []`를 보내지 않는다 |
| 시작 월을 하나도 고르지 않음 | 회차가 없다. `executionMonths=[]`이고 다음 단계로 넘어가도 배치할 회차가 없음을 화면이 알린다 |
| 회차 길이가 12월을 넘김 | 기존 `maxLen` 가드를 유지한다 (`len <= 12 - max(starts)`) |
| `MAX_REVENUE` 선택 후 `KEEP_RESERVE`로 되돌림 | 이전에 확인한 비율을 복원한다. 확인한 적이 없으면 표시 기본값 0.30을 다시 **미확인** 상태로 보여준다 |
| 사업장·매장이 바뀜 | 301의 규칙대로 이전 요약을 흐리게 남기지 않고 비운다 |

## 테스트 기준

### 정상 흐름
- `sim-pick → sim-when → sim-type → sim-place`로 진행하면 `SimStepBar`가 1..4단계를 순서대로 표시한다 (NFR-021)
- 비연속 시작 월 여러 개를 고르면 `executionMonths`가 **중복 없는 오름차순 시작 월**이고,
  `runDurationMonths`는 회차 길이로 따로 남는다 (BR-047)
- `KEEP_RESERVE` 선택 시 `reserveRatio`가 0.10~0.70 범위의 비율이고, `MAX_REVENUE` 선택 시 `null`이다

### 실패 흐름
- 기본 예상 12개월이 없으면 `executionMonths=[]`이고 CARD-09를 부르지 않는다
- 자동 배치 카드는 CARD-09를 부르지 않는다. 어떤 경로로도 `allowedMonths: []`가 전송되지 않는다 (301 회귀 방지)
- 유형을 바꿔도 CARD-09 요약이 `STALE`로 내려가지 않는다 (§핵심 설계 2 — 확인 후 확정)

### 주요 Edge Case
- `sim-when → sim-type → sim-when → sim-type` 왕복 후 시작 월 집합·회차 길이·자동 위임·유형·비율이 모두 남는다 (FR-SCN-026)
- 실행 월을 바꾸면 배치 Preview와 CARD-09 요약이 모두 STALE이 된다
- 유형을 바꾸면 배치 Preview만 STALE이 되고 **배치·잠금은 남는다** (§핵심 설계 3)
- 유형 라벨 문구를 바꿔도 `profileType` 판정이 바뀌지 않는다

### 실행 명령

```
cd frontend && npm ci && npm run typecheck && npm run lint && npm run test && npm run build
```

시각 검수는 자동 테스트로 대체하지 않는다. `#sim-when`·`#sim-type`을 원본과 같은 viewport·같은 단계에서
대조하고, 기능 테스트와 따로 기록한다 (`FRONTEND_PROTOTYPE_CONTRACT.md` 공통 인수 기준 4).

---

## 확인 결과 (2026-09-17)

1. **운영 유형 변경 시 CARD-09 요약은 STALE 로 내리지 않는다.** `profileType` 은 CARD-09 payload 와
   영향 계산 가정에 들어가지 않는다. 배치 Preview 만 이전 유형의 것이 남지 않게 한다.
   CARD-09 가 나중에 운영 유형을 받게 되면 그때 `ImpactKey` 에 넣어 무효화한다.
2. **표시용 한글 상태를 독립 상태로 남기지 않는다.** 초안의 정본은 `profileType` · `reserveRatio` 이고
   `지키기형`/`최고 매출형` 은 화면에서 매핑해 표시한다. 기존 `simType`/`keepPct` 는 제거·대체한다.
3. **`FR-SCN-023` 은 범위 밖이고 OQ 에 기록한다.** `AUTO_PLACED` 의 CARD-09 차단을 유지하고
   빈 `allowedMonths` 를 보내지 않는다.

추가 조건: `PLACE_FLOORS` 의 폐기된 세 유형은 참조처를 확인한 뒤 두 코드만 남긴다 ·
실행 월·회차 길이 파생은 초안과 요청 조립이 함께 쓰는 순수 함수로 둔다 ·
301 의 `scheduleMode` 무효화·abort·확정 지문을 회귀 테스트로 보호한다.

---

## 구현 결과

### 1. 초안의 정본이 계약 값이 되었다

`PreviewDraftInput` 의 `simType: string` · `keepPct: number` 를 **제거**하고
`policy: OperatingPolicyDraft` 하나로 바꿨다 (`features/scenario-draft/operatingPolicy.ts`).

- `profileType: 'KEEP_RESERVE' | 'MAX_REVENUE'` — 계약 값
- `reserveRatioPercent` — 화면 표기용 퍼센트 (계약 값이 아니다)
- `reserveRatioConfirmed` — `BR-046` 의 "확인한 비율" 인지
- `reserveRatio(policy)` — 계약에 실을 값. `MAX_REVENUE` 이거나 확인 전이면 `null` 이다

한글 라벨은 `profileLabel(code)` 한 방향으로만 나온다. 라벨을 코드로 되읽는 경로는 없다.
`SimType` · `SimPlace` 는 이제 코드를 주고받고, 문구만 `profileLabel` 로 만든다.
`PrototypeV7App` 이 그 경계다 — 설계에서 말한 "화면에서 매핑" 이 여기 한 곳이다.

`SimReport` 는 `type` · `pct` 를 읽지 않으면서 받고만 있었다. 초안에서 두 필드가 사라지며 같이 지웠다.

### 2. 실행 월·회차 길이 파생기를 한 곳으로 모았다

`features/scenario-draft/executionSchedule.ts` 가 유일한 파생기다.
`card-effect/impactSummary.ts` 의 `impactRequest()` 가 자체 계산을 버리고 이 함수를 쓴다.

**생산 호출부는 `impactRequest()` 하나다.** `SimWhen` 은 이 모듈을 부르지 않고 계속
`{starts, len}` 만 든다 — 화면 모델을 계약 값으로 옮기는 일이 여기 한 곳에서만 일어난다는 뜻이며,
"두 화면이 같은 함수를 부른다" 는 뜻이 아니다. 대신 이 모듈이 `SimWhen` 의 회차(`plans[card]`)와
`SimPlace` 의 배치 위치(`simRuns`)를 **둘 다 입력으로 받는다**.

`impactRequest()` 는 이제 `scheduleMode` 와 `runDurationMonths` 도 돌려준다.
전에는 `simulation.tsx` 가 `autos[card] ? 'AUTO_PLACED' : 'USER_SELECTED'` 를 따로 계산해
`useCardImpact` 에 넘겼다 — 같은 판단이 두 곳에 있었다. 지금은 `autoPlaced` 를 한 번 넣고
`ripImpact.scheduleMode` 를 그대로 쓴다.

#### 재검토에서 잡힌 결함 — 비연속 실행 월이 한 달로 줄었다 (HIGH)

`prototypeWindow.simRuns` 는 `offs = [0]` 으로 고정돼 **첫 회차 하나만** 돌려준다
(`simulation-result.tsx:214`, 주석 "유형에 맞는 최적 배치 하나만 보여줍니다"). 그 결과를 그대로
계약에 실었기 때문에, `SimWhen` 에서 10월·12월·2월을 골라도 CARD-09 에는 `['2026-10']` 만 나갔다.

`simRuns` 자체는 고치지 않았다 — `SimPlace` 의 타임라인·잔액 곡선·나비효과 구간·추천 점수가
모두 그 함수를 쓰고, 그것은 FE-010(300)의 화면이다. 대신 `executionStartIndexes(schedule, runs)` 를
두어 **회차 집합은 `SimWhen` 의 `starts` 에서 읽고, 배치가 옮긴 만큼(`배치 시작월 − 원래 첫 시작월`)을
전체에 함께 적용**한다. 개수와 간격이 보존되고, 옮긴 뒤 12월을 넘기는 회차는 버린다.

처음 작성한 단위 테스트는 `runs` 에 여러 회차를 **직접 넣어** 검증했기 때문에 이 손실을 잡지 못했다.
그래서 `card09Request.test.tsx` 를 추가했다 — 실제 화면에서 세 달을 고르고 배치 화면까지 진행해
`fetch` 로 나가는 **요청 본문**을 그대로 읽는다. 이 테스트는 `schedule` 전달을 빼면 실패한다
(`expected ['2026-10'] to deeply equal ['2026-10','2026-12','2027-02']`).

#### 2차 재검토에서 잡힌 결함 — 넘치는 회차를 조용히 지웠다 (HIGH)

첫 수정은 이동 후 1년을 벗어난 회차를 `filter` 로 버렸다. `BR-047` 은 "기간 초과를 **확인 없이
수정**하지 않는다" 이고, 세 회차 중 둘만 보내는 것은 **사장님이 만들지 않은 계획**을 계약에 싣는
것이다. 그 삭제를 정상으로 고정한 테스트도 함께 잘못이었다 (게다가 그 픽스처 `starts:[0,6,10]·len:3`
은 `SimWhen` 의 `maxLen` 상 만들 수 없는 값이었다).

`executionStartIndexes` 가 이제 **`null`** 을 돌려주고, `executionSchedule` 이
`scheduleState: 'OUT_OF_RANGE'` 로 표시한다. `useCardImpact` 는 새 사유 `SCHEDULE_OUT_OF_RANGE`
로 **CARD-09 를 부르지 않고**, 모달이 "실행 회차가 1년을 벗어났어요. 기간 정하기에서 회차를
조정하거나 카드를 옮기면 요약을 만들어 드려요" 를 표시한다. 사장님이 할 일이 다른 사유들과
나눈 경위는 아래 4차 재검토 항목에 있다.

**이동량을 줄이는 선택지는 택하지 않았다.** 그러면 화면은 카드를 옮긴 자리에 그리는데 계약은 다른
달을 말하게 된다. 화면 쪽 경계를 먼저 고쳐야 하는데 그것은 FE-010(300) 범위다 — `docs/open-questions.md`
**OQ-056**.

#### 회차 길이의 정본도 `schedule` 이다

`runDurationOf(runs)` 를 쓰고 있었다. `schedule` 이 있는데 배치 run 이 비면 사장님이 고른 3개월이
1개월이 됐다. `scheduleDuration(schedule, runs)` 이 `schedule.len` 을 정본으로 쓰고, 모를 때만
배치가 그린 첫 회차에서 센다. 범위 이탈 판정도 같은 길이를 쓴다.

#### 3차 재검토에서 잡힌 결함 — 배치의 임시 위치를 확정 실행 월로 보냈다 (HIGH)

`if (!authored.length) return placed` 가 **`schedule` 부재**와 **`starts = []`** 를 구분하지 않았다.

`SimWhen` 은 시작 월을 전부 해제하면 배치용 임시 구간 `[2, 2]` 를 만들어 준다(`simulation.tsx`
의 `span` 파생). 그래서 사장님이 월을 하나도 고르지 않았는데 **11월이 확정 실행 월로 CARD-09 에
나갔다.** `USER_SELECTED` 의 실행 월은 사장님이 직접 고른 월이라는 계약과 어긋난다. 여기서도
제 테스트가 그 fallback 을 정상으로 단언하고 있었다.

이제 `schedule` 이 **없을 때만**(옛 초안) `runs` 로 떨어지고, `schedule` 이 있는데 `starts` 가
비면 `[]` 를 유지해 `NO_MONTHS` 로 막는다. `starts` 에 12칸 밖의 값이 섞이면 성한 것만 골라
계속하지 않고 `null`(INCOMPLETE)이다 — 회차를 조용히 지우지 않는다는 `BR-047` 과 같은 규칙이다.

#### 4차 재검토 — 사유를 셋으로 나누고, 배치가 없을 때도 기간을 검사한다

**사유 분리.** `NO_MONTHS` 하나가 두 원인을 덮고 있었다. 사장님이 할 일이 다르므로 나눴다.

| 사유 | 원인 | 사장님이 할 일 | 화면 문구 |
| --- | --- | --- | --- |
| `NO_START_MONTHS` | `starts = []` | 기간 정하기에서 시작 월 선택 | "실행 시작 월을 선택하지 않았어요. 기간 정하기에서 시작 월을 고르면 요약을 만들어 드려요." |
| `NO_MONTHS` | 기본 예상 `YYYY-MM` 미확인 | 기본 예상 자료 확인 | "실행 월을 확인하지 못했어요. 기본 예상을 불러오면 요약을 만들어 드려요." |
| `SCHEDULE_OUT_OF_RANGE` | 회차가 1년 초과 · 범위 밖 index | 회차나 배치 조정 | "실행 회차가 1년을 벗어났어요. 기간 정하기에서 회차를 조정하거나 카드를 옮기면 요약을 만들어 드려요." |

`executionSchedule` 이 `scheduleComplete: boolean` 대신 `scheduleState: 'READY' | 'NO_START_MONTHS' | 'OUT_OF_RANGE'` 를 돌려주고, `useCardImpact` 가 그대로 사유로 옮긴다. 셋 다 CARD-09 를 부르지 않는다.

**기간 검사는 배치 유무와 무관하다.** `if (!placed.length) return authored` 가 배치가 없을 때 기간 초과 검사를 통째로 건너뛰었다. `{ starts: [11], len: 3 }` 은 12월부터 3개월이라 넘치는데 `READY` 로 나갔다. 현재 화면에서는 만들기 어렵지만 복원된 초안·요청 조립 경계에서 들어올 수 있다. 이제 이동량만 `0` 이 되고 검사는 같이 돈다.

세 갈래를 사유로 구분한다.

| 상태 | 결과 | 사유 |
| --- | --- | --- |
| 옛 초안 (`schedule` 없음) | 배치가 말하는 그대로 | 해당 없음 |
| 시작 월 미선택 (`starts = []`) | `executionMonths = []` | `NO_START_MONTHS` — 부르지 않는다 |
| 이동 초과 · 범위 밖 index · 배치 없이 기간 초과 | `null` | `SCHEDULE_OUT_OF_RANGE` — 부르지 않는다 |

#### 어떤 조작이 회차를 넘치게 하는가 (조사 결과)

| 경로 | 결과 |
| --- | --- |
| 드래그·키보드 이동 (`move`) | **넘칠 수 없다.** 카드의 전체 구간 폭(`spans[card]`)을 0~11 에 가두므로 마지막 회차가 밖으로 못 나간다 |
| 추천 배치 적용 (`applyRec`) | **넘칠 수 있다.** span 을 한 회차 크기(`[m, m+len-1]`)로 바꾸고 `m` 을 `12-len` 까지 시험하므로 회차가 둘 이상이면 뒤쪽이 밀린다 |

그래서 전체 앱 흐름을 키보드로 몰아 재현하는 테스트는 **만들 수 없었다**(이동 경계가 막는다).
어느 `m` 이 뽑히는지는 추천 점수 함수가 정해 결정론적이지도 않다. 대신 `SimPlace` 에 그 결과
상태를 직접 주고 화면이 요약을 막는지 확인한다 — 실제 화면·실제 배선이며 결정론적이다.

### 3. 배치 화면의 추천안 적용도 비율 확인이다 (재검토 반영, MEDIUM)

`SimPlace` 의 추천안 적용(`applyRec`)은 `onType(code)` 로 유형만 바꾸고 확인 상태는 올리지 않았다.
`MAX_REVENUE` 로 들어온 사장님이 배치 화면에서 `지키기형` 추천을 적용하면 화면은 30% 목표선으로
계산하는데 `reserveRatio()` 는 `null` 이었다 — 화면 계산과 계약 값이 갈렸다.

`applyRec` 은 추천 버튼을 눌러야만 실행되고 그 순간 배치까지 바뀌는 **명시적 행동**이다.
그래서 `PrototypeV7App` 의 `setProfile` 을 `confirmProfile` 로 바꿔 그때 비율이 확인되게 했다.
차단하는 쪽은 원본에 없는 UI 가 필요해 택하지 않았다.

### 4. 운영 유형 변경에 STALE 상태가 필요 없었다 (설계와 달라진 점)

Spec §구현 범위 4 는 "운영 유형이 바뀌면 배치 Preview 를 STALE 로 내린다" 고 적었다.
구현하며 확인하니 **내릴 대상이 없다.**

- 월말 보유 목표선(`TGT`)은 `SimPlace` 가 렌더마다 `pct` · `keepMode` 에서 만든다. 저장된 값이 아니다.
- 추천 두 안(`RECS`)의 `useMemo` 의존성에 이미 `pct` · `mode` 가 있어 유형이 바뀌면 다시 계산된다.
  `recFresh` 가 "추천이 다시 계산됐다" 를 화면에 알린다 — 301 이전부터 있던 동작이다.
- 초안의 `placement` 는 `span` · `locks` · `rip` 만 담는다. 곡선·목표선을 담지 않는다.

즉 이전 유형의 미리보기가 남을 자리가 없고, STALE 배지를 새로 붙이면 **이미 새 값인 화면에
"옛 값" 이라고 적는 것**이 된다. 그래서 상태를 추가하는 대신 **"남지 않는다" 를 테스트로 고정했다** —
유형을 바꾸고 배치 단계로 가면 `남겨둘 목표` 열이 사라지고, 되돌리면 다시 나타난다.
이 테스트는 실제로 물린다: `SimPlace` 의 초기 `mode` 를 상수로 고정해 보면 실패한다.

배치·잠금은 그대로 남는다. 유형을 `placementBasis`(remount 키)에 넣지 않았기 때문이다
(§핵심 설계 3 대로다).

`ImpactKey` 에는 `profileType` 을 넣지 않았다 — §확인 결과 1.

### 5. Self-review 에서 잡은 결함 — 화면을 보기만 해도 비율이 확인됐다

처음 배선은 `SimType` 의 `onDraftChange` 와 `onNext` 를 같은 함수로 처리했다.
`SimType` 은 열리자마자 `useEffect` 로 현재 값을 한 번 보고하므로, **화면을 보기만 해도**
기본 30% 가 `BR-046` 의 "확인한 비율" 이 되고 초안에 고친 적 없는 변경 이력(`revision`)이 생겼다.
그러면 `beforeUnload` 경고와 "편집하던 초안" 복귀가 아무것도 안 한 사용자에게 걸린다.

`selectProfile`(지금 고르고 있는 값을 옮기기)과 `confirmProfile`(이 유형으로 다음 단계에 가기)을
나눠서 고쳤다. 확인은 `onNext` 한 곳에서만 일어난다. `selectProfile` 로 같은 값을 다시 보고하면
같은 객체가 나와 `edit()` 의 동등 비교에 걸려 초안이 바뀌지 않는다.

### 6. `PLACE_FLOORS` 참조처 확인

`prototypeWindow.PLACE_FLOORS` 는 `src/` 안에서 **읽는 곳이 없었다** (할당 한 줄뿐).
`안정형` / `균형형` / `성장형` 을 지우고 `KEEP_RESERVE` · `MAX_REVENUE` 두 코드만 남겼다.

같은 세 이름이 `entities/prototype-data.ts` 와 `CandidateCompare` · `scenario-editor.tsx` 에도 있으나
그쪽은 별개의 옛 화면(`LF_DATA` 전략 목록)이고 FE-013 의 5단계 흐름에서 도달할 수 없다.
`FRONTEND_PROTOTYPE_CONTRACT.md` 의 다른 담당 범위라 건드리지 않았다.

### 7. 301 회귀 보호

301 이 남긴 `useCardImpact.test.tsx` · `impactSummary.test.ts` 의 `AUTO_SCHEDULE` 차단 ·
`scheduleMode` 무효화 · abort · 확정 지문 테스트를 **그대로 두고 전부 통과시켰다.**
여기에 `impactRequest` 가 `scheduleMode` 를 계약대로 만드는지 확인하는 세 건을 더했다.

### 8. 새 파일·테스트

| 파일 | 내용 |
| --- | --- |
| `frontend/src/features/scenario-draft/operatingPolicy.ts` | 두 코드 · 확인한 비율 · 라벨 파생 |
| `frontend/src/features/scenario-draft/executionSchedule.ts` | 실행 월 · 회차 길이 · `scheduleMode` 단일 파생기 |
| `frontend/src/features/scenario-draft/operatingPolicy.test.ts` | 13건 |
| `frontend/src/features/scenario-draft/executionSchedule.test.ts` | 36건 |
| `frontend/src/app/prototype/simulationSteps.test.tsx` | 6건 — 5단계 · 두 유형 · 왕복 보존 · 목표선 |
| `frontend/src/app/prototype/card09Request.test.tsx` | 6건 — **UI → CARD-09 요청 본문** 통합 · 세 사유별 차단과 화면 문구 |

---

> **Spec 작성 시 빠뜨린 것.** 이 `SALES_M` 항목은 처음 Spec 에 구현 범위로도 제외 범위로도
> 적히지 않았다. 그 탓에 시각 검수 기록에 "실제 Twin 위에서의 검수" 라는 **검수 문제인 것처럼**
> 적었는데, 실제로는 **미구현**이다. 2026-09-17 사용자 지적으로 바로잡았다.

## 남은 일

- `FR-SCN-023` 허용 월 입력 — `docs/open-questions.md` **OQ-055** 의 결정을 기다린다.
- 추천 배치 탐색이 뒤쪽 회차를 고려하게 하는 일 — **OQ-056**. FE-010(300) 범위다.
  그때까지는 계약 조립부가 INCOMPLETE 로 막는다.
- 실제 로그인 세션·연결된 Twin 위에서의 검수. 원본 대조 자체는 끝냈다 —
  [시각 검수 기록](../verification/2026-09-17-sim-when-type-visual-fe013.md).
- CARD-06 / CARD-07 에 `operatingPolicy`·`moves` 를 실제로 보내는 배선 (FE-010 / FE-021).
- 원본 대조 시각 검수 — `#sim-when`·`#sim-type` 을 같은 viewport·같은 단계에서 비교한다
  (`FRONTEND_PROTOTYPE_CONTRACT.md` 공통 인수 기준 4). 자동 테스트 통과가 이를 대신하지 않는다.

## 2026-09-17 리뷰 후속 — 동일 카드 회차 겹침 (S15P21A308-306 / FE-013)

사용자 결정: 같은 카드의 겹침은 안내하고, 서로 다른 광고는 별도 카드로 진행한다.
서로 다른 카드의 동일 월 실행은 허용하며 카드끼리의 기간을 비교하지 않는다.
같은 카드의 시작 월 사이 간격이 회차 길이보다 짧으면 OVERLAPPING_RUNS로 표시한다.
기간 정하기에 해당 카드명과 조정 안내를 표시하고, 나비효과 모달에서는 CARD-09 요청을
보내지 않는다. 입력한 시작 월·길이를 자동 변경하거나 회차를 합산·삭제하지 않는다.
사용자가 기간을 조정하면 기존 정상 요청 경로로 복귀한다. 맞닿은 비중첩 회차는 허용한다.
이는 BR-047·FR-SCN-019·030의 프런트 가드이며 서버 비용/효과 계산 규칙을 바꾸지 않는다.
공개 API·DB·Event·고정 아키텍처는 변경하지 않았다.
검증: [회차 겹침 후속 검증](../verification/2026-09-17-fe013-overlap-review-fix.md).
