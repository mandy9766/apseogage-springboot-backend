# 30일 일 단위 현금흐름 계산 엔진

작성일: 2026-09-10

Jira: S15P21A308-268 (Sprint 1) — BE-021

상태: 구현 전. 팀원 확인 대기.

근거 Requirement:
- FR-NORM-003
- FR-TWIN-006
- FR-TWIN-008
- FR-TWIN-020
- FR-SIM-001
- FR-SIM-002
- FR-SIM-004
- FR-SIM-005
- FR-SIM-006
- FR-SIM-007
- FR-SIM-008
- FR-SIM-010
- FR-RES-014
- NFR-001
- NFR-002
- NFR-004
- NFR-006
- NFR-025
- NFR-026
- BR-001
- BR-002
- BR-003
- BR-005
- BR-006
- BR-008
- BR-020

관련 API:
- FIN-I01 (입력 경계)
- SIM-03 (일별 결과 계약. Controller 는 이번 범위가 아니다 — §제외 범위)

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-09-inf-004-simulation-job-worker-execution.md` (Worker 실행 경로. Merge 됨 — 수정하지 않는다)
- `docs/specs/2026-09-10-golden-seed-fixture-implementation.md` (골든 정답. Merge 됨 — 수정하지 않는다)

요구사항과 차이:
- `baseDate` 와 `minimumReserveAmount` 를 접수 Snapshot 에 고정하는 주체가 정해지지 않았다 —
  **신규 OQ** (§미결정 사항). 번호는 `docs/open-questions.md` 의 번호 충돌을 정리한 뒤 부여한다
- 기준월 `asOf` 고정 — OQ「고정 Seed 기준월(`2026-09`)과 실행 시점 `asOf`가 어긋난다」 `OPEN`
- 프로덕션이 30일 뒤에 12개월을 붙여 13개월을 만든다 — OQ「프로덕션이 30일 축 뒤에 12개월을
  붙여 13개월을 만든다」 `RESOLVED`, BE-023 에서 고친다. 이 Spec 은 30일 축만 다룬다

API 변경 여부:
- 없음. `FIN-I01`·`SIM-03` 명세는 S15P21A308-268 문서 MR 에서 이미 확정됐고 이 Spec 은 그 계약을 구현한다

Event Contract 변경 여부:
- 없음

## 목표

30일 일별 원장을 **계약이 정한 그대로** 계산하는 순수 코어를 만든다.

지금 `SimulationEngine` 은 30일 축을 계산할 수는 있지만, 계약이 요구하는 판정을 하지 못한다.
계좌 잔액이 맞아떨어지는 것과 **왜 그 날인지 답할 수 있는 것**은 다르다.

| 계약이 요구하는 것 | 현재 코드 |
| --- | --- |
| 기준일은 접수 Snapshot 의 `baseDate` | `RestTwinSnapshotClient` 가 `asOf` 를 `LocalDate` 로 잘라 기준일로 쓴다 |
| `asOf` 이후 흐름만 원장에 반영 | 첫 구간 시작 이전 항목을 전부 버린다. `asOf < baseDate` 면 그 사이가 사라진다 |
| 대사된 예정 정산(`MATCHED`)은 계산 대상 아님 | `expectedFlows` 를 전부 `EXPECTED` 로 넣는다 |
| 반복 규칙은 `effectiveFrom`~`effectiveTo` 안에서만 | 효력 구간을 읽지 않는다 |
| 같은 날 이벤트는 `effectiveAt`→상태→방향→출처→`eventId` 순 | `date`→`origin`→`amount` 순. `eventId`·`sourceType` 자체가 없다 |
| 동일 `eventId` 중복은 입력 오류 | 검사하지 않는다 |
| 일별 이벤트 목록을 결과에 담는다 | `Point` 에 이벤트가 없다 |
| 신뢰 수준·`limitations` 를 결과로 전달 | 버린다. `minimumReserve` 는 없으면 0원으로 채운다 |

마지막 줄이 특히 문제다. `minimumReserve` 를 0원으로 채우면 **최소 유지 잔액 위반이 영원히
발생하지 않는다.** 화면에는 "위반 없음"이 뜨는데 그건 안전하다는 뜻이 아니라 기준이 없다는
뜻이다. FR-TWIN-008 이 "모르는 값을 0으로 채우지 않는다"고 말하는 대상이 정확히 이것이다.

## 구현 범위

### 1. 엔진 입력 (`engine/domain`)

`CashflowEntry` 를 계약에 맞춰 넓힌다.

| 필드 | 의미 | 근거 |
| --- | --- | --- |
| `eventId` | Twin 버전과 Result 안에서 안정적인 비식별 ID (아래 "eventId 규칙" 참조) | SIM-03 `days[].events[].eventId` |
| `effectiveOn` | 발생일 (기존 `date`) | FR-SIM-004 |
| `status` | `OBSERVED`·`EXPECTED`·`PLANNED`·`SCENARIO` (기존 `origin`) | CLAUDE.md §14 |
| `direction` | `IN`·`OUT`. **금액(`amount`)은 부호를 유지**하고 `direction`은 그 부호에서 파생한다 —
  아래 "금액 부호" 참조 | SIM-03 |
| `sourceType` | 비식별 출처 유형 | SIM-03, FIN-I01 |
| `label` | 화면 표기 명칭 | SIM-03 |

### 금액 부호 — 절댓값이 아니라 파생

초안은 "금액은 절댓값으로 들고 부호는 `direction`이 정한다"였다. 구현은 반대로 했다 —
`amount`가 부호를 유지하고(기존 `run()` 경로와 동일), `direction()`을 `amount.isNegative()`에서
**파생**하는 메서드로 뒀다.

이유는 기존 `run()`(두 축 결합 경로)이 이미 부호 있는 `amount`로 유입·유출을 가르고
(`SimulationEngine.buildTimeline`), `CashflowEntry`를 두 경로가 공유하기 때문이다. 절댓값으로
바꾸면 기존 경로의 모든 호출부·테스트가 함께 깨진다. SIM-03 API 응답에서만 `days[].events[].amount`를
절댓값으로 노출하면 되고, 그 변환은 Controller(BE-023/024)의 몫이지 엔진 내부 표현일 필요는 없다.

### eventId 규칙 — flowId를 그대로 쓰지 못하는 경우

초안은 "`flowId`를 `eventId`로 그대로 옮긴다. 어댑터가 ID를 새로 만들지 않는다"였다. 구현 중
발견: 반복 흐름 하나가 30일 창 안에 **두 번** 나올 수 있다(예: `dayOfMonth=31`이 1월엔
그대로, 2월엔 말일로 clamp되어 서로 다른 날짜에 같은 `flowId`가 두 번 나타나는 경우). `flowId`를
그대로 쓰면 아래 "eventId 중복 거부" 규칙에 스스로 걸려 Job이 거부된다.

그래서 **발생 건마다 유일해야 하는 반복 흐름**(`recurringFlows`)은 `eventId = flowId + ":" + date`로
만든다. `date`는 이미 결정론적으로 계산된 값이라 "어댑터가 지어낸 데이터"가 아니라 "발생 시점을
이름에 반영한 것"이다. 한 번만 나오는 `expectedFlows`는 `flowId`를 그대로 쓴다 — FIN-I01 §2가
그 값을 이미 발생 건 단위로 발급한다고 명시한다.

`label` 에 계좌번호·거래 상대방 실명을 담지 않는다 (NFR-006). FIN-I01 이 애초에 주지 않으므로
어댑터는 `category` 를 옮길 뿐이고 원문 문자열을 새로 만들지 않는다.

새 입력 레코드 `DailyLedgerInput` 을 둔다.

```
storeId, twinVersion,
baseDate            계산 기준일. 접수 Snapshot 이 정한다
balanceAsOf         openingBalance 가 반영된 마지막 데이터 기준 시각 (FIN-I01 asOf)
openingBalance      balanceAsOf 시점 현금 잔액
minimumReserve      접수 시 고정한 최소 유지 잔액. Optional 이 아니라 필수
confidenceLevel     HIGH | MEDIUM | LOW
limitations         구조화된 한계 목록
entries             정규화된 현금흐름
```

`baseDate` 와 `balanceAsOf` 를 **두 개의 필드로 나눈다.** 지금은 하나이고, 그래서 계약이
금지한 "`asOf` 에서 날짜를 파생"이 코드 구조상 강제된다. 나누지 않으면 이 Spec 의 나머지를
지킬 방법이 없다 (FR-TWIN-006).

### 2. 30일 원장 계산

`SimulationEngine.runDaily(DailyLedgerInput)` 를 새로 만든다.

- `PlanningPeriod(baseDate, 30, 0)` — `baseDate` 부터 `baseDate + 29일` 까지 정확히 30칸
- 각 칸: `종료 잔액 = 시작 잔액 + 유입 - 유출`, 다음 칸 시작 잔액 = 전날 종료 잔액 (FR-SIM-004)
- 각 칸에 그날의 이벤트 목록을 정렬된 상태로 보존한다 (SIM-03 `days[].events`)
- 각 칸에 `confidence` 를 싣는다. 입력의 `confidenceLevel` 을 그대로 내린다 (FR-TWIN-008)

### 3. 위험 지표 (`DailyRisk`)

SIM-03 `dailyRisk` 와 1:1 로 대응한다.

| 지표 | 정의 | 근거 |
| --- | --- | --- |
| `firstCashGapAt` | 일 종료 잔액 `< 0` 인 최초일. 없으면 `null` | BR-005, FR-SIM-005 |
| `firstReserveBreachAt` | 일 종료 잔액 `< minimumReserve` 인 최초일. 없으면 `null` | BR-006, FR-SIM-006 |
| `minimumBalance` / `minimumBalanceAt` | 30일 최저 종료 잔액과 **가장 이른** 발생일 | FR-SIM-007 |
| `maximumShortfall` | `max(0, -minimumBalance)` | FR-SIM-008 |
| `minimumReserveMargin` | `minimumBalance - minimumReserve`. 음수 그대로 둔다 | FR-SIM-006, FR-TWIN-020 |
| `cashGapRecoveryAt` | Gap 발생 후 잔액 `>= 0` 인 최초일. 없으면 `null` | FR-SIM-010 |
| `reserveRecoveryAt` | Breach 발생 후 잔액 `>= minimumReserve` 인 최초일. 없으면 `null` | FR-SIM-010 |

**경계 3개를 못 박는다.**

- 잔액 `0원` 은 Cash Gap 이 아니다 (`< 0` 이 아니므로)
- 잔액 `== minimumReserve` 는 위반이 아니다 (`< reserve` 가 아니므로)
- `firstReserveBreachAt` 는 잔액이 음수인 날도 잡는다 — `-100만원 < 300만원` 이 참이기 때문이다.
  Cash Gap 과 Reserve Breach 는 **배타적이지 않다.** 음수인 날은 두 조건을 동시에 만족한다

마지막 항목은 현재 코드와 다르다. `CashflowTimeline.Point.isReserveBreach()` 는
`!closingBalance.isNegative() && ...` 로 음수를 제외한다. FR-SIM-006 인수 조건은
"일 종료 잔액이 `minimumReserveAmount` 미만인 가장 이른 날"이고 음수 제외 단서가 없다.
BR-006 도 "예상 종료 잔액이 고정된 `minimumReserveAmount` 미만인 상태"다.

**두 지표는 겹치되 화면 표기는 겹치지 않는다.** FR-RES-014 가 요구하는 것은 "이 날의 부족이
Gap 인지 위반인지"를 구분해 표시하는 것이고, 그 판정은 `< 0` 이 우선한다 — 음수면 Gap 으로
표시한다. 지표 계산과 화면 표기를 같은 층에서 처리하면 `firstReserveBreachAt` 이 실제보다
늦게 나온다.

### 4. 결정론 (NFR-001, FR-SIM-002)

같은 날 이벤트를 **5단 키**로 정렬한다.

```
effectiveOn → status → direction → sourceType → eventId
```

`eventId` 가 유일하므로 전순서가 완성된다. 지금은 마지막 키가 금액이라 같은 날 같은 금액
두 건의 순서가 입력 순서에 좌우된다. 합계는 같지만 `days[].events` 배열 순서가 실행마다
달라져 "반복 실행 결과가 원 단위까지 같다"를 만족하지 못한다.

`status`·`direction`·`sourceType` 은 열거형이고 `Enum.name()` 사전순으로 비교한다.
`Enum.ordinal()` 을 쓰지 않는다 — 상수를 중간에 추가하면 과거 결과가 재현되지 않는다.

### 5. 거부 규칙

엔진은 입력을 고치지 않고 **거절한다.** 조용히 보정하면 그 결과가 무엇을 뜻하는지 아무도 모른다.

| 조건 | 결과 | 근거 |
| --- | --- | --- |
| `balanceAsOf` 의 날짜가 `baseDate` 이후 | 거부 | FIN-I01 §2 (호출자가 `409 TWIN_NOT_READY` 로 바꾼다) |
| 동일 `eventId` 중복 | 거부 | FIN-I01, SIM-03 §5 |
| 금액 overflow | 거부 | FR-NORM-003 |
| `minimumReserve` 누락 또는 음수 | 거부 | FR-SIM-006, FR-TWIN-008 |
| `invalidDayPolicy` 가 `LAST_CALENDAR_DAY` 가 아님 | 거부 | FIN-I01 (MVP 는 이 값만 정의됐다) |

엔진은 도메인 예외를 던진다. HTTP 상태를 모른다 — `SimulationJobWorker` 가
`INVALID_JOB_INPUT` 또는 `TWIN_NOT_READY` 로 옮긴다.

### 6. FIN-I01 어댑터 정규화

`RestTwinSnapshotClient` 가 응답을 엔진 입력으로 옮길 때 계약을 지킨다.

- `expectedFlows[].reconciliationStatus == MATCHED` 는 **버린다.** 실제 입금과 대사된 건이라
  계좌 거래로 이미 잔액에 들어 있다. 다시 더하면 이중 계산이다 (BR-002, BR-003)
- `recurringFlows` 는 `effectiveFrom` ~ `effectiveTo` 안에서만 펼친다. `effectiveTo` 가
  `null` 이면 상한 없음이다
- `flowId` 를 `eventId` 의 근간으로 쓴다 — `expectedFlows` 는 그대로, `recurringFlows` 는
  발생일을 붙인다. §1 "eventId 규칙" 참조
- `confidenceLevel` 은 `HIGH`\|`MEDIUM`\|`LOW` 중 하나여야 한다. `limitations` 와 함께 없거나
  다른 값이면 `LOW`로 추정하지 않고 **거부**한다
- `invalidDayPolicy` 가 `null` 이거나 `LAST_CALENDAR_DAY` 가 아니면 거부한다
- 펼치는 상한을 `baseDate + 29일` 로 줄인다. 지금은 13개월치를 만들어 엔진이 버린다
- 응답 필드가 없거나(`effectiveFrom` 등) 형식이 틀리면(날짜 파싱 실패 등) 모두 **입력 오류로
  분류**한다. 이 메서드는 이미 응답 본문을 받은 뒤라 재시도로 나아지지 않는다 — 네트워크
  장애(`TwinUnavailableException`)와 계약 위반(형식 오류)을 구분한다

POS 매출은 여기 들어오지 않는다. FIN-I01 이 계좌 흐름만 주고, 매출은 정산을 거쳐 `SETTLEMENT`
로 온다 (BR-001).

### 7. Worker 연결 (최소)

`SimulationJobWorker` 는 30일 축을 `runDaily` 로 부른다. 12개월 축 호출은 **그대로 둔다** —
BE-023 이 두 축을 나눌 때 함께 정리한다.

`baseDate` 는 여전히 `Fetched` 에서 온다. 접수 Snapshot 에 굳히는 것은 이 Spec 의 범위가
아니다 (§미결정 사항). 다만 `TwinSnapshotPort.Fetched` 의 `baseDate` 를 `balanceAsOf` 로
**이름을 바꿔** 그 값이 `asOf` 라는 사실을 코드에 드러낸다. 이름이 `baseDate` 인 한
다음 사람이 같은 실수를 반복한다.

## 제외 범위

- **기준월 포함 12개월 월별 계산** — `monthlyRisk`, `minimumGoalMargin` (BR-007, FR-SIM-009).
  BE-023·BE-024 소유다. 13개월 결합 문제도 거기서 고친다
- **`SimulationEngine.run()` 의 기존 두 축 결합 경로** — 손대지 않는다. `runDaily` 는 추가
  진입점이고, 두 경로의 통합은 BE-023 이 한다
- **카드·계획 비교와 기여도** — FR-SIM-011, FR-SIM-012. BE-025
- **`PREVIEW`** — FR-SIM-016·017. BE-027
- **입력 Snapshot·Result 영속 저장** — `simulation_result` 스키마 변경과 `dailyRisk` 저장 구조.
  BE-023 이 소유한다. 이 Spec 은 Migration 을 추가하지 않는다
- **Job 접수·재시도·취소** — 이미 INF-004 Spec 으로 구현돼 있다. 다시 만들지 않는다
- **SIM-02·SIM-03 Controller 와 공개 조회 API** — BE-023·BE-024
- **`baseDate`·`minimumReserveAmount` 를 접수 Snapshot 에 고정하는 경로** — §미결정 사항
- **`ENGINE_VERSION` 인상** — 계산 규칙이 바뀌므로 올려야 하지만, 저장된 과거 Result 가
  아직 없고 BE-023 이 Result 구조를 확정하기 전에 올리면 두 번 올리게 된다. BE-023 에서 판단한다

## 핵심 설계

### `balanceAsOf` 와 `baseDate` 사이의 흐름

`openingBalance` 는 `balanceAsOf` 시점 잔액이다. 그 이후 흐름은 잔액에 없다.
`balanceAsOf < baseDate` 면 그 사이 흐름이 **어느 칸에도 속하지 않는다.**

버리면 `시작 잔액 + 유입 - 유출 = 종료 잔액` 은 각 칸 안에서 성립하지만 첫 칸의 시작 잔액이
실제와 다르다. 30일 원장 전체가 그만큼 어긋난 채 계산된다.

**첫 칸(`baseDate`)에 접는다.** 그 흐름들은 `baseDate` 이벤트 목록에 실제 `effectiveOn` 과
함께 실려 화면에서 확인할 수 있다. 날짜를 바꾸지 않고 집계 위치만 첫 칸으로 옮긴다.

대안은 `balanceAsOf == baseDate` 를 강제하는 것인데, 그러면 접수 시각과 Twin 갱신 시각이
조금이라도 다르면 Job 이 실패한다. 실패시킬 만한 상황이 아니다.

### 왜 `runDaily` 를 따로 만드나

기존 `run()` 은 `SimulationOutcome` 하나에 두 축을 담고 `lowestPoint()` 로 전체 최저를 찾는다.
30일 지표를 여기서 뽑으면 월별 구간 값이 섞인다. `dailyRisk.minimumBalance` 가 2027-03 의
월말 잔액이 되는 식이다.

축을 나누는 것이 정답이지만 그건 BE-023 이 `SimulationResult` 저장 구조와 함께 해야 한다.
지금 `run()` 을 바꾸면 저장 구조 없이 시그니처만 흔들려 BE-023 이 두 번 고친다.

그래서 30일 전용 진입점을 **추가**하고, 두 경로가 같은 타임라인 구성 코드를 공유해 계산이
갈라지지 않게 한다.

### 순수성 (NFR-001)

`engine/domain` 은 Spring·JPA·시계에 의존하지 않는다. `ArchitectureRulesTest` 가 이미
막고 있고 새로 추가하는 타입도 같은 패키지에 둔다.

`DailyLedgerInput` 이 `Clock` 이나 `Instant.now()` 를 받지 않는다는 점이 핵심이다.
백테스트(FR-BT-003)는 `baseDate` 만 과거로 바꿔 같은 코드를 돌린다.

## API 영향

없음. `FIN-I01`·`SIM-03` 명세는 이미 확정됐다. 이 Spec 은 명세를 바꾸지 않고 구현한다.
Controller 가 없으므로 실제 HTTP 응답은 BE-023·BE-024 에서 나온다.

## DB 영향

없음. Migration 을 추가하지 않는다. `dailyRisk` 를 `simulation_result` 에 저장하는 것은
BE-023 이 한다.

## Event 영향

없음.

## 예외 상황

| 상황 | 처리 |
| --- | --- |
| `balanceAsOf` 가 `baseDate` 이후 | 도메인 예외 → Worker 가 `TWIN_NOT_READY` 로 실패 처리. 0원 보정하지 않는다 |
| 동일 `eventId` 두 건 | 도메인 예외 → `INVALID_JOB_INPUT`. 하나를 골라 쓰지 않는다 |
| `minimumReserve` 없음 | 도메인 예외. **0원으로 채우지 않는다** — 위반이 영원히 안 나온다 |
| 금액 overflow | `ArithmeticException` 을 도메인 예외로 감싸 입력 오류로 분류 |
| `confidenceLevel` 누락 | 도메인 예외. `LOW` 로 추정하지 않는다 (FR-TWIN-008) |
| `invalidDayPolicy` 미지원 값 | 도메인 예외. `LAST_CALENDAR_DAY` 로 간주하지 않는다 |
| 30일 안에 Gap 도 Breach 도 없음 | 정상. 두 `firstXxxAt` 과 두 `recoveryAt` 이 모두 `null` |
| Gap 발생 후 30일 안에 미회복 | 정상. `cashGapRecoveryAt` 만 `null` |
| 흐름이 하나도 없음 | 정상. 30칸 전부 유입·유출 0원, 잔액이 `openingBalance` 로 평평하다 |

## 테스트 기준

### 골든 대조 (INF-003 Fixture)

- `GoldenBaselineTest` 의 일단위 축 30칸이 `golden/baseline-result.json` 과 원 단위로 일치
- 손검산 앵커를 **리터럴로** 단언: 일단위 최저 잔액 `17,628,700원`(2026-09-10),
  안전마진 `12,628,700원`, Cash Gap·위반 모두 없음 (`infra/seed/hand-check/1.0.0.md` §6)
- `CASE-09` — 일단위 Cash Gap `2026-09-12 → 2026-09-16`, 최저 `-1,371,300원`
- `CASE-10` — 일단위 위반 `2026-09-04 → 2026-09-09`, **Cash Gap 없음**, 최저 `128,700원`

### 경계 (계약이 새로 못 박은 것)

- 종료 잔액이 정확히 `0원` 인 날 → `firstCashGapAt` 에 잡히지 않는다
- 종료 잔액이 정확히 `minimumReserve` 인 날 → `firstReserveBreachAt` 에 잡히지 않는다
- 종료 잔액이 `minimumReserve - 1원` → 위반이다
- 종료 잔액이 음수인 날 → Gap 이면서 **동시에** 위반이다
- 회복일 잔액이 정확히 `0원` → `cashGapRecoveryAt` 이다
- 회복일 잔액이 정확히 `minimumReserve` → `reserveRecoveryAt` 이다
- 최저 잔액이 여러 날 동률 → `minimumBalanceAt` 이 **가장 이른** 날
- 최저 잔액이 양수 → `maximumShortfall` 이 `0`
- 30일 안에 미회복 → 해당 `recoveryAt` 만 `null`, 다른 지표는 값이 있다

### 원장 항등식

- 30칸 전부 `startingBalance + cashIn - cashOut = endingBalance`
- 날짜 `n` 의 `endingBalance` 가 날짜 `n+1` 의 `startingBalance`
- 첫 칸 `startingBalance` 가 `openingBalance` (그 사이 흐름이 없을 때)
- 정확히 30칸이고 `baseDate` ~ `baseDate + 29일`, 빠진 날짜가 없다
- 윤년 2월과 연말 경계를 지나도 30칸

### 결정론

- 같은 입력 2회 실행 → 지표·30칸·**이벤트 배열 순서**까지 동일
- 입력 `entries` 순서를 뒤집어 넣어도 결과 동일
- 같은 날·같은 금액·다른 `eventId` 두 건의 순서가 `eventId` 사전순으로 고정
- `Instant.now()`·`LocalDate.now()` 미사용 — `ArchitectureRulesTest` 가 검증

### 거부 경로

- `balanceAsOf` 날짜가 `baseDate` 이후 → 거부
- 동일 `eventId` 중복 → 거부
- `minimumReserve` 음수 → 거부
- `Long.MAX_VALUE` 근처 합산 → overflow 거부
- `invalidDayPolicy` 가 미지원 값 → 거부
- 거부 시 **부분 결과를 만들지 않는다** (예외 후 타임라인이 남지 않는다)

### FIN-I01 입력 경계

- `reconciliationStatus` 가 `MATCHED` 인 `expectedFlow` 가 원장에 없다
- 같은 정산이 `EXPECTED` 와 `OBSERVED` 로 두 번 세어지지 않는다
- `effectiveTo` 가 지난 `recurringFlow` 가 그 이후 날짜에 찍히지 않는다
- `effectiveFrom` 이전 날짜에 찍히지 않는다
- `dayOfMonth` 가 31 인 반복 흐름이 30일 달에서 말일로 간다
- `flowId` 가 `eventId` 로 그대로 넘어온다
- `confidenceLevel`·`limitations` 가 결과에 전달된다
- 펼침 상한이 `baseDate + 29일` 이다 (13개월치를 만들지 않는다)

### SIM-03 계약

- `dailyRisk` 필드 8개가 계약 이름·타입과 일치
- `days[].events` 가 그날 흐름 전부를 담고 `eventId`·`label`·`direction`·`amount`·`status`·
  `sourceType` 을 갖는다
- `days[].events[].amount` 가 절댓값이고 부호는 `direction` 이 나타낸다
- 이벤트 금액 합이 그날 `cashIn`·`cashOut` 과 일치
- 계좌번호·거래 상대방 실명이 `label` 을 포함해 어디에도 없다 (NFR-006)

### 회귀

- `financial-service`·`simulation-service` 전체 테스트 통과
- `python infra/seed/tools/generate_seed.py --verify` 가 `exit 0` — 골든을 고치지 않았음을 확인

## 미결정 사항

### `baseDate` 와 `minimumReserveAmount` 를 누가 접수 Snapshot 에 고정하는가

**신규 OQ 로 올린다.** 번호는 `docs/open-questions.md` 의 `OQ-021`·`OQ-022` 중복을 정리한 뒤 부여한다.

FR-TWIN-006 은 "`baseDate` 부터 30일이며 조회 시각이나 시스템 현재 날짜로 기준을 바꾸지
않는다", FR-SIM-006 은 "접수 시 고정한 `minimumReserveAmount`" 를 요구한다.
`docs/요구사항 정의서.md` 의 BE-021 은 "**서버가 확인한** `minimumReserveAmount`" 라고 쓴다.

그런데 `SIM-01` Body 에 두 값이 **모두 없다.** 현재 구현은

- `baseDate` ← `FIN-I01` 의 `asOf` (계약이 명시적으로 금지한 경로)
- `minimumReserve` ← 클라이언트 `input.minimumReserve`, 없으면 `0원`

선택지:

1. **접수 시 서버가 정해 `input` 에 굳힌다.** `baseDate` 는 접수 시각의 KST 날짜,
   `minimumReserveAmount` 는 Store 설정에서 읽는다. 재시도·재실행에도 같은 값이라 결정론이
   지켜진다. Store 설정 도메인이 아직 없어 그것부터 필요하다
2. **`SIM-01` Body 에 두 필드를 추가한다.** 즉시 가능하지만 `minimumReserveAmount` 가
   클라이언트 값이 되어 "서버가 확인한" 을 만족하지 못한다. `baseDate` 도 클라이언트가
   과거·미래를 임의로 보낼 수 있다
3. **`FIN-I01` 이 `minimumReserveAmount` 를 함께 준다.** Twin 이 Store 설정을 이미 읽으므로
   자연스럽다. `FIN-I01` 계약 변경이 필요하고 Financial(김민서) 합의가 있어야 한다

**추천: 1번 + 3번.** `baseDate` 는 접수가 굳히고(1), `minimumReserveAmount` 는 Twin 이
내려준다(3). 둘 다 서버가 정한 값이고 Twin 버전에 묶여 재현 가능하다.

**결정 전 구현 방침**: BE-021 은 두 값을 **필수 입력으로 요구**만 하고 출처를 정하지 않는다.
`minimumReserve` 가 없으면 0원으로 채우지 않고 거부한다. 현재 Worker 는 있는 값을 그대로
넘기며 출처 확정은 결정 후 별도 작업으로 붙인다.

### 문서 정합성

`docs/open-questions.md` 에 `OQ-021` 과 `OQ-022` 가 각각 **두 번** 나타난다. INF-003 계열과
AI 계열이 같은 번호를 붙인 채 각각 Develop 에 병합됐다. 이 Spec 이 OQ 를 번호로 인용하지
못하는 이유이며, 정리 전에는 어떤 Spec 도 이 번호를 안전하게 인용할 수 없다.
