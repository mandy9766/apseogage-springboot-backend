package com.ssafy.apseogage.financial.transaction.presentation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.financial.common.api.PageResponse;
import com.ssafy.apseogage.financial.transaction.application.TransactionListService;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionListReader;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record TransactionListResponse(List<Row> content, PageResponse.PageInfo page, Summary summary) {
	/** Owner-scoped merchant names and descriptions remain unmasked (user decision 2026-09-22). */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Row(String eventId, String eventType, String direction, long amount, String status,
			OffsetDateTime occurredAt, OffsetDateTime expectedAt, String category, String counterparty,
			String memo, String description, String sourceType, String sourceId, String recurringPatternId, BigDecimal confidence,
			String classificationSource, boolean needsReview, boolean excluded, Long twinVersion, boolean oneTime) { }
	public record Summary(long totalIn, long totalOut, long unclassifiedCount) { }

	public static TransactionListResponse from(TransactionListService.Result result, int page, int size) {
		long total = result.summary().totalCount();
		return new TransactionListResponse(result.content().stream().map(TransactionListResponse::row).toList(),
				PageResponse.of(List.of(), page, size, total).page(),
				new Summary(result.summary().totalIn(), result.summary().totalOut(), result.summary().unclassifiedCount()));
	}

	private static Row row(TransactionListReader.Row value) {
		return new Row(value.eventId(), value.eventType(), value.direction(), value.amount(), value.status(),
				value.occurredAt(), value.expectedAt(), value.category() == null ? "UNKNOWN" : value.category(), value.counterparty(),
				value.memo(), value.description(), value.sourceType(), value.sourceId(), value.recurringPatternId(), value.confidence(),
				classificationSource(value.classificationSource()), value.needsReview(), value.excluded(), value.twinVersion(), value.oneTime());
	}

	private static String classificationSource(String stored) {
		return switch (stored) {
			case "USER", "USER_INPUT" -> "USER_INPUT";
			case "RULE", "MERCHANT_RULE" -> "MERCHANT_RULE";
			case "AI", "AI_INTERPRETED" -> "AI_INTERPRETED";
			case "UNCLASSIFIED" -> "UNCLASSIFIED";
			default -> "FINANCIAL_DATA";
		};
	}
}
