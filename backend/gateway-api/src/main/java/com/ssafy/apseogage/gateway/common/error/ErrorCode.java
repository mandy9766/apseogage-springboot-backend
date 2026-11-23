package com.ssafy.apseogage.gateway.common.error;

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
	DATA_SOURCE_ALREADY_CONNECTED(HttpStatus.CONFLICT,
			"이미 연결된 데이터 소스입니다."),
	DATA_SOURCE_NOT_RECONNECTABLE(HttpStatus.CONFLICT,
			"지금은 재연결할 수 없는 소스입니다."),
	POS_RECONNECT_REQUIRES_CONFIRMATION(HttpStatus.CONFLICT,
			"POS는 새 연결 확인에서 사업장 정보를 다시 확인해야 합니다."),
	BANK_ACCOUNT_VERIFICATION_ALREADY_USED(HttpStatus.CONFLICT,
			"이미 연결에 사용한 계좌 확인입니다."),
	BANK_ACCOUNT_VERIFICATION_EXPIRED(HttpStatus.GONE,
			"계좌 확인 시간이 만료되었습니다. 다시 확인해 주세요."),
	BANK_ACCOUNT_NOT_VERIFIED(HttpStatus.UNPROCESSABLE_ENTITY,
			"계좌 소유 확인을 먼저 완료해 주세요."),
	BANK_ACCOUNT_VERIFICATION_FAILED(HttpStatus.UNPROCESSABLE_ENTITY,
			"인증번호가 일치하지 않습니다. 다시 확인해 주세요."),
	BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS,
			"인증 시도 횟수를 초과했습니다. 계좌 확인을 다시 시작해 주세요."),
	BANK_ACCOUNT_VERIFICATION_IN_PROGRESS(HttpStatus.CONFLICT,
			"같은 계좌의 인증이 진행 중입니다. 잠시 후 다시 확인해 주세요."),
	BANK_ACCOUNT_NO_LONGER_AVAILABLE(HttpStatus.NOT_FOUND,
			"연결하려던 계좌를 더 이상 찾을 수 없습니다. 계좌 확인을 다시 시작해 주세요."),
	EXTERNAL_AUTH_FAILED(HttpStatus.UNAUTHORIZED,
			"연동 인증이 만료되었습니다. 다시 연결해 주세요."),
	EXTERNAL_PROVIDER_UNAVAILABLE(HttpStatus.BAD_GATEWAY,
			"연동 기관에 연결하지 못했습니다. 잠시 후 다시 시도해 주세요."),
	SYNC_ALREADY_RUNNING(HttpStatus.CONFLICT,
			"이미 진행 중인 동기화가 있습니다. 완료된 뒤 다시 시도해 주세요."),
	NO_CONNECTED_DATA_SOURCE(HttpStatus.UNPROCESSABLE_ENTITY,
			"연결된 데이터 소스가 없습니다. 먼저 계좌나 POS 를 연결해 주세요."),
    EVENT_NOT_FOUND(HttpStatus.NOT_FOUND, "거래를 찾을 수 없습니다."),
    RECONCILIATION_NOT_FOUND(HttpStatus.NOT_FOUND, "대사 내역을 찾을 수 없습니다."),
    ALREADY_RECONCILED(HttpStatus.CONFLICT, "이미 연결된 정산 건입니다."),
    RECONCILIATION_AMOUNT_MISMATCH(HttpStatus.UNPROCESSABLE_ENTITY, "금액 차이를 확인하고 연결 사유를 입력해 주세요."),
    SCENARIO_ALREADY_ACTIVE(HttpStatus.CONFLICT, "이미 적용 중인 계획입니다."),
    SCENARIO_NOT_SAVED(HttpStatus.UNPROCESSABLE_ENTITY, "저장한 계획만 선택할 수 있습니다."),

	INVALID_DATE_RANGE(HttpStatus.BAD_REQUEST, "조회 기간을 확인해 주세요."),
	TRANSACTION_NOT_FOUND(HttpStatus.NOT_FOUND, "거래를 찾을 수 없습니다."),
	RULE_NOT_FOUND(HttpStatus.NOT_FOUND, "분류 규칙을 찾을 수 없습니다."),
	CLASSIFICATION_SCOPE_CHANGED(HttpStatus.CONFLICT, "적용 대상이 변경되었습니다. 다시 확인해 주세요."),
	TRANSACTION_LOCKED(HttpStatus.CONFLICT, "다른 변경이 진행 중입니다. 다시 확인해 주세요."),
	PLANNED_CASHFLOW_REFERENCED(HttpStatus.CONFLICT, "분석 이력이 있는 예정은 삭제할 수 없습니다. 기존 분석 이력은 보존됩니다."),
	RULE_NOT_REVERTIBLE(HttpStatus.CONFLICT, "되돌릴 수 없는 규칙입니다."),

	// ─────────────────────────────────────────────────────────
	// 공통 (규약 §8.2)
	// ─────────────────────────────────────────────────────────

	VALIDATION_ERROR(HttpStatus.BAD_REQUEST,
			"입력값을 확인해 주세요."),
    ASSUMPTION_NOT_CONFIRMED(HttpStatus.UNPROCESSABLE_ENTITY,
            "기본 예상에 필요한 가정을 확인해 주세요."),
	UNAUTHORIZED(HttpStatus.UNAUTHORIZED,
			"로그인이 필요합니다."),
	ACCESS_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED,
			"로그인이 만료되었습니다. 다시 시도해 주세요."),
	FORBIDDEN_BUSINESS(HttpStatus.FORBIDDEN,
			"이 기능을 사용할 권한이 없습니다."),
	/**
	 * 로그인은 했지만 본인인증(PortOne CI)을 아직 마치지 않았다 (FR-AUTH-001 인수조건).
	 *
	 * <p>{@code /auth/**} 밖의 사업 데이터 API 에만 난다. 클라이언트는 재발급 후 1회 재시도한다 —
	 * 방금 인증을 마친 토큰과 배포 전 발급된 토큰은 그것으로 풀린다. 여전히 403 이면 본인인증 화면이다.
	 */
	IDENTITY_VERIFICATION_REQUIRED(HttpStatus.FORBIDDEN,
			"본인인증을 먼저 완료해 주세요."),
	RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND,
			"요청하신 정보를 찾을 수 없습니다."),
	BUSINESS_NOT_FOUND(HttpStatus.NOT_FOUND,
			"사업장을 찾을 수 없습니다."),
	HELD_CARD_SELECTION_EXPIRED(HttpStatus.GONE, "카드 선택 시간이 만료되었습니다. 다시 조회해 주세요."),
	HELD_CARD_SELECTION_USED(HttpStatus.CONFLICT, "이미 사용한 카드 선택입니다."),
	DATA_SOURCE_NOT_FOUND(HttpStatus.NOT_FOUND,
			"데이터 소스를 찾을 수 없습니다."),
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
	/**
	 * Simulation 접수 계층 장애 — commit 확인 불가 (계약 §장애 응답).
	 * DB commit 이 없었다고 단정하지 않는다. Client 는 같은 키·같은 본문으로 재요청한다.
	 */
	SIMULATION_INTAKE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE,
			"접수 여부를 확인하지 못했습니다. 다시 시도해 주세요."),
	/** 같은 Idempotency-Key 로 다른 요청 본문이 왔다 (FR-JOB-006). Simulation 판정을 그대로 전달한다. */
	IDEMPOTENCY_KEY_REUSED(HttpStatus.CONFLICT,
			"같은 요청 키로 다른 내용이 접수되었습니다. 새 요청으로 다시 시도해 주세요."),
	STORE_LIMIT_EXCEEDED(HttpStatus.CONFLICT,
			"사업장에 등록할 수 있는 매장 수를 초과했습니다."),
	/** 미등록·타 사업장 Job (FR-JOB-004). 타 사업장도 403 이 아니라 404 다. */
	JOB_NOT_FOUND(HttpStatus.NOT_FOUND,
			"작업을 찾을 수 없습니다."),
	OPTIMIZATION_NOT_FOUND(HttpStatus.NOT_FOUND,
			"탐색 결과를 찾을 수 없습니다."),
	/** 사용자 재시도는 FAILED + retryable=true 에서만 허용된다 (FR-JOB-005). */
	JOB_NOT_RETRYABLE(HttpStatus.CONFLICT,
			"다시 시도할 수 없는 작업입니다."),
	/** 성공·실패가 먼저 확정된 Job 은 취소할 수 없다 (FR-JOB-008). */
	JOB_ALREADY_FINISHED(HttpStatus.CONFLICT,
			"이미 완료된 작업은 취소할 수 없습니다."),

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
	TWIN_NOT_FOUND(HttpStatus.NOT_FOUND,
			"아직 분석 결과가 없습니다."),
	TWIN_VERSION_NOT_FOUND(HttpStatus.NOT_FOUND,
			"요청한 분석 버전을 찾을 수 없습니다."),
	BASELINE_NOT_READY(HttpStatus.NOT_FOUND,
			"기본 예상이 아직 준비되지 않았습니다."),
	TWIN_BUILD_ALREADY_RUNNING(HttpStatus.CONFLICT,
			"이미 분석이 진행 중입니다."),
	UNCONFIRMED_CANDIDATES_EXIST(HttpStatus.UNPROCESSABLE_ENTITY,
			"반복 거래 후보를 먼저 확인해 주세요."),
	SCENARIO_DRAFT_LIMIT_EXCEEDED(HttpStatus.CONFLICT,
			"저장하지 않은 시나리오가 너무 많습니다. 정리 후 다시 시도해 주세요."),
	ACTIVE_SCENARIO_NOT_DELETABLE(HttpStatus.CONFLICT,
			"목표로 적용한 계획은 삭제할 수 없습니다."),
	ARCHIVED_COPY_NOT_ALLOWED(HttpStatus.UNPROCESSABLE_ENTITY,
			"보관된 계획은 복제할 수 없습니다."),
	NO_ACTIVE_CARD(HttpStatus.UNPROCESSABLE_ENTITY, "실행할 카드를 추가해 주세요."),
	SIMULATION_ALREADY_RUNNING(HttpStatus.CONFLICT,
			"이미 계산이 진행 중입니다."),
	UNSUPPORTED_FILE_TYPE(HttpStatus.BAD_REQUEST, "지원하지 않는 파일 형식입니다."),
	FILE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "파일 크기 제한을 초과했습니다."),
	VALIDATION_NOT_FOUND(HttpStatus.NOT_FOUND, "검증 결과가 없거나 만료되었습니다."),
	IMPORT_HAS_ERROR_ROWS(HttpStatus.UNPROCESSABLE_ENTITY, "파일에 오류 행이 있습니다."),
	IMPORT_NO_VALID_ROWS(HttpStatus.UNPROCESSABLE_ENTITY, "실행할 정상 행이 없습니다."),
	DUPLICATE_IMPORT(HttpStatus.CONFLICT,
			"이미 업로드한 파일입니다."),
	/** 시연 정산 불러오기 — 은행 수집의 시드 근거가 아직 없다. 은행 수집 뒤 다시 부른다. */
	SEED_SOURCE_NOT_COLLECTED(HttpStatus.CONFLICT,
			"계좌 수집이 끝난 뒤 정산 자료를 불러올 수 있습니다."),
	/** 반복 후보가 없거나 현재 매장 범위 밖이다 (REC-02·REC-03). */
	CANDIDATE_NOT_FOUND(HttpStatus.NOT_FOUND,
			"반복 거래 후보를 찾을 수 없습니다."),
	/** 이미 확인·수정·제외한 반복 후보를 다시 처리하려 했다 (REC-02). */
	CANDIDATE_ALREADY_PROCESSED(HttpStatus.CONFLICT,
			"이미 처리한 후보입니다."),
	INCOMPLETE_CARD_EXISTS(HttpStatus.UNPROCESSABLE_ENTITY,
			"필수값이 입력되지 않은 카드가 있어 실행할 수 없습니다."),
	CARD_LOCKED(HttpStatus.UNPROCESSABLE_ENTITY,
			"잠긴 카드는 변경할 수 없습니다."),
	/** 확정 일정의 실행 월 2개 이상·허용 범위 위반 (CARD-02·03·07). Simulation 과 같은 문구다. */
	INVALID_EXECUTION_MONTHS(HttpStatus.UNPROCESSABLE_ENTITY,
			"실행 월을 확인해 주세요. 카드는 한 번만 실행하며 여러 달은 후보로 저장합니다."),
	/** 구형 분모·기간 재확인 필요 (CARD-03). Simulation 과 같은 문구다. */
	LEGACY_CARD_RECONFIRMATION_REQUIRED(HttpStatus.UNPROCESSABLE_ENTITY,
			"이전에 저장한 카드의 유형·기준·기간을 다시 확인해 주세요."),
	/** 자동 배치 대상 카드가 없다 (CARD-06 동기 경로). Simulation 과 같은 문구다. */
	NO_SEARCHABLE_VARIABLE(HttpStatus.UNPROCESSABLE_ENTITY,
			"자동 배치할 수 있는 카드가 없습니다. 카드의 실행 월 위임 여부를 확인해 주세요."),
	/** 제약을 만족하는 배치가 없다 (CARD-06 동기 경로). 실패가 아니라 제약 완화 안내 대상이다. */
	NO_VALID_PLACEMENT(HttpStatus.UNPROCESSABLE_ENTITY,
			"현금 부족 없이 만족하는 배치를 찾지 못했습니다."),
	SEARCH_SPACE_TOO_LARGE(HttpStatus.UNPROCESSABLE_ENTITY,
			"조건이 너무 많아 계산할 수 없습니다. 조건을 줄여 주세요."),
	FILE_COLUMN_MISSING(HttpStatus.UNPROCESSABLE_ENTITY,
			"파일에 필요한 항목이 없습니다."),
	/** PREVIEW 결과는 저장·비교·알림 판정에 쓸 수 없다 (BR-016). */
	PREVIEW_RESULT_NOT_SAVABLE(HttpStatus.UNPROCESSABLE_ENTITY,
			"미리보기 결과는 저장할 수 없습니다."),
	/** AI-06 — 없거나 남의 사업장 결과. Simulation 의 같은 이름·같은 상태다. */
	RESULT_NOT_FOUND(HttpStatus.NOT_FOUND,
			"계산 결과를 찾을 수 없습니다."),
	/** AI-06 — PREVIEW 결과는 설명하지 않는다. 404 가 아니라 409 다 (결과는 있다). */
	EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW(HttpStatus.CONFLICT,
			"미리보기 결과는 설명을 제공하지 않습니다. 결과를 저장한 뒤 다시 시도해 주세요."),
	/** AI-11·AI-15 — 일반 API rate limit 과 분리해 화면의 다른 수치 조회는 유지한다. */
	AI_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS,
			"AI 요청이 많습니다. 잠시 후 다시 시도해 주세요."),
	/** AI-11 — 상태 변경·금융 실행처럼 답변 범위를 벗어난 요청. */
	QUESTION_OUT_OF_SCOPE(HttpStatus.UNPROCESSABLE_ENTITY,
			"이 질문은 답변할 수 있는 범위를 벗어납니다."),
	/** AI-11 — 질문에 필요한 근거를 하나도 조회할 수 없다. */
	AI_CAPABILITY_UNAVAILABLE(HttpStatus.UNPROCESSABLE_ENTITY,
			"질문에 필요한 데이터를 사용할 수 없습니다. 연결 상태를 확인해 주세요."),
	AI_SCHEMA_ERROR(HttpStatus.BAD_GATEWAY,
			"자동 정리에 실패했습니다. 직접 입력해 주세요."),
	/**
	 * CARD-10 — 외부 자료를 쓰겠다고 했는데 동의·허용 출처 계약이 아직 없다.
	 *
	 * <p>조용히 {@code false} 로 처리하지 않는다. 그러면 {@code true} 를 보낸 클라이언트가
	 * 외부 자료가 반영됐다고 오해한다.
	 *
	 * <p><b>이 코드는 {@code useExternalContext} 전용이다.</b> AI 계층이 빈 추천이나 미지원
	 * 유형으로 실패한 것은 {@code 200 UNAVAILABLE} 이지 {@code 422} 가 아니다 — 같은 코드로
	 * 내보내면 화면이 "동의가 필요하다" 와 "AI 가 실패했다" 를 구분할 수 없다.
	 */
	EXTERNAL_CONTEXT_CONSENT_REQUIRED(HttpStatus.UNPROCESSABLE_ENTITY,
			"외부 자료를 이용하려면 동의가 필요합니다."),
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
