package com.ssafy.apseogage.simulation.ai.toolgateway.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 예약 파라미터를 걷어낸 호출. {@code OwnershipGuard} 만 만든다.
 *
 * <p>{@code droppedParameters} 를 남기는 이유는 감사다. LLM 이 범위를 실어 보내려 한
 * 흔적은 그 자체로 신호이며, 프롬프트가 바뀌었는지 이상 패턴이 있는지 나중에 볼 수 있다.
 * 값은 남기지 않는다 — 신뢰하지 않는 값을 로그에 옮길 이유가 없다.
 *
 * @param toolCode           실행할 Tool
 * @param parameters         예약 이름이 제거된 파라미터
 * @param droppedParameters  버려진 예약 파라미터 이름
 */
public record SanitizedToolCall(
		ToolCode toolCode,
		Map<String, String> parameters,
		Set<String> droppedParameters) {

	public SanitizedToolCall {
		// null 값을 허용한다 — 거절은 ToolCallValidator 의 몫이다.
		// 여기서 NPE 로 터지면 400 이어야 할 상황이 500 이 된다.
		parameters = parameters == null
				? Map.of()
				: Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
		droppedParameters = droppedParameters == null ? Set.of() : Set.copyOf(droppedParameters);
	}

	public boolean droppedAny() {
		return !droppedParameters.isEmpty();
	}
}
