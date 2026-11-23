package com.ssafy.apseogage.financial.integration.domain;

/**
 * 제공자 오류를 우리 쪽 처리 분기로 바꾼 것.
 *
 * <p>제공자 코드(H1007, A1087 …)를 그대로 위로 올리면 제공자가 바뀔 때 호출자가 전부 깨진다.
 * 원본 코드는 {@link IntegrationException#providerCode()} 에 남긴다.
 */
public enum IntegrationErrorType {
	/** 자격증명이 유효하지 않다 (H1008, H1009, E4004). 재시도해도 소용없다 — 재연결이 필요하다 */
	CREDENTIAL_INVALID,
	/**
	 * 금융망에 해당 {@code userId} 계정이 없다 (E4003).
	 *
	 * <p>실패가 아니라 <b>분기</b>다 — 계정 생성(§2.2.1)으로 {@code userKey} 를 발급받으면 된다.
	 * 이 값이 없으면 부트스트랩이 "조회가 실패했다" 와 "계정이 아직 없다" 를 구분할 수 없다.
	 */
	MEMBER_NOT_FOUND,
	/** 이미 존재하는 {@code userId} 다 (E4002). 조회로 되돌아가 {@code userKey} 를 가져온다 */
	MEMBER_ALREADY_EXISTS,
	/** 요청 헤더·파라미터가 유효하지 않다 (H1000~H1006, H1010, A1003~A1007) */
	REQUEST_INVALID,
	/** 기관거래고유번호 중복 (H1007). 채번을 다시 해서 재시도한다 */
	DUPLICATE_TRANSACTION_NO,
	/** 소유 확인 만료 (A1087) */
	VERIFICATION_EXPIRED,
	/** 소유 확인 값 불일치 (A1088, A1090) */
	VERIFICATION_MISMATCH,
	/** 소유 확인 발급 기록 없음 (A1086) */
	VERIFICATION_NOT_FOUND,
	/** 호출 제한 초과 */
	RATE_LIMITED,
	/** 네트워크·타임아웃 */
	TRANSPORT,
	/** 그 외 (Q1000 등) */
	UNKNOWN
}
