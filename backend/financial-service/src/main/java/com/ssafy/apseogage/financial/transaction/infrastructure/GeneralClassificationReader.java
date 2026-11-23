package com.ssafy.apseogage.financial.transaction.infrastructure;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class GeneralClassificationReader {
    public record Evidence(String id, String eventType, String sourceType, String direction, String category,
        String source, boolean confirmed, String description, String memo, long version, String updatedAt, String merchant) {
        public Evidence(String id, String eventType, String sourceType, String direction, String category,
                String source, boolean confirmed, String description, String memo, long version, String updatedAt) {
            this(id, eventType, sourceType, direction, category, source, confirmed, description, memo, version, updatedAt, null);
        }
    }
    private final JdbcClient jdbc;
    public GeneralClassificationReader(JdbcClient jdbc) { this.jdbc = jdbc; }
    public Optional<Evidence> find(long businessId, long storeId, String id) {
        return jdbc.sql("""
            SELECT public_id, event_type, source_type, direction, category, classification_source,
                   user_confirmed, counterparty_name, description, memo, classification_version, updated_at::text updated
              FROM financial.cash_flow_event
             WHERE business_id = :business AND store_id = :store AND public_id = :id
               AND flow_status = 'OBSERVED' AND event_type IN ('BANK_TRANSACTION', 'POS_SALE')
               AND is_excluded = false
            """).param("business", businessId).param("store", storeId).param("id", id)
            .query((rs, n) -> new Evidence(rs.getString("public_id"), rs.getString("event_type"),
                rs.getString("source_type"), rs.getString("direction"), rs.getString("category"),
                rs.getString("classification_source"), rs.getBoolean("user_confirmed"),
                rs.getString("description"), rs.getString("memo"), rs.getLong("classification_version"), rs.getString("updated"), rs.getString("counterparty_name")))
            .optional();
    }

    /**
     * 사용자 분석 요청의 일괄 분류 대상 — 아직 아무도 분류하지 않은 거래의 공개 ID.
     *
     * <p>이미 채워진 것(사용자 확정·규칙·AI 제안)은 제외한다. 그래서 같은 Job 이 다시 돌아도
     * 같은 거래로 LLM 을 두 번 부르지 않는다.
     *
     * <p>{@code limit} 은 한 Job 이 처리할 상한이다. 상한을 넘긴 나머지는 미분류로 남는다 —
     * 분류를 못 한 것이지 숨긴 것이 아니다 (FR-NORM-009).
     */
    public List<String> unclassified(long businessId, long storeId, int limit) {
        return jdbc.sql("""
            SELECT public_id
              FROM financial.cash_flow_event
             WHERE business_id = :business AND store_id = :store
               AND flow_status = 'OBSERVED' AND event_type IN ('BANK_TRANSACTION', 'POS_SALE')
               AND is_excluded = false
               AND user_confirmed = false
               AND (category IS NULL OR category = 'UNKNOWN')
               AND (classification_source IS NULL OR classification_source = 'UNCLASSIFIED')
             ORDER BY cash_flow_event_id
             LIMIT :limit
            """).param("business", businessId).param("store", storeId).param("limit", limit)
            .query(String.class).list();
    }

    /**
     * 계좌 소유확인용 1원 입금을 분석에서 제외한다.
     *
     * <p>매출도 비용도 아닌 시스템 거래다. 분류를 시도해도 의미 있는 답이 없고, 미분류로 두면
     * 사용자가 확인해야 할 목록에 영원히 남는다.
     *
     * <p><b>숨기지 않는다</b> — {@code is_excluded} 표시일 뿐이라 화면에서 사용자가 되돌릴 수
     * 있다 (FR-NORM-009).
     *
     * <p>판정 술어는 새로 만들지 않았다. {@code AccountVerificationStartService} 가 입금을
     * 찾을 때 쓰는 조건(문구로 시작 + 1원 + 입금)을 그대로 쓴다. 금액만 보고 지우지 않는다 —
     * 1원 거래가 전부 소유확인은 아니다.
     *
     * @return 제외 표시한 행 수
     */
    public int excludeOwnershipVerificationDeposits(long businessId, long storeId, String authText, OffsetDateTime now) {
        return jdbc.sql("""
            UPDATE financial.cash_flow_event
               SET is_excluded = true,
                   exclude_reason = 'OTHER',
                   updated_at = :now
             WHERE business_id = :business AND store_id = :store
               AND event_type = 'BANK_TRANSACTION' AND direction = 'IN'
               AND amount = 1
               AND description LIKE :prefix
               AND is_excluded = false
               AND user_confirmed = false
            """).param("business", businessId).param("store", storeId)
            .param("prefix", authText + "%").param("now", now)
            .update();
    }

    /**
     * 제안을 원장에 반영한다. <b>{@code user_confirmed} 를 건드리지 않는다.</b>
     *
     * <p>미확인 AI 추정이 확정 현금흐름에 들어가면 FR-NORM-011 위반이다. 분류값만 채우고
     * 확인 상태는 그대로 두어, 사용자가 확인 화면에서 판단할 수 있게 남긴다.
     *
     * <p>{@code WHERE} 의 세 조건이 경합 방어다 — 읽은 뒤 저장 전에 사용자가 직접 분류했거나
     * 다른 경로가 먼저 채웠으면 0행이 갱신되고, 호출자는 그 건을 건너뛴다.
     *
     * @return 갱신된 행 수. 경합으로 밀렸으면 0
     */
    public int applyProposal(long businessId, long storeId, String id, String category,
            String source, BigDecimal confidence, long expectedVersion, OffsetDateTime now) {
        return jdbc.sql("""
            UPDATE financial.cash_flow_event
               SET category = :category,
                   classification_source = :source,
                   classification_confidence = :confidence,
                   classification_version = classification_version + 1,
                   updated_at = :now
             WHERE business_id = :business AND store_id = :store AND public_id = :id
               AND user_confirmed = false
               AND classification_version = :version
            """).param("business", businessId).param("store", storeId).param("id", id)
            .param("category", category).param("source", source).param("confidence", confidence)
            .param("version", expectedVersion).param("now", now)
            .update();
    }
    /** Hold the current Job row until this short write commits; no AI call is in this transaction. */
    @org.springframework.transaction.annotation.Transactional
    public int applyProposal(long businessId, long storeId, String id, String category,
            String source, BigDecimal confidence, long expectedVersion, OffsetDateTime now, Runnable checkpoint) {
        checkpoint.run();
        return applyProposal(businessId, storeId, id, category, source, confidence, expectedVersion, now);
    }
}
