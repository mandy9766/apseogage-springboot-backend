package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;

/**
 * 사업장별 제공자 자격증명을 공급한다.
 *
 * <p>{@code FinancialAccountPort} 의 모든 메서드가 {@link ProviderCredential} 을 받으므로,
 * OI-005 의 선택이 바뀌어도 <b>바뀌는 것은 이 구현 하나</b>다. 포트 시그니처도,
 * 호출부도 그대로다.
 */
public interface ProviderCredentialResolver {

	default void requireBoundSource(long businessId, String reference) {
		throw new com.ssafy.apseogage.financial.common.error.BusinessException(
			com.ssafy.apseogage.financial.common.error.ErrorCode.EXTERNAL_AUTH_FAILED);
	}

	ProviderCredential resolve(long businessId, ProviderCode provider);
}
