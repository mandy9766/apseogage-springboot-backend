CREATE TABLE core.signup_idempotency (
  idempotency_key UUID NOT NULL,
  request_hash VARCHAR(64) NOT NULL,
  password_hash VARCHAR(255) NOT NULL,
  user_id BIGINT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL,
  CONSTRAINT signup_idempotency_pk PRIMARY KEY (idempotency_key),
  CONSTRAINT signup_idempotency_user_id_fk FOREIGN KEY (user_id) REFERENCES core.app_user (user_id)
);

CREATE INDEX fk_lookup_signup_idempotency_user ON core.signup_idempotency (user_id);

COMMENT ON TABLE core.signup_idempotency IS 'AUTH-02 회원가입 중복 실행 방지. 응답 Token 원문은 저장하지 않는다';
COMMENT ON COLUMN core.signup_idempotency.request_hash IS '동일 키를 다른 요청 본문에 재사용하는 것을 탐지하는 SHA-256';
COMMENT ON COLUMN core.signup_idempotency.password_hash IS '재시도 본문의 비밀번호 일치 확인용 BCrypt. 원문 저장 금지';
