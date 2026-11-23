package com.ssafy.apseogage.financial.settlement;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.settlement.domain.SettlementEstimator;
import com.ssafy.apseogage.financial.settlement.domain.SettlementEstimator.Deposit;
import com.ssafy.apseogage.financial.settlement.domain.SettlementEstimator.Sale;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SettlementEstimatorTest {

	private final SettlementEstimator estimator = new SettlementEstimator();
	private final LocalDate start = LocalDate.of(2026, 7, 1);

	@Test
	void estimatesWeightedDeductionAndCalendarLagWithEvidence() {
		var result = estimator.estimate(sales(), deposits());
		assertThat(result.status()).isEqualTo(SettlementEstimator.Status.ESTIMATED);
		assertThat(result.effectiveDeductionRate()).isEqualByComparingTo("0.02");
		assertThat(result.lagCalendarDays()).isEqualTo(2);
		assertThat(result.evidence()).hasSize(3);
		assertThat(result.minimumRate()).isEqualByComparingTo("0.02");
		assertThat(result.maximumRate()).isEqualByComparingTo("0.02");
	}

	@Test
	void insufficientObservationsNeverProduceNumbers() {
		var result = estimator.estimate(sales().subList(0, 2), deposits());
		assertThat(result.status()).isEqualTo(SettlementEstimator.Status.INSUFFICIENT_DATA);
		assertThat(result.effectiveDeductionRate()).isNull();
		assertThat(result.lagCalendarDays()).isNull();
	}

	@Test
	void multipleEquallyPlausibleLagsRemainAmbiguous() {
		var extra = new ArrayList<>(deposits());
		deposits().forEach(d -> extra.add(new Deposit(d.transactionId() + "-other", d.depositedOn().plusDays(1), d.amount())));
		var result = estimator.estimate(sales(), extra);
		assertThat(result.status()).isEqualTo(SettlementEstimator.Status.AMBIGUOUS);
		assertThat(result.effectiveDeductionRate()).isNull();
	}

	@Test
	void partialAmountsAreNotInterpretedAsFees() {
		var partial = deposits().stream().map(d -> new Deposit(d.transactionId(), d.depositedOn(), d.amount() / 2)).toList();
		assertThat(estimator.estimate(sales(), partial).status()).isEqualTo(SettlementEstimator.Status.INSUFFICIENT_DATA);
	}

	@Test
	void duplicateDepositsOnSameDateAreNotSilentlySummed() {
		var duplicate = new ArrayList<>(deposits());
		duplicate.add(deposits().getFirst());
		assertThat(estimator.estimate(sales(), duplicate).status()).isEqualTo(SettlementEstimator.Status.INSUFFICIENT_DATA);
	}

	@Test
	void inconsistentDeductionsDoNotProduceProposal() {
		var inconsistent = new ArrayList<>(deposits());
		inconsistent.set(1, new Deposit("cfe_2", start.plusDays(6), 180_000));
		assertThat(estimator.estimate(sales(), inconsistent).status()).isEqualTo(SettlementEstimator.Status.INSUFFICIENT_DATA);
	}

	@Test
	void insufficientCoverageDoesNotCherryPickThreeDays() {
		var many = new ArrayList<>(sales());
		many.add(new Sale(start.plusDays(20), 50_000));
		many.add(new Sale(start.plusDays(21), 50_000));
		assertThat(estimator.estimate(many, deposits()).status()).isEqualTo(SettlementEstimator.Status.INSUFFICIENT_DATA);
	}

	@Test
	void duplicateSalesDatesCannotUseOneDepositTwice() {
		var duplicate = new ArrayList<>(sales());
		duplicate.add(sales().getFirst());
		assertThat(estimator.estimate(duplicate, deposits()).status()).isEqualTo(SettlementEstimator.Status.AMBIGUOUS);
	}

	@Test
	void sumsBeyondLongRangeWithoutOverflow() {
		var largeSales = sales().stream().map(s -> new Sale(s.salesDate(), Long.MAX_VALUE)).toList();
		var largeDeposits = deposits().stream().map(d -> new Deposit(d.transactionId(), d.depositedOn(), Long.MAX_VALUE)).toList();
		assertThat(estimator.estimate(largeSales, largeDeposits).effectiveDeductionRate()).isEqualByComparingTo(BigDecimal.ZERO);
	}

	@Test
	void depositLargerThanSalesIsRejectedBeforeRateRounding() {
		var largeSales = sales().stream().map(s -> new Sale(s.salesDate(), Long.MAX_VALUE - 1)).toList();
		var largeDeposits = deposits().stream().map(d -> new Deposit(d.transactionId(), d.depositedOn(), Long.MAX_VALUE)).toList();
		assertThat(estimator.estimate(largeSales, largeDeposits).status()).isEqualTo(SettlementEstimator.Status.INSUFFICIENT_DATA);
	}

	@Test
	void outputIsIndependentOfInputOrder() {
		assertThat(estimator.estimate(sales().reversed(), deposits().reversed())).isEqualTo(estimator.estimate(sales(), deposits()));
	}

	private List<Sale> sales() {
		return List.of(new Sale(start, 100_000), new Sale(start.plusDays(4), 200_000), new Sale(start.plusDays(11), 300_000));
	}

	private List<Deposit> deposits() {
		return List.of(new Deposit("cfe_1", start.plusDays(2), 98_000),
				new Deposit("cfe_2", start.plusDays(6), 196_000), new Deposit("cfe_3", start.plusDays(13), 294_000));
	}
}
