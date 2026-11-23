package com.ssafy.apseogage.simulation.run.domain;

/**
 * Worker 실행 실패 분류 (계약 §INF-004 실패와 결과, FR-JOB-005).
 *
 * <p>{@code retryable} 이 사용자 재시도(JOB-03) 허용 여부다. 장애와 사업 결과를 같은 FAILED 로
 * 묶으면 프론트가 의미 없는 재시도 버튼을 띄운다 — 그래서 코드마다 판정을 고정한다.
 *
 * <p>{@code message} 는 사용자에게 그대로 노출된다. 내부 예외·테이블명·스택을 넣지 않는다.
 * 유효 Optimization 후보 0건은 여기 없다 — 그것은 실패가 아니라 SUCCEEDED 결과다 (FR-OPT-010).
 */
public enum JobFailure {

	// ── retryable — 일시 장애. 같은 입력으로 다시 돌리면 성공할 수 있다 ──
	TWIN_SERVICE_UNAVAILABLE(true, "데이터 조회가 일시적으로 지연되고 있습니다. 잠시 후 다시 시도해 주세요."),
	SCENARIO_POLICY_UNAVAILABLE(true, "운영 정책 조회가 일시적으로 지연되고 있습니다. 잠시 후 다시 시도해 주세요."),
	WORKER_INTERRUPTED(true, "계산이 중단되었습니다. 다시 시도해 주세요."),
	JOB_EXECUTION_TIMEOUT(true, "계산 시간이 초과되었습니다. 다시 시도해 주세요."),
	RESULT_SAVE_FAILED(true, "결과 저장에 실패했습니다. 다시 시도해 주세요."),

	// ── not retryable — 입력·버전 문제. 같은 입력으로 다시 돌려도 결과가 같다 ──
	INVALID_JOB_INPUT(false, "계산 입력이 올바르지 않습니다. 시나리오를 확인해 주세요."),
	SNAPSHOT_NOT_FOUND(false, "기준 데이터 버전을 찾을 수 없습니다. 최신 데이터로 다시 실행해 주세요."),
	UNSUPPORTED_INPUT_VERSION(false, "지원하지 않는 입력 형식입니다."),
	UNSUPPORTED_ENGINE_VERSION(false, "지원하지 않는 계산 버전입니다."),
	ENGINE_EXECUTION_FAILED(false, "계산 중 오류가 발생했습니다. 조건을 확인해 주세요."),
	/**
	 * QA-009 — 백테스트 학습 입력에 검증 구간 데이터가 섞였다 (FR-BT-004,
	 * {@code LeakageGuard}). 사용자가 조건을 고쳐 해결할 수 있는 것이 아니라 개발자가 고쳐야
	 * 하는 결함이라 {@code ENGINE_EXECUTION_FAILED} 의 "조건을 확인해 주세요" 문구를 재사용하지
	 * 않는다 — 다른 원인의 실패와 뭉치면 "정확히 이 실패로 끝났다"는 테스트 단언이 무의미해진다.
	 */
	FUTURE_DATA_LEAKAGE_DETECTED(false, "검증 구간 데이터가 학습 입력에 섞였습니다. 관리자에게 문의해 주세요.");

	private final boolean retryable;
	private final String message;

	JobFailure(boolean retryable, String message) {
		this.retryable = retryable;
		this.message = message;
	}

	public boolean retryable() {
		return retryable;
	}

	public String message() {
		return message;
	}
}
