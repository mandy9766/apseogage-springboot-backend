package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.integration.domain.AccountType;

/**
 * DS-06 {@code accounts[]} 한 건.
 *
 * @param accountId 제공자 외부 식별자 (결정적 토큰). 우리 public_id 가 아니다
 * @param accountNumberMasked <b>마스킹 값만.</b> 원문은 이 타입에 담기지 않는다 (NFR-006)
 * @param balance 원 단위 정수
 * @param connected 이미 연결된 계좌인가. DS-02 가 409 를 낼 대상이다
 */
public record ConnectableAccountView(
		String accountId,
		String bankName,
		String accountNumberMasked,
		AccountType accountType,
		long balance,
		boolean connected) {
}
