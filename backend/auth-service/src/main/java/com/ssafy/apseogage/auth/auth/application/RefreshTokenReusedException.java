package com.ssafy.apseogage.auth.auth.application;

import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;

/**
 * 이미 rotation 으로 교체된 Refresh Token 이 <b>다시</b> 왔다 (AUTH-05).
 *
 * <p>같은 토큰을 두 클라이언트가 들고 있었다는 뜻이다 — 하나는 정상 사용자, 하나는 탈취자.
 * 누가 먼저 썼는지 알 수 없으므로 그 사용자의 세션을 <b>전부</b> 끊는다 (FR-AUTH-003).
 *
 * <p>별도 타입인 이유는 트랜잭션이다. {@link SessionService#rotate} 는 세션을 끊은 <b>뒤</b>
 * 이 예외를 던지는데, 일반 {@link BusinessException} 처럼 롤백되면 끊은 것이 무효가 된다.
 * {@code @Transactional(noRollbackFor = RefreshTokenReusedException.class)} 가 이것만 커밋한다.
 *
 * <p>응답 코드는 기존과 같은 {@link ErrorCode#REFRESH_TOKEN_INVALID} 다 — 탈취 여부를
 * 클라이언트에 알려주지 않는다. 구분하면 공격자가 "감지됐는지"를 알 수 있다.
 */
public class RefreshTokenReusedException extends BusinessException {

	public RefreshTokenReusedException() {
		super(ErrorCode.REFRESH_TOKEN_INVALID);
	}
}
