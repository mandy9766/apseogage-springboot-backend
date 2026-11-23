-- ─────────────────────────────────────────────────────────────
-- S15P21A308-237 (BE-012): 반복 후보의 분류 저장 컬럼
--
-- AI-001 이 만든 도메인 산출물을 담는다.
--   DetectedCandidate  → occurrence_count · ends_at
--   CategoryJudgement  → suggested_category · category_source
--                        category_confidence · category_reason
--                        needs_review · review_reason
--   REC-02 사용자 확정  → confirmed_category
--
-- 증분만 넣는다. V1 은 고치지 않는다 — 그 파일 머리말이 "적용된 뒤에는
-- 수정하지 않는다. 정정은 V2 부터 쌓는다" 고 정했고, 고치면 checksum
-- 불일치로 전 서비스가 기동을 거부한다.
--
-- Spec: docs/specs/2026-09-09-recurring-detection-and-classification.md
--       §DB 영향 (컬럼 확정 2026-09-09 · 스키마 소유 담당 회신)
-- ─────────────────────────────────────────────────────────────


-- ① 추정값과 확정값을 나눈다 (FR-NORM-008, FR-NORM-010)
--
-- 같은 컬럼에 덮어쓰면 되돌릴 원본이 사라진다. 나눠 두면 "Rule 은 임대료라
-- 했는데 사용자가 리스로 고쳤다" 는 이력이 남는다.
ALTER TABLE financial.recurring_pattern
  RENAME COLUMN category TO suggested_category;

ALTER TABLE financial.recurring_pattern
  ADD COLUMN confirmed_category VARCHAR(50) NULL;


-- ② 분류 판정의 출처·신뢰도·근거 (FR-NORM-005, FR-NORM-011, BR-043)
--
-- confidence(기존) 는 반복성 탐지 신뢰도이고 category_confidence 는 분류
-- 신뢰도다. BR-043 이 금액·시점 계산과 의미 판정을 구분하라고 요구한다.
ALTER TABLE financial.recurring_pattern
  ADD COLUMN category_source VARCHAR(20) NULL,
  ADD COLUMN category_confidence DECIMAL(5, 4) NULL,
  ADD COLUMN category_reason VARCHAR(500) NULL;


-- ③ 검토 필요 여부와 사유 (FR-NORM-007, FR-NORM-009, FR-NORM-013)
--
-- needs_review 를 신뢰도 임계값에서 파생하지 않고 저장한다. 사유가 하나가
-- 아니기 때문이다 — 급여 수취인 수 불확실(FR-NORM-007)은 신뢰도로 잡히지
-- 않고, 금액 혼합도 분류 신뢰도와 무관하다.
ALTER TABLE financial.recurring_pattern
  ADD COLUMN needs_review BOOLEAN NULL,
  ADD COLUMN review_reason VARCHAR(50) NULL;


-- ④ 탐지 산출물
--
-- occurrence_count 는 recurring_pattern_event 의 COUNT(*) 로 파생할 수 있지만
-- 저장한다. detectionConfidence 가 탐지 시점의 근거 수를 입력으로 계산되므로,
-- 이후 근거 링크가 바뀌면 저장된 신뢰도와 COUNT(*) 가 어긋나 FR-NORM-004 의
-- 재현성이 깨진다. "이 신뢰도는 이 횟수로 계산했다" 를 한 행에 남긴다.
--
-- ends_at 은 탐지가 만들지 않는다. 과거 거래만 보고 종료일을 만들면 근거 없는
-- 숫자가 된다 (BR-013). REC-02 에서 사용자가 설정한다.
ALTER TABLE financial.recurring_pattern
  ADD COLUMN occurrence_count INT NULL,
  ADD COLUMN ends_at DATE NULL;


-- ⑤ 기존 행 backfill
--
-- 배포 시점에 행이 없을 것으로 보지만 "지금 비어 있음" 을 보장 조건으로 삼지
-- 않는다. 3 단계(nullable 추가 → 채움 → NOT NULL)로 두면 어느 쪽이든 안전하다.
--
-- needs_review 를 일괄 false 로 채우지 않는다. 그러면 미분류 행까지 확정된
-- 것처럼 되어 FR-NORM-009·FR-NORM-013 이 확인 대상으로 남기라고 요구한 행이
-- 확인 목록에서 빠진다.
UPDATE financial.recurring_pattern
SET category_source = 'MERCHANT_RULE',
    needs_review = (suggested_category IS NULL),
    review_reason = CASE WHEN suggested_category IS NULL THEN 'UNCLASSIFIED' END,
    occurrence_count = (
      SELECT count(*)
      FROM financial.recurring_pattern_event e
      WHERE e.recurring_pattern_id = financial.recurring_pattern.recurring_pattern_id
    )
WHERE category_source IS NULL;

ALTER TABLE financial.recurring_pattern
  ALTER COLUMN category_source SET NOT NULL,
  ALTER COLUMN needs_review SET NOT NULL,
  ALTER COLUMN occurrence_count SET NOT NULL;


-- ⑥ 값 집합과 짝 규칙을 DB 가 지킨다
--
-- 도메인(CategoryJudgement 생성자)이 이미 막지만 골든 fixture 처럼 도메인을
-- 거치지 않고 INSERT 하는 경로가 있다. DB 가 마지막 방어선이다.
--
-- category_source 에 USER_INPUT 이 없는 것은 의도다. 이 컬럼은 "추정을 누가
-- 했는가" 이고, 사용자 확정은 confirmed_category 로 표현한다 — 그래야
-- 확정 후에도 원래 추정 출처가 남는다 (§DB 영향의 파생 규칙).
ALTER TABLE financial.recurring_pattern
  ADD CONSTRAINT recurring_pattern_category_source_ck
    CHECK (category_source IN ('MERCHANT_RULE', 'AI_INTERPRETED'));

ALTER TABLE financial.recurring_pattern
  ADD CONSTRAINT recurring_pattern_review_reason_ck
    CHECK (review_reason IS NULL
           OR review_reason IN ('LOW_CONFIDENCE', 'PAYEE_COUNT_UNCERTAIN',
                                'UNCLASSIFIED', 'MIXED_AMOUNTS'));

-- 검토가 필요하면 사유가 있고, 필요 없으면 사유가 없다. 한쪽만 있을 수 없다.
ALTER TABLE financial.recurring_pattern
  ADD CONSTRAINT recurring_pattern_review_pair_ck
    CHECK (needs_review = (review_reason IS NOT NULL));

ALTER TABLE financial.recurring_pattern
  ADD CONSTRAINT recurring_pattern_category_confidence_ck
    CHECK (category_confidence IS NULL OR category_confidence BETWEEN 0 AND 1);

ALTER TABLE financial.recurring_pattern
  ADD CONSTRAINT recurring_pattern_occurrence_count_ck
    CHECK (occurrence_count >= 0);


COMMENT ON COLUMN financial.recurring_pattern.suggested_category IS
  'Rule/AI 추정 분류. FR-NORM-009 미분류는 UNCLASSIFIED 이며 OTHER 로 내리지 않는다';
COMMENT ON COLUMN financial.recurring_pattern.confirmed_category IS
  'FR-NORM-008 사용자 확정 분류. 채워지면 응답의 classificationSource 가 USER_INPUT 이 된다';
COMMENT ON COLUMN financial.recurring_pattern.category_source IS
  'MERCHANT_RULE / AI_INTERPRETED. 추정 출처이며 사용자 확정은 confirmed_category 로 표현한다. '
  'Rule 이 일치 항목 없음을 판정한 경우도 Rule 판정이므로 미분류 행도 MERCHANT_RULE 이다';
COMMENT ON COLUMN financial.recurring_pattern.category_confidence IS
  'FR-NORM-011 분류 신뢰도. confidence(반복성 탐지 신뢰도)와 다르다 - BR-043';
COMMENT ON COLUMN financial.recurring_pattern.category_reason IS
  'FR-NORM-011 분류 근거. PostgreSQL 은 초과를 자르지 않고 22001 을 내므로 앱 레이어에서 자른다';
COMMENT ON COLUMN financial.recurring_pattern.needs_review IS
  'FR-NORM-013 확인 우선 노출. 임계값 파생이 아니라 저장한다 - 사유가 하나가 아니다';
COMMENT ON COLUMN financial.recurring_pattern.review_reason IS
  'LOW_CONFIDENCE / PAYEE_COUNT_UNCERTAIN / UNCLASSIFIED / MIXED_AMOUNTS';
COMMENT ON COLUMN financial.recurring_pattern.occurrence_count IS
  'FR-NORM-004 탐지 시점의 근거 거래 수. recurring_pattern_event 로 파생 가능하지만 '
  'detectionConfidence 계산 입력이므로 그때 값을 보존한다';
COMMENT ON COLUMN financial.recurring_pattern.ends_at IS
  'REC-02 에서 사용자가 설정하는 반복 종료 예정일. 탐지는 만들지 않는다 - BR-013';
