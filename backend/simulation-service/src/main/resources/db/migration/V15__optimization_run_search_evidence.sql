-- V15 — optimization_run에 탐색 근거·결과 상태 컬럼 추가 (BE-033, Spec 2026-09-14-be033-auto-placement-candidate-search)
--
-- OPT-02(docs/api-spec/endpoints/opt.md) 응답의 searchEvidence·resultState를 채우려면
-- 이 컬럼들이 필요하다. AutoPlacementSearch.Result(도메인)가 실제로 만드는 값과 1:1로
-- 대응한다 — 추측성 컬럼이 아니다.
--
-- conflicts는 FR-OPT-010(불가능 상태의 충돌 조건)을 위한 컬럼이며 BE-034가 채운다(OQ-044).
-- minimum_relaxations(최소 완화 조건)는 2026-09-14 OQ-044로 MVP 제외가 확정됐다 — 제한
-- 재탐색을 맡을 BE-036이 폐기되어 생산자가 없다. 컬럼은 opt.md의 배열 응답 계약을 위해
-- 남기지만 항상 빈 배열([])만 저장된다.

ALTER TABLE simulation.optimization_run
  ADD COLUMN generated_candidates INT NOT NULL DEFAULT 0,
  ADD COLUMN evaluated_candidates INT NOT NULL DEFAULT 0,
  ADD COLUMN rejected_by_constraint INT NOT NULL DEFAULT 0,
  ADD COLUMN result_state VARCHAR(20) NULL,
  ADD COLUMN search_complete BOOLEAN NULL,
  ADD COLUMN conflicts JSONB NULL,
  ADD COLUMN minimum_relaxations JSONB NULL;

ALTER TABLE simulation.optimization_run
  ADD CONSTRAINT optimization_run_result_state_ck CHECK (
    result_state IS NULL OR result_state IN ('OPTIMAL', 'BEST_IN_REDUCED', 'BEST_SO_FAR', 'INFEASIBLE')
  );

COMMENT ON COLUMN simulation.optimization_run.generated_candidates IS
  '열거된 조합 수 (FR-OPT-002). AutoPlacementSearch.Result.generatedCandidates';
COMMENT ON COLUMN simulation.optimization_run.evaluated_candidates IS
  '카드 효과 전개까지 성공해 실제로 평가한 수. AutoPlacementSearch.Result.evaluatedCandidates';
COMMENT ON COLUMN simulation.optimization_run.rejected_by_constraint IS
  'Hard Constraint(Cash Gap) 위반으로 제거된 수 (FR-OPT-005). AutoPlacementSearch.Result.rejectedByConstraint';
COMMENT ON COLUMN simulation.optimization_run.result_state IS
  'OPTIMAL(전수 완료·미축소) / BEST_IN_REDUCED(전수 완료·AI-003 축소 공간, 최적이라 부르지 않음) / '
  'BEST_SO_FAR(60초 예산 소진) / INFEASIBLE(유효 후보 0건) - BE-033 Spec §7, FR-AI-009, FR-OPT-010. '
  '완료 전에는 NULL';
COMMENT ON COLUMN simulation.optimization_run.search_complete IS
  '대상 공간을 끝까지 봤는지. false 면 result_state=BEST_SO_FAR 와 함께 온다';
COMMENT ON COLUMN simulation.optimization_run.conflicts IS
  'result_state=INFEASIBLE 일 때의 충돌 조건 (FR-OPT-010, BE-034). [{"constraints":[...cardId],"reason":"..."}] '
  '형태. 전수 탐색을 다 통과 못 한 조합 전체를 한 항목으로 묶는다 - 제약별로 분리하지 않는다(분리하려면 '
  '제약을 하나씩 풀며 재탐색해야 하고 이 계산은 재탐색하지 않는다). INFEASIBLE 이 아니면 빈 배열';
COMMENT ON COLUMN simulation.optimization_run.minimum_relaxations IS
  'MVP 범위 밖 (2026-09-14 확정, OQ-044 - BE-036 폐기로 생산자가 없다). 항상 빈 배열([])이다. '
  'opt.md 의 배열 응답 계약을 표현하기 위해 컬럼만 남긴다';
