package com.ssafy.apseogage.gateway.common.error;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * 공통 에러 응답 (API 공통규약 §8.1).
 *
 * <p>모든 에러는 이 구조 하나만 쓴다. 성공 응답은 감싸지 않지만(리소스 객체 그대로),
 * 에러는 형태가 일정해야 클라이언트가 한 곳에서 처리할 수 있다.
 *
 * @param timestamp 발생 시각
 * @param status HTTP status. 헤더에도 있지만 본문만 로그로 남는 경우가 많아 함께 둔다
 * @param code <b>클라이언트가 분기하는 값.</b> message 로 분기하면 문구를 못 고친다
 * @param message 사용자에게 그대로 노출 가능한 문구
 * @param details 필드 단위 오류. <b>없으면 빈 배열</b> — null 이면 클라이언트가 매번 확인해야 한다
 * @param requestId 로그 추적 ID. 문의가 들어오면 이 값으로 찾는다
 */
public record ErrorResponse(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED)
		Instant timestamp,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED)
		int status,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED)
		String code,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED)
		String message,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED)
		List<FieldError> details,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED)
		String requestId) {

	/**
	 * 필드 단위 오류.
	 *
	 * @param value 사용자가 보낸 값. <b>비밀번호·토큰 필드에는 채우지 않는다</b>
	 */
	public record FieldError(
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String field,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String reason,
			Object value) {

		public static FieldError of(String field, String reason) {
			return new FieldError(field, reason, null);
		}
	}

	public static ErrorResponse of(ErrorCode code, String requestId, Instant now) {
		return new ErrorResponse(now, code.status().value(), code.name(),
				code.message(), List.of(), requestId);
	}

	public static ErrorResponse of(ErrorCode code, String message, String requestId, Instant now) {
		return new ErrorResponse(now, code.status().value(), code.name(),
				message, List.of(), requestId);
	}

	public static ErrorResponse of(ErrorCode code, List<FieldError> details,
			String requestId, Instant now) {
		return new ErrorResponse(now, code.status().value(), code.name(),
				code.message(), List.copyOf(details), requestId);
	}
}
