package com.ssafy.apseogage.simulation.ai.cardimpact.application;

import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardEffectInput;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardImpactInput;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardSafeContext;
import com.ssafy.apseogage.simulation.ai.summary.domain.MetricUnit;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.error.ErrorResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 사용자 카드 입력을 <b>확정 수치</b>와 Safe Context 로 옮긴다 (Spec 설계 2).
 *
 * <p><b>이 클래스가 AI-002 의 핵심이다.</b> {@code SummaryVerifier} 는 문장 속 금액·비율이
 * 확정 수치 목록에 있는지 대조하고 하나라도 어긋나면 문장 전체를 버린다. 여기서 그 목록을
 * <b>사용자 입력값 그 자체로</b> 채우기 때문에, FR-SCN-022 의 수용 기준("AI 가 새 금액·
 * 날짜·예측값을 생성하지 않는다")이 프롬프트 문구가 아니라 코드로 강제된다.
 *
 * <p><b>단위 변환 지점은 여기 하나뿐이다.</b> {@code RATE} {@code 0.1} → {@code PERCENT}
 * {@code 10.0} 변환을 두 군데에 두면 LLM 이 본 숫자와 나중에 대조하는 숫자가 갈라진다.
 * 그러면 맞는 요약이 폐기되거나(사용자에게는 기능 고장으로 보인다) 틀린 요약이 통과한다.
 *
 * <p><b>검증도 여기서 한다.</b> AI 를 부르기 전 단계라 실패는 {@code 400 VALIDATION_ERROR}
 * 다 — AI 장애로 인한 {@code 200 UNAVAILABLE} 과 원인이 다르다 (Spec 설계 4).
 *
 * <p>어긋난 값을 오류 응답에 담지 않는다 ({@code FieldError.of} 는 {@code value} 를
 * {@code null} 로 둔다). 그 응답은 로그로도 남고, 남기면 로그가 곧 입력 기록이 된다
 * (NFR-034, Spec 설계 6).
 */
@Component
public class CardImpactMetricAssembler {

	private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

	/**
	 * 지표가 담을 수 있는 최대값.
	 *
	 * <p><b>없으면 입력 오류가 장애로 보인다.</b> {@link SummaryMetric} 의 금액·일수는
	 * {@code long} 이라 {@code longValueExact} 가 {@code ArithmeticException} 을 던지는데,
	 * 그 예외는 {@code GlobalExceptionHandler} 의 {@code IllegalArgumentException} 분기에
	 * 걸리지 않아 <b>500</b> 이 되고 Gateway 가 상류 5xx 를 <b>503</b> 으로 옮긴다. 비율 쪽은
	 * 예외조차 없이 {@code Infinity} 가 되어 뜻 없는 지표가 실린다.
	 *
	 * <p>둘 다 사용자에게는 "잠시 후 다시" 로 보이지만 다시 보내도 같다. 형식 위반은
	 * 형식 위반으로 끊는다 — {@code 400 VALIDATION_ERROR} 다 (Spec 예외 상황 표).
	 */
	private static final BigDecimal MAX_METRIC_VALUE = BigDecimal.valueOf(Long.MAX_VALUE);

	private static final int MAX_TITLE_LENGTH = 100;
	private static final int MAX_EFFECT_TYPE_LENGTH = 50;

	private static final String USER_SELECTED = "USER_SELECTED";
	private static final String KRW = "KRW";

	private static final Set<String> SCHEDULE_MODES = Set.of(USER_SELECTED, "AUTO_PLACED");
	private static final Set<String> EFFECT_ROLES = Set.of("DIRECT", "BUTTERFLY");
	private static final Set<String> DIRECTIONS = Set.of("INCREASE", "DECREASE");
	private static final Set<String> VALUE_OPERATIONS = Set.of("DELTA", "REPLACE");
	private static final Set<String> RECURRENCES = Set.of("NONE", "WEEKLY", "MONTHLY");
	private static final Set<String> VALUE_UNITS = Set.of(KRW, "RATE", "RATE_POINT", "DAY");

	/** 분모가 필요한 단위. 비율은 분모 없이는 뜻이 정해지지 않는다. */
	private static final Set<String> RATE_UNITS = Set.of("RATE", "RATE_POINT");

	/**
	 * 허용되는 분모.
	 *
	 * <p>효과 공통 계약이 열거한 정의역 그대로다. 저장 경로({@code CardInputValidator})가
	 * 같은 세 값을 쓴다 — 거기서는 {@code null} 을 허용하지만 여기서는 비율 효과에
	 * 분모가 반드시 있어야 하므로 더 좁다.
	 *
	 * <p><b>왜 형식 검사로 끝내지 않는가.</b> 이 값은 프롬프트에서 한국어 분모 이름으로
	 * 번역된다. 모르는 값이 오면 번역이 실패하고, 예전에는 원문이 그대로 프롬프트에
	 * 실렸다 (NFR-034).
	 */
	private static final Set<String> RATE_BASES =
			Set.of("BASELINE_REVENUE", "BASELINE_OPERATING_EXPENSE", "BASELINE_COST_ITEM");

	/**
	 * 효과 유형의 형식.
	 *
	 * <p><b>허용목록으로 닫지 않는다.</b> 효과 공통 계약이 "…등" 으로 열어 둔 집합이라
	 * 목록을 고정하면 계약을 좁히는 별개 결정이 된다 (CLAUDE.md §1).
	 *
	 * <p>대신 <b>기계 토큰</b>으로 제한한다. 한글·공백·문장부호가 막히므로 이 필드를 통한
	 * 한국어 지시문 주입이 불가능해지고, 정상 유형 토큰은 전부 통과한다. 모르는 유형을
	 * 프롬프트에 어떻게 실을지는 AI Service 의 라벨 표가 정한다 — 조회에 실패하면
	 * 유형 절을 통째로 생략한다.
	 */
	private static final Pattern EFFECT_TYPE = Pattern.compile("^[A-Z][A-Z0-9_]{0,49}$");

	/**
	 * 카드 입력을 검증하고 Safe Context 를 만든다.
	 *
	 * @throws BusinessException {@code VALIDATION_ERROR} — 형식·범위 위반. AI 를 부르지 않는다
	 */
	public CardSafeContext assemble(CardImpactInput input) {
		if (input == null) {
			throw invalid("body", "요청 본문이 필요하다");
		}

		String title = title(input.title());
		String scheduleMode = enumValue(input.scheduleMode(), SCHEDULE_MODES, "scheduleMode");
		List<YearMonth> executionMonths = months(input.executionMonths(), "executionMonths");
		List<YearMonth> allowedMonths = months(input.allowedMonths(), "allowedMonths");
		YearMonth anchor = anchor(scheduleMode, executionMonths, allowedMonths);

		List<CardEffectInput> effects = input.effects();
		if (effects == null || effects.isEmpty()) {
			throw invalid("effects", "1개 이상이어야 한다");
		}

		List<CardEffectInput> included = new ArrayList<>();
		List<SummaryMetric> metrics = new ArrayList<>();

		for (int index = 0; index < effects.size(); index++) {
			CardEffectInput effect = effects.get(index);
			String path = "effects[" + index + "]";

			if (effect == null) {
				throw invalid(path, "값이 없다");
			}
			if (effect.enabled() == null) {
				throw invalid(path + ".enabled", "필수다");
			}
			if (!effect.isEnabled()) {
				// 꺼진 효과는 값만 보존되고 계산에서 빠진다 (효과 공통 계약).
				// 적용되지 않을 값을 LLM 에 넘기면 그 값이 문장에 들어가고,
				// 사용자는 일어나지 않을 변화를 읽는다.
				continue;
			}

			validate(effect, path);

			int sequence = included.size() + 1;
			included.add(effect);

			Window window = window(anchor, effect);
			metrics.add(valueMetric(effect, sequence, window));
			if (effect.durationMonths() != null) {
				metrics.add(SummaryMetric.count(
						durationMetricCode(sequence),
						"효과 " + sequence + " 적용 개월",
						effect.durationMonths(), window.from(), window.to()));
			}
		}

		if (included.isEmpty()) {
			throw invalid("effects", "적용되는 효과가 하나도 없다");
		}

		// AUTO_PLACED 는 실행 월이 아직 정해지지 않았다. 확정 월을 함께 실으면 그 값이
		// Safe Context 에 남고, 지금은 프롬프트가 scheduleMode 에 맞는 목록만 읽어서 새어
		// 나가지 않을 뿐이다. 프롬프트를 손대는 다음 작업이 그 가정을 조용히 깬다 —
		// CardSafeContext 의 타입 문서가 단언하는 불변식을 여기서 강제한다.
		List<YearMonth> confirmedMonths =
				USER_SELECTED.equals(scheduleMode) ? executionMonths : List.of();

		return new CardSafeContext(title, included, scheduleMode, confirmedMonths, allowedMonths, metrics);
	}

	/**
	 * 효과 값 지표의 코드.
	 *
	 * <p><b>공개인 이유.</b> AI Service 로 나가는 카드 문맥이 효과마다 이 코드를 실어
	 * 보낸다 — 모델이 "어느 효과의 숫자인지"를 짝지을 수 있어야 문장을 쓸 수 있다.
	 * 형식을 두 곳에 적으면 한쪽만 바뀌었을 때 모델이 존재하지 않는 코드를 받고,
	 * 그 오류는 조용하다. 정의를 여기 하나만 둔다.
	 *
	 * @param sequence 적용되는 효과 중 1부터의 순번
	 */
	public static String valueMetricCode(int sequence) {
		return "EFFECT_" + sequence + "_VALUE";
	}

	/** 적용 개월 지표의 코드. */
	public static String durationMetricCode(int sequence) {
		return "EFFECT_" + sequence + "_DURATION_MONTHS";
	}

	/**
	 * 효과 하나의 값을 확정 수치로 옮긴다.
	 *
	 * <p><b>비율은 입력 정밀도를 그대로 둔다.</b> {@link SummaryMetric#percent} 는
	 * {@code double} 을 받아 소수점 첫째 자리로 반올림한다 — 그 팩터리를 쓰면
	 * {@code RATE 0.0004}(={@code 0.04%})가 {@code 0.0%} 가 되어, <b>바뀐 값이 프롬프트와
	 * 대조 기준 양쪽</b>에 들어간다. 사용자가 입력하지 않은 숫자를 우리가 만들어 통과시키는
	 * 셈이다 ({@code BR-035}). 정규 생성자에 {@code BigDecimal} 을 그대로 넘긴다.
	 *
	 * <p>자릿수를 여기서 고정할 이유도 없다. {@code SummaryVerifier} 가 대조 전에
	 * {@code stripTrailingZeros} 로 정규화하므로 {@code 10.0} 과 {@code 10.00} 은 이미 같은
	 * 키다. 공유 팩터리는 다른 소비자가 쓰므로 건드리지 않는다.
	 *
	 * <p>{@code RATE} 와 {@code RATE_POINT} 는 같은 {@code PERCENT} 지표가 된다 — 공유
	 * {@code MetricUnit} 에 값을 더하지 않기 위해서다. 둘의 <b>뜻</b>({@code %} 대 {@code %p})은
	 * 효과 문맥의 {@code valueUnit} 으로 전달하고 {@link CardRateUnitGuard} 가 대조한다.
	 */
	private static SummaryMetric valueMetric(CardEffectInput effect, int sequence, Window window) {
		String code = valueMetricCode(sequence);
		return switch (effect.valueUnit()) {
			case KRW -> SummaryMetric.money(code, "효과 " + sequence + " 금액",
					effect.value().longValueExact(), window.from(), window.to());
			case "RATE", "RATE_POINT" -> new SummaryMetric(code, "효과 " + sequence + " 비율",
					effect.value().multiply(HUNDRED), MetricUnit.PERCENT, window.from(), window.to());
			case "DAY" -> SummaryMetric.days(code, "효과 " + sequence + " 일수",
					effect.value().longValueExact(), window.from(), window.to());
			default -> throw invalid("valueUnit", "지원하지 않는 단위다");
		};
	}

	/**
	 * 효과가 적용되는 구간.
	 *
	 * <p>확정 수치는 기간을 반드시 갖는다 — "언제의 숫자인지" 없는 금액은 근거가 아니다.
	 * 기준은 가장 이른 실행 월이고, 거기서 {@code startOffsetMonths} 만큼 민 달부터
	 * {@code durationMonths} 개월이다. {@code AUTO_PLACED} 면 이 구간은 확정 사실이 아니라
	 * 허용 범위의 시작일 뿐이며, 그 구분은 {@code allowedMonths} 가 문맥에 함께 실려 전달한다.
	 */
	private static Window window(YearMonth anchor, CardEffectInput effect) {
		long offset = effect.startOffsetMonths() == null ? 0L : effect.startOffsetMonths();
		long duration = effect.durationMonths() == null ? 1L : effect.durationMonths();
		YearMonth start = anchor.plusMonths(offset);
		YearMonth end = start.plusMonths(duration - 1);
		return new Window(start.atDay(1), end.atEndOfMonth());
	}

	private static void validate(CardEffectInput effect, String path) {
		enumValue(effect.effectRole(), EFFECT_ROLES, path + ".effectRole");
		text(effect.effectType(), MAX_EFFECT_TYPE_LENGTH, path + ".effectType");
		if (!EFFECT_TYPE.matcher(effect.effectType()).matches()) {
			// 미입력("필수다")과 형식 오류를 다른 문구로 남긴다. 어긋난 값은 담지 않는다.
			throw invalid(path + ".effectType", "형식이 올바르지 않다");
		}
		// RANGE 는 미합의 대표값으로 실행하지 않는다 (효과 공통 계약).
		// 대표값을 골라 요약하면 사용자가 입력하지 않은 숫자를 우리가 만든 것이 된다.
		enumValue(effect.inputMode(), Set.of("DIRECT"), path + ".inputMode");
		enumValue(effect.direction(), DIRECTIONS, path + ".direction");
		enumValue(effect.valueOperation(), VALUE_OPERATIONS, path + ".valueOperation");
		enumValue(effect.recurrence(), RECURRENCES, path + ".recurrence");
		String unit = enumValue(effect.valueUnit(), VALUE_UNITS, path + ".valueUnit");

		BigDecimal value = effect.value();
		if (value == null) {
			// 미완성 필수 수치를 0 이나 추정값으로 채우지 않는다 (AI-002 인수 기준).
			throw invalid(path + ".value", "필수다");
		}
		if (value.signum() < 0) {
			// 증감은 direction 이 나타낸다. 숫자 자체는 양수다 (효과 공통 계약).
			throw invalid(path + ".value", "0 이상이어야 한다");
		}

		// 지표 타입이 담지 못하는 값은 여기서 끊는다. 아래 변환까지 가면 금액은 예외로
		// 터져 500 이 되고 비율은 조용히 Infinity 가 된다.
		BigDecimal asMetric = RATE_UNITS.contains(unit) ? value.multiply(HUNDRED) : value;
		if (asMetric.compareTo(MAX_METRIC_VALUE) > 0) {
			throw invalid(path + ".value", "표현할 수 있는 범위를 넘는다");
		}

		if (RATE_UNITS.contains(unit)) {
			if (effect.rateBasis() == null || effect.rateBasis().isBlank()) {
				// value 만으로 분모를 추론하지 않는다 (효과 공통 계약).
				throw invalid(path + ".rateBasis", "비율 효과는 분모가 필요하다");
			}
			// "없음" 과 "틀림" 은 다른 문구로 남긴다.
			enumValue(effect.rateBasis(), RATE_BASES, path + ".rateBasis");

			// 효과 공통 계약의 교차 규칙 하나. 지출 비율 변화의 분모는 매출이 아니다 —
			// 계약이 이 조합을 400 으로 못박았다. 저장 경로도 자기 어휘로 같은 규칙을 건다.
			// 유형 집합 전체를 닫지 않고 계약이 이름을 적어 둔 이 쌍만 막는다.
			if ("EXPENSE_RATE_CHANGE".equals(effect.effectType())
					&& "BASELINE_REVENUE".equals(effect.rateBasis())) {
				throw invalid(path + ".rateBasis", "지출 비율 변화의 분모가 될 수 없다");
			}
		} else {
			if (effect.rateBasis() != null) {
				throw invalid(path + ".rateBasis", "비율이 아닌 효과는 분모를 갖지 않는다");
			}
			if (value.stripTrailingZeros().scale() > 0) {
				throw invalid(path + ".value", KRW.equals(unit) ? "원 단위 정수여야 한다" : "정수여야 한다");
			}
		}

		if (effect.startOffsetMonths() != null && effect.startOffsetMonths() < 0) {
			throw invalid(path + ".startOffsetMonths", "0 이상이어야 한다");
		}
		if (effect.durationMonths() != null && effect.durationMonths() < 1) {
			throw invalid(path + ".durationMonths", "1 이상이어야 한다");
		}
	}

	/**
	 * 기간의 기준이 되는 가장 이른 월.
	 *
	 * <p>월이 하나도 없으면 거절한다. 확정 수치는 기간이 필수인데, 없는 월을 현재 월 같은
	 * 값으로 채우면 사용자가 주지 않은 시점이 근거 기준이 된다.
	 */
	private static YearMonth anchor(String scheduleMode, List<YearMonth> execution, List<YearMonth> allowed) {
		boolean userSelected = USER_SELECTED.equals(scheduleMode);
		List<YearMonth> source = userSelected ? execution : allowed;
		String field = userSelected ? "executionMonths" : "allowedMonths";
		if (source.isEmpty()) {
			throw invalid(field, scheduleMode + " 는 실행 월이 필요하다");
		}
		return source.stream().min(Comparator.naturalOrder()).orElseThrow();
	}

	private static List<YearMonth> months(List<YearMonth> raw, String field) {
		if (raw == null) {
			return List.of();
		}
		Set<YearMonth> months = new LinkedHashSet<>();
		for (YearMonth month : raw) {
			if (month == null) {
				throw invalid(field, "형식이 올바르지 않다");
			}
			if (!months.add(month)) {
				throw invalid(field, "같은 월이 두 번 있다");
			}
		}
		return List.copyOf(months);
	}

	private static String title(String raw) {
		if (raw == null || raw.isBlank()) {
			throw invalid("title", "필수다");
		}
		String trimmed = raw.strip();
		if (trimmed.length() > MAX_TITLE_LENGTH) {
			throw invalid("title", MAX_TITLE_LENGTH + "자 이하여야 한다");
		}
		return trimmed;
	}

	private static String enumValue(String raw, Set<String> allowed, String field) {
		if (raw == null || !allowed.contains(raw)) {
			throw invalid(field, "허용되지 않은 값이다");
		}
		return raw;
	}

	private static void text(String raw, int maxLength, String field) {
		if (raw == null || raw.isBlank()) {
			throw invalid(field, "필수다");
		}
		if (raw.length() > maxLength) {
			throw invalid(field, maxLength + "자 이하여야 한다");
		}
	}

	private static BusinessException invalid(String field, String reason) {
		return new BusinessException(ErrorCode.VALIDATION_ERROR,
				List.of(ErrorResponse.FieldError.of(field, reason)));
	}

	/** 확정 수치가 가리키는 구간. */
	private record Window(LocalDate from, LocalDate to) {
	}
}
