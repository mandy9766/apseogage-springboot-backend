package com.ssafy.apseogage.simulation.ai.summary;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class DecimalMoneyValidationTest {
	private final FigureExtractor extractor = new FigureExtractor();
	private final SummaryVerifier verifier = new SummaryVerifier(extractor);

	@ParameterizedTest
	@CsvSource(value = {
			"1.5만원|15000", "-1.5억원|-150000000", "+1.25만원|12500",
			"−1.5억원|-150000000", "1.5억 2.25만원|150022500",
			"1,234.5만원|12345000", "0.0001만원|1", "-0.5원|-0.5",
			"2억 3,450만 6,700원|234506700", "- 1.5억원|-150000000"
	}, delimiter = '|')
	void preservesWholeAmountAndSign(String text, String expected) {
		var figures = extractor.extract(List.of("금액은 " + text + "입니다."));
		assertThat(figures).hasSize(1);
		assertThat(figures.getFirst().raw()).isEqualTo(text);
		assertThat(figures.getFirst().value()).isEqualByComparingTo(expected);
	}

	@ParameterizedTest
	@CsvSource(value = {"1.5만원|15000", "-1.5억원|-150000000"}, delimiter = '|')
	void acceptsExactConfirmedDecimalAmount(String text, long expected) {
		assertThat(verifier.verify(summary(text), List.of(metric(expected))).passed()).isTrue();
	}

	@ParameterizedTest
	@CsvSource(value = {"1.5만원|50000", "-1.5억원|500000000"}, delimiter = '|')
	void rejectsPreviouslyAcceptedSuffix(String text, long suffix) {
		var result = verifier.verify(summary(text), List.of(metric(suffix)));
		assertThat(result.passed()).isFalse();
		assertThat(result.mismatchCount()).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = {"1.2.5만원", "--1.5억원", "1,,500원", "1,50원", "1억 -5만원"})
	void malformedAmountCannotHideBesideValidZero(String text) {
		var result = verifier.verify(summary("0원과 " + text),
				List.of(metric(0), metric(50000), metric(500000000), metric(1500), metric(150), metric(-50000)));
		assertThat(result.passed()).isFalse();
		assertThat(result.mismatchCount()).isGreaterThanOrEqualTo(1);
	}

	private static GeneratedSummary summary(String text) {
		return new GeneratedSummary("금액은 " + text + "입니다.", List.of(), List.of());
	}

	@ParameterizedTest
	@ValueSource(strings = {"100원, 200원", "100원,200원", "100원. 200원"})
	void sentencePunctuationDoesNotInvalidateMoney(String text) {
		var result = verifier.verify(summary(text), List.of(metric(100), metric(200)));
		assertThat(result.passed()).isTrue();
		assertThat(result.checkedFigures()).isEqualTo(2);
	}

	private static SummaryMetric metric(long value) {
		return SummaryMetric.money("CASH", "잔액", value,
				LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30));
	}
}
