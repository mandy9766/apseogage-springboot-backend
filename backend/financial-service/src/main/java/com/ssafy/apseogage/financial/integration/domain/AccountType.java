package com.ssafy.apseogage.financial.integration.domain;

/**
 * {@code financial_account.account_type} (DDL 주석: CHECKING / SAVINGS / SETTLEMENT).
 *
 * <p>부채 계정은 여기 없다. 대출·마이너스통장은 {@code loan_account} 로 간다 (FR-DATA-020).
 */
public enum AccountType {
	CHECKING,
	SAVINGS,
	SETTLEMENT
}
