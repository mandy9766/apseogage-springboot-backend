package com.ssafy.apseogage.simulation.optimization.application;

import java.time.LocalDate;

/**
 * 저장된 추천안에 Trade-off·실행 행동을 채운다 ({@code AI-005}, {@code S15P21A308-296}).
 *
 * <p><b>왜 포트인가.</b> 구현은 {@code ai..} 에 있는데, 이 메서드를 부르는 곳은 탐색 워커
 * ({@code run.application})다. {@code run..}·{@code engine..} 이 {@code ai..} 를 직접
 * 부르면 {@code ArchitectureRulesTest} 가 빌드를 깬다 — <b>AI 가 만든 숫자가 Engine 입력이
 * 되는 경로를 아예 만들지 않기 위해서다</b> ({@code FR-SIM-014}).
 *
 * <p>이 호출은 그 반대 방향(결과가 확정된 뒤 설명을 덧붙이는 출력 방향)이지만, 규칙은 값이
 * 아니라 <b>의존 방향</b>을 막는다. 방향을 사람이 매번 판단하게 두면 언젠가 반대로 쓰인다.
 * 그래서 인터페이스를 이쪽에 두고 {@code ai..} 가 구현하게 한다.
 */
public interface PlanNarrationPort {

	/**
	 * 탐색 하나의 추천안들에 설명을 채운다.
	 *
	 * <p><b>구현은 어떤 예외도 밖으로 내보내지 않는다.</b> 호출자는 이미 성공한 Job 이다 —
	 * 설명 때문에 그 Job 을 실패로 뒤집으면 사용자는 계산이 끝난 결과를 보지 못한다.
	 */
	void write(long businessId, String optimizationPublicId, LocalDate baseMonth);

	/** AI Service 미연동 배포에서 쓰는 아무것도 하지 않는 구현 ({@code FR-AI-013}). */
	PlanNarrationPort DISABLED = (businessId, optimizationPublicId, baseMonth) -> {
	};
}
