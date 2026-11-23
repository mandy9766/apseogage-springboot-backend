#!/bin/bash
# 서비스별 DB 계정과 권한.
#
# .sql 이 아니라 .sh 인 이유: 비밀번호를 환경변수에서 읽어야 한다.
# SQL 파일에 비밀번호를 적으면 Git 에 올라간다.
#
# Flyway 는 계정을 만들지 못하므로 이 스크립트가 먼저 실행되어야 한다.
#
# ⚠ 이 스크립트는 /docker-entrypoint-initdb.d 에 있어 **PGDATA 가 빈 경우에만** 실행된다.
#   이미 볼륨이 있는 환경에서 여기를 고쳐도 아무 일도 일어나지 않는다.
#   반영하려면 `docker compose down -v` 로 볼륨을 지우고 재기동한다(데이터가 사라진다).
#
# 계정은 **스키마를 소유한 서비스**만 갖는다. 4개다.
# gateway(gateway-api)는 계정이 없다 — 스키마를 소유하지 않고 DB 커넥션도 갖지 않는다
# (Spec 2026-09-07-auth-service-split, NFR-011).
set -e

: "${AUTH_DB_PASSWORD:?AUTH_DB_PASSWORD 가 필요합니다}"
: "${FINANCIAL_DB_PASSWORD:?FINANCIAL_DB_PASSWORD 가 필요합니다}"
: "${SIMULATION_DB_PASSWORD:?SIMULATION_DB_PASSWORD 가 필요합니다}"
: "${NOTIFICATION_DB_PASSWORD:?NOTIFICATION_DB_PASSWORD 가 필요합니다}"

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<SQL
-- ── 계정 ──────────────────────────────────────────────
CREATE ROLE auth_app         LOGIN PASSWORD '${AUTH_DB_PASSWORD}';
CREATE ROLE financial_app    LOGIN PASSWORD '${FINANCIAL_DB_PASSWORD}';
CREATE ROLE simulation_app     LOGIN PASSWORD '${SIMULATION_DB_PASSWORD}';
CREATE ROLE notification_app LOGIN PASSWORD '${NOTIFICATION_DB_PASSWORD}';

GRANT CONNECT ON DATABASE ${POSTGRES_DB} TO
    auth_app, financial_app, simulation_app, notification_app;

-- ── 자기 스키마만 소유 ────────────────────────────────
-- Flyway 가 테이블을 만들어야 하므로 CREATE 권한도 준다.
ALTER SCHEMA core         OWNER TO auth_app;
ALTER SCHEMA financial    OWNER TO financial_app;
ALTER SCHEMA simulation   OWNER TO simulation_app;
ALTER SCHEMA notification OWNER TO notification_app;
ALTER SCHEMA batch        OWNER TO financial_app;

GRANT USAGE, CREATE ON SCHEMA core         TO auth_app;
GRANT USAGE, CREATE ON SCHEMA financial    TO financial_app;
GRANT USAGE, CREATE ON SCHEMA simulation   TO simulation_app;
GRANT USAGE, CREATE ON SCHEMA notification TO notification_app;
GRANT USAGE, CREATE ON SCHEMA batch        TO financial_app;

-- ── 타 서비스 스키마 접근 차단 ────────────────────────
-- 스키마 소유자가 아니면 USAGE 가 없어 접근할 수 없다.
-- 명시적으로 한 번 더 회수해 의도를 드러낸다.
REVOKE ALL ON SCHEMA core         FROM financial_app, simulation_app, notification_app;
REVOKE ALL ON SCHEMA financial    FROM auth_app, simulation_app, notification_app;
REVOKE ALL ON SCHEMA simulation   FROM auth_app, financial_app, notification_app;
REVOKE ALL ON SCHEMA notification FROM auth_app, financial_app, simulation_app;
REVOKE ALL ON SCHEMA batch        FROM auth_app, simulation_app, notification_app;

-- ── search_path ───────────────────────────────────────
-- 각 계정이 자기 스키마를 기본으로 보게 한다.
ALTER ROLE auth_app         SET search_path TO core;
ALTER ROLE financial_app    SET search_path TO financial, batch;
ALTER ROLE simulation_app     SET search_path TO simulation;
ALTER ROLE notification_app SET search_path TO notification;

-- ── 타임존 ────────────────────────────────────────────
ALTER ROLE auth_app         SET timezone TO 'Asia/Seoul';
ALTER ROLE financial_app    SET timezone TO 'Asia/Seoul';
ALTER ROLE simulation_app     SET timezone TO 'Asia/Seoul';
ALTER ROLE notification_app SET timezone TO 'Asia/Seoul';
SQL

echo "roles ready"
