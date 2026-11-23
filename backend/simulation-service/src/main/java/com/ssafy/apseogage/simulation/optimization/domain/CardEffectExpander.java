package com.ssafy.apseogage.simulation.optimization.domain;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * 카드 효과({@link CardEffectSnapshot})를 현금흐름({@link CashflowEntry})으로 전개한다
 * (BE-033, Spec 2026-09-14-be033-auto-placement-candidate-search §구현범위 4).
 *
 * <p>이 전개기가 붙기 전까지 레포에 이 계산 코드가 0건이었다 — BE-028~031은 카드
 * 저장·CRUD·프리셋·검증만 했고, 효과를 실제 현금흐름으로 바꾸는 코드는 없었다.
 *
 * <p><b>내부 저장 코드는 공개 API({@code docs/api-spec/card-effect.md})와 어휘가 다르다.</b>
 * {@link CardEffectSnapshot#effectType()}은 {@code ONE_TIME}/{@code RECURRING}/
 * {@code SALES_RATE}/{@code COST_RATE} 넷뿐이고, {@link CardEffectSnapshot#unit()}은
 * {@code AMOUNT}/{@code RATE} 버킷이다. 이 클래스는
 * {@link com.ssafy.apseogage.simulation.card.domain.CardInputValidator}가 강제하는 저장
 * 규칙을 기준으로 계산한다 — 그 파일이 이 코드의 유일한 사양이다.
 *
 * <p><b>이 클래스는 계산할 수 없다고 확신하는 것만 계산한다.</b> 아래는 계산하지 않고
 * {@link Result#unresolvedEffectIds()}로 뺀다 — 틀린 값을 만드느니 "모른다"고 답한다(BR-007 정신).
 * <ul>
 *   <li>{@code valueOperation=REPLACE} — 이 클래스는 델타(변화량) 누적만 계산한다. "새 총값"을
 *       델타로 더하면 이중 계산이 된다
 *   <li>{@code RECURRING}인데 {@code recurrence=WEEKLY} — 이 클래스는 월 단위만 계산한다.
 *       주간 금액을 월 1회로 적용하면 축소된다
 *   <li>{@code scopeType != STORE} — 메뉴·채널·비용항목 범위 분모를 아직 모른다
 *   <li>{@code RECURRING} 효과의 회차(anchor)들이 만드는 적용 구간이 서로 겹침 — 겹치는 달에
 *       같은 효과를 두 번 더하면 안 된다(BR-047 "중복 누적하지 않는다"). 병합 규칙은 사용자
 *       확인 없이 임의로 정하지 않는다
 * </ul>
 *
 * <p>평가 기간(12개월, {@code latestCoveredMonth}) 밖으로 나간 달은 <b>계산하지 않고 버린다</b>
 * (BR-047, 2026-09-25). 효과는 계산된 것으로 본다 — 기간 밖이라 0일 뿐이다. 잘린 금액은 실제보다
 * 작으므로 후보 비교에서는 {@code OptimizationJobExecutor}가 기간 안에 끝나는 후보를 먼저 쓴다.
 *
 * <p><b>주의 — 이 클래스의 부호 규칙(direction × valueDirection)은 검증된 참조 계산이
 * 없는 상태에서 저장 검증 규칙으로부터 역으로 추론했다.</b> 프로덕션에 쓰기 전 카드
 * 도메인 담당자의 교차 검증이 필요하다.
 *
 * @see com.ssafy.apseogage.simulation.card.domain.CardInputValidator
 */
public final class CardEffectExpander {

	private static final JsonMapper JSON =
			JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

	private CardEffectExpander() {
	}

	/**
	 * @param effects 카드의 효과 목록. {@code enabled=false}인 효과는 건너뛴다
	 * @param executionMonths 이 후보에서 이 카드가 실제로 실행되는 회차 시작 월들. 중복 없이
	 *     최소 1개 이상이어야 한다(BR-047). {@code FIRST_EXECUTION} 효과는 이 중 가장 이른
	 *     달을 앵커로 쓴다 — "최초 실행을 옮기면 상대 기간도 이동한다"(card-effect.md).
	 * @param latestCoveredMonth 평가 기간의 마지막 달(기준월+11, BR-008). 이 달을 넘어서는
	 *     entry는 만들지 않는다(BR-047)
	 * @param baselineRevenueByMonth {@code SALES_RATE} 효과의 분모. 해당 월 값이 없으면 그
	 *     효과는 계산하지 않고 {@link Result#unresolvedEffectIds()}에 담는다 — 0원으로
	 *     대체하지 않는다(OQ-031/036, BR-007과 동일한 원칙)
	 * @param baselineOperatingExpenseByMonth {@code COST_RATE}
	 *     (rateBasis={@code BASELINE_OPERATING_EXPENSE}) 효과의 분모. 같은 규칙
	 * @return 전개된 {@link CashflowEntry} 목록과, 분모·필수값 부재로 계산하지 못한 효과 ID 목록
	 */
	public static Result expand(
			List<CardEffectSnapshot> effects,
			List<YearMonth> executionMonths,
			YearMonth latestCoveredMonth,
			Map<YearMonth, Money> baselineRevenueByMonth,
			Map<YearMonth, Money> baselineOperatingExpenseByMonth) {
		Objects.requireNonNull(effects, "effects");
		Objects.requireNonNull(latestCoveredMonth, "latestCoveredMonth");
		if (executionMonths == null || executionMonths.isEmpty()) {
			throw new IllegalArgumentException("executionMonths 는 비어 있을 수 없다");
		}
		List<YearMonth> sortedMonths = executionMonths.stream().distinct().sorted().toList();
		YearMonth firstExecution = sortedMonths.get(0);

		List<CashflowEntry> entries = new ArrayList<>();
		List<String> unresolved = new ArrayList<>();

		for (CardEffectSnapshot effect : effects) {
			if (Boolean.FALSE.equals(effect.enabled())) {
				continue;
			}
			boolean resolved = resolveEffect(effect, sortedMonths, firstExecution, latestCoveredMonth,
					baselineRevenueByMonth, baselineOperatingExpenseByMonth, entries);
			if (!resolved) {
				unresolved.add(effect.effectId() != null ? effect.effectId() : effect.name());
			}
		}
		return new Result(List.copyOf(entries), List.copyOf(unresolved));
	}

	private static boolean resolveEffect(
			CardEffectSnapshot effect,
			List<YearMonth> sortedMonths,
			YearMonth firstExecution,
			YearMonth latestCoveredMonth,
			Map<YearMonth, Money> baselineRevenueByMonth,
			Map<YearMonth, Money> baselineOperatingExpenseByMonth,
			List<CashflowEntry> out) {
		// v6 나비효과는 DELTA 고정이지만 DIRECT 효과는 REPLACE 도 저장 계약상 허용된다
		// (CardInputValidator oneOf). "새 총값"을 델타로 더하면 이중 계산이라 계산하지 않는다.
		if (!"DELTA".equals(effect.valueOperation())) {
			return false;
		}
		// STORE 이외 범위(MENU/CHANNEL/COST_ITEM)의 분모를 아직 모른다.
		if (effect.scopeType() != null && !"STORE".equals(effect.scopeType())) {
			return false;
		}

		List<YearMonth> anchors = resolveAnchors(effect.periodAnchor(), firstExecution, sortedMonths);

		return switch (String.valueOf(effect.unit())) {
			case "AMOUNT" -> expandAmount(effect, anchors, latestCoveredMonth, out);
			case "RATE" -> expandRate(
					effect, anchors, latestCoveredMonth, baselineRevenueByMonth, baselineOperatingExpenseByMonth, out);
			default -> false;
		};
	}

	/**
	 * {@code FIRST_EXECUTION}이면 카드의 가장 이른 실행월 하나만, {@code EACH_EXECUTION}이면 회차
	 * 전부를 앵커로 쓴다(card-effect.md). {@link PlannedRevenueCalculator}도 같은 앵커 규칙을
	 * 써야 해서 공개한다 — 앵커 해석을 두 곳에서 각자 만들면 어긋날 수 있다.
	 */
	public static List<YearMonth> resolveAnchors(
			String periodAnchor, List<YearMonth> executionMonths) {
		List<YearMonth> sorted = executionMonths.stream().distinct().sorted().toList();
		if (sorted.isEmpty()) {
			throw new IllegalArgumentException("executionMonths 는 비어 있을 수 없다");
		}
		return resolveAnchors(periodAnchor, sorted.get(0), sorted);
	}

	private static List<YearMonth> resolveAnchors(
			String periodAnchor, YearMonth firstExecution, List<YearMonth> sortedMonths) {
		return "FIRST_EXECUTION".equals(periodAnchor) ? List.of(firstExecution) : sortedMonths;
	}

	private static boolean expandAmount(
			CardEffectSnapshot effect, List<YearMonth> anchors, YearMonth latestCoveredMonth,
			List<CashflowEntry> out) {
		if (effect.amount() == null) {
			return false;
		}
		int sign = cashSign(effect);
		int offset = effect.startOffsetMonth() == null ? 0 : effect.startOffsetMonth();

		if ("ONE_TIME".equals(effect.effectType())) {
			List<CashflowEntry> pending = new ArrayList<>();
			for (YearMonth anchor : anchors) {
				if (!expandOneTime(effect, anchor.plusMonths(offset), sign, latestCoveredMonth, pending)) {
					return false;
				}
			}
			out.addAll(pending);
			return true;
		}
		if ("RECURRING".equals(effect.effectType())) {
			// WEEKLY 를 월 1회로 적용하면 실제 금액보다 축소된다 — 월 단위만 계산한다.
			if (!"MONTHLY".equals(effect.recurrence())) {
				return false;
			}
			Integer duration = effect.durationMonths();
			if (duration == null) {
				return false;
			}
			Money monthly = Money.of(effect.amount()).times(sign);
			List<CashflowEntry> pending = new ArrayList<>();
			Set<YearMonth> claimed = new HashSet<>();
			for (YearMonth anchor : anchors) {
				YearMonth windowStart = anchor.plusMonths(offset);
				for (int i = 0; i < duration; i++) {
					YearMonth month = windowStart.plusMonths(i);
					if (month.isAfter(latestCoveredMonth)) {
						break; // 이후 달도 전부 기간 밖이다
					}
					if (!claimed.add(month)) {
						// 회차(anchor)들의 적용 구간이 겹친다 — 같은 효과를 이 달에 두 번 더리게 된다.
						// 확인 없이 병합·중복 누적하지 않는다(BR-047).
						return false;
					}
					pending.add(new CashflowEntry(month.atDay(1), monthly, CashflowEntry.Origin.SCENARIO, null, null,
							effect.name()));
				}
			}
			out.addAll(pending);
			return true;
		}
		return false;
	}

	/** {@code paymentTerms} 없이 들어오는 일회성 유입(예: 추가 대출)과, LUMP_SUM/INSTALLMENT 유출을 모두 다룬다. */
	private static boolean expandOneTime(
			CardEffectSnapshot effect, YearMonth windowStart, int sign, YearMonth latestCoveredMonth,
			List<CashflowEntry> out) {
		Money total = Money.of(effect.amount()).times(sign);
		Installment installment = Installment.parse(effect.paymentTerms());
		if (installment == null || installment.months() <= 1) {
			if (!windowStart.isAfter(latestCoveredMonth)) {
				out.add(new CashflowEntry(
						windowStart.atDay(1), total, CashflowEntry.Origin.SCENARIO, null, null, effect.name()));
			}
			return true;
		}

		int remainingMonths = installment.months() - 1;

		long upfrontWon = BigDecimal.valueOf(total.won())
				.multiply(installment.upfrontRate())
				.setScale(0, RoundingMode.HALF_UP)
				.longValueExact();
		Money upfront = Money.of(upfrontWon);
		if (upfront.won() != 0 && !windowStart.isAfter(latestCoveredMonth)) {
			out.add(new CashflowEntry(
					windowStart.atDay(1), upfront, CashflowEntry.Origin.SCENARIO, null, null, effect.name()));
		}
		if (remainingMonths <= 0) {
			return true;
		}
		Money remaining = total.minus(upfront);
		long perMonth = remaining.won() / remainingMonths;
		long lastMonthExtra = remaining.won() - perMonth * remainingMonths;
		// Money 의 나눗셈 관례(클래스 주석) — 분할 납부는 마지막 회차에 몰아 정수 단위를 지킨다.
		for (int i = 1; i <= remainingMonths; i++) {
			if (windowStart.plusMonths(i).isAfter(latestCoveredMonth)) {
				break; // 기간 밖 회차는 버린다 — 금액을 앞으로 당기지 않는다
			}
			long won = perMonth + (i == remainingMonths ? lastMonthExtra : 0);
			out.add(new CashflowEntry(windowStart.plusMonths(i).atDay(1), Money.of(won),
					CashflowEntry.Origin.SCENARIO, null, null, effect.name()));
		}
		return true;
	}

	private static boolean expandRate(
			CardEffectSnapshot effect,
			List<YearMonth> anchors,
			YearMonth latestCoveredMonth,
			Map<YearMonth, Money> baselineRevenueByMonth,
			Map<YearMonth, Money> baselineOperatingExpenseByMonth,
			List<CashflowEntry> out) {
		if (effect.rate() == null) {
			return false;
		}
		Integer duration = effect.durationMonths();
		if (duration == null) {
			return false;
		}
		int offset = effect.startOffsetMonth() == null ? 0 : effect.startOffsetMonth();

		Map<YearMonth, Money> baseline;
		int rateSign;
		if ("SALES_RATE".equals(effect.effectType())) {
			baseline = baselineRevenueByMonth;
			// card-effect.md — REVENUE_RATE_CHANGE 의 INCREASE 는 매출 증가(현금 유입 증가).
			rateSign = "DECREASE".equals(effect.valueDirection()) ? -1 : 1;
		} else if ("COST_RATE".equals(effect.effectType())) {
			if (!"BASELINE_OPERATING_EXPENSE".equals(effect.rateBasis())) {
				// BASELINE_COST_ITEM 은 이 전개기가 아직 다루지 않는다 — 분모 시계열이 없다.
				return false;
			}
			baseline = baselineOperatingExpenseByMonth;
			// card-effect.md — EXPENSE_RATE_CHANGE 의 INCREASE 는 비용 증가(현금 유출 증가, 즉 현금 감소).
			rateSign = "INCREASE".equals(effect.valueDirection()) ? -1 : 1;
		} else {
			return false;
		}
		if (baseline == null) {
			return false;
		}

		List<CashflowEntry> pending = new ArrayList<>();
		Set<YearMonth> claimed = new HashSet<>();
		for (YearMonth anchor : anchors) {
			YearMonth windowStart = anchor.plusMonths(offset);
			for (int i = 0; i < duration; i++) {
				YearMonth month = windowStart.plusMonths(i);
				if (month.isAfter(latestCoveredMonth)) {
					break; // 이후 달도 전부 기간 밖이다
				}
				if (!claimed.add(month)) {
					return false; // RECURRING 과 같은 이유 — 겹치는 회차를 확인 없이 병합하지 않는다
				}
				Money base = baseline.get(month);
				if (base == null) {
					return false;
				}
				long won = BigDecimal.valueOf(base.won())
						.multiply(effect.rate())
						.setScale(0, RoundingMode.HALF_UP)
						.longValueExact()
						* rateSign;
				pending.add(new CashflowEntry(
						month.atDay(1), Money.of(won), CashflowEntry.Origin.SCENARIO, null, null, effect.name()));
			}
		}
		out.addAll(pending);
		return true;
	}

	/** {@code direction}(현금 유입출) × {@code valueDirection}(증감)의 곱으로 최종 부호를 만든다. */
	private static int cashSign(CardEffectSnapshot effect) {
		int base = "OUT".equals(effect.direction()) ? -1 : 1;
		int flip = "DECREASE".equals(effect.valueDirection()) ? -1 : 1;
		return base * flip;
	}

	/** {@code paymentTerms} JSON에서 분할 정보만 읽는다. {@code LUMP_SUM}이거나 없으면 {@code null}. */
	private record Installment(int months, BigDecimal upfrontRate) {

		@SuppressWarnings("unchecked")
		static Installment parse(String json) {
			if (json == null) {
				return null;
			}
			Map<String, Object> fields;
			try {
				fields = JSON.readValue(json, Map.class);
			} catch (RuntimeException ex) {
				return null;
			}
			if (fields == null || !"INSTALLMENT".equals(fields.get("mode"))) {
				return null;
			}
			Object monthsObj = fields.get("installmentMonths");
			if (!(monthsObj instanceof Number monthsNumber)) {
				return null;
			}
			Object upfrontObj = fields.get("upfrontRate");
			BigDecimal upfrontRate =
					upfrontObj instanceof Number number ? new BigDecimal(number.toString()) : BigDecimal.ZERO;
			return new Installment(monthsNumber.intValue(), upfrontRate);
		}
	}

	/**
	 * @param entries 전개된 현금흐름. {@link CashflowEntry.Origin#SCENARIO}만 담는다
	 * @param unresolvedEffectIds 분모·필수값 부재·겹침·평가 기간 초과로 계산하지 못한 효과의
	 *     ID(없으면 이름). 비어 있지 않으면 이 카드의 후보 평가를 {@code NOT_EVALUABLE}로
	 *     다뤄야 한다(0원 대체 금지)
	 */
	public record Result(List<CashflowEntry> entries, List<String> unresolvedEffectIds) {

		public Result {
			entries = List.copyOf(entries);
			unresolvedEffectIds = List.copyOf(unresolvedEffectIds);
		}

		public boolean fullyResolved() {
			return unresolvedEffectIds.isEmpty();
		}
	}
}
