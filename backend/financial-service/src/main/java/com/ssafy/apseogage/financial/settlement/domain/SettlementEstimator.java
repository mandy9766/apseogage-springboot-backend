package com.ssafy.apseogage.financial.settlement.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/** BE-008: 추정 대응은 실제 대사 링크가 아니다. 여러 가설이면 숫자를 제안하지 않는다. */
public final class SettlementEstimator {

	public static final String ALGORITHM_VERSION = "calendar-v1";
	public static final int MAX_LAG = 14;
	private static final BigDecimal MAX_RATE = new BigDecimal("0.10");
	private static final BigDecimal MAX_SPREAD = new BigDecimal("0.0025");

	public enum Status { ESTIMATED, INSUFFICIENT_DATA, AMBIGUOUS }

	/**
	 * 승인된 가정을 매출 한 건에 적용한 결과 (BE-008 내부 계약 · BE-015 FR-REC-002).
	 *
	 * @param deductionAmount  공제액. {@code HALF_UP} 으로 원 단위까지 내린다
	 * @param expectedNetAmount 매출 − 공제액. 실제로 들어올 금액이다
	 * @param expectedOn       매출일 + 달력일 지연
	 */
	public record Projection(long salesAmount, long deductionAmount, long expectedNetAmount,
			LocalDate expectedOn) {}

	/**
	 * 계산식은 한 곳에만 둔다.
	 *
	 * <p>내부 계약(`api-spec/internal/settlement-assumptions.md`)이 문장으로 고정해 둔 것이다 —
	 * "순입금 = 매출 − HALF_UP(매출 × 공제율), 날짜 = 매출일 + 달력일 지연".
	 * 미래 전망(BE-008 `forecast`)과 정산 예정 적재(BE-015)가 같은 숫자를 내야 하므로
	 * 양쪽이 이 메서드를 부른다. 복사하면 한쪽만 바뀐다.
	 *
	 * <p>날짜가 미래인지, 가정이 승인 상태인지는 <b>여기서 보지 않는다.</b> 그건 부르는 쪽의
	 * 정책이고 둘이 서로 다르다.
	 */
	public static Projection project(long salesAmount, BigDecimal deductionRate, int lagCalendarDays,
			LocalDate salesDate) {
		long deduction = BigDecimal.valueOf(salesAmount).multiply(deductionRate)
				.setScale(0, RoundingMode.HALF_UP).longValueExact();
		return new Projection(salesAmount, deduction, salesAmount - deduction,
				salesDate.plusDays(lagCalendarDays));
	}

	public record Sale(LocalDate salesDate, long amount) {}
	public record Deposit(String transactionId, LocalDate depositedOn, long amount) {}
	public record Evidence(LocalDate salesDate, long salesAmount, String transactionId,
			LocalDate depositedOn, long depositAmount, BigDecimal deductionRate) {}
	public record Estimate(Status status, BigDecimal effectiveDeductionRate, BigDecimal minimumRate,
			BigDecimal maximumRate, Integer lagCalendarDays, List<Evidence> evidence, String reason) {
		public Estimate { evidence = List.copyOf(evidence); }
	}

	public Estimate estimate(List<Sale> sales, List<Deposit> deposits) {
		if (sales.stream().anyMatch(s -> s.salesDate() == null || s.amount() <= 0)
				|| deposits.stream().anyMatch(d -> d.transactionId() == null || d.depositedOn() == null || d.amount() <= 0)) {
			return empty(Status.INSUFFICIENT_DATA, "INVALID_OBSERVATION");
		}
		if (sales.stream().map(Sale::salesDate).distinct().count() != sales.size()) {
			return empty(Status.AMBIGUOUS, "MULTIPLE_SALES_PER_DAY");
		}
		if (sales.size() < 3 || deposits.size() < 3) {
			return empty(Status.INSUFFICIENT_DATA, "INSUFFICIENT_OBSERVATIONS");
		}
		var byDate = deposits.stream().collect(Collectors.groupingBy(Deposit::depositedOn));
		var sortedSales = sales.stream().sorted(Comparator.comparing(Sale::salesDate)).toList();
		var proposals = new ArrayList<Estimate>();
		for (int lag = 0; lag <= MAX_LAG; lag++) {
			var evidence = new ArrayList<Evidence>();
			for (Sale sale : sortedSales) {
				var matches = byDate.getOrDefault(sale.salesDate().plusDays(lag), List.of());
				if (matches.size() != 1) continue;
				Deposit deposit = matches.getFirst();
				BigDecimal deduction = BigDecimal.valueOf(sale.amount()).subtract(BigDecimal.valueOf(deposit.amount()));
				// 비율 반올림 전에 원금으로 검사한다. 아주 큰 금액의 1원 차이도 부호를 잃지 않는다.
				if (deduction.signum() < 0 || deduction.compareTo(BigDecimal.valueOf(sale.amount()).multiply(MAX_RATE)) > 0) continue;
				BigDecimal rate = rate(sale.amount(), deposit.amount());
				evidence.add(new Evidence(sale.salesDate(), sale.amount(), deposit.transactionId(),
						deposit.depositedOn(), deposit.amount(), rate));
			}
			if (evidence.size() < 3 || evidence.size() * 10L < sales.size() * 7L) continue;
			if (evidence.stream().map(Evidence::transactionId).distinct().count() != evidence.size()) continue;
			BigDecimal minimum = evidence.stream().map(Evidence::deductionRate).min(BigDecimal::compareTo).orElseThrow();
			BigDecimal maximum = evidence.stream().map(Evidence::deductionRate).max(BigDecimal::compareTo).orElseThrow();
			if (maximum.subtract(minimum).compareTo(MAX_SPREAD) > 0) continue;
			BigDecimal gross = evidence.stream().map(e -> BigDecimal.valueOf(e.salesAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
			BigDecimal net = evidence.stream().map(e -> BigDecimal.valueOf(e.depositAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
			BigDecimal weighted = gross.subtract(net).divide(gross, 6, RoundingMode.HALF_UP);
			proposals.add(new Estimate(Status.ESTIMATED, weighted, minimum, maximum, lag, evidence, "UNIQUE_STABLE_PATTERN"));
		}
		if (proposals.size() > 1) return empty(Status.AMBIGUOUS, "MULTIPLE_PLAUSIBLE_LAGS");
		return proposals.isEmpty() ? empty(Status.INSUFFICIENT_DATA, "NO_STABLE_PATTERN") : proposals.getFirst();
	}

	private static BigDecimal rate(long gross, long net) {
		return BigDecimal.valueOf(gross).subtract(BigDecimal.valueOf(net))
				.divide(BigDecimal.valueOf(gross), 12, RoundingMode.HALF_UP);
	}

	public static Estimate empty(Status status, String reason) {
		return new Estimate(status, null, null, null, null, List.of(), reason);
	}
}
