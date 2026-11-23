package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.integration.domain.AccountRef;
import com.ssafy.apseogage.financial.integration.domain.AccountType;

/**
 * 제공자 목록에서 찾아낸 계좌 1건 — DS-06·DS-07·DS-08 이 공유한다.
 *
 * <p>{@code NormalizedAccount} 를 그대로 쓰지 않는 이유는 {@code accountIdentityHash} 때문이다.
 * 그 값은 <b>우리 규칙</b>이지 제공자가 준 것이 아니라서 정규화 DTO 에 넣을 자리가 아니고,
 * 그렇다고 쓰는 쪽마다 다시 계산하게 두면 언젠가 한 곳이 다른 규칙으로 센다.
 *
 * <p>{@code account} 안에는 계좌번호 원문이 들어 있다 ({@code SecretText}).
 * <b>이 타입을 응답으로 내보내지 않는다</b> — 화면에 나가는 것은
 * {@code ConnectableAccountView} 처럼 마스킹만 담은 별도 타입이다 (NFR-006).
 *
 * @param accountIdentityHash {@code AccountIdentity.of(provider, bankCode, externalAccountId)}
 */
public record ResolvedProviderAccount(
		AccountRef account,
		String bankCode,
		String bankName,
		AccountType accountType,
		long currentBalance,
		String accountIdentityHash) {
}
