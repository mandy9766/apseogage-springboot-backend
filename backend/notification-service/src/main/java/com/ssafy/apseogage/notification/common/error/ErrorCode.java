package com.ssafy.apseogage.notification.common.error;

import org.springframework.http.HttpStatus;

/**
 * 오류 코드 (API 공통규약 §8).
 *
 * <p><b>클라이언트는 {@code message} 가 아니라 {@code code} 로 분기한다.</b>
 * 그래서 코드를 한 번 쓰면 다른 의미로 재사용하지 않는다 —
 * 재사용하면 이미 그 코드로 분기해둔 화면이 엉뚱하게 동작한다.
 * 새 조건이 생기면 새 코드를 추가한다. 코드가 느는 건 괜찮고, 의미가 바뀌는 게 문제다.
 *
 * <p>{@code message} 는 <b>사용자에게 그대로 노출할 수 있게</b> 쓴다.
 * 스택 트레이스, 테이블명, 내부 용어를 넣지 않는다.
 */
public enum ErrorCode {

	// ─────────────────────────────────────────────────────────
	// 공통 (규약 §8.2)
	// ─────────────────────────────────────────────────────────

	VALIDATION_ERROR(HttpStatus.BAD_REQUEST,
			"입력값을 확인해 주세요."),
	UNAUTHORIZED(HttpStatus.UNAUTHORIZED,
			"로그인이 필요합니다."),
	ACCESS_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED,
			"로그인이 만료되었습니다. 다시 시도해 주세요."),
	FORBIDDEN_BUSINESS(HttpStatus.FORBIDDEN,
			"이 기능을 사용할 권한이 없습니다."),
	RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND,
			"요청하신 정보를 찾을 수 없습니다."),
	ALERT_NOT_FOUND(HttpStatus.NOT_FOUND,
            "알림을 찾을 수 없습니다."),
	VERSION_CONFLICT(HttpStatus.CONFLICT,
			"다른 곳에서 먼저 변경되었습니다. 새로고침 후 다시 시도해 주세요."),
	RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS,
			"요청이 많습니다. 잠시 후 다시 시도해 주세요."),
	INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR,
			"일시적인 오류가 발생했습니다. 잠시 후 다시 시도해 주세요."),
	SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE,
			"서비스가 일시적으로 중단되었습니다."),

	// ─────────────────────────────────────────────────────────
	// 인증 · 계정 연결 (규약 §8.3)
	// ─────────────────────────────────────────────────────────

	/** 이메일·비밀번호 중 무엇이 틀렸는지 구분하지 않는다. 구분하면 가입된 이메일을 찾는 수단이 된다. */
	INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED,
			"이메일 또는 비밀번호가 올바르지 않습니다."),
	SOCIAL_AUTH_FAILED(HttpStatus.UNAUTHORIZED,
			"소셜 로그인에 실패했습니다. 다시 시도해 주세요."),
	EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT,
			"이미 가입된 이메일입니다. 로그인하거나 계정을 연결해 주세요."),
	VERIFICATION_FAILED(HttpStatus.UNPROCESSABLE_ENTITY,
			"본인인증에 실패했습니다."),
	/** CI 가 다르면 자동 병합하지 않는다 (BR-025, BR-026). */
	CI_MISMATCH(HttpStatus.CONFLICT,
			"본인인증 정보가 기존 계정과 다릅니다. 별도의 계정입니다."),
	LAST_IDENTITY_NOT_REMOVABLE(HttpStatus.CONFLICT,
			"마지막 로그인 수단은 해제할 수 없습니다."),
	REAUTH_REQUIRED(HttpStatus.UNAUTHORIZED,
			"보안을 위해 다시 인증해 주세요."),
	EXTERNAL_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED,
			"연결이 만료되었습니다. 다시 연결해 주세요."),

	// ─────────────────────────────────────────────────────────
	// 업무 (규약 §8.4)
	// ─────────────────────────────────────────────────────────

	TWIN_NOT_READY(HttpStatus.CONFLICT,
			"데이터 준비가 끝나지 않았습니다. 잠시 후 다시 시도해 주세요."),
	SCENARIO_DRAFT_LIMIT_EXCEEDED(HttpStatus.CONFLICT,
			"저장하지 않은 시나리오가 너무 많습니다. 정리 후 다시 시도해 주세요."),
	SIMULATION_ALREADY_RUNNING(HttpStatus.CONFLICT,
			"이미 계산이 진행 중입니다."),
	UNSUPPORTED_FILE_TYPE(HttpStatus.BAD_REQUEST, "지원하지 않는 파일 형식입니다."),
	FILE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "파일 크기 제한을 초과했습니다."),
	VALIDATION_NOT_FOUND(HttpStatus.NOT_FOUND, "검증 결과가 없거나 만료되었습니다."),
	IMPORT_HAS_ERROR_ROWS(HttpStatus.UNPROCESSABLE_ENTITY, "파일에 오류 행이 있습니다."),
	JOB_NOT_FOUND(HttpStatus.NOT_FOUND, "작업을 찾을 수 없습니다."),
	JOB_NOT_RETRYABLE(HttpStatus.CONFLICT, "다시 실행할 수 없는 작업입니다."),
	IMPORT_NO_VALID_ROWS(HttpStatus.UNPROCESSABLE_ENTITY, "실행할 정상 행이 없습니다."),
	DUPLICATE_IMPORT(HttpStatus.CONFLICT,
			"이미 업로드한 파일입니다."),
	INCOMPLETE_CARD_EXISTS(HttpStatus.UNPROCESSABLE_ENTITY,
			"필수값이 입력되지 않은 카드가 있어 실행할 수 없습니다."),
	CARD_LOCKED(HttpStatus.UNPROCESSABLE_ENTITY,
			"잠긴 카드는 변경할 수 없습니다."),
	SEARCH_SPACE_TOO_LARGE(HttpStatus.UNPROCESSABLE_ENTITY,
			"조건이 너무 많아 계산할 수 없습니다. 조건을 줄여 주세요."),
	FILE_COLUMN_MISSING(HttpStatus.UNPROCESSABLE_ENTITY,
			"파일에 필요한 항목이 없습니다."),
	/** PREVIEW 결과는 저장·비교·알림 판정에 쓸 수 없다 (BR-016). */
	PREVIEW_RESULT_NOT_SAVABLE(HttpStatus.UNPROCESSABLE_ENTITY,
			"미리보기 결과는 저장할 수 없습니다."),
	AI_SCHEMA_ERROR(HttpStatus.BAD_GATEWAY,
			"자동 정리에 실패했습니다. 직접 입력해 주세요."),
	/** AI 가 죽어도 직접 카드 편집 경로는 유지된다. */
	AI_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE,
			"AI 기능을 일시적으로 사용할 수 없습니다. 직접 입력은 가능합니다.");

	private final HttpStatus status;
	private final String message;

	ErrorCode(HttpStatus status, String message) {
		this.status = status;
		this.message = message;
	}

	public HttpStatus status() {
		return status;
	}

	public String message() {
		return message;
	}
}
