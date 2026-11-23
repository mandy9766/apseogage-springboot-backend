-- ─────────────────────────────────────────────────────────────
-- 사업장 단위 소유 확인 상한 집계용 인덱스 (BE-004 · OI-017)
--
-- 왜 필요한가
--   OI-017 은 1원 인증 시도 제한을 계좌 단위 + 사업장 단위 **양쪽**에 걸라고 요구한다.
--   계좌 단위는 account_verification.attempt_count 로 행 안에서 세지만, 사업장 단위는
--   계좌를 바꿔가며 시도하는 경로를 잡아야 해서 **여러 행을 가로질러** 세야 한다.
--
--   그 집계가 DS-07·DS-08 의 매 요청마다 돈다 (요청 전 상한 검사 — 제공자를 부르고
--   나서 막으면 1원 입금이 이미 나가 있고 되돌릴 수단이 없다). 인덱스가 없으면
--   account_verification 이 쌓일수록 모든 소유 확인 요청이 함께 느려진다.
--
--   Redis 캐시가 앞에 있지만 판정 근거는 DB 다 (OI-017 권장안 A + C). Redis 가 비면
--   이 쿼리로 복원하므로 "캐시가 있으니 느려도 된다" 가 성립하지 않는다.
--
-- 집계 쿼리 (AccountVerificationRepository.loadQuota)
--   SELECT count(*), coalesce(sum(attempt_count), 0)
--     FROM financial.account_verification
--    WHERE business_id = ? AND requested_at > ?
--
--   컬럼 순서가 (business_id, requested_at) 인 이유 — business_id 는 등치 조건이고
--   requested_at 은 범위 조건이다. 범위 컬럼을 앞에 두면 등치 조건이 인덱스 탐색에
--   쓰이지 못한다.
--
-- 범위
--   인덱스 하나만 담는다. 동시 요청 차단은 Redis 락으로 하므로 DDL 변경이 없고,
--   financial_account.opened_at(OI-029)은 여기 넣지 않는다 — 미루기로 한 결정이다.
--
-- 번호가 V4 인 이유 — 이 작업을 시작할 때 V2 였는데, rebase 해 보니 Develop 에
--   V2__recurring_pattern_classification.sql 과 V3__recurring_pattern_review_storage.sql
--   이 먼저 들어와 있었다. 같은 번호를 두 파일이 가지면 Flyway 가 기동을 거부한다.
--
-- ⚠ 이미 기동 중인 로컬 DB 는 이 파일이 추가되면 V4 를 자동 적용한다.
--   V1 을 고친 것이 아니므로 checksum 충돌은 없고 볼륨을 지울 필요도 없다.
-- ─────────────────────────────────────────────────────────────

CREATE INDEX account_verification_quota_idx
    ON financial.account_verification (business_id, requested_at);

COMMENT ON INDEX financial.account_verification_quota_idx IS
    'OI-017 사업장 단위 시도 상한 집계. DS-07/DS-08 이 요청마다 읽는다';
