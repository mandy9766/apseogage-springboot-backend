-- ─────────────────────────────────────────────────────────────
-- POS 원본 1건이 이벤트 2건이 된다 (BE-015 · FR-REC-001)
--
-- V9 의 cash_flow_event_source_record_uq 는 "원본 1건 = 이벤트 1건" 을 막았다.
-- 그 주석이 이렇게 적었다 —
--
--   BE-015 가 다루는 세 이벤트(POS 매출 · 정산 예정 · 실제 입금)는 서로 다른 원본에서
--   오므로 이 유니크에 걸리지 않는다.
--
-- 그 전제가 틀렸다. 정산 예정이 정산 파일 원본에서 온다고 봤는데, BE-008 이 승인받은
-- 방식(field-mapping §9.1)은 파일 없이 POS 매출 + 사용자 승인 가정으로 계산한다.
-- 정산 예정 전용 source_record 가 없다. POS 원본 하나가
--
--   POS_SALE   — OBSERVED, affects_cash_balance = false (BR-001, BE-013)
--   SETTLEMENT — EXPECTED, affects_cash_balance = true  (BR-002, 이 작업)
--
-- 둘을 갖는다. OI-054 가 예고한 "구분 컬럼(event_type 등)을 유니크에 더해야 한다" 가
-- 바로 이 경우다.
--
-- ── 왜 event_type 인가 ──────────────────────────────────────
--
-- 한 원본에서 갈리는 이벤트를 무엇이 구분하는지가 곧 유니크의 축이다. 같은 POS 원본의
-- 두 이벤트는 flow_status 도 affects_cash_balance 도 다르지만, 그 둘은 event_type 에
-- 따라오는 값이다. 사건의 종류가 먼저다.
--
-- direction 을 넣지 않은 이유는 한 종류가 방향으로 갈리는 소스가 없기 때문이다.
-- 계좌 거래는 입금·출금을 direction 한 값으로 표현하고 쪼개지 않는다.
--
-- ── 여전히 막는 것 ──────────────────────────────────────────
--
-- 재처리 멱등은 그대로다. 같은 원본의 같은 종류는 두 번 들어가지 않는다.
-- 느슨해진 것은 "종류가 다르면 허용" 뿐이고, 그 허용 범위는 이 파일이 명시한다.
--
-- 부분 유니크(WHERE source_record_id IS NOT NULL)는 유지한다. 원본 없이 만들어지는
-- 이벤트(BE-011 예정 수입·지출, 시나리오)를 제외한다는 의도가 인덱스에 남아야 한다.
--
-- ── 적용 순서 ───────────────────────────────────────────────
--
-- 이름을 그대로 쓴다. 기존 인덱스를 지우고 같은 이름으로 다시 만든다. 이름이 바뀌면
-- 이 인덱스를 참조하는 ON CONFLICT 구문과 V9 주석을 동시에 찾아야 한다.
-- Flyway 의 같은 PostgreSQL 트랜잭션 안이라 중간 상태가 보이지 않는다.
--
-- 기존 행은 건드리지 않는다. 지금까지는 원본당 이벤트가 하나뿐이므로 새 유니크가
-- 더 느슨하고, 승급이 실패할 수 있는 데이터가 없다.

DROP INDEX financial.cash_flow_event_source_record_uq;

CREATE UNIQUE INDEX cash_flow_event_source_record_uq
	ON financial.cash_flow_event (source_record_id, event_type)
	WHERE source_record_id IS NOT NULL;

COMMENT ON INDEX financial.cash_flow_event_source_record_uq IS
	'FR-NORM-001 재처리 멱등 + FR-REC-001 분리 저장. 원본 1건이 종류별로 이벤트 1건이다. POS 원본은 POS_SALE 과 SETTLEMENT 둘을 갖는다. 원본 없는 이벤트(BE-011, 시나리오)는 제외';

-- ─────────────────────────────────────────────────────────────
-- 정산 예정 1건 = 예정 이벤트 1건 (FR-REC-002)
--
-- settlement_expectation.cash_flow_event_id 는 V1 에서 NOT NULL 이고 FK 도 있지만
-- 유니크가 없다. 같은 예정 이벤트에 정산 예정 행이 둘 붙을 수 있다.
--
-- field-mapping §8.1 이 "정산 예정 1건마다 cash_flow_event 1행" 이라고 적는다. 1:1 이
-- 계약이면 코드 규율이 아니라 DB 가 막아야 한다 — 이벤트 적재는 ON CONFLICT DO NOTHING
-- 이라 재실행이 정상 경로인데, 그때 정산 예정만 또 들어가면 안 된다.

CREATE UNIQUE INDEX settlement_expectation_cash_flow_event_uq
	ON financial.settlement_expectation (cash_flow_event_id);

COMMENT ON INDEX financial.settlement_expectation_cash_flow_event_uq IS
	'field-mapping §8.1 정산 예정 1건 = 예정 cash_flow_event 1행. 스윕 재실행이 행을 늘리지 않는다';
