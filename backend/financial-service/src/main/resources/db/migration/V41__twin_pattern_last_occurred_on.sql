-- S15P21A308-492: 동결 반복 패턴에 마지막 발생일을 함께 복사한다.
-- 다음 발생일 규칙(FR-NORM-004 · NextOccurrence)은 WEEKLY 를 last_occurred_on + 7k 로 계산하므로,
-- 이 값이 없으면 주 단위 반복 지출의 다음 발생일을 지어내지 않고 null 로 둘 수밖에 없다.
-- 조회 시점에 recurring_pattern 을 다시 읽지 않는다 — 과거 버전 조회에서 현재 원본을 참조하지 않는다는 원칙(V14).
-- 이전 버전은 NULL 로 남는다(backfill 없음).
ALTER TABLE financial.financial_twin_pattern
  ADD COLUMN last_occurred_on DATE;

COMMENT ON COLUMN financial.financial_twin_pattern.last_occurred_on IS
  'recurring_pattern.last_occurred_on frozen at capture; start point for WEEKLY next occurrence. NULL before V41';
