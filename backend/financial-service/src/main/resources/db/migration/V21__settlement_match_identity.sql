-- ─────────────────────────────────────────────────────────────
-- 대사 링크의 멱등과 공개 식별자 (BE-016 · FR-REC-003·005·007)
--
-- settlement_match 는 V1(190행) 이후 아무도 손대지 않았다. 제약이 셋뿐이다 —
-- PK 하나와 FK 둘. BE-016 이 이 테이블의 첫 writer 라 여기서 둘을 더한다.
--
-- ── 1. 유니크 — 멱등은 DB 가 막는다 ─────────────────────────
--
-- 스윕이 두 번 돌면 같은 (예정, 입금) 쌍이 두 행이 된다. 코드로만 막으면 두 인스턴스가
-- 동시에 돌 때 샌다. 이 프로젝트가 계속 지켜 온 규칙이다 —
-- source_record_external_record_uq(V1) · cash_flow_event_source_record_uq(V9) ·
-- settlement_expectation_cash_flow_event_uq(V11) 가 같은 자리에 있다.
--
-- 축을 (settlement_expectation_id, actual_cash_flow_event_id) 로 잡는다.
--
-- 예정 한 건만으로 잡지 않은 이유는 분할 입금 때문이다. set.md SET-03 의 reason 예시가
-- "배달 정산 분할 입금" 이라 계약이 한 예정에 입금 여럿을 전제한다. 판정 규칙이 아직
-- 없어 BE-016 은 PARTIAL 을 만들지 않지만(OI-067), 규칙이 정해질 때 이 유니크를 다시
-- 바꾸지 않아도 되게 둔다.
--
-- 입금 한 건만으로도 잡지 않는다. "동일 입금의 중복 매칭 차단" 은 BE-017 의 수동 연결
-- 규칙이고(티켓 문장), 자동 매칭이 미리 못 박을 것이 아니다. 좁히는 것은 나중에 할 수
-- 있지만 넓히는 것은 기존 행을 지워야 한다.
--
-- ── 2. public_id — 내부 PK 를 응답에 내지 않는다 ────────────
--
-- set.md SET-02 가 reconciliationId 를, SET-03 이 rcn_01JE9 를 응답으로 낸다.
-- 그 값을 담을 컬럼이 없었다.
--
-- BE-016 이 첫 writer 라 여기서 안 채우면 BE-017 이 기존 행을 backfill 해야 한다.
-- 이 프로젝트는 V13·V14·V16·V17·V19·V20 에서 전부 backfill 을 피해 왔다 — 값이 없는
-- 과거를 지어내지 않는 것과 같은 규칙이고, 여기서는 아예 과거가 없으므로 지금 넣는 것이
-- 가장 싸다.
--
-- NOT NULL 로 건다. 기존 행이 0건이라 채울 것이 없고, 이 값은 적재 시점에 발급되므로
-- NULL 인 행이 생길 경로가 없다. settlement_expectation.public_id 도 V1 에서 NOT NULL
-- 이다.
--
-- 접두어는 rcn_ 다 (PublicId.Prefix.RECONCILIATION). common.md 의 레지스트리 규칙에 따라
-- 5개 서비스 복제본에 함께 등록한다.
--
-- ── CHECK 을 걸지 않는다 ────────────────────────────────────
--
-- match_method(AUTO/MANUAL) 와 match_status(MATCHED/PARTIAL/UNMATCHED/DELAYED/
-- AMOUNT_MISMATCH) 는 값 도메인이다. 이 프로젝트는 값 도메인에 CHECK 를 두지 않는다
-- (OQ-046 결정, BE-044 의 V18 선례). 쓰기 경로가 하나라 코드로 고정된다.

ALTER TABLE financial.settlement_match
	ADD COLUMN public_id VARCHAR(40);

-- 기존 행이 0건이므로 backfill 없이 바로 NOT NULL 로 조인다.
ALTER TABLE financial.settlement_match
	ALTER COLUMN public_id SET NOT NULL;

ALTER TABLE financial.settlement_match
	ADD CONSTRAINT settlement_match_public_id_uq UNIQUE (public_id);

CREATE UNIQUE INDEX settlement_match_expectation_event_uq
	ON financial.settlement_match (settlement_expectation_id, actual_cash_flow_event_id);

COMMENT ON COLUMN financial.settlement_match.public_id IS
	'API 공개 식별자 (rcn_ULID). set.md SET-02 reconciliationId · SET-03 응답. 내부 PK 는 노출하지 않는다';

COMMENT ON INDEX financial.settlement_match_expectation_event_uq IS
	'BE-016: 같은 (정산 예정, 실제 입금) 쌍을 두 번 연결하지 않는다. 스윕 재실행이 행을 늘리지 않는다. 한 예정에 입금 여럿(PARTIAL)은 이 축으로 허용되지만 판정 규칙이 없어 아직 만들지 않는다 (OI-067)';

-- ── 판정 축과 저장 축이 다르다 ──────────────────────────────
--
-- V1 주석이 settlement_lag_days 를 "POS 발생 시점과 계좌 입금 시점" 으로 못 박아 뒀다.
-- 그런데 BE-016 이 자동 확정을 판정할 때 보는 것은 "예정일과 실제 입금일" 의 차이다.
-- 승인 지연일이 이미 POS→예정일을 담고 있어 두 축이 다르다.
--
-- 헷갈리기 쉬운 자리라 컬럼 주석에 둘을 같이 적는다. 코드 쪽은
-- SettlementMatchRule.lagDelta 와 settlementLagDays 가 같은 것을 나눠 적는다.

COMMENT ON COLUMN financial.settlement_match.settlement_lag_days IS
	'FR-REC-004 정산 시차. FR-REC-007 POS 발생 시점과 계좌 입금 시점의 2~3일 차이를 허용하되 원본 시점은 보존한다. BE-016: 저장 값은 (실제 입금일 - settlement_expectation.sales_date) 다. 자동 확정 판정에 쓰는 축은 (실제 입금일 - 예정일) 이고 서로 다르다';

COMMENT ON COLUMN financial.settlement_match.confidence IS
	'FR-REC-003 일치 점수 (set.md SET-02 score, 0.0~1.0). BE-016: 0.5*금액점수 + 0.5*시차점수. 가중치는 임의 기본값이고 계약에 근거가 없다 (OI-067). 판정에는 쓰지 않는다 - 자동 확정은 금액 차이 0 과 시차 1일 이내로만 한다';
