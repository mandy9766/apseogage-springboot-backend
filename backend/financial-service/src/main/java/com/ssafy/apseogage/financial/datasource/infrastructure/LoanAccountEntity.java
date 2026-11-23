package com.ssafy.apseogage.financial.datasource.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * {@code financial.loan_account} 한 행 — 대출 소스의 표시명과 외부 식별자.
 *
 * <h2>컬럼을 일부만 매핑한다</h2>
 * BE-003 은 이 테이블에 <b>쓰지 않는다.</b> 대출 상세(이자율·상환일·잔액 추이)는 수집과
 * BE-006 의 몫이고, 여기서 필요한 것은 두 가지뿐이다.
 * <ul>
 *   <li>{@code product_name} — DS-01·DS-03 의 {@code displayName}</li>
 *   <li>{@code external_loan_id} — DS-04 11·12단계의 "같은 대출인가" 판정</li>
 * </ul>
 * {@code ddl-auto: validate} 는 <b>매핑한 컬럼이 실제로 있는지</b>만 본다. 매핑하지 않은
 * 컬럼은 문제가 되지 않고, 우리가 INSERT 하지 않으므로 NOT NULL 도 걸리지 않는다.
 *
 * <p>필요 없는 컬럼까지 매핑하면 BE-006 이 그 필드의 의미를 정할 때 이미 굳어 있는
 * 매핑과 싸우게 된다. {@code outstanding_balance} 는 마이너스통장에서 한도가 아니라
 * 사용액이라는 해석이 붙는데(field-mapping §5.2), 그 판단은 BE-006 이 한다.
 */
@Entity
@Table(name = "loan_account")
public class LoanAccountEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "loan_account_id", nullable = false)
	private Long loanAccountId;

	@Column(name = "business_id", nullable = false)
	private long businessId;

	@Column(name = "data_source_id", nullable = false)
	private long dataSourceId;

	/** provider 의 불변 외부 식별자. DS-04 가 동일 자원인지 이 값으로 본다. */
	@Column(name = "external_loan_id", length = 255)
	private String externalLoanId;

	@Column(name = "product_name", length = 100)
	private String productName;

	@Column(name = "last_synced_at")
	private Instant lastSyncedAt;

	protected LoanAccountEntity() {
	}

	public Long loanAccountId() {
		return loanAccountId;
	}

	public long businessId() {
		return businessId;
	}

	public long dataSourceId() {
		return dataSourceId;
	}

	public String externalLoanId() {
		return externalLoanId;
	}

	public String productName() {
		return productName;
	}

	public Instant lastSyncedAt() {
		return lastSyncedAt;
	}
}
