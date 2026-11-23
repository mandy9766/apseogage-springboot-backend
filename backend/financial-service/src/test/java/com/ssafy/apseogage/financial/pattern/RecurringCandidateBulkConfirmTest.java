package com.ssafy.apseogage.financial.pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.pattern.application.BulkConfirmResult;
import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateBulkConfirm;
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
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringBulkConfirmItemRepository;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringBulkConfirmRepository;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEntity;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * {@code REC-03} 일괄 확정 (FR-NORM-006, BR-022).
 *
 * <p>확인하는 것:
 * <ul>
 *   <li>부분 실패가 <b>성공한 확정을 되돌리지 않는다</b>
 *   <li>같은 키·같은 내용 재요청이 <b>당시 결과</b>를 준다 — 현재 상태로 재판단하지 않는다
 *   <li>같은 키·다른 내용은 저장된 결과를 주지 않고 거절한다
 *   <li>없는 후보도 실패로 기록돼 재요청의 {@code failedCount} 가 흔들리지 않는다
 * </ul>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class RecurringCandidateBulkConfirmTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final String KEY = "4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f";
	private static final Instant DETECTED_AT = Instant.parse("2026-09-08T00:00:00Z");

	@Autowired
	private RecurringCandidateBulkConfirm bulkConfirm;

	@Autowired
	private RecurringPatternRepository patterns;

	@Autowired
	private RecurringBulkConfirmRepository confirms;

	@Autowired
	private RecurringBulkConfirmItemRepository items;

	@BeforeEach
	void reset() {
		items.deleteAll();
		confirms.deleteAll();
		patterns.deleteAll();
	}

	@Nested
	@DisplayName("일괄 처리")
	class Bulk {

		@Test
		@DisplayName("여러 후보가 한 번에 확정된다")
		void confirmsAll() {
			save("rp_A", STORE_ID);
			save("rp_B", STORE_ID);

			BulkConfirmResult result = bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED, List.of("rp_A", "rp_B"));

			assertThat(result.confirmedCount()).isEqualTo(2);
			assertThat(result.failedCount()).isZero();
			assertThat(statusOf("rp_A")).isEqualTo(PatternStatus.CONFIRMED);
			assertThat(statusOf("rp_B")).isEqualTo(PatternStatus.CONFIRMED);
		}

		@Test
		@DisplayName("EXCLUDED 도 일괄로 된다")
		void excludesAll() {
			save("rp_A", STORE_ID);

			BulkConfirmResult result = bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.EXCLUDED, List.of("rp_A"));

			assertThat(result.confirmedCount()).as("계약의 이름이 confirmedCount 이며 성공 건수다").isEqualTo(1);
			assertThat(statusOf("rp_A")).isEqualTo(PatternStatus.EXCLUDED);
		}

		@Test
		@DisplayName("일부가 실패해도 성공한 확정은 남는다 — 전체를 롤백하지 않는다")
		void partialFailureKeepsSuccesses() {
			save("rp_A", STORE_ID);
			save("rp_B", STORE_ID);
			markProcessed("rp_B");

			BulkConfirmResult result = bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED,
					List.of("rp_A", "rp_B", "rp_NONE"));

			assertThat(result.confirmedCount()).isEqualTo(1);
			assertThat(result.failedCount()).isEqualTo(2);
			assertThat(result.failures()).extracting(BulkConfirmResult.Failure::candidateId)
					.containsExactly("rp_B", "rp_NONE");
			assertThat(result.failures()).extracting(BulkConfirmResult.Failure::reason)
					.containsExactly("이미 처리된 후보입니다.", "반복 거래 후보를 찾을 수 없습니다.");
			assertThat(statusOf("rp_A")).as("성공분은 커밋된다").isEqualTo(PatternStatus.CONFIRMED);
		}

		@Test
		@DisplayName("다른 사업장·다른 매장의 후보는 실패하고 바뀌지 않는다")
		void foreignCandidatesFail() {
			saveForBusiness(BUSINESS_ID + 1, "rp_THEIRS", STORE_ID);
			save("rp_OTHER_STORE", STORE_ID + 1);

			BulkConfirmResult result = bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED,
					List.of("rp_THEIRS", "rp_OTHER_STORE"));

			assertThat(result.failedCount()).isEqualTo(2);
			assertThat(statusOf("rp_THEIRS", BUSINESS_ID + 1)).isEqualTo(PatternStatus.DETECTED);
			assertThat(statusOf("rp_OTHER_STORE")).isEqualTo(PatternStatus.DETECTED);
		}

		@Test
		@DisplayName("사업자 공용 후보도 일괄로 확정된다")
		void sharedCandidateIsIncluded() {
			save("rp_SHARED", null);

			BulkConfirmResult result = bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED, List.of("rp_SHARED"));

			assertThat(result.confirmedCount()).isEqualTo(1);
			assertThat(statusOf("rp_SHARED")).isEqualTo(PatternStatus.CONFIRMED);
		}

		@Test
		@DisplayName("중복된 candidateId 는 한 번만 처리된다")
		void deduplicates() {
			save("rp_A", STORE_ID);

			BulkConfirmResult result = bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED, List.of("rp_A", "rp_A"));

			assertThat(result.confirmedCount())
					.as("두 번 세면 사용자가 없는 후보를 확정한 줄 안다")
					.isEqualTo(1);
		}
	}

	@Nested
	@DisplayName("멱등성")
	class Idempotency {

		@Test
		@DisplayName("같은 키 재요청은 당시 결과를 준다 — 현재 상태로 재판단하지 않는다")
		void replayReturnsOriginalResult() {
			save("rp_A", STORE_ID);
			save("rp_B", STORE_ID);
			markProcessed("rp_B");

			BulkConfirmResult first = bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED, List.of("rp_A", "rp_B"));
			BulkConfirmResult again = bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED, List.of("rp_A", "rp_B"));

			assertThat(first.confirmedCount()).isEqualTo(1);
			assertThat(again.confirmedCount())
					.as("""
							재판단하면 rp_A 도 이제 CONFIRMED 라 실패로 세어 0 이 된다. \
							저장된 결과를 줘야 첫 응답과 같다.""")
					.isEqualTo(1);
			assertThat(again.failedCount()).isEqualTo(1);
			assertThat(again.failures()).isEqualTo(first.failures());
			assertThat(confirms.count()).as("자원이 하나다").isEqualTo(1);
		}

		@Test
		@DisplayName("후보 순서만 다른 재요청도 같은 요청이다")
		void orderDoesNotChangeTheRequest() {
			save("rp_A", STORE_ID);
			save("rp_B", STORE_ID);

			bulkConfirm.apply(BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED, List.of("rp_A", "rp_B"));
			BulkConfirmResult again = bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED, List.of("rp_B", "rp_A"));

			assertThat(again.confirmedCount()).isEqualTo(2);
			assertThat(confirms.count()).isEqualTo(1);
		}

		@Test
		@DisplayName("같은 키에 다른 내용이면 저장된 결과를 주지 않고 거절한다")
		void differentBodyIsRejected() {
			save("rp_A", STORE_ID);
			save("rp_B", STORE_ID);
			bulkConfirm.apply(BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED, List.of("rp_A"));

			assertThatThrownBy(() -> bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED, List.of("rp_A", "rp_B")))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
			assertThat(statusOf("rp_B")).as("거절됐으면 아무것도 처리되지 않는다").isEqualTo(PatternStatus.DETECTED);
		}

		@Test
		@DisplayName("상태만 다른 재요청도 다른 내용이다")
		void differentStatusIsRejected() {
			save("rp_A", STORE_ID);
			bulkConfirm.apply(BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED, List.of("rp_A"));

			assertThatThrownBy(() -> bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.EXCLUDED, List.of("rp_A")))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
		}

		@Test
		@DisplayName("다른 매장이 같은 키를 써도 남의 결과를 받지 않는다")
		void keyIsScopedToStore() {
			save("rp_A", STORE_ID);
			save("rp_OTHER", STORE_ID + 1);
			bulkConfirm.apply(BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED, List.of("rp_A"));

			BulkConfirmResult other = bulkConfirm.apply(
					BUSINESS_ID, STORE_ID + 1, KEY, PatternStatus.CONFIRMED, List.of("rp_OTHER"));

			assertThat(other.confirmedCount()).isEqualTo(1);
			assertThat(confirms.count()).as("매장마다 별개 자원이다").isEqualTo(2);
		}

		@Test
		@DisplayName("없는 후보의 실패도 저장돼 재요청의 failedCount 가 흔들리지 않는다")
		void unknownCandidateFailureSurvivesReplay() {
			BulkConfirmResult first = bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED, List.of("rp_NONE"));
			BulkConfirmResult again = bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED, List.of("rp_NONE"));

			assertThat(first.failedCount()).isEqualTo(1);
			assertThat(again.failedCount())
					.as("내부 PK FK 였다면 이 행을 남기지 못해 0 이 된다")
					.isEqualTo(1);
			assertThat(again.failures().get(0).reason()).isEqualTo("반복 거래 후보를 찾을 수 없습니다.");
		}
	}

	@Nested
	@DisplayName("거절")
	class Rejection {

		@Test
		@DisplayName("빈 목록은 400 이다")
		void emptyList() {
			assertThatThrownBy(() -> bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.CONFIRMED, List.of()))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
		}

		@Test
		@DisplayName("MODIFIED 는 일괄로 할 수 없다 — 후보마다 분류가 다르다")
		void modifiedIsNotBulkable() {
			assertThatThrownBy(() -> bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, KEY, PatternStatus.MODIFIED, List.of("rp_A")))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
		}

		@Test
		@DisplayName("Idempotency-Key 가 255 자를 넘으면 400 이다 — 컬럼이 VARCHAR(255) 다")
		void keyTooLong() {
			assertThatThrownBy(() -> bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, "k".repeat(256), PatternStatus.CONFIRMED, List.of("rp_A")))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
			assertThat(confirms.count()).isZero();
		}

		@Test
		@DisplayName("정확히 255 자는 통과한다 — 경계를 막지 않는다")
		void keyAtLimitPasses() {
			save("rp_A", STORE_ID);

			BulkConfirmResult result = bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, "k".repeat(255), PatternStatus.CONFIRMED, List.of("rp_A"));

			assertThat(result.confirmedCount()).isEqualTo(1);
		}

		@Test
		@DisplayName("Idempotency-Key 가 없으면 400 이다 — 중복 실행을 막을 수 없다")
		void missingKey() {
			assertThatThrownBy(() -> bulkConfirm.apply(
					BUSINESS_ID, STORE_ID, "  ", PatternStatus.CONFIRMED, List.of("rp_A")))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
			assertThat(confirms.count()).isZero();
		}
	}

	// ────────────────────────────────────────────────────────────

	private PatternStatus statusOf(String publicId) {
		return statusOf(publicId, BUSINESS_ID);
	}

	private PatternStatus statusOf(String publicId, long businessId) {
		return patterns.findByPublicIdAndBusinessId(publicId, businessId).orElseThrow().getPatternStatus();
	}

	private void markProcessed(String publicId) {
		RecurringPatternEntity row = patterns.findByPublicIdAndBusinessId(publicId, BUSINESS_ID).orElseThrow();
		row.applyDecision(PatternStatus.CONFIRMED, null, null, null, null, DETECTED_AT);
		patterns.saveAndFlush(row);
	}

	private void save(String publicId, Long storeId) {
		saveForBusiness(BUSINESS_ID, publicId, storeId);
	}

	private void saveForBusiness(long businessId, String publicId, Long storeId) {
		DetectedCandidate candidate = new DetectedCandidate(
				new CandidateKey(new MerchantGroup(businessId, storeId, Direction.OUT, publicId), Frequency.MONTHLY),
				new Periodicity(Frequency.MONTHLY, 30, 5, 9_500),
				2_500_000L, 1_000L, 3,
				LocalDate.of(2026, 6, 5), LocalDate.of(2026, 8, 5), LocalDate.of(2026, 9, 5), 9_200,
				List.of(901L, 902L, 903L));
		CategoryJudgement judgement = new CategoryJudgement(
				RecurringCategory.RENT, ClassificationSource.MERCHANT_RULE, 9_400,
				"상대방명이 임대료 규칙과 일치한다", false, null, List.of(), null);
		patterns.saveAndFlush(RecurringPatternEntity.detected(
				publicId, candidate, judgement, CandidateReview.of(candidate, judgement), null, DETECTED_AT));
	}
}
