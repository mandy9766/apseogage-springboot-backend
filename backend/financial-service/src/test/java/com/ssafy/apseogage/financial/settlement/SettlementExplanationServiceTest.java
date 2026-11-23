package com.ssafy.apseogage.financial.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.ssafy.apseogage.financial.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.financial.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.financial.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.financial.settlement.application.SettlementAssumptionService;
import com.ssafy.apseogage.financial.settlement.application.SettlementExplanationService;
import com.ssafy.apseogage.financial.settlement.application.SettlementExplanationService.Generator;
import com.ssafy.apseogage.financial.settlement.application.SettlementExplanationService.Narrative;
import com.ssafy.apseogage.financial.settlement.domain.SettlementEstimator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SettlementExplanationServiceTest {

	private final SettlementAssumptionService assumptions = mock(SettlementAssumptionService.class);
	private final Generator generator = mock(Generator.class);
	private final SettlementExplanationService service = service(Optional.of(generator));

	@BeforeEach
	void setup() {
		when(assumptions.inspect(1, 2, "private-pos-id", "private-bank-id")).thenReturn(view(true));
		when(generator.generate(any())).thenReturn(new Narrative("추정 실효 공제율은 2.0123%입니다.",
				List.of("일대일 대응 표본 수는 3건입니다.", "추정 입금 지연은 달력일 기준 2일입니다."),
				List.of("표본이 적으면 추정 조건이 달라질 수 있습니다."), List.of("이 추정 조건을 확인해 주시겠어요?")));
	}

	@Test
	void usesExistingVerifierWithoutRoundingRateAndKeepsApprovalSeparate() {
		var result = service.explain(1, 2, "private-pos-id", "private-bank-id");
		assertThat(result.status()).isEqualTo("GENERATED");
		assertThat(result.evidenceHash()).isEqualTo("a".repeat(64));
		assertThat(result.expectedVersion()).isZero();
		assertThat(result.decisionStatus()).isEqualTo("NONE");
		assertThat(result.confirmationQuestion()).contains("확인");
		verify(assumptions, never()).decide(anyLong(), anyLong(), anyString(), anyString(), any(), anyLong());
		var context = ArgumentCaptor.forClass(SettlementExplanationService.Context.class);
		verify(generator).generate(context.capture());
		assertThat(context.getValue().metrics().getFirst().value()).isEqualByComparingTo("2.0123");
		assertThat(context.getValue().toString()).doesNotContain("private-pos-id", "private-bank-id", "private-transaction");
	}

	@Test
	void unavailableModelDoesNotChangeDecisionOrInventText() {
		when(generator.generate(any())).thenThrow(new IllegalStateException("test provider down"));
		var result = service.explain(1, 2, "private-pos-id", "private-bank-id");
		assertThat(result.status()).isEqualTo("UNAVAILABLE");
		assertThat(result.headline()).isEmpty();
		assertThat(result.body()).isEmpty();
	}

	@Test
	void absentConfigurationDoesNotCallGenerator() {
		assertThat(service(Optional.empty()).explain(1, 2, "private-pos-id", "private-bank-id").status()).isEqualTo("UNAVAILABLE");
		verifyNoInteractions(generator);
	}

	@Test
	void insufficientEvidenceSkipsAi() {
		when(assumptions.inspect(1, 2, "private-pos-id", "private-bank-id")).thenReturn(view(false));
		assertThat(service.explain(1, 2, "private-pos-id", "private-bank-id").status()).isEqualTo("NOT_APPLICABLE");
		verifyNoInteractions(generator);
	}

	@Test
	void inventedNumbersAndDatesAreDiscardedIncludingQuestions() {
		for (String invalid : List.of("공제율은 2.1%입니다.", "2026년 12월 25일 입금됩니다.", "99일 뒤로 확인할까요?")) {
			when(generator.generate(any())).thenReturn(new Narrative("추정 공제율은 2.0123%입니다.", List.of("추정 조건입니다."), List.of(), List.of(invalid)));
			assertThat(service.explain(1, 2, "private-pos-id", "private-bank-id").status()).isEqualTo("DISCARDED");
		}
	}

	@Test
	void falselyClaimingBusinessDaysOrApprovalIsDiscarded() {
		for (String invalid : List.of("2영업일 뒤입니다.", "승인이 완료되었습니다.", "입금되었습니다.")) {
			when(generator.generate(any())).thenReturn(new Narrative("추정 공제율은 2.0123%입니다.", List.of(invalid), List.of(), List.of("확인할까요?")));
			assertThat(service.explain(1, 2, "private-pos-id", "private-bank-id").status()).isEqualTo("DISCARDED");
		}
	}

	@Test
	void primaryRateCannotUseMinimumMetricValue() {
		when(generator.generate(any())).thenReturn(new Narrative("추정 실효 공제율은 2%입니다.",
				List.of("표본에 한계가 있습니다."), List.of(), List.of("이 추정 조건을 확인할까요?")));
		assertThat(service.explain(1, 2, "private-pos-id", "private-bank-id").status()).isEqualTo("DISCARDED");
	}

	@Test
	void unrecognizedDatesAndAmountsCannotHideBehindValidHeadline() {
		for (String invalid : List.of("입금 예정일은 2026.12.25입니다.", "2026/12/25에 들어옵니다.", "예상 공제액: 9999", "관측 실효 공제율 최솟값은 2.02%입니다.",
				"입금 지연은 사흘입니다.", "공제율은 삼 퍼센트입니다.", "두 달 뒤입니다.", "Ⅲ일 뒤입니다.")) {
			for (boolean inLimitations : List.of(false, true)) {
				when(generator.generate(any())).thenReturn(new Narrative("추정 실효 공제율은 2.0123%입니다.",
						inLimitations ? List.of("표본에 한계가 있습니다.") : List.of(invalid),
						inLimitations ? List.of(invalid) : List.of(), List.of("이 추정 조건을 확인할까요?")));
				assertThat(service.explain(1, 2, "private-pos-id", "private-bank-id").status()).isEqualTo("DISCARDED");
			}
		}
	}

	@Test
	void approvalClaimsInEveryDisplayedFieldAreDiscarded() {
		for (String invalid : List.of("이 가정을 승인했습니다.", "입금일은 확정입니다.", "추정 조건을 적용했습니다.", "이 추정 조건으로 입금을 받았습니다.")) {
			for (int field = 0; field < 3; field++) {
				when(generator.generate(any())).thenReturn(new Narrative("추정 실효 공제율은 2.0123%입니다.",
						field == 0 ? List.of(invalid) : List.of("표본에 한계가 있습니다."),
						field == 1 ? List.of(invalid) : List.of(),
						field == 2 ? List.of(invalid) : List.of("이 추정 조건을 확인할까요?")));
				assertThat(service.explain(1, 2, "private-pos-id", "private-bank-id").status()).isEqualTo("DISCARDED");
			}
		}
	}

	@Test
	void narrativeWithoutQuestionOrWithoutAnyMetricIsDiscarded() {
		when(generator.generate(any())).thenReturn(new Narrative("추정 조건입니다.", List.of("확인 전입니다."), List.of(), List.of("확인할까요?")));
		assertThat(service.explain(1, 2, "private-pos-id", "private-bank-id").status()).isEqualTo("DISCARDED");
		when(generator.generate(any())).thenReturn(new Narrative("2.0123%입니다.", List.of("추정입니다."), List.of(), List.of()));
		assertThat(service.explain(1, 2, "private-pos-id", "private-bank-id").status()).isEqualTo("DISCARDED");
	}

	private SettlementExplanationService service(Optional<Generator> generator) {
		return new SettlementExplanationService(assumptions, generator, new SummaryVerifier(new FigureExtractor()), new SafetyPolicyGuard());
	}

	private SettlementAssumptionService.View view(boolean estimated) {
		LocalDate from = LocalDate.of(2026, 8, 1);
		var e = new SettlementEstimator.Evidence(from, 100000, "private-transaction", from.plusDays(2), 98000, new BigDecimal("0.02"));
		var estimate = estimated ? new SettlementEstimator.Estimate(SettlementEstimator.Status.ESTIMATED,
				new BigDecimal("0.020123"), new BigDecimal("0.02"), new BigDecimal("0.0202"), 2, List.of(e, e, e), "UNIQUE_STABLE_PATTERN")
				: SettlementEstimator.empty(SettlementEstimator.Status.INSUFFICIENT_DATA, "INSUFFICIENT_OBSERVATIONS");
		return new SettlementAssumptionService.View("private-pos-id", "private-bank-id", false, null, "calendar-v1", "CALENDAR_DAYS",
				from, from.plusDays(30), from.plusDays(16), 3, 3, "a".repeat(64), estimate, null);
	}
}
