package com.ssafy.apseogage.financial.ai.summary;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.financial.ai.summary.domain.ExtractedFigure;
import com.ssafy.apseogage.financial.ai.summary.domain.MetricUnit;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 문장에서 숫자를 뽑는 규칙 (Spec 설계 4).
 *
 * <p>Docker 가 필요하지 않다. 순수 로직이다.
 */
class FigureExtractorTest {

	private final FigureExtractor extractor = new FigureExtractor();

	private List<ExtractedFigure> extract(String sentence) {
		return extractor.extract(List.of(sentence));
	}

	@Nested
	@DisplayName("표기 변형은 같은 값으로 정규화한다")
	class Normalization {

		@ParameterizedTest
		@DisplayName("금액 표기 — 콤마·만·억·부호")
		@CsvSource({
				"'1,240,000원',       1240000",
				"'1240000원',         1240000",
				"'124만원',           1240000",
				"'+1,240,000원',      1240000",
				"'-500,000원',        -500000",
				"'1억원',             100000000",
				// 복합 표기. 못 읽으면 정상 요약이 폐기된다 (오탐).
				"'1억 2000만원',      120000000",
				"'1억 2,000만원',     120000000",
				"'2억 3,450만 6,700원', 234506700",
		})
		void moneyForms(String sentence, long expected) {
			assertThat(extract(sentence))
					.filteredOn(f -> f.unit() == MetricUnit.KRW)
					.extracting(ExtractedFigure::value)
					.contains(BigDecimal.valueOf(expected));
		}

		@ParameterizedTest
		@DisplayName("비율 표기 — % 와 %p 를 같게 다룬다")
		@CsvSource({
				"'25.5% 입니다',   25.5",
				"'4.2%p 올랐다',   4.2",
				"'-3.1% 내렸다',   -3.1",
				"'21% 수준',       21",
		})
		void percentForms(String sentence, String expected) {
			assertThat(extract(sentence))
					.filteredOn(f -> f.unit() == MetricUnit.PERCENT)
					.extracting(f -> f.value().stripTrailingZeros())
					.contains(new BigDecimal(expected).stripTrailingZeros());
		}

		@Test
		@DisplayName("건수와 일수를 구분한다")
		void countAndDays() {
			List<ExtractedFigure> figures = extract("미분류 거래 3건이 남았고 데이터는 45일분입니다.");

			assertThat(figures)
					.filteredOn(f -> f.unit() == MetricUnit.COUNT)
					.extracting(f -> f.value().intValue())
					.containsExactly(3);
			assertThat(figures)
					.filteredOn(f -> f.unit() == MetricUnit.DAYS)
					.extracting(f -> f.value().intValue())
					.containsExactly(45);
		}
	}

	@Nested
	@DisplayName("단위 없는 숫자를 금액으로 추정하지 않는다 (오탐 방지)")
	class NoGuessing {

		@ParameterizedTest
		@DisplayName("단위가 없으면 뽑지 않는다")
		@ValueSource(strings = {
				"8월 요약입니다.",
				"2026년 상황입니다.",
				"지난 3개월 추세입니다.",
		})
		void ignoresBareNumbers(String sentence) {
			// 3개월의 3 은 건수도 일수도 아니다. 금액으로 오인하면 정상 요약이 폐기된다.
			assertThat(extract(sentence))
					.filteredOn(f -> f.unit() == MetricUnit.KRW)
					.isEmpty();
		}

		@Test
		@DisplayName("같은 숫자를 두 단위로 세지 않는다")
		void doesNotDoubleCount() {
			// 25원 의 25 가 비율로도 잡히면 checkedFigures 가 부풀려진다.
			assertThat(extract("25원입니다.")).hasSize(1);
		}
	}

	@Nested
	@DisplayName("여러 문장·중복")
	class MultipleSentences {

		@Test
		@DisplayName("문장 여러 개에서 모두 뽑는다")
		void acrossSentences() {
			List<ExtractedFigure> figures = extractor.extract(List.of(
					"매출은 32,400,000원입니다.",
					"재료비 비중은 25.5%입니다."));

			assertThat(figures).hasSize(2);
		}

		@Test
		@DisplayName("같은 값을 두 번 말하면 두 번 센다")
		void countsDuplicates() {
			// checkedFigures 가 실제로 검증한 횟수를 뜻해야 한다 (Spec E4).
			assertThat(extract("순현금흐름 1,240,000원. 즉 1,240,000원이 늘었습니다."))
					.hasSize(2);
		}

		@Test
		@DisplayName("null·빈 문장을 건너뛴다")
		void skipsBlank() {
			assertThat(extractor.extract(java.util.Arrays.asList(null, "", "   "))).isEmpty();
		}
	}
}
