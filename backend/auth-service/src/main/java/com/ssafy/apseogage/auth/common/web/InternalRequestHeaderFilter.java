package com.ssafy.apseogage.auth.common.web;

import com.ssafy.apseogage.auth.common.error.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UrlPathHelper;
import org.springframework.web.filter.OncePerRequestFilter;

/** Auth Internal REST의 필수 호출 헤더를 fail-closed로 검사한다 (공통규약 §13). */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class InternalRequestHeaderFilter extends OncePerRequestFilter {

	public static final String CALLER_HEADER = "X-Internal-Caller";
	private static final String GATEWAY = "gateway";
	private static final String INTERNAL_PREFIX = "/internal";

	private final Clock clock;

	public InternalRequestHeaderFilter(Clock clock) {
		this.clock = clock;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		// getRequestURI()는 %69 같은 원본 인코딩을 보존하지만 Spring MVC는 이를 디코딩한 뒤
		// Controller에 라우팅한다. MVC와 같은 디코딩·context-path 제거를 적용한 경로로
		// /%69nternal, /int%65rnal 같은 표현도 반드시 내부 요청으로 판정한다.
		String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
		return !path.startsWith(INTERNAL_PREFIX);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
			FilterChain chain) throws ServletException, IOException {
		String suppliedRequestId = request.getHeader(RequestIdFilter.HEADER);
		String caller = request.getHeader(CALLER_HEADER);
		if (!RequestIdFilter.isValid(suppliedRequestId) || !GATEWAY.equals(caller)) {
			writeUnauthorized(request, response);
			return;
		}
		chain.doFilter(request, response);
	}

	private void writeUnauthorized(HttpServletRequest request, HttpServletResponse response)
			throws IOException {
		ErrorCode code = ErrorCode.UNAUTHORIZED;
		Object requestIdAttribute = request.getAttribute(RequestIdFilter.ATTRIBUTE);
		String requestId = requestIdAttribute == null ? "unknown" : requestIdAttribute.toString();

		response.setStatus(code.status().value());
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.getWriter().write("""
				{"timestamp":"%s","status":%d,"code":"%s","message":"%s","details":[],"requestId":"%s"}
				""".formatted(
				clock.instant(), code.status().value(), code.name(), code.message(), requestId).trim());
	}
}
