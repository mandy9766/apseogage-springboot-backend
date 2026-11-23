package com.ssafy.apseogage.financial.datasource.domain;

import com.ssafy.apseogage.financial.integration.domain.ProviderCode;

/**
 * {@link ReconnectDecision} 이 판정하는 데 필요한 사실 전부 (DS-04).
 *
 * <p>전부 <b>이미 조회된 사실</b>이다. 판정 함수가 스스로 DB 를 읽지 않게 하려고
 * 이렇게 묶었다 — 읽으면 순수 함수가 아니게 되고, 13단계 순서를 테스트로 고정할 수 없다.
 *
 * <p>제공자 호출 결과({@code 401}·{@code 502})는 여기 없다. 그것은 판정을 통과한 뒤에
 * 일어나는 일이라 application 계층이 {@code IntegrationException} 을 번역한다
 * ({@link ReconnectDecision} 클래스 주석의 13단계 참조).
 *
 * @param sourceVisible 그 {@code dataSourceId} 가 존재하고 <b>같은 businessId</b> 소유인가.
 *        타 사업장 자원은 존재하지 않는 것과 구분하지 않는다 (규약 §2)
 * @param kind 기존 소스 유형
 * @param status 기존 연결 상태
 * @param sourceProvider 기존 {@code data_source.provider}
 * @param sourceAdapter 기존 소스에서 유도한 노출 모드
 * @param sourceAccountIdentityHash 기존 소스가 소비한 검증행의 계좌 fingerprint. 계좌 소스만
 * @param sourceExternalLoanId {@code loan_account.external_loan_id}. 대출 소스만
 * @param ownershipVerificationIdPresent 요청이 소유 확인 ID 를 보냈는가
 * @param authorizationCodePresent 요청이 인가 코드를 보냈는가
 * @param requestedAdapter 요청이 보낸 {@code adapterMode}. 생략이면 {@code null}
 * @param verification 소유 확인 ID 로 찾은 검증행. 없거나 남의 것이면 {@code null}
 * @param exchangedExternalLoanId 인가 코드 교환 결과의 외부 대출 식별자. 대출 경로만
 */
public record ReconnectContext(
		boolean sourceVisible,
		SourceKind kind,
		ConnectionStatus status,
		ProviderCode sourceProvider,
		AdapterExposure sourceAdapter,
		String sourceAccountIdentityHash,
		String sourceExternalLoanId,
		boolean ownershipVerificationIdPresent,
		boolean authorizationCodePresent,
		AdapterExposure requestedAdapter,
		Verification verification,
		String exchangedExternalLoanId) {

	/**
	 * 소유 확인 ID 로 찾은 검증행.
	 *
	 * <p><b>여기 값이 있다는 것 자체가 "같은 businessId·같은 userId 소유" 를 뜻한다.</b>
	 * 남의 것이면 조회 단계에서 {@code null} 로 만들어 넘긴다 — 판정 함수가 소유자
	 * 비교를 또 하게 두면 그 비교를 빠뜨린 호출이 조용히 남의 검증을 쓴다.
	 *
	 * @param state 검증 상태
	 * @param expired 만료됐는가. {@code now >= expires_at}. 시각 비교는 호출부가 한다
	 * @param used 이미 소비됐는가. {@code used_at IS NOT NULL}
	 * @param provider 검증행의 provider
	 * @param accountIdentityHash 검증행의 계좌 fingerprint
	 */
	public record Verification(
			VerificationState state,
			boolean expired,
			boolean used,
			ProviderCode provider,
			String accountIdentityHash) {
	}

	/** 검증행을 찾지 못했거나 타 사업장·타 사용자 것인가. */
	public boolean verificationMissing() {
		return verification == null;
	}
}
