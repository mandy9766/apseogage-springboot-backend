-- S15P21A308-355 / INF-006-3, FR-JOB-005: retries preserve the original basis
-- in a new Job. Keep canonical intake unique; retry keys remain protected by
-- the existing business/operation/idempotency constraint.
DROP INDEX simulation.simulation_job_reevaluation_basis_uq;
CREATE UNIQUE INDEX simulation_job_reevaluation_basis_uq
    ON simulation.simulation_job (business_id, scenario_version_id, twin_version_no, engine_version)
    WHERE job_type = 'REEVALUATION' AND retry_of_job_id IS NULL;
