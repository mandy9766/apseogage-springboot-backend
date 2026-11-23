package com.ssafy.apseogage.financial.datasource.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * {@code financial.data_source} 한 행.
 *
 * <h2>enum 컬럼을 {@code @Enumerated} 로 매핑하지 않는다</h2>
 * {@code source_type}·{@code connection_status}·{@code provider} 는 전부 {@code String}
 * 이다. {@code @Enumerated(STRING)} 을 쓰면 Hibernate 가 모르는 값에서
 * {@code IllegalArgumentException} 을 던지는데, 그러면 계약 밖 값 하나가
 * <b>DS-01 목록 전체를 500 으로 만든다.</b> 완료 기준이 금지하는 실패다.
 *
 * <p>변환은 {@code SourceKind.fromStorage} 등 {@link java.util.Optional} 을 돌려주는
 * 도메인 쪽 함수가 맡는다 — 거기서 "모르는 값" 을 값으로 다룰 수 있다.
 *
 * <h2>계좌번호 원문 필드가 없다</h2>
 * 이 테이블에는 애초에 그런 컬럼이 없고, 앞으로도 만들지 않는다 (NFR-006).
 * 계좌 식별은 {@code financial_account.account_number_masked} 와
 * {@code account_verification.account_identity_hash} 로만 한다.
 *
 * <p>{@code ddl-auto: validate} 라서 여기 적은 컬럼이 실제 DDL 과 다르면 기동에 실패한다.
 */
@Entity
@Table(name = "data_source")
public class DataSourceEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "data_source_id", nullable = false)
	private Long dataSourceId;

	/** 권한 경계. 모든 조회가 이 값으로 격리된다. */
	@Column(name = "business_id", nullable = false)
	private long businessId;

	/** 분석 단위. 사업자 공용 계좌면 null 이다. */
	@Column(name = "store_id")
	private Long storeId;

	@Column(name = "public_id", nullable = false, length = 40)
	private String publicId;

	/** {@code BANK_ACCOUNT / POS / CARD_SETTLEMENT / DELIVERY_SETTLEMENT / LOAN / MANUAL}. */
	@Column(name = "source_type", nullable = false, length = 50)
	private String sourceType;

	/** {@code CONNECTING / CONNECTED / PARTIAL / FAILED / DISCONNECTED}. */
	@Column(name = "connection_status", nullable = false, length = 20)
	private String connectionStatus;

	@Column(name = "provider", length = 50)
	private String provider;

	@Column(name = "is_mock", nullable = false)
	private boolean mock;

	@Column(name = "seed_version", length = 50)
	private String seedVersion;

	@Column(name = "collection_start_at")
	private Instant collectionStartAt;

	@Column(name = "collection_end_at")
	private Instant collectionEndAt;

	@Column(name = "last_success_at")
	private Instant lastSuccessAt;

	@Column(name = "last_error_code", length = 100)
	private String lastErrorCode;

	@Column(name = "last_error_message", length = 500)
	private String lastErrorMessage;

	/**
	 * 자격증명 저장소 참조 키만 담는다. 원문은 저장하지 않는다 (NFR-008).
	 *
	 * <p>계좌 경로는 비어 있다 — OI-005 Q1 이 D(저장하지 않고 재획득)로 확정돼
	 * 참조할 저장소가 없다.
	 */
	@Column(name = "credential_ref", length = 255)
	private String credentialRef;

	@Column(name = "token_expires_at")
	private Instant tokenExpiresAt;

	@Column(name = "external_merchant_id", length = 255)
	private String externalMerchantId;

	@Column(name = "external_merchant_name", length = 100)
	private String externalMerchantName;

	@Column(name = "external_business_number", length = 20)
	private String externalBusinessNumber;

	@Column(name = "provides_item_level_sales", nullable = false)
	private boolean providesItemLevelSales;

	@Column(name = "connected_at")
	private Instant connectedAt;

	@Column(name = "disconnected_at")
	private Instant disconnectedAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected DataSourceEntity() {
	}

	/**
	 * DS-02 가 만드는 신규 소스.
	 *
	 * <p>{@code connection_status} 를 인자로 받지 않는다 — DS-02 의 결과는 언제나
	 * {@code CONNECTED} 다 ({@code ds.md}: "소유 확인이 끝난 신규 소스는 CONNECTED").
	 * 인자로 열어 두면 호출부가 {@code CONNECTING} 을 넣어 Initial Sync 를 시작한 것처럼
	 * 보이게 만들 수 있다.
	 */
	public static DataSourceEntity connected(long businessId, Long storeId, String publicId,
			String sourceType, String provider, boolean mock, String seedVersion, Instant now) {

		DataSourceEntity entity = new DataSourceEntity();
		entity.businessId = businessId;
		entity.storeId = storeId;
		entity.publicId = publicId;
		entity.sourceType = sourceType;
		entity.connectionStatus = "CONNECTED";
		entity.provider = provider;
		entity.mock = mock;
		entity.seedVersion = seedVersion;
		entity.providesItemLevelSales = false;
		entity.connectedAt = now;
		entity.createdAt = now;
		entity.updatedAt = now;
		return entity;
	}

	/**
	 * DS-04 재연결 성공.
	 *
	 * <p><b>수집 이력을 건드리지 않는다</b> — {@code collection_start_at}·
	 * {@code collection_end_at}·{@code last_success_at} 를 그대로 둔다 (FR-DATA-016).
	 * 초기화하면 이미 수집한 구간을 다시 받아야 하고, 그 사이 제공자가 이력을 줄이면
	 * 영영 복구할 수 없다.
	 */
	public void markReconnected(Instant now) {
		this.connectionStatus = "CONNECTED";
		this.connectedAt = now;
		this.disconnectedAt = null;
		this.lastErrorCode = null;
		this.lastErrorMessage = null;
		this.updatedAt = now;
	}

	/** Non-secret identity reference proving connection under the business-scoped provider account. */
	public void bindProviderIdentity(String reference) { this.credentialRef = reference; }
	public String credentialRef() { return credentialRef; }

	/** DS-05 연결 해제. 수집 이력과 거래는 그대로 둔다. */
	public void markDisconnected(Instant now) {
		this.connectionStatus = "DISCONNECTED";
		this.disconnectedAt = now;
		this.updatedAt = now;
	}

	public Long dataSourceId() {
		return dataSourceId;
	}

	public long businessId() {
		return businessId;
	}

	public Long storeId() {
		return storeId;
	}

	public String publicId() {
		return publicId;
	}

	public String sourceType() {
		return sourceType;
	}

	public String connectionStatus() {
		return connectionStatus;
	}

	public String provider() {
		return provider;
	}

	public boolean mock() {
		return mock;
	}

	public String seedVersion() {
		return seedVersion;
	}

	public Instant collectionStartAt() {
		return collectionStartAt;
	}

	public Instant collectionEndAt() {
		return collectionEndAt;
	}

	public Instant lastSuccessAt() {
		return lastSuccessAt;
	}

	public String lastErrorCode() {
		return lastErrorCode;
	}

	public String lastErrorMessage() {
		return lastErrorMessage;
	}

	public String externalMerchantName() {
		return externalMerchantName;
	}

	public Instant connectedAt() {
		return connectedAt;
	}

	public Instant createdAt() {
		return createdAt;
	}
}
