-- V17 — optimization_run에 1등 후보의 월별 목표 평가표를 저장 (BE-033, 2026-09-14 사용자 결정 ⓐ)
--
-- 왜 필요한가: CARD-06의 동기(200) 응답은 goalEvaluation(월별 12칸)을 내려주는데,
-- 비동기(202) 경로의 결과 조회(OPT-02)는 그 표를 못 내려줬다. 계산은 했지만 어디에도
-- 남기지 않아 조회 시점에 재료가 없었기 때문이다. opt.md는 두 응답이 "같은 필드 집합"이라고
-- 적고 있으므로 이 컬럼이 그 약속을 지키는 자리다.
--
-- 왜 run에 두는가: 한 실행(run)은 운영 유형이 하나이므로 1등 후보도 하나다. 후보마다
-- 저장하면 12칸 × topK(20) 이 매 실행 쌓이는데 지금 그것을 읽는 화면이 없다. 두 유형을
-- 나란히 비교하는 화면(BE-035)이 생기면 그때 optimization_candidate로 내린다.
--
-- 값의 모양은 CARD-06 200 응답의 goalEvaluation과 같다 — 저장한 JSON을 OPT-02가 그대로
-- 돌려주므로 두 응답이 저절로 같은 모양이 된다. 금액은 원 단위 정수다 (FR-NORM-003).
--
-- 평가 불가(baselineRevenue 부재, OQ-031)면 status=NOT_EVALUABLE + monthly=[] 가 그대로
-- 저장된다. 0원으로 채우지 않는다 (BR-007).

ALTER TABLE simulation.optimization_run
  ADD COLUMN goal_evaluation JSONB NULL;

COMMENT ON COLUMN simulation.optimization_run.goal_evaluation IS
  '1등 후보의 월별 보유 목표 평가 (BE-033). CARD-06 200 응답 goalEvaluation과 같은 모양이며 '
  'OPT-02가 그대로 내려준다. 유효 후보가 없으면 NULL, 평가 불가면 status=NOT_EVALUABLE';
