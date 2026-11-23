package com.ssafy.apseogage.financial.transaction.infrastructure;

import com.ssafy.apseogage.financial.integration.domain.Direction;
import com.ssafy.apseogage.financial.transaction.domain.CashFlowEventType;
import com.ssafy.apseogage.financial.transaction.domain.CashFlowSourceType;
import com.ssafy.apseogage.financial.transaction.domain.FlowStatus;
import com.ssafy.apseogage.financial.transaction.domain.TransactionCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * {@code financial.cash_flow_event} 한 행 — 모든 소스가 공통으로 변환돼 오는 자리
 * (FR-NORM-001).
 *
 * <p>테이블은 V1 에 있고 이 작업은 컬럼을 더하지 않는다. V9 가 더한 것은 재처리 멱등을
 * 막는 부분 유니크 하나뿐이다.
 *
 * <h2>쓰기는 이 엔티티로 하지 않는다</h2>
 * 적재는 {@link CashFlowEventRepository#insertIfAbsent} 의 {@code ON CONFLICT DO NOTHING}
 * 이 한다. "이미 있다" 를 예외가 아니라 <b>갱신 0</b> 으로 받아야 하기 때문이다 —
 * 재수집이 곧 백필이 되는 구조라 충돌은 예외가 아니라 일상이다.
 *
 * <p>그래도 엔티티를 두는 이유는 둘이다. {@code ddl-auto: validate} 가 이 매핑을 실제
 * 스키마와 대조해 주고(컬럼 이름·타입이 어긋나면 기동이 거부된다), 조회는 타입으로
 * 읽을 수 있다.
 *
 * <h2>대부분 enum 으로 매핑하되 두 컬럼은 문자열이다</h2>
 * {@code event_type}·{@code direction}·{@code flow_status}·{@code source_type}·
 * {@code category} 는 DB 주석의 허용값 그 자체라 enum 으로 둔다. 계약(TX-01)과의 어휘
 * 차이는 조회 API 가 응답을 만들 때 변환한다.
 *
 * <p>{@code classification_source} 와 {@code review_status} 만 {@code String} 이다.
 * <b>설계 선택이 아니라 임시 조치</b>이며 이유는 각 필드 주석에 있다 (OI-049).
 *
 * <h2>{@code jsonb} 세 컬럼</h2>
 * {@code classification_evidence} · {@code recurrence_rule} · {@code event_metadata} 는
 * {@code jsonb} 라 {@code @JdbcTypeCode(SqlTypes.JSON)} 이 필요하다. 없으면 PostgreSQL 이
 * {@code is of type jsonb but expression is of type character varying} 로 거부한다.
 * 엔티티는 문자열로 다루고 직렬화는 application 이 한다 — {@code SyncJobWriteEntity} 와
 * 같은 방식이다.
 */
@Entity
@Table(name = "cash_flow_event")
public class CashFlowEventEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "cash_flow_event_id", nullable = false)
	private Long cashFlowEventId;

	@Column(name = "business_id", nullable = false)
	private long businessId;

	/**
	 * 되짚어갈 원본. 사용자가 등록한 예정 수입·지출(BE-011)과 시나리오 이벤트는 원본이
	 * 없어 {@code null} 이다. 변환으로 만들어진 이벤트는 반드시 있다 (FR-NORM-001).
	 */
	@Column(name = "source_record_id")
	private Long sourceRecordId;

	@Enumerated(EnumType.STRING)
	@Column(name = "event_type", nullable = false, length = 50)
	private CashFlowEventType eventType;

	@Enumerated(EnumType.STRING)
	@Column(name = "direction", nullable = false, length = 10)
	private Direction direction;

	/** 원 단위 정수 절댓값. {@code cash_flow_event_amount_ck} 가 음수를 막는다. */
	@Column(name = "amount", nullable = false)
	private long amount;

	@Enumerated(EnumType.STRING)
	@Column(name = "flow_status", nullable = false, length = 20)
	private FlowStatus flowStatus;

	@Column(name = "occurred_at")
	private Instant occurredAt;

	@Column(name = "expected_at")
	private Instant expectedAt;

	@Enumerated(EnumType.STRING)
	@Column(name = "category", length = 50)
	private TransactionCategory category;

	@Column(name = "description", length = 255)
	private String description;

	@Enumerated(EnumType.STRING)
	@Column(name = "source_type", nullable = false, length = 50)
	private CashFlowSourceType sourceType;

	/** BR-001 — POS 매출은 매출 발생 정보이며 계좌 현금 유입이 아니다. */
	@Column(name = "affects_cash_balance", nullable = false)
	private boolean affectsCashBalance;

	@Column(name = "is_excluded", nullable = false)
	private boolean excluded;

	@Column(name = "is_one_time", nullable = false)
	private boolean oneTime;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Column(name = "counterparty_name", length = 255)
	private String counterpartyName;

	/** {@code classification_rule.merchant_name_normalized} 와 맞춰야 하는 값. */
	@Column(name = "counterparty_name_normalized", length = 255)
	private String counterpartyNameNormalized;

	/**
	 * <b>임시 조치다. OI-049 어휘 통일 시 {@code ClassificationSource} enum 매핑으로 되돌린다.</b>
	 *
	 * <p>이 컬럼에 두 어휘가 섞여 들어온다. BE-012 의 {@code TransactionClassificationWriter}
	 * 가 계약 어휘({@code USER_INPUT})를 쓰고, 이 작업의 변환은 V1 주석 어휘
	 * ({@code UNCLASSIFIED})를 쓴다. 두 컬럼 어디에도 CHECK 제약이 없어 DB 도 막지 않는다.
	 *
	 * <p>{@code @Enumerated(EnumType.STRING)} 으로 두면 <b>정상적으로 쓰인 행을 읽을 때
	 * 조회 전체가 터진다</b> — 한 건이 아니라 그 행을 포함하는 결과 집합 전부다.
	 * 읽기의 타입 검증이 주는 값보다 그 손해가 크다.
	 *
	 * <p>쓰기 쪽 검증은 그대로다. {@code NormalizedCashFlow} 가 enum 으로 받아 불변식을
	 * 확인하고, 적재 직전에 {@code name()} 으로 문자열을 만든다.
	 */
	@Column(name = "classification_source", nullable = false, length = 20)
	private String classificationSource;

	@Column(name = "classification_confidence", precision = 5, scale = 4)
	private BigDecimal classificationConfidence;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "classification_evidence")
	private String classificationEvidence;

	@Column(name = "user_confirmed", nullable = false)
	private boolean userConfirmed;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "recurrence_rule")
	private String recurrenceRule;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "event_metadata")
	private String eventMetadata;

	/**
	 * <b>임시 조치다. OI-049 어휘 통일 시 {@code ReviewStatus} enum 매핑으로 되돌린다.</b>
	 *
	 * <p>{@code classification_source} 와 같은 이유다 — 허용값 밖 문자열
	 * ({@code CONFIRMED} 등)이 이미 들어와 있고 CHECK 제약이 없다.
	 */
	@Column(name = "review_status", nullable = false, length = 20)
	private String reviewStatus;

	@Column(name = "store_id")
	private Long storeId;

	@Column(name = "public_id", nullable = false, length = 40)
	private String publicId;

	protected CashFlowEventEntity() {
	}

	public Long cashFlowEventId() {
		return cashFlowEventId;
	}

	public long businessId() {
		return businessId;
	}

	public Long sourceRecordId() {
		return sourceRecordId;
	}

	public CashFlowEventType eventType() {
		return eventType;
	}

	public Direction direction() {
		return direction;
	}

	public long amount() {
		return amount;
	}

	public FlowStatus flowStatus() {
		return flowStatus;
	}

	public Instant occurredAt() {
		return occurredAt;
	}

	public Instant expectedAt() {
		return expectedAt;
	}

	public TransactionCategory category() {
		return category;
	}

	public String description() {
		return description;
	}

	public CashFlowSourceType sourceType() {
		return sourceType;
	}

	public boolean affectsCashBalance() {
		return affectsCashBalance;
	}

	public boolean excluded() {
		return excluded;
	}

	public boolean oneTime() {
		return oneTime;
	}

	public String counterpartyName() {
		return counterpartyName;
	}

	public String counterpartyNameNormalized() {
		return counterpartyNameNormalized;
	}

	/** 저장된 문자열 그대로. 어휘가 둘이라 enum 으로 좁히지 않는다 — 필드 주석 참고. */
	public String classificationSource() {
		return classificationSource;
	}

	public BigDecimal classificationConfidence() {
		return classificationConfidence;
	}

	public boolean userConfirmed() {
		return userConfirmed;
	}

	public String eventMetadata() {
		return eventMetadata;
	}

	/** 저장된 문자열 그대로. 필드 주석 참고. */
	public String reviewStatus() {
		return reviewStatus;
	}

	public Long storeId() {
		return storeId;
	}

	public String publicId() {
		return publicId;
	}
}
