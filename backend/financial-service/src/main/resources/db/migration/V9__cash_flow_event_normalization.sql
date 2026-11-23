-- ─────────────────────────────────────────────────────────────
-- 원본 1건 = 이벤트 1건 (BE-013 · FR-NORM-001)
--
-- cash_flow_event 테이블 자체는 V1 에 이미 있다. 컬럼도 제약도 다 있다.
-- 없는 것은 재처리 멱등을 막을 유니크 하나다 — source_record_id 에는 FK 와
-- 일반 인덱스(fk_lookup_73)만 있어서, 같은 원본을 두 번 변환하면 행이 둘 생긴다.
--
-- 완료 기준이 "재처리를 멱등하게 수행한다" 이므로 코드 규율이 아니라 DB 가 막는다.
-- 조회해서 없으면 INSERT 하는 방식은 쓰지 않는다 — 같은 원본이 동시에 두 번 들어오면
-- 두 조회가 모두 통과한다.
--
-- ── 왜 부분 유니크인가 ───────────────────────────────────────
--
-- source_record_id 는 NULL 을 허용한다. 사용자가 등록한 예정 수입·지출(BE-011)과
-- 시나리오 이벤트는 원본 행 없이 만들어진다.
--
-- PostgreSQL 은 NULL 을 서로 다른 값으로 보므로 일반 UNIQUE 로도 그 행들이 막히지는
-- 않는다. 그래도 WHERE 를 적는 이유는 의도를 인덱스에 남기기 위해서다 —
-- "원본이 있는 이벤트만 1:1 이다" 가 읽힌다. 인덱스 크기도 그만큼 작다.
--
-- ── 1:1 가정의 범위 ─────────────────────────────────────────
--
-- 계좌 거래는 원본 1건이 이벤트 1건이다 (NormalizedTransaction javadoc).
-- 입금·출금이 direction 한 값으로 표현되므로 쪼갤 이유가 없다.
--
-- BE-015 가 다루는 세 이벤트(POS 매출 · 정산 예정 · 실제 입금)는 서로 다른 원본에서
-- 오므로 이 유니크에 걸리지 않는다. 다만 정산 원본 하나가 예정과 실제로 갈리는 설계가
-- 나오면 구분 컬럼이 필요하다 (open-issues 에 등록).
--
-- ── 번호를 한 번 밀었다 ─────────────────────────────────────
--
-- V8 로 만들었는데 BE-012(S15P21A308-426, 거래 분류·규칙)의
-- V8__transaction_classification_and_rules.sql 이 먼저 Develop 에 들어왔다.
-- 같은 번호에 다른 파일이면 이미 적용한 DB 가 checksum 불일치로 기동을 거부한다.
--
-- 순서 의존은 없다. BE-012 의 V8 은 cash_flow_event 에 컬럼 넷(exclude_reason·memo·
-- owning_change_id·classification_version)과 인덱스 하나를 더하고, 이 파일은 기존 컬럼
-- source_record_id 위에 인덱스를 만든다. 서로 다른 객체라 순서와 무관하다.

-- ── 인덱스 이름 ─────────────────────────────────────────────
--
-- {table}_{purpose}_{kind} 접미. V7 에서 정한 규칙을 따른다.

CREATE UNIQUE INDEX cash_flow_event_source_record_uq
	ON financial.cash_flow_event (source_record_id)
	WHERE source_record_id IS NOT NULL;

COMMENT ON INDEX financial.cash_flow_event_source_record_uq IS
	'FR-NORM-001 재처리 멱등. 원본 1건이 이벤트 1건이다. 원본 없는 이벤트(BE-011 예정 수입·지출, 시나리오)는 제외';
