package com.ssafy.apseogage.simulation.optimization.domain;

/**
 * 자동 배치 탐색 결과 상태 4종(BE-033 Spec §7, FR-AI-009, FR-OPT-010).
 *
 * <p>{@link #BEST_IN_REDUCED}를 {@link #OPTIMAL}이라 부르면 안 된다 — AI가 축소한 공간
 * 안에서의 최선일 뿐, 전체 공간을 다 본 것이 아니다.
 */
public enum OptimizationResultState {

	/** Track A(동기) — 전체 탐색공간을 전수 탐색해 끝냄. */
	OPTIMAL,

	/** Track B(비동기) — AI가 줄인 공간 안에서 전수 탐색을 끝냄. 최적이라 부르지 않는다. */
	BEST_IN_REDUCED,

	/** 60초 예산 소진. 그때까지 평가한 후보 중 최선. */
	BEST_SO_FAR,

	/** 하드 제약(Cash Gap)을 만족하는 후보가 0건. 실패가 아니라 충돌 조건·최소 완화 조건을 반환한다. */
	INFEASIBLE
}
