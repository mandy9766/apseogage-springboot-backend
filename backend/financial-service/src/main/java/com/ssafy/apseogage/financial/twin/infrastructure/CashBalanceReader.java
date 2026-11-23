package com.ssafy.apseogage.financial.twin.infrastructure;

import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 현금성 계좌 잔액 합산 (BE-018 · FR-DATA-019).
 *
 * <p>{@code financial_account.current_balance} 의 컬럼 주석이 "합산은
 * {@code FINANCIAL_TWIN_VERSION.current_cash_balance}" 라고 적는다. 그 합산이 여기다.
 *
 * <h2>구성 내역을 함께 돌려준다</h2>
 * FR-DATA-019 의 인수조건이 "Dashboard 현재 현금 합계와 계좌별 잔액 합계가 원 단위까지
 * 일치한다" 다. 합계만 저장하면 나중에 어긋났을 때 어느 계좌가 원인인지 알 수 없다.
 * 합계와 근거 목록을 같이 만들어 부르는 쪽이 둘 다 남기게 한다.
 *
 * <h2>소유 확인된 계좌만 센다</h2>
 * {@code verification_status = 'VERIFIED'} 다. FR-DATA-024 가 "소유 확인 전에는 계좌를
 * 활성화하지 않는다" 이므로 미확인 계좌의 잔액을 현금에 넣으면 사용자가 쓸 수 없는 돈을
 * 쓸 수 있는 것으로 읽는다.
 *
 * <h2>부채를 섞지 않는다</h2>
 * {@code financial_account} 만 읽는다. {@code loan_account} 는 건드리지 않는다 —
 * BR-031 이 현금과 부채를 상계하지 않는다고 못박고, FR-DATA-020 이 둘을 분리해 저장하게
 * 한다. 적재 테이블이 이미 갈려 있으므로 이 조회가 그 경계를 넘지 않으면 된다.
 */
@Component
public class CashBalanceReader {

	/**
	 * 공용 Twin 은 사업장 전체 계좌를, 매장 Twin 은 그 매장 계좌와 공용 계좌를 센다.
	 *
	 * <p>매장 Twin 이 공용 계좌를 포함하는 이유는 {@code financial_account.store_id} 의
	 * 주석이 "매장 전용 계좌면 {@code store_id}, 사업자 공용 계좌면 NULL" 이기 때문이다.
	 * 공용 계좌의 돈은 어느 매장에서도 쓸 수 있는 돈이라 매장 Twin 에서 빼면 현금이
	 * 실제보다 적게 보인다.
	 *
	 * <p><b>매장이 둘 이상이면 공용 계좌가 중복 계상된다.</b> 각 매장 Twin 이 같은 공용
	 * 계좌를 세기 때문이다. 지금은 매장 하나를 전제로 두고, 배분 규칙은 계약에 없으므로
	 * 만들지 않는다 — 임의로 나누면 어느 쪽 합계도 원본과 맞지 않는다.
	 */
	private static final String SQL = """
			SELECT a.financial_account_id, a.account_number_masked, a.bank_name,
			       a.account_type, a.current_balance, a.last_synced_at IS NOT NULL AS synced
			  FROM financial.financial_account a
			 WHERE a.business_id = :businessId
			   AND a.verification_status = 'VERIFIED'
			   AND (CAST(:storeId AS BIGINT) IS NULL OR a.store_id = :storeId OR a.store_id IS NULL)
			 ORDER BY a.financial_account_id
			""";

	private final JdbcClient jdbcClient;

	public CashBalanceReader(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	/**
	 * 합계의 근거가 되는 계좌 한 행.
	 *
	 * <p>계좌번호 원문은 담지 않는다 — 마스킹된 값만 쓴다 (G4 · NFR-006).
	 */
	public record AccountBalance(long financialAccountId, String accountNumberMasked,
			String bankName, String accountType, long currentBalance) {}

	/** 합계와 그 구성 내역. 합계는 목록의 단순 합이라 둘이 어긋날 수 없다. */
	public record CashBalance(long total, List<AccountBalance> accounts) {

		public CashBalance {
			accounts = List.copyOf(accounts);
		}

		/** 셀 계좌가 하나도 없으면 0 이다. "잔액 0" 과 "계좌 없음" 은 목록 크기가 구분한다. */
		public boolean hasNoAccount() {
			return accounts.isEmpty();
		}
	}

	public CashBalance read(TwinScope scope) {
		List<AccountBalance> accounts = jdbcClient.sql(SQL)
				.param("businessId", scope.businessId())
				.param("storeId", scope.storeId())
				.query((rs, rowNum) -> new AccountBalance(
						rs.getLong("financial_account_id"),
						rs.getString("account_number_masked"),
						rs.getString("bank_name"),
						rs.getString("account_type"),
						rs.getLong("current_balance")))
				.list();
		long total = 0L;
		for (AccountBalance a : accounts) {
			// 원 단위 정수 합. BigDecimal·double 을 거치지 않는다 (G2 · FR-NORM-003).
			total += a.currentBalance();
		}
		return new CashBalance(total, accounts);
	}
}
