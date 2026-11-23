-- ─────────────────────────────────────────────────────────────
-- 매장 없는 사업장도 Twin 을 갖는다 (BE-018 · OI-040)
--
-- V1 은 financial_twin.store_id 를 NOT NULL 로 두고 UNIQUE(store_id) 를 걸었다.
-- 기획서 §77 "Store 1:1 Financial Twin" 을 그대로 옮긴 것이다.
--
-- 그런데 같은 스키마의 다른 테이블은 반대로 설계돼 있다.
--
--   financial_account.store_id  NULL 허용  — "사업자 공용" 이 정상 상태다
--   data_source.store_id        NULL 허용
--   source_record.store_id      NULL 허용
--   cash_flow_event.store_id    NULL 허용
--
-- 계좌만 연결하고 매장을 만들지 않은 사용자가 실제로 있다. 그 사업장은 현금흐름은
-- 쌓이는데 Twin 을 만들 수 없다 — store_id 에 넣을 값이 없기 때문이다.
-- Twin 이 없으면 FIN-I01~I04 가 전부 "아직 준비되지 않았다" 를 반환하고 Simulation 이
-- 시작조차 못 한다. 데이터가 있는데 분석이 막히는 자리라 여기를 푼다.
--
-- ── 유니크를 같이 바꾸지 않으면 뚫린다 ─────────────────────
--
-- NOT NULL 만 풀고 UNIQUE(store_id) 를 두면 PostgreSQL 이 NULL 을 서로 다른 값으로
-- 보므로 한 사업장에 공용 Twin 이 여러 개 생기는 것을 못 막는다. 그러면 FIN-I04 의
-- "최신 버전" 조회가 어느 Twin 의 버전인지 알 수 없어진다.
--
-- 부분 유니크 둘로 나눈다.
--
--   store_id IS NOT NULL  → (store_id)     매장당 Twin 하나. 기획서 §77 그대로다
--   store_id IS NULL      → (business_id)  사업장당 공용 Twin 하나
--
-- BE-004-2 의 sync_job_one_running_per_source_uq 와 같은 방식이다. 두 인덱스의 WHERE 가
-- 서로 배타적이라 한 행은 반드시 한쪽에만 속한다.
--
-- 기획서 §77 은 그대로 지켜진다. 매장이 있으면 매장당 하나이고, 바뀐 것은 "매장이 없어도
-- 된다" 뿐이다.
--
-- ── 이름 ────────────────────────────────────────────────────
--
-- 기존 제약 이름을 그대로 쓴다. 제약(CONSTRAINT)에서 인덱스로 바뀌지만 이름이 같아야
-- 이 유니크를 참조하는 코드와 V1 주석을 한 번에 찾을 수 있다.
--
-- ── 기존 행 ─────────────────────────────────────────────────
--
-- 승급이 실패할 수 있는 데이터가 없다. 지금까지 store_id 가 NOT NULL 이었으므로 모든
-- 기존 행이 첫 번째 인덱스에만 속하고, 그 인덱스는 기존 UNIQUE(store_id) 와 같은 범위다.
-- 두 번째 인덱스는 아직 대상 행이 없다.

ALTER TABLE financial.financial_twin ALTER COLUMN store_id DROP NOT NULL;

ALTER TABLE financial.financial_twin DROP CONSTRAINT financial_twin_store_uq;

CREATE UNIQUE INDEX financial_twin_store_uq
	ON financial.financial_twin (store_id)
	WHERE store_id IS NOT NULL;

CREATE UNIQUE INDEX financial_twin_business_uq
	ON financial.financial_twin (business_id)
	WHERE store_id IS NULL;

COMMENT ON INDEX financial.financial_twin_store_uq IS
	'기획서 §77 매장당 Twin 하나. 매장 귀속 Twin 만 대상이다 (OI-040)';

COMMENT ON INDEX financial.financial_twin_business_uq IS
	'매장 없는 사업장의 공용 Twin 하나 (OI-040). financial_account·data_source 가 store_id NULL 을 정상 상태로 두는 것과 맞춘다';

COMMENT ON COLUMN financial.financial_twin.store_id IS
	'논리 FK -> core.STORE. 매장 귀속이면 채우고 사업자 공용이면 NULL (OI-040). 기획서 §77 매장당 Twin 하나는 financial_twin_store_uq 가 지킨다';
