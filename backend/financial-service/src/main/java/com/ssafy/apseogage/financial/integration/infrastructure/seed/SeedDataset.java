package com.ssafy.apseogage.financial.integration.infrastructure.seed;

import com.ssafy.apseogage.financial.integration.domain.AccountRef;
import com.ssafy.apseogage.financial.integration.domain.AccountType;
import com.ssafy.apseogage.financial.integration.domain.Direction;
import com.ssafy.apseogage.financial.integration.domain.MaskingRules;
import com.ssafy.apseogage.financial.integration.domain.NormalizedAccount;
import com.ssafy.apseogage.financial.integration.domain.NormalizedLoanAccount;
import com.ssafy.apseogage.financial.integration.domain.NormalizedPosDailySales;
import com.ssafy.apseogage.financial.integration.domain.NormalizedSettlementExpectation;
import com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction;
import com.ssafy.apseogage.financial.integration.domain.PaymentChannel;
import com.ssafy.apseogage.financial.integration.domain.PosPaymentMethod;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link SeedFixture} 를 한 사업장에 묶어 내부 계약 형태로 돌려주는 <b>조회 뷰</b>
 * (FR-DATA-021, FR-DATA-022).
 *
 * <h2>사업장은 값이 아니라 바인딩이다</h2>
 * 같은 Seed 를 연결한 사업장끼리 <b>금액·날짜·건수가 모두 같다.</b> 다른 것은
 * 각 레코드에 찍히는 {@code businessId} 뿐이다. 예전 구현은 {@code businessId} 를 난수
 * 시드로 써서 사업장마다 데이터가 달랐는데, 그러면 골든 정답이 사업장마다 달라져
 * 수작업 정답과 대조할 수 없다 (FR-BT-003).
 *
 * <h2>멱등 키</h2>
 * {@code externalRecordId} 는 {@code {seedVersion}:{sourceType}:{sourceRecordId}} 다.
 * {@code financial.source_record} 의 {@code (data_source_id, external_record_id)} 유니크
 * 인덱스와 합쳐지면 Spec 의 멱등 키
 * ({@code businessId + dataSourceId + seedVersion + sourceType + sourceRecordId})가 된다.
 * 같은 Seed 를 몇 번 적재해도 원본 건수가 늘지 않는 근거다 (FR-DATA-011, NFR-003).
 */
public final class SeedDataset {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	/** 계좌 거래 발생 시각. 픽스처는 날짜만 갖고 시각은 이 값으로 고정한다. */
	private static final LocalTime TRANSACTION_TIME = LocalTime.of(11, 30);

	private final SeedFixture fixture;
	private final Long businessId;

	SeedDataset(SeedFixture fixture, Long businessId) {
		this.fixture = fixture;
		this.businessId = businessId;
	}

	public String seedVersion() {
		return fixture.seedVersion();
	}

	public LocalDate firstDay() {
		return fixture.periodStart();
	}

	public LocalDate lastDay() {
		return fixture.periodEnd();
	}

	public SeedFixture fixture() {
		return fixture;
	}

	// ────────────────────────────────────────────────────────────
	// 계좌

	/** 현금성 계좌 전부. 첫 번째가 주거래 계좌다 (FR-BT-001 — 현금성 계좌 2개). */
	public List<NormalizedAccount> accounts() {
		Map<String, Long> closing = fixture.closingBalances();
		return fixture.cashAccounts().stream()
				.map(account -> new NormalizedAccount(
						businessId, ProviderCode.MOCK, accountRef(account),
						account.bankCode(), account.bankName(),
						AccountType.valueOf(account.accountType()),
						closing.getOrDefault(account.externalAccountId(), account.openingBalance()),
						account.openedAt(),
						fixture.lastTransactionDate(account.externalAccountId()),
						account.currency()))
				.toList();
	}

	/** 주거래 계좌. 정산 입금과 비용 출금이 모두 여기서 일어난다. */
	public NormalizedAccount account() {
		return accounts().get(0);
	}

	/** 주거래 계좌 참조. 계좌번호 원문은 {@link SecretText} 안에만 있다 (NFR-006). */
	public AccountRef accountRef() {
		return accountRef(fixture.primaryAccount());
	}

	private static AccountRef accountRef(SeedFixture.CashAccount account) {
		return new AccountRef(
				account.externalAccountId(),
				MaskingRules.accountNumber(account.accountNumber().reveal()),
				account.accountNumber());
	}

	/** 부채 계좌. 현금성 계좌와 상계하지 않는다 (BR-031, FR-DATA-020). */
	public List<NormalizedLoanAccount> loanAccounts() {
		return fixture.loanAccounts().stream()
				.map(loan -> new NormalizedLoanAccount(
						businessId, ProviderCode.MOCK, loan.externalLoanId(), loan.productName(),
						loan.openingOutstanding(), loan.interestRate(), loan.maturityAt(),
						loan.repaymentDay(), loan.repaymentAmount(),
						loan.nextRepaymentAt() != null ? loan.nextRepaymentAt() : nextRepaymentAfter(fixture.periodEnd(), loan.repaymentDay()),
						loan.repaymentType()))
				.toList();
	}

	private static LocalDate nextRepaymentAfter(LocalDate asOf, int repaymentDay) {
		LocalDate month = asOf.plusMonths(1);
		return month.withDayOfMonth(Math.min(repaymentDay, month.lengthOfMonth()));
	}

	// ────────────────────────────────────────────────────────────
	// 거래 · 매출 · 정산

	/** 주거래 계좌의 거래. 계좌를 지정하지 않은 호출은 주거래를 뜻한다. */
	public List<NormalizedTransaction> transactions(LocalDate from, LocalDate to) {
		return transactions(fixture.primaryAccount().externalAccountId(), from, to);
	}

	public List<NormalizedTransaction> transactions(String externalAccountId, LocalDate from, LocalDate to) {
		return fixture.bankTransactions().stream()
				.filter(tx -> tx.externalAccountId().equals(externalAccountId))
				.filter(tx -> !tx.occurredDate().isBefore(from) && !tx.occurredDate().isAfter(to))
				.map(this::toNormalized)
				.toList();
	}

	private NormalizedTransaction toNormalized(SeedFixture.BankTransaction tx) {
		Map<String, Object> metadata = new LinkedHashMap<>();
		metadata.put("seedVersion", fixture.seedVersion());
		metadata.put("seedCategory", tx.category());
		metadata.put("balanceAfter", tx.balanceAfter());
		var account = fixture.cashAccounts().stream().filter(a -> a.externalAccountId().equals(tx.externalAccountId())).findFirst().orElseThrow();
		metadata.put("externalAccountId", account.externalAccountId());
		metadata.put("bankCode", account.bankCode());
		metadata.put("currency", account.currency());
		return new NormalizedTransaction(
				businessId, ProviderCode.MOCK, tx.externalAccountId(),
				externalRecordId("BANK_TRANSACTION", tx.sourceRecordId()),
				tx.occurredDate().atTime(TRANSACTION_TIME).atZone(KST).toOffsetDateTime(),
				Direction.valueOf(tx.direction()), tx.amount(), tx.balanceAfter(),
				tx.description(), tx.counterpartyName(), metadata);
	}

	public List<NormalizedPosDailySales> dailySales(LocalDate from, LocalDate to) {
		return fixture.posRows().stream()
				.filter(row -> !row.salesDate().isBefore(from) && !row.salesDate().isAfter(to))
				.map(row -> new NormalizedPosDailySales(
						businessId, ProviderCode.MOCK, fixture.storeCode(), row.salesDate(),
						PosPaymentMethod.valueOf(row.paymentMethod()),
						row.grossSalesAmount(), row.cancelAmount(), row.refundAmount(),
						row.netSalesAmount(), row.orderCount(), row.businessDay()))
				.toList();
	}

	public List<NormalizedSettlementExpectation> settlements(PaymentChannel channel) {
		return fixture.settlements().stream()
				.filter(row -> row.paymentChannel().equals(channel.name()))
				.map(row -> new NormalizedSettlementExpectation(
						businessId, ProviderCode.MOCK, channel,
						externalRecordId("SETTLEMENT", row.sourceRecordId()),
						// 기간 정산이라 개별 매출일이 없다. 없는 값을 지어내지 않는다.
						null, row.salesPeriodStart(), row.salesPeriodEnd(),
						row.grossAmount(), row.deductionAmount(), row.expectedNetAmount(),
						row.expectedSettlementDate().atTime(LocalTime.NOON).atZone(KST).toOffsetDateTime(),
						row.deductionBreakdown()))
				.toList();
	}

	/**
	 * 예정 지출. 금융·POS·정산 Adapter 가 주는 값이 아니라 사용자가 등록하는 값이라
	 * Adapter 응답에 섞지 않고 여기서 따로 노출한다 (FR-DATA-022).
	 */
	public List<SeedFixture.PlannedExpense> plannedExpenses() {
		return fixture.plannedExpenses();
	}

	private String externalRecordId(String sourceType, String sourceRecordId) {
		return fixture.seedVersion() + ":" + sourceType + ":" + sourceRecordId;
	}
}
