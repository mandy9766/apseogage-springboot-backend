package com.ssafy.apseogage.financial.pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateQuery;
import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateView;
import com.ssafy.apseogage.financial.pattern.domain.CandidateKey;
import com.ssafy.apseogage.financial.pattern.domain.CandidateReview;
import com.ssafy.apseogage.financial.pattern.domain.CategoryClassifier;
import com.ssafy.apseogage.financial.pattern.domain.CategoryJudgement;
import com.ssafy.apseogage.financial.pattern.domain.ClassificationSource;
import com.ssafy.apseogage.financial.pattern.domain.DetectedCandidate;
import com.ssafy.apseogage.financial.pattern.domain.Direction;
import com.ssafy.apseogage.financial.pattern.domain.Frequency;
import com.ssafy.apseogage.financial.pattern.domain.MerchantGroup;
import com.ssafy.apseogage.financial.pattern.domain.MerchantRule;
import com.ssafy.apseogage.financial.pattern.domain.MerchantRuleSet;
import com.ssafy.apseogage.financial.pattern.domain.PatternStatus;
import com.ssafy.apseogage.financial.pattern.domain.Periodicity;
import com.ssafy.apseogage.financial.pattern.domain.RecurringCategory;
import com.ssafy.apseogage.financial.pattern.domain.ReviewReason;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEntity;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEventEntity;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEventRepository;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternRepository;
import com.ssafy.apseogage.financial.pattern.presentation.RecurringCandidateResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.Page;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * {@code REC-01} 목록 조립 검증 (FR-NORM-005, FR-NORM-007, FR-NORM-013).
 *
 * <p>확인하는 것:
 * <ul>
 *   <li><b>전체 정렬 후 페이지 분할</b> — 확인할 후보가 첫 페이지에 온다. 5단계 순서가 계약 그대로다
 *   <li>사업자 공용 후보({@code store_id IS NULL})가 매장 목록에 포함되고, 다른 매장·사업장은 보이지 않는다
 *   <li>근거 거래가 최근 것부터 붙고, Twin 버전이 조인으로 파생된다
 *   <li>다음 발생일이 주입된 시계의 기준일로 계산되고 종료된 반복은 비어 있다
 *   <li>급여 후보의 상대방이 가려지고 확인 문구가 만들어진다
 * </ul>
 *
 * <p>시계를 고정한다 — 기준일이 오늘이면 어제 통과한 테스트가 오늘 깨진다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RecurringCandidateQueryTest.FixedClockConfig.class})
class RecurringCandidateQueryTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	/** 2026-09-09 12:00 KST. */
	private static final Instant NOW = Instant.parse("2026-09-09T03:00:00Z");

	@TestConfiguration(proxyBeanMethods = false)
	static class FixedClockConfig {
		@Bean
		@Primary
		Clock fixedClock() {
			return Clock.fixed(NOW, ZoneId.of("Asia/Seoul"));
		}
	}

	@Autowired
	private RecurringCandidateQuery query;

	@Autowired
	private RecurringPatternRepository patterns;

	@Autowired
	private RecurringPatternEventRepository evidence;

	@Autowired
	private JdbcTemplate jdbc;

	@BeforeEach
	void reset() {
		jdbc.update("DELETE FROM financial.financial_twin_pattern");
		jdbc.update("DELETE FROM financial.diagnostic_snapshot");
		jdbc.update("DELETE FROM financial.financial_twin_baseline");
		jdbc.update("DELETE FROM financial.financial_twin_version");
		jdbc.update("DELETE FROM financial.financial_twin");
		evidence.deleteAll();
		patterns.deleteAll();
		jdbc.update("DELETE FROM financial.cash_flow_event");
	}

	@Nested
	@DisplayName("정렬 — 확인이 필요한 후보를 먼저 내린다")
	class Sorting {

		@BeforeEach
		void sixCandidates() {
			// 계약 §정렬의 다섯 기준이 각각 한 번씩 순서를 갈라야 한다.
			save("rp_R1", STORE_ID, "알수없음1", unclassified(), 8_000);
			save("rp_R2", STORE_ID, "알수없음2", unclassified(), 7_000);
			// R2 를 V1 시절 행처럼 만든다 — suggested_category 와 category_confidence 가 NULL.
			jdbc.update("UPDATE financial.recurring_pattern SET suggested_category=NULL, category_confidence=NULL"
					+ " WHERE public_id='rp_R2'");
			save("rp_R3", STORE_ID, "리스A", lowConfidence(RecurringCategory.RENT), 9_000);
			save("rp_R4", STORE_ID, "리스B", lowConfidence(RecurringCategory.LEASE), 9_500);
			save("rp_R5", STORE_ID, "가나부동산", rent(), 9_200);
			save("rp_R6", STORE_ID, "다라부동산", rent(), 9_200);
		}

		@Test
		@DisplayName("needsReview → 미분류 → 분류 신뢰도 오름차순(NULL 먼저) → 탐지 신뢰도 내림차순 → candidateId")
		void fiveStepOrder() {
			List<String> ids = ids(query.list(BUSINESS_ID, STORE_ID, null, 0, 20));

			assertThat(ids).containsExactly("rp_R2", "rp_R1", "rp_R4", "rp_R3", "rp_R5", "rp_R6");
		}

		@Test
		@DisplayName("전체를 정렬한 뒤 페이지로 자른다 — 확인할 후보가 뒤 페이지에 남지 않는다")
		void sortsBeforePaging() {
			Page<RecurringCandidateView> first = query.list(BUSINESS_ID, STORE_ID, null, 0, 2);
			Page<RecurringCandidateView> last = query.list(BUSINESS_ID, STORE_ID, null, 2, 2);

			assertThat(ids(first)).containsExactly("rp_R2", "rp_R1");
			assertThat(ids(last)).containsExactly("rp_R5", "rp_R6");
			assertThat(first.getTotalElements()).isEqualTo(6);
			assertThat(first.getTotalPages()).isEqualTo(3);
		}

		@Test
		@DisplayName("같은 요청은 같은 순서를 낸다 — candidateId 동점 처리 (FR-NORM-004)")
		void deterministic() {
			assertThat(ids(query.list(BUSINESS_ID, STORE_ID, null, 0, 20)))
					.isEqualTo(ids(query.list(BUSINESS_ID, STORE_ID, null, 0, 20)));
		}

		@Test
		@DisplayName("V1 시절 행의 NULL 분류는 응답에서 UNCLASSIFIED 다 (FR-NORM-009)")
		void legacyNullBecomesUnclassified() {
			RecurringCandidateResponse r2 = response("rp_R2");

			assertThat(r2.suggestedCategory()).isEqualTo(RecurringCategory.UNCLASSIFIED);
			assertThat(r2.classificationSource()).isEqualTo(ClassificationSource.MERCHANT_RULE);
			assertThat(r2.categoryConfidence()).isNull();
		}
	}

	@Nested
	@DisplayName("필터")
	class Filtering {

		@Test
		@DisplayName("status 필터가 동작하고, 없으면 전체다")
		void filtersByStatus() {
			save("rp_A", STORE_ID, "가나부동산", rent(), 9_200);
			save("rp_B", STORE_ID, "다라부동산", rent(), 9_200);
			jdbc.update("UPDATE financial.recurring_pattern SET pattern_status='CONFIRMED' WHERE public_id='rp_A'");

			assertThat(ids(query.list(BUSINESS_ID, STORE_ID, PatternStatus.CONFIRMED, 0, 20))).containsExactly("rp_A");
			assertThat(ids(query.list(BUSINESS_ID, STORE_ID, PatternStatus.DETECTED, 0, 20))).containsExactly("rp_B");
			assertThat(ids(query.list(BUSINESS_ID, STORE_ID, null, 0, 20))).containsExactly("rp_A", "rp_B");
		}

		@Test
		@DisplayName("사업자 공용 후보는 매장 목록에 포함된다 — 빼면 어디서도 확정할 수 없다")
		void includesBusinessWideCandidates() {
			save("rp_STORE", STORE_ID, "가나부동산", rent(), 9_200);
			save("rp_SHARED", null, "본사임대", rent(), 9_200);
			save("rp_OTHER_STORE", STORE_ID + 1, "다른매장", rent(), 9_200);
			saveForBusiness(BUSINESS_ID + 1, "rp_OTHER_BIZ", STORE_ID, "남의가게", rent(), 9_200);

			assertThat(ids(query.list(BUSINESS_ID, STORE_ID, null, 0, 20)))
					.containsExactlyInAnyOrder("rp_STORE", "rp_SHARED");
		}

		@Test
		@DisplayName("음수 페이지는 400 이다")
		void rejectsNegativePage() {
			assertThatThrownBy(() -> query.list(BUSINESS_ID, STORE_ID, null, -1, 20))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
		}

		@Test
		@DisplayName("size 는 1~100 으로 잘라낸다 — 규약이 최대 100 이라고만 정했다")
		void clampsSize() {
			save("rp_A", STORE_ID, "가나부동산", rent(), 9_200);

			assertThat(query.list(BUSINESS_ID, STORE_ID, null, 0, 500).getSize()).isEqualTo(100);
			assertThat(query.list(BUSINESS_ID, STORE_ID, null, 0, 0).getSize()).isEqualTo(1);
		}
	}

	@Nested
	@DisplayName("조립 — 근거 거래 · Twin 버전 · 다음 발생일")
	class Assembly {

		@Test
		@DisplayName("근거 거래가 최근 것부터 붙고 시각은 +09:00 이다 (FR-NORM-005)")
		void attachesEvidenceNewestFirst() {
			insertCashFlowEvent(901L, "cfe_901", "2026-07-05T09:08:00+09:00", 2_500_000L);
			insertCashFlowEvent(902L, "cfe_902", "2026-08-05T09:12:00+09:00", 2_500_000L);
			RecurringPatternEntity rent = save("rp_A", STORE_ID, "가나부동산", rent(), 9_200);
			save("rp_B", STORE_ID, "다라부동산", rent(), 9_200);
			evidence.saveAll(RecurringPatternEventEntity.linkAll(rent.getRecurringPatternId(), List.of(901L, 902L), NOW));

			RecurringCandidateResponse a = response("rp_A");
			RecurringCandidateResponse b = response("rp_B");

			assertThat(a.evidenceTransactions()).extracting(RecurringCandidateResponse.EvidenceTransaction::transactionId)
					.containsExactly("cfe_902", "cfe_901");
			assertThat(a.evidenceTransactions().get(0).occurredAt())
					.isEqualTo(OffsetDateTime.of(2026, 8, 5, 9, 12, 0, 0, ZoneOffset.ofHours(9)));
			assertThat(a.evidenceTransactions().get(0).amount()).isEqualTo(2_500_000L);
			assertThat(b.evidenceTransactions()).as("근거가 없는 후보는 빈 목록이다").isEmpty();
		}

		@Test
		@DisplayName("반영된 Twin 버전은 조인으로 파생되고, 여러 버전이면 최신이다")
		void derivesReflectedTwinVersion() {
			RecurringPatternEntity reflected = save("rp_A", STORE_ID, "가나부동산", rent(), 9_200);
			save("rp_B", STORE_ID, "다라부동산", rent(), 9_200);
			long twinId = insertTwin();
			long v1 = insertTwinVersion(twinId, 1, "snp_v1");
			long v2 = insertTwinVersion(twinId, 2, "snp_v2");
			insertTwinPattern(v1, reflected.getRecurringPatternId());
			insertTwinPattern(v2, reflected.getRecurringPatternId());

			assertThat(response("rp_A").reflectedTwinVersionNo()).isEqualTo(2L);
			assertThat(response("rp_B").reflectedTwinVersionNo()).as("미반영이면 null").isNull();
		}

		@Test
		@DisplayName("다음 발생일은 주입된 시계의 기준일로 계산한다")
		void computesExpectedNextAtFromClock() {
			save("rp_A", STORE_ID, "가나부동산", rent(), 9_200);

			assertThat(response("rp_A").expectedNextAt())
					.as("기준일 2026-09-09, 매월 5일 → 10-05")
					.isEqualTo(LocalDate.of(2026, 10, 5));
		}

		@Test
		@DisplayName("종료된 반복의 다음 발생일은 비어 있다 (BR-013)")
		void endedPatternHasNoNextDate() {
			save("rp_A", STORE_ID, "가나부동산", rent(), 9_200);
			jdbc.update("UPDATE financial.recurring_pattern SET ends_at='2026-09-30' WHERE public_id='rp_A'");

			assertThat(response("rp_A").expectedNextAt()).isNull();
			assertThat(response("rp_A").endsAt()).isEqualTo(LocalDate.of(2026, 9, 30));
		}

		@Test
		@DisplayName("급여 후보는 상대방 원문과 확인 문구를 표시한다 (FR-NORM-007, CLAUDE.md §9)")
		void masksPayrollCounterpartyAndBuildsNote() {
			savePayroll("rp_PAY", "김철수", 6);
			save("rp_RENT", STORE_ID, "가나부동산", rent(), 9_200);

			RecurringCandidateResponse pay = response("rp_PAY");
			assertThat(pay.counterparty()).isEqualTo("김철수");
			assertThat(pay.payeeCount()).isEqualTo(6);
			assertThat(pay.note()).isEqualTo("급여성 반복 수취인 6명으로 추정됩니다.");
			assertThat(pay.reviewReason()).isEqualTo(ReviewReason.PAYEE_COUNT_UNCERTAIN);

			RecurringCandidateResponse rentResponse = response("rp_RENT");
			assertThat(rentResponse.counterparty()).as("사업체 상대방은 가리지 않는다").isEqualTo("가나부동산");
			assertThat(rentResponse.note()).isNull();
			assertThat(rentResponse.payeeCount()).isNull();
		}

		@Test
		@DisplayName("급여 후보는 상대방 원문을 표시한다 (사용자 승인)")
		void payrollCounterpartyIsMasked() {
			savePayrollClassifiedBy("rp_PAY", "김철수");

			assertThat(response("rp_PAY").counterparty()).isEqualTo("김철수");
		}

		@ParameterizedTest
		@ValueSource(strings = {"김철수", "'김철수", "$abc", "김'", "가", "김철"})
		@DisplayName("규칙 낱말이 무엇이든 급여 근거로 새지 않는다 — 따옴표·$ 경계 포함")
		void payrollReasonNeverLeaksTheKeyword(String keyword) {
			// 실제 CategoryClassifier 가 만든 근거를 저장해 응답까지 돌린다.
			// 낱말에 따옴표가 있으면 근거가 "사용자 규칙 ''김철수' 일치" 가 되어
			// 따옴표 파싱은 앞의 빈 쌍만 잡았고, $ 로 시작하면 치환이 예외를 냈다.
			savePayrollClassifiedBy("rp_PAY", keyword);

			RecurringCandidateResponse pay = response("rp_PAY");

			assertThat(pay.suggestedCategory()).as("이 픽스처가 실제로 급여로 분류돼야 한다")
					.isEqualTo(RecurringCategory.PAYROLL);
			assertThat(pay.categoryReason())
					.as("표시 문자열을 파싱해 가리지 않고 통째로 갈아치운다")
					.doesNotContain(keyword)
					.isEqualTo("급여성 반복 규칙과 일치합니다.");
		}

		@Test
		@DisplayName("$ 로 시작하는 낱말이 목록 전체를 죽이지 않는다")
		void dollarKeywordDoesNotBreakTheWholePage() {
			savePayrollClassifiedBy("rp_PAY", "$abc");
			save("rp_RENT", STORE_ID, "가나부동산", rent(), 9_200);

			// 예외가 나면 이 호출 자체가 터진다 — 후보 하나가 페이지를 못 죽인다.
			assertThat(query.list(BUSINESS_ID, STORE_ID, null, 0, 20).getContent())
					.hasSize(2)
					.allSatisfy(v -> assertThat(RecurringCandidateResponse.from(v)).isNotNull());
		}

		@Test
		@DisplayName("급여가 아닌 후보의 근거는 그대로 둔다 — 사업체 상호를 가리면 알 수 없다")
		void nonPayrollReasonIsUntouched() {
			save("rp_RENT", STORE_ID, "가나부동산", rent(), 9_200);

			assertThat(response("rp_RENT").categoryReason()).isEqualTo("상대방명이 임대료 규칙과 일치한다");
		}

		@Test
		@DisplayName("사용자가 결정한 뒤에는 대안 분류를 내리지 않는다 (rec.md §6)")
		void processedCandidateHasNoAlternatives() {
			save("rp_A", STORE_ID, "가나부동산", ambiguous(), 9_200);
			assertThat(response("rp_A").alternativeCategories())
					.as("결정 전에는 엔진이 의심한 분류를 힌트로 준다")
					.containsExactly(RecurringCategory.UTILITY);

			jdbc.update("UPDATE financial.recurring_pattern"
					+ " SET pattern_status='MODIFIED', confirmed_category='RENT',"
					+ "     needs_review=false, review_reason=NULL WHERE public_id='rp_A'");

			assertThat(response("rp_A").alternativeCategories())
					.as("확정한 뒤에도 옛 후보를 내리면 아직 고를 것이 남은 것처럼 보인다")
					.isEmpty();
		}

		@Test
		@DisplayName("사용자 확정값은 추정값과 나란히 내려간다 — 수정 → 재조회 (FR-NORM-008, FR-NORM-010)")
		void confirmedValuesTravelBesideEstimates() {
			save("rp_A", STORE_ID, "가나부동산", rent(), 9_200);
			jdbc.update("UPDATE financial.recurring_pattern"
					+ " SET confirmed_category='LEASE', confirmed_amount=743200, label='커피머신 리스료'"
					+ " WHERE public_id='rp_A'");

			RecurringCandidateResponse a = response("rp_A");
			assertThat(a.suggestedCategory()).as("탐지값은 그대로 남는다").isEqualTo(RecurringCategory.RENT);
			assertThat(a.averageAmount()).isEqualTo(2_500_000L);
			assertThat(a.confirmedCategory()).isEqualTo(RecurringCategory.LEASE);
			assertThat(a.confirmedAmount()).isEqualTo(743_200L);
			assertThat(a.label()).isEqualTo("커피머신 리스료");
			assertThat(a.classificationSource()).as("확정이 있으면 출처는 USER_INPUT 으로 파생된다")
					.isEqualTo(ClassificationSource.USER_INPUT);
		}
	}

	// ────────────────────────────────────────────────────────────

	private static List<String> ids(Page<RecurringCandidateView> page) {
		return page.getContent().stream().map(v -> v.pattern().getPublicId()).toList();
	}

	private RecurringCandidateResponse response(String publicId) {
		return query.list(BUSINESS_ID, STORE_ID, null, 0, 100).getContent().stream()
				.filter(v -> v.pattern().getPublicId().equals(publicId))
				.map(RecurringCandidateResponse::from)
				.findFirst().orElseThrow();
	}

	private RecurringPatternEntity save(String publicId, Long storeId, String merchant,
			CategoryJudgement judgement, int detectionConfidenceBp) {
		return saveForBusiness(BUSINESS_ID, publicId, storeId, merchant, judgement, detectionConfidenceBp);
	}

	private RecurringPatternEntity saveForBusiness(long businessId, String publicId, Long storeId, String merchant,
			CategoryJudgement judgement, int detectionConfidenceBp) {
		DetectedCandidate candidate = candidate(businessId, storeId, merchant, detectionConfidenceBp);
		RecurringPatternEntity entity = RecurringPatternEntity.detected(
				publicId, candidate, judgement, CandidateReview.of(candidate, judgement), null, NOW);
		return patterns.saveAndFlush(entity);
	}

	private void savePayroll(String publicId, String payee, int payeeCount) {
		DetectedCandidate candidate = candidate(BUSINESS_ID, STORE_ID, payee, 9_000);
		CategoryJudgement payroll = new CategoryJudgement(
				RecurringCategory.PAYROLL, ClassificationSource.MERCHANT_RULE, 9_000,
				"같은 날 여러 수취인에게 정액 이체", true, ReviewReason.PAYEE_COUNT_UNCERTAIN, List.of(), null);
		patterns.saveAndFlush(RecurringPatternEntity.detected(
				publicId, candidate, payroll, CandidateReview.of(candidate, payroll), payeeCount, NOW));
	}

	private static DetectedCandidate candidate(long businessId, Long storeId, String merchant, int detectionConfidenceBp) {
		return new DetectedCandidate(
				new CandidateKey(new MerchantGroup(businessId, storeId, Direction.OUT, merchant), Frequency.MONTHLY),
				new Periodicity(Frequency.MONTHLY, 30, 5, 9_500),
				2_500_000L, 1_000L, 3,
				LocalDate.of(2026, 6, 5), LocalDate.of(2026, 8, 5), LocalDate.of(2026, 9, 5),
				detectionConfidenceBp, List.of(901L, 902L, 903L));
	}

	/** 규칙 둘이 걸려 대안이 남는 판정. */
	private static CategoryJudgement ambiguous() {
		return new CategoryJudgement(RecurringCategory.RENT, ClassificationSource.MERCHANT_RULE,
				7_200, "규칙 2개가 걸렸다", true, ReviewReason.LOW_CONFIDENCE,
				List.of(RecurringCategory.UTILITY), null);
	}

	/**
	 * 사용자 급여 규칙이 {@code keyword} 로 걸린 후보.
	 *
	 * <p>근거 문장을 손으로 쓰지 않고 <b>실제 {@link CategoryClassifier} 를 돌린다</b> —
	 * 손으로 쓰면 분류기가 실제로 만드는 모양(따옴표 중첩 등)을 놓친다.
	 */
	private void savePayrollClassifiedBy(String publicId, String keyword) {
		DetectedCandidate candidate = candidate(BUSINESS_ID, STORE_ID, keyword, 9_000);
		MerchantRuleSet rules = MerchantRuleSet.withUserRules(List.of(
				MerchantRule.user(RecurringCategory.PAYROLL, keyword, MerchantRule.Target.MERCHANT)));
		CategoryJudgement payroll = CategoryClassifier.classify(keyword, List.of(), rules);
		patterns.saveAndFlush(RecurringPatternEntity.detected(
				publicId, candidate, payroll, CandidateReview.of(candidate, payroll), null, NOW));
	}

	private static CategoryJudgement rent() {
		return new CategoryJudgement(RecurringCategory.RENT, ClassificationSource.MERCHANT_RULE,
				9_400, "상대방명이 임대료 규칙과 일치한다", false, null, List.of(), null);
	}

	private static CategoryJudgement lowConfidence(RecurringCategory category) {
		return new CategoryJudgement(category, ClassificationSource.MERCHANT_RULE,
				7_000, "규칙이 걸렸으나 신뢰도가 낮다", true, ReviewReason.LOW_CONFIDENCE, List.of(), null);
	}

	private static CategoryJudgement unclassified() {
		return new CategoryJudgement(RecurringCategory.UNCLASSIFIED, ClassificationSource.MERCHANT_RULE,
				0, "일치하는 규칙이 없다", true, ReviewReason.UNCLASSIFIED, List.of(), null);
	}

	private void insertCashFlowEvent(long id, String publicId, String occurredAt, long amount) {
		jdbc.update("""
				INSERT INTO financial.cash_flow_event
				  (cash_flow_event_id, business_id, event_type, direction, amount, flow_status,
				   occurred_at, source_type, affects_cash_balance, is_excluded, is_one_time,
				   created_at, updated_at, classification_source, user_confirmed, review_status,
				   store_id, public_id)
				VALUES (?, ?, 'RENT', 'OUT', ?, 'OBSERVED', ?::timestamptz, 'BANK', true, false,
				        false, now(), now(), 'MERCHANT_RULE', false, 'NONE', ?, ?)
				""", id, BUSINESS_ID, amount, occurredAt, STORE_ID, publicId);
	}

	private long insertTwin() {
		jdbc.update("INSERT INTO financial.financial_twin (financial_twin_id, business_id, created_at, updated_at, store_id)"
				+ " VALUES (1, ?, now(), now(), ?)", BUSINESS_ID, STORE_ID);
		return 1L;
	}

	private long insertTwinVersion(long twinId, long versionNo, String publicId) {
		jdbc.update("""
				INSERT INTO financial.financial_twin_version
				  (twin_version_id, financial_twin_id, version_no, as_of_at, current_cash_balance,
				   generation_reason, created_at, unclassified_transaction_count, unmatched_settlement_count, public_id)
				VALUES (?, ?, ?, now(), 0, 'INITIAL', now(), 0, 0, ?)
				""", versionNo, twinId, versionNo, publicId);
		return versionNo;
	}

	private void insertTwinPattern(long twinVersionId, long recurringPatternId) {
		jdbc.update("""
				INSERT INTO financial.financial_twin_pattern
				  (twin_version_id, source_recurring_pattern_id, direction, frequency, interval_value,
				   average_amount, pattern_status, created_at)
				VALUES (?, ?, 'OUT', 'MONTHLY', 1, 2500000, 'CONFIRMED', now())
				""", twinVersionId, recurringPatternId);
	}
}
