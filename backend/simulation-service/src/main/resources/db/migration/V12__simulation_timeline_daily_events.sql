-- BE-021~027 보완: SIM-03 days[].confidence·days[].events[] 영속화.
ALTER TABLE simulation.simulation_timeline
  ADD COLUMN confidence VARCHAR(10) NULL,
  ADD COLUMN events JSONB NULL;

-- 값 도메인은 DB 가 막는다. axis_month_offset(MONTHLY 전용, DAILY 는 NULL)이 쓰는
-- simulation_timeline_axis_ck 와 같은 'NULL 이거나 허용값' 형태다 — confidence 는 그 반대로
-- DAILY 전용이고 MONTHLY 는 NULL 이라 같은 관용구가 그대로 맞는다.
-- "DAILY 행은 반드시 NOT NULL" 까지는 걸지 않는다 — V12 이전에 저장된 DAILY 행은 이 값이 없고,
-- 그 행들을 소급해 채울 근거(당시 엔진 판정)가 남아 있지 않다.
ALTER TABLE simulation.simulation_timeline
  ADD CONSTRAINT simulation_timeline_confidence_ck
  CHECK (confidence IS NULL OR confidence IN ('HIGH','MEDIUM','LOW'));

COMMENT ON COLUMN simulation.simulation_timeline.confidence IS
  'DAILY 행에만 채운다(HIGH/MEDIUM/LOW). MONTHLY 행은 NULL — SIM-03 dailyRisk 소유, 월별 축은 이 개념이 없다.';
COMMENT ON COLUMN simulation.simulation_timeline.events IS
  'DAILY 행에만 채운다. [{eventId,label,direction,amount,status,sourceType}]. MONTHLY 행은 NULL. '
  'SIM-03 days[].events[] 계약. label 에 계좌번호·거래 상대방 실명을 담지 않는다(NFR-006) — '
  '이 값을 채우는 코드를 추가할 때 반드시 다시 확인할 것.';
