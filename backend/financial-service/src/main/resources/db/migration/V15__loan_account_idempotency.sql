-- ─────────────────────────────────────────────────────────────
-- 부채 계정 컬럼의 뜻을 DDL 에 남긴다 (BE-006 · FR-DATA-020)
--
-- ── 유니크를 더하지 않는다 ──────────────────────────────────
--
-- 처음에는 여기에 부분 유니크를 만들려고 했다. loan_account 의 CREATE TABLE 블록에
-- PK 말고 제약이 없어서 "재수집 멱등을 막을 유니크가 없다" 고 판단했다.
--
-- 틀렸다. V1 은 제약을 테이블 정의와 떨어진 자리에 모아 두고, 635행에 이미 있다.
--
--   ALTER TABLE financial.loan_account
--     ADD CONSTRAINT loan_account_external_loan_uq UNIQUE (data_source_id, external_loan_id);
--
-- 축도 같다. financial_account_external_account_uq 와 같은 방식이고 같은 줄 근처에 있다.
-- 부분 유니크를 따로 만들면 같은 컬럼 쌍에 인덱스가 둘이 되어 쓰기 비용만 늘고 얻는 것이
-- 없다 — PostgreSQL 은 일반 UNIQUE 에서도 NULL 을 서로 다른 값으로 보므로
-- WHERE external_loan_id IS NOT NULL 을 붙인 것과 강제 범위가 같다.
--
-- 그래서 이 파일은 컬럼 주석만 남긴다. 재수집 멱등은 V1 의 제약이 이미 막고,
-- LoanAccountCollectionRepository 의 ON CONFLICT 가 그 제약을 대상으로 삼는다.
--
-- ── 식별자가 없는 대출은 막지 못한다 ────────────────────────
--
-- external_loan_id 가 NULL 인 행은 그 제약에 걸리지 않아 재수집마다 늘어난다.
-- 부분 유니크를 만들었어도 마찬가지였다 — 원인은 인덱스 형태가 아니라 NULL 의 의미다.
-- 지금은 두 어댑터(SSAFY·Mock)가 다 값을 채워 드러나지 않는다. OI-061 에 등록했다.

COMMENT ON COLUMN financial.loan_account.outstanding_balance IS
	'부채 잔액. 원 단위 정수. 마이너스통장은 한도가 아니라 사용액이다 (field-mapping 5.2). 현금과 상계하지 않는다 (BR-031)';

COMMENT ON COLUMN financial.loan_account.store_id IS
	'논리 FK -> core.STORE. 대출의 매장 귀속을 정한 문서가 없어 BE-006 이 NULL(사업자 공용)을 임의 기본값으로 둔다. DS-02 가 LOAN 연결에서 매장을 받지 않는다 (OI-059)';

COMMENT ON COLUMN financial.loan_account.last_synced_at IS
	'이 대출 정보를 제공자에게서 조회한 시각. 늦게 도착한 옛 조회가 최신 값을 덮지 않게 하는 단조 증가 기준이다';

COMMENT ON CONSTRAINT loan_account_external_loan_uq ON financial.loan_account IS
	'같은 소스의 같은 대출은 한 행이다. 재수집 멱등을 DB 가 막는다 (V1 정의, BE-006 이 쓴다). external_loan_id 가 NULL 이면 막지 못한다 (OI-061)';
