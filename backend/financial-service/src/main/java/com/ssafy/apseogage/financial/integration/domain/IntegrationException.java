package com.ssafy.apseogage.financial.integration.domain;

/**
 * 외부 연동 실패.
 *
 * <p>메시지에 계좌번호 원문·apiKey·userKey 를 넣지 않는다. 이 예외는 로그와
 * {@code data_source.last_error_message} 로 그대로 흘러간다 (field-mapping §4).
 */
public class IntegrationException extends RuntimeException {

	private final IntegrationErrorType type;
	private final ProviderCode provider;
	private final String providerCode;

	public IntegrationException(IntegrationErrorType type, ProviderCode provider, String providerCode, String message) {
		this(type, provider, providerCode, message, null);
	}

	public IntegrationException(IntegrationErrorType type, ProviderCode provider, String providerCode, String message,
			Throwable cause) {
		super(message, cause);
		this.type = type;
		this.provider = provider;
		this.providerCode = providerCode;
	}

	public IntegrationErrorType type() {
		return type;
	}

	public ProviderCode provider() {
		return provider;
	}

	/** 제공자가 준 원본 코드 (예: {@code H1007}). 없으면 null. */
	public String providerCode() {
		return providerCode;
	}

	/** 채번을 다시 해서 재시도할 수 있는 실패인가. */
	public boolean retryableWithNewTransactionNo() {
		return type == IntegrationErrorType.DUPLICATE_TRANSACTION_NO;
	}
}
