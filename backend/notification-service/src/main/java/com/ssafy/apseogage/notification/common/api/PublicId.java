package com.ssafy.apseogage.notification.common.api;

import com.github.f4b6a3.ulid.UlidCreator;
import java.util.Objects;

/**
 * API 가 노출하는 공개 식별자 (API 공통규약 §5).
 *
 * <p>형식은 {@code {접두어}_{ULID}} 다. 예: {@code biz_01JAV8Q3M7XKPZ9WY2RTBCDEF}
 *
 * <p><b>내부 PK(BIGINT)를 밖에 노출하지 않는다.</b>
 * <ul>
 *   <li>{@code /businesses/1} 이면 {@code /businesses/2} 를 찍어보게 된다.
 *       권한은 막히지만(404) 시도 자체를 줄이는 편이 낫다
 *   <li>로그에 {@code 42} 만 있으면 무엇의 42 인지 알 수 없다.
 *       {@code scn_01JG2...} 는 시나리오라는 것이 바로 보인다
 * </ul>
 *
 * <p>UUID 가 아니라 ULID 인 이유: 26자로 짧고 앞 10자가 <b>생성 시각(밀리초)</b>이다.
 * 시간순으로 뭉쳐 쌓이므로 UUID v4 처럼 인덱스 전체에 흩어지지 않는다.
 *
 * <p>다만 <b>같은 밀리초 안에서는 순서가 보장되지 않는다.</b> 뒤 16자가 난수이기 때문이다.
 * 단조 증가 버전({@code getMonotonicUlid})도 있지만 쓰지 않는다 —
 * 연속 발급된 ID 를 추측할 수 있게 되어, 내부 PK 를 숨긴 이유가 무색해진다.
 *
 * <p>접두어는 {@link Prefix} 한 곳에서만 정의한다.
 * 문자열을 코드에 흩뿌리면 오타가 나고, 그 오타는 DB 에 저장된 뒤에 발견된다.
 */
public record PublicId(String value) {

	/** 접두어와 ULID 26자를 포함한 길이. DDL 의 VARCHAR(40) 과 맞춘다. */
	public static final int MAX_LENGTH = 40;

	private static final int ULID_LENGTH = 26;

	public PublicId {
		Objects.requireNonNull(value, "value");
		if (value.length() > MAX_LENGTH) {
			throw new IllegalArgumentException(
					"public_id 가 " + MAX_LENGTH + "자를 넘는다: " + value);
		}
	}

	/** 새 식별자를 만든다. */
	public static PublicId generate(Prefix prefix) {
		return new PublicId(prefix.value() + UlidCreator.getUlid().toString());
	}

	/**
	 * 외부에서 들어온 문자열을 검증해 감싼다.
	 *
	 * <p>기대한 접두어가 아니면 거부한다. {@code /scenarios/{id}} 에 사업장 ID 가 들어오면
	 * 조회는 어차피 실패하지만, <b>DB 까지 가기 전에</b> 막는 편이 낫다.
	 * 형식이 틀린 값은 400 이지 404 가 아니다.
	 */
	public static PublicId parse(Prefix expected, String raw) {
		if (raw == null || !raw.startsWith(expected.value())) {
			throw new IllegalArgumentException(
					"식별자 형식이 다르다. 기대: " + expected.value() + "…, 실제: " + raw);
		}
		if (raw.length() != expected.value().length() + ULID_LENGTH) {
			throw new IllegalArgumentException("식별자 길이가 다르다: " + raw);
		}
		return new PublicId(raw);
	}

	public boolean hasPrefix(Prefix prefix) {
		return value.startsWith(prefix.value());
	}

	@Override
	public String toString() {
		return value;
	}

	/**
	 * 리소스별 접두어 (API 공통규약 §5).
	 *
	 * <p><b>한 번 정한 접두어는 바꾸지 않는다.</b> 이미 발급된 ID 가 전부 깨진다.
	 *
	 * <p>여기 없는 리소스는 아직 접두어가 정해지지 않은 것이다. 임의로 만들지 말고 팀에 확인한다.
	 */
	public enum Prefix {
		/** 사용자 — core.app_user */
		USER("usr_"),
		/** 로그인 수단 — core.auth_identity */
		AUTH_IDENTITY("aid_"),
		/**
		 * 비밀번호 재설정 Token — core.password_reset_token.
		 *
		 * <p>API 공통규약 §5와 ERD 의 {@code public_id} 주석이 {@code prt_ULID} 로 정해둔 값이다.
		 * 임의로 만든 접두어가 아니다.
		 *
		 * <p>이 ID 는 응답에 나가지 않는다 — AUTH-13 은 접수 여부만, AUTH-14 는 Token 원문만 다룬다.
		 * {@code NOT NULL} 컬럼을 채우고 로그에서 행을 지목하기 위해서만 쓴다.
		 */
		PASSWORD_RESET_TOKEN("prt_"),
		/**
		 * Refresh Token 행 — core.refresh_token.
		 *
		 * <p>행을 지목하는 ID 다. <b>클라이언트에 보내는 Token 원문이 아니다</b> —
		 * 원문은 ULID 가 아닌 난수다 (Auth 의 {@code SecretToken} 참고).
		 */
		REFRESH_TOKEN("rt_"),
		/** 본인인증 — core.user_identity */
		IDENTITY_VERIFICATION("iv_"),
		/** 사업장 — core.business */
		BUSINESS("biz_"),
		/** 매장 — core.store. 새 ERD 추가분이라 규약 표에 없었다 */
		STORE("str_"),

		/** 데이터 소스 — financial.data_source */
		DATA_SOURCE("ds_"),
		/**
		 * 계좌 소유 확인 — financial.account_verification.
		 *
		 * <p>{@code ds.md} 예시는 한때 {@code bav_} 였으나 <b>DDL 주석({@code av_ULID})을
		 * 따른다</b> — DB 계약이 정본이다 (OI-004 를 처리한 방식과 같다). 명세 쪽 예시는
		 * 이 커밋에서 함께 고쳤다.
		 *
		 * <p>발급은 {@code DS-07}·{@code DS-08}(BE-004)이 하고, BE-003 은
		 * {@code DS-02}·{@code DS-04} 에서 <b>파싱만</b> 한다. 그래서 접두어를 지금 고정한다 —
		 * 발급 쪽이 나중에 다른 값을 쓰면 이미 배포된 파싱이 전부 400 을 낸다.
		 */
		ACCOUNT_VERIFICATION("av_"),
		/** 비동기 Job — financial.sync_job · simulation.simulation_job (api-spec/common.md §5) */
		JOB("job_"),
		/** 현금흐름 이벤트 — financial.cash_flow_event */
		CASH_FLOW_EVENT("cfe_"),
		/** 반복 패턴 — financial.recurring_pattern. 후보(rc_)도 같은 테이블이고 status 로 구분한다 */
		RECURRING_PATTERN("rp_"),
		/** 예정 수입·지출 — financial.settlement_expectation */
		SCHEDULE("sch_"),
		/** 정산 예정과 실제 입금의 대사 링크 — financial.settlement_match (BE-016 · set.md SET-02~04) */
		RECONCILIATION("rcn_"),
		/** Import 파일 — financial.import_file */
		IMPORT("imp_"),
		IMPORT_VALIDATION("val_"),
		/** Twin Snapshot — financial.financial_twin_version */
		SNAPSHOT("snp_"),
		/** Diagnostic snapshot — financial.diagnostic_snapshot (existing ERD diag_ULID). */
		DIAGNOSTIC("diag_"),

		/** 시나리오 — simulation.scenario */
		SCENARIO("scn_"),
		/** 저장 당시 평가와 재평가 — simulation.scenario_evaluation (ERD eval_ULID). */
		SCENARIO_EVALUATION("eval_"),
		/** 의사결정·충격 카드 — simulation.scenario_card */
		CARD("card_"),
		/** 카드 효과 — 같은 논리 효과는 버전별 행에서 ID를 유지한다. */
		CARD_EFFECT("effect_"),
		/**
		 * 시뮬레이션 결과 — simulation.simulation_result.
		 *
		 * <p><b>{@code prv_}(PREVIEW) 접두어는 발급하지 않는다</b> — CARD-08 미리보기는 계산해
		 * 응답만 주고 저장하지 않기로 했다 (BE-044, OQ-046 ②). 저장 정책이 바뀌면 그때 추가한다.
		 */
		RESULT("res_"),
		/** 실행 — simulation.simulation_run. 기준 미래도 여기 들어간다 */
		BASELINE("bsl_"),
		/** 백테스트 — simulation.backtest_run */
		BACKTEST("bt_"),
		/** 자동 배치 탐색 실행 — simulation.optimization_run (BE-033, OPT-02 {@code optimizationId}) */
		OPTIMIZATION_RUN("opt_"),
		/** 자동 배치 후보 — simulation.optimization_candidate (BE-033, OPT-02 {@code plans[].planId}) */
		OPTIMIZATION_CANDIDATE("cnd_"),

		/** 알림 — notification.alert */
		ALERT("alt_");

		private final String value;

		Prefix(String value) {
			this.value = value;
		}

		public String value() {
			return value;
		}
	}
}
