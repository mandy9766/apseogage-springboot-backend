package com.ssafy.apseogage.financial.integration.infrastructure.mock;

import com.ssafy.apseogage.financial.integration.domain.AccountRef;
import com.ssafy.apseogage.financial.integration.domain.CollectionWindow;
import com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort;
import com.ssafy.apseogage.financial.integration.domain.NormalizedAccount;
import com.ssafy.apseogage.financial.integration.domain.NormalizedLoanAccount;
import com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction;
import com.ssafy.apseogage.financial.integration.domain.OwnershipVerification;
import com.ssafy.apseogage.financial.integration.domain.OwnershipVerificationResult;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.domain.TransactionSlice;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDataset;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * 실제 API 접근이 불가한 환경에서 쓰는 금융 Adapter (FR-DATA-015, FR-DATA-021).
 *
 * <p>{@link FinancialAccountPort} 를 real Adapter 와 <b>같은 시그니처로</b> 구현한다.
 * 호출자는 어느 쪽인지 몰라도 되고, 알아야 할 때는 {@link #real()} 로 묻는다
 * ({@code data_source.is_mock} 에 그대로 저장한다 — 시연 데이터를 실데이터로 오인하지 않게).
 *
 * <p>외부 호출이 없으므로 실패하지 않는다. 다만 <b>계약은 real 과 같아야 한다</b> —
 * businessId 필수, 금액 원 단위 정수, 계좌번호 마스킹, 요청 구간과 실제 구간 구분.
 * 그것을 {@code FinancialAccountPortContractTest} 가 양쪽에 똑같이 적용해 확인한다.
 */
public class MockFinancialAccountAdapter implements FinancialAccountPort {

	/** 1원 인증 코드. Mock 은 항상 이 값을 기대한다 — 화면 흐름을 끝까지 돌려보기 위한 것이다. */
	public static final String FIXED_AUTH_CODE = "1234";

	private final SeedDatasets datasets;

	public MockFinancialAccountAdapter(SeedDatasets datasets) {
		this.datasets = datasets;
	}

	/** Collection follows the source's persisted identity, even after the configured demo changes. */
	public MockFinancialAccountAdapter forSeed(String version) {
		if (version == null || version.equals(datasets.seedVersion())) return this;
		return new MockFinancialAccountAdapter(new SeedDatasets(
			com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixtureLoader.fromClasspath(version)));
	}

	@Override
	public ProviderCode provider() {
		return ProviderCode.MOCK;
	}

	@Override
	public boolean real() {
		return false;
	}

	@Override
	public List<NormalizedAccount> fetchAccounts(Long businessId, ProviderCredential credential) {
		requireBusinessId(businessId);
		// 현금성 계좌 2개를 모두 준다 (FR-BT-001). 첫 번째가 주거래 계좌다.
		return datasets.forBusiness(businessId).accounts();
	}

	@Override
	public TransactionSlice fetchTransactions(Long businessId, ProviderCredential credential, AccountRef account,
			LocalDate from, LocalDate to) {
		requireBusinessId(businessId);
		Objects.requireNonNull(account, "account");

		SeedDataset seed = datasets.forBusiness(businessId);
		// 계좌를 지정해 받는다. 계좌가 2개인데 전부 돌려주면 잔액 검증이 어긋난다.
		List<NormalizedTransaction> transactions =
				seed.transactions(account.externalAccountId(), from, to);
		if (seed.fixture().inputSchemaVersion() >= 2 &&
				(from.isBefore(seed.fixture().periodStart()) || to.isAfter(seed.fixture().periodEnd()))) {
			var window = transactions.isEmpty() ? CollectionWindow.empty(from, to)
					: new CollectionWindow(from, to, transactions.getFirst().occurredAt().toLocalDate(),
						transactions.getLast().occurredAt().toLocalDate(), transactions.size());
			return TransactionSlice.limitedHistory(transactions, window);
		}

		if (transactions.isEmpty()) {
			return TransactionSlice.complete(transactions, CollectionWindow.empty(from, to));
		}
		// 요청 구간이 아니라 실제로 준 구간을 돌려준다. real 과 같은 규칙이다 (FR-DATA-002).
		LocalDate actualFrom = transactions.get(0).occurredAt().toLocalDate();
		LocalDate actualTo = transactions.get(transactions.size() - 1).occurredAt().toLocalDate();
		return TransactionSlice.complete(transactions,
				new CollectionWindow(from, to, actualFrom, actualTo, transactions.size()));
	}

	@Override
	public List<NormalizedLoanAccount> fetchLoanAccounts(Long businessId, ProviderCredential credential) {
		requireBusinessId(businessId);
		return datasets.forBusiness(businessId).loanAccounts();
	}

	@Override
	public OwnershipVerification startOwnershipVerification(Long businessId, ProviderCredential credential,
			AccountRef account, String authText) {
		requireBusinessId(businessId);
		return new OwnershipVerification("mock-auth-" + businessId, account.accountNumberMasked(), authText);
	}

	@Override
	public OwnershipVerificationResult confirmOwnershipVerification(Long businessId, ProviderCredential credential,
			AccountRef account, String authText, String authCode) {
		requireBusinessId(businessId);
		return new OwnershipVerificationResult(FIXED_AUTH_CODE.equals(authCode), "mock-auth-" + businessId,
				account.accountNumberMasked());
	}

	private static void requireBusinessId(Long businessId) {
		if (businessId == null) {
			throw new IllegalArgumentException("businessId 는 필수다 — 데이터 격리는 조회 시점에 강제한다");
		}
	}
}
