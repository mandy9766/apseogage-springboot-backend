# BE-034 — Hard Constraint·실행 월·금융/사업 제약 Validator

Jira: S15P21A308-282 (Sprint 3)

작성일: 2026-09-14

근거 Requirement:
- FR-SCN-017 (카드 잠금, 해제 전까지 시점 유지)
- FR-SCN-019 (비연속 회차·잠금·간격 유지)
- FR-SCN-023 (허용 실행 월 범위, 직접 선택 월과 구분)
- FR-SCN-027 (지키기형/최고 매출형 평가 기준)
- FR-SCN-028 (월 순현금흐름이 음수여도 보유 현금으로 감당하면 제외하지 않는다)
- FR-SCN-030 (회차 시작 월 집합과 회차 길이 분리)
- FR-OPT-005 (Hard Constraint 위반 후보 제거)
- FR-OPT-006 (현금 부족 Hard Constraint 검사, 희망 보유 목표와 구분) — **"명시적 최소 현금" 절은 범위 밖, 아래 §제외 범위**
- FR-OPT-010 (불가능 상태와 충돌 조건 반환, 희망 목표 미달만으로 `NO_VALID_PLACEMENT` 금지)
- FR-SIM-005 (Cash Gap 최초 시점, 0원은 Gap이 아니다)
- FR-SIM-006 (최소 유지 잔액 위반, 기준과 같은 잔액은 위반이 아니다)
- FR-SIM-007 (최저 잔액) · FR-SIM-008 (최대 부족액) · FR-SIM-009 (안전마진, 목표 없으면 `null`)
- FR-SIM-020 (대출 = 현금 유입 + 부채 증가 + 상환 유출)
- BR-005 (Cash Gap 정의) · BR-006 (최소 유지 잔액 위반) · BR-007 (월별 보유 목표)
- BR-010 · BR-011 · BR-012 (부채·결제 조건) · BR-032
- BR-040 (운영 유형 2종과 평가 기준) · BR-041 (잠근 카드는 이동하지 않는다)
- BR-046 (희망 목표는 Soft Target) · BR-047

선행: BE-033 (S15P21A308-281), BE-024 (S15P21A308-262) — Jira Blocks 링크 연결 완료

---

## 전제와 확정 사항

이 Spec은 2026-09-14 사용자 결정 8건 위에 선다. 근거와 대안 비교는 `docs/open-questions.md` OQ-042 §결정 및 §함께 확정된 사항에 있다.

| # | 확정 | 이 Spec에서의 의미 |
|---|---|---|
| 1 | **Hard Constraint는 Cash Gap 하나** (OQ-042 2안) | 흐름별 분기가 사라져 판정이 단일 규칙이 된다 |
| 2 | `minimumReserve` 입력 경로는 범위 밖 (OQ-040 `OPEN` 유지) | 목표 미달 감점은 0원 기준으로 동작한다. **후보 제거에는 영향 없다** |
| 3 | 실행 월 미선택은 `INCOMPLETE_CARD_EXISTS`, **접수 시점 차단** | 차단 지점을 이 업무에서 신설한다 (§구현 범위 1) |
| 4 | 잠금 이동 거부는 `CARD_LOCKED` | `LOCKED_CARD_MOVE_NOT_ALLOWED` 폐기, `card.md` 반영 완료 |
| 5 | `FR-OPT-011` MVP 제외 | 신규 대출을 후보로 만들지 않는다 |
| 6 | `REVIEW` 계약으로 착수 (BE-032 전례) | `READY` 전환을 기다리지 않는다. 리스크는 §예외 상황 |
| 7 | 불가능 상태는 `resultState`로 통일 | `OPT-02`에 `resultState` 추가 완료, `feasible`은 파생 필드로 강등 |
| 8 | Jira는 링크·설명만 동기화 | 담당자·Sprint는 변경하지 않았다 |

API 변경 여부: **있음 (문서 반영 완료)** — `card.md` CARD-06 §3 오류표 3행 추가/치환, CARD-03·CARD-07 잠금 코드 치환, `opt.md` OPT-02 `resultState` 추가.
DB 변경 여부: **없음.** Event 변경 여부: **없음.**

---

## 목표

저장된 배치의 실행 가능성을 판정하고, Engine이 계산한 후보 결과에서 **Cash Gap 위반 후보만** 제거한다. 목표 미달 후보는 미달 월·금액과 함께 유지한다.

이 업무가 만드는 것은 **판정과 그 근거**다. 후보 생성·순위·축소는 BE-033, 점수 고도화는 BE-035, 재탐색은 BE-036이다.

---

## 구현 범위

### 1. 접수 차단 지점 신설 (확정 3)

**현재 문제**: `CardExecutionValidator`가 위반을 `Issue` 목록으로 반환하지만, 이를 호출하는 `CardValidationService.checkCurrentInputs`의 **호출부가 레포 전체에 0건**이다. `INCOMPLETE_CARD_EXISTS`는 예외로 던져진 적이 없다. 즉 실행 월을 아무것도 고르지 않아도 Job이 생성된다.

- Job 접수 경로(`SimulationJobIntake`)에서 대상 시나리오의 활성 카드 전체를 `CardValidationService`로 검사한다.
- `Issue`가 하나라도 있으면 **Job을 만들지 않고** `422`로 거부한다. 영속 Job·Outbox 트랜잭션 이전에 판정한다 (CLAUDE.md §5 — commit 후에만 `202`).
- 코드 매핑: `INCOMPLETE_CARD_EXISTS`(미선택·기준값 미확정) / `INVALID_EXECUTION_MONTHS`(중복·형식·허용 월 밖·회차 겹침) / `CARD_LOCKED`(잠긴 카드 이동).
- 한 요청에 여러 위반이 있으면 **가장 많이 발생한 코드가 아니라 위 순서의 우선순위**로 하나를 고르고, 나머지는 `details[]`에 담는다. 코드가 요청마다 흔들리면 프론트 분기가 불안정해진다.

### 2. `details[].field` 경로 규약

- 배열 인덱스 경로를 그대로 쓴다: `executionMonths[1].month`, `effects[0].durationMonths`.
- 카드를 특정해야 하는 위반은 `cards[cardId].executionMonths[1].month` 형태로 카드 ID를 포함한다.
- `common.md` §8의 `details[] = {field, reason, value}` 스키마를 그대로 쓰고 새 필드를 만들지 않는다.

### 3. Hard Constraint 판정 (단일 규칙)

후보 1개 = Engine이 계산한 `SimulationResult` 1개다.

- **제거 조건은 Cash Gap 하나다** — 12개월 중 **월말 잔액 < 0원**인 달이 하나라도 있으면 제거한다. `= 0원`은 위반이 아니다 (FR-SIM-005·BR-005).
- **월 순현금흐름 음수만으로는 제거하지 않는다** (FR-SCN-028). 판정 대상은 순현금흐름이 아니라 **월말 잔액**이다.
- `goalEvaluation.hardConstraintsSatisfied`를 채운다 — 현재 항상 `null`인 필드다.
- `minimumReserve` 미달은 **제거 대상이 아니다.** `status=TARGET_SHORTFALL`로 미달 월·금액만 표시한다 (BR-046). 확정 2에 따라 이 값은 당분간 0원이다.

### 4. 잠금·허용 월 저장 경로 검증

- CARD-07 저장 경로(`CardStorageService.toPatch`)는 현재 중복·회차 겹침만 검사하고 **`allowedMonths` 포함 여부를 검사하지 않는다.** `AUTO_PLACED` 승인 시 허용 월 밖 월이 저장을 통과한다.
- 저장 시점에 허용 월 소속 검사를 추가한다 (`card.md` CARD-07 §5가 이미 요구하는 내용).
- 잠긴 카드의 `executionMonths` 변경은 `CARD_LOCKED`로 거부한다.

### 5. 불가능 상태 산출 (FR-OPT-010)

유효 후보가 0건일 때만 만든다.

- `resultState = INFEASIBLE`, `conflicts[]`, `minimumRelaxations[]`
- `conflicts[].constraints`는 현재 계약에서 `"FIXED_CARD_DATE(직원 채용 10월)"` 같은 **비정형 문자열**이다. 이 Spec은 계약을 바꾸지 않되, **생성 규칙을 고정**해 재현 가능하게 한다: `{제약종류}({카드명} {실행월})`, 카드 오름차순 → 실행월 오름차순.
- **제약을 몰래 완화하거나 대출을 추가하지 않는다** (FR-OPT-010 인수 조건).
- 동기(`200`) 경로는 `422 NO_VALID_PLACEMENT`, 비동기(`202`) 경로는 Job `SUCCEEDED` + `INFEASIBLE`이며 **실패로 만들지 않는다.**

### 6. 판정 근거 기록

- `searchEvidence.rejectedByConstraint` = **Cash Gap으로 제거된 후보 수.** 목표 미달 후보는 여기 포함하지 않는다.
- 항등식을 고정한다: `evaluatedCandidates = (유효 후보 수) + rejectedByConstraint`. 제거는 **평가 후**에 일어난다(Engine 계산 없이는 Cash Gap을 알 수 없다).
- `generatedCandidates ≥ evaluatedCandidates`. 차이는 BE-033의 축소 루프에서 생긴다.

---

## 제외 범위

- **`FR-OPT-006`의 "명시적 최소 현금 Hard Constraint"** — MVP 범위 밖 (OQ-042 2안). 승격 입력을 만들지 않는다. **요구사항 축소이며 `open-questions.md`에 기록했다.**
- **`minimumReserve` 입력 경로 신설** — OQ-040, 별도 업무
- **`FR-OPT-011` 신규 대출 허용** — MVP 제외. 신규 대출을 후보로 만들지 않는다
- 탐색 상한 `N_TARGET` 산출 — BE-033 벤치마크 산출물
- Preference 점수·유사 후보 제거·추천안 1개 선정 — BE-035
- 제한 재탐색(FR-OPT-009)·확장형 검색 모듈(FR-OPT-012) — BE-036
- 카드 효과 → `CashflowEntry` 전개기 — **레포에 0건이고 소속 미확정** (`be033 spec:139`). 이 Spec의 입력 전제이지 산출물이 아니다
- 프론트 표시 — FE-013 (`To Do`). §프론트 영향 참조

---

## 핵심 설계

### 결정론 (NFR-002)

같은 `(scenarioVersion, twinVersion, engineVersion, operatingPolicy)`이면 다음이 **바이트 단위로 동일**해야 한다.

- 제거된 후보 집합과 `rejectedByConstraint`
- 오류 코드와 `details[]`의 순서
- `conflicts[]`·`minimumRelaxations[]`의 내용과 순서

판정에 `Map` 순회 순서나 `HashSet`을 쓰지 않는다. 정렬 키는 카드 ID 오름차순 → 실행월 오름차순으로 고정한다.

### 제거 대상은 "결과"이지 "입력"이 아니다

Cash Gap은 Engine이 12개월을 계산한 뒤에야 알 수 있다. 따라서 §1(접수 차단)은 **입력 형식 판정**이고 §3(Hard Constraint)은 **결과 판정**이다. 두 개를 같은 클래스에 합치지 않는다 — 호출 시점과 필요한 데이터가 다르다.

### 기존 테스트 3곳이 깨진다 (의도된 것)

`hardConstraintsSatisfied`를 채우면 "항상 `null`"을 고정한 단언이 실패한다.

| 위치 | 현재 | 변경 |
|---|---|---|
| `GoalEvaluation.java:26` javadoc | "BE-034 미구현이라 항상 `null`" | 실제 판정 결과를 담는다로 수정 |
| `GoalEvaluationTest.java:232-242` | `null` 단언 | Cash Gap 유/무에 따른 `true`/`false` 단언으로 교체 |
| `docs/specs/2026-09-11-dashboard-goal-metrics.md:122,318` | 같은 내용 Spec | 이 Spec으로 갱신됨을 명시 |

**테스트를 약화시켜 통과시키지 않는다** (CLAUDE.md §10). 단언을 지우는 게 아니라 **반대 방향 단언으로 교체**한다.

---

## API 영향

| API | 변경 | 상태 |
|---|---|---|
| CARD-06 §3 | `INVALID_EXECUTION_MONTHS` 행 추가, `INCOMPLETE_CARD_EXISTS`에 "실행 월 미선택" 명시, `CARD_LOCKED` 행 추가, `NO_VALID_PLACEMENT` 조건을 Cash Gap으로 한정 | 반영 완료 |
| CARD-03 / CARD-07 | `LOCKED_CARD_MOVE_NOT_ALLOWED` → `CARD_LOCKED` | 반영 완료 |
| CARD-06 §4 | 희망 잔액 승격 "미정" → "MVP 범위 밖" | 반영 완료 |
| OPT-02 | `resultState` 추가, `feasible` 파생 필드로 강등, `conflicts`/`minimumRelaxations` 조건을 `resultState` 기준으로 변경 | 반영 완료 |
| SIM-02 | `goalEvaluation.hardConstraintsSatisfied`가 실제 값을 갖게 됨 (계약 문구 변경 없음) | — |

### `ErrorCode` enum 신규 등록 필요

현재 없는 코드: `NO_VALID_PLACEMENT`, `NO_SEARCHABLE_VARIABLE`, `OPTIMIZATION_ALREADY_RUNNING`, `OPTIMIZATION_NOT_FOUND`, `OPTIMIZATION_NOT_FINISHED`.

이 중 **`NO_VALID_PLACEMENT`만 이 업무에서 등록한다.** 나머지는 BE-033/BE-035 경로에서 쓰인다. 등록하지 않은 코드를 미리 만들지 않는다 (CLAUDE.md §8).
`NO_VALID_PLACEMENT`·`NO_SEARCHABLE_VARIABLE`은 `common.md` §8.4 공통 표에도 없다 — `NO_VALID_PLACEMENT` 행을 함께 추가한다.

---

## DB 영향

없음. `searchEvidence`·`goalEvaluation`은 기존 JSONB 컬럼 안의 필드다. Migration을 추가하지 않는다.

---

## 프론트 영향 (이 업무에서 구현하지 않음)

BE-034 산출물을 소비할 FE 코드가 **하나도 없다.** 시뮬레이션·배치 화면은 전부 프로토타입 목이며 화면에 "아직 실제 계산에 연결되지 않았어요"를 표시한다. FE-013은 `To Do`다.

따라서 **완료 판정에 "프론트 연동 확인"을 쓸 수 없다.** 후속으로 FE-013에 올릴 항목:

1. 실행 월 모델을 `YYYY-MM` 문자열로 통일 (현재 0–11 정수 인덱스와 혼재, 변환 레이어 없음)
2. `details[].field` → 월 버튼 하이라이트 매핑
3. **422와 "접수 불확실"을 분리** — 현재 `catch`로 전부 삼켜 "접수 다시 확인" 버튼을 띄운다. 결정론적 422에 재시도를 유도하는 구조다
4. `resultState=INFEASIBLE`일 때 재시도 버튼이 아니라 제약 완화 안내 표시 (`card.md`가 명시적으로 요구)

---

## 예외 상황

- **`REVIEW` 계약 위에서 구현한다** — CARD-06/07·OPT-02·SIM-02·JOB-01 모두 `READY`가 아니고, CARD-06 하이브리드는 "팀 확인 대기"다. BE-032 전례를 따라 착수하되, **박상은 협의로 `card.md`가 바뀌면 이 Spec과 구현을 다시 맞춘다.**
- **`conflicts[].constraints`가 비정형 문자열이다** — 계약을 바꾸지 않고 생성 규칙만 고정했다. 프론트가 파싱해야 한다면 구조화 필드 신설을 별도 OQ로 올린다.
- **`minimumReserve`가 0원인 동안 `BR-006`·`FR-SIM-006`은 실효가 없다** — 구현은 하되 실제로 위반이 잡히지 않는다. OQ-040 해소 시 자동으로 동작한다.
- **카드 효과 전개기가 없으면 §3을 검증할 수 없다** — 소속 미확정 상태다. BE-033 완료 시점에 함께 확인한다.

---

## 테스트 기준

### 정상 흐름
- Cash Gap 있는 후보 1개 + 없는 후보 2개 → 유효 2개, `rejectedByConstraint = 1`, `hardConstraintsSatisfied = true`
- 월말 잔액이 정확히 `0원`인 달 → **제거하지 않는다** (FR-SIM-005)
- 월 순현금흐름 음수 + 월말 잔액 양수 → **제거하지 않는다** (FR-SCN-028)
- 희망 잔액 미달 후보 → 제거하지 않고 `status=TARGET_SHORTFALL` + 미달 월·금액

### 접수 차단 (이 업무의 신규 동작)
- 실행 월 미선택 카드 포함 → `422 INCOMPLETE_CARD_EXISTS`, **Job 레코드가 생성되지 않음을 DB로 확인**
- 실행 월 중복 → `422 INVALID_EXECUTION_MONTHS`, `details[].field = "cards[...].executionMonths[1].month"`
- 잠긴 카드 이동 시도 → `422 CARD_LOCKED`
- 미선택 + 중복 동시 발생 → `INCOMPLETE_CARD_EXISTS` 하나만 code에 오고 나머지는 `details[]`

### 불가능 상태
- 모든 후보가 Cash Gap → 동기 경로 `422 NO_VALID_PLACEMENT`
- 같은 조건 비동기 경로 → Job `SUCCEEDED`, `resultState=INFEASIBLE`, `conflicts` 비지 않음, **Job `FAILED` 아님**
- 희망 잔액 미달만 있는 경우 → `NO_VALID_PLACEMENT`를 **반환하지 않는다** (FR-OPT-010 인수 조건)

### 결정론 (NFR-002)
- 같은 입력 20회 반복 → 제거 후보 집합·`rejectedByConstraint`·`conflicts` 순서가 매회 동일
- 카드 입력 순서를 뒤집어도 `conflicts[]` 순서 동일 (정렬 키가 고정이므로)

### 회귀
- `GoalEvaluationTest`의 `null` 단언 교체 후 기존 골든 데이터셋 결과가 바뀌지 않을 것
- Simulation 서비스 전체 테스트 통과
- CARD-07 허용 월 검사 추가로 기존 저장 테스트가 깨지지 않을 것

---

## 완료 판정

- 위 테스트 전부 통과 (실행 결과를 기록한다 — "아마 된다"는 완료가 아니다)
- `hardConstraintsSatisfied`가 `null`이 아닌 실제 값
- 실행 월 미선택 시 Job 미생성이 DB로 확인됨
- 문서·코드·Jira의 오류 코드 표기 일치
- **프론트 연동은 완료 조건이 아니다** (FE-013 `To Do`)
