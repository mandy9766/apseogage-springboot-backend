package com.ssafy.apseogage.financial.pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.pattern.domain.CandidateKey;
import com.ssafy.apseogage.financial.pattern.domain.CandidateReview;
import com.ssafy.apseogage.financial.pattern.domain.CategoryJudgement;
import com.ssafy.apseogage.financial.pattern.domain.ClassificationSource;
import com.ssafy.apseogage.financial.pattern.domain.DetectedCandidate;
import com.ssafy.apseogage.financial.pattern.domain.Direction;
import com.ssafy.apseogage.financial.pattern.domain.Frequency;
import com.ssafy.apseogage.financial.pattern.domain.MerchantGroup;
import com.ssafy.apseogage.financial.pattern.domain.PatternStatus;
import com.ssafy.apseogage.financial.pattern.domain.Periodicity;
import com.ssafy.apseogage.financial.pattern.domain.RecurringCategory;
import com.ssafy.apseogage.financial.pattern.domain.ReviewReason;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEntity;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEventEntity;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEventRepository;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.context.annotation.Import;

/**
 * 반복 후보 저장 계층 검증 (BE-012, FR-NORM-004~013).
 *
 * <p>확인하는 것:
 * <ul>
 *   <li>Entity 가 V2 스키마와 맞는다 — {@code ddl-auto: validate} 라 어긋나면 기동이 거부된다
 *   <li>탐지·분류 산출물이 <b>값을 잃지 않고</b> 한 행이 됐다가 그대로 돌아온다
 *   <li>{@code storeId} 가 {@code NULL} 인 후보와 특정 매장 후보를 <b>다른 키</b>로 다룬다
 *   <li>분류 근거가 컬럼 길이를 넘으면 {@code 22001} 대신 잘려서 저장된다
 *   <li>후보와 근거 거래가 같은 트랜잭션에서 짝으로 남는다
 * </ul>
 *
 * <p>V1→V2 마이그레이션 자체는 {@code RecurringPatternStorageMigrationTest} 가 본다.
 * 여기는 그 위에서 도는 매핑을 본다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class RecurringPatternStorageTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final Instant NOW = Instant.parse("2026-09-10T09:00:00Z");

	@Autowired
	private RecurringPatternRepository patterns;

	@Autowired
	private RecurringPatternEventRepository evidence;

	@Autowired
	private JdbcTemplate jdbc;

	@BeforeEach
	void reset() {
		evidence.deleteAll();
		patterns.deleteAll();
		jdbc.update("DELETE FROM financial.cash_flow_event");
	}

	@Nested
	@DisplayName("탐지 결과 저장")
	class Saving {

		@Test
		@DisplayName("세 산출물이 한 행이 됐다가 값 그대로 돌아온다")
		void roundTripsEveryColumn() {
			DetectedCandidate candidate = candidate(2_500_000L, 30_000L);
			CategoryJudgement judgement = rentJudgement();
			CandidateReview review = CandidateReview.of(candidate, judgement);

			String publicId = PublicId.generate(PublicId.Prefix.RECURRING_PATTERN).value();
			patterns.saveAndFlush(
					RecurringPatternEntity.detected(publicId, candidate, judgement, review, null, NOW));

			RecurringPatternEntity found = patterns.findByPublicIdAndBusinessId(publicId, BUSINESS_ID).orElseThrow();

			assertThat(found.getRecurringPatternId()).isNotNull();
			assertThat(found.getBusinessId()).isEqualTo(BUSINESS_ID);
			assertThat(found.getStoreId()).isEqualTo(STORE_ID);
			assertThat(found.getDirection()).isEqualTo(Direction.OUT);
			assertThat(found.getFrequency()).isEqualTo(Frequency.MONTHLY);
			assertThat(found.getIntervalValue()).isEqualTo(1);
			assertThat(found.getMerchantNameNormalized()).isEqualTo("가나부동산");

			assertThat(found.getAverageAmount()).isEqualTo(2_500_000L);
			assertThat(found.getAmountVariance()).isEqualTo(30_000L);
			assertThat(found.getExpectedDay()).isEqualTo(5);
			assertThat(found.getOccurrenceCount()).isEqualTo(3);
			assertThat(found.getLastOccurredOn()).isEqualTo(LocalDate.of(2026, 8, 5));
			assertThat(found.getConfidence()).isEqualByComparingTo(new BigDecimal("0.9200"));
			assertThat(found.getPayeeCount())
					.as("급여 묶음이 아니면 NULL 이다 — 급여가 없다는 뜻이 아니다")
					.isNull();

			assertThat(found.getPatternStatus())
					.as("자동 탐지 결과를 사용자 확인 없이 CONFIRMED 로 올리지 않는다")
					.isEqualTo(PatternStatus.DETECTED);
			assertThat(found.getSuggestedCategory()).isEqualTo(RecurringCategory.RENT);
			assertThat(found.getConfirmedCategory()).isNull();
			assertThat(found.getCategorySource()).isEqualTo(ClassificationSource.MERCHANT_RULE);
			assertThat(found.getCategoryConfidence())
					.isEqualByComparingTo(new BigDecimal("0.9400"));
			assertThat(found.getCategoryReason()).isEqualTo("상대방명이 임대료 규칙과 일치한다");

			assertThat(found.alternativeCategories())
					.as("규칙이 하나만 걸렸으면 대안이 없다 — 계약은 빈 배열을 요구한다")
					.isEmpty();

			assertThat(found.isNeedsReview()).isFalse();
			assertThat(found.getReviewReason()).isNull();
			assertThat(found.getEndsAt())
					.as("탐지는 종료일을 만들지 않는다 (BR-013)")
					.isNull();
			assertThat(found.getLabel()).as("사용자 수정값은 탐지가 만들지 않는다").isNull();
			assertThat(found.getConfirmedAmount()).isNull();
			assertThat(found.effectiveAmount())
					.as("확정 전에는 탐지 평균이 그대로 보인다")
					.isEqualTo(2_500_000L);
			assertThat(found.getCreatedAt()).isEqualTo(NOW);
			assertThat(found.getUpdatedAt()).isEqualTo(NOW);
		}

		@Test
		@DisplayName("판정하지 못한 후보는 NULL 이 아니라 UNCLASSIFIED 로 남는다")
		void unclassifiedIsStoredAsAValue() {
			CategoryJudgement judgement = new CategoryJudgement(
					RecurringCategory.UNCLASSIFIED, ClassificationSource.MERCHANT_RULE, 0,
					"일치하는 규칙이 없다", true, ReviewReason.UNCLASSIFIED, List.of(), null);
			DetectedCandidate candidate = candidate(310_000L, 1_000L);

			String publicId = save(candidate, judgement);
			RecurringPatternEntity found = patterns.findByPublicIdAndBusinessId(publicId, BUSINESS_ID).orElseThrow();

			assertThat(found.getSuggestedCategory())
					.as("""
							NULL 로 두면 "Rule 이 판정했지만 못 정했다" 와 \
							"Rule 이 아직 돌지 않았다" 를 구분할 수 없다 (V2 컬럼 주석).""")
					.isEqualTo(RecurringCategory.UNCLASSIFIED);
			assertThat(found.isNeedsReview()).isTrue();
			assertThat(found.getReviewReason()).isEqualTo(ReviewReason.UNCLASSIFIED);
		}

		@Test
		@DisplayName("금액이 섞이면 확인 대상으로 저장된다")
		void mixedAmountsReachTheRow() {
			DetectedCandidate mixed = candidate(268_750L, 200_000L);
			assertThat(mixed.amountsLookMixed())
					.as("이 픽스처가 실제로 혼합 판정을 받아야 아래 단언이 의미를 갖는다")
					.isTrue();

			String publicId = save(mixed, rentJudgement());

			RecurringPatternEntity found = patterns.findByPublicIdAndBusinessId(publicId, BUSINESS_ID).orElseThrow();
			assertThat(found.isNeedsReview()).isTrue();
			assertThat(found.getReviewReason()).isEqualTo(ReviewReason.MIXED_AMOUNTS);
		}

		@Test
		@DisplayName("대안 분류가 배열 컬럼에 순서 그대로 남는다")
		void alternativeCategoriesRoundTrip() {
			CategoryJudgement judgement = new CategoryJudgement(
					RecurringCategory.LEASE, ClassificationSource.MERCHANT_RULE, 7_200,
					"리스 규칙이 우세하나 임대료·공과금 규칙도 걸렸다", true, ReviewReason.LOW_CONFIDENCE,
					List.of(RecurringCategory.RENT, RecurringCategory.UTILITY), null);

			String publicId = save(candidate(743_200L, 1_000L), judgement);

			assertThat(patterns.findByPublicIdAndBusinessId(publicId, BUSINESS_ID).orElseThrow().alternativeCategories())
					.containsExactly(RecurringCategory.RENT, RecurringCategory.UTILITY);
		}

		@Test
		@DisplayName("급여 묶음의 수취인 수가 각 행에 남는다 (FR-NORM-007)")
		void payeeCountIsStoredOnClusterMembers() {
			CategoryJudgement payroll = new CategoryJudgement(
					RecurringCategory.PAYROLL, ClassificationSource.MERCHANT_RULE, 9_000,
					"같은 날 6 명에게 정액 이체", true, ReviewReason.PAYEE_COUNT_UNCERTAIN,
					List.of(), "급여성 반복 수취인 6명으로 추정됩니다.");
			DetectedCandidate member = candidate(2_000_000L, 1_000L);

			RecurringPatternEntity entity = RecurringPatternEntity.detected(
					PublicId.generate(PublicId.Prefix.RECURRING_PATTERN).value(),
					member, payroll, CandidateReview.of(member, payroll), 6, NOW);
			patterns.saveAndFlush(entity);

			assertThat(patterns.findByPublicIdAndBusinessId(entity.getPublicId(), BUSINESS_ID)
					.orElseThrow().getPayeeCount())
					.isEqualTo(6);
		}

		@Test
		@DisplayName("수취인 수 1 은 묶음이 아니다 — DB CHECK 와 같은 규칙으로 거부한다")
		void rejectsSinglePayeeCount() {
			DetectedCandidate member = candidate(2_000_000L, 1_000L);
			CategoryJudgement judgement = rentJudgement();

			assertThatThrownBy(() -> RecurringPatternEntity.detected(
					"rp_x", member, judgement, CandidateReview.of(member, judgement), 1, NOW))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("월 주기가 아니면 expected_day 가 비어 있다")
		void nonMonthlyHasNoExpectedDay() {
			DetectedCandidate weekly = new DetectedCandidate(
					new CandidateKey(group(STORE_ID), Frequency.WEEKLY),
					new Periodicity(Frequency.WEEKLY, 7, null, 9_800),
					100_000L, 1_000L, 5,
					LocalDate.of(2026, 8, 3), LocalDate.of(2026, 8, 31),
					LocalDate.of(2026, 9, 7), 9_000,
					List.of(901L, 902L, 903L, 904L, 905L));

			String publicId = save(weekly, rentJudgement());

			assertThat(patterns.findByPublicIdAndBusinessId(publicId, BUSINESS_ID).orElseThrow().getExpectedDay()).isNull();
		}
	}

	@Nested
	@DisplayName("분류 근거 길이")
	class ReasonLength {

		@Test
		@DisplayName("500 자를 넘는 근거는 잘려서 저장된다 — 22001 로 후보 전체를 잃지 않는다")
		void truncatesOverlongReason() {
			String overlong = "가".repeat(600);
			CategoryJudgement judgement = new CategoryJudgement(
					RecurringCategory.RENT, ClassificationSource.MERCHANT_RULE, 9_400,
					overlong, false, null, List.of(), null);

			String publicId = save(candidate(2_500_000L, 1_000L), judgement);

			String stored = patterns.findByPublicIdAndBusinessId(publicId, BUSINESS_ID).orElseThrow().getCategoryReason();
			assertThat(stored).hasSize(500);
			assertThat(stored)
					.as("말줄임표 없이 자르면 문장이 원래 그렇게 끝난 줄 안다")
					.endsWith("…");
		}

		@Test
		@DisplayName("정확히 500 자면 그대로 둔다")
		void keepsExactLimit() {
			String exact = "가".repeat(500);
			CategoryJudgement judgement = new CategoryJudgement(
					RecurringCategory.RENT, ClassificationSource.MERCHANT_RULE, 9_400,
					exact, false, null, List.of(), null);

			String publicId = save(candidate(2_500_000L, 1_000L), judgement);

			assertThat(patterns.findByPublicIdAndBusinessId(publicId, BUSINESS_ID).orElseThrow().getCategoryReason())
					.isEqualTo(exact);
		}
	}

	@Nested
	@DisplayName("동일성 키 조회")
	class LookupByKey {

		@Test
		@DisplayName("같은 키의 후보를 찾아 재동기화가 중복을 만들지 않게 한다")
		void findsByKey() {
			save(candidate(2_500_000L, 1_000L), rentJudgement());

			Optional<RecurringPatternEntity> found = patterns.findByCandidateKey(
					BUSINESS_ID, STORE_ID, Direction.OUT, "가나부동산", Frequency.MONTHLY);

			assertThat(found).isPresent();
		}

		@Test
		@DisplayName("주기가 다르면 다른 후보다")
		void frequencyIsPartOfTheKey() {
			save(candidate(2_500_000L, 1_000L), rentJudgement());

			assertThat(patterns.findByCandidateKey(
					BUSINESS_ID, STORE_ID, Direction.OUT, "가나부동산", Frequency.WEEKLY))
					.as("같은 상대방에게 월세와 주간 발주대금이 함께 나갈 수 있다")
					.isEmpty();
		}

		@Test
		@DisplayName("사업자 공용 후보와 매장 후보는 서로 다른 키다")
		void nullStoreIsItsOwnKey() {
			DetectedCandidate shared = new DetectedCandidate(
					new CandidateKey(group(null), Frequency.MONTHLY),
					new Periodicity(Frequency.MONTHLY, 30, 5, 9_500),
					2_500_000L, 1_000L, 3,
					LocalDate.of(2026, 6, 5), LocalDate.of(2026, 8, 5),
					LocalDate.of(2026, 9, 5), 9_200,
					List.of(901L, 902L, 903L));

			String sharedId = save(shared, rentJudgement());
			String storeScopedId = save(candidate(2_500_000L, 1_000L), rentJudgement());

			assertThat(patterns.findByCandidateKey(
					BUSINESS_ID, null, Direction.OUT, "가나부동산", Frequency.MONTHLY))
					.as("SQL 에서 store_id = NULL 은 참이 되지 않는다 — 두 경우를 나눠 써야 한다")
					.get()
					.extracting(RecurringPatternEntity::getPublicId)
					.isEqualTo(sharedId);

			assertThat(patterns.findByCandidateKey(
					BUSINESS_ID, STORE_ID, Direction.OUT, "가나부동산", Frequency.MONTHLY))
					.get()
					.extracting(RecurringPatternEntity::getPublicId)
					.isEqualTo(storeScopedId);
		}

		@Test
		@DisplayName("다른 사업자의 후보는 보이지 않는다")
		void doesNotCrossBusinesses() {
			save(candidate(2_500_000L, 1_000L), rentJudgement());

			assertThat(patterns.findByCandidateKey(
					BUSINESS_ID + 1, STORE_ID, Direction.OUT, "가나부동산", Frequency.MONTHLY))
					.isEmpty();
		}
	}

	@Nested
	@DisplayName("근거 거래")
	class Evidence {

		@Test
		@DisplayName("후보의 근거 거래가 발생 순서대로 남는다")
		void linksEveryEvidenceRow() {
			insertCashFlowEvent(901L);
			insertCashFlowEvent(902L);
			insertCashFlowEvent(903L);

			DetectedCandidate candidate = candidate(2_500_000L, 1_000L);
			String publicId = save(candidate, rentJudgement());
			long patternId = patterns.findByPublicIdAndBusinessId(publicId, BUSINESS_ID).orElseThrow()
					.getRecurringPatternId();

			evidence.saveAll(RecurringPatternEventEntity.linkAll(
					patternId, candidate.evidenceEventIds(), NOW));

			assertThat(evidence.findByRecurringPatternIdOrderByCashFlowEventIdAsc(patternId))
					.extracting(RecurringPatternEventEntity::getCashFlowEventId)
					.containsExactly(901L, 902L, 903L);
		}

		@Test
		@DisplayName("근거 거래 수와 occurrence_count 가 같다")
		void countMatchesTheStoredOccurrenceCount() {
			insertCashFlowEvent(901L);
			insertCashFlowEvent(902L);
			insertCashFlowEvent(903L);

			DetectedCandidate candidate = candidate(2_500_000L, 1_000L);
			String publicId = save(candidate, rentJudgement());
			RecurringPatternEntity stored = patterns.findByPublicIdAndBusinessId(publicId, BUSINESS_ID).orElseThrow();

			evidence.saveAll(RecurringPatternEventEntity.linkAll(
					stored.getRecurringPatternId(), candidate.evidenceEventIds(), NOW));

			assertThat(evidence.findByRecurringPatternIdOrderByCashFlowEventIdAsc(
					stored.getRecurringPatternId()))
					.as("""
							occurrence_count 를 따로 저장한 이유가 \
							"이 신뢰도는 이 횟수로 계산했다" 를 남기는 것이다. \
							근거 행 없이 후보만 저장하면 그 문장이 처음부터 거짓이 된다 (V2 ④).""")
					.hasSize(stored.getOccurrenceCount());
		}
	}

	@Nested
	@DisplayName("파생 값")
	class Derived {

		@Test
		@DisplayName("확정 전에는 추정 출처가 그대로 보인다")
		void beforeConfirmation() {
			RecurringPatternEntity entity = entity(candidate(2_500_000L, 1_000L), rentJudgement());

			assertThat(entity.effectiveSource()).isEqualTo(ClassificationSource.MERCHANT_RULE);
			assertThat(entity.effectiveCategory()).isEqualTo(RecurringCategory.RENT);
		}

		@Test
		@DisplayName("사용자 확정은 category_source 로 저장하지 않는다")
		void rejectsUserInputAsEstimateSource() {
			CategoryJudgement userSourced = new CategoryJudgement(
					RecurringCategory.RENT, ClassificationSource.USER_INPUT, 10_000,
					"사용자가 골랐다", false, null, List.of(), null);

			assertThatThrownBy(() -> entity(candidate(2_500_000L, 1_000L), userSourced))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("confirmed_category");
		}
	}

	// ────────────────────────────────────────────────────────────

	private String save(DetectedCandidate candidate, CategoryJudgement judgement) {
		RecurringPatternEntity entity = entity(candidate, judgement);
		patterns.saveAndFlush(entity);
		return entity.getPublicId();
	}

	private static RecurringPatternEntity entity(DetectedCandidate candidate,
			CategoryJudgement judgement) {

		return RecurringPatternEntity.detected(
				PublicId.generate(PublicId.Prefix.RECURRING_PATTERN).value(),
				candidate, judgement, CandidateReview.of(candidate, judgement), null, NOW);
	}

	private static MerchantGroup group(Long storeId) {
		return new MerchantGroup(BUSINESS_ID, storeId, Direction.OUT, "가나부동산");
	}

	private static DetectedCandidate candidate(long averageAmount, long amountVariance) {
		return new DetectedCandidate(
				new CandidateKey(group(STORE_ID), Frequency.MONTHLY),
				new Periodicity(Frequency.MONTHLY, 30, 5, 9_500),
				averageAmount, amountVariance, 3,
				LocalDate.of(2026, 6, 5), LocalDate.of(2026, 8, 5),
				LocalDate.of(2026, 9, 5), 9_200,
				List.of(901L, 902L, 903L));
	}

	private static CategoryJudgement rentJudgement() {
		return new CategoryJudgement(RecurringCategory.RENT, ClassificationSource.MERCHANT_RULE,
				9_400, "상대방명이 임대료 규칙과 일치한다", false, null, List.of(), null);
	}

	/** {@code recurring_pattern_event} 가 FK 로 요구하는 거래 행. */
	private void insertCashFlowEvent(long id) {
		jdbc.update("""
				INSERT INTO financial.cash_flow_event
				  (cash_flow_event_id, business_id, event_type, direction, amount, flow_status,
				   occurred_at, source_type, affects_cash_balance, is_excluded, is_one_time,
				   created_at, updated_at, classification_source, user_confirmed, review_status,
				   store_id, public_id)
				VALUES (?, ?, 'RENT', 'OUT', 2500000, 'OBSERVED', now(), 'BANK', true, false,
				        false, now(), now(), 'MERCHANT_RULE', false, 'NONE', ?, ?)
				""", id, BUSINESS_ID, STORE_ID, "cfe_evidence_" + id);
	}
}
