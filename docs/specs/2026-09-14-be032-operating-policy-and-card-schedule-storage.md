# BE-032 — 카드 실행 월·OperatingPolicy 저장

Jira: S15P21A308-280 (Sprint 3)

작성일: 2026-09-14

근거 Requirement:
- FR-SCN-005, FR-SCN-008, FR-SCN-018, FR-SCN-019, FR-SCN-023, FR-SCN-027, FR-SCN-028, FR-SCN-030
- FR-OPT-001, FR-OPT-002, FR-OPT-003, FR-OPT-004, FR-OPT-005, FR-OPT-006, FR-OPT-007, FR-OPT-008, FR-OPT-009, FR-OPT-010, FR-OPT-011, FR-OPT-012
- BR-040, BR-041, BR-046, BR-047

관련 API:
- CARD-05 (`PUT .../search-policy`), CARD-06 (`POST .../operating-profile`), CARD-07 (`PATCH .../timeline`) — 전부 `docs/api-spec/endpoints/card.md`에 있으나 현재 `REVIEW` 상태다.

관련 Event:
- 없음 (BE-032는 저장 전용이며 Outbox·Kafka 발행 경로를 만들지 않는다)

이전 Spec:
- 없음 (BE-032 최초 Spec)
- 참고(같은 저장 구조를 쓰는 선행 작업): `docs/specs/2026-09-10-card-crud-be029.md`, `docs/specs/2026-09-11-card-validation-be031.md`, `docs/specs/2026-09-11-scenario-storage-be038.md`

요구사항과 차이:
- **OQ-041 (RESOLVED, 2026-09-14)** — FR-OPT-006/BR-046의 "명시적 최소 현금 Hard Constraint"는 CARD-06 기본 흐름(BE-032 범위)에서는 별도 입력값이 아니라 월말 잔액 < 0원(Cash Gap, 엔진에 이미 구현됨)이다. 승격 메커니즘 자체는 OPT-01의 `goal=KEEP_MINIMUM_RESERVE`로 이미 계약에 있으나 그건 BE-033/034/035(Rescue Plan 탐색) 범위이지 BE-032가 저장하는 값이 아니다. 상세는 `docs/open-questions.md` OQ-041.
- Jira(S15P21A308-280)와 `docs/요구사항 정의서.md#work-be-032` 완료 기준 불일치 — 요구사항 정의서 기준(`runDurationMonths` 포함)을 채택하고, Jira에만 있던 인수 기준 5개(후보 입력/Twin/Engine/policy 버전 보존, CARD-07 원자적 저장, 오래된 후보 409, 구형 3유형 이력 전용, FIRST_EXECUTION 1회 적용)를 이 Spec의 완료 기준에 병합한다.
- **2026-09-14 REVIEW 후속 반영** — 독립 리뷰에서 HIGH 5건·MEDIUM 7건이 나와 다음을 고쳤다: `OperatingPolicy`의 `basis`/`targetMetric`/`policyVersion`을 고정 상수로 강제(JSON 인젝션 차단), 중복 실행월과 회차 겹침을 `422`로 거부(`.distinct()` 묵시 병합 제거), `TimelineMove`의 `scheduleMode` allowlist·`runDurationMonths` 필수화, AI 요약 폐기를 실제로 건드린 카드로 한정, `source.twinVersion` 재검증과 CARD-07 Internal 진입점 신설. `engineVersion`/`policyVersion` 대조와 월 단위 `selectionSource` 구분은 각각 BE-033 의존·계약 필드 부재로 남겼다.
- **의존(이 Spec을 막지는 않음) — OQ-040 (OPEN)**: `storeReserveWish`가 참조하는 원천값(`SimulationInput.minimumReserve`)이 프로덕션에서 승인된 입력 경로 없이 항상 0원이다. BE-032는 이 값을 저장하지 않으므로 이 Spec 자체는 영향받지 않지만, BE-034가 계산할 "희망 잔액 미달 감점"은 OQ-040이 해결되기 전까지 항상 0원 기준으로 동작한다. OQ-040은 이 Spec에서 다시 논의하지 않는다.
- **CARD-05/06/07 `REVIEW` 상태에서 구현 착수 (2026-09-14 결정)** — API 명세 담당자 확정과 `READY` 전환을 기다리지 않고 현재 `card.md` 내용을 계약으로 삼아 진행한다(`docs/api-spec/README.md` §상태 규칙보다 CLAUDE.md §1 "사용자의 현재 명시 요청"을 우선한다). 담당자(박상은/최태선/mandy9766) 불일치도 그대로 둔다. **리스크**: 이후 담당자 협의로 `card.md`가 바뀌면 이 Spec과 구현을 다시 맞춰야 한다.

API 변경 여부:
- 없음. CARD-05/06/07 요청·응답 필드는 `card.md` 명세 그대로 구현한다. `operatingPolicy` 요청에 하드 제약 필드를 추가하지 않는다(OQ-041).

Event Contract 변경 여부:
- 없음 (BE-032는 저장 전용, Kafka 발행 없음)

## 목표

사용자가 고른 카드 실행 일정(`scheduleMode`/`executionMonths`/`allowedMonths`/`runDurationMonths`/`locked`)과 운영 유형 정책(`OperatingPolicy`)을 ScenarioVersion에 원자적으로 저장해, 이후 재현·재조회할 수 있게 한다.

## 구현 범위

1. **카드별 실행 일정 저장 (CARD-07)**
   - `scheduleMode`: `USER_SELECTED` 또는 `AUTO_PLACED` — **카드 단위** 속성(`scenario_card.schedule_mode`)
   - `executionMonths`: 비연속 시작 월 집합(`YYYY-MM`), 중복 없음, 사용자가 고르지 않은 중간 월을 채우지 않음(BR-047)
   - `allowedMonths`: `AUTO_PLACED` 전용 자동 배치 허용 월 집합
   - `runDurationMonths`: 회차 길이(1~12), `executionMonths`와 별도 컬럼(FR-SCN-030)
   - `locked`: 자동 이동 금지
   - 대상 컬럼은 이미 존재한다 — `scenario_card.schedule_mode`/`run_duration_months`/`locked`, `scenario_card_execution_month`, `scenario_card_allowed_month`(V1). BE-032는 CARD-07의 **쓰기 경로**만 새로 만든다.
1-1. **`scenario_card_execution_month`의 NOT NULL 부가 컬럼 값 확정** (V1 컬럼 주석이 근거다. 이 Spec이 새로 정하는 게 아니라 주석에 이미 있는 의미를 구현 값으로 고정한다.)
   - `selection_source`(`USER_SELECTED`/`AUTO_PLACED`): **월 단위** 출처다. 자동 배치가 잡아 준 월이면 `AUTO_PLACED`, 사용자가 직접 고르거나 타임라인에서 옮긴 월이면 `USER_SELECTED`(FR-SCN-018 vs FR-SCN-019). **`scenario_card.schedule_mode`와 이름은 같지만 다른 컬럼이다** — 카드가 `AUTO_PLACED`여도 사용자가 그중 한 달을 직접 옮겼으면 그 월의 `selection_source`는 `USER_SELECTED`다. FR-SCN-023의 "직접 선택한 실행 월과 구분된다"가 이 컬럼으로 성립한다.
   - `is_confirmed`/`confirmed_at`: CARD-07 승인으로 저장된 월은 `true` + commit 시각. AUTO_PLACED 결과가 ScenarioVersion에 고정되는 지점이 여기다(FR-SCN-030).
   - `placement_reason`: 자동 배치로 잡힌 월이면 CARD-06 응답의 `placements[].reason`을 그대로 옮긴다(FR-SCN-018 추천 근거). 사용자가 직접 고른 월은 `null`.
   - `display_order`: 시작 월 오름차순. 조회가 `ORDER BY display_order, execution_month`라 순서를 여기서 고정한다.
2. **OperatingPolicy 저장 (CARD-06 승인분)**
   - `profileType`(`KEEP_RESERVE`/`MAX_REVENUE`), `reserveRatio`(`KEEP_RESERVE`는 0.10~0.70, `MAX_REVENUE`는 `null`), `basis=BASELINE_REVENUE`, `targetMetric=MONTH_END_CASH_BALANCE`, `policyVersion=V6_20260908`
   - `scenario_version.operating_policy` JSONB에 저장. CHECK 제약(`scenario_version_operating_policy_ck`, V2)은 이미 있다 — BE-032는 쓰기 경로만 추가한다.
3. **입력 형식 검증 (BE-032 책임, 판정은 BE-034)**
   - `reserveRatio` 범위, `executionMonths` 중복·정렬·회차 겹침·기간 초과, `runDurationMonths` 범위, `AUTO_PLACED`의 `allowedMonths` 소속 확인 — 기존 `CardExecutionValidator`를 재사용한다.
   - "이 배치가 실제로 Cash Gap을 만드는가"는 **판정하지 않는다** — 그건 시뮬레이션 결과가 있어야 알 수 있으므로 BE-034 책임이다.
4. **CARD-07 승인 시 원자적 저장 — 기존 `CardStorageService.mutate` 재사용 (Jira 인수 기준)**
   - **새 저장 경로를 만들지 않는다.** BE-029/031이 쓰는 Copy-on-Write 흐름(`CardStorageService`의 private `mutate`)이 이미 필요한 걸 전부 한다 — `versions.current(..., lock=true)`로 잠그고, `versionNo != expectedVersion`이면 `VERSION_CONFLICT`, `versions.copy`로 새 ScenarioVersion을 만들어 카드를 다시 `insert`하고, `versions.advance`로 현재 버전 포인터를 옮긴다. 전부 `@Transactional` 안이다.
   - CARD-07이 추가하는 것은 **카드 목록을 바꾸는 `UnaryOperator<List<CardSnapshot>>` 하나**(여러 카드의 월·회차 길이·모드를 한 번에 교체)다.
   - 다만 `JdbcScenarioVersionRepository.copy`는 현재 `operating_policy`를 **그대로 이월**한다. CARD-07 요청에 `operatingPolicy`가 실려 오면 새 버전 행에 그 값이 들어가야 하므로, `copy`에 정책 override를 받는 경로가 필요하다(같은 트랜잭션 안에서 새 버전 행을 UPDATE하는 것도 가능. 둘 중 최소 변경을 고른다).
   - `expectedTwinVersion` 검증은 `mutate` 안이 아니라 **트랜잭션 밖**에서 한다(항목 5).
5. **`source.twinVersion` 재검증 — `TimelineApprovalService` (Jira 인수 기준)**
   - 기존 `TwinBasisPort`/`RestTwinBasisClient`(FIN-I04)를 **재사용**한다. 새 클라이언트를 만들지 않는다 — Simulation은 `financial` 스키마를 읽을 수 없어 최신 확정 Twin 번호를 스스로 모르고(OQ-014), 그 변환을 이미 Financial에 맡기는 포트가 있다.
   - **트랜잭션을 열기 전에** 검증한다. 저장 트랜잭션은 `scenario` 행의 `FOR UPDATE`를 쥐므로 그 안에서 외부 REST를 기다리면 같은 시나리오의 모든 편집이 막힌다(리뷰 체크리스트 §4). 그래서 `CardStorageService`와 **다른 빈**으로 분리해 호출 순서를 구조로 강제한다.
   - 판정: 현재 확정 Twin 번호 ≠ `source.twinVersion` → `409 VERSION_CONFLICT` / 확정 Twin 없음 → `409 TWIN_NOT_READY` / 조회 실패·`financial.base-url` 미설정으로 포트 부재 → `503 SERVICE_UNAVAILABLE`(**fail-closed** — 검증하지 못한 채 승인하지 않는다).
   - `expectedTwinVersion`이 없으면 대조를 건너뛴다(계약상 조건부 필수).
   - **`engineVersion`·`policyVersion` 대조는 하지 않는다** — 비교 대상인 CARD-06 후보를 만드는 주체가 BE-033이고 아직 없다. BE-033 완료 후 같은 지점에 추가한다.
5-1. **CARD-07 Internal 진입점 — `InternalTimelineController`**
   - `PATCH /internal/scenarios/{scenarioId}/timeline`, `@Profile("api")`, `InternalContext` 헤더. `InternalSimulationJobController`와 같은 규약이다(NFR-009).
   - 계약의 `YYYY-MM` 문자열 → `YearMonth` 변환과 필수 필드 검사는 이 계층에서 400으로 끝낸다. 중복·회차 겹침 같은 **의미** 검증은 저장 계층이 422로 판정한다.
   - **Gateway 공개 라우팅은 여전히 제외 범위다.** Gateway가 `PATCH /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/timeline`를 이 경로로 중계하는 설정은 별도 작업이다.
6. **구형 3유형 이력 전용 (Jira 인수 기준)**
   - `scenario_version.reserve_policy_type` 등 구형 값(`STABLE`/`BALANCED`/`GROWTH`)은 과거 시나리오 조회에서만 보여주고, 새 2유형(`KEEP_RESERVE`/`MAX_REVENUE`)으로 자동 변환하지 않는다.

## 제외 범위

- 자동 배치 후보 생성·평가 — BE-033
- Hard Constraint 판정(Cash Gap 발생 여부로 후보 제외)과 희망 잔액 미달 점수 계산 — BE-034
- 후보 순위·유사 후보 제거·추천안 1개 선정 — BE-035
- `search_policy.financial_constraints`에 값 채우기 — 이번 범위 아님(OQ-041). 신규 대출 허용 여부(FR-OPT-011) 등은 별도 판단
- `storeReserveWish` 원천값의 승인된 입력 경로 확보 — OQ-040, 이 Spec에서 다루지 않음
- Gateway 공개 라우팅 신설, 프론트(FE-013) 연동 — 별도 작업

## 핵심 설계

- **트랜잭션 / 저장 모델**: 이 프로젝트의 시나리오 편집은 **제자리 UPDATE가 아니라 Copy-on-Write**다. `scenario_card_execution_month`에 UPDATE/DELETE 경로가 아예 없고(`JdbcCardSnapshotRepository`는 `findAll`·`insert`뿐이다) 편집할 때마다 새 ScenarioVersion으로 카드 전체를 다시 insert한다(V10 `version_scoped_card_identity` — 같은 논리 카드 ID를 새 버전에 복사). CARD-07도 이 모델을 그대로 따른다. "원자적 저장"은 새 버전 생성 + 카드 재삽입 + 정책 반영 + 현재 버전 포인터 이동이 **한 `@Transactional` 안에서** 끝난다는 뜻이다.
- **동시성/버전 검증**: `versions.current(..., lock=true)`로 현재 버전 행을 잠근 뒤 `versionNo != expectedScenarioVersion`이면 `409 VERSION_CONFLICT`. 새 버전을 만들기 전에 걸러지므로 부분 저장이 발생할 수 없다.
- **멱등성**: 새 멱등성 계약을 만들지 않는다. 기존 카드 CRUD의 Idempotency-Key 재사용 규칙(BE-029/031)을 그대로 따른다.
- **AI 요약 처리**: `mutate`는 카드를 새 버전에 복사할 때 `aiImpactSummary=null`·`aiSummaryStatus=NONE`으로 지운다(옛 버전의 요약이 새 입력을 설명할 수 없기 때문). CARD-07도 같은 규칙을 유지한다 — 실행 월이 바뀌면 이전 요약은 폐기 대상이다.
- **하드 제약 비저장**: OQ-041에 따라 "명시적 최소 현금"을 위한 입력 필드·컬럼을 만들지 않는다.
- **naming**: 엔진 도메인(`OperatingPolicy`/`MonthlyGoals`/`GoalEvaluation`)이 이미 쓰는 `storeReserveWish` 용어를 유지한다. `minimumReserve`라는 이름이 이 목표 계산 입력의 이름으로 쓰이는 코드/주석이 있으면, 이 값이 하드 제약이 아니라 소프트 타깃이라는 점이 드러나도록 정정한다(새 컬럼 추가가 아니라 명명·주석 정정).

## API 영향

CARD-05/06/07 계약(`card.md`)은 수정하지 않고 그대로 구현 대상으로 삼는다. 세 API 모두 현재 `REVIEW` 상태이나, 담당자 확정·`READY` 전환을 기다리지 않고 진행하기로 결정했다(위 "요구사항과 차이" 참조). 이후 `card.md`가 담당자 협의로 바뀌면 이 Spec과 구현을 재정렬한다.

## DB 영향

- 신규 Migration 없음. 기존 컬럼(`scenario_card.schedule_mode`/`run_duration_months`/`locked`, `scenario_card_execution_month`, `scenario_card_allowed_month`, `scenario_version.operating_policy`)에 대한 **쓰기 경로만 추가**한다.
- `scenario_version.operating_policy`는 지금까지 **읽는 코드만 있었다** — `SimulationJobWorker`가 목표 평가에 쓰고(BE-024), `JdbcScenarioVersionRepository.copy`가 버전 복제 때 이월한다. 값을 처음 채우는 쓰기 경로가 이 작업에서 생긴다. 그전까지 이 컬럼은 프로덕션에서 항상 `NULL`이었고, 그래서 `KEEP_RESERVE` 목표 평가가 한 번도 실행된 적이 없다.
- `search_policy` 테이블 변경 없음(이번 범위 아님).
- `selection_source`에는 CHECK 제약이 없다(`VARCHAR(20) NOT NULL`뿐이고 `CardInputValidator`도 길이·필수만 본다). 이번 범위에서 제약을 추가하지 않되, 저장 코드가 `USER_SELECTED`/`AUTO_PLACED` 외의 값을 쓰지 않도록 타입(enum)으로 막는다.

## Event 영향

없음.

## 예외 상황

| HTTP | code | 조건 |
|---|---|---|
| 400 | VALIDATION_ERROR | `reserveRatio` 범위 밖, `MAX_REVENUE`인데 `reserveRatio` 있음 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·시나리오 없음/권한 없음 |
| 409 | VERSION_CONFLICT | 승인 시점 `scenarioVersion`/`twinVersion`이 요청 기준과 다름 |
| 409 | (오래된 후보) | CARD-06 PREVIEW 산출 이후 버전이 바뀐 채로 CARD-07 승인 시도 |
| 422 | INCOMPLETE_CARD_EXISTS | 금액·기간·활성 효과 기준값 미확정 |
| 422 | INVALID_EXECUTION_MONTHS | 중복·범위 초과·회차 겹침 |

`NO_VALID_PLACEMENT`는 이 Spec 범위가 아니다(BE-034). BE-032는 이 코드가 저장 단계에서 나오지 않도록만 한다.

## 테스트 기준

- 정상: `KEEP_RESERVE`/`MAX_REVENUE` 각각 저장 후 재조회 시 `profileType`·`reserveRatio`·`basis`·`targetMetric`·`policyVersion` 원복
- 정상: `executionMonths=[2026-03, 2026-05, 2026-09]` + `runDurationMonths=2` 저장 시 중간 월(04,06,07,08월)이 채워지지 않음
- 정상: 운영 유형만 바꾸고 배치·입력이 같으면 다른 저장 컬럼에 부수효과가 없음(FR-SCN-028)
- 실패: `reserveRatio=0.05` 또는 `0.75` → 400
- 실패: `executionMonths` 중복 또는 회차 겹침 → 422 `INVALID_EXECUTION_MONTHS`
- 실패: `expectedScenarioVersion` 불일치 → 409, DB에 아무 것도 반영되지 않음(새 ScenarioVersion 행 자체가 생기지 않는지 확인)
- Edge: `AUTO_PLACED`인데 `allowedMonths` 없음 → `INCOMPLETE` 초안으로 보존(기존 `CardExecutionValidator` 재사용 확인)
- Edge: 구형 `reserve_policy_type`(예: `STABLE`) 보유 시나리오를 조회해도 새 CARD-07 저장이 이를 임의 변환하지 않음
- Edge: 카드가 `AUTO_PLACED`인데 그중 한 월을 사용자가 직접 옮긴 경우 → 그 월의 `selection_source`만 `USER_SELECTED`이고 나머지는 `AUTO_PLACED`로 남는다(FR-SCN-023 구분 보존). 카드의 `schedule_mode`는 `AUTO_PLACED` 그대로다
- Edge: 자동 배치로 저장된 월은 `placement_reason`이 CARD-06 응답 `reason`과 같고, 직접 고른 월은 `null`이다
- 저장 모델: CARD-07 저장 후 **이전 ScenarioVersion의 카드·실행월 행이 그대로 남아 있고**(Copy-on-Write 확인) 현재 버전 포인터만 새 버전을 가리킨다
- 회귀: CARD-07 저장으로 새 버전이 생겨도 이전 버전으로 실행된 과거 `simulation_result`의 `assumption_snapshot.operatingPolicy`가 바뀌지 않는다(과거 결과를 현재 설정으로 재해석하지 않음 — V2 컬럼 주석)
