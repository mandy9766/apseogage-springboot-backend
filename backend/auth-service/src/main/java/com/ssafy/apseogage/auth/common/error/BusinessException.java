package com.ssafy.apseogage.auth.common.error;

import java.util.List;
import org.springframework.http.HttpStatus;

/**
 * 업무 규칙 위반 (API 공통규약 §8).
 *
 * <p>도메인·application 계층에서 이것만 던진다. {@code ResponseStatusException} 을 직접 쓰지 않는다 —
 * 그러면 오류 코드가 코드 곳곳에 문자열로 흩어지고, 클라이언트가 분기할 목록을 만들 수 없다.
 *
 * <p>{@link GlobalExceptionHandler} 가 {@link ErrorResponse} 로 변환한다.
 *
 * <p>스택 트레이스를 채우지 않는다. 업무 규칙 위반은 예외적 상황이 아니라 <b>정상 흐름</b>이고,
 * 초당 수백 번 던져질 수 있다. 스택을 채우면 그게 비용이 된다.
 */
public class BusinessException extends RuntimeException {

	private final ErrorCode errorCode;
	private final HttpStatus status;
	private final transient List<ErrorResponse.FieldError> details;

	public BusinessException(ErrorCode errorCode) {
		this(errorCode, errorCode.message(), List.of());
	}

	public BusinessException(ErrorCode errorCode, String message) {
		this(errorCode, message, List.of());
	}

	public BusinessException(ErrorCode errorCode, List<ErrorResponse.FieldError> details) {
		this(errorCode, errorCode.message(), details);
	}

	public BusinessException(ErrorCode errorCode, String message,
			List<ErrorResponse.FieldError> details) {
		this(errorCode, errorCode.status(), message, details);
	}

	/** Some contracts distinguish semantic 422 validation from malformed 400 input. */
	public BusinessException(ErrorCode errorCode, HttpStatus status, List<ErrorResponse.FieldError> details) {
		this(errorCode, status, errorCode.message(), details);
	}

	private BusinessException(ErrorCode errorCode, HttpStatus status, String message,
			List<ErrorResponse.FieldError> details) {
		// writableStackTrace = false
		super(message, null, false, false);
		this.errorCode = errorCode;
		this.status = status;
		this.details = List.copyOf(details);
	}

	public HttpStatus status() { return status; }

	public ErrorCode errorCode() {
		return errorCode;
	}

	public List<ErrorResponse.FieldError> details() {
		return details;
	}

	/**
	 * 자원 없음.
	 *
	 * <p><b>타 사업장 자원도 403 이 아니라 404 다</b> (규약 §2).
	 * 403 을 주면 "그 자원은 존재한다"는 정보가 새어 나간다.
	 */
	public static BusinessException notFound() {
		return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
	}
}
