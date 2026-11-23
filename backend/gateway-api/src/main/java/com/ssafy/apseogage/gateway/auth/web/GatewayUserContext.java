package com.ssafy.apseogage.gateway.auth.web;

import com.ssafy.apseogage.gateway.auth.application.PermissionLookup;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/**
 * 인증된 요청에서 Auth 로 넘길 사용자 문맥을 뽑는다 (공통규약 §13.2).
 *
 * <p>{@link GatewayAuthenticationFilter} 가 남긴 {@code usr_} 공개 ID 로 권한을 조회해
 * <b>내부 숫자 ID</b> 를 얻는다. Gateway 는 DB 가 없어 이 변환을 스스로 못 한다.
 *
 * <p><b>Controller 마다 복사하지 않는다.</b> 한쪽만 {@link #requireInternalUserId} 의
 * {@code null} 검사를 빠뜨리면 {@code X-User-Id} 없이 Auth 로 내려가 계약에 없는
 * {@code 400} 이 난다. 사업장 Ownership 판정처럼 경로마다 다른 규칙은 그 Controller 가 갖고,
 * 모든 인증 경로가 똑같이 하는 이 부분만 여기 모은다.
 */
@Component
public class GatewayUserContext {

	private final PermissionLookup permissionLookup;

	public GatewayUserContext(PermissionLookup permissionLookup) {
		this.permissionLookup = permissionLookup;
	}

	/** 사업장을 지목하지 않는 인증 경로용. 사용자만 확인한다. */
	public long internalUserId(HttpServletRequest request) {
		return requireInternalUserId(permissions(request));
	}

	/** Session revocation is checked by the common authentication filter before permission lookup. */
	public UserPermissions permissions(HttpServletRequest request) {
		Object userId = request.getAttribute(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE);
		if (userId == null) {
			// 인증 필터를 지났다면 반드시 있다. 없으면 배선이 깨진 것이므로 통과시키지 않는다.
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		UserPermissions permissions = permissionLookup.of(userId.toString(), requestId(request));
		return permissions;
	}

	/**
	 * Auth 가 모르는 사용자면 숫자 ID 가 없다.
	 *
	 * <p>JWT 서명은 유효한데 사용자가 사라진 경우다 (탈퇴 후 Token 이 아직 살아 있음).
	 * {@code X-User-Id} 없이 내려보내면 Auth 가 400 을 주므로 여기서 401 로 끊는다.
	 */
	public static long requireInternalUserId(UserPermissions permissions) {
		if (permissions.internalUserId() == null) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		return permissions.internalUserId();
	}

	public static String requestId(HttpServletRequest request) {
		return (String) request.getAttribute(RequestIdFilter.ATTRIBUTE);
	}
}
