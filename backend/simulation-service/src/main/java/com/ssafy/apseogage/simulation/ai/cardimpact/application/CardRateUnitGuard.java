package com.ssafy.apseogage.simulation.ai.cardimpact.application;

import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardEffectInput;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardSafeContext;
import com.ssafy.apseogage.simulation.ai.summary.domain.MetricUnit;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 문장의 비율 표기가 <b>입력 단위와 같은지</b> 본다 (`FR-AI-010`, `FR-SCN-022`).
 *
 * <p><b>이 클래스가 메우는 구멍.</b> 효과 공통 계약의 {@code RATE}(비율)와
 * {@code RATE_POINT}(퍼센트포인트)는 뜻이 다르다 — 원가율 {@code 2%p} 인상과
 * {@code 2%} 인상은 서로 다른 금액이다. 그런데
 *
 * <ul>
 *   <li>조립기는 둘 다 {@code PERCENT} 지표로 만든다 (공유 {@code MetricUnit} 에 값을
 *       더하지 않기 위해서다)
 *   <li>공유 {@code FigureExtractor} 의 퍼센트 패턴은 {@code ([+-]?\d+(?:\.\d+)?)\s*%p?}
 *       라 {@code %} 와 {@code %p} 를 <b>같은 단위로 잡는다</b>
 * </ul>
 *
 * <p>그래서 교차검증만으로는 {@code 2%} 와 {@code 2%p} 가 구분되지 않는다. 숫자는 맞고
 * 뜻만 틀린 문장이 통과한다 — 조용히 틀리는 종류다.
 *
 * <p><b>공용 계층을 건드리지 않는 이유.</b> {@code MetricUnit} 에 값을 더하면
 * {@code SummaryMetric} 과 함께 financial·simulation 양쪽에 복제된 공유 클래스가 바뀌고
 * (`validate-ai-contract-parity.cjs` 의 {@code required} 목록), 챗봇·결과 설명·진단 요약이
 * 같은 enum 을 읽는다. 이 가드는 {@code ai/cardimpact} 안에만 살고 이 용도에서만 돈다 —
 * {@link CardPeriodGuard} 와 같은 판단이다.
 *
 * <p><b>기준은 효과가 선언한 단위다.</b> {@code RATE_POINT} 효과의 값은 {@code %p} 로만,
 * {@code RATE} 효과의 값은 {@code %} 로만 쓸 수 있다. 어긋난 <b>값</b>은 담지 않고 사유
 * 종류만 돌려준다 (`NFR-034`).
 *
 * <p><b>판정할 수 없으면 폐기한다.</b> 두 단위에 같은 수치가 있으면(운영비 {@code 2%} 와
 * 원가율 {@code 2%p}) 문장의 {@code 2%} 가 어느 효과의 것인지 숫자만으로는 알 수 없다 —
 * 이 가드는 한국어 명사를 읽지 않는다. 그때는 {@link Reason#AMBIGUOUS} 다.
 *
 * <p>대가가 있다. 두 비율 효과의 크기가 같으면 그 값을 언급한 <b>정상 문장도</b> 폐기된다.
 * 통과시키는 쪽은 단위를 바꿔 말한 문장이 검증을 지나는 것이고, 폐기하는 쪽은 요약이
 * 비가용이 되는 것이다. 후자를 택했다 — 카드 저장과 Simulation 은 이 경로를 거치지 않는다
 * ({@code FR-AI-013}). 값을 효과에 잇는 구조화 주장은 응답 계약을 바꿔야 해서 별도 작업이다.
 */
@Component
public class CardRateUnitGuard {

	/** 어긋난 표기의 종류. 값은 담지 않는다. */
	public enum Reason {

		/** 퍼센트포인트 값을 {@code %} 로 썼다. */
		POINT_AS_PERCENT,

		/** 비율 값을 {@code %p} 로 썼다. */
		PERCENT_AS_POINT,

		/**
		 * 같은 수치가 두 단위에 모두 있어 어느 효과의 것인지 판정할 수 없다.
		 *
		 * <p>운영비 {@code 2%} 와 원가율 {@code 2%p} 를 함께 입력하면 문장의 {@code 2%} 가
		 * 비율 효과를 옳게 쓴 것인지 퍼센트포인트 효과를 틀리게 쓴 것인지 <b>숫자만으로는
		 * 알 수 없다.</b> 이 가드는 한국어 명사를 읽지 않으므로 효과에 이을 수단이 없다.
		 * 판정할 수 없으면 불일치로 본다 (`FR-AI-010`).
		 */
		AMBIGUOUS
	}

	/**
	 * 판정 결과.
	 *
	 * @param reasons 어긋난 종류. 비어 있으면 통과다
	 * @param checked 대조한 표기 개수. 0 이면 문장에 비율 표기가 없었다는 뜻이다
	 */
	public record Verdict(List<Reason> reasons, int checked) {

		public Verdict {
			reasons = List.copyOf(reasons);
		}

		public boolean passed() {
			return reasons.isEmpty();
		}
	}

	private static final String RATE_POINT = "RATE_POINT";
	private static final String RATE = "RATE";

	/**
	 * 퍼센트포인트 표기.
	 *
	 * <p>먼저 훑고 지운다. {@code %} 패턴을 먼저 돌리면 {@code 2%p} 의 {@code 2%} 가
	 * 떨어져 나와 없는 주장이 만들어진다.
	 */
	private static final Pattern PERCENT_POINT =
			Pattern.compile("([+-]?\\d+(?:\\.\\d+)?)\\s*%\\s*p", Pattern.CASE_INSENSITIVE);

	/** 퍼센트 표기. 위에서 {@code %p} 를 지운 뒤에 돌린다. */
	private static final Pattern PERCENT = Pattern.compile("([+-]?\\d+(?:\\.\\d+)?)\\s*%");

	/**
	 * 문장의 비율 표기를 효과 단위와 대조한다.
	 *
	 * <p>입력은 {@code GeneratedSummary.allSentences()} 여야 한다 — 공용 검증기와 같은
	 * 문장 집합을 봐야 한 쪽만 보는 주장이 생기지 않는다.
	 */
	public Verdict inspect(CardSafeContext safe, List<String> sentences) {
		Set<BigDecimal> pointValues = values(safe, RATE_POINT);
		Set<BigDecimal> rateValues = values(safe, RATE);

		if (pointValues.isEmpty() && rateValues.isEmpty()) {
			// 비율 효과가 없다. 문장의 퍼센트 표기는 공유 검증기가 이미 전량 폐기한다.
			return new Verdict(List.of(), 0);
		}

		// 두 단위에 같은 수치가 있으면 그 값은 어느 쪽 효과의 것인지 판정할 수 없다.
		Set<BigDecimal> ambiguous = new LinkedHashSet<>(pointValues);
		ambiguous.retainAll(rateValues);

		List<Reason> reasons = new ArrayList<>();
		int checked = 0;

		for (String sentence : sentences) {
			if (sentence == null || sentence.isBlank()) {
				continue;
			}

			Scan points = collect(sentence, PERCENT_POINT);
			for (BigDecimal value : points.values()) {
				checked++;
				if (contains(ambiguous, value)) {
					reasons.add(Reason.AMBIGUOUS);
				} else if (!contains(pointValues, value) && contains(rateValues, value)) {
					// %p 로 썼는데 그 값이 비율(RATE) 효과의 것이면 단위를 바꿔 말한 것이다.
					reasons.add(Reason.PERCENT_AS_POINT);
				}
			}

			Scan percents = collect(points.rest(), PERCENT);
			for (BigDecimal value : percents.values()) {
				checked++;
				if (contains(ambiguous, value)) {
					reasons.add(Reason.AMBIGUOUS);
				} else if (!contains(rateValues, value) && contains(pointValues, value)) {
					reasons.add(Reason.POINT_AS_PERCENT);
				}
			}
		}

		return new Verdict(reasons, checked);
	}

	/**
	 * 해당 단위 효과의 값 집합.
	 *
	 * <p>효과의 순번으로 지표 코드를 만들어 되찾는다 — 코드 형식이
	 * {@link CardImpactMetricAssembler#valueMetricCode} 한 곳에만 있으므로 여기서도 그것을
	 * 부른다. 두 곳에 적으면 한쪽만 바뀌었을 때 이 가드가 조용히 아무것도 안 하게 된다.
	 */
	private static Set<BigDecimal> values(CardSafeContext safe, String unit) {
		Set<BigDecimal> values = new LinkedHashSet<>();
		List<CardEffectInput> effects = safe.effects();
		for (int i = 0; i < effects.size(); i++) {
			if (!unit.equals(effects.get(i).valueUnit())) {
				continue;
			}
			String code = CardImpactMetricAssembler.valueMetricCode(i + 1);
			for (SummaryMetric metric : safe.metrics()) {
				if (metric.code().equals(code) && metric.unit() == MetricUnit.PERCENT) {
					values.add(normalize(metric.value()));
				}
			}
		}
		return values;
	}

	/**
	 * 자릿수를 무시하고 값으로 비교한다.
	 *
	 * <p>{@code 2} 와 {@code 2.0} 은 같은 주장이다. 공유 {@code SummaryVerifier} 가 대조
	 * 전에 하는 정규화와 같은 규칙을 쓴다 — 두 검사가 다른 기준을 쓰면 한쪽만 통과하는
	 * 문장이 생긴다.
	 */
	private static BigDecimal normalize(BigDecimal value) {
		BigDecimal stripped = value.stripTrailingZeros();
		return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
	}

	private static boolean contains(Set<BigDecimal> values, BigDecimal value) {
		return values.contains(normalize(value));
	}

	/** 스캔 결과. 뽑은 구간은 {@code rest} 에서 공백으로 덮여 있다. */
	private record Scan(String rest, List<BigDecimal> values) {
	}

	private static Scan collect(String sentence, Pattern pattern) {
		Matcher matcher = pattern.matcher(sentence);
		StringBuilder rest = new StringBuilder(sentence);
		List<BigDecimal> values = new ArrayList<>();

		while (matcher.find()) {
			try {
				values.add(new BigDecimal(matcher.group(1)));
			} catch (NumberFormatException e) {
				// 읽지 못한 표기는 공유 검증기의 영역이다. 여기서 단위를 판정하지 않는다.
			}
			for (int i = matcher.start(); i < matcher.end(); i++) {
				rest.setCharAt(i, ' ');
			}
		}
		return new Scan(rest.toString(), values);
	}
}
