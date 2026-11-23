package com.ssafy.apseogage.auth.auth.application;

import java.time.Instant;

/**
 * PortOne V2 본인인증 결과를 서버에서 조회한다 (AUTH-09 · FR-AUTH-007).
 *
 * <p><b>Client 가 보낸 결과를 믿지 않기 위해 존재한다.</b> 브라우저는 무엇이든 보낼 수
 * 있으므로 "인증됐다"는 말은 PortOne 에게 직접 들어야 한다.
 */
public interface PortOneClient {

	/**
	 * @param identityVerificationId 우리가 발급해 SDK 에 넘긴 식별자
	 * @throws com.ssafy.apseogage.auth.common.error.BusinessException
	 *     장애·타임아웃·미설정이면 {@code PORTONE_UNAVAILABLE}
	 */
	Verification fetch(String identityVerificationId);

	/** SDK 호출에 필요한 상점 정보. 설정이 없으면 {@code PORTONE_UNAVAILABLE} 이다. */
	StoreChannel storeChannel();

	/**
	 * 조회 결과.
	 *
	 * <p>{@code ci} 는 <b>원문</b>이다. 서비스가 즉시
	 * {@link com.ssafy.apseogage.auth.auth.domain.ProtectedCi} 로 바꾸고 그 뒤로는
	 * 어디에도 남기지 않는다 (NFR-032).
	 *
	 * @param verified PortOne 이 {@code VERIFIED} 라고 답했는가
	 * @param completed 사용자가 인증 절차를 마쳤는가. {@code false} 면 아직 {@code READY} 다
	 * @param ci 인증된 사람의 CI. {@code verified} 가 아니면 {@code null}
	 * @param verifiedAt 인증 완료 시각. 없으면 {@code null}
	 */
	record Verification(boolean verified, boolean completed, String ci, Instant verifiedAt) {

		public static Verification pending() {
			return new Verification(false, false, null, null);
		}

		/** 실패·취소·만료, 그리고 <b>우리가 모르는 상태</b>. 모르는 값은 성공이 아니다. */
		public static Verification failed() {
			return new Verification(false, true, null, null);
		}

		public static Verification verified(String ci, Instant verifiedAt) {
			return new Verification(true, true, ci, verifiedAt);
		}

		/** CI 가 로그·예외에 섞여 나가지 않게 막는다. */
		@Override
		public String toString() {
			return "Verification[verified=" + verified + ", completed=" + completed + ", ci=***]";
		}
	}

	/** @param storeId PortOne 상점 ID @param channelKey 본인인증 채널 키 */
	record StoreChannel(String storeId, String channelKey) {
	}
}
