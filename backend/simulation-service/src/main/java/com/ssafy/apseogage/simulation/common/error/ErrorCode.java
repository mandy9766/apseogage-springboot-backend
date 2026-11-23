package com.ssafy.apseogage.simulation.common.error;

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
    SCENARIO_ALREADY_ACTIVE(HttpStatus.CONFLICT, "이미 적용 중인 계획입니다."),
    SCENARIO_NOT_SAVED(HttpStatus.UNPROCESSABLE_ENTITY, "저장한 계획만 선택할 수 있습니다."),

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
	/**
	 * CARD-10 {@code useExternalContext=true} — 외부 자료 이용 동의·허용 출처 계약이 없다.
	 *
	 * <p>조용히 {@code false} 로 처리하지 않는다. 그러면 {@code true} 를 보낸 클라이언트가
	 * 외부 자료가 반영됐다고 오해한다. 계약이 이미 이 코드를 정의했다.
	 */
	EXTERNAL_CONTEXT_CONSENT_REQUIRED(HttpStatus.UNPROCESSABLE_ENTITY,
			"외부 자료를 이용하려면 동의가 필요합니다."),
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
	ACTIVE_SCENARIO_NOT_DELETABLE(HttpStatus.CONFLICT,
			"목표로 적용한 계획은 삭제할 수 없습니다."),
	ARCHIVED_COPY_NOT_ALLOWED(HttpStatus.UNPROCESSABLE_ENTITY,
			"보관된 계획은 복제할 수 없습니다."),
	NO_ACTIVE_CARD(HttpStatus.UNPROCESSABLE_ENTITY, "실행할 카드를 추가해 주세요."),
	SIMULATION_ALREADY_RUNNING(HttpStatus.CONFLICT,
			"이미 계산이 진행 중입니다."),
	/** 같은 Idempotency-Key 로 다른 요청 본문이 왔다 (FR-JOB-006). 키를 새로 만들어야 한다. */
	IDEMPOTENCY_KEY_REUSED(HttpStatus.CONFLICT,
			"같은 요청 키로 다른 내용이 접수되었습니다. 새 요청으로 다시 시도해 주세요."),
	/** 요청 해시가 다른 탐색이 이미 QUEUED·RUNNING 이다 (CARD-06, Spec §동시성). */
	OPTIMIZATION_ALREADY_RUNNING(HttpStatus.CONFLICT,
			"이미 다른 조건의 탐색이 진행 중입니다."),
	/** 탐색 결과를 찾을 수 없다 (OPT-02). 미등록·타 사업장 모두 이 코드다. */
	OPTIMIZATION_NOT_FOUND(HttpStatus.NOT_FOUND,
			"탐색 결과를 찾을 수 없습니다."),
	/** 202 로 접수한 탐색 Job 이 아직 진행 중이다 (OPT-02). Retry-After 와 함께 반환한다. */
	OPTIMIZATION_NOT_FINISHED(HttpStatus.CONFLICT,
			"탐색이 아직 끝나지 않았습니다. 잠시 후 다시 시도해 주세요."),
	/**
	 * 미등록·타 사업장 Job (FR-JOB-004, job.md).
	 * 타 사업장도 403 이 아니라 404 다 — 403 은 "그 Job 은 존재한다" 를 알려준다.
	 */
	JOB_NOT_FOUND(HttpStatus.NOT_FOUND,
			"작업을 찾을 수 없습니다."),
	/** 사용자 재시도는 FAILED + retryable=true 에서만 허용된다 (FR-JOB-005). */
	JOB_NOT_RETRYABLE(HttpStatus.CONFLICT,
			"다시 시도할 수 없는 작업입니다."),
	/** 성공·실패가 먼저 확정된 Job 은 취소할 수 없다 (FR-JOB-008). */
	JOB_ALREADY_FINISHED(HttpStatus.CONFLICT,
			"이미 완료된 작업은 취소할 수 없습니다."),
	UNSUPPORTED_FILE_TYPE(HttpStatus.BAD_REQUEST, "지원하지 않는 파일 형식입니다."),
	FILE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "파일 크기 제한을 초과했습니다."),
	VALIDATION_NOT_FOUND(HttpStatus.NOT_FOUND, "검증 결과가 없거나 만료되었습니다."),
	IMPORT_HAS_ERROR_ROWS(HttpStatus.UNPROCESSABLE_ENTITY, "파일에 오류 행이 있습니다."),
	IMPORT_NO_VALID_ROWS(HttpStatus.UNPROCESSABLE_ENTITY, "실행할 정상 행이 없습니다."),
	DUPLICATE_IMPORT(HttpStatus.CONFLICT,
			"이미 업로드한 파일입니다."),
	INCOMPLETE_CARD_EXISTS(HttpStatus.UNPROCESSABLE_ENTITY,
			"필수값이 입력되지 않은 카드가 있어 실행할 수 없습니다."),
	INVALID_EXECUTION_MONTHS(HttpStatus.UNPROCESSABLE_ENTITY,
			"실행 월을 확인해 주세요. 카드는 한 번만 실행하며 여러 달은 후보로 저장합니다."),
	LEGACY_CARD_RECONFIRMATION_REQUIRED(HttpStatus.UNPROCESSABLE_ENTITY,
			"이전에 저장한 카드의 유형·기준·기간을 다시 확인해 주세요."),
	CARD_LOCKED(HttpStatus.UNPROCESSABLE_ENTITY,
			"잠긴 카드는 변경할 수 없습니다."),
	SEARCH_SPACE_TOO_LARGE(HttpStatus.UNPROCESSABLE_ENTITY,
			"조건이 너무 많아 계산할 수 없습니다. 조건을 줄여 주세요."),
	/** 모든 카드가 잠겨 있거나 실행 월 정보가 없어 탐색 변수가 없다 (CARD-06, FR-OPT-001). */
	NO_SEARCHABLE_VARIABLE(HttpStatus.UNPROCESSABLE_ENTITY,
			"자동 배치할 수 있는 카드가 없습니다. 카드의 실행 월 위임 여부를 확인해 주세요."),
	/** Track A(동기) 전용 — Cash Gap 없는 후보가 0건이다 (CARD-06, FR-OPT-010). Track B 는 대신 INFEASIBLE 로 성공 처리한다. */
	NO_VALID_PLACEMENT(HttpStatus.UNPROCESSABLE_ENTITY,
			"현금 부족 없이 만족하는 배치를 찾지 못했습니다."),
	FILE_COLUMN_MISSING(HttpStatus.UNPROCESSABLE_ENTITY,
			"파일에 필요한 항목이 없습니다."),
	/** PREVIEW 결과는 저장·비교·알림 판정에 쓸 수 없다 (BR-016). */
	PREVIEW_RESULT_NOT_SAVABLE(HttpStatus.UNPROCESSABLE_ENTITY,
			"미리보기 결과는 저장할 수 없습니다."),

	/**
	 * 계산을 수행할 수 없다 — Twin 조회 실패·Engine 실행 실패 (CARD-08 §3, BE-044).
	 *
	 * <p>공통 {@code SERVICE_UNAVAILABLE} 과 나눠 쓴다: 계약이 이 코드를 명시하고,
	 * 화면은 "잠시 후 다시" 안내에 <b>미리보기 그래프를 직전 값으로 유지</b>해야 하기 때문이다.
	 */
	ENGINE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE,
			"계산을 수행할 수 없습니다. 잠시 후 다시 시도해 주세요."),

	/**
	 * 결과는 존재하지만 계산이 아직 끝나지 않았다 (SIM-02·SIM-03).
	 *
	 * <p>현재 구현에서 {@code resultId} 는 Job 이 SUCCEEDED 로 끝난 뒤에만 발급되므로
	 * ({@code SimulationJobWorker} SAVING 단계) 이 코드가 실제로 발생하는 경로는 아직 없다 —
	 * 계약이 정의한 상태를 미리 등록해 둔다.
	 */
	RESULT_NOT_READY(HttpStatus.CONFLICT,
			"계산이 아직 끝나지 않았습니다. 잠시 후 다시 시도해 주세요."),

	/** SIM-03 {@code from > to} 또는 저장 결과의 30일 범위를 벗어난 요청 (FR-SIM-003). */
	INVALID_DATE_RANGE(HttpStatus.BAD_REQUEST,
			"조회 기간을 확인해 주세요."),

	/**
	 * 설명할 계산 결과가 없다 ({@code AI-06}).
	 *
	 * <p>공통 {@code RESOURCE_NOT_FOUND} 와 나눠 쓴다 — 계약이 이 코드를 명시하고,
	 * 화면은 "결과가 지워졌다"와 "주소가 틀렸다"를 다르게 안내한다.
	 *
	 * <p><b>남의 사업장 결과도 이 코드다.</b> {@code 403} 은 "있지만 권한이 없다"를
	 * 알려주므로 그 자체가 정보다 (공통규약 §2).
	 */
	RESULT_NOT_FOUND(HttpStatus.NOT_FOUND,
			"계산 결과를 찾을 수 없습니다."),

	/**
	 * 미리보기 결과는 설명 대상이 아니다 ({@code AI-06}).
	 *
	 * <p>Preview 는 저장 전 임시 계산이라 기준 버전이 고정돼 있지 않다. 설명의 근거로
	 * 삼으면 사용자가 본 화면과 다른 값을 설명하게 된다.
	 *
	 * <p>{@link #PREVIEW_RESULT_NOT_SAVABLE}(422)과 다르다. 저장이 아니라 설명 요청이고,
	 * 계약이 정한 상태도 {@code 409} 다.
	 */
	EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW(HttpStatus.CONFLICT,
			"미리보기 결과는 설명을 제공하지 않습니다. 결과를 저장한 뒤 다시 시도해 주세요."),
	AI_SCHEMA_ERROR(HttpStatus.BAD_GATEWAY,
			"자동 정리에 실패했습니다. 직접 입력해 주세요."),
	/** AI 가 죽어도 직접 카드 편집 경로는 유지된다. */
	AI_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE,
			"AI 기능을 일시적으로 사용할 수 없습니다. 직접 입력은 가능합니다."),

	/**
	 * AI 사용량 제한 (규약 §8.4).
	 *
	 * <p>공통 {@code RATE_LIMITED} 와 나눠 쓴다. 클라이언트는 이 둘을 다르게 다룬다 —
	 * 공통 제한은 전체 요청을 늦추지만, AI 제한은 AI 영역만 막고 수치·차트 조회는 계속된다
	 * (FR-AI-013). 한 코드로 합치면 화면이 구분할 수 없다.
	 *
	 * <p>이 코드를 복제한 다른 서비스와 값이 일치해야 한다 — 어긋나면 프런트가 서비스에
	 * 따라 다르게 동작한다.
	 */
	AI_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS,
			"AI 요청이 많습니다. 잠시 후 다시 시도해 주세요."),

	/**
	 * 서비스 범위를 벗어난 질문 (AI-11 §4).
	 *
	 * <p>상태 변경·금융 실행 요청이 여기 해당한다. <b>거절을 오류로 알리는 것이 맞다</b> —
	 * "송금해 줘"에 답변 문장을 만들어 주면 사용자가 실행됐다고 오해한다.
	 */
	QUESTION_OUT_OF_SCOPE(HttpStatus.UNPROCESSABLE_ENTITY,
			"이 질문은 답변할 수 있는 범위를 벗어납니다."),

	/**
	 * 질문에 필요한 근거가 <b>전부</b> 없다 (AI-11 §4, FR-AI-016, FR-AI-018).
	 *
	 * <p>하나라도 쓸 수 있으면 이 코드를 쓰지 않는다 — {@code 200} 으로 답하고 나머지를
	 * {@code warnings} 에 남긴다. 근거가 하나도 없을 때만 오류다.
	 */
	AI_CAPABILITY_UNAVAILABLE(HttpStatus.UNPROCESSABLE_ENTITY,
			"질문에 필요한 데이터를 사용할 수 없습니다. 연결 상태를 확인해 주세요."),

	/**
	 * QA-009 — SEED Fixture 가 9→3 Holdout 에 필요한 12개월을 채우지 못한다 (FR-BT-004).
	 * Job·Outbox 를 만들지 않고 접수 자체를 거절한다.
	 */
	INSUFFICIENT_DATA_PERIOD(HttpStatus.UNPROCESSABLE_ENTITY,
			"백테스트에 필요한 12개월 데이터가 부족합니다."),

	/** QA-009 — BT-02 조회. 존재 여부를 알려주지 않는다(NFR-007) — 타 사업장도 같은 404. */
	BACKTEST_NOT_FOUND(HttpStatus.NOT_FOUND, "백테스트 결과를 찾을 수 없습니다."),

	/** QA-009 — BT-02 를 {@code SUCCEEDED} 가 아닌 상태로 조회. 상태·실패 원인은 JOB-01 에서 확인한다. */
	BACKTEST_NOT_COMPLETED(HttpStatus.CONFLICT, "백테스트가 아직 완료되지 않았습니다. 진행 상태는 Job 조회로 확인해 주세요.");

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
