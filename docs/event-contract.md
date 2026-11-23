> 2026-09-19 S15P21A308-300 / FE-010: Optimization Job의 기존 input_snapshot에 요청 operatingPolicy와 placementScheduleVersion=1을 보존한다. Kafka topic/envelope/payload/schemaVersion은 변경하지 않는다. Worker는 요청한 고정 정책과 전체 반복 회차로 평가하고 결과의 승인 자료도 같은 입력에서 읽는다. 반복 회차 누락 보정으로 ENGINE_VERSION은 1.1.1이며 과거 결과는 재작성하지 않는다.

# Event Contract

2026-09-23 자동 기본 예상 후속: 기존 Twin 갱신 이벤트·Outbox·계산 접수 경로를 재사용한다.
소비자는 해당 버전 FIN-I01의 schema3 자동 입력을 검증하며 사용자 승인 이벤트나 승인자를
합성하지 않는다. Topic/Envelope schemaVersion은 변경하지 않는다. 자동 추정 생성과 ACTIVE
자동 재평가 활성화는 별개이며 기존 활성화 정책을 유지한다.

> Kafka 를 통한 서비스 간 통신 규약. 아키텍처 v53 · NFR-017 · NFR-018 · NFR-020 · 기획서 §49.

---

## 1. Envelope

기본 예상·공헌이익·나비효과 정책 보완은 [계산 정책](FINANCIAL_SIMULATION_POLICY.md) 및 [API 보완안](api-spec/financial-calculation.md)을 참조한다. Topic·Envelope와 기존 버전 참조를 유지하며, 2026-09-17 승인 입력 후속의 선택 계산 문맥은 아래 BE-019/020 절을 따른다. 예측·원가·효과의 세부 정보는 해당 버전 Snapshot에서 조회한다. 서비스 간 Snapshot 전달 Schema 변경은 별도 계약 검토·버전 이행을 거치며 모델 버전 변경만으로 Envelope schemaVersion을 바꾸지 않는다.

모든 토픽이 같은 봉투를 쓴다. Consumer 가 토픽마다 다른 파싱을 하지 않아도 되고,
멱등성·Replay·추적을 한 곳에서 처리할 수 있다.

```json
{
  "eventId":       "9f1c...-uuid",
  "eventType":     "FINANCIAL_TWIN_UPDATED",
  "schemaVersion": 1,
  "occurredAt":    "2026-03-02T00:00:00Z",
  "businessId":    77,
  "payload":       { "storeId": 42, "twinVersion": 7, "changeReason": "SETTLEMENT_MATCHED" }
}
```

| 필드 | 의미 | 주의 |
|---|---|---|
| `eventId` | 이벤트 고유 ID | Consumer 멱등성 키의 일부 |
| `eventType` | 토픽명과 같다 | |
| `schemaVersion` | **봉투 구조의 버전** | 도메인 버전이 아니다 — 아래 참조 |
| `occurredAt` | **도메인 사건 시각** | 발행 시각이 아니다. Outbox 에 쌓였다 늦게 나가도 변하지 않는다 |
| `businessId` | 권한 경계 | **Kafka Key 와 같은 값** |
| `payload` | 이벤트별 본문 | `storeId` · `twinVersion` 등 도메인 정보가 여기 |

### Kafka Key = `businessId`

파티션 배정이 이 값으로 결정된다. 같은 사업자의 이벤트는 항상 같은 파티션으로 가므로
파티션이 3개여도 순서가 보장된다. **Key 를 바꾸면 그 보장이 깨진다.**

> 검증: `KafkaRoundTripTest.sameBusinessGoesToSamePartition` — 같은 Key 로 5건을 보내면
> 파티션 1개에 보낸 순서대로 들어온다.

### `schemaVersion` 과 도메인 버전을 합치지 않는다

`schemaVersion` 은 "이 봉투에 어떤 필드가 있는가" 이고, `twinVersion` 은 "Twin 이 몇 번째 버전인가" 다.

하나의 `version` 필드로 합치면 Twin 이 갱신될 때마다 Consumer 가
"구조가 바뀐 줄" 알고 거부하게 된다. 그래서 도메인 버전은 **`payload` 안**에 둔다.

### Version Guard

Consumer 는 자기가 아는 최대 `schemaVersion` 을 넘는 이벤트를 **처리하지 않는다.**
모르는 채로 처리하면 필드가 빠진 줄 모르고 잘못된 값을 쓴다.

재시도해도 결과가 같으므로 **바로 DLT** 로 보낸다.

---

## 2. Topic

### 2026-09-19 BE-041 자동 재평가 접수 복구

S15P21A308-289: `FINANCIAL_TWIN_UPDATED`의 봉투·payload는 그대로 유지한다.
Simulation은 사업장 단위 접수를 직렬화하고 멱등 기록, 같은 매장의 구 QUEUED 자동 Job 취소,
새 Job/Outbox 접수를 하나의 트랜잭션으로 커밋한다. 실패하면 멱등 기록도 롤백하여 재전달을 허용한다.
이미 더 새 버전이 접수된 매장에는 ACTIVE 계획을 바꾸어도 늦은 과거 버전으로 새 Job을 만들지 않는다.
RUNNING과 사용자 실행은 보존한다. 접수 실패를 정상 처리로 삼키지 않고 기존 Retry/DLT로 보낸다.
`requestId`는 이벤트 UUID 문자열을 사용한다. 내부 시스템 Snapshot 조회 계약은
[FIN-I01 시스템 읽기](api-spec/internal/financial.md)를 따른다. 자동 활성화 기본값은 false다.

테스트 사업장 한정 활성화 후속은 명시적 내부 사업장 ID 허용 목록과 별도
`simulation-twin-canary-*` consumer group을 요구한다. 목록 밖 이벤트는 도메인 멱등 claim 전에
제외하여 기존 운영 그룹의 처리 가능성을 보존한다. 목록 변경 시 새 시험 그룹을 사용하며 Kafka
보관 기간 밖 이벤트의 복구를 보장하지 않는다. 일반 Job·기본 예상 그룹은 그대로다.
[설정·운영 인수·중단 절차](verification/2026-09-19-be041-canary.md)를 따른다.

아키텍처 v53 기준 **6개**다. 작업 큐와 도메인 이벤트를 구분한다 — 이 구분이
`TRANSACTION_CLASSIFICATION_CORRECTED` 를 거부한 논거와 토픽 2개를 추가한 논거를 함께 설명한다.

**작업 큐** — 오래 걸리는 작업을 API 요청과 분리한다. 서로 순서 관계가 없다.

| Topic | Producer | Consumer | 계기 |
|---|---|---|---|
| `SIMULATION_JOB_REQUESTED` | **Simulation** (Outbox) | Simulation A·B | 사용자 Simulation·Optimization·Backtest 또는 SAVED 재평가 요청 (FR-JOB-003, FR-RES-021, FR-BT-004). Gateway 는 접수를 중계하고 `202`+`jobId` 를 반환한다 — §5 |
| `FINANCIAL_SYNC_REQUESTED` | **Financial `api`** | Financial `batch` | 정기·수동 동기화 요청 (FR-JOB-001); BE-009 명세 Import는 아래 사용자 승인 구현 범위 |
| `AI_EXPLANATION_REQUESTED` | (미구현) | (미구현) | 긴 설명·리포트 비동기 생성 |

**도메인 이벤트** — 현실 상태 변경을 전파한다. `businessId` 기준 순서가 보장돼야 한다.

| Topic | Producer | Consumer | 계기 |
|---|---|---|---|
| `FINANCIAL_TWIN_UPDATED` | **Financial `batch`** | Simulation A·B | Twin 갱신 → ACTIVE만 자동 재평가 (FR-ALERT-001, BR-048) |
| `ANOMALY_DETECTED` | **Financial `batch`** | Notification | 이상 탐지 (FR-ALERT-003) |
| [`SCENARIO_RISK_CHANGED`](#scenario_risk_changed-payload) | **Simulation A** | Notification | 위험도 변화 (FR-ALERT-002) |

> ### `SCENARIO_RISK_CHANGED` payload
>
> **2026-09-14 신설 (OQ-048).** 토픽·Producer·Consumer만 정해져 있고 payload 필드가 없어 Notification이 알림을 만들 수 없었다. **생산자는 BE-041**(ACTIVE 자동 재평가)이다.
>
> ```json
> {
>   "eventId": "d1c81bb7-2eb6-4f02-bf6f-904313ab7d7f",
>   "eventType": "SCENARIO_RISK_CHANGED",
>   "schemaVersion": 1,
>   "occurredAt": "2026-09-14T04:12:00+09:00",
>   "businessId": 12,
>   "payload": {
>     "storeId": 42,
>     "scenarioId": "scn_01",
>     "scenarioVersion": 5,
>     "twinVersion": 19,
>     "previousResultId": "res_old",
>     "currentResultId": "res_new",
>     "verdict":                 { "before": "SAFE",    "after": "CASH_GAP" },
>     "minimumMonthEndBalance":  { "before": 3200000,   "after": 900000, "delta": -2300000 },
>     "cashGap":                 { "before": null,      "after": "2027-01", "change": "APPEARED" },
>     "changeReason": "SETTLEMENT_MATCHED",
>     "dedupKey": "SCENARIO_RISK:scn_01:twin19"
>   }
> }
> ```
>
> | 필드 | 설명 | 필수 |
> |---|---|---|
> | `storeId` | 매장 ID | O |
> | `scenarioId`·`scenarioVersion` | 재평가한 ACTIVE 계획 | O |
> | `twinVersion` | 재평가 기준 Twin 버전 | O |
> | `previousResultId` | 직전 결과 ID | O |
> | `currentResultId` | 재평가 결과 ID. Notification이 `relatedRef{type:"SIMULATION_RESULT", id}`로 쓴다 | O |
> | `verdict.before`·`.after` | 판정. `SAFE` \| `RESERVE_BREACH` \| `CASH_GAP` (`simulation_result.risk_verdict`). OQ-050 (가), 2026-09-15 사용자 승인. 잔액 목표 위반과 Cash Gap을 구분한다 | O |
> | `minimumMonthEndBalance.before`·`.after`·`.delta` | 12개월 중 가장 적은 월말 잔액(원)과 차이. **`SIM-02 monthlyRisk.minimumMonthEndBalance`와 같은 값·같은 해상도**이며 `SCN-01 latestReevaluation`(OQ-047)과 같은 어휘다 | O |
> | `cashGap.before`·`.after` | 돈이 처음 마르는 달(`YYYY-MM`). 없으면 `null` | O |
> | `cashGap.change` | `NONE` \| `APPEARED` \| `RESOLVED` \| `MOVED`. OQ-047이 정의한 값 그대로 | O |
> | `changeReason` | **`FINANCIAL_TWIN_UPDATED`에서 받은 값을 그대로 전달한다.** Simulation이 만들지 않는다 — 왜 Twin이 바뀌었는지는 Financial이 안다. 값 목록은 아직 미정(예시 `SETTLEMENT_MATCHED` 하나뿐) | X |
> | `dedupKey` | 중복 알림 억제 키. 형식 `SCENARIO_RISK:{scenarioId}:twin{twinVersion}`. **"같은 계획 + 같은 Twin 버전이면 같은 알림"이라는 판단은 생산자가 가장 잘 안다** | O |
>
> 2026-09-15 S15P21A308-290 / BE-045: 기존 생산자의 NON_NULL 직렬화는 nullable 잔액·Cash Gap의 before/after 항목을 생략할 수 있다. Notification은 이 두 지표의 생략을 null로 해석하고 0·가짜 날짜로 채우지 않는다. 판정 enum과 원천 식별자 등 필수 항목의 검증은 유지한다.
>
> **`severity`를 싣지 않는다.** 심각도(`INFO`/`WARNING`/`CRITICAL`) 판정에 쓰는 임계값은 `FR-ALERT-010`으로 **Notification 소유**이고 사용자가 바꿀 수도 있다(`FR-ALERT-008`). Simulation이 미리 박아 보내면 임계값 변경이 반영되지 않는다. **원본 전후 값만 보내고 심각도는 소비자가 판정한다.**
>
> **변화가 없으면 발행하지 않는다.** 세 지표(`verdict`·`minimumMonthEndBalance`·`cashGap`) 중 하나라도 바뀐 경우에만 발행한다.
>
> 발행은 반드시 **Outbox**를 거친다(아래 §Outbox). 도메인 코드가 `KafkaTemplate`을 직접 부르지 않는다.

> ### `AI_EXPLANATION_REQUESTED` — 토픽만 존재한다
>
> Producer·Consumer 가 **없다.** 두 가지가 미정이기 때문이다.
> - AI Service 에 Kafka 라이브러리가 없다 (`ai/ai-service/pyproject.toml`)
> - **완성된 설명을 저장할 경로가 정해지지 않았다.** AI 는 스키마가 없으므로
>   `simulation` 에 직접 쓰면 CLAUDE.md §6 위반이다 → Simulation Internal REST 콜백이
>   필요하고, 그 지점에서 금액·날짜를 Engine 결과와 교차검증해야 한다 (NFR-005, FR-AI-010)
>
> 화면에서 사용자가 기다리는 설명은 **이 토픽이 아니라 동기 REST** 로 처리한다.
> 이 토픽은 긴 리포트 같은 사용자 화면과 무관한 트리거에만 쓴다.
> 상위 요구사항 근거가 없는 항목이라(FR-JOB-001 의 비동기 Job 열거에 AI 설명은 없다)
> 실제 필요가 생길 때 계약을 확정한다.

> ### Financial 도메인 이벤트는 `batch` 프로파일만 발행한다
>
> `api` 프로파일이 `FINANCIAL_TWIN_UPDATED` 를 발행하면 같은 현실 변화가 두 경로로
> 전파되어 **BR-019**(같은 원본 이벤트·데이터 버전은 한 번만 계산·알림 처리)가 깨진다.
> Outbox 스케줄러도 `batch` 에서만 켠다 — 양쪽에서 돌면 같은 행을 이중 발행한다.

- 파티션 **3** / 복제계수 **1** (단일 브로커. 운영 확장 시 3으로)
- `auto.create.topics.enable=false` — 오타 토픽이 조용히 생기면 Producer 는 성공하고 Consumer 는 영원히 기다린다
- 생성: `infra/kafka/create-topics.sh` (멱등)
- DLT: `{topic}.DLT`, 보관 30일 (원본 7일보다 길다 — 사후 분석이 목적)

`FINANCIAL_TWIN_UPDATED` Consumer는 해당 매장의 ACTIVE 시나리오 최대 1개만 조회한다. SAVED 전체를 순회하지 않는다. SAVED는 RES-04 요청이 Gateway에서 검증된 뒤 `SIMULATION_JOB_REQUESTED`의 `jobType=REEVALUATION`, `triggerType=USER_OPENED|USER_REQUESTED`로 전달한다.

### BE-019 Twin 버전 이벤트와 자동 실행 제한

2026-09-16 S15P21A308-267 / BE-019 구현: 새 **매장 Twin** 버전과 기존 payload
`{storeId, twinVersion, changeReason}`의 Outbox를 같은 트랜잭션에 저장한다.
`changeReason`은 기존 Financial `generation_reason`을 사용한다. 자동 변경 감지는 최초/구버전
갱신 `INITIAL_SYNC`, 확정 반복비·사용자 분류 변경 `USER_CORRECTION`, 정산 상태 변경
`RECONCILIATION`, 그 외 실제 입력 변경 `INCREMENTAL_SYNC`다. 같은 입력 재검사나 같은
생성 키 재처리는 중복 버전·이벤트를 만들지 않는다. Outbox Kafka 발행은 기존 batch 경로만 사용한다.

BE-020 통합에서는 기본 예상 생성·저장도 같은 버전 생성 트랜잭션에 포함한다. 예측에 사용한
POS·승인 가정·정산 조건·모델 입력 변경을 기존 변경 감지에 포함하며, 승인 가정/정산 조건의
변경 사유는 기존 허용값 `ASSUMPTION_CHANGE`로 기록한다. 최초 통합은 Payload와 Topic을 추가하지 않았다.
기본 예상 저장 실패 시 버전·멱등 요청 기록·Outbox 모두 롤백하며 자동 갱신 기본 비활성은 유지한다.

2026-09-17 사용자 승인 후속: Envelope schemaVersion=1, Topic, 기존 payload 세 필드는 유지한다.
명시적 승인 저장 또는 승인 세트를 승계한 사용자 TWIN_BUILD가 같은 트랜잭션에서 schema2 입력과
신뢰 requester/reserve를 고정하고 monthly readiness=true인 경우만 선택
`baselineCalculation={userId,requestId,inputVersion:2}`를 붙인다. 부분 저장의 정상 Twin 이벤트에는 이 필드가 없다.
자동 refresh·기존 문맥 없는 Job·승계 기간 만료에는 계산 문맥을 꾸며 넣지 않는다.
계산은 별도 기본 예상 consumer group에서 처리하며 ACTIVE 자동 재평가 플래그를 켜지 않는다.
2026-09-23 사용자 승인 schema 3 후속: 실제 사용자 분석 문맥과 자동 추정 envelope를 동결했고
monthly readiness=true인 경우 동일 선택 문맥에 inputVersion=3을 사용한다. 추정에도 실제
requester userId/requestId가 필요하며 승인자나 확인 시각을 생성하지 않는다. schema 1/2와
기존 이벤트 봉투는 그대로 읽고, 자동 추정 생성 전 legacy 입력에는 새 계산 문맥을 만들지 않는다.
이벤트는 입력 버전 참조이며 reserve/model/assumption의 권위 있는 값은 FIN-I01 불변 버전에서 다시 읽는다.
기본 예상 worker는 이벤트 userId/requestId와 해당 버전의 동결 계산 문맥을 대조한다.
일반 카드/Optimization Job은 기존 접수 Job의 권한·예약금 문맥을 유지하면서 같은 잔여 현금 입력을 사용한다.

Simulation 구현은 `BaselineTwinUpdatedListener`의 별도 group `simulation-baseline-live`, processor
`baseline-calculation`/`1.0.0`을 사용한다. 기존 Kafka consumer gate를 따르며 ACTIVE 자동 재평가
flag와 독립이다. 기존 자동 refresh/ACTIVE 기본 비활성 설정은 바꾸지 않는다. 알 수 없는 schemaVersion,
깨진 봉투·scope·계산 문맥은 기존 에러 핸들러의 즉시 DLT 분류를 따른다. 문맥 없는 과거 이벤트는 정상 종료한다.
기본 예상 수신은 동일 트랜잭션에 processed_event와 `(business_id,store_id,twin_version)` UNIQUE의
`simulation.baseline_calculation` PENDING 행을 저장하고 반환한다. Kafka poll thread에서 HTTP/Engine을 실행하지 않는다.
같은 버전의 중복 이벤트는 성공 결과를 덮어쓰지 않고, 다른 계산 문맥의 재결합은 트랜잭션 전체를 거절한다.

독립 scheduled worker는 PENDING 또는 lease 만료 RUNNING을 DB 조건부 선점한다. owner UUID·attempt·
30초 lease로 입력 동결/결과/실패 쓰기를 fence하며, 1초 간격 polling은
`apseogage.baseline.worker.poll-delay-ms`로 설정한다. `apseogage.baseline.worker.enabled=false`는
worker 실행만 끄며 Kafka 접수와 영속 대기는 유지한다. Kafka consumer disabled이면 worker도 등록하지 않는다.
Financial HTTP와 기존 Engine 실행 동안 DB 트랜잭션을 유지하지 않는다. 확보한 원본 입력 JSON·SHA256은
같은 행에 고정하고 재시작·명시 재시도에 재사용한다. 실패는 FAILED와 정제된 코드/retryable을 저장한다.
실패한 행은 중복 Kafka로 다시 실행하지 않으며 SIM-I07의 명시적 재시도만 허용한다. 만료된 이전 owner는
새 실행 결과를 덮어쓸 수 없다. 새 Kafka Topic·가짜 scenario/Simulation Job·자동 계획 활성화는 만들지 않는다.

사용자 승인 범위: storeId 없는 **공용 Twin은 이력만 보존**하고 가짜 매장 이벤트를 내지 않는다.
공용 입력을 사용하는 기존 매장 Twin도 각각 변경을 감지한다. 버전 번호는 Twin마다 독립이므로
Simulation은 ACTIVE 계획의 storeId와 이벤트 storeId가 같은 경우만 재평가한다.
Envelope/schemaVersion/Topic은 그대로다. 자동 Job의 시스템 FIN-I01 인증 계약은 여전히 미결로,
사용자 ID를 임의 주입하지 않으며 이벤트/접수 검증을 실제 계산 성공으로 보고하지 않는다.

같은 날 사용자 승인: 자동 Job이 실제 FIN-I01 호출에서 거절되는 동안 **배치 자동 Twin 갱신은
기본 비활성**이다. 시스템 실행 인증 계약과 실제 통합 검증 후
`APSEOGAGE_TWIN_REFRESH_ENABLED=true`로 활성화한다. 명시적 내부 생성은 별도 요청이며
새 매장 버전의 Outbox 저장과 기존 batch 발행 경로를 사용한다.

BE-020 통합 시 Simulation의 자동 재평가 수신도 별도로 기본 차단한다.
`apseogage.reevaluation.automatic.enabled`가 명시적 true이고 공용 Kafka consumer가
활성인 경우에만 `FinancialTwinUpdatedListener`를 등록한다. 애플리케이션 기본값과
`AUTOMATIC_REEVALUATION_ENABLED` 예시는 false다. 자동 Twin 갱신을 끄는 것만으로는
수동 생성의 Outbox 이벤트까지 막을 수 없으므로 두 설정을 구분한다.
일반 `SIMULATION_JOB_REQUESTED` 수신·수동 실행·Outbox 저장/발행 및 기존 Job은 변경하지 않는다.
시스템 실행 인증과 실제 통합 검증 전에는 활성화하지 않으며, 환경 예시 수정은 컨테이너에 값을
주입하거나 배포했다는 뜻이 아니다. Event payload/schemaVersion/토픽 변경은 없다.

### `TRANSACTION_CLASSIFICATION_CORRECTED` 는 만들지 않는다

분류 정정도 결국 Twin 을 바꾸므로 `FINANCIAL_TWIN_UPDATED` 의 `changeReason` 으로 표현한다.
토픽을 늘리면 Consumer 가 두 토픽 사이의 순서를 맞춰야 하는데, 그건 보장할 수 없다.

**이 논거는 도메인 이벤트에만 적용된다.** v53 이 추가한 `FINANCIAL_SYNC_REQUESTED` ·
`AI_EXPLANATION_REQUESTED` 는 작업 큐라서 서로 순서 관계가 없고, 같은 현실 변화를
두 경로로 전파하지도 않는다. 그래서 이 판단은 v53 에서도 그대로 유효하다.

---

### BE-009 명세 Import의 Financial 작업 큐 — 사용자 승인 구현, 2026-09-14

2026-09-15 추가 · S15P21A308-241 / BE-010: 동일 IMPORT payload로 표준 POS CSV도 실행한다.
파일 유형과 고정된 파서 기준은 Financial DB에서 조회하므로 Topic·Envelope·Payload는 변경하지 않는다.
POS는 원본 계보·일별 집계·결과·완료를 원자 저장하고 `createdEvents=0/NOT_APPLIED`를 반환한다.
소스 간 중복 재검사와 SKIP/ABORT는 [BE-010 Spec](specs/2026-09-15-import-validation-be010.md)을 따른다.

S15P21A308-240 / BE-009의 [저장·완료 계약](specs/2026-09-14-delivery-statement-storage-contract-be009.md)은
기존 `FINANCIAL_SYNC_REQUESTED`를 IMPORT 실행에도 사용한다. 새 Topic이나 Simulation 접수를 만들지 않는다.
Financial `api`가 같은 트랜잭션에서 sync_job과 Outbox를 저장하고, 기존 batch Outbox Publisher가 발행한다.
Financial `batch`의 IMPORT handler는 DB에 고정된 검증/원본을 조회한다.

IMPORT payload (`DeliveryImportService` 접수/Outbox 및 `DeliveryImportListener`·`DeliveryImportWorker` 구현;
공유 환경 배포와 팀 전체 READY는 별도):

```json
{
  "jobId": "job_01JB5",
  "jobType": "IMPORT",
  "importId": "imp_01JB5",
  "storeId": 42
}
```

Envelope의 businessId·payload의 storeId 및 두 공개 ID의 Financial 소유/관계를 대조한다.
`sync_job.import_event_id`로 최초 접수한 Outbox eventId도 대조하여 다른 Job에 이벤트를 재결합하지 않는다.
S3 key·금액 원문·새 scope를 메시지 입력으로 받아 실행하지 않는다. Envelope schemaVersion 1은 유지하며
이 IMPORT 변형의 handler/검증을 먼저 배포한 뒤 Producer를 켠다. 알 수 없는 변형을 임의 Sync로 처리하지 않는다.
원본/해석 결과 불일치는 변경된 내용으로 실행하지 않고 실패 기록 후 재검증을 요구한다.

정상 명세 행·결과·Job/Import 완료와 `processed_event`를 원자 commit한다. 재전달은 기존 결과를 재사용한다.
명세 저장만으로 `FINANCIAL_TWIN_UPDATED`/`ANOMALY_DETECTED`를 발행하지 않는다.
실제 금융 상태가 바뀌는 별도 대사/현금흐름 반영이 있어야 해당 도메인 이벤트의 조건을 판정한다.

---

### BE-020 최초 분석의 Financial 작업 큐 — 2026-09-16 사용자 승인

TWIN-01 수동 접수는 Financial `twin_build_job`과 Outbox를 같은 트랜잭션에 저장한다.
기존 `FINANCIAL_SYNC_REQUESTED` Topic/schemaVersion 1에 다음 변형을 추가한다.

```json
{"jobId":"job_01JTW1","jobType":"TWIN_BUILD","storeId":42}
```

Financial batch만 실행한다. IMPORT 변형과 분리하여 jobType을 검사하고, 최초 eventId·businessId·storeId를
저장된 Job과 대조한다. 메시지의 외부 금액이나 새 범위로 입력을 바꾸지 않는다. 같은 Job의 중복 전달·
lease 복구·사용자 재시도는 원본 생성 키로 TwinVersionWriter의 기존 멱등 처리를 사용한다.
Twin·기본 예상·진단·버전 요청·FINANCIAL_TWIN_UPDATED Outbox의 기존 원자 저장을 유지한다.
Job 완료 직전 장애로 다시 실행되더라도 버전을 새로 만들지 않는다.

이 handler/마이그레이션을 준비한 뒤 TWIN-01 접수를 연결한다. 미지원 변형을 기존 계좌 수집으로 실행하지 않는다.
이 변경은 자동 Twin refresh·자동 Simulation 재평가 활성화가 아니다. 두 기본 비활성 설정은 유지한다.
완료 이벤트와 Job 성공이 현금 입력 완전성이나 위험 결과 생성까지 보장하지 않는다.
[공개 부분 결과](api-spec/twin-public-partial.md)와 [설계](specs/2026-09-16-twin-public-partial-be020.md)를 따른다.

### BE-045 `ANOMALY_DETECTED` — 2026-09-19 사용자 승인

기존 토픽과 Envelope `schemaVersion=1`을 사용한다. Financial은 정상 Twin 트랜잭션에서
탐지·동결 근거·Outbox를 원자적으로 저장한다. Notification은 원천 수치를 재계산하지 않는다.
7종 탐지 기준과 보류 조건은 [FR-ALERT 승인 정책](requirements/FR-ALERT.md#2026-09-19--s15p21a308-290--fr-alert-003-승인-탐지-계약)을 따른다.

| payload 필드 | schemaVersion 1 계약 |
| --- | --- |
| anomalyId | `ano_` + ULID 26자 |
| storeId, twinVersion | 양의 64비트 정수. businessId는 Envelope의 양의 정수 |
| alertType | SALES_DROP / MATERIAL_COST_RATIO_SPIKE / SETTLEMENT_AMOUNT_MISMATCH / SETTLEMENT_DELAY / RECURRING_COST_CHANGED / LARGE_EXPENSE / FORECAST_DEVIATION |
| severity | WARNING |
| dedupKey | `ANOMALY:` + anomalyId |
| scopeKey | 1~160자 안정적 비식별 규칙 대상 키, `[A-Za-z0-9:_./-]+` |
| title, body | 공백 아닌 문자열, 각각 최대 200/1000자 |
| previousValue, currentValue | `{label,amount}` 또는 null. amount는 KRW 정수만; 비율·일수에는 null |
| changeRate | 숫자 또는 null. 미제공은 0으로 추정하지 않음 |
| causeEventIds | 실제 `cfe_` 공개 ID의 중복 없는 배열. 원천 연결이 없으면 `[]` |
| relatedRef | 이번 이상 탐지 원천은 null. 가짜 거래/시나리오 ID를 만들지 않음 |
| detector | `{detectorVersion:"anomaly-1.0",baselineWindow,minimumSamples,sampleCount,exceptionRule:[]}`. 표본 수는 0 이상 정수이며 sampleCount >= minimumSamples |
| evidence | `{label,amount}` 배열, amount는 KRW 정수. 금액 근거가 없으면 `[]`. 앞의 두 원소는 `비교 기준`·`현재 값`이다. 2026-09-28부터 SALES_DROP·LARGE_EXPENSE는 그 뒤에 판정 표본을 `평소 YYYY-MM-DD`(날짜 오름차순, 같은 날 여러 건이면 여러 번)와 마지막 `이번 YYYY-MM-DD`로 덧붙인다 — 화면 꺾은선용. 원소 수 상한은 없고 Consumer는 라벨로 재계산하지 않는다 ([Spec](specs/2026-09-28-demo-summary-and-anomaly-chart.md)) |
| changes | `{metric,unit,before,after}`의 비어 있지 않은 배열. 아래 유형별 숫자·단위 보존 |
| appliedRule | `{version:"anomaly-1.0",conditions:[{metric,operator,value,unit}]}`. 비어 있지 않은 실제 적용 조건 |

Producer의 NON_NULL 직렬화로 nullable 필드는 생략될 수 있다. 생략과 null은 동일한 미제공 의미다.
그 외 필드는 필수이며 scalar 강제 변환을 허용하지 않는다. 잘못된 ID·범위·유형·단위·표본은
처리 기록 및 수신 저장과 함께 롤백하며 기존 재시도/DLT 정책을 따른다.

| alertType | changes.metric / unit | 초기 appliedRule 조건 |
| --- | --- | --- |
| SALES_DROP | SALES_AMOUNT / KRW | LESS_THAN_OR_EQUAL, -0.15, RATIO |
| MATERIAL_COST_RATIO_SPIKE | MATERIAL_COST_RATIO / RATIO | GREATER_THAN_OR_EQUAL, 0.03, RATIO (%p 차이) |
| SETTLEMENT_AMOUNT_MISMATCH | SETTLEMENT_AMOUNT / KRW | NOT_EQUAL, 0, KRW (기존 대사 불일치) |
| SETTLEMENT_DELAY | SETTLEMENT_DELAY_DAYS / DAYS | GREATER_THAN_OR_EQUAL, 1, DAYS |
| RECURRING_COST_CHANGED | RECURRING_COST / KRW | GREATER_THAN_OR_EQUAL, 0.05, RATIO |
| LARGE_EXPENSE | EXPENSE_AMOUNT / KRW | GREATER_THAN_OR_EQUAL, 3, RATIO (중앙값 배수) 및 100000, KRW |
| FORECAST_DEVIATION | NET_CASHFLOW / KRW | LESS_THAN_OR_EQUAL, -0.30, RATIO |

`changes`의 KRW/DAYS는 정수, RATIO는 숫자이며 before/after의 null은 미제공이다.
정책의 비교 의미는 유형별로 고정한다. RATIO라는 이유로 증가율·비중 차이·중앙값 배수를 섞지 않는다.
금액형 유형의 appliedRule에는 상대 조건 RATIO를 사용할 수 있으며 원 수치는 changes에 보존한다.

Financial V32는 `(twin_version_id,alert_type,scope_key,detector_version)` 유일성과 public_id 유일성을
보장한다. Notification은 eventId 멱등성에 더해 `(business_id,dedup_key)`를 원자적으로 claim한다.
미동의/Cooldown 억제도 claim을 유지한다. 개인 수신 전 동의 행 잠금으로 철회·동시 수신을 직렬화하며
`user/business/store/type/scopeKey`별 마지막 실제 게시 후 24시간을 확인한다. 정확히 24시간이면 허용한다.
인앱 동의는 필요하지만 autoReevaluation 동의는 필요하지 않다. 437 유형 설정이 존재하면 명시적 false를
적용하고, 컬럼/키 부재는 기존 동의를 유지한다. REPLAY는 실제 수신을 만들지 않는다.
기존 `SCENARIO_RISK_CHANGED` 소비 계약과 자동 재평가 동의 조건은 유지한다.

## 3. Producer 책임 — Transactional Outbox (NFR-020)

**도메인 코드가 `KafkaTemplate` 을 직접 부르지 않는다.**

DB 커밋과 Kafka 발행은 하나의 트랜잭션이 아니다.
커밋 후 발행 전에 죽으면 이벤트가 사라지고, 발행 후 커밋 실패면 일어나지 않은 일을 알린 것이 된다.

```
업무 트랜잭션 ┬─ 도메인 테이블 UPDATE
             └─ outbox_event INSERT      ← 같은 트랜잭션

(별도) OutboxPublisher ── PENDING 조회 → Kafka 발행 → PUBLISHED
```

| 규칙 | 이유 |
|---|---|
| `OutboxAppender` 는 `Propagation.MANDATORY` | 트랜잭션 없이 부르면 **예외로 막는다.** 새 트랜잭션을 열어주면 도메인 변경과 분리돼 Outbox 의 의미가 조용히 사라진다 |
| 발행 순서는 `occurredAt` 순 | 적재 순서대로 나가면 Consumer 가 보는 순서가 실제와 뒤집힌다 |
| 재시도 상한 5, 넘으면 `FAILED` | 무한 재시도하면 깨진 이벤트 하나가 뒤의 정상 이벤트를 영원히 막는다 |
| 한 건 실패가 나머지를 막지 않는다 | 배치 안에서 건별로 처리한다 |

**at-least-once 다.** 발행 성공 후 상태 갱신 전에 죽으면 다시 발행된다.
여기서 exactly-once 를 만들려 하지 않는다 — 분산 트랜잭션이 필요해지고 그만한 가치가 없다.
중복은 Consumer 가 받아낸다.

### Simulation Job Outbox의 소유자는 Simulation이다

Gateway는 DB 커넥션이 없으므로 Job·Outbox를 저장하거나 Kafka를 직접 발행하지 않는다.
Simulation 서비스가 영속 Job·요청 해시·`SIMULATION_JOB_REQUESTED` Outbox를 **같은 DB 트랜잭션**으로 저장한다.
Gateway는 해당 commit이 확인된 뒤에만 접수 성공을 중계한다. Outbox Publisher는 commit 이후 별도로 발행한다.

---

## 4. Consumer 책임 — 멱등성 (NFR-021, 기획서 §49)

### 멱등성 키 = `(event_id, processor, processor_version)`

**`event_id` 단독 UNIQUE 는 금지다.**

| 키 요소 | 왜 필요한가 |
|---|---|
| `event_id` | 같은 이벤트를 두 번 처리하면 금액이 두 배가 된다 |
| `processor` | 한 이벤트를 여러 Consumer 가 각자 처리한다 (재평가 / 통계) |
| `processor_version` | **계산 로직이 틀렸을 때 고친 버전으로 과거를 다시 돌리는 유일한 방법**이다. `event_id` 만 UNIQUE 면 V2 Replay 가 막힌다 (기획서 §49) |

### 처리 순서

```
1. Version Guard   모르는 schemaVersion → 재시도 없이 DLT
2. 멱등성 확보      이미 처리했으면 조용히 종료 (예외를 던지면 재시도·DLT 로 간다)
3. 업무 처리        실패하면 1·2 도 함께 롤백 → 다음에 다시 시도
```

세 단계가 **한 트랜잭션**이다. 멱등성 기록을 따로 커밋하면
"처리했다고 기록됐는데 실제로는 안 된" 상태가 된다.

### 삽입은 `ON CONFLICT DO NOTHING`

JPA `save()` 를 쓰지 않는다.

1. ID 를 우리가 지정하므로 Spring Data 가 `merge()` 를 부른다 → 중복이 예외가 아니라 **조용한 UPDATE** 가 된다
2. PK 충돌 예외를 잡아도 그 시점에 Hibernate 세션이 오염되고 트랜잭션이 rollback-only 로 마킹된다 → 호출자의 업무 처리가 커밋 시점에 통째로 실패한다

> 검증: `IdempotencyTest.concurrentClaimsOnlyOneWins` — 8스레드 동시 요청에서 정확히 1건만 통과.
> "조회 후 없으면 처리" 는 이 테스트를 통과하지 못한다.

### `processing_mode` — Replay 시 알림 억제

`REPLAY` 로 처리한 결과는 알림을 만들지 않는다.
과거 이벤트를 다시 돌리는 것이므로 사용자에게 "방금 일어난 일" 처럼 알리면 안 된다.

### Consumer Group 명명

`{service}-{purpose}-{live|replay}`

| Group | 용도 |
|---|---|
| `simulation-twin-live` | 평상시 |
| `simulation-twin-replay` | Replay 전용. Live 의 offset 을 건드리지 않는다 |
| `notification-alert-live` | 평상시 |

### 재시도 · DLT

- 지수 백오프 (500ms, ×2), 최대 4회. 고정 간격으로 몰아치면 장애 중인 상대를 더 밀어붙인다
- 상한을 넘기면 `{topic}.DLT` 로. **조용히 버리지 않는다** — 무엇이 왜 실패했는지 모르면 고칠 수 없다
- 파싱 실패·Version Guard 위반은 재시도해도 같으므로 **즉시** DLT
- DLT 메시지에 원본 topic·partition·offset 과 예외가 헤더로 실린다

---

## 5. Simulation Job 접수 경로 (확정 계약)

> 이 절이 참조하는 접수 시점 결정은 `.claude/harness/open-questions.md`의 OQ-012(로컬 하네스 대장)다.
> **저장소의 [`docs/open-questions.md`](open-questions.md) OQ-012는 Internal REST 계약 건으로 서로 다른 항목이다.**
> 혼동을 막기 위해 이 절은 번호 대신 [Simulation Job 상세 계약](api-spec/simulation-job-contract.md)을 정본으로 인용한다.

2026-09-09 상세 승인: payload는 `jobId`, `jobType`, `storeId`, `requestId`다. jobType은 SIMULATION / OPTIMIZATION / REEVALUATION / BACKTEST다. 계산 입력·조건부 시나리오 버전·Twin 버전·Backtest 데이터셋과 평가 기준 월은 영속 Job에서 읽는다. 기존 DTO와의 호환성은 배포 전 검증한다. BACKTEST enum은 Consumer가 먼저 인식하도록 배포한 뒤 Producer가 발행하며, payload 구조가 바뀌지 않으므로 Envelope `schemaVersion`은 유지한다.

A/B는 같은 Consumer Group과 DB 조건부 선점을 사용한다. workerId·실행 시도 번호·leaseExpiresAt으로 소유권을 관리하고 heartbeat 및 만료 복구를 적용한다. 이전 실행 시도 번호의 결과 저장은 거부한다. 계산 중 장기 DB 잠금은 유지하지 않는다. 장애 복구에서 계산이 반복될 수 있어도 최종 결과 확정은 중복되지 않아야 한다.

**업무 경계** — Kafka Topic·Outbox 발행·Consumer 수신·Retry/DLT·이벤트 멱등성까지가 INF-009이고,
Consumer가 넘긴 영속 Job의 **선점·Engine 실행·진행률·Heartbeat/Lease·Timeout·취소·복구·관측성은 INF-004**다.
장기 Engine 호출을 Kafka poll thread에서 수행하지 않는다. Consumer는 실행 신호만 넘기고 Worker Coordinator가 DB에서 Job을 선점한다.
Job 접수·조회·재시도·취소 API와 Job DB·요청 멱등성은 BE-042다. 세 업무의 상세는
[Simulation Job 상세 계약](api-spec/simulation-job-contract.md) §INF-004 Worker 실행 계약과
[INF-004 Spec](specs/2026-09-09-inf-004-simulation-job-worker-execution.md)을 따른다.

BACKTEST는 같은 Topic·Outbox·Consumer 수신 계약을 재사용하되, `operationScope=BACKTEST`, 고정 9→3 입력 Snapshot, `unit=PERIOD` 진행률과 BT-02 결과 저장은 QA-009가 담당한다. 이는 INF-004의 기존 완료 범위를 소급 확대하지 않는다.

FR-JOB-003·004·006, NFR-003·007·020의 영속 멱등성과 기존 Job 반환을 보장한다. 2026-09-09 사용자 결정으로 확정됐으며, 현재 Backend가 반영됐다는 뜻은 아니다.

1. Gateway는 사용자·businessId·storeId와 요청 본문을 검증한다. Redis는 조회 가속에만 사용하며 접수 성공의 근거가 아니다.
2. Simulation 소유 내부 접수 API가 짧은 트랜잭션으로 영속 Job과 요청 해시, 같은 트랜잭션의 Outbox를 기록한다. 계산 자체는 동기로 실행하지 않는다.
3. DB 복합 UNIQUE(business_id, operation_scope, idempotency_key)가 중복을 중재한다. 같은 키·본문은 기존 canonical Job ID, 다른 본문은 IDEMPOTENCY_KEY_REUSED를 반환한다.
4. DB commit을 확인한 Gateway만 최초 202 또는 재사용 200을 반환한다. DB rollback·접속 실패·timeout으로 commit을 확인하지 못하면 성공 응답이나 `jobId`를 반환하지 않는다. 응답 유실·Redis 초기화 뒤에도 Simulation의 영속 기록에서 같은 Job ID를 복원한다.
5. Outbox가 SIMULATION_JOB_REQUESTED를 발행하고 Consumer는 이미 접수된 Job을 실행한다. Consumer가 새 공개 Job ID를 발급하거나 중복을 조용히 버리고 끝내지 않는다. `jobType=BACKTEST`도 별도 Topic 없이 같은 경로로 전달한다.
6. 레코드가 없는 임의 ID를 QUEUED로 응답하지 않는다. 권한이 확인된 접수 Job만 조회하고, Outbox 발행 장애는 재시도·추적 가능해야 한다.

| 검증 | 기대 결과 |
| --- | --- |
| 서로 다른 사업장에 같은 키 | 독립 Job 2개 |
| 같은 사업장·연산·키·본문 | 기존 Job 1개와 동일 ID |
| 같은 키·다른 본문 | 409, 새 실행 없음 |
| Redis 매핑 유실 후 재시도 | DB에서 기존 ID 복원 |
| DB commit 후 Kafka 장애 | 접수 Job과 Outbox 유지, 발행 재시도 |
| 멤버십 없는 사업장 또는 임의 Job ID | 404, 상태 노출 없음 |

기존 Redis 선점 후 바로 202를 반환하거나 Gateway가 Kafka에 직접 발행하는 구현은 이 계약과 충돌한다. Backend 담당자는 확인된 후속 Spec에 따라 접수·조회·Consumer·Outbox·Migration을 함께 수정해야 한다. 이번 변경은 계약과 Spec만 갱신한다.

---

## 6. 기존 구현의 테스트 목록과 재검증 범위

아래 이름은 기존 구현의 테스트 목록이며 이번 문서 수정에서 실행한 결과가 아니다. 특히 5절의 durable 접수 설계는 Backend에 미반영이므로 이 목록을 새 계약의 통과 근거로 사용하지 않는다.

| 항목 | 테스트 |
|---|---|
| Commit → Publish | `OutboxTest.commitThenPublish` |
| Rollback → 미발행 | `OutboxTest.rollbackMeansNoEvent` |
| 트랜잭션 밖 적재 차단 | `OutboxTest.appendOutsideTransactionIsRejected` |
| 재시도 상한 → FAILED | `OutboxTest.retriesThenGivesUp` |
| 발생 순서 발행 | `OutboxTest.publishesInOccurrenceOrder` |
| Kafka 왕복 | `KafkaRoundTripTest.sendAndReceive` |
| Key → 파티션 | `KafkaRoundTripTest.sameBusinessGoesToSamePartition` |
| Duplicate Event | `ConsumerIntegrationTest.duplicateEventHandledOnce` |
| DLT (파싱 실패) | `ConsumerIntegrationTest.unparsableGoesToDeadLetter` |
| DLT (Version Guard) | `ConsumerIntegrationTest.unknownSchemaVersionGoesToDeadLetter` |
| Consumer 재시작 | `ConsumerIntegrationTest.survivesRestart` |
| V2 Replay 허용 | `IdempotencyTest.newProcessorVersionCanReplay` |
| 동시 요청 1건만 | `IdempotencyTest.concurrentClaimsOnlyOneWins` |
| Job 멱등 접수 | `SimulationJobAcceptanceTest`, `SimulationJobIntakeTest` |
| Backtest Job 전달 | `jobType=BACKTEST`를 Consumer가 수신하고 같은 `jobId`의 영속 Job을 한 번만 Worker에 전달 |
| 레코드 전 QUEUED | 기존 `SimulationJobIntakeTest.unknownJobIdIsQueuedNotMissing`는 새 계약과 충돌. 권한 확인된 영속 접수만 QUEUED, 미등록 ID는 404로 수정 필요 |
# 2026-09-18 보유 카드 수집 적용 범위

사용자 승인 보유 카드 저장 구현은 기존 Financial SYNC 접수·Outbox·lease Worker를 재사용한다. 신규 Topic/이벤트/서비스를 만들지 않는다. HELD_CARD_FETCH는 sync_job의 진행 단계이며 도메인 이벤트가 아니다. 저장 완료만으로 Twin 갱신·Simulation 재평가를 발행하지 않는다. [HC 계약](api-spec/endpoints/held-card.md). HTTP 상태는 REVIEW이며 DB·공유 환경 인수 여부와 구분한다.

### 2026-09-19 · 437 / FE-022-1 수신 유형 선택
이벤트 봉투·Topic·schemaVersion은 변경하지 않는다. Notification은 SCENARIO_RISK_CHANGED 소비 시 사용자·사업장별 전체 동의와 type_settings를 동일 행 잠금으로 다시 확인한다. 유형이 꺼져 있으면 새 receipt를 생성하지 않으며 처리된 원천과 기존 이력은 보존한다. Simulation의 자동 계산 자체를 중단하지 않는다.

2026-09-22 수집/분석 경계: 기존 TWIN_BUILD 요청 이벤트의 소비 단계에서 반복 탐지·일반 거래 분류를 수행한다. 수집 완료 이벤트/Job에는 AI 후처리를 붙이지 않는다. 이벤트 필드·DB 스키마 변경은 없다. worker는 AI 호출 전후 및 저장 시 owner/attempt/lease를 확인한다.
