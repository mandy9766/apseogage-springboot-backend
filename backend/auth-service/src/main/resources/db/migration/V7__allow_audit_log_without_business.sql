-- 사업장이 없는 감사 사건을 기록할 수 있게 한다 (BE-040-2 · S15P21A308-357 · NFR-011)
--
-- core.audit_log 는 V1 에 만들어졌지만 이를 읽고 쓰는 코드가 한 줄도 없었다.
-- 실제로 붙이려니 business_id 가 NOT NULL 이라 **감사의 핵심 대상인 인증 사건을
-- 넣을 수 없다** — 로그인·로그아웃·비밀번호 재설정은 사업장에 매이지 않는다.
--
-- 사업장 단위 사건(BUSINESS_UPDATED 등)은 계속 값을 채운다. 컬럼을 NULL 허용으로
-- 바꿀 뿐 의미는 "이 사건이 어느 사업장 것인가, 해당 없으면 NULL" 로 유지된다.
ALTER TABLE core.audit_log
    ALTER COLUMN business_id DROP NOT NULL;

COMMENT ON COLUMN core.audit_log.business_id IS
    '사업장 단위 사건이면 그 사업장. 로그인·로그아웃처럼 사업장에 매이지 않는 사건은 NULL (BE-040-2)';

COMMENT ON COLUMN core.audit_log.before_data IS
    '변경 전 값. 개인정보·자격증명 원문을 넣지 않는다 (NFR-008)';

COMMENT ON COLUMN core.audit_log.after_data IS
    '변경 후 값. 개인정보·자격증명 원문을 넣지 않는다 (NFR-008)';
