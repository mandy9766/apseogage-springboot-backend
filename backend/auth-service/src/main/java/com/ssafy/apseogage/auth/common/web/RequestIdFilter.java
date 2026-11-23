package com.ssafy.apseogage.auth.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 요청 추적 ID (API 공통규약 §3).
 *
 * <p>클라이언트가 {@code X-Request-Id} 를 보내면 그대로 쓰고, 없으면 서버가 만든다.
 * 응답 헤더와 에러 응답 본문에 같은 값이 들어간다.
 *
 * <p><b>왜 필요한가.</b> 사용자가 "오류가 났어요" 라고 하면 로그에서 그 요청을 찾아야 하는데,
 * 시각과 URL 만으로는 동시에 들어온 다른 요청과 구분되지 않는다.
 * 화면에 보여준 ID 하나로 바로 찾을 수 있어야 한다.
 *
 * <p>MDC 에 넣어 로그 패턴에서 쓸 수 있게 한다. 서비스 간 호출에도 전파하면
 * Edge → Financial → Scenario 를 한 줄로 추적할 수 있다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

	public static final String HEADER = "X-Request-Id";

	/** {@code GlobalExceptionHandler} 가 이 이름으로 꺼낸다. */
	public static final String ATTRIBUTE = "apseogage.requestId";

	/** 로그 패턴에서 {@code %X{requestId}} 로 쓴다. */
	public static final String MDC_KEY = "requestId";

	/** 클라이언트가 보낸 값을 그대로 믿지 않는다. 로그 오염·헤더 주입을 막는다. */
	private static final int MAX_LENGTH = 64;

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
			FilterChain chain) throws ServletException, IOException {

		String requestId = sanitize(request.getHeader(HEADER));
		if (requestId == null) {
			requestId = UUID.randomUUID().toString();
		}

		request.setAttribute(ATTRIBUTE, requestId);
		response.setHeader(HEADER, requestId);
		MDC.put(MDC_KEY, requestId);
		try {
			chain.doFilter(request, response);
		} finally {
			// 스레드 풀이 재사용되므로 반드시 지운다. 안 지우면 다음 요청 로그에 남의 ID 가 붙는다.
			MDC.remove(MDC_KEY);
		}
	}

	static boolean isValid(String raw) {
		return sanitize(raw) != null;
	}

	private static String sanitize(String raw) {
		if (raw == null || raw.isBlank() || raw.length() > MAX_LENGTH) {
			return null;
		}
		// 개행이 들어가면 로그를 위조할 수 있다 (log injection).
		for (int i = 0; i < raw.length(); i++) {
			char c = raw.charAt(i);
			boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
					|| (c >= '0' && c <= '9') || c == '-' || c == '_';
			if (!allowed) {
				return null;
			}
		}
		return raw;
	}
}
