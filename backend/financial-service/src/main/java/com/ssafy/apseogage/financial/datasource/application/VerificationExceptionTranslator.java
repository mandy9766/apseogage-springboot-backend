package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 제공자 실패 → DS-07·DS-08 의 공개 오류 코드.
 *
 * <h2>왜 {@link IntegrationExceptionTranslator} 를 쓰지 않는가 — 같은 상황에 다른 코드다</h2>
 * 그쪽은 <b>DS-02·DS-04 문맥</b>이다. 거기서 "소유 확인 값 불일치" 는 이미 끝난 검증을
 * 연결에 쓰려 할 때의 이야기라 {@code BANK_ACCOUNT_NOT_VERIFIED}("먼저 확인을 완료하세요")
 * 가 맞다. 여기서는 <b>확인을 진행하는 중</b>이므로 같은 안내가 말이 안 된다 —
 * 사용자는 이미 확인 화면에 있다.
 *
 * <table>
 *   <caption>같은 {@link IntegrationErrorType} 의 서로 다른 번역</caption>
 *   <tr><th></th><th>DS-02 · DS-04</th><th>DS-07 · DS-08 (여기)</th></tr>
 *   <tr><td>{@code VERIFICATION_MISMATCH}</td>
 *       <td>{@code BANK_ACCOUNT_NOT_VERIFIED} (422)</td>
 *       <td>{@code BANK_ACCOUNT_VERIFICATION_FAILED} (422)</td></tr>
 *   <tr><td>{@code VERIFICATION_NOT_FOUND}</td>
 *       <td>{@code DATA_SOURCE_NOT_FOUND} (404)</td>
 *       <td>{@code RESOURCE_NOT_FOUND} (404)</td></tr>
 * </table>
 *
 * <p>상태 코드는 같고 {@code code} 만 다르다. 그런데 <b>클라이언트는 {@code code} 로
 * 분기한다</b> — 상태 코드가 같다고 합치면 화면이 "확인 화면으로 이동" 과 "남은 횟수 안내"
 * 를 구분할 수 없다. {@code ds.md} 가 두 API 에 다른 코드를 정의한 이유가 그것이다.
 *
 * <h2>새 유형이 생기면 조용히 500 이 되지 않는다</h2>
 * {@code switch} 를 <b>식</b>으로 쓰고 {@code default} 를 두지 않았다.
 * {@link IntegrationErrorType} 에 상수가 추가되면 <b>여기서 컴파일이 깨진다.</b>
 * {@code IntegrationExceptionTranslator} 와 같은 장치이며, 두 곳 모두 깨져야
 * "두 문맥에서 각각 어떻게 답할지" 를 그때 정하게 된다.
 */
public final class VerificationExceptionTranslator {

	private static final Logger log = LoggerFactory.getLogger(VerificationExceptionTranslator.class);

	private VerificationExceptionTranslator() {
	}

	public static BusinessException translate(IntegrationException e) {
		ErrorCode code = codeOf(e.type());

		// 제공자 원본 코드(A1086, A1087 …)는 로그에만 남긴다. 응답에 실으면 제공자를
		// 바꿀 때 그 값으로 분기해 둔 화면이 깨진다.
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

	static ErrorCode codeOf(IntegrationErrorType type) {
		return switch (type) {

			// 제공자 쪽 만료. 우리 expires_at 이 더 짧아 보통 먼저 걸리지만,
			// 시계가 어긋나거나 제공자 정책이 바뀌면 여기로 온다 (A1087).
			case VERIFICATION_EXPIRED -> ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED;

			// 인증값 불일치 (A1088, A1090). DS-02·04 와 갈리는 지점이다.
			case VERIFICATION_MISMATCH -> ErrorCode.BANK_ACCOUNT_VERIFICATION_FAILED;

			// 제공자에 발급 기록이 없다 (A1086). 우리 행은 있는데 제공자 쪽이 없으면
			// 확인을 끝낼 방법이 없다. 존재를 숨기는 404 다 (규약 §2).
			case VERIFICATION_NOT_FOUND -> ErrorCode.RESOURCE_NOT_FOUND;

			// 자격증명이 죽었다. 재시도해도 소용없고 재연결이 필요하다.
			case CREDENTIAL_INVALID -> ErrorCode.EXTERNAL_AUTH_FAILED;

			// 제공자가 일시적으로 응답하지 못한다. 기존 데이터는 그대로 둔다.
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
