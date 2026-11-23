package com.ssafy.apseogage.simulation.ai.toolgateway.application;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * 이 요청에서 그 기능을 쓸 수 있는지 판정한다 (FR-AI-017, BR-045).
 *
 * <p>여기서 막히는 것은 <b>오류가 아니다.</b> 미연동 기능을 물어본 것은 사용자 잘못이 아니고,
 * 외부 자료에 동의하지 않은 것은 정상적인 선택이다. 그래서 예외를 던지지 않고
 * "이유"를 돌려주며, 상위 계층이 그걸 경고로 바꿔 답변과 함께 보여준다.
 *
 * <p><b>동의는 요청 단위다.</b> 대화를 서버에 저장하지 않으므로 (FR-AI-021)
 * "대화 생성 시 고정" 이라는 개념이 없다. 각 질문이 자기 동의 값을 들고 온다.
 * 그래서 답변마다 출처 조건이 그 응답에 함께 기록되어야 추적이 성립한다 (FR-AI-018).
 */
@Component
public class CapabilityGate {

	/**
	 * 호출을 막을 이유를 찾는다.
	 *
	 * @return 막을 이유. 호출해도 되면 {@link Optional#empty()}
	 */
	public Optional<CapabilityReason> blockReason(AiRequestContext context, ToolCode toolCode) {
		CapabilityCode capability = toolCode.capability();

		// 동의를 먼저 본다. 동의가 없으면 가용 상태를 볼 필요가 없고,
		// 가용 상태를 먼저 보면 "연동은 됐지만 동의가 없다"를 미연동으로 잘못 안내한다.
		if (capability.requiresExternalConsent() && !context.allowExternalSources()) {
			return Optional.of(CapabilityReason.EXTERNAL_SOURCE_CONSENT_REQUIRED);
		}

		CapabilityStatus status = context.statusOf(capability);
		if (status.callable()) {
			return Optional.empty();
		}

		return Optional.of(reasonFor(status));
	}

	/**
	 * 조회는 되지만 경고를 함께 남겨야 하는 상태인가.
	 *
	 * <p>{@link CapabilityStatus#DEGRADED} 는 오래된 자료다. 답을 주되 기준 시점을
	 * 함께 표시해야 한다 (FR-AI-018).
	 */
	public Optional<CapabilityReason> degradedReason(AiRequestContext context, ToolCode toolCode) {
		return context.statusOf(toolCode.capability()) == CapabilityStatus.DEGRADED
				? Optional.of(CapabilityReason.DATA_STALE)
				: Optional.empty();
	}

	private static CapabilityReason reasonFor(CapabilityStatus status) {
		return switch (status) {
			case DISABLED_BY_USER -> CapabilityReason.EXTERNAL_SOURCE_CONSENT_REQUIRED;
			// UNAVAILABLE 은 미연동·자료 없음·연결 해제를 모두 포함한다.
			// 컨텍스트를 채우는 쪽이 더 구체적인 상태를 알지만, 여기서는 알 수 없다.
			// 구체적 사유가 필요하면 컨텍스트에 담아 전달하는 것이 옳다.
			case UNAVAILABLE -> CapabilityReason.CAPABILITY_NOT_INTEGRATED;
			case AVAILABLE, DEGRADED ->
					throw new IllegalStateException("호출 가능한 상태에는 막을 이유가 없다: " + status);
		};
	}
}
