package com.ssafy.apseogage.simulation.ai.toolgateway.application;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * 호출자가 보고 있는 기준 버전이 요청에 고정된 것과 같은지 확인한다 (FR-AI-014).
 *
 * <p>AI-11 계약이 요청에 {@code expectedBasis} 를 두고 어긋나면 {@code 409 VERSION_CONFLICT}
 * 를 반환하도록 정의한다. 여기서 같은 판정을 한다.
 *
 * <p><b>왜 최신으로 갈아끼우지 않는가.</b> 사용자가 보고 있는 화면은 그 시점의 Twin 이다.
 * 답변만 최신으로 계산하면 화면의 숫자와 답변의 숫자가 달라지고, 사용자는 어느 쪽을
 * 믿어야 할지 모른다. AI 경계 가이드 §3.3 — "조용히 섞지 않는다."
 *
 * <p>{@code expectedBasis} 가 없으면 통과시킨다. 모든 호출자가 버전을 주장해야 하는 것은
 * 아니고, 주장하지 않으면 고정된 값이 그대로 쓰인다.
 */
@Component
public class BasisGuard {

	public void enforce(AiRequestContext context, ToolCallRequest request) {
		ToolBasis expected = request.expectedBasis();
		if (expected == null) {
			return;
		}

		ToolBasis fixed = context.basis();
		boolean sameTwin = expected.twinVersion() == fixed.twinVersion();
		boolean sameScenario = Objects.equals(expected.scenarioVersion(), fixed.scenarioVersion());

		if (!sameTwin || !sameScenario) {
			throw new BusinessException(ErrorCode.VERSION_CONFLICT);
		}
	}
}
