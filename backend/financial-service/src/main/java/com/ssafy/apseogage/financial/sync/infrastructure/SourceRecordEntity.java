package com.ssafy.apseogage.financial.sync.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * {@code financial.source_record} 한 행 — 제공자 원본 1건.
 *
 * <p>모든 제공자의 원본은 먼저 여기 1행이 된다 (field-mapping §1).
 * {@code cash_flow_event} 는 <b>이 작업이 만들지 않는다</b> — {@code record_status} 의
 * {@code RECEIVED → NORMALIZED} 전이가 정규화 단계이고 그건 BE-013 이다.
 *
 * <h2>중복 방어선은 DB 다</h2>
 * <pre>
 * source_record_external_record_uq  UNIQUE (data_source_id, external_record_id)
 *                                   WHERE external_record_id IS NOT NULL
 * source_record_fingerprint_uq      UNIQUE (data_source_id, source_fingerprint)
 *                                   WHERE external_record_id IS NULL AND source_fingerprint IS NOT NULL
 * source_record_dedup_identity_ck   CHECK (external_record_id IS NOT NULL OR source_fingerprint IS NOT NULL)
 * </pre>
 *
 * <p>"조회해서 없으면 INSERT" 로 막지 않는다. 같은 거래가 동시에 두 번 들어오면 두 조회가
 * 모두 통과한다. 충돌을 받고 중복으로 세는 것이 {@link SourceRecordRepository} 의 방식이다.
 *
 * <h3>계약 키와 DDL 이 어긋나 보이는 것</h3>
 * 계약(sync.md §3.1)의 키는 {@code businessId + dataSourceId + providerTransactionId} 인데
 * DDL 에는 {@code business_id} 가 없다. <b>동치다</b> — {@code data_source} 가 한 사업장에
 * 속하므로 {@code data_source_id} 가 {@code business_id} 를 함의한다.
 *
 * <h3>MOCK Seed 키도 이 유니크가 덮는다 — 컬럼을 더하지 않는다</h3>
 * 계약이 정한 Seed 멱등 키는
 * {@code businessId + dataSourceId + seedVersion + sourceType + sourceRecordId} 인데
 * 이 테이블에 {@code seed_version} 컬럼이 없다. 그래도 성립한다 —
 * {@code SeedDataset} 이 {@code externalRecordId} 를
 * <b>{@code {seedVersion}:{sourceType}:{sourceRecordId}}</b> 로 만들기 때문이다 (INF-001).
 * 위 유니크와 합쳐지면 계약 키 다섯 요소가 전부 덮인다.
 *
 * <p><b>그러므로 수집 경로는 Adapter 가 준 {@code externalRecordId} 를 그대로 저장한다.</b>
 * 여기서 가공하면 그 인코딩이 깨지고 같은 Seed 를 다시 적재할 때 건수가 늘어난다
 * (FR-DATA-011, NFR-003).
 *
 * <h2>{@code payload_location} 과 {@code payload_hash}</h2>
 * 두 컬럼은 <b>감사·추적용이지 중복 판정에 쓰이지 않는다.</b> 근거는 셋이다 —
 * DDL 에서 어떤 제약·인덱스에도 등장하지 않고, {@code source_record_dedup_identity_ck} 가
 * 요구하는 것은 {@code external_record_id} 또는 {@code source_fingerprint} 이며,
 * sync.md §3.1 이 "원본 payload hash와 최초·최종 수집 시각을 <b>감사 정보로</b> 남기되" 라고
 * 적는다. 그래서 비어 있어도 멱등성에 구멍이 나지 않는다.
 *
 * <p><b>언제 채워지고 언제 null 인가.</b>
 * <ul>
 *   <li><b>제공자 포트 경로({@code SYNC-01})는 둘 다 null 이다.</b>
 *       {@code FinancialAccountPort} 가 정규화된 {@code NormalizedTransaction} 만 내보내고
 *       원본 payload 는 어댑터 밖으로 나오지 않는다(의도된 설계) — 해시할 대상도, 저장할
 *       전문도 없다. 정규화 결과를 해시해 넣으면 "원본 payload 의 SHA-256" 이라는 컬럼
 *       의미가 거짓이 된다</li>
 *   <li><b>파일 Import 경로는 둘 다 채운다.</b> 업로드한 파일 자체가 원본이라 저장 위치와
 *       해시가 실재한다 — BE-007 의 {@code JdbcPosImportRepository} 가
 *       {@code payload_location} 에 파일 저장 위치를, {@code payload_hash} 에 해시를 넣는다
 *       ({@code record_type = 'POS_SALE'})</li>
 * </ul>
 *
 * <p>즉 두 컬럼이 비어 있다는 것은 <b>"원본 전문이 우리 손에 없었다"</b> 는 뜻이고,
 * 그 자체가 감사 정보다. 없는 곳을 가리키는 키를 지어 넣지 않는다.
 *
 * <p>제공자 응답 전문을 저장하지 않는 편이 계좌번호·Token 원문 금지와도 맞는다 —
 * 저장하지 않은 것은 샐 수 없다. 파일 Import 는 사용자가 올린 파일이라 사정이 다르다.
 *
 * <h2>POS·정산 원본도 이 테이블에 들어온다</h2>
 * BE-007·008·009 가 {@code record_type = 'POS_SALE'} 등으로 같은 테이블을 쓴다.
 * 중복 방어선은 소스 타입과 무관하게 성립한다 — 파일 유래 행은
 * {@code external_record_id} 가 null 이라 {@code source_record_fingerprint_uq} 에,
 * 제공자 거래는 {@code source_record_external_record_uq} 에 각각 걸린다.
 * 두 유니크가 모두 {@code data_source_id} 로 시작하므로 소스끼리 서로를 막지도 않는다.
 */
@Entity
@Table(name = "source_record")
public class SourceRecordEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "source_record_id", nullable = false)
	private Long sourceRecordId;

	@Column(name = "data_source_id", nullable = false)
	private long dataSourceId;

	@Column(name = "business_id", nullable = false)
	private long businessId;

	/**
	 * 제공자의 불변 원문 식별자. 구성 규칙은 field-mapping §1.1 이고
	 * <b>Adapter 가 이미 만들어 준다.</b> 여기서 다시 조립하지 않는다.
	 */
	@Column(name = "external_record_id", length = 255)
	private String externalRecordId;

	/**
	 * {@code external_record_id} 가 없을 때의 결정적 보조 키 (field-mapping §1.2).
	 *
	 * <p>{@code source_record_dedup_identity_ck} 때문에 둘 중 하나는 반드시 있어야 한다.
	 * 둘 다 없는 행은 무엇으로도 중복을 판정할 수 없어 재수집마다 새 행이 된다.
	 */
	@Column(name = "source_fingerprint", length = 255)
	private String sourceFingerprint;

	/** {@code BANK_TRANSACTION / POS_SALE / CARD_SETTLEMENT / DELIVERY_SETTLEMENT / LOAN / USER_INPUT}. */
	@Column(name = "record_type", nullable = false, length = 50)
	private String recordType;

	/** 원본의 거래 발생 시각. 제공자가 주지 않으면 NULL 이다 — 지어내지 않는다. */
	@Column(name = "occurred_at")
	private Instant occurredAt;

	@Column(name = "received_at", nullable = false)
	private Instant receivedAt;

	/** 제공자 포트 경로에서는 채우지 않는다 — 저장할 원본 전문이 없다. 클래스 javadoc 참고. */
	@Column(name = "payload_location", length = 500)
	private String payloadLocation;

	@Column(name = "payload_hash", length = 255)
	private String payloadHash;

	/**
	 * {@code RECEIVED / NORMALIZED / DUPLICATE / UPDATED / CANCELED / REVERSED /
	 * AMOUNT_MISMATCH / FAILED}.
	 *
	 * <p>이 작업은 {@link #RECEIVED} 만 쓴다. {@code NORMALIZED} 로 올리는 것은 BE-013 이다.
	 */
	@Column(name = "record_status", nullable = false, length = 30)
	private String recordStatus;

	@Column(name = "financial_account_id")
	private Long financialAccountId;

	/** 파일 유래일 때만. 계좌 수집에는 없다. */
	@Column(name = "import_file_id")
	private Long importFileId;

	/** 원본이 특정 매장으로 확정되지 않을 수 있어 NULL 을 허용한다. */
	@Column(name = "store_id")
	private Long storeId;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	/** 수집 직후의 상태. */
	static final String RECEIVED = "RECEIVED";

	/** 계좌 거래. {@code record_type} 주석의 첫 값이다. */
	static final String BANK_TRANSACTION = "BANK_TRANSACTION";

	protected SourceRecordEntity() {
	}

	/**
	 * 계좌 거래 원본 1건.
	 *
	 * @param externalRecordId Adapter 가 만든 값을 <b>그대로</b> 넘긴다. MOCK Seed 의
	 *     {@code {seedVersion}:{sourceType}:{sourceRecordId}} 인코딩이 여기 실려 오고,
	 *     가공하면 Seed 재적재 멱등이 깨진다
	 * @param sourceFingerprint {@code externalRecordId} 가 없을 때만. 둘 다 null 이면
	 *     {@code source_record_dedup_identity_ck} 가 INSERT 를 거부한다
	 * @param payloadHash 원본 payload 의 SHA-256. 제공자 포트 경로에서는 해시할 전문이 없어
	 *     언제나 {@code null} 이다 (클래스 javadoc)
	 * @param receivedAt 수집 시각. 시계는 application 이 읽어 넘긴다
	 */
	public static SourceRecordEntity bankTransaction(long businessId, long dataSourceId,
			Long financialAccountId, Long storeId, String externalRecordId, String sourceFingerprint,
			Instant occurredAt, String payloadHash, Instant receivedAt) {

		if (externalRecordId == null && sourceFingerprint == null) {
			// DB 가 어차피 막지만, 여기서 막으면 어느 거래인지 아는 자리에서 터진다.
			// 제약 위반으로 터지면 배치 전체가 죽고 메시지에는 행 번호밖에 없다.
			throw new IllegalArgumentException(
					"external_record_id 와 source_fingerprint 가 둘 다 없다 — 중복을 판정할 수단이 없는 원본이다");
		}
		SourceRecordEntity record = new SourceRecordEntity();
		record.businessId = businessId;
		record.dataSourceId = dataSourceId;
		record.financialAccountId = financialAccountId;
		record.storeId = storeId;
		record.externalRecordId = externalRecordId;
		record.sourceFingerprint = sourceFingerprint;
		record.recordType = BANK_TRANSACTION;
		record.occurredAt = occurredAt;
		record.payloadHash = payloadHash;
		record.recordStatus = RECEIVED;
		record.receivedAt = receivedAt;
		record.createdAt = receivedAt;
		record.updatedAt = receivedAt;
		return record;
	}

	public Long sourceRecordId() {
		return sourceRecordId;
	}

	public long dataSourceId() {
		return dataSourceId;
	}

	public long businessId() {
		return businessId;
	}

	public String externalRecordId() {
		return externalRecordId;
	}

	public String sourceFingerprint() {
		return sourceFingerprint;
	}

	public String recordType() {
		return recordType;
	}

	public Instant occurredAt() {
		return occurredAt;
	}

	public Instant receivedAt() {
		return receivedAt;
	}

	public String payloadHash() {
		return payloadHash;
	}

	public String recordStatus() {
		return recordStatus;
	}

	public Long financialAccountId() {
		return financialAccountId;
	}

	public Long storeId() {
		return storeId;
	}
}
