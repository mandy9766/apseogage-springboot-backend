-- S15P21A308-493 (Spec 2026-09-26-ai-chat-demo-upgrade §A·§B): AI-15 진단 요약 응답 캐시.
-- 같은 Twin 버전·기간이면 같은 요약을 돌려준다 — 달을 바꿀 때마다 LLM 을 다시 부르지 않는다.
-- Redis 가 아닌 이유: NFR-019 가 Redis 용도를 Session·인가·Token·멱등성·단기 Job·Dedup 으로 제한한다.
-- 캐시이므로 지워도 된다 — 다음 요청이 다시 만든다. 정본은 financial_twin_* 이다.
-- UNAVAILABLE(AI 장애) 응답은 저장하지 않는다 (애플리케이션이 판정).
CREATE TABLE financial.diagnostics_summary_cache (
    business_id     BIGINT      NOT NULL,
    store_id        BIGINT      NOT NULL,
    twin_version_no BIGINT      NOT NULL,
    period          VARCHAR(5)  NOT NULL CHECK (period IN ('MONTH', 'YEAR')),
    -- MONTH 만 달을 갖는다. YEAR 는 Twin 버전이 분석 기간을 정하므로 NULL 이다.
    summary_month   VARCHAR(7)  CHECK (summary_month ~ '^[0-9]{4}-(0[1-9]|1[0-2])$'),
    response_json   JSONB       NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK ((period = 'MONTH') = (summary_month IS NOT NULL)),
    CONSTRAINT diagnostics_summary_cache_key
        UNIQUE NULLS NOT DISTINCT (business_id, store_id, twin_version_no, period, summary_month)
);

COMMENT ON TABLE financial.diagnostics_summary_cache IS
  'AI-15 response cache per (business, store, twin version, period, month); VERIFIED/DISCARDED only; older versions pruned on write';
