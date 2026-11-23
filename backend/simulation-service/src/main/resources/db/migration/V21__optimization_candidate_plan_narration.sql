-- V21 — optimization_candidate에 추천안의 Trade-off·실행 행동을 저장 (AI-005, S15P21A308-296)
-- Spec: docs/specs/2026-09-16-plan-tradeoff-explanation.md
--
-- 왜 필요한가: opt.md [OPT-02]의 plans[].tradeOff·plans[].actions는 계약에 있는데 생산자가
-- 없어 항상 누락됐다. FR-AI-008이 요구하는 네 가지(변경·유지·Trade-off·실행 행동) 중
-- 앞의 둘은 BE-035가 채우고 뒤의 둘이 비어 있었다. 이 컬럼이 그 자리다.
--
-- 왜 조회가 아니라 저장인가: OPT-02는 저장된 탐색 결과를 읽는 동기 GET이다. 조회 때마다
-- LLM을 부르면 (1) 조회 응답 시간이 모델에 묶이고 (2) 같은 결과를 두 번 보면 감수할 점이
-- 달라지며 (3) AI 장애가 탐색 결과 조회 자체를 막는다. goal_evaluation(V17)이 이미 같은
-- 이유로 "탐색이 끝난 시점에 계산해 저장하고 조회 때 그대로 내린다"를 택했다.
--
-- 왜 run이 아니라 candidate인가: Trade-off는 관점별 추천안마다 다르다. 지키기형과 최고
-- 매출형은 감수하는 것이 서로 다르기 때문에 그것이 이 문장의 내용 전부다.
--
-- 왜 NULL 허용인가: 없는 것이 정상인 경우가 여럿이다 — resultState=INFEASIBLE(추천안이
-- 없다), AI 장애, 교차검증 폐기, 안전정책 위반. 그때 빈 문자열이나 빈 배열로 채우면
-- "설명했는데 내용이 없다"와 "설명하지 않았다"를 구분할 수 없다 (BR-007).
--
-- 백필하지 않는다. 기존 행은 설명이 없는 것이 사실이고, 지금 만들어 넣으면 그 탐색이
-- 끝난 시점의 조건이 아니라 오늘의 조건으로 쓴 문장이 된다.
--
-- V20은 feature/be-card-public-api-S15P21A308-300이 V20__card_idempotency.sql로 선점했다.

ALTER TABLE simulation.optimization_candidate
  ADD COLUMN trade_off VARCHAR(500) NULL,
  ADD COLUMN actions JSONB NULL;

COMMENT ON COLUMN simulation.optimization_candidate.trade_off IS
  'OPT-02 plans[].tradeOff — 이 추천안에서 감수해야 하는 점 (AI-005). AI가 쓰고 SummaryVerifier가 '
  '확정 수치와 대조한 문장이다. 금액·날짜는 Engine 값만 인용한다 (FR-AI-010). 설명이 없으면 NULL';

COMMENT ON COLUMN simulation.optimization_candidate.actions IS
  'OPT-02 plans[].actions — 실행 행동 문자열 배열, 최대 3개 (AI-005). trade_off와 항상 함께 '
  '채워지거나 함께 비워진다 — 한쪽만 남으면 서로 다른 전제를 말하게 된다. 없으면 NULL';
