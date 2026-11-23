package com.ssafy.apseogage.financial.pattern.infrastructure;

import com.ssafy.apseogage.financial.pattern.domain.CandidateKey;
import com.ssafy.apseogage.financial.pattern.domain.CandidateReview;
import com.ssafy.apseogage.financial.pattern.domain.CategoryJudgement;
import com.ssafy.apseogage.financial.pattern.domain.ClassificationSource;
import com.ssafy.apseogage.financial.pattern.domain.DetectedCandidate;
import com.ssafy.apseogage.financial.pattern.domain.Direction;
import com.ssafy.apseogage.financial.pattern.domain.Frequency;
import com.ssafy.apseogage.financial.pattern.domain.PatternStatus;
import com.ssafy.apseogage.financial.pattern.domain.RecurringCategory;
import com.ssafy.apseogage.financial.pattern.domain.ReviewReason;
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
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * {@code financial.recurring_pattern} 한 행 (BE-012).
 *
 * <h2>왜 {@code domain/} 이 아니라 여기인가</h2>
 * 이 저장소의 다른 {@code @Entity} 는 모두 {@code {기능}/domain/} 에 있다. 그 클래스들은
 * <b>그 자체가 도메인 모델</b>이라서다 — {@code SimulationRun} 말고 실행을 표현하는 다른
 * 타입이 없다.
 *
 * <p>여기는 다르다. 반복 후보의 도메인 모델은 이미 있다 —
 * {@link DetectedCandidate}(1 층) · {@link CategoryJudgement}(2 층) ·
 * {@link CandidateReview}(합성). 전부 {@code record} 이고 순수하다. 이 클래스는 그
 * 모델을 <b>테이블 한 행의 모양으로 옮긴 두 번째 표현</b>이지 세 번째 도메인 모델이
 * 아니다. 그런 코드는 {@code pattern/README.md} 의 표대로 {@code infrastructure/} 다.
 *
 * <p>기술적으로도 {@code domain/} 에 둘 수 없다. {@code record} 는 {@code @Entity} 가
 * 될 수 없고(무인자 생성자·가변 필드가 필요하다), {@code pattern.domain} 은 결정론을
 * 위해 프레임워크를 들이지 않기로 한 계층이다. Simulation 이 같은 판단을 이미
 * 규칙으로 적어 두었다 — <i>"@Entity 를 붙이는 순간 도메인 모델이 테이블 구조에
 * 묶인다"</i>({@code simulation} 의 {@code ArchitectureRulesTest}). 그쪽은 순수 계층이
 * {@code engine.domain}, 저장 계층이 {@code run.domain} 으로 <b>기능이 갈리지만</b>,
 * 여기서는 {@code pattern/README.md} 가 두 테이블을 이 기능의 소유로 못박았으므로
 * 기능을 쪼개지 않고 레이어로 나눈다.
 *
 * <h2>연관관계를 만들지 않는다</h2>
 * 근거 거래는 {@link RecurringPatternEventEntity} 가 별도로 들고 FK 는 {@code long}
 * 컬럼이다. 저장소 전체가 그렇게 되어 있다 — {@code SimulationResult} 도
 * {@code simulationRunId} 를 {@code long} 으로 갖고 조회는 JPQL 조인으로 한다.
 * {@code open-in-view: false} 라 지연 로딩이 뷰까지 열려 있지 않고, 연관을 걸면
 * 트랜잭션 밖에서 터지는 경로가 생긴다.
 */
@Entity
@Table(name = "recurring_pattern")
public class RecurringPatternEntity {

	/** {@code category_reason} 컬럼 길이. V2 의 {@code VARCHAR(500)} 이다. */
	static final int REASON_MAX_LENGTH = 500;

	/**
	 * 탐지가 쓰는 반복 간격.
	 *
	 * <p>탐지는 {@link CandidateKey} 하나당 후보 하나를 만들고 주기의 배수를 판정하지
	 * 않는다 — "격주" 와 "매주" 를 가르려면 간격 12~16 일 구간을 새로 정의해야 하는데
	 * {@link com.ssafy.apseogage.financial.pattern.domain.Periodicity} 는 그 구간을
	 * 비워 두었다. 컬럼이 {@code NOT NULL} 이므로 1 을 쓴다.
	 */
	private static final int DETECTED_INTERVAL = 1;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "recurring_pattern_id", nullable = false)
	private Long recurringPatternId;

	@Column(name = "public_id", nullable = false, unique = true, length = 40)
	private String publicId;

	@Column(name = "business_id", nullable = false)
	private long businessId;

	/** 사업자 공용 고정비는 매장에 매이지 않는다 — {@code NULL} 이 정상값이다. */
	@Column(name = "store_id")
	private Long storeId;

	@Enumerated(EnumType.STRING)
	@Column(name = "direction", nullable = false, length = 10)
	private Direction direction;

	@Enumerated(EnumType.STRING)
	@Column(name = "frequency", nullable = false, length = 20)
	private Frequency frequency;

	@Column(name = "interval_value", nullable = false)
	private int intervalValue;

	@Column(name = "merchant_name_normalized", length = 255)
	private String merchantNameNormalized;

	@Column(name = "average_amount", nullable = false)
	private long averageAmount;

	/** 금액의 표본표준편차. {@code MIXED_AMOUNTS} 판정의 근거 숫자. {@code V1} 시절 행은 {@code null} */
	@Column(name = "amount_variance")
	private Long amountVariance;

	/** 사용자 확정 금액 (FR-NORM-008). {@code REC-02} 가 채운다. {@code averageAmount} 를 덮지 않는다 */
	@Column(name = "confirmed_amount")
	private Long confirmedAmount;

	/** {@code MONTHLY} 가 아니면 {@code null} 이다. */
	@Column(name = "expected_day")
	private Integer expectedDay;

	@Column(name = "occurrence_count", nullable = false)
	private int occurrenceCount;

	/** 탐지 시점 마지막 관찰일. {@code WEEKLY} 다음 발생일 계산의 시작점. {@code V1} 시절 행은 {@code null} */
	@Column(name = "last_occurred_on")
	private LocalDate lastOccurredOn;

	/**
	 * 급여성 반복 수취인 수 (FR-NORM-007). <b>직원 수가 아니다.</b>
	 *
	 * <p>{@code null} 은 "여러 수취인 묶음으로 산출되지 않았다" 다. 급여가 없다는 뜻이
	 * 아니다 — 수취인이 한 명인 가게의 급여도 {@code PAYROLL} 이지만 이 값은 {@code null} 이다.
	 */
	@Column(name = "payee_count")
	private Integer payeeCount;

	/** 반복성 탐지 신뢰도. 분류 신뢰도와 다른 값이다 (BR-043). */
	@Column(name = "confidence", precision = 5, scale = 4)
	private BigDecimal confidence;

	@Enumerated(EnumType.STRING)
	@Column(name = "pattern_status", nullable = false, length = 20)
	private PatternStatus patternStatus;

	/**
	 * Rule/AI 추정 분류.
	 *
	 * <p>판정하지 못했으면 {@code NULL} 이 아니라
	 * {@link RecurringCategory#UNCLASSIFIED} 를 쓴다 (V2 컬럼 주석). {@code NULL} 은
	 * V2 이전에 만들어진 행의 표현이다.
	 */
	@Enumerated(EnumType.STRING)
	@Column(name = "suggested_category", length = 50)
	private RecurringCategory suggestedCategory;

	/** 사용자가 확정한 분류 (FR-NORM-008). {@code REC-02} 가 채운다. */
	@Enumerated(EnumType.STRING)
	@Column(name = "confirmed_category", length = 50)
	private RecurringCategory confirmedCategory;

	@Enumerated(EnumType.STRING)
	@Column(name = "category_source", nullable = false, length = 20)
	private ClassificationSource categorySource;

	@Column(name = "category_confidence", precision = 5, scale = 4)
	private BigDecimal categoryConfidence;

	@Column(name = "category_reason", length = REASON_MAX_LENGTH)
	private String categoryReason;

	/**
	 * 규칙이 걸렸으나 채택하지 않은 분류 (FR-NORM-009, FR-NORM-011).
	 *
	 * <p>{@code VARCHAR(50)[]} 다. enum 이름만 저장하므로 배열이고, 변환은 {@link #alternativeCategories()}
	 * 가 한다 — enum 배열을 Hibernate 에 직접 맡기지 않는 이유는 그 매핑을 이 프로젝트에서
	 * 검증한 적이 없기 때문이다. 문자열 배열은 {@code ddl-auto: validate} 가 잠근다.
	 */
	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(name = "alternative_categories")
	private String[] alternativeCategories;

	/** 사용자 지정 명칭. {@code REC-02} 가 채운다. */
	@Column(name = "label", length = 100)
	private String label;

	@Column(name = "needs_review", nullable = false)
	private boolean needsReview;

	@Enumerated(EnumType.STRING)
	@Column(name = "review_reason", length = 50)
	private ReviewReason reviewReason;

	/** 반복 종료 예정일. 탐지는 만들지 않는다 (BR-013). {@code REC-02} 가 채운다. */
	@Column(name = "ends_at")
	private LocalDate endsAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected RecurringPatternEntity() {
		// JPA
	}

	/**
	 * 탐지·분류 결과를 한 행으로 조립한다.
	 *
	 * <p>세 산출물이 여기서 만난다. {@code candidate} 는 숫자를, {@code judgement} 는
	 * 의미를, {@code review} 는 둘을 합친 확인 상태를 준다 (제1원칙).
	 *
	 * @param publicId  발급된 {@code rp_} 식별자
	 * @param candidate 1 층 산출물
	 * @param judgement 2 층 산출물. {@link ClassificationSource#USER_INPUT} 은 받지 않는다
	 * @param review     {@link CandidateReview#of} 가 만든 확인 상태
	 * @param payeeCount 급여성 묶음의 수취인 수. 묶음이 아니면 {@code null}.
	 *                   묶기({@code PayeeClusterer})는 후보 여러 개를 보는 3 번째 산출물이라
	 *                   {@code candidate} 안에 없고 따로 받는다
	 * @param now        생성 시각. 도메인이 시계를 읽지 않으므로 밖에서 받는다
	 */
	public static RecurringPatternEntity detected(String publicId, DetectedCandidate candidate,
			CategoryJudgement judgement, CandidateReview review, Integer payeeCount, Instant now) {

		Objects.requireNonNull(publicId, "publicId");
		Objects.requireNonNull(candidate, "candidate");
		Objects.requireNonNull(judgement, "judgement");
		Objects.requireNonNull(review, "review");
		Objects.requireNonNull(now, "now");
		if (payeeCount != null && payeeCount < 2) {
			// DB CHECK 와 같은 규칙이다. 여기서 막으면 어느 후보가 문제인지 바로 안다.
			throw new IllegalArgumentException("수취인 수는 묶음일 때만 있고 묶음은 2 명 이상이다: " + payeeCount);
		}

		// category_source 는 "추정을 누가 했는가" 이고 사용자 확정은 confirmed_category 로
		// 표현한다 (V2 컬럼 주석). USER_INPUT 을 넣으면 DB CHECK 가 거절하는데, 그때는
		// 어느 후보가 문제인지 알기 어렵다. 여기서 막는다.
		if (judgement.source() == ClassificationSource.USER_INPUT) {
			throw new IllegalArgumentException(
					"category_source 는 추정 출처다. 사용자 확정은 confirmed_category 로 남긴다 "
							+ "(FR-NORM-008)");
		}

		CandidateKey key = candidate.key();
		RecurringPatternEntity entity = new RecurringPatternEntity();
		entity.publicId = publicId;
		entity.businessId = key.group().businessId();
		entity.storeId = key.group().storeId();
		entity.direction = key.group().direction();
		entity.frequency = key.frequency();
		entity.intervalValue = DETECTED_INTERVAL;
		entity.merchantNameNormalized = key.group().merchantNameNormalized();

		entity.averageAmount = candidate.averageAmount();
		entity.amountVariance = candidate.amountVariance();
		entity.expectedDay = candidate.periodicity().expectedDayOfMonth();
		entity.occurrenceCount = candidate.occurrenceCount();
		entity.lastOccurredOn = candidate.lastOccurredOn();
		entity.confidence = candidate.detectionConfidence();
		entity.payeeCount = payeeCount;

		entity.patternStatus = PatternStatus.DETECTED;
		entity.suggestedCategory = judgement.category();
		entity.categorySource = judgement.source();
		entity.categoryConfidence = judgement.confidence();
		entity.categoryReason = fitReason(judgement.reason());
		entity.alternativeCategories = judgement.alternatives().stream()
				.map(Enum::name)
				.toArray(String[]::new);

		entity.needsReview = review.needsReview();
		entity.reviewReason = review.reason();

		entity.createdAt = now;
		entity.updatedAt = now;
		return entity;
	}

	/**
	 * 사용자의 확인·수정·제외를 적용한다 ({@code REC-02}, FR-NORM-006).
	 *
	 * <h2>추정값을 덮지 않는다</h2>
	 * 확정 분류·금액은 {@code confirmed_*} 에 따로 쓴다. {@code suggested_category} ·
	 * {@code average_amount} 는 탐지값 그대로 남아 되돌리기의 원본이 된다 (FR-NORM-010).
	 *
	 * <h2>{@code null} 은 "변경 없음" 이다</h2>
	 * {@code PATCH} 이므로 보내지 않은 필드는 건드리지 않는다. 계약에서 {@code category} 만
	 * {@code MODIFIED} 일 때 필수이고 나머지는 선택이다.
	 *
	 * <p>상태 검사는 호출자가 먼저 한다 — 여기서 던지면 어느 오류 코드로 내릴지를 이
	 * 계층이 알아야 한다. {@link #isProcessed()} 를 보고 {@code 409} 를 만드는 것은
	 * application 의 몫이다. 그래도 마지막 방어로 한 번 더 막는다.
	 *
	 * @param decision {@link PatternStatus#CONFIRMED} · {@link PatternStatus#MODIFIED} ·
	 *                 {@link PatternStatus#EXCLUDED} 중 하나
	 * @param category 확정 분류. {@code MODIFIED} 면 필수
	 * @param amount   확정 금액(원). 음수는 받지 않는다 — DB CHECK 와 같은 규칙이다
	 * @param label    사용자 지정 명칭
	 * @param endsAt   반복 종료 예정일
	 * @param now      갱신 시각. 도메인이 시계를 읽지 않으므로 밖에서 받는다
	 */
	public void applyDecision(PatternStatus decision, RecurringCategory category,
			Long amount, String label, LocalDate endsAt, Instant now) {

		Objects.requireNonNull(decision, "decision");
		Objects.requireNonNull(now, "now");
		if (decision == PatternStatus.DETECTED) {
			throw new IllegalArgumentException("DETECTED 는 탐지가 만드는 값이지 사용자의 결정이 아니다");
		}
		if (isProcessed()) {
			throw new IllegalStateException("이미 처리한 후보다: " + publicId + " / " + patternStatus);
		}
		if (decision == PatternStatus.MODIFIED && category == null) {
			throw new IllegalArgumentException("MODIFIED 는 확정 분류가 있어야 한다");
		}
		if (amount != null && amount < 0) {
			throw new IllegalArgumentException("금액은 원 단위 0 이상이다: " + amount);
		}

		this.patternStatus = decision;
		if (category != null) {
			this.confirmedCategory = category;
		} else if (decision == PatternStatus.CONFIRMED && confirmedCategory == null) {
			// "제시된 내용 그대로 확정" 도 사용자의 결정이다. 추정값을 확정값으로 옮겨
			// 적어야 그 결정이 데이터에 남는다 (FR-NORM-008, BR-004).
			//
			// 상태만 CONFIRMED 로 두면 재동기화가 suggested_category 를 갱신할 때
			// 사용자가 받아들인 분류가 조용히 바뀐다. classificationSource 도
			// USER_INPUT 이 아니라 MERCHANT_RULE 로 내려가 계약과 어긋난다.
			//
			// 확정과 수정의 구분은 pattern_status 가 계속 한다.
			this.confirmedCategory = suggestedCategory != null
					? suggestedCategory
					: RecurringCategory.UNCLASSIFIED;
		}
		if (amount != null) {
			this.confirmedAmount = amount;
		}
		if (label != null) {
			this.label = label;
		}
		if (endsAt != null) {
			this.endsAt = endsAt;
		}
		this.updatedAt = now;
		recomputeReview();
	}

	/**
	 * 사용자 결정 뒤에 <b>남아 있는</b> 검토 사유를 다시 정한다 (FR-NORM-013).
	 *
	 * <p>사용자가 분류를 정했는데도 <i>"미분류라 확인이 필요하다"</i> 가 남으면,
	 * {@code REC-01} 이 그 후보를 다시 확인 목록 맨 위에 올리고 사용자는 다시 누를 수
	 * 없다({@code 409}). 그래서 결정 뒤에 사유를 재계산한다.
	 *
	 * <h2>무엇이 해소되고 무엇이 남는가</h2>
	 * <table>
	 *   <tr><td>{@code UNCLASSIFIED}</td><td>분류를 정했으면 해소</td></tr>
	 *   <tr><td>{@code LOW_CONFIDENCE}</td><td>사용자가 판단했으므로 해소 — 엔진 신뢰도를 더 물을 이유가 없다</td></tr>
	 *   <tr><td>{@code MIXED_AMOUNTS}</td><td><b>남는다.</b> 분류를 고쳐도 금액이 흩어진 사실은 그대로다</td></tr>
	 *   <tr><td>{@code PAYEE_COUNT_UNCERTAIN}</td><td><b>남는다.</b> 수취인 수는 분류와 다른 질문이다</td></tr>
	 * </table>
	 *
	 * <p>{@code EXCLUDED} 는 전부 해소한다 — 반복이 아니라고 했으니 더 물을 것이 없다.
	 *
	 * <p>저장된 사유가 하나뿐이라 "원래 무엇이 걸렸는지" 를 되살릴 수 없지만, {@code V3}
	 * 가 {@code amount_variance} 와 {@code payee_count} 를 저장하므로 <b>사실에서 다시
	 * 판정</b>할 수 있다. 우선순위는 {@link CandidateReview} 의 것을 그대로 쓴다.
	 */
	private void recomputeReview() {
		if (patternStatus == PatternStatus.EXCLUDED) {
			needsReview = false;
			reviewReason = null;
			return;
		}

		ReviewReason unclassified = effectiveCategory() == RecurringCategory.UNCLASSIFIED
				? ReviewReason.UNCLASSIFIED
				: null;
		// V1 시절 행은 amount_variance 가 없다. 모르는 것을 섞였다고 하지 않는다 (BR-013).
		ReviewReason mixed = amountVariance != null
				&& DetectedCandidate.amountsLookMixed(amountVariance, averageAmount)
				? ReviewReason.MIXED_AMOUNTS
				: null;
		ReviewReason payee = payeeCount != null ? ReviewReason.PAYEE_COUNT_UNCERTAIN : null;

		CandidateReview review = CandidateReview.strongest(payee, mixed, unclassified);
		needsReview = review.needsReview();
		reviewReason = review.reason();
	}

	/** 사용자가 이미 답한 후보인가. {@code DETECTED} 만 아직 답하지 않은 상태다. */
	public boolean isProcessed() {
		return patternStatus != PatternStatus.DETECTED;
	}

	public boolean isEvidenceChanged() {
		return reviewReason == ReviewReason.EVIDENCE_CHANGED;
	}

	/** Rule 미분류 후보에 AI 제안을 기록한다. 사용자 확정 컬럼은 절대 쓰지 않는다. */
	public void applyAiSuggestion(RecurringCategory category, int confidenceBasisPoints,
			String reason, Instant now) {
		Objects.requireNonNull(category, "category");
		Objects.requireNonNull(reason, "reason");
		Objects.requireNonNull(now, "now");
		if (isProcessed() || isEvidenceChanged() || confirmedCategory != null
				|| categorySource != ClassificationSource.MERCHANT_RULE
				|| effectiveCategory() != RecurringCategory.UNCLASSIFIED) {
			throw new IllegalStateException("AI가 덮어쓸 수 없는 후보다: " + publicId);
		}
		if (category == RecurringCategory.OTHER || confidenceBasisPoints < 0
				|| confidenceBasisPoints > 10_000) {
			throw new IllegalArgumentException("AI 분류 결과가 허용 범위를 벗어났다");
		}

		boolean belowThreshold = confidenceBasisPoints < CategoryJudgement.UNCLASSIFIED_THRESHOLD;
		this.suggestedCategory = belowThreshold ? RecurringCategory.UNCLASSIFIED : category;
		this.categorySource = ClassificationSource.AI_INTERPRETED;
		this.categoryConfidence = BigDecimal.valueOf(confidenceBasisPoints, 4);
		this.categoryReason = fitReason(reason.strip());
		this.needsReview = true;
		ReviewReason aiReason = belowThreshold || category == RecurringCategory.UNCLASSIFIED
				|| confidenceBasisPoints >= CategoryJudgement.AUTO_APPLY_THRESHOLD
				? ReviewReason.UNCLASSIFIED
				: ReviewReason.LOW_CONFIDENCE;
		this.reviewReason = CandidateReview.strongest(
				reviewReason == ReviewReason.MIXED_AMOUNTS || reviewReason == ReviewReason.PAYEE_COUNT_UNCERTAIN
						? reviewReason : null,
				payeeCount != null ? ReviewReason.PAYEE_COUNT_UNCERTAIN : null,
				amountVariance != null && DetectedCandidate.amountsLookMixed(amountVariance, averageAmount)
						? ReviewReason.MIXED_AMOUNTS : null, aiReason).reason();
		this.updatedAt = now;
	}

	/** Refresh only an unanswered candidate, advancing the existing timestamp as a revision boundary. */
	public void refreshDetection(DetectedCandidate candidate, CategoryJudgement judgement,
			CandidateReview review, Integer payees, Instant now) {
		if (isProcessed() || isEvidenceChanged() || confirmedCategory != null) throw new IllegalStateException("사용자 결정은 갱신하지 않는다");
		var fresh = detected(publicId, candidate, judgement, review, payees, now);
		averageAmount = fresh.averageAmount;
		amountVariance = fresh.amountVariance;
		expectedDay = fresh.expectedDay;
		occurrenceCount = fresh.occurrenceCount;
		lastOccurredOn = fresh.lastOccurredOn;
		confidence = fresh.confidence;
		payeeCount = fresh.payeeCount;
		suggestedCategory = fresh.suggestedCategory;
		categorySource = fresh.categorySource;
		categoryConfidence = fresh.categoryConfidence;
		categoryReason = fresh.categoryReason;
		alternativeCategories = fresh.alternativeCategories;
		needsReview = fresh.needsReview;
		reviewReason = fresh.reviewReason;
		updatedAt = now.isAfter(updatedAt) ? now : updatedAt.plusNanos(1000);
	}

	/** Existing timestamp also records the bounded automatic attempt order; no AI result is assumed. */
	public void recordAiAttempt(Instant now) {
		updatedAt = now.isAfter(updatedAt) ? now : updatedAt.plusNanos(1000);
	}

	/**
	 * 분류 근거를 컬럼 길이에 맞춘다.
	 *
	 * <p>PostgreSQL 은 {@code VARCHAR} 초과를 잘라주지 않고 {@code 22001} 로 거절한다.
	 * 근거 문장 하나 때문에 후보 저장 전체가 실패하는 것은 균형이 맞지 않으므로 자른다 —
	 * V2 컬럼 주석이 <i>"앱 레이어에서 자른다"</i> 고 정한 지점이 여기다.
	 *
	 * <p>잘랐다는 사실은 남긴다. 말줄임표 없이 자르면 사용자가 문장이 원래 그렇게 끝난
	 * 줄 안다.
	 */
	private static String fitReason(String reason) {
		if (reason.length() <= REASON_MAX_LENGTH) {
			return reason;
		}
		return reason.substring(0, REASON_MAX_LENGTH - 1) + "…";
	}

	public Long getRecurringPatternId() {
		return recurringPatternId;
	}

	public String getPublicId() {
		return publicId;
	}

	public long getBusinessId() {
		return businessId;
	}

	public Long getStoreId() {
		return storeId;
	}

	public Direction getDirection() {
		return direction;
	}

	public Frequency getFrequency() {
		return frequency;
	}

	public int getIntervalValue() {
		return intervalValue;
	}

	public String getMerchantNameNormalized() {
		return merchantNameNormalized;
	}

	public long getAverageAmount() {
		return averageAmount;
	}

	public Long getAmountVariance() {
		return amountVariance;
	}

	public Long getConfirmedAmount() {
		return confirmedAmount;
	}

	public LocalDate getLastOccurredOn() {
		return lastOccurredOn;
	}

	public Integer getPayeeCount() {
		return payeeCount;
	}

	public String getLabel() {
		return label;
	}

	/** 저장된 이름 배열을 enum 목록으로. 저장이 {@code null} 이면 빈 목록 — 계약이 빈 배열을 요구한다. */
	public List<RecurringCategory> alternativeCategories() {
		if (alternativeCategories == null) {
			return List.of();
		}
		return Arrays.stream(alternativeCategories).map(RecurringCategory::valueOf).toList();
	}

	public Integer getExpectedDay() {
		return expectedDay;
	}

	public int getOccurrenceCount() {
		return occurrenceCount;
	}

	public BigDecimal getConfidence() {
		return confidence;
	}

	public PatternStatus getPatternStatus() {
		return patternStatus;
	}

	public RecurringCategory getSuggestedCategory() {
		return suggestedCategory;
	}

	public RecurringCategory getConfirmedCategory() {
		return confirmedCategory;
	}

	public ClassificationSource getCategorySource() {
		return categorySource;
	}

	public BigDecimal getCategoryConfidence() {
		return categoryConfidence;
	}

	public String getCategoryReason() {
		return categoryReason;
	}

	public boolean isNeedsReview() {
		return needsReview;
	}

	public ReviewReason getReviewReason() {
		return reviewReason;
	}

	public LocalDate getEndsAt() {
		return endsAt;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	/**
	 * 화면에 보여줄 분류 출처 (FR-NORM-008, BR-004).
	 *
	 * <p>확정값이 있으면 {@link ClassificationSource#USER_INPUT} 이다. 저장하지 않고
	 * 파생하는 이유는, 저장하면 {@code category_source} 를 덮게 되어 <b>원래 추정을
	 * 누가 했는지</b> 가 사라지기 때문이다 (Spec §DB 영향).
	 */
	public ClassificationSource effectiveSource() {
		return confirmedCategory != null ? ClassificationSource.USER_INPUT : categorySource;
	}

	/** 화면에 보여줄 분류. 사용자 확정이 추정을 이긴다 (BR-004). */
	public RecurringCategory effectiveCategory() {
		return confirmedCategory != null ? confirmedCategory : suggestedCategory;
	}

	/** {@code REC-02} 응답의 {@code amount}. 사용자 확정이 탐지 평균을 이긴다 (BR-004). */
	public long effectiveAmount() {
		return confirmedAmount != null ? confirmedAmount : averageAmount;
	}
}
