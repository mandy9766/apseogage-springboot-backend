-- V7의 소스별 수집 lease가 서로 다른 파일의 IMPORT까지 차단했다.
-- 원본 I/O는 트랜잭션 밖에서 병렬로 수행하고, 저장은 기존 사업장 잠금 아래 재검사한다.
-- 수집 Job 및 파일 식별자가 없는 과거 IMPORT는 기존 소스 제한을 그대로 유지한다.
-- 적용된 V7을 수정하지 않는다. 인덱스 교체는 Flyway의 같은 PostgreSQL 트랜잭션이다.
DROP INDEX financial.sync_job_one_running_per_source_uq;

CREATE UNIQUE INDEX sync_job_one_running_per_source_uq
    ON financial.sync_job (data_source_id)
    WHERE status = 'RUNNING'
      AND (job_type <> 'IMPORT' OR import_file_id IS NULL);

-- 같은 파일의 중복 실행/재시도는 다른 소스로 잘못 참조해도 파일 단위로 막는다.
-- 완료/실패 이력은 보존되며 FAILED 부모 이후의 정상 재시도는 허용한다.
CREATE UNIQUE INDEX sync_job_one_running_per_import_uq
    ON financial.sync_job (import_file_id)
    WHERE status = 'RUNNING' AND job_type = 'IMPORT' AND import_file_id IS NOT NULL;
