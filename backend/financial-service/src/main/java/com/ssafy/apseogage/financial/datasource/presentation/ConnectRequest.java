package com.ssafy.apseogage.financial.datasource.presentation;

import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import com.ssafy.apseogage.financial.datasource.domain.SourceKind;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import jakarta.validation.constraints.NotNull;

/**
 * DS-02 요청 본문.
 *
 * <h2>enum 으로 받는다</h2>
 * 모르는 값이 오면 Jackson 이 {@code HttpMessageNotReadableException} 을 던지고
 * {@code GlobalExceptionHandler} 가 {@code 400 VALIDATION_ERROR} 로 바꾼다.
 * {@code String} 으로 받아 직접 파싱하면 그 처리를 우리가 또 써야 한다.
 *
 * <h2>{@code authorizationCode} 를 보관하지 않는다</h2>
 * 계약이 <b>"비밀번호·API Key 원문 전달 금지"</b> 를 명시한다. 이 값은 대출 제공자와
 * 교환하는 순간에만 쓰고, {@link #hasAuthorizationCode()} 로 <b>존재 여부만</b> 아래
 * 계층의 command에 넘긴다. 원문은 메모리에서 전체 요청 fingerprint를 계산할 때만 사용하며 저장·로그·응답에 남기지 않는다 (NFR-008).
 *
 * @param type {@code BANK_ACCOUNT} 또는 {@code LOAN}. 그 외는 아래 계층이 {@code 400} 으로 막는다
 * @param adapterMode {@code REAL} 또는 {@code MOCK}. {@code FILE} 은 이 API 가 받지 않는다
 * @param ownershipVerificationId {@code BANK_ACCOUNT} 일 때 필수 ({@code av_} 접두사)
 * @param authorizationCode 대출·{@code REAL} 일 때 필수
 */
public record ConnectRequest(
		@NotNull SourceKind type,
		@NotNull AdapterExposure adapterMode,
		@NotNull ProviderCode provider,
		String ownershipVerificationId,
		String authorizationCode,
		String seedVersion) {

	/** 인가 코드가 왔는가. 값은 넘기지 않는다. */
	public boolean hasAuthorizationCode() {
		return authorizationCode != null && !authorizationCode.isBlank();
	}
}
