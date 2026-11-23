# 카드 1회 실행 · 여러 시작 달은 후보 · 맡기면 12개월 · 기간 초과는 잘라 계산

Jira: 미정 (사용자 확인 필요 — FE-013 계열은 S15P21A308-306)

작성일: 2026-09-25

근거 Requirement:
- FR-SCN-018 (사용자는 하나 이상의 실행 월을 직접 선택하거나 `알아서 정해주세요`를 선택할 수 있다)
- FR-SCN-019 (타임라인 실행 월 추가·해제·이동 — 비연속 회차·간격 유지 문구는 이번 결정과 충돌, §요구사항과 차이)
- FR-SCN-023 (자동 배치 허용 월 — "범위 또는 목록을 설정할 수 있다" 문구는 이번 결정과 충돌, §요구사항과 차이)
- FR-SCN-030 (executionMonths / runDurationMonths / USER_SELECTED·AUTO_PLACED 명시)
- BR-041 (자동 배치는 허용 실행 월 안에서만 월을 선택)
- BR-047 (executionMonths는 회차 시작 월, runDurationMonths는 회차 길이 — 겹침·기간 초과 문구는 이번 결정과 충돌)
- BR-008 (기준월 포함 12개월 월별 시뮬레이션 구간)
- NFR-002 (골든 결과는 수작업 정답과 일치)

관련 API:
- CARD-02 카드 추가 ([card.md](../api-spec/endpoints/card.md) `## [CARD-02]`) — 일정 검증을 CARD-07과 공유(`CardStorageService.schedule`)
- CARD-06 운영 유형 적용·자동 배치 (`## [CARD-06]`) — AUTO_PLACED 후보 탐색
- CARD-07 타임라인 실행 월 편집 (`## [CARD-07]`) — `moves[].scheduleMode / executionMonths / allowedMonths / runDurationMonths`

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-22-card-input-and-preview.md (§B-3 "겹침 규칙은 두고 안내를 고친다" — 이 Spec이 규칙 자체를 대체)
- docs/specs/2026-09-17-sim-when-type-steps-fe013.md (SimWhen 회차 개념 — 반복 회차 부분을 이 Spec이 대체)
- docs/specs/2026-09-24-search-v2-reduction-and-top10-ranking.md (탐색·순위 — 변경 없음, 이 Spec이 입력 후보만 바꾼다)

요구사항과 차이:
- **있음 — 사용자 결정(2026-09-25)으로 Living Document 개정이 선행돼야 한다(SDD §22).** 개정 전 구현 착수 금지.
  - D1. **카드는 한 번만 실행한다.** 같은 카드의 반복 회차(1월·5월·9월에 세 번)를 폐기한다. 여러 시작 달은 "그중 하나"의 **후보**다. → FR-SCN-019 "비연속 회차·간격을 유지", FR-SCN-030 "executionMonths는 중복 없는 비연속 시작 월 … 회차 수·간격을 지키며", BR-047 "잠금·회차 간격·길이를 보존하고 겹침 …" 문구 개정 필요.
  - D2. **`알아서 정해주세요` = 12개월 전부가 후보.** 사용자가 후보를 좁히는 수단은 "직접 여러 달 누르기"다. → FR-SCN-023 "허용 실행 월 범위 또는 허용 월 목록을 설정할 수 있어야 한다" 문구 개정 필요.
  - D3. **1년을 넘기는 후보도 고를 수 있고, 계산 기간(BR-008) 밖 부분은 계산하지 않는다.** → BR-047 "기간 초과를 확인 없이 수정하지 않는다" 문구 개정 필요.
  - D4. 직접 고른 카드도 후보가 2개 이상이면 탐색이 그 안에서 하나를 고른다. → BR-041 "직접 선택하거나 잠근 카드는 이동하지 않는다"에 "여러 달을 고른 카드는 그 달들 안에서만 고른다" 보강 필요.
  - OQ: `docs/open-questions.md` OQ-055(허용 월 입력 화면 부재, OPEN)·OQ-056(배치 이동 경계가 뒤쪽 회차를 보지 않음, OPEN)을 이 결정으로 `RESOLVED` 처리하고, 결정 기록 1건(D1~D4)을 신설해야 한다.
- Living Document 개정 완료(2026-09-25): `FR-SCN.md`·`BR.md`·`요구사항 정의서.md`(FR-SCN-019·023·030, BR-041·047), `card.md`(422 조건·runDurationMonths 설명), `open-questions.md`(OQ-055·056 RESOLVED, OQ-059 신설).
- Q1 (§핵심 설계 5) — 예전 초안을 다시 열 때 "맡김(12개월)"과 "직접 여러 달"을 저장값만으로 구분할 수 없다. 추천안 (a)로 구현, 사용자 확인 대기.

API 변경 여부:
- 있음 — **필드는 그대로, 검증 규칙만 바뀐다.**
  - 422 `INVALID_EXECUTION_MONTHS` 조건: "회차 겹침·기간 초과" 삭제, "`executionMonths` 2개 이상" 추가 (card.md CARD-02 `| 422 |` 행, CARD-03 `:579`, CARD-06 `:1018`, CARD-07 `:1219`, 규칙 문단 `:425`).
  - `runDurationMonths` 설명 "실행 회차 길이" → "한 번 실행이 이어지는 개월 수" (card.md `:219`, `:316`, `:472`, `:1130`).
  - `TimelineApprovalRequest` Schema 설명 "회차가 서로 겹치면 422 다" 갱신 (OpenAPI 생성물 — 코드 주석이라 구현 MR에서 함께 고친다).

Event Contract 변경 여부:
- 없음

## 목표

기간 정하기 화면에서 사장님이 "직원 채용 3달, 1월이나 2월 중 하나"를 고를 수 있어야 하고, 그 뜻 그대로 백엔드에 저장되고 계산돼야 한다.

지금은 세 군데서 막힌다.

| 증상 | 원인 |
|---|---|
| 1월 3달 상태에서 2월을 못 누른다 | 여러 시작 달을 **반복 회차**로 해석해 겹침을 막는다 (`simulation.tsx:583,586`, `editorInput.ts:70-81`, `CardStorageService.java:239-245`, `CardExecutionValidator.java:87-93`) |
| 1·2·3월을 누르면 `+`가 막힌다 | 회차 간격으로 기간 상한을 건다 (`simulation.tsx:541-545`) |
| 12월에 3달짜리를 못 고른다 | 프론트가 막고(`simulation.tsx:582`), 백엔드 검증이 막고(`CardExecutionValidator.java:81,107`), 자동 배치 후보에서 빼고(`OptimizationJobExecutor.java:578-582`), Engine은 넘치면 **효과 전체를 계산에서 뺀다**(`CardEffectExpander.java:188-190,213,222,293-295`) |

`알아서 정해주세요`는 체크 시 후보가 **지금 시작 달 하나뿐**이고(`simulation.tsx:557`), 켜기 전에 시작 달을 골라야 한다(`simulation.tsx:787`).

## 구현 범위

### FE — 기간 정하기 (`frontend/src/pages/ui/simulation.tsx` `SimWhen`)

1. **시작 달 = 후보.** 칠해진 달(다른 후보의 기간에 포함된 달)도 누를 수 있다. `overlaps` 비활성 조건을 없앤다(`:583`, `:586`의 `overlaps`).
2. **1년 초과 후보 허용.** `tooLate` 비활성 조건을 없앤다(`:582`, `:586`). 1년 밖 칸은 칠하지 않는다(기존 `endOf`의 11 상한 유지).
3. **`+` 상한 = 12.** `maxLen`(`:541-545`)은 시작 달과 무관하게 12를 돌려주고, `toggleStart`의 기간 축소(`:551`)를 없앤다.
4. **겹침 경고 제거.** `overlappingCards`(`:560-562`), 다음 버튼 조건(`:640`), 경고·"첫 시작 달만 유지"(`:644-651`)를 지운다.
5. **위쪽 "앞으로 1년" 달력.** 한 카드의 후보 막대가 겹치면 **후보마다 한 줄씩** 그린다(`:683-714`). 막대 라벨은 `{카드명} · 후보 k` 형태로 둘 이상일 때만 번호를 붙인다.
6. **`알아서 정해주세요`.**
   - 시작 달이 없어도 켤 수 있다(`:787` `disabled`에서 `!plan[n].starts.length` 조건 제거).
   - 켜면 허용 월 = 12개월 전부(인덱스 0~11). 달 버튼은 12칸 전부 칠한 상태로 **누를 수 없게** 보여준다(`choosingAllowed` 분기 `:573,579,586` 대체).
   - 끄면 켜기 전의 시작 달 후보로 돌아간다.
7. **문구.** 부제(`:635`) "시작 달은 여러 번 고를 수 있어요" → "여러 달을 고르면 그중 가장 좋은 달로 해드려요". 표 머리글(`:735`) "시작 달 · 맡기면 허용 월이 돼요" → "시작 달 (여러 개면 후보)". 체크박스 라벨(`:800`)은 `알아서 정해주세요`로 고정한다.

### FE — 저장 값 조립 (`frontend/src/features/scenario-draft/editorInput.ts` `timelineInput`)

8. 겹침 검사(`:70-81`), "시작 + 기간 ≤ 12" 검사(`:67`), 허용 월 검사(`:83`)를 지운다. 남는 검사: 카드 존재, 맡기지 않은 카드의 후보 1개 이상, 기간 1~12 정수, 인덱스 0~기간 끝 정수. 허용 월은 화면이 따로 들고 있지 않고 이 함수가 표로 만든다 — `allowed` 인자와 `SimWhen`의 `allowed` 상태·`allowedMonths` prop은 지운다.
9. move 조립 규칙:

| 화면 상태 | scheduleMode | executionMonths | allowedMonths |
|---|---|---|---|
| 맡김 | `AUTO_PLACED` | [후보 중 가장 이른 달] — 후보가 없으면 `months[0]` | 12개월 전부 |
| 직접, 후보 1개 | `USER_SELECTED` | [그 달] | [] |
| 직접, 후보 2개 이상 | `AUTO_PLACED` | [후보 중 가장 이른 달] | 후보 전부(오름차순) |

`runDurationMonths` = 기간. 효과 `durationMonths` = 기간(기존 `LiveScenarioEditor.tsx:269` 그대로).

10. `LiveScenarioEditor.tsx`의 초안 복원(`:359-367`): `AUTO_PLACED` 카드는 허용 월을 후보로 복원한다. 맡김/직접 구분은 **Q1 결정**을 따른다.

### BE — Simulation

11. **1회 실행 규칙.** `CardStorageService.schedule`(`:215-231`)에서 `executionMonths`가 2개 이상이면 422 `INVALID_EXECUTION_MONTHS`. 중복 검사 `rejectDuplicates`·겹침 검사 `rejectOverlap`(`:232-245`)은 도달 불가가 되므로 지운다(중복 2개도 "2개 이상"으로 걸린다). CARD-02·CARD-03·CARD-07 모두 이 함수를 쓴다.
12. **실행 전 검증.** `CardExecutionValidator.checkRuns`(`:63-95`): `executionMonths` 2개 이상이면 `INVALID_EXECUTION_MONTHS`(필드 `executionMonths`). `offset + duration > 12` 조건(`:81`)과 회차 겹침 루프(`:87-93`)를 지운다. `checkPeriod`(`:97-111`)의 `from + duration > 12`(`durationMonths`) 오류를 지운다. 효과 시작 자체가 기간 밖인 `from < 0 || from >= 12`(`startOffsetMonths`)는 유지한다 — 아무것도 계산되지 않는 입력이고, 거대한 오프셋이 Engine의 `plusMonths`에 닿는 것을 막는다.
13. **자동 배치 후보.** `OptimizationJobExecutor`(`:578-582`)의 "끝 달이 `latestCoveredMonth`를 넘는 후보 제외"를 **"기간 안에 끝나는 후보가 하나라도 있으면 그것들만, 하나도 없으면 넘치는 후보 전부"**로 바꾼다. 잘라 계산한 금액은 실제보다 작아 끝 달이 늘 싸 보이기 때문이다(같은 파일 `:688-690` 주석). 시작 달이 기준월 이전인 후보 제외(`!start.isBefore(baseMonth)`)는 유지한다.
14. **Engine 잘라 계산.** `CardEffectExpander`:
   - `RECURRING`(`:186-190`)·`RATE`(`:291-295`): `latestCoveredMonth` 뒤 첫 달에서 **멈춘다**(`break` — 달은 오름차순이라 이후도 전부 밖이고, 거대한 `durationMonths`로 긴 반복을 돌지 않는다). 효과는 resolved다.
   - `ONE_TIME` 일시불(`:213-215`): 시작이 기간 밖이면 entry 0개, resolved.
   - `ONE_TIME` 분할(`:222-224`): 기간 안 회차만 만들고 밖 회차는 버린다. 선납·분할 금액 계산식은 바꾸지 않는다(버린 회차 금액을 앞으로 당기지 않는다).
   - 클래스 주석(`:43-45`)의 "평가 기간 밖으로 나가면 unresolved" 항목을 새 규칙으로 고친다.
   - 겹침 검사(`claimed`, `:183,191-195,288,296-298`)는 한 번 실행이면 도달하지 않지만 **그대로 둔다** — 저장 경로를 우회한 입력에 대한 방어다.

## 제외 범위

- CARD-09 영향 요약(`useCardImpact` `AUTO_SCHEDULE` 차단, `CardPeriodGuard`, `CardImpactMetricAssembler`). 후보가 2개 이상인 카드는 `AUTO_PLACED`가 되어 지금처럼 요약이 막힌다. 1년 초과 후보의 요약 안내(`executionStartIndexes` `OUT_OF_RANGE`)도 그대로다.
- 4단계 카드 배치하기(`SimPlace`)의 드래그·키보드 이동·`applyRec`. 1회 실행이 되면 OQ-056의 "뒤쪽 회차" 문제는 사라지지만 화면 코드는 건드리지 않는다.
- `PlacementSchedule`의 묶음 이동(`at`)·간격 검사(`allowed`) — executionMonths가 1개면 그대로 맞게 동작한다.
- 탐색 축소 ⓪등급(FR-OPT-003, 기간을 넘치는 달은 다른 달이 남을 때만 뺀다) — 변경하지 않는다.
- 1년 밖 부분이 잘렸다는 안내 문구의 API 필드 신설. 프론트가 `시작 + 기간 > 12`로 스스로 판단해 기간 정하기 화면에 "1년 뒤 부분은 계산에 넣지 않아요"를 보여준다.
- 반복 회차로 저장된 예전 초안의 자동 변환 Migration. 실행 전 검증이 INCOMPLETE로 막고, 사장님이 기간 정하기에서 다시 저장하면 새 규칙으로 저장된다(§예외 상황).
- 잠금(`locked`) 동작.

## 핵심 설계

1. **새 필드를 만들지 않는다.** "후보 중 하나"는 이미 `AUTO_PLACED + allowedMonths`가 표현한다(`OptimizationJobExecutor.java:570-590`). 직접 여러 달은 이 경로에 태운다. 후보 1개는 탐색 변수가 아니므로 `USER_SELECTED` 고정이다.
2. **한 번 실행은 저장 시점에 강제한다.** executionMonths 2개 이상을 422로 막으면 Engine·탐색·배치 승인 어디에서도 반복 회차가 생기지 않는다. 겹침 계산 규칙을 새로 정할 필요가 없다.
3. **기간 초과는 "계산 불가"가 아니라 "기간 밖이라 0"이다.** 지금 unresolved로 빼는 이유는 "계산했는데 결과에 안 보이는" 상태를 피하려는 것이었다(`CardEffectExpander.java:43-45`). 사용자 결정 D3으로 이 상태가 의도된 동작이 됐다. BR-008의 12개월 구간 자체는 바꾸지 않는다.
4. **결정론.** 후보 순서는 오름차순으로 저장하고 executionMonths는 가장 이른 후보다. 같은 화면 입력은 같은 요청을 만든다.
5. **Q1 — 예전 초안 복원 시 맡김/직접 구분.** 구현은 추천안 (a)로 진행했다(2026-09-25, 사용자 "구현진행해" — 선택지 자체에 대한 답은 대기).
   - 문제: 새 규칙에서 "맡김"과 "직접 여러 달"은 둘 다 `AUTO_PLACED + allowedMonths`다. 이전 방식으로 맡긴 카드는 허용 월이 일부만 저장돼 있다(`simulation.tsx:557`).
   - (a) **허용 월이 12개월 전부면 맡김, 아니면 직접 여러 달로 복원 (추천).** 저장된 후보를 넓히지 않아 사장님이 만들지 않은 계획을 만들지 않는다(BR-047의 "확인 없이 수정하지 않는다" 정신). 예전에 맡긴 카드는 "직접 여러 달"로 보이고, 체크박스를 다시 켜면 12개월이 된다.
   - (b) 예전 방식으로 맡긴 카드도 12개월로 넓혀 복원. 2026-09-25 대화의 "다시 열 때도 12칸"과 같지만, 저장된 값과 화면이 달라지고 구분 기준이 없어 직접 여러 달 카드까지 넓혀진다.
   - (c) 구분 필드 신설(API·DB 변경). 이 Spec 범위를 넘는다.

## API 영향

- 요청·응답 필드 변경 없음.
- CARD-02·CARD-07: `executionMonths` 2개 이상 → 422 `INVALID_EXECUTION_MONTHS`. 겹침·기간 초과로는 더 이상 422를 내지 않는다.
- CARD-06: 1년을 넘기는 후보 달도 탐색에 들어간다. 응답 형식은 같다.
- Gateway: 변경 없음(`RestCardClient`·`ErrorCode` 메시지 "실행 회차가 겹치거나 허용 기간을 벗어났습니다" 문구는 구현 MR에서 "실행 월은 하나만 저장할 수 있어요. 여러 달이면 후보로 저장해 주세요."로 맞춘다 — simulation·gateway `ErrorCode` 양쪽).

## DB 영향

- 없음. `scenario_card_execution_month`·허용 월 테이블 구조와 제약은 그대로다. 행 수가 카드당 1개로 줄어들 뿐이다.

## Event 영향

- 없음.

## 예외 상황

| 상황 | 동작 |
|---|---|
| 반복 회차(executionMonths 2개 이상)로 저장된 예전 초안으로 실행 | `CardExecutionValidator`가 `INVALID_EXECUTION_MONTHS`(`executionMonths`)를 낸다. 기존 실행 전 점검 안내로 표시된다. 기간 정하기에서 다시 저장하면 해소된다 |
| 예전 초안을 기간 정하기에서 열기 | `USER_SELECTED` 여러 달은 **후보**로 복원한다(뜻이 "반복"에서 "후보"로 바뀐다 — 저장 전까지 서버 값은 그대로). `AUTO_PLACED`는 Q1을 따른다 |
| 직접 여러 달 저장 후 CARD-09 영향 요약 | `AUTO_SCHEDULE`로 막힌다(제외 범위) |
| 맡긴 카드인데 후보가 모두 1년 밖으로 넘침 | 없음 — 맡김은 0~11 전부라 넘치지 않는 달이 항상 있다 |
| 12월 시작 3달 직접 선택 | 저장 성공. Engine은 12월분만 계산하고 1·2월분은 계산하지 않는다 |
| 분할 결제 일회성 효과가 1년 밖으로 넘침 | 기간 안 회차만 반영, 밖 회차는 버린다. 금액을 앞으로 당기지 않는다 |
| 저장 경로를 우회해 executionMonths 2개가 Engine에 들어옴 | `CardEffectExpander` 겹침 방어가 그대로 unresolved 처리한다 |

## 테스트 기준

### 정상 흐름

- FE `SimWhen`: 1월 3달 선택 후 2월 버튼이 활성이고, 누르면 후보가 [1월, 2월]이 되며 위 달력에 막대 두 줄이 그려진다.
- FE `SimWhen`: 후보 [1월, 2월, 3월]에서 `+`로 기간을 3달까지 늘릴 수 있다.
- FE `SimWhen`: 기준 달력의 마지막에서 두 번째 칸(예: 7월)에 3달 후보를 누를 수 있고 "1년 뒤 부분은 계산에 넣지 않아요"가 보인다.
- FE `SimWhen`: 시작 달 없이 `알아서 정해주세요`를 켤 수 있고, 켜면 12칸이 칠해진 채 비활성이며 다음 버튼이 활성이다.
- FE `timelineInput`: §구현 범위 9의 표 세 행이 각각 정확한 `scheduleMode / executionMonths / allowedMonths / runDurationMonths`를 만든다.
- BE `CardStorageService`: `USER_SELECTED` 1개·`AUTO_PLACED` 1개 + 허용 월 12개 저장 성공.
- BE `CardEffectExpander`: 월 200만 원 `RECURRING` 3달, 기간 마지막 달 시작 → entry 1개(−200만), unresolved 없음.
- BE `CardEffectExpander`: `ONE_TIME` 6개월 분할, 기간 마지막에서 두 번째 달 시작 → 기간 안 2회차만 생성, 금액은 기존 분할식과 같다.
- BE `OptimizationJobExecutor`: `AUTO_PLACED` 3달 카드, 허용 월 12개 → 끝이 넘치는 달도 후보에 포함되고 그 후보 평가가 잘린 금액으로 계산된다.
- 골든(NFR-002): 직원 채용 200만 원·3달·후보 [1월, 2월] → 선택된 후보의 월별 비용이 200·200·200이며 겹친 달이 400이 되는 후보는 없다.

### 실패 흐름

- BE `CardStorageService`/CARD-07: `executionMonths` 2개 → 422 `INVALID_EXECUTION_MONTHS`.
- BE `CardExecutionValidator`: executionMonths 2개인 예전 카드 → `INVALID_EXECUTION_MONTHS`(`executionMonths`).
- BE `CardStorageService`: `AUTO_PLACED` executionMonths가 허용 월 밖 → 기존대로 422.
- FE `timelineInput`: 후보 0개(직접, 맡김 아님) → 기존 오류 유지.

### 주요 Edge Case

- 후보 [1월, 1월] 중복 → 화면 토글이라 생기지 않고, 백엔드는 `executionMonths` 2개 이상으로 422.
- 후보 탐색: 3달 카드, 후보 [8월(기간 마지막 달), 1월] → 1월만 비교 대상. 후보 [7월, 8월](둘 다 넘침) → 둘 다 비교 대상.
- 기간 12달 + 9월 시작 → 기간 안 12개월 전부 계산, 넘침 없음.
- 기간 12달 + 마지막 달 시작 → entry 1개.
- `알아서` 켰다 끄기 → 켜기 전 후보로 돌아간다.
- `RATE` 효과 1년 밖 달 → 분모 조회 없이 건너뛴다(분모 없음으로 unresolved가 되지 않는다).

### 실행 명령

```bash
cd frontend && npx vitest run src/features/scenario-draft src/app/prototype && npm run typecheck
./gradlew :simulation-service:test --tests "*CardEffectExpanderTest" --tests "*CardExecutionValidatorTest" --tests "*CardStorageServiceTest" --tests "*InternalTimelineControllerTest" --tests "*OptimizationJobExecutorTest"
./gradlew :simulation-service:test
```

겹침 거부·기간 초과 거부를 단언하던 기존 테스트는 **요구사항 개정(D1·D3)에 따라** 새 기대값으로 바꾼다. 테스트를 통과시키려고 규칙을 약화하는 것이 아니며, 개정 전에는 바꾸지 않는다.
