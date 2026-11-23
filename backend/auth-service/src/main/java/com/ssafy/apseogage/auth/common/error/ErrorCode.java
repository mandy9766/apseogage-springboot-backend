package com.ssafy.apseogage.auth.common.error;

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
	/**
	 * 제공자 장애·타임아웃·미연동이다 (AUTH-04 §3).
	 *
	 * <p>{@link #SOCIAL_AUTH_FAILED} 와 나누는 이유는 사용자가 할 수 있는 일이 다르기
	 * 때문이다. 거절은 다시 시도하면 풀리지만 장애는 다른 로그인 수단을 안내해야 한다.
	 *
	 * <p>어느 쪽이든 <b>내부 세션을 임의로 만들지 않는다.</b>
	 */
	SOCIAL_PROVIDER_UNAVAILABLE(HttpStatus.BAD_GATEWAY,
			"소셜 로그인 서비스에 연결할 수 없습니다. 다른 방법으로 로그인하거나 잠시 후 다시 시도해 주세요."),
	EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT,
			"이미 가입된 이메일입니다. 로그인하거나 계정을 연결해 주세요."),
	/**
	 * 가입 전 본인인증의 CI 가 이미 다른 계정의 것이다 (FR-AUTH-009).
	 *
	 * <p>새 계정을 만들고 나중에 합치는 대신 여기서 막는다 — 중복 계정을 만들지 않는 것이
	 * 만든 뒤 합치는 것보다 안전하다. 화면은 기존 계정 로그인·비밀번호 재설정으로 보낸다.
	 */
	CI_ALREADY_REGISTERED(HttpStatus.CONFLICT,
			"이미 본인인증으로 가입한 계정이 있습니다. 그 계정으로 로그인해 주세요."),
	IDEMPOTENCY_KEY_REUSED(HttpStatus.CONFLICT,
			"같은 요청 키를 다른 내용에 사용할 수 없습니다."),
	STORE_LIMIT_EXCEEDED(HttpStatus.CONFLICT,
			"현재는 사업장당 매장을 하나만 등록할 수 있습니다."),
	/** 실패·취소·만료 (FR-AUTH-010). 계정을 연결하지 않고 재시도 경로를 안내한다. */
	VERIFICATION_FAILED(HttpStatus.UNPROCESSABLE_ENTITY,
			"본인인증에 실패했습니다. 기존 로그인은 유지되며, 본인인증부터 다시 시도해 주세요."),
	/**
	 * 그 본인인증을 찾을 수 없다 (AUTH-09 §3).
	 *
	 * <p><b>남의 식별자도 이 코드다.</b> 소유자가 다를 때 {@code 403} 을 주면 그 식별자가
	 * 존재한다는 것을 알려준다 — 없음·만료·타인 소유를 하나로 합친다 (공통규약 §2).
	 */
	VERIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND,
			"본인인증 정보를 찾을 수 없습니다. 처음부터 다시 시도해 주세요."),
	/** 사용자가 인증 창을 아직 마치지 않았다 (AUTH-09 §3). 다시 물어보면 된다. */
	VERIFICATION_NOT_COMPLETED(HttpStatus.CONFLICT,
			"본인인증이 아직 완료되지 않았습니다."),
	/**
	 * PortOne 장애·타임아웃·미설정이다 (AUTH-08 §3 · AUTH-09 §3).
	 *
	 * <p>{@link #VERIFICATION_FAILED} 와 나누는 이유는 {@link #SOCIAL_AUTH_FAILED} 와
	 * {@link #SOCIAL_PROVIDER_UNAVAILABLE} 을 나눈 것과 같다 — 인증 실패는 사용자가 다시
	 * 시도하면 풀리지만 장애는 할 수 있는 일이 없다.
	 *
	 * <p>어느 쪽이든 <b>계정을 연결하지 않고 기존 로그인 상태를 유지한다</b> (FR-AUTH-010).
	 */
	PORTONE_UNAVAILABLE(HttpStatus.BAD_GATEWAY,
			"본인인증 서비스에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요."),
	/** CI 가 다르면 자동 병합하지 않는다 (BR-025, BR-026). */
	CI_MISMATCH(HttpStatus.CONFLICT,
			"본인인증 정보가 기존 계정과 다릅니다. 별도의 계정입니다."),
	LAST_IDENTITY_NOT_REMOVABLE(HttpStatus.CONFLICT,
			"마지막 로그인 수단은 해제할 수 없습니다."),
	/** 연결 대상 계정이 없거나 ACTIVE 가 아니다 (AUTH-10 §3). 정지·탈퇴 계정에 수단을 붙이지 않는다. */
	USER_NOT_FOUND(HttpStatus.NOT_FOUND,
			"연결할 계정을 찾을 수 없습니다."),
	/** 호출자의 로그인 수단이 아니다 (AUTH-12 §3). 남의 것도 404 다 — 존재를 알려주지 않는다 (공통규약 §2). */
	IDENTITY_NOT_FOUND(HttpStatus.NOT_FOUND,
			"로그인 수단을 찾을 수 없습니다."),
	/** 대상 계정에 같은 제공자의 수단이 이미 있다 (AUTH-10 §3). 사용자당 제공자별 1개다. */
	ALREADY_LINKED(HttpStatus.CONFLICT,
			"이미 연결된 로그인 수단입니다."),
	/** 동의 없이는 연결하지 않는다 (BR-025 · AUTH-10 §3). */
	CONSENT_REQUIRED(HttpStatus.UNPROCESSABLE_ENTITY,
			"계정 연결에 동의해야 진행할 수 있습니다."),
	/** 연결 유효 시간(검증 후 10분)이 지났다 (AUTH-10 §3). 본인인증부터 다시 한다. */
	VERIFICATION_EXPIRED(HttpStatus.UNPROCESSABLE_ENTITY,
			"본인인증 유효 시간이 지났습니다. 본인인증부터 다시 시도해 주세요."),
	REAUTH_REQUIRED(HttpStatus.UNAUTHORIZED,
			"보안을 위해 다시 인증해 주세요."),
	EXTERNAL_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED,
			"연결이 만료되었습니다. 다시 연결해 주세요."),

	/**
	 * 비밀번호 재설정 Token 이 만료됐다 (FR-AUTH-012 의 30분).
	 *
	 * <p><b>없는 Token 도 이 코드로 답한다.</b> "만료됨"과 "그런 Token 은 없음"을 구분하면
	 * 유효한 Token 을 찾는 수단이 된다 — 로그인 실패를 {@link #INVALID_CREDENTIALS} 하나로
	 * 합친 것과 같은 이유다.
	 */
	RESET_TOKEN_EXPIRED(HttpStatus.GONE,
			"재설정 링크가 만료되었습니다. 다시 요청해 주세요."),
	/** 이미 사용했거나 재발급으로 폐기된 Token 이다. 일회용 보장(FR-AUTH-012). */
	RESET_TOKEN_ALREADY_USED(HttpStatus.CONFLICT,
			"이미 사용한 재설정 링크입니다. 다시 요청해 주세요."),

	/** Refresh Token 이 14일을 넘겼다 (AUTH-05). 재로그인이 필요하다. */
	REFRESH_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED,
			"로그인이 만료되었습니다. 다시 로그인해 주세요."),
	/**
	 * 위조·폐기된 Refresh Token 이다 (AUTH-05).
	 *
	 * <p>이미 Rotation 으로 소비된 Token 이 다시 오는 경우도 여기다.
	 *
	 * <p><b>그때 그 사용자의 다른 세션을 끊지는 않는다 (미구현).</b> 소비된 Token 의 재제시는
	 * 탈취 신호일 수 있으므로 세션 전체를 끊는 편이 안전하지만, 같은 트랜잭션에서 폐기하고
	 * 예외를 던지면 폐기 기록이 함께 롤백되어 별도 트랜잭션 경계가 필요하다.
	 * 보안 하드닝(BE-040)에서 다룬다. 지금은 그 요청만 거절한다.
	 */
	REFRESH_TOKEN_INVALID(HttpStatus.UNAUTHORIZED,
			"로그인 정보가 유효하지 않습니다. 다시 로그인해 주세요."),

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
