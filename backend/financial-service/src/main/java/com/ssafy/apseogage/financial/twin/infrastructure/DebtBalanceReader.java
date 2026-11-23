package com.ssafy.apseogage.financial.twin.infrastructure;

import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * 부채 계정 잔액 합산 (BE-006 · FR-DATA-020 · BR-031).
 *
 * <p>{@link CashBalanceReader} 와 짝이다. 구조가 같은 이유는 FR-DATA-019 가 현금에 요구한
 * "합계와 구성 내역을 함께" 가 부채에도 그대로 필요해서다 — 합계만 남기면 나중에 어긋났을 때
 * 어느 대출이 원인인지 알 수 없다.
 *
 * <h2>현금과 섞지 않는다</h2>
 * {@code loan_account} 만 읽는다. {@code financial_account} 는 건드리지 않는다.
 * BR-031 이 "현금과 부채는 별도 잔액으로 관리하고 서로 상계해 하나의 가용 현금 값으로
 * 표시하지 않는다" 이고, 적재 테이블이 이미 갈려 있으므로 이 조회가 그 경계를 넘지 않으면
 * 된다. 합산 결과도 각각 다른 컬럼으로 간다
 * ({@code current_cash_balance} · {@code debt_balance}).
 *
 * <h2>0 과 "모른다" 를 가른다</h2>
 * <b>이 클래스의 핵심이다.</b> 부채가 0원인 것과 부채를 알 수 없는 것은 다르다.
 *
 * <ul>
 *   <li>부채 소스가 <b>연결되지 않았다</b> → 근거가 없다. {@link Debt#unknown()} 이고
 *       {@code debt_balance} 는 NULL 이다. 0 으로 채우면 "빚이 없다" 로 읽혀 BR-031 의
 *       취지와 반대로 작동한다</li>
 *   <li>부채 소스가 <b>연결됐고 수집 결과 부채가 0건</b> → 확인했고 없다.
 *       {@code debt_balance} 는 <b>0</b> 이다</li>
 * </ul>
 *
 * 그래서 {@code loan_account} 행 수만 보지 않고 {@code data_source} 에 {@code LOAN} 소스가
 * 있는지를 함께 본다. 행이 없는 것만으로는 위 둘이 구분되지 않는다.
 *
 * <p>{@code DISCONNECTED} 소스는 근거로 치지 않는다. 사용자가 끊은 소스의 마지막 값을
 * 현재 부채로 계속 보고하면 갚았는지 여부를 알 수 없는 숫자가 남는다.
 */
@Component
public class DebtBalanceReader {

	/**
	 * 부채 소스가 연결돼 있는가.
	 *
	 * <p>{@code loan_account} 행이 아니라 {@code data_source} 를 본다 — 연결했는데 아직
	 * 수집 전이거나 부채가 0건인 경우를 "모른다" 와 갈라야 한다.
	 *
	 * <p>매장 조건을 걸지 않는다. {@code data_source.store_id} 는 소스의 귀속이고
	 * 부채의 귀속이 아니다. 부채 자체는 {@code loan_account.store_id} 가 NULL(사업자 공용)
	 * 이므로 매장 Twin 도 사업장의 부채 소스를 근거로 본다.
	 */
	private static final String SOURCE_SQL = """
			SELECT EXISTS (
			  SELECT 1 FROM financial.data_source d
			   WHERE d.business_id = :businessId
			     AND d.source_type = 'LOAN'
			     AND d.connection_status <> 'DISCONNECTED')
			""";

	/**
	 * 부채 한 건씩.
	 *
	 * <p>{@code store_id} 조건이 현금 쪽과 다르다. {@link CashBalanceReader} 는 매장 계좌와
	 * 공용 계좌를 갈라 보는데, 대출은 <b>적재 시점에 언제나 NULL(사업자 공용)</b> 이라
	 * (BE-006 임의 기본값 — 매장 귀속을 정한 문서가 없다) 가를 축이 없다. 같은 조건을 써 두면
	 * 나중에 매장 귀속이 생겼을 때 조용히 잘못 걸러진다.
	 *
	 * <p><b>매장이 둘 이상이면 공용 부채가 중복 계상된다.</b> 각 매장 Twin 이 같은 부채를
	 * 세기 때문이다. 현금 쪽 공용 계좌와 같은 한계이고 배분 규칙이 계약에 없어 만들지 않는다.
	 */
	private static final String LOAN_SQL = """
			SELECT l.loan_account_id, l.external_loan_id, l.product_name,
			       l.outstanding_balance, l.interest_rate, l.repayment_amount,
			       l.repayment_day, l.next_repayment_at, l.repayment_type, l.maturity_at
			  FROM financial.loan_account l
			  JOIN financial.data_source d ON d.data_source_id = l.data_source_id
			 WHERE l.business_id = :businessId
			   AND l.is_current
			   AND d.connection_status <> 'DISCONNECTED'
			 ORDER BY l.loan_account_id
			""";

	private final JdbcClient jdbcClient;
	private final ObjectMapper json;

	public DebtBalanceReader(JdbcClient jdbcClient, ObjectMapper json) {
		this.jdbcClient = jdbcClient;
		this.json = json;
	}

	/**
	 * 합계의 근거가 되는 부채 한 건.
	 *
	 * <p>계좌번호 원문을 담지 않는다. {@code externalLoanId} 는 {@code AccountTokens} 가
	 * 만든 결정적 토큰이다 (NFR-006).
	 *
	 * <p>{@code rateType}·{@code remainingMonths}·{@code prepaymentFeeRate} 는 여기 없다 —
	 * 제공자가 주지 않아 적재 자체가 되지 않는다.
	 */
	public record LoanBalance(long loanAccountId, String externalLoanId, String productName,
			long outstandingBalance, BigDecimal interestRate, Long repaymentAmount,
			Integer repaymentDay, Instant nextRepaymentAt, String repaymentType,
			Instant maturityAt) {}

	/**
	 * 부채 합계와 그 구성 내역.
	 *
	 * <h2>합계와 내역이 어긋날 수 없다</h2>
	 * {@code total} 은 {@code loans} 의 단순 합이고 {@code snapshot} 은 그 <b>같은 목록</b>을
	 * 직렬화한 것이다. 따로 조회하지 않으므로
	 * {@code debt_balance} 와 {@code debt_snapshot} 이 다른 값에서 나올 수 없다.
	 * 현금에서 FR-DATA-019 가 요구한 것과 같은 구조다.
	 *
	 * @param total 원 단위 정수 합. <b>{@code null} 이면 "모른다"</b> 이고 0 과 다르다
	 * @param loans 근거 목록. {@code total} 이 {@code null} 이면 비어 있다
	 * @param snapshot {@code financial_twin_version.debt_snapshot} 에 넣을 JSON.
	 *     {@code total} 이 {@code null} 이면 {@code null} 이다 — 근거가 없으면 스냅샷도 없다
	 */
	public record Debt(Long total, List<LoanBalance> loans, String snapshot) {

		public Debt {
			loans = List.copyOf(loans);
		}

		/** 부채 소스가 없어 근거가 없는 상태. {@code debt_balance} 를 NULL 로 둔다. */
		public static Debt unknown() {
			return new Debt(null, List.of(), null);
		}

		/** 근거가 있는가. 거짓이면 {@code limitations} 가 사유를 말해야 한다. */
		public boolean known() {
			return total != null;
		}
	}

	public Debt read(TwinScope scope) {
		Boolean connected = jdbcClient.sql(SOURCE_SQL)
				.param("businessId", scope.businessId())
				.query(Boolean.class)
				.single();
		if (!Boolean.TRUE.equals(connected)) {
			return Debt.unknown();
		}

		List<LoanBalance> loans = jdbcClient.sql(LOAN_SQL)
				.param("businessId", scope.businessId())
				.query((rs, rowNum) -> new LoanBalance(
						rs.getLong("loan_account_id"),
						rs.getString("external_loan_id"),
						rs.getString("product_name"),
						rs.getLong("outstanding_balance"),
						rs.getBigDecimal("interest_rate"),
						(Long) rs.getObject("repayment_amount"),
						(Integer) rs.getObject("repayment_day"),
						instantOf(rs.getObject("next_repayment_at", java.time.OffsetDateTime.class)),
						rs.getString("repayment_type"),
						instantOf(rs.getObject("maturity_at", java.time.OffsetDateTime.class))))
				.list();

		long total = 0L;
		for (LoanBalance loan : loans) {
			// 원 단위 정수 합. BigDecimal·double 을 거치지 않는다 (G2 · FR-NORM-003).
			total += loan.outstandingBalance();
		}
		// 소스는 있는데 부채가 0건이면 0 이다 — "확인했고 없다" 라서 NULL 과 뜻이 다르다.
		// 스냅샷은 합계와 같은 목록에서 만든다. 둘이 다른 조회에서 나오면 어긋날 수 있다.
		return new Debt(total, loans, json.writeValueAsString(loans));
	}

	private static Instant instantOf(java.time.OffsetDateTime value) {
		return value == null ? null : value.toInstant();
	}
}
