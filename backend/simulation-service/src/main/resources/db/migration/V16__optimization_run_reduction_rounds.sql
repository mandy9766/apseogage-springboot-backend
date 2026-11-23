-- V16 — optimization_run에 AI-003 축소 라운드 수 컬럼 추가
-- (AI-003, Spec 2026-09-14-ai003-track-b-search-reduction)
--
-- CARD-06 searchEvidence.reductionRounds(docs/api-spec/endpoints/card.md:899)를 영속할
-- 컬럼이 없었다(docs/open-questions.md OQ-045 "함께 확인된 사항"). retry_no는 이미 있지만
-- OQ-044로 "AI 축소 카운터로 일원화"됐으므로 같은 값을 별도 컬럼에도 남긴다 — 계약이
-- retryCount·reductionRounds 두 필드를 따로 요구하기 때문이다.

ALTER TABLE simulation.optimization_run
  ADD COLUMN reduction_rounds INT NOT NULL DEFAULT 0;

COMMENT ON COLUMN simulation.optimization_run.reduction_rounds IS
  'AI-003 Track B 축소 라운드 수(0~3). Track A(200 경로)나 축소 미적용 Track B는 0. '
  'retry_no와 같은 값이 들어간다(OQ-044 일원화) — searchEvidence.reductionRounds·retryCount '
  '두 계약 필드 모두 이 값에서 나온다.';
