# 완료된 AI 연동 결함 정정

작성일: 2026-09-11
Jira: [S15P21A308-421](https://ssafy.atlassian.net/browse/S15P21A308-421) (Sprint 3) — 완료된 AI 경로 결함 정정 · 고대영
근거 Requirement: FR-AI-010, FR-AI-014 (`docs/requirements/FR-AI.md`)
관련 API: AI-11, FIN-I01, AI 내부 구조화 응답
관련 Event: 없음
이전 Spec: `2026-09-08-ai-tool-gateway.md`, `2026-09-09-chatbot-answer-orchestration.md`
요구사항과 차이: 없음. 기존 버전 고정 및 오류 계약을 복구한다.
API 변경 여부: 없음
Event Contract 변경 여부: 없음

## 목표
완료된 챗봇 경로에서 실제 저장 형식과 다른 조회 및 제공자 응답 파싱 오류를 정정한다. 사용자 요청에 따라 의사결정은 구현자가 기록하고 진행한다.

## 구현 범위
- 공개 Twin 버전 번호를 `simulation_job` 에서 읽어 조회·응답에 쓴다. `simulation_run` 의 내부 PK 는 응답에 내보내지 않는다.
- 같은 결함이 `AI-06` 결과 설명(`ResultExplanationReader`, `S15P21A308-294`)에도 있었다. 같은 JOIN 으로 함께 고친다.
- 월별 timeline은 엔진 저장값 MONTHLY로 조회한다.
- LLM의 잘못된 외부 JSON 및 문자열이 아닌 content를 기존 LlmSchemaError(422)로 처리한다.
- ChatAnswerService는 문장 생성 전 연결 2초+읽기 20초+검증 2초를 확보한다. 재생성도 같은 조건이며, 생성 후 전체 예산 초과 시 503으로 처리한다. 기존 5초 시작 조건은 고정 HTTP timeout과 맞지 않았다.

## 제외 범위
진행 중 294/341, 미착수 392/393/394/420 등 신규 기능. 대화 저장, 상권 어댑터 신설, 금융 계산 변경, 커밋·푸시.

## 핵심 설계

### 근본 원인 — 같은 이름, 다른 번호 체계

Financial 의 Twin 버전에는 번호가 둘이다.

| 컬럼 | 뜻 | 예 |
|---|---|---|
| `financial_twin_version.twin_version_id` | DB 행 번호 (PK) | `1400` |
| `financial_twin_version.version_no` | 그 사업장의 몇 번째 스냅샷인가 | `14` |

Simulation 이 두 값을 각각 복사해 두면서 **컬럼 이름을 똑같이 `twin_version_id` 로 지었다.**

```
simulation_job.twin_version_id = 공개 번호   (접수 때 클라이언트가 보낸 값)
simulation_run.twin_version_id = 내부 PK     (FIN-I01 이 돌려준 값)
```

여기서 결함 둘이 나왔다. 조회는 PK 컬럼을 공개 번호와 비교했고(`SimulationResultReadTool`),
응답은 PK 를 공개 `basis.twinVersion` 으로 내보냈다(`ResultExplanationReader`).

### 해결 — JOIN 한 번. Financial 을 다시 부르지 않는다

`simulation_run.simulation_job_id` 는 `NOT NULL` 이고 그 Job 이 공개 번호를 갖고 있다.

```sql
JOIN simulation.simulation_job j
  ON j.simulation_job_id = run.simulation_job_id
-- j.twin_version_id 가 공개 번호
```

두 값이 **같은 Twin 을 가리키는 것은 확인했다** — `SimulationJobWorker` 가 Job 의 공개
번호로 `FIN-I01` 을 호출하고, 돌아온 PK 를 Run 에 저장한다.

### 검토 초안(FIN-I01 재호출)을 채택하지 않은 이유

초안은 `TwinSnapshotPort` 로 공개 번호 → PK 를 다시 해석했다. 세 가지가 걸렸다.

1. **챗봇 응답마다 왕복 1회**가 붙는다. ID 하나를 얻으려고 Twin Snapshot 전체를 받는다
2. **응답 예산 안에서 새 실패 모드**가 생긴다 — Financial 장애가 결과 조회를 막는다
3. **`AI-06` 을 못 고친다.** 그쪽은 PK → 공개 번호(역방향)가 필요한데 그런 포트가 없다

JOIN 은 셋 다 없고 마이그레이션도 필요 없다.

`simulation_run.simulation_job_id` 에는 FK(`simulation_run_simulation_job_id_fk`)가
걸려 있고 `NOT NULL` 이므로 **Job 이 없는 Run 은 존재할 수 없다.** JOIN 이 행을 잃지
않는다.

`simulation_job.twin_version_id` 도 `V4` 에서 `NOT NULL` 로 올라갔다. 그때 기존
`NULL` 행은 `0` 으로 채웠다.

```sql
UPDATE simulation.simulation_job SET twin_version_id = 0 WHERE twin_version_id IS NULL;
ALTER TABLE simulation.simulation_job ALTER COLUMN twin_version_id SET NOT NULL;
```

그 `0` 은 실제 Twin 버전과 매칭되지 않으므로 레거시 행은 조회에서 빠진다 →
`NO_DATA_AVAILABLE`. 조용히 틀린 값을 주는 것보다 안전한 방향이다.

트랜잭션·동시성·멱등성·Retry 변경 없음.

## API 영향
요청/응답 **스키마** 변경 없음. `AI-06` 의 `basis.twinVersion` 과 `AI-11` 이 쓰는
Tool payload 의 `twinVersion` 에 내부 PK 가 나가던 것을 공개 번호로 바로잡는다 —
값의 의미가 달라지므로 이 필드를 쓰는 화면은 확인이 필요하다.

## DB 영향
읽기 조건 정정만 수행한다. Migration 없음.

## Event 영향
없음.

## 예외 상황
`V4` 이전에 만들어져 `twin_version_id` 가 `0` 으로 채워진 Job 의 Run 은 조회에서
빠진다 — `NO_DATA_AVAILABLE` 로 떨어지며 다른 Twin 으로 대체하지 않는다.
(`simulation_job` 자체가 없는 경우는 FK 가 막는다.)
잘못된 제공자 본문은 원문을 오류 메시지에 포함하지 않는다.

## 테스트 기준

**픽스처가 공개 번호(14)와 PK(1400)를 다른 값으로 둔다.** 예전 픽스처는 둘 다 14 라
혼동을 숨기고 있었다 — 이것이 결함이 통과한 이유다.

- [x] 조회: 공개 번호로 필터해 결과를 찾는다 (`ReadToolIntegrationTest`)
- [x] 응답: `AI-06` 의 `basis.twinVersion` 이 공개 번호다 (`ResultExplanationReaderIntegrationTest` 신설)
- [x] 내부 PK 가 응답에 담기지 않는다
- [x] `monthlyTimeline` 이 실제 저장값(`MONTHLY`)으로 채워진다
- [x] 다른 사업장·매장은 읽히지 않는다
- [x] `PREVIEW` 도 조회는 된다 — `404` 가 아니라 `409` 로 답해야 하기 때문이다
- [x] 문자열이 아닌 `content` 와 깨진 외부 JSON 이 `422` 로 정규화된다
- [x] 예산이 부족하면 문장 생성을 시작하지 않는다

### 역돌연변이 — 테스트가 실제로 잡는지

| 되돌린 것 | 결과 |
|---|---|
| 조회를 `run.twin_version_id` 로 | `ReadToolIntegrationTest` **3건 실패** |
| 응답을 `run.twin_version_id` 로 | `ResultExplanationReaderIntegrationTest` **2건 실패** |

## 파생 효과 — 죽어 있던 경로가 살아난다

**챗봇의 계획 답변이 처음으로 동작하게 된다.**

`SimulationResultReadTool` 이 PK/번호 불일치로 한 번도 행을 반환한 적이 없었다.
그러면 `ChatMetricAssembler.planMetrics()` 가 timeline 이 비어 `return List.of()` —
**계획 관련 확정 수치가 0개**였다. 수치가 없으니 계획 문장은 전부 폐기됐다.

고친 뒤에는 수치가 생기고 AI 가 계획을 설명하기 시작한다. 의도한 결과지만 그 경로가
실데이터로 돈 적이 없다. 확인한 것:

- `ChatMetricAssembler.date()` 가 `OffsetDateTime` 을 명시적으로 처리한다 — 타입 안전
- `ChatMetricAssemblerTest` 가 timeline 있을 때·없을 때를 모두 덮는다
- `confirmBasis` 가드는 `STORE_FINANCIAL_READ` 만 보므로 간섭하지 않는다

**재생성(retry)이 사실상 닫힌다.** `MIN_NARRATION` 이 24초라 계획(8) + 조회(5) +
첫 생성이 16초를 넘으면 재시도가 시작되지 않는다. 40초 계약을 지키려면 맞는
방향이지만 기능 하나가 거의 도달 불가능해진다 — `doesNotRetryWithoutFullHttpBudget`
가 이것을 고정한다.

**`NarrationException` + 예산 소진이 `200 UNAVAILABLE` 대신 `503` 이 된다.**
챗봇 화면이 아직 없어 당장 영향은 없으나 `FE-024` 가 알아야 한다.

### `AI-06` 에 통합 테스트가 없었다

`ResultExplanationServiceTest` 는 포트를 람다로 대체하고 `ResultExplanationControllerTest`
는 서비스를 mock 으로 두어 **SQL 이 한 번도 실행되지 않았다.** 그래서 PK 노출이
통과했다. 이번에 `ResultExplanationReaderIntegrationTest` 를 신설했다.
