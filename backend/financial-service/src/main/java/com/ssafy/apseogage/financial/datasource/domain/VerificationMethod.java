package com.ssafy.apseogage.financial.datasource.domain;

/**
 * {@code financial.account_verification.verification_method} (FR-DATA-024).
 *
 * <h2>계약과 DDL 주석의 enum 이 서로 다르다</h2>
 * <pre>
 *   ds.md DS-07  verificationMethod : ONE_WON | PROVIDER_AUTH
 *   DDL 주석                        : ONE_WON / OPEN_BANKING / PROVIDER_CONSENT
 * </pre>
 * 겹치는 값은 {@code ONE_WON} 하나뿐이고, 나머지 셋은 <b>어느 쪽도 구현 대상이 아니다.</b>
 * 오픈뱅킹도 제공자 동의 흐름도 이번 범위에 없다.
 *
 * <p>그래서 <b>불일치를 지금 해소하지 않는다.</b> 어느 이름이 맞는지 정하려면 그 흐름을
 * 실제로 만들 때의 사정이 필요한데, 지금 고르면 근거 없이 한쪽을 지우는 것이 된다.
 * 대신 <b>구현한 값만 여기 둔다</b> — 값이 하나면 어긋날 자리가 없다.
 *
 * <p>DDL 에 {@code CHECK} 제약이 없어 DB 는 아무 문자열이나 받는다. 즉 이 enum 이
 * 유일한 방어선이다. 새 방식을 더할 때 {@code ds.md} 와 DDL 주석 중 무엇을 정본으로
 * 삼을지 먼저 정하고, 그 결정을 여기 적는다.
 */
public enum VerificationMethod {

	/**
	 * 1원 입금 + 입금자명 인증코드.
	 *
	 * <p>코드는 제공자가 만들어 <b>사용자 거래내역에만</b> 적는다. 우리는 값을 모르고,
	 * 알면 소유 확인의 의미가 사라진다. 그래서
	 * {@code account_verification.verification_code_hash} 는 이 방식에서 언제나 NULL 이다.
	 */
	ONE_WON
}
