-- 테스트 컨테이너용 스키마.
-- 운영은 infra/postgres/init/02-schema.sql 이 만든다.
-- Flyway 는 create-schemas=false 라 스키마가 미리 있어야 한다.
CREATE SCHEMA IF NOT EXISTS core;
CREATE SCHEMA IF NOT EXISTS financial;
CREATE SCHEMA IF NOT EXISTS simulation;
CREATE SCHEMA IF NOT EXISTS notification;
