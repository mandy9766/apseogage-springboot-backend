-- 사업장 조회·선택·인가 (BIZ-01~04 · S15P21A308-333)
--
-- V1 의 core.business 에는 공개 계약이 요구하는 두 값이 없다.
-- 둘 다 NULL 허용 또는 기본값이 있는 추가라 기존 행을 백필하지 않아도 된다.

-- BIZ-01 요청·BIZ-02 응답의 openedOn.
-- store.opened_at 과 다른 값이다 — 저쪽은 매장 오픈, 이쪽은 사업 개시일이다.
-- 시각이 아니라 날짜다. 개업일에 시·분을 붙이면 타임존 경계에서 하루가 밀린다.
ALTER TABLE core.business ADD COLUMN opened_on DATE NULL;

-- BIZ-03 의 If-Match / ETag 낙관적 락 (공통규약 §8.2 VERSION_CONFLICT).
-- JPA @Version 이 쓴다. 기존 행은 0 에서 시작한다.
ALTER TABLE core.business ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

COMMENT ON COLUMN core.business.opened_on IS '사업 개시일 (BIZ-01). 매장 오픈일(store.opened_at)과 다르다';
COMMENT ON COLUMN core.business.version IS 'BIZ-03 If-Match/ETag 낙관적 락. JPA @Version';

-- BIZ-01 사업장 생성 중복 실행 방지.
--
-- Redis 가 아니라 DB 다. 멱등성 키는 Redis 허용 용도(NFR-019)이지만, 그것이 날아가면
-- 여기서는 사업장이 하나 더 만들어진다 — 영속 업무 데이터의 중복이다 (BR-022).
-- 회원가입(core.signup_idempotency, V3)과 같은 이유로 같은 방식을 쓴다.
-- PK 가 (user_id, idempotency_key) 인 이유: 키는 클라이언트가 정하는 값이다.
-- 키 하나로만 찾으면, 남이 쓴 키를 우연히(또는 의도적으로) 같이 쓰고 본문 해시까지
-- 맞을 때 **그 사람의 사업장이 200 으로 반환된다.** BIZ-02 가 타 사업장을 404 로
-- 숨기는 원칙이 그 경로로 우회된다.
CREATE TABLE core.business_idempotency (
  user_id BIGINT NOT NULL,
  idempotency_key UUID NOT NULL,
  request_hash VARCHAR(64) NOT NULL,
  business_id BIGINT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL,
  CONSTRAINT business_idempotency_pk PRIMARY KEY (user_id, idempotency_key),
  CONSTRAINT business_idempotency_user_id_fk
    FOREIGN KEY (user_id) REFERENCES core.app_user (user_id),
  -- 사업장을 지울 때 이 행이 막지 않도록 함께 지운다. 멱등성 기록은
  -- 그 사업장이 있을 때만 의미가 있다.
  CONSTRAINT business_idempotency_business_id_fk
    FOREIGN KEY (business_id) REFERENCES core.business (business_id) ON DELETE CASCADE
);

CREATE INDEX fk_lookup_business_idempotency_business
	ON core.business_idempotency (business_id);

COMMENT ON TABLE core.business_idempotency IS 'BIZ-01 사업장 생성 중복 실행 방지';
COMMENT ON COLUMN core.business_idempotency.request_hash IS '같은 키를 다른 생성 본문에 재사용하는 것을 탐지하는 SHA-256';

-- BIZ-04 내 사업장 목록용 인덱스는 추가하지 않는다.
--
-- 처음에는 `(user_id, business_id) WHERE status = 'ACTIVE'` 부분 인덱스를 뒀으나
-- PG 17 실측에서 **정상 운영 상태에서는 쓰이지 않는다**는 것이 확인됐다.
-- Hibernate 는 status 를 파라미터로 바인딩하고(PgJDBC prepareThreshold=5 이후
-- 서버사이드 prepared statement 로 승격), PostgreSQL 이 generic plan 으로 넘어가면
-- `status = $2` 가 `status = 'ACTIVE'` 를 함의한다는 것을 증명할 수 없어 부분 인덱스를
-- 버리고 fk_lookup_31 로 돌아간다. HikariCP 커넥션은 오래 살아 있으므로 그 상태가 정상이다.
--
-- 게다가 business_member 에는 UNIQUE(business_id, user_id)(V1:177) 가 있어 한 사용자의
-- 행 수는 "그가 속한 적 있는 사업장 수"로 제한된다 — 수십 행 규모다.
-- fk_lookup_31 (user_id) 로 충분하고, 쓰이지 않는 인덱스는 쓰기 비용만 남긴다.
