-- ─────────────────────────────────────────────────────────────
-- S15P21A308-237 (BE-012): 반복 후보 검토·확정 저장 보완
--
-- V2 는 분류 컬럼만 대조했다. REC-01 응답 전체와 REC-02 요청 본문을 다시
-- 대조하니 저장할 곳이 없는 필드가 남아 있었다 — 특히 REC-02 의 label 과
-- amount 보정은 컬럼이 없으면 사용자 수정이 200 을 받고 사라진다.
--
-- 증분만 넣는다. V1·V2 는 고치지 않는다 — 적용된 파일을 고치면 checksum
-- 불일치로 전 서비스가 기동을 거부한다.
--
-- Spec: docs/specs/2026-09-10-recurring-candidate-storage-and-review-api.md
--       §DB 영향 · §결정 기록 (2026-09-10)
-- ─────────────────────────────────────────────────────────────


-- ① 탐지가 계산해 놓고 버리던 값 (FR-NORM-004, FR-NORM-005, FR-NORM-013)
--
-- amount_variance 는 MIXED_AMOUNTS 판정의 근거 숫자다. 판정 결과(review_reason)
-- 만 남기고 근거 숫자를 버리면 사용자가 "왜 섞였다는 건가" 를 검산할 수 없다.
--
-- last_occurred_on 은 WEEKLY 의 다음 발생일을 계산하는 시작점이다. 다음 발생일
-- 자체는 저장하지 않는다 — 저장하면 재탐지 전까지 과거 날짜가 그대로 남는다.
ALTER TABLE financial.recurring_pattern
  ADD COLUMN amount_variance BIGINT NULL,
  ADD COLUMN last_occurred_on DATE NULL;


-- ② 급여성 반복 수취인 수 (FR-NORM-007)
--
-- 직원 수가 아니다. "같은 날 여러 수취인에게 정액이 나간다" 를 셀 뿐이다.
-- NULL 은 "여러 수취인 묶음으로 산출되지 않았다" 이며 급여가 없다는 뜻이 아니다 —
-- 수취인이 한 명인 가게의 급여도 PAYROLL 이지만 payee_count 는 NULL 이다.
ALTER TABLE financial.recurring_pattern
  ADD COLUMN payee_count INT NULL;


-- ③ 규칙이 걸렸으나 채택하지 않은 분류 (FR-NORM-009, FR-NORM-011)
--
-- 화면 선택지가 아니다 — 화면은 RecurringCategory 전체를 제시하고 이 배열은
-- "엔진도 이것들을 의심했다" 는 힌트다.
--
-- JSONB 가 아니라 배열인 이유: 저장할 것이 enum 이름뿐이다. 점수까지 저장할
-- 요구가 생기면 그때 JSONB 로 바꾼다 (§결정 기록 1).
ALTER TABLE financial.recurring_pattern
  ADD COLUMN alternative_categories VARCHAR(50)[] NULL;


-- ④ 사용자 수정값 (FR-NORM-006, FR-NORM-008, FR-NORM-010)
--
-- confirmed_amount 를 average_amount 에 덮어쓰지 않는다. V2 가 category 를
-- suggested / confirmed 로 나눈 것과 같은 이유다 — 덮으면 "탐지는 74만원이라
-- 했는데 사용자가 74만 3200원으로 고쳤다" 는 이력과 되돌리기 원본이 사라진다.
ALTER TABLE financial.recurring_pattern
  ADD COLUMN label VARCHAR(100) NULL,
  ADD COLUMN confirmed_amount BIGINT NULL;


-- ⑤ 기존 행 backfill
--
-- last_occurred_on 은 근거 거래가 있으면 그 최대 발생일이다. V2 가 occurrence_count
-- 를 COUNT(*) 로 채운 것과 같은 방식이다. 근거 거래가 0건인 행은 NULL 로 둔다 —
-- 없는 날짜를 지어내지 않는다 (BR-013). 이것이 V3 컬럼을 전부 NULL 허용으로
-- 두는 이유다.
--
-- amount_variance 는 backfill 하지 않는다. 표본표준편차는 거래 금액 전체가 있어야
-- 계산되고, 그 계산은 탐지 도메인(SampleStatistics)의 몫이다. SQL 에서 다시
-- 구현하면 두 식이 어긋날 수 있다.
UPDATE financial.recurring_pattern p
SET last_occurred_on = (
      SELECT max(cfe.occurred_at)::date
      FROM financial.recurring_pattern_event e
      JOIN financial.cash_flow_event cfe ON cfe.cash_flow_event_id = e.cash_flow_event_id
      WHERE e.recurring_pattern_id = p.recurring_pattern_id
    )
WHERE p.last_occurred_on IS NULL;


-- ⑤-1 V2 backfill 의 빈틈 교정
--
-- V2 는 미분류를 suggested_category IS NULL 로만 봤다. V1 의 category 는
-- VARCHAR(50) NULL 이라 문자열 'UNCLASSIFIED' 도 들어갈 수 있었고, 그런 행은
-- needs_review = false 로 남아 확인 목록에서 빠진다 (FR-NORM-009, FR-NORM-013).
--
-- V2 를 고치지 않고 여기서 바로잡는다. V2 는 적용된 파일이므로 내용을 바꾸면
-- checksum 이 달라져 그 DB 가 기동을 거부한다.
--
-- 짝 규칙(needs_review = (review_reason IS NOT NULL))을 지키려면 둘을 함께 쓴다.
UPDATE financial.recurring_pattern
SET needs_review = true,
    review_reason = 'UNCLASSIFIED'
WHERE suggested_category = 'UNCLASSIFIED'
  AND needs_review = false
  AND review_reason IS NULL;


-- ⑤-1-1 제외한 후보에는 검토 사유를 남기지 않는다
--
-- 위 ⑤-1 도, V2 의 원래 backfill(needs_review = suggested_category IS NULL)도
-- pattern_status 를 보지 않는다. 그래서 사용자가 이미 EXCLUDED 한 후보가
-- needs_review = true 로 되살아난다.
--
-- 계약은 반대다 — "EXCLUDED 는 검토 사유가 모두 사라진다" (rec.md §5, FR-NORM-013).
-- 신규 제외 요청은 RecurringPatternEntity.recomputeReview() 가 그렇게 하는데
-- 승급 경로만 어긋나 있었다. 되살아나면 REC-01 이 그 후보를 확인 목록 맨 위에
-- 올리고, 사용자가 다시 누르면 CANDIDATE_ALREADY_PROCESSED 로 막힌다.
--
-- ⑤-1 에 상태 조건을 다는 대신 여기서 한 번에 정리한다. V2 가 만든 NULL 분류
-- 제외 행까지 함께 덮이고, 앞선 UPDATE 의 순서에 기대지 않는다.
--
-- CONFIRMED / MODIFIED 는 건드리지 않는다. 분류가 없는 확정 행에 UNCLASSIFIED 가
-- 남는 것은 recomputeReview() 와 같은 판단이다 — 확정했어도 분류는 여전히 없다.
UPDATE financial.recurring_pattern
SET needs_review = false,
    review_reason = NULL
WHERE pattern_status = 'EXCLUDED'
  AND needs_review = true;


-- ⑤-2 V1 시절 확정 행을 사용자 확정으로 이관
--
-- V1 은 분류 컬럼이 category 하나였다. pattern_status 가 CONFIRMED / MODIFIED 인
-- 행의 그 값은 사용자가 확인하거나 고친 값이다 — 추정이 아니다.
--
-- 옮기지 않으면 confirmed_category 가 비어 응답의 classificationSource 가
-- MERCHANT_RULE 로 내려가고, 재동기화가 suggested_category 를 갱신할 때 그 결정이
-- 조용히 덮인다 (FR-NORM-008, BR-004).
--
-- category 가 비어 있던 행은 옮기지 않는다. 사용자가 무엇을 확정했는지 알 수 없고,
-- 없는 값을 지어내지 않는다 (BR-013).
UPDATE financial.recurring_pattern
SET confirmed_category = suggested_category
WHERE pattern_status IN ('CONFIRMED', 'MODIFIED')
  AND confirmed_category IS NULL
  AND suggested_category IS NOT NULL;


-- ⑥ 값 범위를 DB 가 지킨다
--
-- payee_count >= 2 는 PayeeCluster.MINIMUM_PAYEES 와 같다. 값이 있으면 묶음이고
-- 묶음은 둘 이상이다. NULL 은 CHECK 를 통과한다 — 위 ② 의 의미 그대로다.
ALTER TABLE financial.recurring_pattern
  ADD CONSTRAINT recurring_pattern_amount_variance_ck
    CHECK (amount_variance IS NULL OR amount_variance >= 0);

ALTER TABLE financial.recurring_pattern
  ADD CONSTRAINT recurring_pattern_payee_count_ck
    CHECK (payee_count IS NULL OR payee_count >= 2);

ALTER TABLE financial.recurring_pattern
  ADD CONSTRAINT recurring_pattern_confirmed_amount_ck
    CHECK (confirmed_amount IS NULL OR confirmed_amount >= 0);


-- ⑦ REC-01 목록 조회 필터
--
-- 정렬 5단계는 표현식이 섞여 있어 인덱스로 덮지 않는다. 필터(사업장·매장·상태)만
-- 인덱스가 받고 정렬은 그 결과 위에서 한다 — 사업장당 후보가 수십 건이라 충분하다.
CREATE INDEX ix_recurring_pattern_store_status
  ON financial.recurring_pattern (business_id, store_id, pattern_status);


-- ⑧ REC-03 일괄 확정 멱등성 (BR-022)
--
-- Idempotency-Key 를 Redis 에만 두면 소실 시 같은 일괄 확정이 두 번 적용된다.
-- 키는 (business_id, store_id, idempotency_key) 로 범위를 묶는다 — 다른 매장이
-- 우연히 같은 UUID 를 보내도 충돌하지 않는다.
--
-- 결과는 후보별 행으로 남긴다 (§핵심 설계 6 ⓒ). 키만 저장하고 현재 상태에서
-- 재구성하면 "이 호출로 CONFIRMED 된 후보" 와 "이미 CONFIRMED 라 실패한 후보"
-- 를 구분할 수 없다 — 지금은 둘 다 CONFIRMED 다. 재요청은 이 행들로 당시
-- 결과를 그대로 조립한다.
CREATE TABLE financial.recurring_bulk_confirm (
  recurring_bulk_confirm_id BIGINT       GENERATED BY DEFAULT AS IDENTITY,
  business_id               BIGINT       NOT NULL,
  store_id                  BIGINT       NOT NULL,
  idempotency_key           VARCHAR(255) NOT NULL,
  request_hash              VARCHAR(64)  NOT NULL,
  created_at                TIMESTAMPTZ  NOT NULL,
  CONSTRAINT recurring_bulk_confirm_pk PRIMARY KEY (recurring_bulk_confirm_id),
  CONSTRAINT recurring_bulk_confirm_uq UNIQUE (business_id, store_id, idempotency_key)
);

-- 후보를 내부 PK 가 아니라 public_id 로 가리킨다.
--
-- 실패 사유 중 하나가 "그 후보가 없다" 다. 요청에 온 candidateId 가 존재하지 않거나
-- 다른 사업장 것이면 가리킬 내부 PK 가 없어 FK 를 걸 수 없다. 그 행을 남기지 못하면
-- 재요청 때 failedCount 가 첫 응답과 달라진다 — 멱등성이 지켜지지 않는다.
--
-- 응답의 failures[].candidateId 도 public_id 라, 이렇게 두면 조립에 조인이 필요 없다.
-- "이 후보가 어느 일괄 확정에 들어갔나" 는 recurring_pattern.public_id 가 UNIQUE 이므로
-- 필요해지면 조인으로 찾을 수 있다.
--
-- succeeded 와 failure_reason 의 짝 규칙은 needs_review / review_reason 과 같다.
-- 성공했는데 사유가 있거나, 실패했는데 사유가 없는 행을 DB 가 막는다.
CREATE TABLE financial.recurring_bulk_confirm_item (
  recurring_bulk_confirm_item_id BIGINT       GENERATED BY DEFAULT AS IDENTITY,
  recurring_bulk_confirm_id      BIGINT       NOT NULL,
  candidate_public_id            VARCHAR(40)  NOT NULL,
  succeeded                      BOOLEAN      NOT NULL,
  failure_reason                 VARCHAR(200) NULL,
  CONSTRAINT recurring_bulk_confirm_item_pk PRIMARY KEY (recurring_bulk_confirm_item_id),
  CONSTRAINT recurring_bulk_confirm_item_uq
    UNIQUE (recurring_bulk_confirm_id, candidate_public_id),
  CONSTRAINT recurring_bulk_confirm_item_pair_ck
    CHECK (succeeded = (failure_reason IS NULL)),
  CONSTRAINT recurring_bulk_confirm_item_confirm_fk
    FOREIGN KEY (recurring_bulk_confirm_id)
    REFERENCES financial.recurring_bulk_confirm (recurring_bulk_confirm_id) ON DELETE CASCADE
);


COMMENT ON COLUMN financial.recurring_pattern.amount_variance IS
  '근거 거래 금액의 표본표준편차(원). MIXED_AMOUNTS 판정의 근거 숫자 - FR-NORM-013. V1 시절 행은 NULL';
COMMENT ON COLUMN financial.recurring_pattern.last_occurred_on IS
  '탐지 시점 마지막 관찰일. WEEKLY 의 다음 발생일 계산 시작점. 다음 발생일 자체는 저장하지 않고 조회 시 계산한다';
COMMENT ON COLUMN financial.recurring_pattern.payee_count IS
  'FR-NORM-007 급여성 반복 수취인 수. 직원 수가 아니다. NULL 은 여러 수취인 묶음으로 산출되지 않았다는 뜻이며 급여 없음이 아니다';
COMMENT ON COLUMN financial.recurring_pattern.alternative_categories IS
  '규칙이 걸렸으나 채택하지 않은 RecurringCategory 이름 배열. 화면 선택지가 아니라 힌트다 - FR-NORM-009, FR-NORM-011';
COMMENT ON COLUMN financial.recurring_pattern.label IS
  'REC-02 사용자 지정 명칭';
COMMENT ON COLUMN financial.recurring_pattern.confirmed_amount IS
  'REC-02 사용자 확정 금액(원). average_amount(탐지값)를 덮지 않는다 - FR-NORM-008, FR-NORM-010';

COMMENT ON TABLE financial.recurring_bulk_confirm IS
  'REC-03 일괄 확정의 Idempotency-Key durable 저장 (BR-022). 소유 서비스 스키마: financial';
COMMENT ON COLUMN financial.recurring_bulk_confirm.request_hash IS
  '요청 본문 해시. 같은 키에 다른 해시가 오면 409 IDEMPOTENCY_KEY_REUSED - 저장된 결과를 주지 않는다';
COMMENT ON TABLE financial.recurring_bulk_confirm_item IS
  '일괄 확정의 후보별 성공·실패. 재요청은 현재 상태로 재판단하지 않고 이 행으로 당시 결과를 조립한다';
COMMENT ON COLUMN financial.recurring_bulk_confirm_item.candidate_public_id IS
  '요청에 온 candidateId. 존재하지 않는 후보도 실패로 남겨야 하므로 내부 PK FK 를 걸지 않는다';
