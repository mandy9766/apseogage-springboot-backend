-- V18 — simulation_run.run_type 의 COMMENT 를 실제 저장값에 맞춘다 (BE-044, OQ-046)
--
-- 무엇이 틀렸나: V1 의 COMMENT 는 값 도메인을 'BASELINE / SCENARIO / CANDIDATE /
-- REEVALUATION / BACKTEST' 로 적어 뒀는데, 이 컬럼에 실제로 들어가는 값은 Job 의 jobType
-- ('SIMULATION' / 'OPTIMIZATION' / 'REEVALUATION') 이다 — SimulationJobWorker 가
-- job.getJobType() 을 그대로 넣는다. 주석의 값 도메인은 한 번도 저장된 적이 없다.
--
-- 왜 고치나: 이 어긋남이 SIM-02 응답 필드명 사고의 배경이다. 응답의 결과 종류 필드는
-- run_type 이 아니라 result_type(PREVIEW/FINAL/REEVALUATED/BACKTEST)을 담는데 이름만
-- runType 이었다. 이름을 resultKind 로 바로잡으면서(OQ-046 ①) 컬럼 주석도 사실에 맞춘다.
--
-- CHECK 제약은 추가하지 않는다(OQ-046 확정): 이 컬럼의 쓰기 경로는
-- SimulationRun.completed() 하나뿐이라 값이 코드로 이미 고정된다. 마이그레이션을 늘려
-- 얻는 실익이 낮다.
--
-- 데이터·타입·제약을 바꾸지 않는다. COMMENT 한 줄뿐이다.

COMMENT ON COLUMN simulation.simulation_run.run_type IS
    'Job 의 jobType 을 그대로 복사한다: SIMULATION / OPTIMIZATION / REEVALUATION (SimulationJobWorker). 결과 종류(PREVIEW/FINAL/REEVALUATED/BACKTEST)는 이 컬럼이 아니라 result_type 이며 SIM-02 는 그것을 resultKind 로 내려준다 (BE-044, OQ-046)';
