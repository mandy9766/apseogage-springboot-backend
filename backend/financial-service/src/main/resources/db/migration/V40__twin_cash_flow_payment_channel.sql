-- S15P21A308-492: 정산 예정(EXPECTED) 현금흐름의 결제 채널을 Twin 버전에 함께 동결한다.
-- 값은 settlement_expectation.payment_channel(CARD · DELIVERY · EASY_PAY) 이며 화면이
-- "카드 매출 정산 / 배달 매출 정산 / 간편결제 정산" 을 구분해 적기 위한 조회 전용 컬럼이다.
-- 조회 시점에 원본을 조인하지 않고 생성 때 복사한다 — 과거 버전 조회에서 현재 원본을 참조하지 않는다는
-- 이 테이블의 원칙(V14)을 지킨다. 이전 버전과 정산 예정이 아닌 행은 NULL 이다.
ALTER TABLE financial.financial_twin_cash_flow
  ADD COLUMN payment_channel VARCHAR(50);

COMMENT ON COLUMN financial.financial_twin_cash_flow.payment_channel IS
  'settlement_expectation.payment_channel frozen at capture for EXPECTED rows; otherwise NULL';
