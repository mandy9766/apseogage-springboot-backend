2026-09-26 S15P21A308-493 (Spec `2026-09-26-ai-chat-demo-upgrade` §A·§B): Financial V42
`diagnostics_summary_cache`는 AI-15 진단 요약 응답 캐시다. Financial만 읽고 쓰며, 지워도 다음 요청이
다시 만든다(정본은 financial_twin_*). NFR-019 때문에 Redis가 아닌 financial 스키마에 둔다. 타 스키마 접근 없음.
ERD에 1개 테이블을 추가한다. 실제 Flyway V42 적용 테이블은 54개다.

2026-09-21 S15P21A308-233: Financial V33 `data_source_request_receipt`는 사업장/operation/키,
전체 요청 fingerprint와 마스킹된 최초 응답을 저장한다. Financial만 읽고 쓰며 원문 credential은
저장하지 않는다. 연결 변경/소유 확인 소비와 원자적이다. ERD에 1개 테이블을 추가하여
Financial 49개, 전체 100개다. 실제 Flyway V33 적용 테이블은 52개로 REVIEW ERD 집계와 구분한다. 이전 날짜별 집계는 당시 기록이며 운영 DB 적용 증거는 아니다.
# 스키마 소유 배분 — 2026-09-07 REVIEW

2026-09-23 사용자 승인 V39 (9월 24일 Develop 통합 재배정): `financial.baseline_source_document`는 Financial 소유의 범위별
원본 근거 Snapshot이다. 해시 검증된 INPUT 자료와 실제 수집 결과를 연결하고 최초 관측 시점을
보존한다. 자료 수집 요청이 PARTIAL인 경우에도 검증된 제공 기간의 근거만 저장할 수 있으며,
요청 전체의 완전성을 선언하지 않는다. Simulation은 이 테이블을 직접 읽지 않고 FIN-I01의
동결 입력을 받는다. 로컬 테스트와 배포 DB 적용 여부는 별도로 관리한다.

2026-09-23 사용자 승인 V38 (9월 24일 Develop 통합 재배정): Financial financial_twin_baseline의 schema_version 허용값을
1/2/3으로 확장한다. schema 3의 observation+estimatedBaseline과 항목별 근거도 Financial이
소유하고 Simulation은 FIN-I01로 동결본을 소비한다. 새 테이블/소유권 변경은 없으며 사용자
승인 provenance와 실제 분석 요청자를 구분한다. 로컬 검증과 운영 적용은 별도다.

2026-09-19 S15P21A308-290 사용자 승인: Financial V32는 anomaly_detection에 public_id/scope_key/
payload_snapshot 3개 열과 유일 인덱스를 추가하고 anomaly_policy_history 및 운영 정책 감사 트리거를
추가한다. 기존 처리 상태 DETECTED를 유지하며 Notification 수신 상태와 혼합하지 않는다.
Financial 정책·탐지·Outbox와 Notification 동의·수신·Cooldown·읽음의 소유권은 분리한다.
Notification은 기존 V2 테이블/JSON snapshot을 재사용하며 새 migration이나 cross-schema SQL/FK가 없다.
437 유형 설정은 별도 미병합 작업으로, 해당 컬럼이 존재할 때 JSON 행 투영으로 선택적으로 읽는다.
ERD의 Financial은 48개, 전체99개다. 문서 반영은 공유/운영 DB 적용 증거가 아니다.

2026-09-19 S15P21A308-247 사용자 승인: Financial V31은 기존 거래 변경 이력에 일회성 전후 값과
`recurring_pattern_evidence_change` 감사 Snapshot을 추가한다. 재확인 사유 `EVIDENCE_CHANGED`를
지원한다. 과거 감사의 미기록 값은 NULL로 보존한다. ERD에는 기존 V8 이력 테이블의 누락도 함께
보완해 Financial 표가 45→47개다(새 migration 테이블은 1개). 서비스·DB 계정·이벤트 소유권은
변경하지 않는다. 로컬 테스트와 공유/운영 DB 적용 여부는 구분한다.

2026-09-18 사용자 승인 V29: Financial import_file의 출처 kind/datasetVersion/manifestHash와
held_card_evidence_revision의 opaque evidence_public_id를 추가한다. 테이블 수·소유권·Event는
변경하지 않는다. 새 Twin에 복사한 출처/카드 근거를 Simulation에 기존 내부 Snapshot으로 전달하며
서비스 간 DB 직접 조회는 없다. 로컬 Docker 차단으로 실제 V29 마이그레이션 검증은 대기다.

> 2026-09-18 S15P21A308-250 사용자 승인: Financial V26 `planned_cash_flow_receipt`를 추가한다.
> 사용자·사업장·매장·요청 키의 최초 등록 결과를 원장 생성과 동일 트랜잭션에 저장하며,
> 항목 수정·삭제 후에도 응답 재생 근거를 보존한다. cross-service FK/계정/소유권 변경은 없다.
> ERD의 Financial은 38개, 전체 89개다. 실제 migration은 별도 집계하며 공유/운영 DB 적용은 아니다.

> 2026-09-15 S15P21A308-290 / BE-045, 선행 411 승인: Notification V2의 개인 수신·원천 dedup·운영 정책·두 변경 이력 테이블을 반영했다.
> 기존 V1/공용 읽음/사업장 없는 legacy 설정은 보존하고 새 API는 사용자+사업장 범위를 사용한다.
> 다른 스키마 FK/조회나 소유 서비스 변경은 없다. 아래 수는 현재 ERD 기준이고 공유/운영 DB 적용을 뜻하지 않는다.

> 2026-09-14 S15P21A308-240 / BE-009 [사용자 승인 저장·완료 계약](specs/2026-09-14-delivery-statement-storage-contract-be009.md):
> Financial V6에 `financial.delivery_statement_row`를 신설하고 `import_file` 검증/결과 메타데이터를 확장했다.
> `source_record`·`sync_job`·Private S3는 재사용하고 예정 현금흐름의 날짜/FK는 유지한다.
> 아래 ERD 집계에 새 테이블 1개를 포함한다. Financial 실제 migration은 V3의 반복 확인 저장 2개를 포함해 33개다. 공유/운영 DB 적용은 별도다.
> 소유 서비스·프로파일·DB 계정·고정 아키텍처에는 변경이 없다.

[검토용 ERD](ERD.sql)의 스키마별 CREATE TABLE 기준 물리 테이블은 100개다. 기존99개에 Financial V33의 data_source_request_receipt 1개를 반영했다. OUTBOX_EVENT·PROCESSED_EVENT는 네 소유 서비스에 각각 배치한다. 이 수는 아래 ERD 배분이며 서비스별 Flyway 적용 테이블 수와 구분한다.

> 2026-09-17 BE-017 리뷰 보완: Financial V25에 `reconciliation_request_receipt`를 추가한다.
> 사업장·사용자·키 범위로 SET-03 요청과 결과를 같은 트랜잭션에 기록한다.
> 연결 해제 후 재시도도 중복 생성하지 않도록 대사 연결 FK 없이 보존한다.
> 다른 서비스 스키마 참조·소유권 변경은 없다. 로컬 Testcontainers PostgreSQL 마이그레이션 검증은 통과했고 공유/운영 DB 적용은 미확인이다.

> 2026-09-14 S15P21A308-239 / BE-008: Financial V5에 사용자 입금 가정과 결정 이력 2개를 추가했다. 기존 ERD의 66개에 2개를 더한 수로 상단의 오래된 64개 집계도 정정했다. Financial 실제 migration은 V3의 반복 확인 저장 2개를 포함해 32개이고 이 ERD의 30개와 구분한다. 고정 아키텍처/소유 서비스 변경은 없다. 공유 DB 적용은 확인하지 않았다.

> **2026-09-08 — AI 대화 테이블 4개를 제거했다.** 챗봇 대화 내역을 서버에 저장하지 않기로 결정했다 (FR-AI-021, BR-044). `ai_conversation` · `ai_message` · `ai_answer_job` · `ai_answer_source` 를 ERD 에서 삭제했고 Flyway 에는 애초에 적용되지 않았다. 근거 Spec: [`specs/2026-09-08-ai-tool-gateway.md`](specs/2026-09-08-ai-tool-gateway.md). 이 문서는 현재 ERD 파일의 배분을 설명하며 운영 DB 반영을 뜻하지 않는다.

| 스키마 | 소유 서비스 | 물리 테이블 |
| --- | --- | --- |
| core | **Auth Service** | 13 |
| financial | Financial Service | 49 |
| simulation | **Simulation Service** | 28 |
| notification | Notification Service | 10 |

> **`core` 소유자가 Edge API 에서 Auth Service 로 바뀌었다** (2026-09-07, 아키텍처 v53).
> 근거 `NFR-011` — Auth/Identity Service 가 인증·계정 연결을 처리하고 **API Server 가
> 서비스 Token 과 권한을 검증**한다. Spec `docs/specs/2026-09-07-auth-service-split.md`.
>
> - **Gateway(gateway-api)는 스키마도 DB 계정도 갖지 않는다.** Ownership *판정*은 Gateway 가
>   하지만 판정 입력은 JWT claim 과 Auth 가 채운 Redis 권한 캐시이며, 캐시 miss 는
>   Auth Internal REST 로 채운다 — **DB 로 fallback 하지 않는다.**
> - DB 계정은 스키마를 소유한 4개뿐이다: `auth_app` / `financial_app` / `simulation_app` /
>   `notification_app` (`infra/postgres/init/03-roles.sh`). `edge_app` 은 폐지됐다.
> - `core` 는 내부 FK 때문에 **쪼개지 않는다.**
> - **`simulation` 은 배포 단위 2개가 공유한다** (Server A `api,worker` / Server B `worker`).
>   `financial` 도 같다 (`api` / `batch`). 소유 *서비스* 는 여전히 하나이고,
>   같은 모듈·같은 DB 계정을 프로파일로 나눈 것이다 — CLAUDE.md §6 의 스키마 공유 조건에 따라
>   **Flyway 실행 주체는 각각 한쪽뿐**이다 (Financial=`api`, Simulation=Server A).
> - 2026-09-09 S15P21A308-413에서 4개 서비스 V1을 ERD 기준으로 재생성했다.
>   Auth V1에는 위 표의 10개 테이블이 모두 포함된다. 이는 Git Migration 파일 기준이며 공용/운영 DB 적용 여부는 별도 확인한다.
> - S15P21A308-224의 Simulation V2는 컬럼 3개·제약·주석만 추가한다. 테이블 수와 스키마 소유자는 바뀌지 않는다. [저장 매핑](api-spec/prototype-v6.md#8-물리-저장-매핑--2026-09-09-합의)을 따른다.
> - 2026-09-10 S15P21A308-276 / BE-028의 V7 리뷰안은 `scenario_card_effect`에 메타데이터 컬럼 9개를 추가하고
>   시작 offset을 nullable·기본값 없음으로 보완한다. 기존 행 backfill·새 테이블·스키마 소유권 변경은 없다.
>   [276 Spec](specs/2026-09-10-card-effect-storage-be028.md)에 따른 로컬 구현 상태이며 공유 DB 적용은 미확인이다.

서비스는 자신의 스키마만 조회·변경한다. 같은 스키마의 FK만 선언하고 다른 서비스 ID는 논리 참조로 유지한다. 다른 서비스의 사용자·사업장·Twin 값은 권한 확인한 Internal REST/Event/Snapshot으로 검증한다. 생성 DDL의 BIGINT identity는 내부 PK이며 Public API는 public_id를 노출한다. 기존 UUID 기반 Job ID 이전은 운영 Migration 설계에서 검토한다.

S15P21A308-277 / BE-029의 V10과 내부 카드 저장은 같은 `simulation` 소유권을 유지한다.
2026-09-11 Develop 병합 충돌 해소 시 미병합 카드 ID Migration을 V8에서 V10으로 이동했다.
카드/효과 공개 ID의 UNIQUE 범위만 버전/부모 카드로 바꾸고 기존 행·내부 PK/FK·테이블 수를 보존한다.
버전 복사 시 카드·효과·월별 메타데이터·운영 정책·검색 제약을 함께 보존한다.
[277 Spec](specs/2026-09-10-card-crud-be029.md)의 내부 CRUD이며 공유 DB 적용·공개 API 연동 완료는 아니다.

S15P21A308-285 / BE-038의 V11은 `simulation.scenario.deleted_at`과
`scenario_version.snapshot_name/horizon_months`를 추가한다. 기존 버전의 알 수 없는 이름·기간은
NULL로 보존하고 삭제는 과거 결과 참조를 제거하지 않는다. 새 테이블·서비스 소유권 변경은 없다.
[285 Spec](specs/2026-09-11-scenario-storage-be038.md)의 내부 저장 구현이며 공개 HTTP/공유 DB 적용과 구분한다.

S15P21A308-286 / BE-043의 생명주기는 기존 simulation.scenario·scenario_evaluation과
사업장별 ACTIVE 부분 UNIQUE를 재사용한다. 새 DDL·테이블·소유권 변경은 없다.
Simulation의 사업장 잠금으로 여러 매장의 활성 전환을 직렬화하며 core.store를 직접 쓰지 않는다.
ERD에 이미 정의된 평가 공개 ID `eval_`를 다섯 서비스의 PublicId 레지스트리에 동일하게 추가한다.

## core

2026-09-16 S15P21A308-333 / BE-002-3: Auth V5는 store의 `industry`,
`minimum_reserve_amount`, 항목별 상속 표시와 `store_idempotency`를 추가한다.
기존 매장 설정은 사업장 현재값으로 초기화하고 과거 Twin은 변경하지 않는다.
Gateway는 Auth와 Financial 내부 HTTP 응답을 합성하며 어떤 DB도 직접 조회하지 않는다.
Financial의 신규 FIN-I20은 자기 스키마의 실제 연결·버전 상태만 읽고 migration을 추가하지 않는다.
위 표는 이 REVIEW DDL의 테이블 수이며 실제 적용 여부는 각 서비스 Flyway 이력으로 확인한다.

| 테이블 | 컬럼 수 |
| --- | --- |
| `core.store` | 14 |
| `core.store_idempotency` | 6 |
| `core.password_reset_token` | 8 |
| `core.business_member` | 8 |
| `core.user_identity` | 12 |
| `core.audit_log` | 10 |
| `core.business` | 12 |
| `core.auth_identity` | 13 |
| `core.app_user` | 9 |
| `core.outbox_event` | 13 |
| `core.processed_event` | 7 |
| `core.refresh_token` | 8 |
| `core.signup_idempotency` | 5 |

2026-09-19 BE-040 사용자 승인 후속: `app_user.sessions_invalidated_at`(기존 Auth V6의 이력 시각)과
`session_version`(0 이상, 기본값 0)을 REVIEW DDL에 반영했다. Auth가 버전 증가·발급을 같은
사용자 잠금으로 직렬화하며, Gateway는 DB 계정 없이 AUTH-I17로 현재 세션 상태를 매번 읽는다.
사업장 권한 Redis 캐시는 유지하되 세션 허용 근거로 대체하지 않는다. 실제 적용은 Auth Flyway
이력으로 확인하고 Auth 선배포 후 Gateway를 전환한다. [승인 설계](specs/2026-09-19-session-version-revocation.md).

## financial

2026-09-17 승인 후속: Financial V22의 `twin_approved_assumption`(5열)·`twin_assumption_request`(6열)는
버전별 승인 세트/서버 승인자·시각과 최초 멱등 응답을 소유한다. `twin_build_job`에 최소 유지 잔액·
계산 사용자·requestId 3열을 추가하고 동결 현금 행의 `source_public_id` 1열은 과거 null을 보존한다.
V23은 동결 `display_name`과 상세 정렬 인덱스를 추가했다. 2026-09-22 사용자 승인 이후 새 캡처는 본인 월별 상세용 원명을 보존한다. 기존 마스킹 값과 누락 값은 유지하고 현재 원본으로 과거 이름을 채우지 않는다. V35는 컬럼 설명만 이 정책에 맞추며 데이터 백필은 없다.
baseline은 schema1 읽기를 유지하며 schema2 승인 입력을 구분한다. Simulation V25의
`baseline_calculation`(16열)은 버전별 상태·lease·불변 입력/결과를 소유한다. 타 서비스 FK/DB 직접
조회와 Gateway DB 의존성을 추가하지 않는다. 실제 적용 테이블 수·검증은
[이번 검증 기록](reviews/2026-09-17-baseline-completion-verification.md)과 구분해 읽는다.

2026-09-16 BE-020 공개 연결: V18의 `twin_build_job`은 사용자가 접수한 TWIN_BUILD만 영속한다.
원천 수집의 `sync_job` 제약은 완화하지 않는다. 사업장/매장별 멱등 키와 진행 중 유일 키,
고정 생성 키·이벤트 ID·소유 토큰·lease·재시도 연결을 보관하며 기존 Financial Outbox를 사용한다.
`financial_twin_baseline.public_id`는 영속한 `bsl_` 식별자다. 기존 baseline의 JSON 금액/근거는
수정하지 않고 식별자만 추가한다. Financial V1–V18 적용 테이블은 37개이며 공용 DB 적용과 구분한다.
[공개 연결 설계](specs/2026-09-16-twin-public-partial-be020.md).

2026-09-16 S15P21A308-259 / BE-020: V17은 `financial_twin_baseline`에 버전별
schema 1 입력/결과 JSONB를 함께 고정한다. `diagnostic_snapshot`의 알 수 없는 공제/가용현금은
nullable로 두고 availability/diagnostic_basis와 버전·유형 유일 키를 추가한다.
기존 진단 값은 보존하며 중복 키가 있으면 migration이 실패하고 명시적 해결을 요구한다.
현금흐름의 원천/일회성/확정/인지시점/대사 상태를 추가 복사하며 V14의 source_type은 재추가하지 않는다.
Financial V1–V17 적용 테이블은 36개다. 공유/운영 DB 적용, 공개 API 준비 완료를 뜻하지 않는다.
Develop의 BE-006 V15(대출 멱등 키)·V16(동결 부채 구성)을 보존하면서 미병합 BE-020 파일 번호를
V17·V18로 이동했다. 종전 작업 브랜치 V15·V16을 이미 적용한 DB는 그대로 갱신할 수 없다.
적용 이력/데이터를 확인하기 전 `repair`, 이력 삭제, 볼륨 초기화를 자동 실행하지 않는다.

2026-09-16 S15P21A308-267 / BE-019: V14가 `twin_version_request`와 버전의
`input_components/account_balance_snapshot`, 현금흐름 복사본의 `source_type`을 추가한다.
기존 `snapshot_hash/material_change_triggers/material_change_detector_version`을 재사용한다.
모두 Financial 소유이며 타 스키마 직접 접근과 기존 데이터 backfill은 없다.
[버전 관리 Spec](specs/2026-09-16-twin-version-management-be019.md).

2026-09-16 BE-018 리뷰 보완: Financial V13이 `financial_twin_version.recurring_snapshot_complete`와
`financial_twin_pattern.source_pattern_public_id/effective_from/effective_to`를 추가한다.
소유 서비스는 그대로 Financial이며 다른 스키마 접근은 없다. 아래 기존 컬럼 수는 초기 검토
기준이고 현행 적용 상태는 migration 파일을 따른다. [변경 Spec](specs/2026-09-16-twin-snapshot-review-fixes-be258.md).

| 테이블 | 컬럼 수 |
| --- | --- |
| `financial.financial_twin` | 5 |
| `financial.twin_version_request` | 5 |
| `financial.financial_twin_baseline` | 6 |
| `financial.twin_build_job` | 27 |
| `financial.twin_approved_assumption` | 5 |
| `financial.twin_assumption_request` | 6 |
| `financial.data_source` | 25 |
| `financial.provider_business_identity` | 3 |
| `financial.held_card_selection` | 13 |
| `financial.held_card_link` | 17 |
| `financial.held_card_transaction` | 8 |
| `financial.held_card_bill` | 7 |
| `financial.held_card_evidence_revision` | 7 |
| `financial.held_card_request_receipt` | 7 |
| `financial.financial_twin_version` | 19 |
| `financial.account_verification` | 25 |
| `financial.pos_link_session` | 18 |
| `financial.sync_job` | 33 |
| `financial.financial_twin_cash_flow` | 23 |
| `financial.recurring_pattern_event` | 4 |
| `financial.settlement_match` | 12 |
| `financial.source_record` | 16 |
| `financial.store_profile` | 22 |
| `financial.financial_twin_assumption` | 12 |
| `financial.financial_twin_pattern` | 12 |
| `financial.classification_rule` | 11 |
| `financial.diagnostic_snapshot` | 27 |
| `financial.financial_account` | 17 |
| `financial.recurring_pattern` | 15 |
| `financial.loan_account` | 20 |
| `financial.import_file` | 26 |
| `financial.delivery_statement_row` | 14 |
| `financial.external_credential` | 15 |
| `financial.settlement_expectation` | 17 |
| `financial.settlement_assumption` | 12 |
| `financial.settlement_assumption_revision` | 13 |
| `financial.pos_daily_sales` | 17 |
| `financial.cash_flow_event` | 28 |
| `financial.anomaly_detection_policy` | 16 |
| `financial.annual_financial_input` | 11 |
| `financial.anomaly_detection` | 25 |
| `financial.anomaly_policy_history` | 6 |
| `financial.outbox_event` | 13 |
| `financial.processed_event` | 7 |

## simulation

2026-09-17 S15P21A308-306 / FE-013: V26은 `scenario_draft_receipt` 1개를 추가한다.
사용자·사업장·매장·멱등 키별 생성 응답을 보존하며 scope advisory lock으로 초안 생성 제한을
직렬화한다. 기존 초안 중복을 삭제하지 않는다. V25 기본 예상 계산은 이번 Develop 통합에 포함돼 있으며 V26 번호는 유지한다.
Financial 버전 metadata는 내부 HTTP로만 읽으며 다른 schema FK/SQL 접근을 추가하지 않는다.
ERD 85개/Simulation 26개는 검토용 파일 기준이며 공유 DB 적용을 뜻하지 않는다.
[구현 계약](specs/2026-09-17-scenario-public-execution-fe013.md).

| 테이블 | 컬럼 수 |
| --- | --- |
| `simulation.baseline_calculation` | 16 |
| `simulation.ai_cfo_run` | 17 |
| `simulation.simulation_suggestion` | 16 |
| `simulation.scenario_card_effect` | 31 |
| `simulation.optimization_candidate` | 14 |
| `simulation.optimization_run` | 14 |
| `simulation.search_policy` | 13 |
| `simulation.scenario_version` | 16 |
| `simulation.scenario_draft_receipt` | 9 |
| `simulation.scenario` | 14 |
| `simulation.simulation_run` | 22 |
| `simulation.scenario_card_execution_month` | 9 |
| `simulation.scenario_card_allowed_month` | 4 |
| `simulation.ai_structuring_session` | 18 |
| `simulation.scenario_evaluation` | 16 |
| `simulation.backtest_run` | 23 |
| `simulation.simulation_timeline` | 13 |
| `simulation.simulation_job` | 31 |
| `simulation.backtest_timeline` | 14 |
| `simulation.simulation_result` | 31 |
| `simulation.scenario_card` | 23 |
| `simulation.outbox_event` | 13 |
| `simulation.processed_event` | 7 |
| `simulation.commercial_area_dataset` | 6 |
| `simulation.commercial_area_stat` | 15 |
| `simulation.business_commercial_profile` | 8 |

## notification

| 테이블 | 컬럼 수 |
| --- | --- |
| `notification.alert` | 23 |
| `notification.alert_impact` | 10 |
| `notification.notification_preference` | 9 |
| `notification.outbox_event` | 13 |
| `notification.processed_event` | 7 |
| `notification.alert_recipient` | 5 |
| `notification.alert_source_event` | 5 |
| `notification.notification_policy` | 4 |
| `notification.notification_policy_history` | 6 |
| `notification.notification_history` | 7 |

## 제약과 적용 경계

- 서비스마다 Outbox를 업무 변경과 같은 트랜잭션에 적재하고 ProcessedEvent를 같은 소유 스키마에서 처리한다. 공용 다른 서비스 Outbox에 직접 쓰지 않는다.
- AUDIT_LOG는 core 소유다. 다른 서비스의 감사 정보는 마스킹한 이벤트/내부 계약으로 전달한다.
- AI_STRUCTURING_SESSION은 DEPRECATED 이력 보존용이며 신규 자연어 카드 구현 근거가 아니다.
- 사업장당 ACTIVE 하나, 공개 ID 유일, 원본 거래 중복 방지, Job 접수 범위, 실행 월·대화 메시지 관계를 DDL로 보강했다. API 입력·소유권·상태 전이·JSON 필드 검증은 서비스에도 필요하다.

상세 변경·잔여 과제는 [ERD 수정 결과](reviews/ERD_REMEDIATION_2026-09-07.md), 이전 43테이블 기준 배분은 [감사 전 원문](reviews/input/schema-ownership-before-2026-09-07.txt)을 참조한다.

배포 선행 순서: **259 후속 Simulation V25 → 306 V26 → 311 V27**. 기본 Flyway에서는 V26 뒤에
합쳐진 V25가 자동 적용되지 않으므로 번호 비중복과 적용 순서를 구분한다. 독립 V26 테스트는
V25 통합 검증을 대체하지 않는다. 기존 공유 DB에 앞선 V26이 있으면 이력/데이터 검토 없이
outOfOrder·repair·이력 삭제를 수행하지 않는다.

## 2026-09-17 · 311 공개 저장·재평가 데이터 소유권

`simulation.scenario_saved_snapshot`과 `simulation.saved_reevaluation_receipt`는 Simulation 단독 소유다.
V27은 계산 버전을 변경하지 않는 별도 불변 `snp_` ID 및 응답 유실 복원을 위한 RES-04 접수 기준을 저장한다.
Snapshot은 같은 Simulation 스키마의 입력 버전·결과만 FK 참조하며 Financial/Core 테이블을 직접 조회하거나 외부 FK를 추가하지 않는다.
Notification 동의는 Gateway의 기존 내부 REST로, 현재 확정 Twin은 Simulation→Financial 내부 REST로 확인한다.
공유/운영 DB에 V27을 적용했다는 뜻은 아니다.

## 2026-09-18 · 355 / INF-006-3 재평가 재시도 제약

Simulation V28은 `simulation_job_reevaluation_basis_uq`의 적용 대상을
`job_type='REEVALUATION' AND retry_of_job_id IS NULL`인 원본 Job으로 좁힌다.
FR-JOB-005의 새 재시도 Job은 입력·Twin·scenario 버전을 보존하며 기존 멱등 키 제약을 유지한다.
동일 기준 재평가 조회는 가장 최근 접수된 Job 1건을 선택해 재시도 진행·완료 상태를 재사용한다.
기존 Job/결과/이력 삭제나 타 서비스 스키마 변경은 없다. V27 다음에 V28을 적용하며,
기존 DB index 교체에는 PostgreSQL 잠금이 필요하므로 공유환경 배포 시 적용 창을 확인한다.
이번 격리 테스트의 적용이 공유/운영 DB 적용을 뜻하지 않는다.

## 2026-09-18 · 234 / BE-004 제공자 사업장 식별자

Financial V27은 provider_business_identity 1개 테이블을 추가한다. ERD 기준 Financial 39개·전체 90개이며 앞선 날짜의 수치는 당시 기록이다. Gateway가 검증한 숫자 ID·공개 ID·생성 시각만 저장한다. 공개 ID는 유일하고 매핑 재지정은 금지한다. core FK/조회·Auth 권한 사본·새 서비스/DB 계정은 없다.

SSAFY userKey는 Financial 소유 Redis에 사업장 공개 ID별로 1시간 캐시하며 DB에 저장하지 않는다. 기존 REAL 소스·인증은 V27에서 재확인을 요구하고 과거 거래는 보존한다. data_source.credential_ref에는 비밀값 대신 `ssafy-business:{businessPublicId}`를 저장한다. 공유/운영 DB 적용과 실제 제공자 계정 생성 확인은 별도다.

## 2026-09-18 · 보유 카드 저장 (REVIEW)

Financial V28은 held_card_selection/link/transaction/bill/evidence_revision/request_receipt 여섯 테이블을 추가한다. 현재 ERD 집계는 Financial45개·전체96개다. 전체 Financial migration의 CREATE TABLE 누적은49개(히스토리 제외)이며 ERD와 기존 차이를 합치지 않는다. FK는 financial 안에서만 참조한다. 원문 PAN/CVC/userKey는 저장하지 않으며 후보 원문은 SHA256으로만 저장한다. source_record의 namespaced 외부 키는 원본 식별이고 revision의 projection_hash는 허용된 투영 필드의 SHA256이다. 제공자 원문 해시가 아니다.

2026-09-22 로컬 V36은 테이블 추가 없이 selection의 provider/seed_version/manifest_hash와 link의 dataset_version/manifest_hash를 추가한다. MOCK/TEST_FIXTURE는 버전·해시 필수 및 외부 binding null, REAL/EDUCATIONAL_PROVIDER는 binding 필수 및 합성 메타데이터 null을 CHECK로 분리한다. 실제 PostgreSQL에서 기존 V1~V36 적용·연결/수집 테스트를 실행했다. 공유 DB에는 적용하지 않았다.

2026-09-21 BE-006 V34: Financial 소유 data_source.loan_snapshot_fetched_at과 loan_account.is_current로
성공 전체 목록의 현재성을 관리한다. 누락 대출 이력·과거 Twin은 보존하며 테이블·소유권·FK는 바뀌지 않는다.

2026-09-23 자동 기본 예상의 Financial V39는 `baseline_source_document`를 추가한다 (9월 24일 번호 재배정).
성공한 동일 사업장·매장·MOCK 버전의 수집 트랜잭션만 입력 문서를 저장하고 최초 observed_at을 보존한다.
문서 자체는 모든 계좌/카드/POS/정산의 수집 완료 증거가 아니며 BaselineEvidenceReader가 실제 원본·정규화 행을 대조한다.
임포트된 합성 정산은 기존 Financial source_record/cash_flow_event/settlement_expectation/settlement_match 소유 경로를 사용한다.
고정 아키텍처·타 서비스 소유권은 변경하지 않았고, 공유/운영 DB에는 적용하지 않았다.
