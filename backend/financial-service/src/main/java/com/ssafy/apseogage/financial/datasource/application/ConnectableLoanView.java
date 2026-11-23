package com.ssafy.apseogage.financial.datasource.application;

/**
 * DS-06 {@code loanAccounts[]} 한 건 — 시드 라우팅 사업장만 채운다.
 *
 * @param loanId 제공자 외부 식별자. 우리 public_id 가 아니다
 * @param outstandingBalance 원 단위 정수
 * @param connected 이 사업장에 끊기지 않은 LOAN 소스가 이미 있는가. DS-02 중복 연결을 막는 근거다
 */
public record ConnectableLoanView(String loanId, String productName, long outstandingBalance, boolean connected) {
}
