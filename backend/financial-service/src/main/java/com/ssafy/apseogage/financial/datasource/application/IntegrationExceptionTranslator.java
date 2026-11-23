package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 제공자 실패({@link IntegrationException})를 공개 오류 코드로 바꾼다 — DS-04 의 13단계.
 *
 * <p>{@link IntegrationErrorType} 을 그대로 위로 올리지 않는 이유는 그 enum 이
 * <b>제공자 사정</b>을 표현하기 때문이다. 화면은 "무엇을 해야 하는가" 로 분기해야 한다.
 *
 * <h2>새 유형이 생기면 조용히 500 이 되지 않는다</h2>
 * {@code switch} 를 <b>식(expression)</b>으로 쓰고 {@code default} 를 두지 않았다.
 * {@link IntegrationErrorType} 에 상수가 하나 추가되면 <b>여기서 컴파일이 깨진다</b> —
 * 잊고 지나갈 수 없다. {@code default -> INTERNAL_ERROR} 를 두면 그 순간 새 유형이
 * 전부 {@code 500} 으로 조용히 떨어진다.
 *
 * <p>{@code IntegrationExceptionTranslatorTest} 가 enum 전체를 순회해 한 번 더 확인한다.
 */
public final class IntegrationExceptionTranslator {

	private static final Logger log = LoggerFactory.getLogger(IntegrationExceptionTranslator.class);

	private IntegrationExceptionTranslator() {
	}

	/** 제공자 실패를 그대로 던질 수 있는 업무 예외로 바꾼다. */
	public static BusinessException translate(IntegrationException e) {
		ErrorCode code = codeOf(e.type());

		// 제공자 원본 코드(H1007, A1087 …)는 로그에만 남긴다. 응답에 실으면
		// 제공자를 바꿀 때 그 값으로 분기해 둔 화면이 깨진다.
		if (code.status().is5xxServerError()) {
			log.error("제공자 실패를 {} 로 번역했다. type={} provider={} providerCode={}",
					code, e.type(), e.provider(), e.providerCode(), e);
		}
		else {
			log.info("제공자 실패를 {} 로 번역했다. type={} provider={} providerCode={}",
					code, e.type(), e.provider(), e.providerCode());
		}
		return new BusinessException(code);
	}

	/**
	 * §6-2 변환표.
	 *
	 * <p>{@code default} 를 두지 않는다 — 위 클래스 주석 참조.
	 */
	static ErrorCode codeOf(IntegrationErrorType type) {
		return switch (type) {

			// 재시도해도 소용없다. 재연결이 필요하다.
			case CREDENTIAL_INVALID -> ErrorCode.EXTERNAL_AUTH_FAILED;

			// 소유 확인 자체의 상태. DS-02·DS-04 는 우리 DB 로 먼저 걸러내지만,
			// 제공자 쪽에서 같은 판정이 늦게 올 수 있다.
			case VERIFICATION_EXPIRED -> ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED;
			case VERIFICATION_MISMATCH -> ErrorCode.BANK_ACCOUNT_NOT_VERIFIED;

			// 제공자에 발급 기록이 없다 = 우리가 가진 ID 가 가리키는 것이 없다.
			// 존재를 숨긴다 (규약 §2).
			case VERIFICATION_NOT_FOUND -> ErrorCode.DATA_SOURCE_NOT_FOUND;

			// 제공자가 일시적으로 응답하지 못한다. 기존 데이터는 그대로 두고
			// Mock·파일 경로를 안내한다.
			case RATE_LIMITED, TRANSPORT, UNKNOWN, DUPLICATE_TRANSACTION_NO ->
					ErrorCode.EXTERNAL_PROVIDER_UNAVAILABLE;

			// 우리가 요청을 잘못 조립했다. 사용자 탓으로 400 을 주지 않는다 —
			// 사용자가 고칠 수 있는 것이 없다.
			case REQUEST_INVALID -> ErrorCode.INTERNAL_ERROR;

			// 오류가 아니라 분기다. SsafyUserKeyProvider 가 흡수해야 하고,
			// 여기까지 왔다면 그 흡수가 빠진 것이므로 우리 버그다.
			case MEMBER_NOT_FOUND, MEMBER_ALREADY_EXISTS -> ErrorCode.INTERNAL_ERROR;
		};
	}
}
