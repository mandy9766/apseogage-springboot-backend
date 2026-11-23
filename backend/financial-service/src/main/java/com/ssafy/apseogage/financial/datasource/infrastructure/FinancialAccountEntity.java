package com.ssafy.apseogage.financial.datasource.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;

/**
 * {@code financial.financial_account} 한 행 — 계좌 소스의 잔액·마스킹 계좌번호.
 *
 * <h2>계좌번호 원문 필드를 만들지 않는다</h2>
 * 이 테이블에는 {@code account_number_masked} 만 있고 원문 컬럼이 없다 (NFR-006).
 * 원문은 외부 요청을 조립하는 순간에만 {@code AccountRef.accountNumber}({@code SecretText})
 * 로 존재하고 <b>영속 계층에 내려오지 않는다.</b> 여기에 필드를 하나 만들면 그 값이
 * 로그·덤프·에러 메시지로 새는 경로가 동시에 열린다.
 *
 * <h2>한 소스에 한 행</h2>
 * DDL 의 유니크는 {@code (data_source_id, external_account_id)} 라 스키마상으로는 N행이
 * 가능하다. 그러나 DS-02 가 <b>검증 1건당 소스 1개</b>를 만들므로 계좌 소스는 1:1 이고,
 * DS-01·DS-03 의 {@code currentBalance}·{@code accountNumberMasked} 가 단수인 것이
 * 그 전제 위에 있다. 이 불변조건은 조회 계층이 테스트로 지킨다.
 */
@Entity
@Table(name = "financial_account")
public class FinancialAccountEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "financial_account_id", nullable = false)
	private Long financialAccountId;

	@Column(name = "business_id", nullable = false)
	private long businessId;

	@Column(name = "data_source_id", nullable = false)
	private long dataSourceId;

	@Column(name = "store_id")
	private Long storeId;

	/** 제공자가 준 결정적 토큰. 계좌번호 원문이 아니다. */
	@Column(name = "external_account_id", length = 255)
	private String externalAccountId;

	@Column(name = "bank_code", length = 50)
	private String bankCode;

	@Column(name = "bank_name", length = 100)
	private String bankName;

	/** 마스킹된 계좌번호. 응답에 나가는 유일한 계좌 표기다. */
	@Column(name = "account_number_masked", length = 100)
	private String accountNumberMasked;

	@Column(name = "account_type", length = 30)
	private String accountType;

	/** 원 단위 정수 (FR-NORM-003). 부동소수를 거치지 않는다. */
	@Column(name = "current_balance", nullable = false)
	private long currentBalance;

	@Column(name = "is_primary", nullable = false)
	private boolean primaryAccount;

	/** 사용자가 붙인 별칭. {@code SourceDisplayName} 이 가장 먼저 본다. */
	@Column(name = "account_alias", length = 100)
	private String accountAlias;

	@Column(name = "verification_status", nullable = false, length = 20)
	private String verificationStatus;

	@Column(name = "activated_at")
	private Instant activatedAt;

	/**
	 * 제공자가 준 계좌 개설일 (BE-005 · V20 · FR-DATA-002).
	 *
	 * <p>{@code ds.md} 의 {@code collectionGaps[NO_SOURCE_DATA]} 판정 근거다 — 이 날 이전
	 * 구간은 제공자가 주지 않은 것이 아니라 계좌가 없던 것이다.
	 *
	 * <p>V20 이전에 만들어진 행은 {@code null} 이고 backfill 하지 않는다. 다음 수집이
	 * {@code null} 인 행에만 채운다 ({@code FinancialAccountCollectionRepository.recordOpenedAt}).
	 */
	@Column(name = "opened_at")
	private LocalDate openedAt;

	@Column(name = "last_synced_at")
	private Instant lastSyncedAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected FinancialAccountEntity() {
	}

	public Long financialAccountId() {
		return financialAccountId;
	}

	public long businessId() {
		return businessId;
	}

	public long dataSourceId() {
		return dataSourceId;
	}

	public String externalAccountId() {
		return externalAccountId;
	}

	public String bankName() {
		return bankName;
	}

	public String accountNumberMasked() {
		return accountNumberMasked;
	}

	public String accountType() {
		return accountType;
	}

	public long currentBalance() {
		return currentBalance;
	}

	public String accountAlias() {
		return accountAlias;
	}

	public String verificationStatus() {
		return verificationStatus;
	}

	/** 계좌 개설일. V20 이전 행과 제공자가 주지 않은 계좌는 {@code null} 이다. */
	public LocalDate openedAt() {
		return openedAt;
	}

	public Instant lastSyncedAt() {
		return lastSyncedAt;
	}
}
