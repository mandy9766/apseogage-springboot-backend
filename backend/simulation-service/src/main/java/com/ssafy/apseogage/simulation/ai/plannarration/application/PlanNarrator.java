package com.ssafy.apseogage.simulation.ai.plannarration.application;

import com.ssafy.apseogage.simulation.ai.plannarration.domain.PlanSafeContext;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryGenerationException;

/**
 * 추천안 설명을 만드는 바깥 세계 ({@code AI-005}).
 *
 * <p>구현이 없을 수 있다. AI Service 주소가 설정되지 않은 배포에서는 빈이 만들어지지
 * 않고, 그때는 설명 없이 탐색 결과만 나간다 ({@code FR-AI-013}).
 */
public interface PlanNarrator {

	/**
	 * @return 검증 전 초안. 두 필드 중 하나라도 비어 있을 수 있다
	 * @throws SummaryGenerationException 호출 실패·시간 초과·빈 응답
	 */
	Draft narrate(PlanSafeContext safe);

	/**
	 * 모델이 돌려준 그대로. <b>아직 아무것도 검증되지 않았다.</b>
	 *
	 * @param tradeOff 감수해야 하는 점
	 * @param actions  실행 행동
	 */
	record Draft(String tradeOff, java.util.List<String> actions) {
	}
}
