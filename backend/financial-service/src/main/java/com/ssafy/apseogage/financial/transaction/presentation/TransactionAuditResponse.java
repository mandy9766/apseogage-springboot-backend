package com.ssafy.apseogage.financial.transaction.presentation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.financial.transaction.application.TransactionAuditService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * TX-10 응답 (BE-014).
 *
 * <p>내부 PK 가 없다. 이벤트는 {@code cash_flow_event.public_id}, 연결은
 * {@code data_source.public_id}, Twin 버전은 {@code financial_twin_version.public_id} 다.
 * 계좌번호 원문은 어느 경로로도 나가지 않는다 (NFR-006).
 *
 * <h2>키를 항상 낸다 — 값이 {@code null} 이어도 (tx.md §6)</h2>
 * 서비스 전역이 {@code default-property-inclusion: non_null} 이라 그대로 두면 {@code null}
 * 필드가 <b>키째 빠진다.</b> 그러면 문서는 {@code null}, JSON 은 키 없음, 생성된 타입은
 * optional 이 되어 셋이 어긋난다. {@code S15P21A308-449} 가 TX 응답 전체에 대해 그 규칙을
 * 정했고 여기도 따른다 — {@code @JsonInclude(ALWAYS)} 를 중첩 레코드까지 붙인다.
 *
 * <h2>빈 객체를 내지 않는다 — 그것이 원래 막으려던 것이다</h2>
 * {@code origin} 과 {@code transformation} 은 <b>{@code null} 이거나 값이 다 찬 객체</b>
 * 둘 중 하나다. {@code {}} 는 나오지 않는다. "있는데 비어 있다" 와 "없다" 가 섞이는 것을
 * 막는 것이 애초의 목적이었고, 키를 유지해도 그 목적은 지켜진다.
 *
 * <h2>{@code null} 의 뜻은 키마다 하나다</h2>
 * <ul>
 *   <li>{@code origin == null} — 원본 행이 없다. 사용자 등록 예정(BE-011)과 시나리오
 *       이벤트다 ({@code source_record_id} 가 NULL)</li>
 *   <li>{@code transformation == null} — 변환 판을 모르거나 변환기를 거치지 않았다</li>
 * </ul>
 *
 * <p>뒤쪽 둘은 {@code origin} 으로 갈린다.
 *
 * <ul>
 *   <li>{@code origin != null && transformation == null} — 변환은 거쳤는데 판을 모른다
 *       (BE-014 이전에 변환된 행)</li>
 *   <li>{@code origin == null && transformation == null} — 변환기를 거치지 않은 이벤트</li>
 * </ul>
 *
 * <p>{@code snapshots} 는 빈 배열이 정상이다. 아직 어느 Twin 버전에도 들어가지 않은
 * 이벤트다.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record TransactionAuditResponse(
		String eventId,
		String eventType,
		String flowStatus,
		String direction,
		long amount,
		Instant occurredAt,
		Instant expectedAt,
		Instant createdAt,
		Instant updatedAt,
		Origin origin,
		Transformation transformation,
		Classification classification,
		List<Snapshot> snapshots) {

	/**
	 * 원본.
	 *
	 * @param dedupBasis {@code EXTERNAL_RECORD_ID} 또는 {@code FINGERPRINT}. 이 원본을
	 *                   무엇으로 중복 판정했는지다 (field-mapping §1.1·§1.2)
	 * @param payloadLocation 원본 전문의 Object Storage 키. DB 에는 전문을 두지 않는다 (G5)
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Origin(String sourceType, String recordType, String dataSourceId,
			String externalRecordId, String dedupBasis, String payloadLocation, String payloadHash,
			Instant receivedAt, Instant occurredAt, String recordStatus) {}

	/**
	 * 변환 규칙과 판 (field-mapping §0.2).
	 *
	 * <p>{@code mappingReference}(문서 절 번호)는 내지 않는다. 문서가 바뀌면 흔들리는 값이고
	 * 계약이 약속할 것이 아니다.
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Transformation(String normalizerId, Integer mappingVersion,
			Boolean derivedOccurredAt) {}

	/** 분류 근거. {@code confidence} 는 분류하지 않았으면 없다 (FR-NORM-011 · G1). */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Classification(String source, BigDecimal confidence, String category,
			boolean userConfirmed, String reviewStatus, long version) {}

	/**
	 * 한 Twin 버전에 얼려진 값.
	 *
	 * <p>뒤 셋은 그 컬럼이 생긴 뒤 버전에만 있다 (V17·V19). 그 이전은 키가 빠진다 — backfill 하지 않기 때문이다.
	 * {@code userConfirmed} 를 {@code boolean} 이 아니라 {@code Boolean} 으로 두는 이유가
	 * 이것이다. 원시 타입이면 미기록 구버전이 {@code false} 로 나가 "확정하지 않았다" 와
	 * 섞인다.
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Snapshot(String twinVersionId, long versionNo, Instant frozenAt,
			long amount, String category, String flowStatus,
			String classificationSource, BigDecimal classificationConfidence,
			Boolean userConfirmed) {}

	public static TransactionAuditResponse from(TransactionAuditService.Audit audit) {
		return new TransactionAuditResponse(
				audit.eventId(), audit.eventType(), audit.flowStatus(), audit.direction(),
				audit.amount(), audit.occurredAt(), audit.expectedAt(),
				audit.createdAt(), audit.updatedAt(),
				origin(audit.origin()),
				transformation(audit.transformation()),
				new Classification(
						audit.classification().source(), audit.classification().confidence(),
						audit.classification().category(), audit.classification().userConfirmed(),
						audit.classification().reviewStatus(), audit.classification().version()),
				audit.snapshots().stream()
						.map(s -> new Snapshot(s.twinVersionId(), s.versionNo(), s.frozenAt(),
								s.amount(), s.category(), s.flowStatus(),
								s.classificationSource(), s.classificationConfidence(),
								s.userConfirmed()))
						.toList());
	}

	private static Origin origin(TransactionAuditService.Origin origin) {
		return origin == null ? null : new Origin(
				origin.sourceType(), origin.recordType(), origin.dataSourceId(),
				origin.externalRecordId(), origin.dedupBasis(), origin.payloadLocation(),
				origin.payloadHash(), origin.receivedAt(), origin.occurredAt(),
				origin.recordStatus());
	}

	private static Transformation transformation(TransactionAuditService.Transformation value) {
		return value == null ? null : new Transformation(
				value.normalizerId(), value.mappingVersion(), value.derivedOccurredAt());
	}
}
