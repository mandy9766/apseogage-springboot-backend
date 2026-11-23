-- 로그아웃·자격증명 변경 시각 (BE-040-1 · S15P21A308-356 · FR-AUTH-003)
--
-- Access Token 은 무상태 JWT 라 로그아웃해도 만료(30분)까지 유효했다
-- (docs/api-spec/endpoints/auth.md — "AUTH-07 의 Access Token 무효화는 아직 없다").
--
-- 폐기 목록(jti denylist)을 만들지 않고 이 한 컬럼으로 푼다.
-- Gateway 는 이미 매 요청 권한 캐시를 읽으므로, 그 payload 에 이 값을 실어 보내면
-- 추가 왕복 없이 "iat 가 이 시각보다 이르면 거절"을 판정할 수 있다.
--
-- 컬럼으로 두는 이유: Redis 가 날아가도 폐기 사실이 남아야 한다 (BR-022).
-- 폐기 목록을 Redis 에만 두면 캐시 유실이 곧 폐기 해제가 된다.
--
-- NULL = 한 번도 무효화한 적 없음. 기존 행은 전부 NULL 이고 그대로 통과한다.
ALTER TABLE core.app_user
    ADD COLUMN sessions_invalidated_at TIMESTAMPTZ NULL;

COMMENT ON COLUMN core.app_user.sessions_invalidated_at IS
    'FR-AUTH-003 이 시각 이전에 발급된 Access Token 은 Gateway 가 거절한다. 로그아웃·비밀번호 재설정·연결 해제가 올린다';
