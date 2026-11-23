-- 리뷰 지적: simulation_job.twin_version_id 는 실제로는 버전 번호(FIN-I01 twinVersion)를
-- 담는데, simulation_run.twin_version_id(Financial 내부 PK, docs/api-spec/internal/financial.md
-- §twinVersionId/versionNo)와 같은 이름을 써서 두 컬럼의 의미가 다르다는 것을 가려 왔다.
-- 값과 로직은 그대로 두고 simulation_job 쪽 컬럼명만 실제 의미로 고친다.

ALTER TABLE simulation.simulation_job
  RENAME COLUMN twin_version_id TO twin_version_no;

DROP INDEX simulation.simulation_job_reevaluation_basis_uq;
ALTER TABLE simulation.simulation_job
  DROP CONSTRAINT simulation_job_reevaluation_basis_ck;

CREATE UNIQUE INDEX simulation_job_reevaluation_basis_uq
  ON simulation.simulation_job (business_id, scenario_version_id, twin_version_no, engine_version)
  WHERE job_type = 'REEVALUATION';

ALTER TABLE simulation.simulation_job
  ADD CONSTRAINT simulation_job_reevaluation_basis_ck
    CHECK (job_type <> 'REEVALUATION'
      OR (scenario_version_id IS NOT NULL AND twin_version_no IS NOT NULL AND engine_version IS NOT NULL));

COMMENT ON COLUMN simulation.simulation_job.twin_version_no IS
  'BR-020 접수 시 고정한 Twin 버전 번호(FIN-I01 twinVersion) — Financial 내부 PK 가 아니다. 실행 중 갱신돼도 이 번호로 완료한다. 재시도는 원본 값을 복사';
