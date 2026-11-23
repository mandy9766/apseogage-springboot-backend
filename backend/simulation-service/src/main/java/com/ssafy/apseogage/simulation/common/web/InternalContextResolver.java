package com.ssafy.apseogage.simulation.common.web;

import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.MethodParameter;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * 내부 호출 헤더를 {@link InternalContext} 로 해석한다 (API 공통규약 §13.2).
 *
 * <p><b>필터가 아니라 Resolver 인 이유.</b> 필터로 만들면 값을 request attribute 에 담아야
 * 하고, 그 키 이름이 또 하나의 규약이 된다. Resolver 는 Controller 시그니처에
 * <b>타입으로 드러난다</b> — 이 엔드포인트가 문맥을 요구한다는 사실이 코드에 보인다.
 *
 * <p><b>fail-closed.</b> 필수 헤더가 없거나 형식이 틀리면 {@code 401} 이다. 값이 없을 때
 * 통과시키면 사업장 격리가 무너진다 (NFR-007) — DB 권한은 스키마 단위라 사업장을
 * 구분하지 못하고, 격리는 전적으로 이 값에 달려 있다.
 */
@Component
public class InternalContextResolver implements HandlerMethodArgumentResolver {

	public static final String USER_ID = "X-User-Id";
	public static final String BUSINESS_ID = "X-Business-Id";
	public static final String STORE_ID = "X-Store-Id";
	public static final String CALLER = "X-Internal-Caller";

	@Override
	public boolean supportsParameter(MethodParameter parameter) {
		return InternalContext.class.equals(parameter.getParameterType());
	}

	@Override
	public InternalContext resolveArgument(
			MethodParameter parameter, ModelAndViewContainer mav,
			NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {

		HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
		if (request == null) {
			throw unauthorized();
		}

		long userId = requirePositive(request.getHeader(USER_ID));
		long businessId = requirePositive(request.getHeader(BUSINESS_ID));
		Long storeId = optionalPositive(request.getHeader(STORE_ID));
		String caller = request.getHeader(CALLER);

		if (caller == null || caller.isBlank()) {
			// 누가 불렀는지 모르면 감사 로그가 쓸모없어진다.
			throw unauthorized();
		}

		return new InternalContext(userId, businessId, storeId, caller.trim());
	}

	/**
	 * 필수 숫자 헤더.
	 *
	 * <p>파싱 실패와 누락을 같게 다룬다. {@code 400} 이 아니라 {@code 401} 인 이유:
	 * 이 값은 클라이언트 입력이 아니라 <b>Gateway 가 붙이는 인증 결과</b>다.
	 * 형식이 틀렸다면 호출자가 규약을 지키지 않은 것이고, 그건 인증 실패다.
	 */
	private static long requirePositive(String raw) {
		Long value = optionalPositive(raw);
		if (value == null) {
			throw unauthorized();
		}
		return value;
	}

	private static Long optionalPositive(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			long value = Long.parseLong(raw.trim());
			return value > 0 ? value : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/** 메시지에 어느 헤더가 빠졌는지 담지 않는다 — 규약을 탐색하는 수단이 된다. */
	private static BusinessException unauthorized() {
		return new BusinessException(ErrorCode.UNAUTHORIZED);
	}
}
