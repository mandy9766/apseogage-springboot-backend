package com.ssafy.apseogage.financial.common.error;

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
	INVALID_DATE_RANGE(HttpStatus.BAD_REQUEST,
			"조회 기간을 확인해 주세요."),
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
	/** BE-017 · {@code SET-03}. 연결할 이벤트가 없거나 이 범위 밖이다. */
	EVENT_NOT_FOUND(HttpStatus.NOT_FOUND,
			"거래를 찾을 수 없습니다."),
	/** BE-017 · {@code SET-04}. 해제할 대사 링크가 없거나 이 범위 밖이다. */
	RECONCILIATION_NOT_FOUND(HttpStatus.NOT_FOUND,
			"대사 내역을 찾을 수 없습니다."),
	/**
	 * BE-017 · {@code SET-03}. 이미 연결됐다.
	 *
	 * <p>같은 쌍을 두 번 연결하는 것과, 그 입금이 다른 예정에 이미 붙어 있는 것 둘 다다.
	 * 앞은 V21 의 {@code (expectation, event)} 유니크가, 뒤는 V24 의 입금 유니크가 막는다.
	 */
	ALREADY_RECONCILED(HttpStatus.CONFLICT,
			"이미 연결된 정산 건입니다."),
	/**
	 * BE-017 · {@code SET-03}. 허용 오차를 넘겨 연결하려는데 사유가 없다.
	 *
	 * <p>사유가 있으면 연결한다 — 그것이 수동 연결의 존재 이유이고, 자동 매칭이
	 * {@code AMOUNT_MISMATCH} 로 남긴 것을 사람이 확정하는 경로다 ({@code set.md} SET-03).
	 */
	RECONCILIATION_AMOUNT_MISMATCH(HttpStatus.UNPROCESSABLE_ENTITY,
			"금액 차이가 허용 범위를 넘습니다. 연결 사유를 입력해 주세요."),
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
	TWIN_BUILD_ALREADY_RUNNING(HttpStatus.CONFLICT, "이미 분석이 진행 중입니다."),
	UNCONFIRMED_CANDIDATES_EXIST(HttpStatus.UNPROCESSABLE_ENTITY, "반복 거래 후보를 먼저 확인해 주세요."),
	ASSUMPTION_NOT_CONFIRMED(HttpStatus.UNPROCESSABLE_ENTITY, "기본 예상 가정을 확인해 주세요."),
	SCENARIO_DRAFT_LIMIT_EXCEEDED(HttpStatus.CONFLICT,
			"저장하지 않은 시나리오가 너무 많습니다. 정리 후 다시 시도해 주세요."),
	SIMULATION_ALREADY_RUNNING(HttpStatus.CONFLICT,
			"이미 계산이 진행 중입니다."),
	/** 거래를 못 찾거나 타 사업장 거래다. 403 을 쓰지 않는다 — 존재를 알려준다. */
	TRANSACTION_NOT_FOUND(HttpStatus.NOT_FOUND,
			"거래를 찾을 수 없습니다."),
	PLANNED_CASHFLOW_REFERENCED(HttpStatus.CONFLICT,
			"분석 이력이 있는 예정은 삭제할 수 없습니다. 기존 분석 이력은 보존됩니다."),
	RULE_NOT_FOUND(HttpStatus.NOT_FOUND,
			"분류 규칙을 찾을 수 없습니다."),
	/** 이미 되돌렸거나 사용자가 만든 규칙이 아니다 — 되돌릴 사용자 결정이 없다. */
	RULE_NOT_REVERTIBLE(HttpStatus.CONFLICT,
			"되돌릴 수 없는 규칙입니다."),
	/**
	 * 확인한 대상과 적용 시점 대상이 다르다 (TX-02).
	 *
	 * <p>건수가 같아도 대상이 교체됐거나 다른 사람이 고쳤으면 여기 걸린다. 아무것도 바꾸지
	 * 않으므로 다시 확인한 뒤 시도하면 된다.
	 */
	CLASSIFICATION_SCOPE_CHANGED(HttpStatus.CONFLICT,
			"확인하신 내용이 그 사이 바뀌었습니다. 다시 확인해 주세요."),
	UNSUPPORTED_FILE_TYPE(HttpStatus.BAD_REQUEST, "지원하지 않는 파일 형식입니다."),
	FILE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "파일 크기 제한을 초과했습니다."),
	VALIDATION_NOT_FOUND(HttpStatus.NOT_FOUND, "검증 결과가 없거나 만료되었습니다."),
	IMPORT_HAS_ERROR_ROWS(HttpStatus.UNPROCESSABLE_ENTITY, "파일에 오류 행이 있습니다."),
	JOB_NOT_FOUND(HttpStatus.NOT_FOUND, "작업을 찾을 수 없습니다."),
	JOB_NOT_RETRYABLE(HttpStatus.CONFLICT, "다시 실행할 수 없는 작업입니다."),
	IMPORT_NO_VALID_ROWS(HttpStatus.UNPROCESSABLE_ENTITY, "실행할 정상 행이 없습니다."),
	DUPLICATE_IMPORT(HttpStatus.CONFLICT,
			"이미 업로드한 파일입니다."),
	/** 시연 정산 불러오기 — 은행 수집의 시드 근거가 아직 없다. 은행 수집 뒤 다시 부른다. */
	SEED_SOURCE_NOT_COLLECTED(HttpStatus.CONFLICT,
			"계좌 수집이 끝난 뒤 정산 자료를 불러올 수 있습니다."),
	/**
	 * 반복 후보를 찾을 수 없다 (REC-02·REC-03).
	 *
	 * <p>매장 불일치의 {@code RESOURCE_NOT_FOUND} 와 나눈다 — 그쪽은 "이 경로로 볼 수 있는
	 * 매장이 아니다" 이고 이쪽은 "그 후보가 없다" 다. 둘 다 {@code 404} 라 존재 여부는
	 * 새지 않는다.
	 */
	CANDIDATE_NOT_FOUND(HttpStatus.NOT_FOUND,
			"반복 거래 후보를 찾을 수 없습니다."),
	/** 이미 확인·수정·제외한 후보를 다시 처리하려 했다 (REC-02, FR-NORM-006). */
	CANDIDATE_ALREADY_PROCESSED(HttpStatus.CONFLICT,
			"이미 처리한 후보입니다."),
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

	// ─────────────────────────────────────────────────────────
	// 데이터 소스 연결 (ds.md DS-01~06 · 규약 §8.4)
	//
	// BE-003 이 추가했다. DS-07·08(계좌 소유 확인 발급)은 BE-004 범위라
	// BANK_ACCOUNT_VERIFICATION_FAILED · _ATTEMPTS_EXCEEDED 는 여기 없다 —
	// 발급 경로를 만들 때 그쪽에서 추가한다.
	//
	// BUSINESS_NOT_FOUND 도 없다. Financial 은 core.business 를 읽지 않으므로
	// (ArchUnit noCrossServiceDependency · CLAUDE.md §6) "사업장이 없다"를 판정할
	// 수단이 없다. Gateway 가 Ownership 을 판정해 X-Business-Id 를 넘기는 시점에
	// 이미 존재가 확인된 것이고, 소스 0건은 정상 신규 사업장이므로 200 빈 배열이다.
	// ─────────────────────────────────────────────────────────

	/**
	 * 데이터 소스 없음 (DS-03·04·05).
	 *
	 * <p>공통 {@link #RESOURCE_NOT_FOUND} 와 나눠 쓴다 — 화면이 "목록 새로고침"과
	 * "연결 화면으로 이동"을 구분해야 한다.
	 *
	 * <p><b>타 사업장 자원도 이 코드다</b> (규약 §2). 403 을 주면 그 자원이 존재한다는
	 * 사실이 새어 나간다. DS-04 에서는 소유 확인 ID 가 타 사업장·타 사용자 것일 때도
	 * 같은 코드로 답한다.
	 */
	HELD_CARD_SELECTION_EXPIRED(HttpStatus.GONE, "카드 선택 시간이 만료되었습니다. 다시 조회해 주세요."),
	HELD_CARD_SELECTION_USED(HttpStatus.CONFLICT, "이미 사용한 카드 선택입니다."),
	DATA_SOURCE_NOT_FOUND(HttpStatus.NOT_FOUND,
			"데이터 소스를 찾을 수 없습니다."),

	/** 동일 유형·계좌가 이미 연결됨 (DS-02). {@code DISCONNECTED} 소스도 여기 걸리고 재연결(DS-04)로 안내한다. */
	DATA_SOURCE_ALREADY_CONNECTED(HttpStatus.CONFLICT,
			"이미 연결된 데이터 소스입니다."),

	/**
	 * 재연결할 수 없는 상태·대상 (DS-04, 규약 §8.4).
	 *
	 * <p>{@code FAILED}·{@code DISCONNECTED} 가 아니거나, 새 자격 증명이 기존 소스와
	 * 다른 유형·adapterMode·provider·외부 자원을 가리킬 때다. 어느 쪽이든
	 * <b>기존 상태를 바꾸지 않는다.</b>
	 */
	DATA_SOURCE_NOT_RECONNECTABLE(HttpStatus.CONFLICT,
			"지금은 재연결할 수 없는 소스입니다."),

	/** POS 는 DS-04 로 재연결하지 않는다 (규약 §8.5). POS-05 에 {@code reconnectDataSourceId} 를 보내는 흐름으로 안내한다. */
	POS_RECONNECT_REQUIRES_CONFIRMATION(HttpStatus.CONFLICT,
			"POS는 새 연결 확인에서 사업장 정보를 다시 확인해야 합니다."),

	/**
	 * 이미 연결에 사용한 계좌 소유 확인 ID (DS-02·04, 규약 §8.4).
	 *
	 * <p>판정 근거는 {@code account_verification.used_at} 이다. 소비는 DataSource
	 * 생성·갱신과 같은 트랜잭션에서 일어나고, DDL 의
	 * {@code account_verification_consumption_ck} 가 그것을 강제한다.
	 */
	BANK_ACCOUNT_VERIFICATION_ALREADY_USED(HttpStatus.CONFLICT,
			"이미 연결에 사용한 계좌 확인입니다."),

	/**
	 * 같은 Idempotency-Key 를 다른 요청 내용에 재사용 (DS-02·04, REC-03, 규약 §8.4).
	 * 같은 내용이면 오류가 아니라 기존 자원을 200 으로 돌려준다.
	 */
	IDEMPOTENCY_KEY_REUSED(HttpStatus.CONFLICT,
			"같은 요청 키로 다른 내용을 보냈습니다."),

	/** 계좌 소유 확인 만료 (DS-02·04, 규약 §8.4). {@code 404} 가 아니라 {@code 410} 인 이유는 "있었지만 지났다"를 화면이 다르게 안내해야 하기 때문이다. */
	BANK_ACCOUNT_VERIFICATION_EXPIRED(HttpStatus.GONE,
			"계좌 확인 시간이 만료되었습니다. 다시 확인해 주세요."),

	/** 소유 확인을 마치지 않고 연결·재연결 시도 (DS-02·04, 규약 §8.4). DataSource 를 만들지 않는다. */
	BANK_ACCOUNT_NOT_VERIFIED(HttpStatus.UNPROCESSABLE_ENTITY,
			"계좌 소유 확인을 먼저 완료해 주세요."),

	// ─────────────────────────────────────────────────────────
	// 계좌 소유 확인 발급 (ds.md DS-07·DS-08)
	//
	// BE-003 이 "발급 경로를 만들 때 그쪽에서 추가한다" 고 남겨 둔 두 개다.
	// 상태코드는 BANK_ACCOUNT_NOT_VERIFIED(422) 와 겹치지만 code 가 다르다 —
	// 클라이언트는 message 가 아니라 code 로 분기하므로(이 enum 의 첫 번째 규칙)
	// 겹치는 상태코드를 이유로 재사용하지 않는다.
	// ─────────────────────────────────────────────────────────

	/**
	 * 인증값 불일치 (DS-08).
	 *
	 * <p>{@link #BANK_ACCOUNT_NOT_VERIFIED} 와 <b>다른 뜻이다.</b> 그쪽은 "아직 확인을
	 * 안 했다"(DS-02·04 가 낸다)이고 이것은 "확인 중인데 값이 틀렸다"(DS-08 이 낸다)다.
	 * 화면이 전자에는 확인 화면으로 보내고 후자에는 남은 횟수와 재입력을 안내한다.
	 *
	 * <p>기대 인증값은 어디에도 싣지 않는다. 남은 횟수만 알려준다 (ds.md DS-08 §3).
	 */
	BANK_ACCOUNT_VERIFICATION_FAILED(HttpStatus.UNPROCESSABLE_ENTITY,
			"인증번호가 일치하지 않습니다. 다시 확인해 주세요."),

	/**
	 * 허용 시도 횟수 초과 (DS-08, OI-017).
	 *
	 * <p>공통 {@link #RATE_LIMITED} 와 나눠 쓴다. 공통 제한은 "잠시 후 다시" 지만
	 * 이것은 <b>다시 눌러도 같은 답</b>이고 새 소유 확인을 시작해야 풀린다.
	 * 한 코드로 합치면 화면이 "재시도" 와 "재발급" 을 구분할 수 없다.
	 *
	 * <p>제공자가 막아 주지 않는다 — 틀린 코드 6회 연속이 전부 통과했다
	 * ({@code samples/ssafy-poc-findings.md} §4). 이 코드는 우리가 만든 방어의 출구다.
	 */
	BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS,
			"인증 시도 횟수를 초과했습니다. 계좌 확인을 다시 시작해 주세요."),

	/**
	 * 같은 계좌의 소유 확인이 이미 진행 중 (DS-07).
	 *
	 * <p><b>{@link #IDEMPOTENCY_KEY_REUSED} 를 재사용하지 않는다.</b> 그 코드의 뜻은
	 * "같은 요청 키로 <i>다른 내용</i>을 보냈다" 인데 여기는 "<i>다른 키</i>로 같은 계좌를
	 * 동시에 요청했다" 라 원인이 반대다. 클라이언트는 {@code code} 로 분기하므로 한 코드에
	 * 두 원인을 담으면 안내 문구를 만들 수 없다 — BE-003 이 {@link #EXTERNAL_AUTH_FAILED} 를
	 * {@link #EXTERNAL_TOKEN_EXPIRED} 로 대체하지 않은 것과 같은 이유다.
	 *
	 * <p>이 코드가 필요한 이유는 {@code openAccountAuth} 가 <b>실제 1원 입금을 만들고
	 * 되돌릴 수단이 없기 때문</b>이다. 동시 요청 2건을 통과시키면 사용자 계좌에 1원이
	 * 2건 남고 코드도 2개가 되어, 어느 것을 넣어야 하는지 알 수 없게 된다.
	 *
	 * <p>재시도는 즉시 가능하다 — 앞선 요청이 끝나면 같은 계좌의 유효한 {@code PENDING}
	 * 요청을 {@code 200} 으로 복원받는다.
	 */
	BANK_ACCOUNT_VERIFICATION_IN_PROGRESS(HttpStatus.CONFLICT,
			"같은 계좌의 인증이 진행 중입니다. 잠시 후 다시 확인해 주세요."),

	/**
	 * 검증이 가리키는 계좌가 제공자 목록에서 사라졌다 (DS-08).
	 *
	 * <p><b>{@link #RESOURCE_NOT_FOUND} 를 재사용하지 않는다.</b> {@code ds.md} DS-08 에서
	 * 그 코드는 "확인 ID가 없거나 타 사업장 요청" 이라는 <b>다른 뜻</b>으로 이미 쓰인다.
	 * 여기는 확인 ID 가 멀쩡히 있고 계좌 쪽이 없어진 경우다.
	 *
	 * <p>둘을 합치면 사용자가 할 행동을 고를 수 없다 — 전자는 "잘못된 링크" 이고
	 * 후자는 "계좌를 해지했거나 제공자 계정에서 뺐다" 이므로 처음부터 다시 해야 한다.
	 * 제공자 장애({@link #EXTERNAL_PROVIDER_UNAVAILABLE}, 502)와도 구분된다 —
	 * 그쪽은 기다리면 되고 이쪽은 기다려도 소용없다.
	 *
	 * <p>이 상태는 {@code account_verification} 에 계좌번호 원문을 저장하지 않기 때문에
	 * 생긴다 — DS-08 이 제공자 목록을 다시 읽어 계좌를 찾는다 (OI-037).
	 */
	BANK_ACCOUNT_NO_LONGER_AVAILABLE(HttpStatus.NOT_FOUND,
			"연결하려던 계좌를 더 이상 찾을 수 없습니다. 계좌 확인을 다시 시작해 주세요."),

	/**
	 * 외부 제공자 인증 실패·인가 코드 만료 (DS-02·04).
	 *
	 * <p>{@link #EXTERNAL_TOKEN_EXPIRED} 를 재사용하지 않는다 — 코드는 한 번 쓰면
	 * 다른 의미로 쓰지 않는다는 이 enum 의 규칙이고, {@code ds.md} 가 별도 코드로 정의한다.
	 */
	EXTERNAL_AUTH_FAILED(HttpStatus.UNAUTHORIZED,
			"연동 인증이 만료되었습니다. 다시 연결해 주세요."),

	/**
	 * 외부 금융·POS 제공자 일시 장애 (DS-02·04·06, 규약 §8.4).
	 *
	 * <p>기존 데이터를 지우지 않는다. 화면은 Mock·표준 파일 경로를 대체 수단으로 안내한다.
	 */
	EXTERNAL_PROVIDER_UNAVAILABLE(HttpStatus.BAD_GATEWAY,
			"연동 기관에 연결하지 못했습니다. 잠시 후 다시 시도해 주세요."),

	// ─────────────────────────────────────────────────────────
	// 동기화 접수 (sync.md SYNC-01)
	// ─────────────────────────────────────────────────────────

	/**
	 * 진행 중인 동기화가 이미 있다 (SYNC-01, {@code 409}).
	 *
	 * <p>판정은 사업장 단위다 — 계약이 "진행 중인 동기화 존재" 를 그렇게 말한다.
	 *
	 * <p><b>이 판정은 경합의 심판이 아니다.</b> 동시 접수면 둘 다 "없음" 을 볼 수 있고,
	 * 그때 데이터를 지키는 것은 {@code sync_job_one_running_per_source_uq} 다.
	 * 이 코드는 사용자에게 상황을 빨리 알려주기 위한 것이다.
	 */
	SYNC_ALREADY_RUNNING(HttpStatus.CONFLICT,
			"이미 진행 중인 동기화가 있습니다. 완료된 뒤 다시 시도해 주세요."),

	/**
	 * 수집할 수 있는 연결된 소스가 없다 (SYNC-01, {@code 422}).
	 *
	 * <p>{@code 404} 가 아닌 이유는 사업장은 존재하고 요청 형식도 맞기 때문이다 —
	 * "지금 이 요청을 수행할 수 없는 상태" 이므로 화면은 연결 화면으로 안내해야 한다.
	 *
	 * <p>{@code DISCONNECTED} 소스만 있는 경우도 여기다. 해제된 소스를 수집이 되살리지 않는다.
	 */
	NO_CONNECTED_DATA_SOURCE(HttpStatus.UNPROCESSABLE_ENTITY,
			"연결된 데이터 소스가 없습니다. 먼저 계좌나 POS 를 연결해 주세요.");

	// JOB_NOT_FOUND 는 여기 없다 — BE-009 가 §업무 에 먼저 추가했고 값도 같아서 그쪽을 쓴다.
	// 없는 Job 과 타 사업장 Job 을 같은 코드로 답하는 이유는 NFR-007 이다 —
	// 403 을 내면 그 ID 가 존재한다는 사실이 새어 나간다.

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
