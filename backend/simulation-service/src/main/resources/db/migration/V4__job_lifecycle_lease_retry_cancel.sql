-- ─────────────────────────────────────────────────────────────
-- Simulation Job 생명주기 상세 (Spec 2026-09-09-durable-simulation-job-acceptance)
--
-- FR-JOB-004  진행 정보: stage(current_stage, V1) + 실제 처리 건수 + nullable totalCount
-- FR-JOB-005  사용자 재시도: retryable 판정과 retry_of_job_id 연결, 원본 입력 보존(input)
-- FR-JOB-007  BR-020: 접수 시 고정한 Twin 버전으로 완료한다
-- FR-JOB-008  취소: cancel_requested_at 기록 후 워커 확인 지점에서 cancelled_at 확정
-- 복구        워커 lease: worker_id / attempt_no / lease_expires_at.
--             결과·진행률·heartbeat 는 현재 attempt_no 로 검증해 이전 워커의 쓰기를 거부한다
--
-- progress_percent(V1) 는 그대로 둔다 — 추정 백분율을 만들지 않기로 했으므로(계약 §JOB-01)
-- 새 코드는 쓰지 않지만, 적용된 Migration 을 고치지 않는다는 규칙을 따른다.
-- ─────────────────────────────────────────────────────────────

-- ── 접수 시 고정하는 실행 기준 ────────────────────────────────
--
-- scenario_version_id(V1, FK) 와 **다른 컬럼**이다.
--   scenario_version_id  = simulation.scenario_version 의 내부 PK. 조인용
--   scenario_version_no  = 클라이언트가 보내는 **버전 번호**(예: 7). API 계약의 scenarioVersion
--   scenario_public_id   = API 공개 시나리오 식별자(scn_ULID)
--
-- 버전 번호를 FK 컬럼에 넣으면 존재하지 않는 행을 가리키거나 FK 위반이 된다.
-- 공개 ID + 버전 번호 -> 내부 PK 해석은 Scenario 도메인 구현 시 연결한다 (Spec 제외 범위).
--
-- 그때까지 scenario_version_id 는 NULL 로 남는다. 그래서 V1 의
-- simulation_job_reevaluation_basis_ck 를 만족시킬 수 없어 **REEVALUATION 접수는 아직 불가능하다.**
-- 제약을 약화하지 않는다 — 재평가는 시나리오 버전을 가리키지 못하면 의미가 없다.
-- Scenario 도메인이 붙는 시점에 해석 경로를 연결한다 (open-questions.md OQ-018).
--
-- twin_version_id 는 접수 시점에 확정된다. 실행 중 Twin 이 갱신돼도 이 버전으로 완료한다 (BR-020).
-- 서버가 "최신 확정" 을 해석하지 않는다 — 접수 경로에 Financial 조회를 넣으면
-- 접수 가용성이 Financial 장애에 묶인다. 그래서 SIM-01 에서 필수로 받는다 (2026-09-09 결정).
-- 기존 행이 있으면 NOT NULL 컬럼을 바로 붙일 수 없다. nullable 추가 -> backfill -> NOT NULL.
--
-- 전환 전 행에는 이 두 값이 존재한 적이 없다 (접수 경로가 채우기 시작한 값이다).
-- 그래서 실제 시나리오를 추측하지 않고 '전환 전' 임을 드러내는 표식을 넣는다 —
-- scn_LEGACY 는 어떤 실제 시나리오와도 겹치지 않는 값이고, 버전 0 은 유효 버전이 아니다.
ALTER TABLE simulation.simulation_job
    ADD COLUMN scenario_public_id  VARCHAR(40) NULL,
    ADD COLUMN scenario_version_no BIGINT      NULL;

UPDATE simulation.simulation_job
   SET scenario_public_id  = COALESCE(scenario_public_id, 'scn_LEGACY'),
       scenario_version_no = COALESCE(scenario_version_no, 0);

ALTER TABLE simulation.simulation_job
    ALTER COLUMN scenario_public_id  SET NOT NULL,
    ALTER COLUMN scenario_version_no SET NOT NULL;

COMMENT ON COLUMN simulation.simulation_job.scenario_public_id IS
    'API 공개 시나리오 식별자 (scn_ULID). 내부 PK 해석은 Scenario 도메인 구현 시 연결';
COMMENT ON COLUMN simulation.simulation_job.scenario_version_no IS
    'API 계약의 scenarioVersion (버전 번호). scenario_version_id(FK) 와 다른 값이다';

-- twin_version_id 는 V1 에 nullable 로 있다. 접수가 항상 채우므로 NOT NULL 로 올린다.
UPDATE simulation.simulation_job
   SET twin_version_id = 0
 WHERE twin_version_id IS NULL;

ALTER TABLE simulation.simulation_job
    ALTER COLUMN twin_version_id SET NOT NULL;

COMMENT ON COLUMN simulation.simulation_job.twin_version_id IS
    'BR-020 접수 시 고정한 Twin 버전. 실행 중 갱신돼도 이 버전으로 완료한다. 재시도는 원본 값을 복사';

-- ── 실행 입력 · 재시도 ────────────────────────────────────────
--
-- retry_of_job_id 는 원본의 public_id 를 가리키므로 **같은 타입·길이**여야 한다 (V2 에서 VARCHAR(40) 확정).
-- FK 를 걸지 않는다 — 원본이 보존 정책으로 사라져도 재시도 이력은 남아야 한다.
ALTER TABLE simulation.simulation_job
    ADD COLUMN input           JSONB       NULL,
    ADD COLUMN retry_of_job_id VARCHAR(40) NULL,
    ADD COLUMN retryable       BOOLEAN     NOT NULL DEFAULT FALSE;

COMMENT ON COLUMN simulation.simulation_job.input IS
    '접수 시점의 정규화된 계산 입력. 사용자 재시도가 원본 입력을 복사한다 (FR-JOB-005)';
COMMENT ON COLUMN simulation.simulation_job.retry_of_job_id IS
    '사용자 재시도의 원본 public_id (FR-JOB-005). 시스템 복구는 같은 Job 이라 이 값이 없다';
COMMENT ON COLUMN simulation.simulation_job.retryable IS
    'FAILED 일 때 사용자 재시도 허용 여부 (FR-JOB-005). 실패 확정 시 워커가 기록한다';

-- ── 취소 ──────────────────────────────────────────────────────
ALTER TABLE simulation.simulation_job
    ADD COLUMN cancel_requested_at TIMESTAMPTZ NULL,
    ADD COLUMN cancelled_at        TIMESTAMPTZ NULL;

COMMENT ON COLUMN simulation.simulation_job.cancel_requested_at IS
    'FR-JOB-008 RUNNING 취소 요청 시각. 결과 저장과의 승자는 DB 확정 순서로 중재한다';
COMMENT ON COLUMN simulation.simulation_job.cancelled_at IS
    'CANCELLED 확정 시각. QUEUED 는 즉시, RUNNING 은 워커 확인 지점에서 기록된다';

-- ── 워커 lease · 진행 정보 ────────────────────────────────────
ALTER TABLE simulation.simulation_job
    ADD COLUMN worker_id        VARCHAR(100) NULL,
    ADD COLUMN attempt_no       INT          NOT NULL DEFAULT 0,
    ADD COLUMN lease_expires_at TIMESTAMPTZ  NULL,
    ADD COLUMN processed_count  INT          NOT NULL DEFAULT 0,
    ADD COLUMN total_count      INT          NULL;

COMMENT ON COLUMN simulation.simulation_job.worker_id IS
    '현재 실행 시도를 잡은 워커 (Simulation A/B). 관측·이전 워커 쓰기 거부에 쓴다';
COMMENT ON COLUMN simulation.simulation_job.attempt_no IS
    '실행 시도 번호. lease 만료 복구 뒤 이전 워커의 결과·heartbeat 를 거부하는 기준이다';
COMMENT ON COLUMN simulation.simulation_job.lease_expires_at IS
    '실행 lease 만료 시각. heartbeat 가 연장하고, 지나면 복구 대상이다';
COMMENT ON COLUMN simulation.simulation_job.processed_count IS
    'FR-JOB-004 현재 단계의 실제 처리 건수. 단계가 바뀌면 기준도 바뀐다';
COMMENT ON COLUMN simulation.simulation_job.total_count IS
    'FR-JOB-004 알 수 없으면 NULL. 추정 백분율을 만들지 않는다';

-- 만료 lease 복구 스캔용. RUNNING 은 소수이므로 부분 인덱스로 충분하다.
CREATE INDEX ix_simulation_job_lease_recovery
    ON simulation.simulation_job (lease_expires_at)
    WHERE status = 'RUNNING';

-- JOB-02 진행 중 Job 목록 (FR-JOB-004 새로고침 복원).
-- 사업장 범위로 QUEUED/RUNNING 만 훑는다.
CREATE INDEX ix_simulation_job_active
    ON simulation.simulation_job (business_id, requested_at DESC)
    WHERE status IN ('QUEUED', 'RUNNING');
