package com.ssafy.apseogage.simulation.ai.toolgateway.application;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SanitizedToolCall;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * LLM 이 제안한 범위를 <b>버린다</b> (FR-AI-016, NFR-007).
 *
 * <p>이 클래스가 하는 일은 하나다 — {@code businessId} 같은 예약 파라미터를 걷어내는 것.
 * 그 뒤로 범위는 {@link AiRequestContext} 에서만 온다.
 *
 * <p><b>왜 거절이 아니라 폐기인가.</b> 모델이 습관적으로 범위를 실어 보내는 것은 흔하다.
 * 그걸 오류로 만들면 정상 질문이 실패하고, 사용자는 이유를 알 수 없다.
 * 값을 신뢰하지 않으면 그것으로 충분하고, 시도한 흔적만 감사에 남긴다.
 *
 * <p><b>DB 권한으로는 이걸 막을 수 없다.</b> PostgreSQL 권한은 스키마 단위이고
 * 사업장 단위가 아니다. {@code simulation_app} 계정은 모든 사업장의 행을 볼 수 있다.
 * 사업장 격리는 여기서, 애플리케이션 계층에서 지켜진다.
 */
@Component
public class OwnershipGuard {

	/**
	 * 예약 파라미터를 제거하고 실행 가능한 형태로 바꾼다.
	 *
	 * <p>{@code context} 를 인자로 받지만 값을 꺼내 파라미터에 넣지는 않는다 —
	 * Tool 구현체가 {@code context} 를 직접 받으므로 옮겨 담을 이유가 없고,
	 * 옮기면 그 값이 다시 Map 을 타고 흐르면서 신뢰 경계가 흐려진다.
	 */
	public SanitizedToolCall enforce(AiRequestContext context, ToolCallRequest request) {
		if (context == null) {
			throw new IllegalArgumentException("범위 없이 Tool 을 실행할 수 없다");
		}

		Map<String, String> kept = new LinkedHashMap<>();
		Set<String> dropped = new LinkedHashSet<>();

		request.parameters().forEach((name, value) -> {
			if (ToolCode.RESERVED_PARAMETERS.contains(name)) {
				dropped.add(name);
			} else {
				kept.put(name, value);
			}
		});

		return new SanitizedToolCall(request.toolCode(), kept, dropped);
	}
}
