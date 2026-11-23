package com.ssafy.apseogage.gateway.common.error;

import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.UnsatisfiedServletRequestParameterException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 모든 예외를 공통 응답으로 변환한다 (API 공통규약 §8.1).
 *
 * <p>Controller 에서 {@code try-catch} 로 응답을 만들지 않는다.
 * 그러면 사람마다 형식이 달라지고, 클라이언트가 API 마다 다르게 처리해야 한다.
 *
 * <p><b>400 과 422 를 구분한다.</b>
 * 요청을 파싱조차 못 하면 400, 파싱은 됐지만 업무 규칙상 실행할 수 없으면 422 다.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	private final Clock clock;

	public GlobalExceptionHandler(Clock clock) {
		this.clock = clock;
	}

	// ─────────────────────────────────────────────────────────
	// 업무 규칙 위반 — 우리가 의도적으로 던진 것
	// ─────────────────────────────────────────────────────────

	@ExceptionHandler(BusinessException.class)
	public ResponseEntity<ErrorResponse> handleBusiness(
			BusinessException e, HttpServletRequest request) {

		ErrorCode code = e.errorCode();
		ErrorResponse body = new ErrorResponse(
				clock.instant(), code.status().value(), code.name(),
				e.getMessage(), e.details(), requestId(request));

		// 5xx 만 스택을 남긴다. 4xx 는 정상 흐름이라 로그가 쌓이면 진짜 문제가 묻힌다.
		if (code.status().is5xxServerError()) {
			log.error("업무 예외 code={} requestId={}", code, body.requestId(), e);
		} else {
			log.debug("업무 예외 code={} requestId={} message={}",
					code, body.requestId(), e.getMessage());
		}
		var response = ResponseEntity.status(code.status());
		if (code == ErrorCode.AI_RATE_LIMITED || code == ErrorCode.AI_UNAVAILABLE) {
			response.header(HttpHeaders.RETRY_AFTER, "5");
		}
		return response.body(body);
	}

	// ─────────────────────────────────────────────────────────
	// 400 — 요청을 파싱하거나 검증할 수 없음
	// ─────────────────────────────────────────────────────────

	/** {@code @Valid} 실패. 어느 필드가 왜 틀렸는지 전부 돌려준다. */
	@ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
	public ResponseEntity<ErrorResponse> handleValidation(
			BindException e, HttpServletRequest request) {

		List<ErrorResponse.FieldError> details = e.getBindingResult().getFieldErrors().stream()
				.map(f -> new ErrorResponse.FieldError(
						f.getField(),
						f.getDefaultMessage(),
						masked(f.getField(), f.getRejectedValue())))
				.toList();

		return badRequest(details, request);
	}

	/** JSON 파싱 실패. 본문 내용을 응답에 그대로 담지 않는다 — 민감값이 섞일 수 있다. */
	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<ErrorResponse> handleUnreadable(
			HttpMessageNotReadableException e, HttpServletRequest request) {

		return badRequest(List.of(
				ErrorResponse.FieldError.of("body", "요청 본문 형식이 올바르지 않습니다.")), request);
	}

	/**
	 * 요청 {@code Content-Type} 이 계약과 다르다.
	 *
	 * <p>HTTP 상으로는 415 지만 규약 §8.2 의 코드 목록에 415 가 없다. 새 코드를 만들면
	 * 클라이언트가 분기할 목록만 늘고, 실제로 할 일은 "본문 형식을 고쳐 다시 보내라"로
	 * {@code VALIDATION_ERROR} 와 같다. <b>파싱조차 못 한 요청</b>이므로 400 으로 모은다.
	 *
	 * <p>이 핸들러가 없으면 {@code consumes} 를 선언한 Controller 의 415 가
	 * 마지막 방어선({@link #handleUnexpected})으로 떨어져 <b>500</b> 이 된다.
	 */
	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	public ResponseEntity<ErrorResponse> handleUnsupportedMediaType(
			HttpMediaTypeNotSupportedException e, HttpServletRequest request) {

		return badRequest(List.of(ErrorResponse.FieldError.of(
				"Content-Type", "지원하지 않는 요청 본문 형식입니다.")), request);
	}

    @ExceptionHandler(UnsatisfiedServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> handleUnmatchedParams(
            UnsatisfiedServletRequestParameterException e, HttpServletRequest request) {
        return badRequest(List.of(), request);
    }
	@ExceptionHandler(MissingServletRequestParameterException.class)
	public ResponseEntity<ErrorResponse> handleMissingParam(
			MissingServletRequestParameterException e, HttpServletRequest request) {

		return badRequest(List.of(
				ErrorResponse.FieldError.of(e.getParameterName(), "필수값 누락")), request);
	}

	@ExceptionHandler(MissingRequestHeaderException.class)
	public ResponseEntity<ErrorResponse> handleMissingHeader(
			MissingRequestHeaderException e, HttpServletRequest request) {

		return badRequest(List.of(
				ErrorResponse.FieldError.of(e.getHeaderName(), "필수값 누락")), request);
	}

	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	public ResponseEntity<ErrorResponse> handleTypeMismatch(
			MethodArgumentTypeMismatchException e, HttpServletRequest request) {

		return badRequest(List.of(new ErrorResponse.FieldError(
				e.getName(), "형식이 올바르지 않습니다.", masked(e.getName(), e.getValue()))), request);
	}

	/**
	 * 식별자 형식 오류 등 우리가 던진 {@code IllegalArgumentException}.
	 *
	 * <p>{@code PublicId.parse} 가 여기로 온다. 형식이 틀린 값은 404 가 아니라 400 이다 —
	 * "없는 자원"이 아니라 "잘못된 요청"이기 때문이다.
	 */
	@ExceptionHandler(IllegalArgumentException.class)
	public ResponseEntity<ErrorResponse> handleIllegalArgument(
			IllegalArgumentException e, HttpServletRequest request) {

		log.debug("잘못된 요청 requestId={} message={}", requestId(request), e.getMessage());
		return badRequest(List.of(), request);
	}

	// ─────────────────────────────────────────────────────────
	// 404 — 매핑되지 않은 경로
	// ─────────────────────────────────────────────────────────

	@ExceptionHandler(NoResourceFoundException.class)
	public ResponseEntity<ErrorResponse> handleNoResource(
			NoResourceFoundException e, HttpServletRequest request) {

		return ResponseEntity.status(ErrorCode.RESOURCE_NOT_FOUND.status())
				.body(ErrorResponse.of(
						ErrorCode.RESOURCE_NOT_FOUND, requestId(request), clock.instant()));
	}

	// ─────────────────────────────────────────────────────────
	// 500 — 예상하지 못한 것
	// ─────────────────────────────────────────────────────────

	/**
	 * 마지막 방어선.
	 *
	 * <p>예외 메시지를 응답에 담지 않는다. 내부 구조·테이블명·경로가 새어 나간다.
	 * 대신 {@code requestId} 를 주고, 서버 로그에서 그 값으로 찾는다.
	 */
	@ExceptionHandler(Exception.class)
	public ResponseEntity<ErrorResponse> handleUnexpected(
			Exception e, HttpServletRequest request) {

		String requestId = requestId(request);
		log.error("처리하지 못한 예외 requestId={} path={}",
				requestId, request.getRequestURI(), e);

		return ResponseEntity.status(ErrorCode.INTERNAL_ERROR.status())
				.body(ErrorResponse.of(ErrorCode.INTERNAL_ERROR, requestId, clock.instant()));
	}

	// ─────────────────────────────────────────────────────────

	private ResponseEntity<ErrorResponse> badRequest(
			List<ErrorResponse.FieldError> details, HttpServletRequest request) {

		return ResponseEntity.status(ErrorCode.VALIDATION_ERROR.status())
				.body(ErrorResponse.of(
						ErrorCode.VALIDATION_ERROR, details, requestId(request), clock.instant()));
	}

	private static String requestId(HttpServletRequest request) {
		Object id = request.getAttribute(RequestIdFilter.ATTRIBUTE);
		return id == null ? "unknown" : id.toString();
	}

	/**
	 * 민감한 필드의 값은 응답에 담지 않는다 (NFR-008).
	 *
	 * <p>검증 실패 응답에 사용자가 보낸 값을 그대로 돌려주면 비밀번호가 로그·화면에 남는다.
	 *
	 * <p><b>이메일·연락처도 가린다</b> (BE-040-2). 거부된 값이라도 개인정보다 — 오류 응답은
	 * <i>무엇이 틀렸는지</i> 알려주는 자리지 보낸 값을 되읽어 주는 자리가 아니다.
	 *
	 * <p>목록에 없어서 새는 쪽이 목록이 넓어서 과잉 마스킹되는 쪽보다 나쁘다. 실제로
	 * {@code ci} 는 {@code precision} 같은 무관한 이름도 걸지만 그대로 둔다 — 좁히다가
	 * 진짜 CI 필드를 놓치면 그것이 유출이다.
	 */
	private static Object masked(String field, Object value) {
		if (field == null || value == null) {
			return value;
		}
		String lower = field.toLowerCase();
		boolean sensitive = lower.contains("password")
				|| lower.contains("secret")
				|| lower.contains("token")
				|| lower.contains("account")
				|| lower.contains("email")
				|| lower.contains("phone")
				|| lower.contains("mobile")
				|| lower.contains("contact")
				|| lower.contains("ci");
		return sensitive ? "***" : value;
	}
}
