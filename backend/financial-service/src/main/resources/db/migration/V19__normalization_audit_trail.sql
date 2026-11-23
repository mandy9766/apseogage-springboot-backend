-- ─────────────────────────────────────────────────────────────
-- 감사 축을 Twin 버전에 고정한다 (BE-014 · FR-NORM-001·008·011 · FR-TWIN-004)
--
-- BE-018 이 financial_twin_cash_flow 에 현금흐름을 복사했고 BE-019(V14)가 source_type 을
-- 더했다. 복사되는 것은 계산에 쓰는 값이다 — 금액·방향·상태·분류·시각·현금 여부.
--
-- 복사되지 않는 것이 감사 축이다.
--
--   source_record_id           원본으로 가는 길
--   classification_source      그 시점의 분류 출처
--   classification_confidence  그 시점의 추정 신뢰도
--   user_confirmed             그 시점에 사용자가 확정했는가
--
-- 지금은 과거 버전에서 이 넷을 물으면 살아 있는 cash_flow_event 를 봐야 한다. 그런데
-- 분류는 TX-02 로 바뀐다. category 는 얼려져 있어 계산은 안전하지만 "이 버전을 만들 때
-- 그 값이 사용자 확정이었나 추정이었나" 는 답할 수 없다.
--
-- 티켓 이름이 감사 추적이고 완료 기준이 "과거 실행의 입력 Snapshot이 유지된다" 다.
-- 계산값만 유지되고 근거가 유지되지 않으면 그 문장의 절반만 참이다.
--
-- ── BE-019 소유 테이블인데 여기서 고치는 이유 ────────────────
--
-- BE-019(S15P21A308-267)는 머지됐다. 그 티켓으로는 더 넣을 수 없다. BE-006 이 같은
-- 상황에서 debt_snapshot 을 V16 으로 더한 것과 같다 — 같은 테이블, 같은 원칙,
-- 사용자 승인을 받고 넣는다.
--
-- ── BE-019 의 패턴을 그대로 따른다 ──────────────────────────
--
--   V14: ALTER TABLE financial_twin_cash_flow ADD COLUMN source_type VARCHAR(30);
--        COMMENT ... IS 'BE-019: 생성 당시 원본 출처 유형. 과거 조회에서 현재 원본을 참조하지 않음';
--
-- 같은 테이블에 같은 방식으로 붙인다. NOT NULL 을 걸지 않는 것도 같다 — 기존 행에 넣을
-- 값이 없고, DEFAULT 로 채우면 근거 없는 값을 지어내는 것이 된다 (G1).
--
-- ── 기존 버전 ───────────────────────────────────────────────
--
-- NULL 로 남는다. backfill 하지 않는다. 지금 cash_flow_event 를 읽어 채우면 "그 버전을
-- 만들 때의 값" 이 아니라 "오늘의 값" 이 과거 버전에 들어간다. 그것은 감사 추적이 막아야
-- 하는 바로 그 일이다.
--
-- V13(BE-019 반복비)·V14(BE-019 계좌 잔액)·V16(BE-006 부채)이 전부 같은 방식이다.
-- TX-10 은 이 값이 NULL 인 스냅샷에서 해당 키를 내지 않는다.
--
-- ── source_record_id 가 필요한 이유 ─────────────────────────
--
-- 나머지 셋과 성격이 다르다. 분류 출처·신뢰도·확정 여부는 시간이 지나면 바뀌는 값이라
-- 얼려야 하지만, 이벤트와 원본의 연결은 바뀌지 않는다 (V11 유니크가 1:1 을 보장한다).
--
-- 그래도 필요하다. 스냅샷 행에서 원본까지 가는 데 살아 있는 cash_flow_event 를 거쳐야 하면,
-- 그 이벤트가 지워진 뒤(사용자 등록 예정의 TX-09 삭제 같은 경우) 길이 끊긴다. 스냅샷은
-- 자기 안에서 답할 수 있어야 한다. account_balance_snapshot 이 내부 계좌 ID 를 담는 것과
-- 같은 판단이다.
--
-- 내부 PK 를 담지만 응답으로 나가지 않는다. TX-10 이 내는 것은 source_record 를 조인해
-- 얻은 external_record_id 와 data_source.public_id 다 (NFR-006).
--
-- 이 컬럼은 BE-020 의 V17 이 이미 만들었다. 아래에서 다시 만들지 않고 주석만 붙인다.

-- ── 넷 중 둘은 BE-020(V17)이 이미 넣었다 ───────────────────
--
-- 이 티켓이 필요로 하는 감사 축은 넷이다 — source_record_id · classification_source ·
-- classification_confidence · user_confirmed.
--
-- 그런데 V17(BE-020, S15P21A308-259)이 같은 테이블에 source_record_id 와 user_confirmed 를
-- 이미 더했고 copyCashFlows 가 e.source_record_id · e.user_confirmed 로 채운다.
-- 여기서 다시 ADD COLUMN 하면 column already exists 로 실패한다.
--
-- 그래서 이 마이그레이션은 남은 둘만 더한다. 채우는 코드도 그 둘만 SELECT 에 보탰다.
--
-- 두 컬럼의 뜻이 어긋나지 않는지 확인했다. V17 은 주석을 달지 않았지만 copyCashFlows 가
-- cash_flow_event 의 같은 이름 컬럼을 그대로 복사하므로 BE-014 가 의도한 값과 같다.
-- 아래 COMMENT 로 그 뜻을 문서에 남긴다 — 값을 바꾸지 않고 설명만 붙인다.

ALTER TABLE financial.financial_twin_cash_flow
	ADD COLUMN classification_source VARCHAR(20),
	ADD COLUMN classification_confidence DECIMAL(5, 4);

COMMENT ON COLUMN financial.financial_twin_cash_flow.classification_source IS
	'BE-014: 생성 당시 분류 출처. 이후 TX-02 로 바뀌어도 이 값은 그대로다. NULL은 미기록 구버전';
COMMENT ON COLUMN financial.financial_twin_cash_flow.classification_confidence IS
	'BE-014: 생성 당시 추정 신뢰도 (FR-NORM-011). 분류하지 않았으면 NULL이며 미기록 구버전도 NULL이다';

-- BE-020 이 만든 두 컬럼에 뜻을 적는다. 컬럼을 만들지도 값을 바꾸지도 않는다 —
-- TX-10 이 이 둘을 감사 축으로 읽으므로 그 용도가 스키마에 남아 있어야 한다.
COMMENT ON COLUMN financial.financial_twin_cash_flow.source_record_id IS
	'BE-020(V17)이 추가. BE-014: 생성 당시 원본 행이며 TX-10 의 감사 축이다. 과거 조회에서 현재 이벤트를 거치지 않는다. NULL은 미기록 구버전 또는 원본 없는 이벤트(BE-011)';
COMMENT ON COLUMN financial.financial_twin_cash_flow.user_confirmed IS
	'BE-020(V17)이 추가. BE-014: 생성 당시 사용자 확정 여부이며 TX-10 의 감사 축이다 (FR-NORM-008). NULL은 미기록 구버전';

-- ─────────────────────────────────────────────────────────────
-- record_status 의 FAILED 를 실제로 쓴다 (BE-014)
--
-- 값 집합은 V1 이 이미 정해 뒀고 바꾸지 않는다. 바뀌는 것은 그중 FAILED 를 쓰는 코드가
-- 생겼다는 사실과, 그 값이 무엇을 뜻하지 않는지다.
--
-- 티켓의 처리·권한·예외가 "변환 실패 원본은 오류 상태로 보존한다" 인데 지금까지
-- FAILED 로 쓰는 코드가 서비스 전체에 없었다. 실패 행은 RECEIVED 로 남고 사유는 로그에만
-- 있었다.
--
-- ── 다음 사람이 오해할 지점 ─────────────────────────────────
--
-- FAILED 를 보면 "재시도 대상에서 빠졌다" 로 읽기 쉽다. 아니다.
--
-- 미변환 판별 기준은 record_status 가 아니라 cash_flow_event 부재다 (OI-052,
-- PendingPosNormalizationReader). 스윕은 FAILED 행도 계속 집어가고, 다음에 성공하면
-- markNormalized 가 NORMALIZED 로 올린다. 그래서 그 UPDATE 의 조건이
-- record_status IN ('RECEIVED','FAILED') 다.
--
-- 상태값과 재시도 여부가 연결돼 있지 않다는 것을 주석에 남긴다. 컬럼만 보고 판단하는
-- 사람이 반대로 읽으면 "왜 실패 행이 계속 로그에 나오는가" 를 결함으로 오해한다.
--
-- ── 사유를 담지 않는다 ──────────────────────────────────────
--
-- source_record 에 failure_reason 컬럼을 더하는 것은 사유 형식을 계약으로 만드는 일이라
-- 이 티켓에서 결정하지 않는다. 사유는 로그에 남는다 (field-mapping §0.3).

COMMENT ON COLUMN financial.source_record.record_status IS
	'RECEIVED / NORMALIZED / DUPLICATE / UPDATED / CANCELED / REVERSED / AMOUNT_MISMATCH / FAILED - 기획서 §18 Reconciliation 판정. 임의 삭제하지 않고 보정 이력을 보존한다. BE-014: 변환기가 거부한 원본이 FAILED 다. 재시도를 멈추지 않는다 - 미변환 판별은 cash_flow_event 부재이고(OI-052) 다음에 성공하면 NORMALIZED 로 올라간다. 사유는 로그에만 있다';

-- ─────────────────────────────────────────────────────────────
-- event_metadata 에 변환 규칙의 판이 들어간다 (BE-014 · field-mapping §0.2)
--
-- 컬럼은 V1 에 있다. 바뀌는 것은 담기는 것이 원본 부가정보만이 아니라는 사실이다.
-- CashFlowEventWriter 가 normalizerId·mappingVersion 두 키를 언제나 찍는다.
--
-- 그래서 변환된 이벤트의 이 컬럼은 더 이상 NULL 이 아니다. BE-013 은 변환기가 줄 것이
-- 없으면 NULL 로 뒀는데, 그 규칙의 취지("{} 를 넣지 않는다")는 그대로다 — 이제 언제나
-- 넣을 값이 둘 있을 뿐이다.
--
-- 기존 행은 backfill 하지 않는다. 키가 없는 것이 "BE-014 이전에 변환됐다" 는 뜻이고,
-- TX-10 은 그 경우 transformation 을 통째로 내지 않는다.

COMMENT ON COLUMN financial.cash_flow_event.event_metadata IS
	'FR-DATA-006 POS 결제수단/취소/환불/주문수 등 원본 부가정보. BE-014: 변환 규칙의 판(normalizerId·mappingVersion)도 여기 있다 - field-mapping §0.2 가 키 이름의 정본. 키가 없으면 BE-014 이전에 변환된 행이다';
