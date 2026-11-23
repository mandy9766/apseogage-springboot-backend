package com.ssafy.apseogage.financial.transaction.infrastructure;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** TX-01's scoped, parameter-bound read query. */
@Component
public class TransactionListReader {

	public record Filter(long businessId, long storeId, OffsetDateTime from, OffsetDateTime until,
			String direction, List<String> categories, String status, String classification,
			boolean includeExcluded, String keyword, String eventId) {
		public Filter(long businessId, long storeId, OffsetDateTime from, OffsetDateTime until,
				String direction, List<String> categories, String status, String classification,
				boolean includeExcluded, String keyword) {
			this(businessId, storeId, from, until, direction, categories, status, classification, includeExcluded, keyword, null);
		}
	}
	public record Row(String eventId, String eventType, String direction, long amount, String status,
			OffsetDateTime occurredAt, OffsetDateTime expectedAt, String category, String counterparty,
			String memo, String description, String sourceType, String sourceId, String recurringPatternId,
			BigDecimal confidence, String classificationSource, boolean needsReview, boolean excluded,
			Long twinVersion, boolean oneTime) { }
	public record Summary(long totalIn, long totalOut, long unclassifiedCount, long totalCount) { }

	/**
	 * 정산 파일의 입금 예정 행. 분류할 거래가 아니라 입금 예정이라 미분류 목록·건수에서 뺀다
	 * (2026-09-26 demo-realism-polish §1). 세 조건을 모두 본다 — 계좌(BANK)의 정산 입금은 그대로
	 * 미분류 후보다. 분류값은 바꾸지 않는다. {@code TwinCoverageReader} 와 같은 조건이다.
	 */
	private static final String SETTLEMENT_EXPECTED =
			"(e.source_type = 'SETTLEMENT_FILE' AND e.event_type = 'SETTLEMENT' AND e.flow_status = 'EXPECTED')";
	private static final String UNCLASSIFIED =
			"((e.category = 'UNKNOWN' OR e.category IS NULL OR e.classification_source = 'UNCLASSIFIED') AND NOT "
					+ SETTLEMENT_EXPECTED + ")";

	private final JdbcClient jdbc;

	public TransactionListReader(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<Row> list(Filter filter, long offset, int size) {
		Bound query = bind("""
				 SELECT e.public_id event_id, e.event_type, e.direction, e.amount, e.flow_status,
				        e.occurred_at, e.expected_at, e.category, e.counterparty_name, e.memo, e.description,
				        e.source_type, sr.external_record_id source_id,
				        (SELECT rp.public_id FROM financial.recurring_pattern_event rpe
				           JOIN financial.recurring_pattern rp ON rp.recurring_pattern_id = rpe.recurring_pattern_id
				          WHERE rpe.cash_flow_event_id = e.cash_flow_event_id
				            AND rp.business_id = e.business_id AND rp.store_id = e.store_id
				          ORDER BY rpe.recurring_pattern_event_id DESC LIMIT 1) recurring_pattern_id,
				        e.classification_confidence, e.classification_source,
				        e.review_status = 'NEEDS_REVIEW' needs_review, e.is_excluded, e.is_one_time,
				        (SELECT max(v.version_no)
				           FROM financial.financial_twin_cash_flow tf
				           JOIN financial.financial_twin_version v ON v.twin_version_id = tf.twin_version_id
				           JOIN financial.financial_twin t ON t.financial_twin_id = v.financial_twin_id
				          WHERE tf.source_cash_flow_event_id = e.cash_flow_event_id
				            AND t.business_id = :businessId AND t.store_id = :storeId) twin_version
				   FROM financial.cash_flow_event e
				   LEFT JOIN financial.source_record sr ON sr.source_record_id = e.source_record_id
				        AND sr.business_id = e.business_id AND sr.store_id = e.store_id
				""" + where(filter) + """
				  ORDER BY coalesce(e.occurred_at, e.expected_at) DESC, e.cash_flow_event_id DESC
				  OFFSET :offset LIMIT :size
				""", filter).param("offset", offset).param("size", size);
		return query.spec.query((rs, row) -> new Row(
				rs.getString("event_id"), rs.getString("event_type"), rs.getString("direction"), rs.getLong("amount"),
				rs.getString("flow_status"), rs.getObject("occurred_at", OffsetDateTime.class),
				rs.getObject("expected_at", OffsetDateTime.class), rs.getString("category"),
				rs.getString("counterparty_name"), rs.getString("memo"), rs.getString("description"),
				rs.getString("source_type"),
				rs.getString("source_id"), rs.getString("recurring_pattern_id"), rs.getBigDecimal("classification_confidence"),
				rs.getString("classification_source"), rs.getBoolean("needs_review"), rs.getBoolean("is_excluded"),
				(Long) rs.getObject("twin_version"), rs.getBoolean("is_one_time"))).list();
	}

	public Summary summary(Filter filter) {
		Bound query = bind("""
				 SELECT coalesce(sum(CASE WHEN e.direction = 'IN' THEN e.amount ELSE 0 END), 0) total_in,
				        coalesce(sum(CASE WHEN e.direction = 'OUT' THEN e.amount ELSE 0 END), 0) total_out,
				        count(*) FILTER (WHERE %s) unclassified_count,
				        count(*) total_count
				   FROM financial.cash_flow_event e
				""".formatted(UNCLASSIFIED) + where(filter), filter);
		return query.spec.query((rs, row) -> new Summary(rs.getLong("total_in"), rs.getLong("total_out"),
				rs.getLong("unclassified_count"), rs.getLong("total_count"))).single();
	}

	private String where(Filter f) {
		List<String> clauses = new ArrayList<>(List.of(
				"e.business_id = :businessId", "e.store_id = :storeId"));
		if (f.from() != null) clauses.add("coalesce(e.occurred_at, e.expected_at) >= :from");
		if (f.until() != null) clauses.add("coalesce(e.occurred_at, e.expected_at) < :until");
		if (f.eventId() != null) clauses.add("e.public_id = :eventId");
		if (!f.includeExcluded()) clauses.add("e.is_excluded = false");
		if (f.direction() != null) clauses.add("e.direction = :direction");
		if (!f.categories().isEmpty()) clauses.add("(e.category IN (:categories) OR ('UNKNOWN' IN (:categories) AND e.category IS NULL))");
		// 화면의 "먼저 확인해주세요" 는 category=UNKNOWN 으로 읽는다. 정산 예정 행은 UNKNOWN 칸에 두지 않는다.
		if (f.categories().contains("UNKNOWN")) clauses.add("NOT (coalesce(e.category, 'UNKNOWN') = 'UNKNOWN' AND " + SETTLEMENT_EXPECTED + ")");
		if (f.status() != null) clauses.add("e.flow_status = :status");
		if ("UNCLASSIFIED".equals(f.classification())) clauses.add(UNCLASSIFIED);
		if ("NEEDS_REVIEW".equals(f.classification())) clauses.add("e.review_status = 'NEEDS_REVIEW'");
		if ("CONFIRMED".equals(f.classification())) clauses.add("e.user_confirmed = true");
		if (f.keyword() != null) clauses.add("(e.description ILIKE :keyword OR e.counterparty_name ILIKE :keyword OR e.memo ILIKE :keyword)");
		return "WHERE " + String.join(" AND ", clauses);
	}

	private Bound bind(String sql, Filter f) {
		JdbcClient.StatementSpec spec = jdbc.sql(sql).param("businessId", f.businessId()).param("storeId", f.storeId());
		if (f.from() != null) spec = spec.param("from", f.from());
		if (f.until() != null) spec = spec.param("until", f.until());
		if (f.eventId() != null) spec = spec.param("eventId", f.eventId());
		if (f.direction() != null) spec = spec.param("direction", f.direction());
		if (!f.categories().isEmpty()) spec = spec.param("categories", f.categories());
		if (f.status() != null) spec = spec.param("status", f.status());
		if (f.keyword() != null) spec = spec.param("keyword", "%" + f.keyword() + "%");
		return new Bound(spec);
	}

	private record Bound(JdbcClient.StatementSpec spec) {
		Bound param(String name, Object value) { return new Bound(spec.param(name, value)); }
	}
}
