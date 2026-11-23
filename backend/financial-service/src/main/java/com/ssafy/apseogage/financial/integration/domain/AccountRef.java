package com.ssafy.apseogage.financial.integration.domain;

/**
 * 조회 대상 계좌를 가리킨다.
 *
 * <p>DB 에 남는 것은 {@code externalAccountId}(결정적 토큰)와 마스킹 값뿐이고,
 * {@code accountNumber} 원문은 외부 요청을 조립할 때만 쓴다 (NFR-006).
 *
 * @param externalAccountId {@code financial_account.external_account_id} 에 저장할 결정적 토큰
 * @param accountNumberMasked {@code financial_account.account_number_masked}
 * @param accountNumber 제공자 호출용 원문. 로그·덤프에 나가지 않는다
 */
public record AccountRef(String externalAccountId, String accountNumberMasked, SecretText accountNumber) {
}
