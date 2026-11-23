package com.ssafy.apseogage.financial.datasource.domain;

/**
 * {@link SourceDisplayName} 유도에 쓰는 원본 값들.
 *
 * <p>전부 {@code null} 일 수 있다 — 제공자가 주지 않은 값을 임의로 만들지 않기
 * 때문이다 (FR-DATA-006). 그래서 {@link SourceDisplayName} 은 fallback 을 반드시 갖는다.
 *
 * <p>파라미터를 record 로 묶은 이유는 유형마다 보는 필드가 달라서다. 메서드 인자로
 * 다섯 개를 늘어놓으면 호출부에서 순서가 뒤바뀌어도 컴파일이 통과한다 —
 * 전부 {@code String} 이기 때문이다.
 *
 * @param accountAlias {@code financial_account.account_alias}. 사용자가 붙인 이름이라 가장 우선한다
 * @param bankName {@code financial_account.bank_name}
 * @param loanProductName {@code loan_account.product_name}
 * @param externalMerchantName {@code data_source.external_merchant_name}. provider 가 알려준 가맹점명
 */
public record SourceNaming(
		String accountAlias,
		String bankName,
		String loanProductName,
		String externalMerchantName) {

	/** 유도할 원본이 하나도 없는 경우. 테스트와 정산 소스에서 쓴다. */
	public static SourceNaming empty() {
		return new SourceNaming(null, null, null, null);
	}

	public static SourceNaming ofBankAccount(String accountAlias, String bankName) {
		return new SourceNaming(accountAlias, bankName, null, null);
	}

	public static SourceNaming ofLoan(String loanProductName) {
		return new SourceNaming(null, null, loanProductName, null);
	}

	public static SourceNaming ofMerchant(String externalMerchantName) {
		return new SourceNaming(null, null, null, externalMerchantName);
	}
}
