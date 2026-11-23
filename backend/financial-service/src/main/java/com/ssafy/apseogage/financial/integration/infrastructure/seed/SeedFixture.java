package com.ssafy.apseogage.financial.integration.infrastructure.seed;

import com.ssafy.apseogage.financial.integration.domain.SecretText;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 버전 고정 Seed 픽스처의 <b>사업장에 묶이지 않은</b> 내용 (FR-DATA-021, FR-DATA-022).
 *
 * <p>파일 어디에도 {@code businessId} 가 없다. 어느 사업장이 연결하든 금액·날짜·건수가
 * 같아야 골든 정답이 성립하기 때문이다 (FR-BT-003). 사업장은 {@link SeedDataset} 이
 * 조회 시점에 붙인다.
 *
 * <p>정본은 {@code infra/seed/{seedVersion}/} 이고 빌드가 classpath 로 복사한다.
 * 읽기 경로와 해시 검증은 {@link SeedFixtureLoader} 가 맡는다.
 *
 * <p>Spec: {@code docs/specs/2026-09-09-golden-seed-fixture.md}
 */
public record SeedFixture(
		String seedVersion,
		int inputSchemaVersion,
		String storeCode,
		LocalDate periodStart,
		LocalDate periodEnd,
		String baseMonth,
		Calendar calendar,
		List<CashAccount> cashAccounts,
		List<LoanAccount> loanAccounts,
		List<PosRow> posRows,
		List<Settlement> settlements,
		List<BankTransaction> bankTransactions,
		List<PlannedExpense> plannedExpenses,
		SeedHeldCardData heldCards, SeedBusinessEvidence businessEvidence) {

	public SeedFixture(String seedVersion,int inputSchemaVersion,String storeCode,LocalDate periodStart,
			LocalDate periodEnd,String baseMonth,Calendar calendar,List<CashAccount> cashAccounts,
			List<LoanAccount> loanAccounts,List<PosRow> posRows,List<Settlement> settlements,
			List<BankTransaction> bankTransactions,List<PlannedExpense> plannedExpenses,SeedHeldCardData heldCards) {
		this(seedVersion,inputSchemaVersion,storeCode,periodStart,periodEnd,baseMonth,calendar,cashAccounts,
			loanAccounts,posRows,settlements,bankTransactions,plannedExpenses,heldCards,null);
	}

	public SeedFixture(String seedVersion, int inputSchemaVersion, String storeCode,
			LocalDate periodStart, LocalDate periodEnd, String baseMonth, Calendar calendar,
			List<CashAccount> cashAccounts, List<LoanAccount> loanAccounts, List<PosRow> posRows,
			List<Settlement> settlements, List<BankTransaction> bankTransactions,
			List<PlannedExpense> plannedExpenses) {
		this(seedVersion, inputSchemaVersion, storeCode, periodStart, periodEnd, baseMonth,
				calendar, cashAccounts, loanAccounts, posRows, settlements, bankTransactions,
				plannedExpenses, SeedHeldCardData.empty());
	}

	public SeedFixture {
		cashAccounts = List.copyOf(cashAccounts);
		loanAccounts = List.copyOf(loanAccounts);
		posRows = List.copyOf(posRows);
		settlements = List.copyOf(settlements);
		bankTransactions = List.copyOf(bankTransactions);
		plannedExpenses = List.copyOf(plannedExpenses);
		if (cashAccounts.isEmpty()) {
			throw new IllegalArgumentException("현금성 계좌가 없는 Seed 는 쓸 수 없다");
		}
	}

	/**
	 * 주거래 계좌. 정산 입금과 비용 출금이 모두 여기서 일어난다.
	 *
	 * <p>목록의 첫 번째로 고정한다 — 호출자가 {@code accounts().get(0)} 을 주거래로 읽는다.
	 */
	public CashAccount primaryAccount() {
		return cashAccounts.get(0);
	}

	/** 계좌별 마지막 거래 후 잔액. 거래가 없으면 개설 잔액이다. */
	public Map<String, Long> closingBalances() {
		Map<String, Long> balances = new LinkedHashMap<>();
		for (CashAccount account : cashAccounts) {
			balances.put(account.externalAccountId(), account.openingBalance());
		}
		for (BankTransaction tx : bankTransactions) {
			if (balances.containsKey(tx.externalAccountId())) {
				balances.put(tx.externalAccountId(), tx.balanceAfter());
			}
		}
		return balances;
	}

	/** 계좌별 마지막 거래일. 거래가 없으면 {@code null}. */
	public LocalDate lastTransactionDate(String externalAccountId) {
		LocalDate last = null;
		for (BankTransaction tx : bankTransactions) {
			if (tx.externalAccountId().equals(externalAccountId)) {
				last = tx.occurredDate();
			}
		}
		return last;
	}

	/**
	 * 영업일 판정. 요일·휴일 규칙을 이 밖에서 다시 계산하지 않는다.
	 *
	 * @param weeklyClosedDay 정기 휴무 요일 이름 (예: {@code MONDAY})
	 * @param closedDates 그 밖의 휴무일
	 */
	public record Calendar(String timeZone, String weeklyClosedDay, Map<String, String> closedDates) {

		public Calendar {
			closedDates = Map.copyOf(closedDates);
		}

		public boolean isBusinessDay(LocalDate day) {
			if (day.getDayOfWeek().name().equals(weeklyClosedDay)) {
				return false;
			}
			return !closedDates.containsKey(day.toString());
		}
	}

	/**
	 * @param accountNumber 시연용 더미 번호. record 의 자동 {@code toString()} 이 필드를 펼치므로
	 *                      {@link SecretText} 로 감싼다 — 더미라도 계좌번호 형태의 값이 로그에 남으면
	 *                      마스킹 검증이 의미를 잃는다 (NFR-006, CLAUDE.md §9)
	 */
	public record CashAccount(
			String externalAccountId,
			SecretText accountNumber,
			String bankCode,
			String bankName,
			String accountType,
			String label,
			long openingBalance,
			LocalDate openedAt,
			String currency) {
	}

	public record LoanAccount(
			String externalLoanId,
			String productName,
			long openingOutstanding,
			BigDecimal interestRate,
			LocalDate maturityAt,
			int repaymentDay,
			long repaymentAmount,
			String repaymentType,
			LocalDate nextRepaymentAt) {
		public LoanAccount(String externalLoanId, String productName, long openingOutstanding,
				BigDecimal interestRate, LocalDate maturityAt, int repaymentDay, long repaymentAmount,
				String repaymentType) {
			this(externalLoanId, productName, openingOutstanding, interestRate, maturityAt,
					repaymentDay, repaymentAmount, repaymentType, null);
		}
	}

	public record PosRow(
			String sourceRecordId,
			LocalDate salesDate,
			String paymentMethod,
			long grossSalesAmount,
			long cancelAmount,
			long refundAmount,
			long netSalesAmount,
			int orderCount,
			boolean businessDay) {
	}

	/**
	 * @param deductionBreakdown 공제 성분을 원본 이름 그대로 보존한다. 합계로 뭉개면 근거를 볼 수 없다
	 * @param delayed 정산사 사정으로 입금이 밀린 건. 매출 기간과 예정 금액은 그대로다
	 */
	public record Settlement(
			String sourceRecordId,
			String paymentChannel,
			LocalDate salesPeriodStart,
			LocalDate salesPeriodEnd,
			long grossAmount,
			long deductionAmount,
			long expectedNetAmount,
			LocalDate expectedSettlementDate,
			Map<String, Long> deductionBreakdown,
			boolean delayed,
			int delayDays) {

		public Settlement {
			deductionBreakdown = Map.copyOf(deductionBreakdown);
		}
	}

	public record BankTransaction(
			String sourceRecordId,
			String externalAccountId,
			LocalDate occurredDate,
			String direction,
			long amount,
			long balanceAfter,
			String description,
			String category,
			String counterpartyName) {
	}

	/**
	 * 예정 지출 — Adapter 가 주는 값이 아니라 사용자가 등록하는 값이다 (FR-DATA-022).
	 *
	 * <p>그래서 상태가 {@code PLANNED} 이고, 금융 Mock Adapter 의 응답에 섞이지 않는다.
	 */
	public record PlannedExpense(
			String sourceRecordId,
			LocalDate dueDate,
			long amount,
			String title,
			String category,
			String status) {
	}
}
