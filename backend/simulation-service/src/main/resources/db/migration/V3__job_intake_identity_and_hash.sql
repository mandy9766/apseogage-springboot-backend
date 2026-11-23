-- ─────────────────────────────────────────────────────────────
-- Simulation Job 접수 식별자·멱등 판정 확정 (OQ-017 RESOLVED)
--
-- V1(2026-09-09 ERD baseline)은 simulation_job 을 두 ID 체계 사이의 전환 상태로 뒀다.
-- 이 Migration 이 그 전환을 끝낸다. 결정: 최태선 2026-09-09.
--
--   public_job_id (UUID)      제거   — 다른 자원과 모양이 달랐다
--   public_id     VARCHAR(40) 확정   — {접두어}_{ULID}. 접두어는 job_ (api-spec/common.md §5)
--
-- operation_scope 의 DEFAULT 'UNSPECIFIED' 와 뒤집힌 request_hash 제약도 함께 되돌린다.
-- 둘 다 "엔티티가 이 컬럼을 아직 안 쓴다"를 전제한 잠정값이었는데,
-- SimulationJobIntake 가 이제 두 값을 모두 채운다 (Spec 2026-09-09-kafka-async-execution-structure).
--
-- 기존 행이 있을 수 있으므로 backfill -> NOT NULL 2단계로 올린다.
-- 전환 전 행의 public_id 는 사라질 public_job_id(UUID)에서 만든다 —
-- 임의 값을 지어내지 않고 그 행이 이미 갖고 있던 식별자를 그대로 옮기는 것이다.
-- ─────────────────────────────────────────────────────────────

-- ── 공개 식별자를 public_id 하나로 ────────────────────────────
--
-- UNIQUE 제약이 컬럼에 붙어 있으므로 컬럼을 지우면 함께 사라진다.
-- 명시적으로 먼저 떼서 무엇이 사라지는지 Migration 에 남긴다.
ALTER TABLE simulation.simulation_job
    DROP CONSTRAINT simulation_job_public_job_id_uq;

-- 컬럼을 지우기 전에 그 값으로 public_id 를 채운다. 순서를 바꾸면 근거가 사라진다.
UPDATE simulation.simulation_job
   SET public_id = 'job_' || replace(public_job_id::text, '-', '')
 WHERE public_id IS NULL;

ALTER TABLE simulation.simulation_job
    DROP COLUMN public_job_id;

ALTER TABLE simulation.simulation_job
    ALTER COLUMN public_id SET NOT NULL;

COMMENT ON COLUMN simulation.simulation_job.public_id IS
    'Public API 의 불투명 jobId. job_{ULID} (api-spec/common.md §5). 접수 commit 시점에 Simulation 이 발급한다 (OQ-012)';

-- ── 멱등 판정 범위 ────────────────────────────────────────────
--
-- 값은 SIMULATION / OPTIMIZATION / REEVALUATION 셋뿐이다. 100자는 필요 없다.
-- DEFAULT 를 뗀다 — 서버가 jobType 에서 결정해 항상 명시적으로 넣는다.
-- 상수가 들어가면 simulation_job_intake_uq 가 operation 을 구분하지 못해
-- 같은 키를 다른 operation 에 재사용할 수 없게 된다.
ALTER TABLE simulation.simulation_job
    ALTER COLUMN operation_scope DROP DEFAULT;

ALTER TABLE simulation.simulation_job
    ALTER COLUMN operation_scope TYPE VARCHAR(30);

COMMENT ON COLUMN simulation.simulation_job.operation_scope IS
    'SIMULATION / OPTIMIZATION / REEVALUATION - 서버가 jobType 에서 결정한다. 멱등 키의 일부 (FR-JOB-006)';

-- ── 같은 키·다른 본문 판정 ────────────────────────────────────
--
-- V1 은 제약을 뒤집어 걸었다 — 접수가 request_hash 를 채우지 않아
-- 원래 방향으로는 모든 INSERT 가 실패했기 때문이다 (OQ-017).
-- 이제 채우므로 원래 의도로 되돌린다: 멱등 키가 있으면 요청 해시도 반드시 있다.
-- 이것이 FR-JOB-006 의 "같은 키로 다른 요청" 을 잡는 근거다.
ALTER TABLE simulation.simulation_job
    DROP CONSTRAINT simulation_job_request_hash_ck;

ALTER TABLE simulation.simulation_job
    ADD CONSTRAINT simulation_job_request_hash_ck
    CHECK (idempotency_key IS NULL OR request_hash IS NOT NULL);

COMMENT ON COLUMN simulation.simulation_job.request_hash IS
    '정규화된 요청 본문의 SHA-256 (hex). 같은 키·다른 본문 거부 근거 (FR-JOB-006)';
