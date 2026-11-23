-- ─────────────────────────────────────────────────────────────
-- Worker 실행 (Spec 2026-09-09-inf-004-simulation-job-worker-execution)
--
-- 1) progress_percent 를 NULL 허용으로 — OQ-018 (docs/open-questions.md)
--    V1 은 INT NOT NULL 이었다. 결정은 "같은 단위의 전체 수를 알 때만 채우고, 모르면 null" 이다.
--    NOT NULL 이면 Optimization 이 후보 수를 알기 전에 지어낸 숫자를 넣어야 한다.
--    V3 는 적용된 V1 을 고치지 않기로 하고 이 컬럼을 그대로 뒀다 — 여기서 새 버전으로 완화한다.
--
-- 2) unit — 처리 건수의 단위 (FR-JOB-004)
--    PERIOD(Simulation·재평가 기간) / CANDIDATE(Optimization 후보) / RESULT(저장 0/1).
--    processed_count 가 40 이라는 숫자만 있으면 프론트가 "40개 후보" 인지 "40일" 인지 모른다.
--
-- 3) 사업장당 RUNNING 하나 — Worker 동시성 규칙
--    "조회해서 RUNNING 이 없으면 선점" 은 A/B 두 워커가 동시에 통과한다. DB 가 심판이어야 한다.
--    부분 UNIQUE 는 RUNNING 행에만 걸리므로 완료된 Job 은 얼마든지 쌓인다.
-- ─────────────────────────────────────────────────────────────

ALTER TABLE simulation.simulation_job
    ALTER COLUMN progress_percent DROP NOT NULL;

COMMENT ON COLUMN simulation.simulation_job.progress_percent IS
    'OQ-018: 같은 단위의 total_count 를 알 때만 채운다. 모르면 NULL. 추정 백분율을 만들지 않는다';

ALTER TABLE simulation.simulation_job
    ADD COLUMN unit VARCHAR(20) NULL;

ALTER TABLE simulation.simulation_job
    ADD CONSTRAINT simulation_job_unit_ck
    CHECK (unit IS NULL OR unit IN ('PERIOD', 'CANDIDATE', 'RESULT'));

COMMENT ON COLUMN simulation.simulation_job.unit IS
    'FR-JOB-004 processed_count 의 단위. PERIOD / CANDIDATE / RESULT. 건수 개념이 없는 단계는 NULL';

-- 사업장당 계산 Job 하나만 RUNNING 이다. 두 워커가 동시에 선점하면 진 쪽이 여기서 막힌다.
CREATE UNIQUE INDEX simulation_job_one_running_per_business_uq
    ON simulation.simulation_job (business_id)
    WHERE status = 'RUNNING';
