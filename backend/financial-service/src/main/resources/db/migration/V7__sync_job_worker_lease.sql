-- ─────────────────────────────────────────────────────────────
-- sync_job 워커 실행 (SYNC-01 · BE-004-2)
--
-- SYNC-01 은 비동기 Job 이고 실행 방식은 @Scheduled 폴링 + 조건부 UPDATE 리스다.
-- V1 의 sync_job 은 "접수" 에 필요한 컬럼은 갖췄지만 "실행" 에 필요한 것이 없다.
-- simulation_job 이 V4·V6 에서 같은 이유로 추가한 것과 동형이고, 값·이름도 맞춘다.
--
--   M1  worker_id / attempt_no / lease_expires_at   워커 lease
--   M2  사업장이 아니라 소스당 RUNNING 하나          동시 수집 차단
--   M3  progress_percent 를 NULL 허용                추정 백분율을 만들지 않는다
--
-- 취소(cancel_requested_at·cancelled_at)는 넣지 않는다 — JOB-04 는 이번 범위가 아니고,
-- 쓰지 않을 컬럼을 미리 만들면 그게 계약인 줄 알고 참조하는 코드가 생긴다.
--
-- V1 은 적용된 파일이라 고치지 않는다.
--
-- 번호를 두 번 밀었다. V5 는 BE-008(settlement_assumptions), V6 은 BE-009(delivery_statement_import)가
-- 먼저 Develop 에 들어왔다. 같은 번호에 다른 파일이면 이미 적용한 DB 가 checksum 불일치로 기동을 거부한다.
--
-- 순서 의존은 없다. BE-008 은 새 테이블만 만들고, BE-009 는 같은 sync_job 을 건드리지만
-- 더하는 컬럼이 다르다 (import_file_id·import_event_id·retried_from_job_id vs
-- worker_id·attempt_no·lease_expires_at). 서로 겹치지 않는 ADD COLUMN 은 순서와 무관하다.
--
-- ── 인덱스 이름 규칙: {table}_{purpose}_{kind} 접미 ───────────
--
-- financial 스키마에 두 형식이 섞여 있다.
--   접미  V1 outbox_pending_idx · V4 account_verification_quota_idx
--   접두  V2 ix_recurring_pattern_store_status  (1건뿐)
--
-- 접미로 통일한다. 근거는 셋이다.
--   1. 정본인 V1 baseline 이 접미를 쓴다
--   2. _uq(5건)·_ck(전부)가 이미 100% 접미다. 접미로 가면 한 형식으로 통일된다
--   3. ix_ 접두는 simulation 스키마 관행이고 financial 에 한 번 섞여 들어온 것이다
-- V2 의 기존 이름은 바꾸지 않는다 — 적용된 Migration 을 고치지 않는다는 규칙이 우선이고,
-- 이름 하나를 맞추려고 인덱스를 drop/create 하는 것은 얻는 것보다 위험이 크다.
-- ─────────────────────────────────────────────────────────────

-- ── M1. 워커 lease ───────────────────────────────────────────
--
-- 워커가 죽으면 Job 은 RUNNING 인 채로 남는다. lease 가 없으면 그 Job 을 회수할 수단이
-- 없고, 되살아난 이전 워커가 늦게 쓰는 결과를 거부할 수단도 없다.
--
-- attempt_no 를 retry_count 로 대신하지 않는다. 그 컬럼은 "재시도 횟수" 라는 제 뜻이 있고,
-- lease 용도로 겹쳐 쓰면 나중에 진짜 재시도 횟수가 필요해질 때 한 컬럼에 두 의미가 섞인다.
-- 그때 나누는 비용이 지금 컬럼 셋을 더하는 비용보다 크다.
--
-- 기존 행이 있을 수 있으므로 attempt_no 는 DEFAULT 0 으로 붙인다.
-- 전환 전 행은 실행된 적이 없거나 이미 종료된 것이라 0 이 사실과 맞는 값이다.
ALTER TABLE financial.sync_job
    ADD COLUMN worker_id        VARCHAR(100) NULL,
    ADD COLUMN attempt_no       INT          NOT NULL DEFAULT 0,
    ADD COLUMN lease_expires_at TIMESTAMPTZ  NULL;

COMMENT ON COLUMN financial.sync_job.worker_id IS
    '현재 실행 시도를 잡은 워커. 관측과 이전 워커 쓰기 거부에 쓴다';
COMMENT ON COLUMN financial.sync_job.attempt_no IS
    '실행 시도 번호. lease 만료 복구 뒤 이전 워커의 결과·heartbeat 를 거부하는 기준이다. retry_count(재시도 횟수)와 다른 값이다';
COMMENT ON COLUMN financial.sync_job.lease_expires_at IS
    '실행 lease 만료 시각. heartbeat 가 연장하고, 지나면 복구 대상이다';

-- 만료 lease 복구 스캔용. RUNNING 은 소수이므로 부분 인덱스로 충분하다.
CREATE INDEX sync_job_lease_recovery_idx
    ON financial.sync_job (lease_expires_at)
    WHERE status = 'RUNNING';

-- ── M2. 소스당 RUNNING 하나 ──────────────────────────────────
--
-- "조회해서 RUNNING 이 없으면 선점" 은 두 워커가 동시에 통과한다. NOT EXISTS 는
-- 경합의 심판이 못 된다 — DB 제약이 심판이어야 한다.
--
-- 막지 않으면 같은 소스를 두 Job 이 동시에 수집한다. source_record 의 유니크가 중복 행은
-- 막지만 created_count·duplicate_count 가 뒤섞이고, 무엇보다 두 Job 이
-- data_source.collection_end_at 을 서로 다른 값으로 전진시킨다. 늦게 쓴 쪽이 이기면
-- 빠진 구간이 생기고 그 사실은 아무 데도 남지 않는다.
--
-- 범위가 business_id 가 아니라 data_source_id 인 이유: 한 사업장의 계좌와 POS 는
-- 동시에 수집해도 서로 건드리는 행이 없다. 사업장 단위로 묶으면 소스가 늘수록
-- 최초 수집이 직렬화돼 느려질 뿐이다.
-- 계약의 409 SYNC_ALREADY_RUNNING(사업장 단위)은 접수 시점에 application 이 판정한다 —
-- 이 제약은 그 판정이 경합에서 새어도 데이터가 깨지지 않게 하는 마지막 방어선이다.
--
-- 부분 UNIQUE 라 종료된 Job 은 얼마든지 쌓인다.
CREATE UNIQUE INDEX sync_job_one_running_per_source_uq
    ON financial.sync_job (data_source_id)
    WHERE status = 'RUNNING';

-- ── M3. progress_percent 를 NULL 허용으로 ────────────────────
--
-- V1 은 INT NOT NULL 이었다. 계약(JOB-01)은 "추정 백분율을 만들지 않는다" 이므로
-- 전체 건수를 모르는 단계에서는 넣을 값이 없다. NOT NULL 이면 0 을 넣어야 하고
-- 화면은 그것을 "0% 진행 중" 으로 읽는다 — 모른다는 것과 아무것도 못 했다는 것은 다르다.
--
-- simulation_job 도 V6 에서 같은 이유로 같은 완화를 했다 (OQ-018).
--
-- sync_job_progress_ck (BETWEEN 0 AND 100) 는 그대로 둔다. CHECK 는 NULL 에 대해
-- NULL 로 평가돼 통과하므로, 값이 있을 때의 범위 검사만 남고 의도와 맞는다.
ALTER TABLE financial.sync_job
    ALTER COLUMN progress_percent DROP NOT NULL;

COMMENT ON COLUMN financial.sync_job.progress_percent IS
    '같은 단위의 전체 수를 알 때만 채운다. 모르면 NULL. 추정 백분율을 만들지 않는다 (JOB-01)';
