-- S15P21A308-492: 동결 현금흐름에 원본 설명을 함께 복사한다.
-- 사용자가 등록한 예정("9월 원두 발주대금")의 이름을 조회 화면에 그대로 보여주기 위한 조회 전용 컬럼이다.
-- 계산 입력(BaselineAssembler)은 이 컬럼을 읽지 않는다.
-- 이전 버전은 backfill 하지 않는다 — 지금 값을 채우면 "그 버전의 값" 이 아니라 "오늘의 값" 이 과거에 들어간다.
ALTER TABLE financial.financial_twin_cash_flow
  ADD COLUMN description VARCHAR(255);

COMMENT ON COLUMN financial.financial_twin_cash_flow.description IS
  'Source cash_flow_event.description frozen at capture; versions before V37 remain NULL';
