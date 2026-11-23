package com.ssafy.apseogage.financial.settlement.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;

/**
 * 정산 예정 한 건과 실제 입금 후보들의 대사 판정 (BE-016 · FR-REC-003·005·007).
 *
 * <h2>계약이 정하지 않은 것을 여기 모았다</h2>
 * {@code set.md} 가 "허용 오차" 를 네 번 말하면서 숫자를 한 번도 주지 않는다. 점수 계산식도
 * 후보가 여럿일 때의 규칙도 없다. 정하지 않을 수 없어 정했고, <b>어디서 유도했는지와
 * 무엇이 임의 기본값인지를 상수마다 적는다</b> (OI-067).
 *
 * <table>
 *   <tr><th>값</th><th>출처</th></tr>
 *   <tr><td>금액 허용 오차</td><td>유도 — {@link SettlementEstimator#MAX_SPREAD}</td></tr>
 *   <tr><td>후보가 여럿일 때</td><td>유도 — 이 코드베이스가 세 층에서 쓰는 규칙</td></tr>
 *   <tr><td>자동 확정 금액 조건</td><td>유도 — 예정액이 결정적 정수다</td></tr>
 *   <tr><td>{@link #LAG_WINDOW_DAYS}</td><td><b>임의 기본값</b></td></tr>
 *   <tr><td>{@link #AMOUNT_WEIGHT} 가중치</td><td><b>임의 기본값</b></td></tr>
 * </table>
 *
 * <h2>점수는 판정에 쓰지 않는다</h2>
 * 확정 여부는 {@link #decide} 가 금액과 시차로 직접 가른다. 점수는 {@code SET-02} 가 후보를
 * 정렬해 보여 줄 때 쓰는 값이고 {@code confidence} 에 남는다. 임의 기본값인 가중치가 돈의
 * 판정 기준이 되면 안 된다.
 *
 * <h2>두 개의 시차</h2>
 * 헷갈리기 쉬운 자리다. 축이 둘이고 쓰는 곳이 다르다.
 *
 * <ul>
 *   <li>{@code lagDelta} — 실제 입금일 − <b>예정일</b>. 판정에만 쓴다. 승인 지연일이 맞았는지를
 *       본다</li>
 *   <li>{@code settlementLagDays} — 실제 입금일 − <b>매출일</b>. 저장에만 쓴다. V1 컬럼 주석이
 *       "POS 발생 시점과 계좌 입금 시점" 으로 축을 못 박아 뒀다 (FR-REC-004·007)</li>
 * </ul>
 *
 * <p>승인 지연일이 이미 매출일 → 예정일을 담고 있어 둘이 다르다. 예정일이 매출일 + 3 인데
 * 입금이 예정일에 정확히 오면 {@code lagDelta = 0} 이고 {@code settlementLagDays = 3} 이다.
 */
public final class SettlementMatchRule {

	/**
	 * 금액 허용 오차의 비율. <b>유도한 값이다.</b>
	 *
	 * <p>{@link SettlementEstimator#MAX_SPREAD} 와 같은 값이다. BE-008 이 증거들의 공제율
	 * 편차가 이 폭 이하일 때만 "안정적 패턴" 으로 인정한다 — 즉 이 코드베이스가 이미
	 * <b>"이 폭 안의 흔들림은 같은 공제율로 본다"</b> 고 정해 뒀다. 그 폭을 금액으로 환산한
	 * 것이 허용 오차다.
	 *
	 * <p>{@code set.md} 가 숫자를 주면 그쪽이 정본이 된다 (OI-067).
	 */
	public static final BigDecimal TOLERANCE_RATE = new BigDecimal("0.0025");

	/**
	 * 후보로 볼 시차의 폭(일). <b>임의 기본값이다.</b>
	 *
	 * <p>계약이 준 유일한 날짜 크기가 FR-REC-007 과 {@code set.md} SET-02 의 "2~3일" 이라
	 * 그 크기를 빌려 왔다. <b>다만 축이 다르다</b> — 그 2~3일은 POS 발생 → 계좌 입금이고
	 * 승인 지연일이 이미 그것을 담고 있다. 여기 쓰는 것은 예정일 기준 흔들림이다.
	 *
	 * <p>주말·공휴일로 입금이 하루 이틀 밀리는 것을 담으려면 이 정도가 필요하다고 봤다.
	 * 근거가 약한 값이라 OI-067 에 등록한다.
	 */
	public static final int LAG_WINDOW_DAYS = 3;

	/**
	 * 자동 확정으로 볼 시차의 폭(일). <b>유도한 값이 아니라 {@link #LAG_WINDOW_DAYS} 와 짝이다.</b>
	 *
	 * <p>티켓의 처리·권한·예외가 "허용 오차·날짜 범위 밖의 건은 자동 확정하지 않는다" 다.
	 * 후보 범위보다 좁아야 그 문장이 의미를 갖는다.
	 */
	public static final int AUTO_CONFIRM_LAG_DAYS = 1;

	/**
	 * 점수에서 금액이 차지하는 비중. <b>임의 기본값이다.</b>
	 *
	 * <p>금액과 날짜 중 어느 쪽이 더 중요한지 정한 문서가 없다. 한쪽에 치우칠 근거가 없어
	 * 같게 뒀다. 시차 비중은 {@code 1 − AMOUNT_WEIGHT} 다.
	 *
	 * <p>{@code set.md} SET-02 의 예시 {@code score: 0.92} 는 재현하지 않는다. 그 예시는
	 * 금액이 정확히 같아 어떤 식이든 금액 점수가 1.0 인데, 0.92 가 나오려면 시차 점수가
	 * 0.84 여야 하고 그 값을 낼 근거가 없다. 예시를 계약으로 삼지 않는다 (OI-067).
	 */
	public static final BigDecimal AMOUNT_WEIGHT = new BigDecimal("0.5");

	private SettlementMatchRule() {
	}

	/**
	 * 대사 대상이 되는 입금 후보 하나.
	 *
	 * @param depositedOn 실제 입금일 (KST 달력 날짜)
	 */
	public record Deposit(long cashFlowEventId, String publicId, LocalDate depositedOn, long amount,
			java.time.OffsetDateTime occurredAt) {
		/** 날짜만 사용하는 주기 판정 입력. 실제 조회에서는 원본 시각을 함께 전달한다. */
		public Deposit(long cashFlowEventId, String publicId, LocalDate depositedOn, long amount) {
			this(cashFlowEventId, publicId, depositedOn, amount, null);
		}
	}

	/** 대사할 정산 예정 하나. */
	public record Expectation(long settlementExpectationId, long businessId, Long storeId,
			long cashFlowEventId, LocalDate salesDate, LocalDate expectedOn,
			long grossAmount, long expectedNetAmount) {}

	/**
	 * 한 후보의 판정 결과.
	 *
	 * @param amountDifference 예정액 − 입금액. 원 단위 정수 (FR-REC-004 정산 차이)
	 * @param lagDelta         실제 입금일 − 예정일. <b>판정 축</b>이고 저장하지 않는다
	 * @param settlementLagDays 실제 입금일 − 매출일. <b>저장 축</b> (V1 컬럼 주석)
	 * @param status           {@code MATCHED} · {@code DELAYED} · {@code AMOUNT_MISMATCH}
	 * @param autoConfirmed    자동으로 확정해도 되는가
	 */
	public record Verdict(Deposit deposit, long amountDifference, long lagDelta,
			long settlementLagDays, BigDecimal confidence, String status, boolean autoConfirmed) {}

	/** 후보를 하나로 좁히지 못한 이유. 미대사로 남는다. */
	public enum Unmatched {
		/** 허용 범위 안에 드는 입금이 없다. */
		NO_CANDIDATE,
		/** 최고 점수가 둘 이상이라 고를 근거가 없다. */
		AMBIGUOUS
	}

	/** 판정 결과. 하나로 좁혔거나, 좁히지 못한 이유가 있거나 둘 중 하나다. */
	public record Decision(Verdict matched, Unmatched unmatched, List<Verdict> candidates) {
		public Decision {
			candidates = List.copyOf(candidates);
		}

		public boolean hasMatch() {
			return matched != null;
		}
	}

	/** 이 예정의 금액 허용 오차(원). 매출액 기준이고 {@code HALF_UP} 으로 원 단위까지 내린다. */
	public static long toleranceOf(long grossAmount) {
		return BigDecimal.valueOf(grossAmount).multiply(TOLERANCE_RATE)
				.setScale(0, RoundingMode.HALF_UP).longValueExact();
	}

	/**
	 * 후보들 중 하나를 고른다.
	 *
	 * <h2>하나로 안 정해지면 고르지 않는다</h2>
	 * 이 코드베이스가 같은 규칙을 이미 세 층에서 쓴다 —
	 * {@code SettlementEstimator.estimate} 의 {@code matches.size() != 1 → continue} 와
	 * {@code proposals.size() > 1 → AMBIGUOUS}, 그리고
	 * {@code SettlementExpectationWriter} 의 {@code assumptionCount != 1} 이다. 네 번째
	 * 층이고 새 규칙이 아니다.
	 *
	 * <p><b>이 메서드는 예정 한 건만 본다.</b> 한 입금이 여러 예정의 최고 후보가 되는
	 * 경우는 여기서 알 수 없고 부르는 쪽이 막는다.
	 */
	public static Decision decide(Expectation expectation, List<Deposit> deposits) {
		long tolerance = toleranceOf(expectation.grossAmount());

		List<Verdict> candidates = deposits.stream()
				.map(deposit -> judge(expectation, deposit, tolerance))
				.filter(java.util.Objects::nonNull)
				.sorted(Comparator.comparing(Verdict::confidence).reversed())
				.toList();

		if (candidates.isEmpty()) {
			return new Decision(null, Unmatched.NO_CANDIDATE, candidates);
		}
		BigDecimal best = candidates.getFirst().confidence();
		long tied = candidates.stream().filter(v -> v.confidence().compareTo(best) == 0).count();
		if (tied > 1) {
			return new Decision(null, Unmatched.AMBIGUOUS, candidates);
		}
		return new Decision(candidates.getFirst(), null, candidates);
	}

	/** 허용 범위 밖이면 {@code null}. 후보가 아니라는 뜻이고 미대사와 구분된다. */
	private static Verdict judge(Expectation expectation, Deposit deposit, long tolerance) {
		long difference = expectation.expectedNetAmount() - deposit.amount();
		long lagDelta = ChronoUnit.DAYS.between(expectation.expectedOn(), deposit.depositedOn());
		if (Math.abs(difference) > tolerance || Math.abs(lagDelta) > LAG_WINDOW_DAYS) {
			return null;
		}

		// 저장 축은 매출일 기준이다. 판정에 쓴 lagDelta 와 다른 값이고 섞으면 안 된다.
		long settlementLagDays =
				ChronoUnit.DAYS.between(expectation.salesDate(), deposit.depositedOn());

		boolean exactAmount = difference == 0;
		boolean withinAutoLag = Math.abs(lagDelta) <= AUTO_CONFIRM_LAG_DAYS;
		String status = exactAmount
				? (withinAutoLag ? "MATCHED" : "DELAYED")
				: "AMOUNT_MISMATCH";

		return new Verdict(deposit, difference, lagDelta, settlementLagDays,
				confidence(difference, tolerance, lagDelta), status,
				exactAmount && withinAutoLag);
	}

	/**
	 * 후보의 일치 점수 (0.0~1.0, {@code set.md} SET-02 의 {@code score}).
	 *
	 * <p>{@code DECIMAL(5,4)} 컬럼에 들어가므로 소수 넷째 자리까지다.
	 */
	static BigDecimal confidence(long difference, long tolerance, long lagDelta) {
		BigDecimal amountScore = tolerance == 0
				// 허용 오차가 0원인 예정(매출이 아주 작다)은 금액이 맞거나 후보가 아니거나 둘 중 하나다.
				? BigDecimal.ONE
				: BigDecimal.ONE.subtract(BigDecimal.valueOf(Math.abs(difference))
						.divide(BigDecimal.valueOf(tolerance), 6, RoundingMode.HALF_UP));
		BigDecimal lagScore = BigDecimal.ONE.subtract(BigDecimal.valueOf(Math.abs(lagDelta))
				.divide(BigDecimal.valueOf(LAG_WINDOW_DAYS), 6, RoundingMode.HALF_UP));
		return clamp(amountScore).multiply(AMOUNT_WEIGHT)
				.add(clamp(lagScore).multiply(BigDecimal.ONE.subtract(AMOUNT_WEIGHT)))
				.setScale(4, RoundingMode.HALF_UP);
	}

	private static BigDecimal clamp(BigDecimal value) {
		if (value.compareTo(BigDecimal.ZERO) < 0) {
			return BigDecimal.ZERO;
		}
		return value.compareTo(BigDecimal.ONE) > 0 ? BigDecimal.ONE : value;
	}
}
