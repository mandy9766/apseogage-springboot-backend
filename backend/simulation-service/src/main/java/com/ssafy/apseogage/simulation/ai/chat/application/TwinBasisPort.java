package com.ssafy.apseogage.simulation.ai.chat.application;

import java.time.OffsetDateTime;

/**
 * {@code FIN-I04} — Twin 기준 버전을 Financial 에게 묻는다.
 *
 * <p><b>왜 포트인가.</b> Simulation 은 {@code financial} 스키마를 읽을 수 없으므로
 * (CLAUDE.md §6) 최신 확정 Twin 의 버전 번호를 스스로 알 수 없다. 그런데
 * {@code AI-14} 는 그 값을 응답에 담아야 하고, {@code AI-11} 은 그것을
 * {@code expectedBasis} 로 필수로 받는다 ({@code OQ-020}, {@code OQ-026}).
 *
 * <p>인터페이스로 분리해 두면 조립 로직({@link QueryContextService})이 HTTP 를 모른다 —
 * 테스트가 스텁으로 기준 버전을 고정할 수 있다.
 */
public interface TwinBasisPort {

	/**
	 * 최신 확정 Twin 의 기준과, (선택) 지정한 Twin 의 버전 번호.
	 *
	 * @param baseTwinVersionId 계획이 딛고 선 Twin 의 <b>내부 PK</b>. Simulation 은
	 *                          {@code scenario_version.base_twin_version_id} 로 PK 만 갖고
	 *                          있어 번호를 모른다 ({@code OQ-014}) — 변환을 Financial 에
	 *                          맡긴다. 필요 없으면 {@code null}
	 * @throws TwinNotReadyException     확정 Twin 이 없다 — {@code 409} 로 올린다
	 * @throws TwinBasisUnavailableException 타임아웃·5xx — {@code 503} 으로 올린다
	 */
	Basis fetch(long userId, long businessId, long storeId, Long baseTwinVersionId);

	/**
	 * @param twinVersion     최신 확정 Twin 의 버전 번호
	 * @param asOf            그 버전의 데이터 기준 시각
	 * @param requestedVersion {@code baseTwinVersionId} 를 준 경우 그 버전의 번호.
	 *                         주지 않았거나 <b>이 매장의 것이 아니면</b> {@code null}
	 */
	record Basis(long twinVersion, OffsetDateTime asOf, Long requestedVersion) {
	}

	/**
	 * 확정 Twin 이 없다.
	 *
	 * <p>오류가 아니라 "아직 준비되지 않았다" 이지만, {@code AI-14} 에서는 답할 수단이
	 * 없으므로 {@code 409 TWIN_NOT_READY} 로 올린다. <b>빈 기준으로 {@code 200} 을 주지
	 * 않는다</b> — 화면이 그것을 {@code AI-11} 에 넘기면 근거 없는 버전으로 답한다.
	 */
	class TwinNotReadyException extends RuntimeException {
		public TwinNotReadyException(String message) {
			super(message);
		}
	}

	/** Financial 미연동·타임아웃·5xx. 진입 자체가 불가능하므로 부분 성공이 없다. */
	class TwinBasisUnavailableException extends RuntimeException {
		public TwinBasisUnavailableException(String message, Throwable cause) {
			super(message, cause);
		}

		public TwinBasisUnavailableException(String message) {
			super(message);
		}
	}
}
