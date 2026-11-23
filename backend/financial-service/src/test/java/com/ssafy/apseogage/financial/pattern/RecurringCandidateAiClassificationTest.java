package com.ssafy.apseogage.financial.pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateAiClassification;
import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateDecision;
import com.ssafy.apseogage.financial.pattern.application.TransactionClassificationGateway;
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
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** AI-007 Financial 연결: 선별, 임계값, 저장 시점 경합 보호를 실제 DB로 검증한다. */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class RecurringCandidateAiClassificationTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;

	@Autowired RecurringCandidateAiClassification classification;
	@Autowired RecurringCandidateDecision decision;
	@Autowired RecurringPatternRepository patterns;
	@MockitoBean TransactionClassificationGateway gateway;
	@Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

	@BeforeEach
	void resetState() {
		jdbc.update("DELETE FROM financial.recurring_pattern_event");
		patterns.deleteAll();
		jdbc.update("DELETE FROM financial.cash_flow_event");
		reset(gateway);
	}

	@Test void noSemanticEvidenceSkipsAi() {
		save("rp_EMPTY", new CategoryJudgement(RecurringCategory.UNCLASSIFIED,
				ClassificationSource.MERCHANT_RULE, 0, "미분류", true,
				ReviewReason.UNCLASSIFIED, List.of(), null), "");
		assertThat(classification.classify(BUSINESS_ID, STORE_ID, "rp_EMPTY").getCategorySource())
				.isEqualTo(ClassificationSource.MERCHANT_RULE);
		verifyNoInteractions(gateway);
	}

	@Test void merchantOnlyEvidenceCanReceiveAiSuggestion() {
		save("rp_MERCHANT", new CategoryJudgement(RecurringCategory.UNCLASSIFIED,
				ClassificationSource.MERCHANT_RULE, 0, "미분류", true,
				ReviewReason.UNCLASSIFIED, List.of(), null));
		when(gateway.suggest(any())).thenAnswer(invocation -> {
			TransactionClassificationGateway.Context context = invocation.getArgument(0);
			assertThat(context.merchantDescriptor()).isEqualTo("비식별 상호");
			assertThat(context.alternatives()).isEmpty();
			assertThat(context.memoKeywords()).isEmpty();
			return new TransactionClassificationGateway.Suggestion(
					RecurringCategory.SUBSCRIPTION, 7800, "상호 근거");
		});
		assertThat(classification.classify(BUSINESS_ID, STORE_ID, "rp_MERCHANT").getCategorySource())
				.isEqualTo(ClassificationSource.AI_INTERPRETED);
	}

	@Test void sendsOnlyAllowlistedKeywordsFromScopedEvidence() {
		saveUnclassified("rp_KEYWORDS");
		long id = patterns.findByPublicIdAndBusinessId("rp_KEYWORDS", BUSINESS_ID)
				.orElseThrow().getRecurringPatternId();
		jdbc.update("""
			INSERT INTO financial.cash_flow_event
			(business_id, store_id, public_id, event_type, direction, amount, flow_status,
			 source_type, affects_cash_balance, is_excluded, is_one_time, created_at, updated_at,
			 classification_source, user_confirmed, review_status, description)
			VALUES (77, 42, 'cfe_keywords', 'OTHER', 'OUT', 100, 'OBSERVED', 'BANK', true,
			 false, false, now(), now(), 'MERCHANT_RULE', false, 'NONE', '김개인 110-123-456789 월 이용료')
			""");
		jdbc.update("""
			INSERT INTO financial.recurring_pattern_event (recurring_pattern_id, cash_flow_event_id, created_at)
			SELECT ?, cash_flow_event_id, now() FROM financial.cash_flow_event WHERE public_id='cfe_keywords'
			""", id);
		when(gateway.suggest(any())).thenAnswer(invocation -> {
			String context = invocation.getArgument(0).toString();
			assertThat(context).contains("월 이용료", "김개인", "비식별 상호");
			return new TransactionClassificationGateway.Suggestion(RecurringCategory.SUBSCRIPTION, 7800, "이용료 근거");
		});
		assertThat(classification.classify(BUSINESS_ID, STORE_ID, "rp_KEYWORDS").getCategorySource())
				.isEqualTo(ClassificationSource.AI_INTERPRETED);
	}

    @Test void expiredAnalysisLeaseCannotSaveLateAiResult() {
        saveUnclassified("rp_EXPIRED");
        var alive=new java.util.concurrent.atomic.AtomicBoolean(true);
        when(gateway.suggest(any())).thenAnswer(call -> {
            alive.set(false);
            return new TransactionClassificationGateway.Suggestion(RecurringCategory.SUBSCRIPTION,7800,"이용료 근거");
        });
        assertThatThrownBy(() -> classification.classify(BUSINESS_ID,STORE_ID,"rp_EXPIRED",() -> {
            if(!alive.get())throw new IllegalStateException("lease lost");
        })).hasMessage("lease lost");
        assertThat(patterns.findByPublicIdAndBusinessId("rp_EXPIRED",BUSINESS_ID).orElseThrow().getCategorySource())
                .isEqualTo(ClassificationSource.MERCHANT_RULE);
    }
	@Test void staleAiResultDoesNotOverwriteRefreshedCandidate() {
		saveUnclassified("rp_STALE");
		when(gateway.suggest(any())).thenAnswer(invocation -> {
			jdbc.update("UPDATE financial.recurring_pattern SET updated_at=updated_at+interval '1 second' WHERE public_id='rp_STALE'");
			return new TransactionClassificationGateway.Suggestion(RecurringCategory.RENT, 9500, "오래된 근거");
		});
		assertThat(classification.classify(BUSINESS_ID, STORE_ID, "rp_STALE").getCategorySource())
				.isEqualTo(ClassificationSource.MERCHANT_RULE);
	}

	@Test
	@DisplayName("AI 제안·신뢰도·근거를 저장하지만 사용자 확정값은 쓰지 않는다")
	void storesSuggestionWithoutConfirmation() {
		saveUnclassified("rp_AI");
		when(gateway.suggest(any())).thenReturn(new TransactionClassificationGateway.Suggestion(
				RecurringCategory.SUBSCRIPTION, 9_100, "매월 반복되는 이용료 성격입니다."));

		RecurringPatternEntity result = classification.classify(BUSINESS_ID, STORE_ID, "rp_AI");

		assertThat(result.getSuggestedCategory()).isEqualTo(RecurringCategory.SUBSCRIPTION);
		assertThat(result.getCategorySource()).isEqualTo(ClassificationSource.AI_INTERPRETED);
		assertThat(result.getCategoryConfidence()).isEqualByComparingTo("0.9100");
		assertThat(result.getCategoryReason()).isEqualTo("매월 반복되는 이용료 성격입니다.");
		assertThat(result.getConfirmedCategory()).isNull();
		assertThat(result.getPatternStatus()).isEqualTo(PatternStatus.DETECTED);
		assertThat(result.isNeedsReview()).isTrue();
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({
			"RENT,0.59999,UNCLASSIFIED,UNCLASSIFIED,false",
			"RENT,0.599999999999999999999,UNCLASSIFIED,UNCLASSIFIED,false",
			"RENT,0.60000,RENT,LOW_CONFIDENCE,false",
			"RENT,0.60001,RENT,LOW_CONFIDENCE,false",
			"RENT,0.84999,RENT,LOW_CONFIDENCE,false",
			"RENT,0.85000,RENT,UNCLASSIFIED,false",
			"RENT,0.85001,RENT,UNCLASSIFIED,false",
			"UNCLASSIFIED,0.59999,UNCLASSIFIED,UNCLASSIFIED,false",
			"UNCLASSIFIED,0.60000,UNCLASSIFIED,UNCLASSIFIED,true",
			"UNCLASSIFIED,0.60001,UNCLASSIFIED,UNCLASSIFIED,true"
	})
	void exactHttpConfidenceControlsPersistedPolicy(String category, String confidence,
			RecurringCategory expectedCategory, ReviewReason expectedReview, boolean rejected) throws Exception {
		saveUnclassified("rp_BOUNDARY");
		var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/internal/ai/transaction-classifications", exchange -> {
			byte[] body = ("{\"category\":\"" + category + "\",\"confidence\":" + confidence
					+ ",\"reason\":\"분류 근거\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		try {
			var client = new com.ssafy.apseogage.financial.pattern.infrastructure.AiTransactionClassificationClient(
					"http://127.0.0.1:" + server.getAddress().getPort());
			when(gateway.suggest(any())).thenAnswer(call -> client.suggest(call.getArgument(0)));
			if (rejected) {
				assertThatThrownBy(() -> classification.classify(BUSINESS_ID, STORE_ID, "rp_BOUNDARY"))
						.isInstanceOfSatisfying(BusinessException.class,
								e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.AI_SCHEMA_ERROR));
			} else {
				classification.classify(BUSINESS_ID, STORE_ID, "rp_BOUNDARY");
			}
			var persisted = patterns.findByPublicIdAndBusinessId("rp_BOUNDARY", BUSINESS_ID).orElseThrow();
			assertThat(persisted.getSuggestedCategory()).isEqualTo(expectedCategory);
			assertThat(persisted.getReviewReason()).isEqualTo(expectedReview);
			assertThat(persisted.getCategorySource()).isEqualTo(rejected
					? ClassificationSource.MERCHANT_RULE : ClassificationSource.AI_INTERPRETED);
			assertThat(persisted.getConfirmedCategory()).isNull();
			assertThat(persisted.isNeedsReview()).isTrue();
		} finally { server.stop(0); }
	}

	@Test
	@DisplayName("0.60 미만은 AI가 카테고리를 말해도 미분류로 유지한다")
	void lowConfidenceStaysUnclassified() {
		saveUnclassified("rp_LOW");
		when(gateway.suggest(any())).thenReturn(new TransactionClassificationGateway.Suggestion(
				RecurringCategory.RENT, 5_999, "근거가 충분하지 않습니다."));

		RecurringPatternEntity result = classification.classify(BUSINESS_ID, STORE_ID, "rp_LOW");

		assertThat(result.getSuggestedCategory()).isEqualTo(RecurringCategory.UNCLASSIFIED);
		assertThat(result.getReviewReason()).isEqualTo(ReviewReason.UNCLASSIFIED);
	}

	@Test
	@DisplayName("AI 호출 중 사용자가 확정하면 저장 시점 재검사가 AI 결과를 버린다")
	void userDecisionWinsRace() {
		saveUnclassified("rp_RACE");
		when(gateway.suggest(any())).thenAnswer(invocation -> {
			decision.apply(BUSINESS_ID, STORE_ID, "rp_RACE", PatternStatus.MODIFIED,
					RecurringCategory.LEASE, null, null, null);
			return new TransactionClassificationGateway.Suggestion(
					RecurringCategory.RENT, 9_500, "임대료로 보입니다.");
		});

		assertThatThrownBy(() -> classification.classify(BUSINESS_ID, STORE_ID, "rp_RACE"))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.CANDIDATE_ALREADY_PROCESSED));
		RecurringPatternEntity stored = patterns.findByPublicIdAndBusinessId("rp_RACE", BUSINESS_ID).orElseThrow();
		assertThat(stored.getConfirmedCategory()).isEqualTo(RecurringCategory.LEASE);
		assertThat(stored.getCategorySource()).isEqualTo(ClassificationSource.MERCHANT_RULE);
	}

	@Test
	@DisplayName("Rule이 이미 분류한 후보는 AI를 호출하지 않는다")
	void ruleClassificationIsNotOverwritten() {
		saveClassified("rp_RULE");

		assertThatThrownBy(() -> classification.classify(BUSINESS_ID, STORE_ID, "rp_RULE"))
				.isInstanceOf(BusinessException.class);
		verifyNoInteractions(gateway);
	}

	private void saveUnclassified(String publicId) {
		save(publicId, new CategoryJudgement(RecurringCategory.UNCLASSIFIED,
				ClassificationSource.MERCHANT_RULE, 0, "일치하는 규칙이 없다", true,
				ReviewReason.UNCLASSIFIED, List.of(RecurringCategory.RENT, RecurringCategory.UTILITY), null));
	}

	private void saveClassified(String publicId) {
		save(publicId, new CategoryJudgement(RecurringCategory.RENT,
				ClassificationSource.MERCHANT_RULE, 9_300, "임대료 규칙 일치", false,
				null, List.of(), null));
	}

	private void save(String publicId, CategoryJudgement judgement) {
		save(publicId, judgement, "비식별 상호");
	}

	private void save(String publicId, CategoryJudgement judgement, String merchant) {
		DetectedCandidate candidate = new DetectedCandidate(
				new CandidateKey(new MerchantGroup(BUSINESS_ID, STORE_ID, Direction.OUT, merchant), Frequency.MONTHLY),
				new Periodicity(Frequency.MONTHLY, 30, 5, 9_500), 100_000L, 1_000L, 3,
				LocalDate.of(2026, 6, 5), LocalDate.of(2026, 8, 5), LocalDate.of(2026, 9, 5),
				9_200, List.of(1L, 2L, 3L));
		patterns.saveAndFlush(RecurringPatternEntity.detected(publicId, candidate, judgement,
				CandidateReview.of(candidate, judgement), null, Instant.parse("2026-09-18T00:00:00Z")));
	}
}
