-- 논리 스키마 생성.
-- PostgreSQL 은 하나지만 서비스별로 스키마를 나눈다 (CLAUDE.md §6).
-- 다른 서비스의 스키마를 직접 조회하지 않는다.

CREATE SCHEMA IF NOT EXISTS core;          -- Auth Service
CREATE SCHEMA IF NOT EXISTS financial;     -- Financial Service
CREATE SCHEMA IF NOT EXISTS simulation;    -- Simulation Service
CREATE SCHEMA IF NOT EXISTS notification;  -- Notification Service

-- Spring Batch 메타데이터 전용 스키마.
-- financial 에 넣으면 BATCH_JOB_INSTANCE 등 프레임워크 테이블이
-- 업무 테이블 21개와 섞인다. 소유는 Financial 이되 스키마만 분리한다.
CREATE SCHEMA IF NOT EXISTS batch;

COMMENT ON SCHEMA core         IS 'Auth Service — User · AuthIdentity · Business · 권한 · AuditLog';
COMMENT ON SCHEMA financial    IS 'Financial Service — 거래 · 정산 · Twin · Outbox';
COMMENT ON SCHEMA simulation   IS 'Simulation Service — Scenario · SimulationRun · Backtest';
COMMENT ON SCHEMA notification IS 'Notification Service — Alert · Preference';
COMMENT ON SCHEMA batch        IS 'Spring Batch 메타데이터 (Financial 소유)';

-- public 스키마를 통한 우회 접근을 막는다
REVOKE ALL ON SCHEMA public FROM PUBLIC;
