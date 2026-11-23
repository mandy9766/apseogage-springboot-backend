package com.ssafy.apseogage.simulation.ai.summary.application;

import com.ssafy.apseogage.simulation.ai.summary.domain.ExtractedDate;
import com.ssafy.apseogage.simulation.ai.summary.domain.ExtractedFigure;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.simulation.ai.summary.domain.MetricUnit;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * AI 문장의 숫자를 확정 수치와 대조한다 (FR-AI-010).
 *
 * <p><b>이 클래스가 이 작업의 존재 이유다.</b> 금융 서비스에서 AI 가 틀린 숫자를 말하는
 * 것은 아무 말도 하지 않는 것보다 나쁘다. 사용자는 요약을 읽고 판단을 내린다.
 *
 * <p>판정은 전부 아니면 전무다. 틀린 숫자만 고쳐 끼우지 않는다 — 나머지 문장이 그 숫자를
 * 전제로 쓰였다는 사실을 무시하게 된다. "매출은 3,240만원으로 7월보다 6.1% 늘었습니다"
 * 에서 매출만 고치면 {@code 6.1%} 가 근거 없는 값이 된다 (Spec 설계 1).
 */
@Component
public class SummaryVerifier {

	private final FigureExtractor extractor;

	public SummaryVerifier(FigureExtractor extractor) {
		this.extractor = extractor;
	}

	/**
	 * 문장의 숫자를 확정 수치와 대조한다.
	 *
	 * @param summary 검증할 요약 초안
	 * @param metrics 확정 수치. 이 목록에 없는 숫자는 근거가 없다
	 */
	public VerificationResult verify(GeneratedSummary summary, List<SummaryMetric> metrics) {
		return verify(summary, metrics, List.of());
	}

	/**
	 * 숫자와 <b>시점</b>을 함께 대조한다.
	 *
	 * <p>날짜를 검증하지 않으면 챗봇에서 가장 흔한 질문("언제 부족해져요?")의 답이
	 * 무검증으로 나간다. AI 가 시점을 틀리게 말해도 잡지 못하면 사용자가 그 날짜를 믿고
	 * 자금을 준비한다 — 금액을 틀리는 것과 같은 무게의 피해다 (FR-AI-010).
	 *
	 * @param timepoints 확정 시점. 비어 있으면 문장에 날짜가 있으면 안 된다
	 */
	public VerificationResult verify(
			GeneratedSummary summary,
			List<SummaryMetric> metrics,
			List<SummaryTimepoint> timepoints) {

		return verify(summary, metrics, timepoints, List.of());
	}

	/**
	 * 서버가 <b>그대로 인용하라고 준 문장</b>까지 근거로 본다.
	 *
	 * <p>개선안("장비 구매 실행을 2026-12로 이동")처럼 Engine 이 만든 문구를 모델에게
	 * 건네고 그대로 옮기라고 지시하는 경우가 있다 ({@code BR-013}). 그 안에 든 달은
	 * 모델이 지어낸 것이 아니라 <b>우리가 준 것</b>이다. 확정 시점하고만 대조하면
	 * 지시를 정확히 따른 문장이 폐기된다.
	 *
	 * <p>금액은 이미 이 문제를 풀어 뒀다 — 개선안의 금액을 {@code metrics} 에 실어
	 * 검증 가능하게 만들었다. 달에는 그 대응물이 없었다.
	 *
	 * @param quoted 모델에게 인용하라고 준 문장들. 여기 든 날짜는 근거가 있다
	 */
	public VerificationResult verify(
			GeneratedSummary summary,
			List<SummaryMetric> metrics,
			List<SummaryTimepoint> timepoints,
			List<String> quoted) {

		List<ExtractedFigure> figures = extractor.extract(summary.allSentences());

		// 단위별로 허용 값 집합을 만든다. 같은 값이 여러 지표에 있을 수 있으므로
		// 값 -> 코드 목록이 아니라 값 -> 대표 코드 하나만 기록한다 (진단용).
		Map<MetricUnit, Map<BigDecimal, String>> allowed = new LinkedHashMap<>();
		for (SummaryMetric metric : metrics) {
			allowed.computeIfAbsent(metric.unit(), u -> new LinkedHashMap<>())
					.putIfAbsent(normalize(metric.value()), metric.code());
		}

		int mismatches = 0;
		List<String> codes = new ArrayList<>();

		for (ExtractedFigure figure : figures) {
			Map<BigDecimal, String> byValue = allowed.get(figure.unit());
			if (!figure.valid() || byValue == null) {
				// 그 단위의 확정 수치가 아예 없다. 근거 없는 숫자다.
				mismatches++;
				continue;
			}
			String code = byValue.get(normalize(figure.value()));
			if (code == null) {
				// 값이 확정 수치에 없다. 환각이거나 예측값이다 (Spec E2).
				mismatches++;
			}
		}

		// 어긋난 지표 코드를 남긴다. 확정 수치에 아예 없는 값은 코드가 없어 개수로만 센다.
		// 값 자체는 절대 담지 않는다 (Spec 설계 7).
		if (mismatches > 0) {
			codes = suspectCodes(figures, allowed);
		}

		DateCheck dates = checkDates(summary, timepoints, metrics, quoted);
		if (dates.mismatches() > 0) {
			mismatches += dates.mismatches();
			for (String code : dates.codes()) {
				if (!codes.contains(code)) {
					codes.add(code);
				}
			}
		}

		return new VerificationResult(figures.size() + dates.checked(), mismatches, codes);
	}

	/**
	 * 문장의 날짜를 확정 시점과 대조한다.
	 *
	 * <p>문장에 날짜가 있는데 확정 시점 목록이 비어 있으면 <b>전부 불일치다</b> —
	 * 근거 없는 시점을 말한 것이다.
	 *
	 * <p>{@code date} 가 {@code null} 인 시점은 "해당 없음" 이므로 대조 대상이 아니다
	 * (예: 자금 부족이 발생하지 않으면 {@code firstCashGapAt} 가 null 이다, FR-SIM-009).
	 * 그런 시점을 두고 AI 가 날짜를 말하면 잡힌다 — 없는 일을 말한 것이다.
	 */
	private DateCheck checkDates(
			GeneratedSummary summary,
			List<SummaryTimepoint> timepoints,
			List<SummaryMetric> metrics,
			List<String> quoted) {

		List<ExtractedDate> mentioned = extractor.extractDates(summary.allSentences());
		if (mentioned.isEmpty()) {
			return new DateCheck(0, 0, List.of());
		}

		List<SummaryTimepoint> confirmed = timepoints.stream()
				.filter(SummaryTimepoint::exists)
				.toList();

		// 우리가 인용하라고 준 문장에 든 날짜. 모델이 지어낸 것이 아니다.
		List<ExtractedDate> quotedDates = extractor.extractDates(quoted);

		int mismatches = 0;
		List<String> codes = new ArrayList<>();

		for (ExtractedDate date : mentioned) {
			boolean matched = confirmed.stream().anyMatch(tp -> date.matches(tp.date()))
					|| labelsAMetricPeriod(date, metrics)
					|| quotedDates.stream().anyMatch(given -> same(date, given));
			if (!matched) {
				mismatches++;
			}
		}

		if (mismatches > 0) {
			// 어느 시점에서 어긋났는지 특정할 수 없다 — 문장의 날짜가 어느 시점을
			// 가리키려 한 것인지 알 방법이 없다. 코드만 남겨 볼 범위를 좁혀 준다.
			confirmed.stream().map(SummaryTimepoint::code)
					.filter(c -> !codes.contains(c)).forEach(codes::add);
		}

		return new DateCheck(mentioned.size(), mismatches, codes);
	}

	/**
	 * 달까지만 밝힌 언급이 <b>지표의 기간</b>을 가리키는지.
	 *
	 * <p><b>월은 두 가지 역할을 한다.</b> "12월에 예비비가 바닥납니다" 의 12월은 시점
	 * 주장이고, "8월 매출은 3,240만원입니다" 의 8월은 그 지표가 다루는 기간이다.
	 * 확정 시점하고만 대조하면 뒤엣것이 전부 근거 없는 날짜로 잡힌다 — 확정 시점이
	 * 아예 없는 진단 요약·챗봇에서는 정상 문장이 모조리 폐기된다.
	 *
	 * <p><b>일(日)까지 밝힌 언급은 여기서 보지 않는다.</b> 특정 날짜를 말한 것은
	 * 시점 주장이므로 확정 시점하고만 대조해야 한다.
	 *
	 * <p><b>한계를 알고 쓴다.</b> 이 완화는 역할을 구분하지 못한다 — 8월 지표가 있으면
	 * "8월에 부족해집니다" 도 통과한다. 그래도 지금보다는 좁다: 예전에는 <b>아무 달이나</b>
	 * 통과했고, 이제는 <b>근거에 등장하는 달만</b> 통과한다. 역할까지 가리려면 모델이
	 * 인용한 시점을 코드로 지목하게 해야 하고, 그것은 네 기능의 스키마를 함께 바꾸는
	 * 별도 작업이다.
	 */
	private static boolean labelsAMetricPeriod(ExtractedDate date, List<SummaryMetric> metrics) {
		if (!date.monthOnly()) {
			return false;
		}
		for (SummaryMetric metric : metrics) {
			if (sameMonth(date, metric.from()) || sameMonth(date, metric.to())) {
				return true;
			}
		}
		return false;
	}

	/** 같은 날짜를 가리키는 두 언급인가. 연도를 밝히지 않은 쪽은 연도를 묻지 않는다. */
	private static boolean same(ExtractedDate mentioned, ExtractedDate given) {
		if (mentioned.month() != given.month()) {
			return false;
		}
		if (mentioned.day() != null && given.day() != null
				&& !mentioned.day().equals(given.day())) {
			return false;
		}
		return mentioned.year() == null || given.year() == null
				|| mentioned.year().equals(given.year());
	}

	private static boolean sameMonth(ExtractedDate date, java.time.LocalDate bound) {
		if (bound == null || bound.getMonthValue() != date.month()) {
			return false;
		}
		return date.year() == null || date.year() == bound.getYear();
	}

	/** 날짜 대조 결과. */
	private record DateCheck(int checked, int mismatches, List<String> codes) {
	}

	/**
	 * 자릿수를 맞춘다.
	 *
	 * <p>{@code 25.5} 와 {@code 25.50} 은 같은 값이다. {@link BigDecimal#equals} 는
	 * scale 까지 비교하므로 {@link Map} 키로 쓸 수 없다 — {@link BigDecimal#stripTrailingZeros}
	 * 로 정규화한다.
	 *
	 * <p><b>관용 범위를 두지 않는다.</b> 관용을 두면 그 범위 안의 환각이 통과한다.
	 * 비율은 {@code TwinReadTool} 과 {@link SummaryMetric#percent} 가 이미 소수점 첫째
	 * 자리로 맞춰 놓으므로 완전일치로 충분하다 (Spec 설계 3).
	 */
	private static BigDecimal normalize(BigDecimal value) {
		BigDecimal stripped = value.stripTrailingZeros();
		// 0 은 stripTrailingZeros 가 scale 을 음수로 만들 수 있다 (0E-1 등).
		return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
	}

	/**
	 * 같은 단위의 지표 중 어긋남에 연루된 코드를 고른다.
	 *
	 * <p>어느 지표에서 어긋났는지를 정확히 특정할 수는 없다 — 문장의 숫자가 어느 지표를
	 * 가리키려 한 것인지 알 방법이 없기 때문이다. 그 단위의 지표 코드를 모두 남겨
	 * 개발자가 볼 범위를 좁혀 준다.
	 */
	private static List<String> suspectCodes(
			List<ExtractedFigure> figures, Map<MetricUnit, Map<BigDecimal, String>> allowed) {

		List<String> codes = new ArrayList<>();
		for (ExtractedFigure figure : figures) {
			Map<BigDecimal, String> byValue = allowed.get(figure.unit());
			if (!figure.valid() || byValue == null || byValue.get(normalize(figure.value())) == null) {
				if (byValue != null) {
					byValue.values().stream().filter(c -> !codes.contains(c)).forEach(codes::add);
				}
			}
		}
		return codes;
	}
}
