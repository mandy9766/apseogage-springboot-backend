package com.ssafy.apseogage.simulation.ai.toolgateway.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * LLM 이 <b>제안한</b> Tool 호출. 아직 실행된 것이 아니다.
 *
 * <p>CLAUDE.md §7 — "LLM 은 Tool 을 선택할 수 있으나 실행 권한을 갖지 않는다."
 * 이 타입은 제안이고, 실행 여부는 Guard 들이 정한다.
 *
 * @param toolCode      제안된 Tool. 문자열은 {@link ToolCode#resolve(String)} 이 이미 걸렀다
 * @param parameters    제안된 파라미터. 예약 이름이 섞여 올 수 있고 그건 폐기된다
 * @param expectedBasis 호출자가 보고 있다고 주장하는 기준 버전. 없으면 {@code null}
 */
public record ToolCallRequest(
		ToolCode toolCode,
		Map<String, String> parameters,
		ToolBasis expectedBasis) {

	public ToolCallRequest {
		if (toolCode == null) {
			throw new IllegalArgumentException("toolCode 는 필수다");
		}
		// LLM 이 준 JSON 에 null 값이 섞여 올 수 있다. Map.copyOf 는 그걸 NPE 로 터뜨려
		// 400 이어야 할 상황을 500 으로 만든다. 값을 그대로 담고
		// ToolCallValidator 가 거절한다 — 모든 ParamRule 이 null 을 받지 않는다.
		parameters = parameters == null
				? Map.of()
				: Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
	}

	public static ToolCallRequest of(ToolCode toolCode) {
		return new ToolCallRequest(toolCode, Map.of(), null);
	}

	public static ToolCallRequest of(ToolCode toolCode, Map<String, String> parameters) {
		return new ToolCallRequest(toolCode, parameters, null);
	}
}
