-- V19 — simulation_job.unit 에 ROUND 추가
-- (AI-012, Spec 2026-09-15-ai012-reduction-progress-streaming)
--
-- V6 이 만든 simulation_job_unit_ck 는 PERIOD / CANDIDATE / RESULT 세 값만 허용한다.
-- AI-012 가 Track B 축소 진행을 phase=REDUCING · unit=ROUND 로 기록하면서 이 제약에
-- 걸린다 — 쓰기가 전부 실패하고, 호출자(SimulationJobWorker)가 진행 갱신 실패를
-- 삼키도록 만들어져 있어 **Job 은 성공하는데 REDUCING 단계가 한 번도 안 나타나는**
-- 형태로 조용히 죽는다. 적용된 V6 을 고치지 않고 여기서 제약을 바꾼다.
--
-- 제약 완화(허용값 추가)라 기존 행은 전부 새 목록을 만족한다 — 백필이 필요 없다.
-- 되돌리려면 이 파일의 역순(ROUND 를 뺀 목록으로 다시 ADD)이면 된다.
-- IF EXISTS 로 두는 이유는 제약이 이미 없는 DB(V6 이전 스냅샷에서 복원 등)에서도
-- 이 Migration 이 멈추지 않게 하기 위해서다.

ALTER TABLE simulation.simulation_job
    DROP CONSTRAINT IF EXISTS simulation_job_unit_ck;

ALTER TABLE simulation.simulation_job
    ADD CONSTRAINT simulation_job_unit_ck
    CHECK (unit IS NULL OR unit IN ('PERIOD', 'CANDIDATE', 'RESULT', 'ROUND'));

COMMENT ON COLUMN simulation.simulation_job.unit IS
    'FR-JOB-004 processed_count 의 단위. PERIOD / CANDIDATE / RESULT / ROUND(AI-012 축소 라운드). '
    '건수 개념이 없는 단계는 NULL';
