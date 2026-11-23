package com.ssafy.apseogage.financial.transaction.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.transaction.domain.NormalizationRule;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionAuditReader;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * 이벤트 감사 추적 (BE-014 · TX-10 · FR-NORM-001·008·011).
 *
 * <p>계산에 쓰는 값이 아니라 <b>그 값이 어디서 왜 나왔는지</b>를 모은다. 티켓의 상세 동작이
 * "원본 소스·행·거래, 사용자 확인 여부, 추정 신뢰도와 변환 버전을 역추적할 수 있게 한다" 다.
 *
 * <h2>없는 것을 빈 값으로 채우지 않는다</h2>
 * 세 자리가 통째로 빠질 수 있다.
 *
 * <ul>
 *   <li>{@code origin} — 원본 없는 이벤트다. 사용자 등록 예정(BE-011)과 시나리오 이벤트는
 *       {@code source_record} 없이 만들어진다 (V9 부분 유니크 밖)</li>
 *   <li>{@code transformation} — BE-014 이전에 변환된 행이다. backfill 하지 않으므로
 *       {@code event_metadata} 에 키가 없다. 빈 객체를 내면 "판을 모른다" 와 "판이 없다" 가
 *       섞인다</li>
 *   <li>스냅샷의 감사 축 — 그 컬럼이 생기기 전 버전이다 (V17·V19). 같은 이유로 NULL 이다</li>
 * </ul>
 *
 * <h2>없으면 404 다</h2>
 * 타 사업장의 이벤트도 404 다. 403 으로 답하면 그 거래가 존재한다는 사실을 알려준다
 * (NFR-007).
 */
@Service
public class TransactionAuditService {

	private final TransactionAuditReader reader;
	private final ObjectMapper json;

	public TransactionAuditService(TransactionAuditReader reader, ObjectMapper json) {
		this.reader = reader;
		this.json = json;
	}

	/** 원본. 원본 없는 이벤트면 이 객체 자체가 없다. */
	public record Origin(String sourceType, String recordType, String dataSourceId,
			String externalRecordId, String dedupBasis, String payloadLocation, String payloadHash,
			Instant receivedAt, Instant occurredAt, String recordStatus) {}

	/** 변환 규칙과 판. field-mapping §0.2 가 정본이다. */
	public record Transformation(String normalizerId, Integer mappingVersion,
			Boolean derivedOccurredAt) {}

	/** 분류 근거. */
	public record Classification(String source, BigDecimal confidence, String category,
			boolean userConfirmed, String reviewStatus, long version) {}

	/** 한 Twin 버전에 얼려진 값. */
	public record Snapshot(String twinVersionId, long versionNo, Instant frozenAt,
			long amount, String category, String flowStatus,
			String classificationSource, BigDecimal classificationConfidence,
			Boolean userConfirmed) {}

	/** TX-10 응답이 될 값. */
	public record Audit(String eventId, String eventType, String flowStatus, String direction,
			long amount, Instant occurredAt, Instant expectedAt, Instant createdAt, Instant updatedAt,
			Origin origin, Transformation transformation, Classification classification,
			List<Snapshot> snapshots) {}

	/**
	 * 이벤트 한 건의 감사 추적.
	 *
	 * <p>두 번 조회한다. 하나로 합치면 스냅샷 수만큼 이벤트 행이 반복되고, 원본 없는
	 * 이벤트에서 조인 셋이 전부 NULL 인 행을 골라내야 한다.
	 */
	@Transactional(readOnly = true)
	public Audit read(long businessId, long storeId, String eventPublicId) {
		TransactionAuditReader.EventRow row = reader.findEvent(businessId, storeId, eventPublicId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

		return new Audit(
				row.publicId(), row.eventType(), row.flowStatus(), row.direction(), row.amount(),
				row.occurredAt(), row.expectedAt(), row.createdAt(), row.updatedAt(),
				origin(row),
				transformation(row.eventMetadata()),
				new Classification(row.classificationSource(), row.classificationConfidence(),
						row.category(), row.userConfirmed(), row.reviewStatus(),
						row.classificationVersion()),
				snapshots(businessId, storeId, row.eventId()));
	}

	private static Origin origin(TransactionAuditReader.EventRow row) {
		if (!row.hasOrigin()) {
			return null;
		}
		return new Origin(row.sourceType(), row.recordType(), row.dataSourcePublicId(),
				row.externalRecordId(), dedupBasis(row), row.payloadLocation(), row.payloadHash(),
				row.receivedAt(), row.sourceOccurredAt(), row.recordStatus());
	}

	/**
	 * 이 원본을 무엇으로 중복 판정했는가.
	 *
	 * <p>V1 의 {@code source_record_dedup_identity_ck} 가 둘 중 하나는 있게 만든다.
	 * 제공자가 불변 식별자를 주면 그것을 쓰고, 없으면 원본 값으로 만든 결정적 해시를 쓴다
	 * (field-mapping §1.1·§1.2). 감사에서 "이 행이 왜 중복이 아니라고 판단됐나" 를 묻기
	 * 때문에 어느 쪽이었는지를 낸다.
	 *
	 * <p>{@code source_fingerprint} 값 자체는 내지 않는다. 원본 값들로 만든 해시라
	 * 응답에 실을 이유가 없고, 판정 근거는 어느 축을 썼는지로 충분하다.
	 */
	private static String dedupBasis(TransactionAuditReader.EventRow row) {
		return row.externalRecordId() != null ? "EXTERNAL_RECORD_ID" : "FINGERPRINT";
	}

	/**
	 * {@code event_metadata} 에서 변환 규칙의 판을 꺼낸다 (field-mapping §0.2).
	 *
	 * <p>키가 없으면 {@code null} 을 돌려준다 — BE-014 이전에 변환된 행이다.
	 *
	 * <p>JSONB 가 깨져 있어도 던지지 않는다. 감사 조회가 부가 정보 한 덩어리 때문에 500 이
	 * 되면, 정작 원본을 찾아야 할 때 쓸 수 없다. 변환 정보만 비우고 나머지를 낸다.
	 *
	 * <h3>깨진 모양이 두 가지고 걸리는 자리가 다르다</h3>
	 * <ul>
	 *   <li>지도가 아닌 값 — {@code [1,2]} 같은 배열이다. {@code readValue} 가 던지고
	 *       {@code catch} 가 잡는다</li>
	 *   <li>JSON 널 — {@code 'null'::jsonb} 다. {@code readValue} 가 <b>던지지 않고</b> Java
	 *       {@code null} 을 준다. {@code catch} 를 그냥 통과하므로 대입 뒤에 따로 본다</li>
	 * </ul>
	 * 뒤엣것은 지금 쓰기 경로로는 들어가지 않는다 — {@code CashFlowEventWriter.serialize} 가
	 * 빈 맵에 Java {@code null} 을 내고 그것은 SQL NULL 이 되며, {@code stamp} 가 키 둘을 늘
	 * 찍어 맵이 비지도 않는다. 그래도 막는 이유는 이 메서드가 "깨져 있어도 던지지 않는다" 를
	 * 계약으로 선언했기 때문이다. 선언한 약속에 구멍을 두지 않는다.
	 */
	private Transformation transformation(String rawMetadata) {
		if (rawMetadata == null || rawMetadata.isBlank()) {
			return null;
		}
		Map<String, Object> metadata;
		try {
			metadata = json.readValue(rawMetadata, new tools.jackson.core.type.TypeReference<>() {});
		}
		catch (RuntimeException broken) {
			return null;
		}
		if (metadata == null) {
			// 'null'::jsonb 다. 위 catch 는 이것을 잡지 못한다.
			return null;
		}
		Object normalizerId = metadata.get(NormalizationRule.METADATA_NORMALIZER_ID);
		if (normalizerId == null) {
			return null;
		}
		Object version = metadata.get(NormalizationRule.METADATA_MAPPING_VERSION);
		Object derived = metadata.get("derivedOccurredAt");
		return new Transformation(
				normalizerId.toString(),
				version instanceof Number number ? number.intValue() : null,
				derived instanceof Boolean flag ? flag : null);
	}

	private List<Snapshot> snapshots(long businessId, long storeId, long eventId) {
		return reader.findSnapshots(businessId, storeId, eventId).stream()
				.map(s -> new Snapshot(s.twinVersionPublicId(), s.versionNo(), s.frozenAt(),
						s.amount(), s.category(), s.flowStatus(), s.classificationSource(),
						s.classificationConfidence(), s.userConfirmed()))
				.toList();
	}
}
