package com.ssafy.apseogage.simulation.ai.chat.domain;

import java.time.OffsetDateTime;

/**
 * 질문의 기준 시점 ({@code AI-14} 응답의 {@code basis}).
 *
 * <p><b>이 값이 그대로 {@code AI-11} 의 {@code expectedBasis} 가 된다</b>
 * ({@code OQ-020}). 화면은 이것을 받아 질문에 실어 보내고, 서버는 조회 후 실제 버전과
 * 대조해 다르면 {@code 409} 를 낸다.
 *
 * <p><b>화면에 표시하라는 뜻이 아니다.</b> {@code FR-AI-014} 는 기술 식별자·버전을
 * 사용자에게 보이지 않게 하라고 한다 — 전달용 값이고, 표시 여부는 {@code FE-024} 가
 * 판단한다.
 *
 * @param twinVersion     최신 확정 Twin 의 버전 번호 ({@code version_no}, {@code OQ-014})
 * @param scenarioVersion 기준 계획의 버전. 계획을 지정하지 않았으면 {@code null}
 * @param asOf            데이터 기준 시각
 * @param stale           <b>이 기준이 최신 Twin 보다 오래됐는가</b> — 아래 참조
 */
public record QueryBasis(
		long twinVersion,
		Long scenarioVersion,
		OffsetDateTime asOf,
		boolean stale) {

	/**
	 * 계획 없이 최신 Twin 만 기준으로 삼는다.
	 *
	 * <p><b>{@code stale} 은 항상 {@code false} 다.</b> 기준이 곧 최신이므로 오래됐을 수 없다.
	 */
	public static QueryBasis ofLatestTwin(long twinVersion, OffsetDateTime asOf) {
		return new QueryBasis(twinVersion, null, asOf, false);
	}

	/**
	 * 계획을 기준으로 삼는다.
	 *
	 * <p><b>{@code stale} 의 뜻</b> ({@code OQ-026}). 계약의 정의는 "최신 Twin 보다
	 * 오래됐는지" 인데, {@code AI-14} 는 항상 최신 Twin 을 고정하므로 글자 그대로 읽으면
	 * 이 값은 언제나 {@code false} 이고 계약 §4 의 프런트 처리는 도달할 수 없는 분기가 된다.
	 *
	 * <p>의미가 성립하는 유일한 읽기는 <b>기준 전체(Twin + Scenario)가 최신 Twin 보다
	 * 오래됐는가</b> 다 — 즉 이 계획이 딛고 선 Twin 이 최신보다 낮은가.
	 *
	 * <p>이 판정은 사용자에게 실제로 쓸모가 있다. "이 계획의 숫자는 오래된 자료로
	 * 계산됐다"를 알리고 {@code RES-04} 재평가로 유도한다.
	 *
	 * @param planBaseTwinVersion 그 계획이 계산에 쓴 Twin 버전 번호. 알 수 없으면 {@code null}
	 */
	public static QueryBasis ofScenario(
			long latestTwinVersion,
			OffsetDateTime latestAsOf,
			long scenarioVersion,
			Long planBaseTwinVersion) {

		// 계획의 기준 버전을 알 수 없으면 오래됐다고 단정하지 않는다.
		// 모르는 것을 "오래됐다" 로 기울이면 사용자가 멀쩡한 계획을 다시 계산한다.
		boolean stale = planBaseTwinVersion != null && planBaseTwinVersion < latestTwinVersion;

		return new QueryBasis(latestTwinVersion, scenarioVersion, latestAsOf, stale);
	}
}
