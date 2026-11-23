package com.ssafy.apseogage.simulation.ai.toolgateway.domain;

import java.util.EnumMap;
import java.util.Map;

/**
 * Tool 실행의 <b>신뢰 경계</b>. 범위는 전부 여기서만 온다.
 *
 * <p>LLM 도 프롬프트도 이 값을 바꿀 수 없다. Tool 파라미터에 {@code businessId} 를
 * 선언하지 않는 것과 같은 이유다 (FR-AI-016, NFR-007).
 *
 * <p><b>이 값을 누가 채우는가는 아직 정해지지 않았다.</b> Gateway 가 사용자·사업장 문맥을
 * 붙여 전달한다는 것만 architecture-rules §1.1 에 있고, 헤더 이름·서명 방식은 미정이다.
 * Spec {@code E3} 에 3개 안을 적어뒀다. 그래서 이 타입은 값만 들고 있고
 * <b>HTTP 를 모른다</b> — 규약이 정해지면 해석 구현체만 붙인다.
 *
 * @param userId               요청한 사용자
 * @param businessId           권한 경계
 * @param storeId              분석 단위
 * @param scenarioId           이 요청의 기준 계획. 지정하지 않았으면 {@code null}
 * @param basis                고정한 기준 버전
 * @param allowExternalSources 이 요청에서 외부 자료 사용을 허용했는지 (AI-11, 기본 false)
 * @param capabilities         기능별 현재 가용 상태
 */
public record AiRequestContext(
		long userId,
		long businessId,
		long storeId,
		Long scenarioId,
		ToolBasis basis,
		boolean allowExternalSources,
		Map<CapabilityCode, CapabilityStatus> capabilities) {

	public AiRequestContext {
		if (userId <= 0 || businessId <= 0 || storeId <= 0) {
			throw new IllegalArgumentException("userId · businessId · storeId 는 양수다");
		}
		if (basis == null) {
			throw new IllegalArgumentException("기준 버전 없이 Tool 을 호출할 수 없다 (FR-AI-014)");
		}
		if (scenarioId != null && scenarioId <= 0) {
			throw new IllegalArgumentException("scenarioId 는 양수이거나 null 이다");
		}
		capabilities = capabilities == null
				? Map.of()
				: Map.copyOf(new EnumMap<>(capabilities));
	}

	/**
	 * 기능의 가용 상태.
	 *
	 * <p>명시되지 않은 기능은 {@link CapabilityStatus#UNAVAILABLE} 로 본다.
	 * 모르는 것을 "쓸 수 있다"로 기울이면 안 된다 — 미연동 기능이 조용히 호출된다.
	 */
	public CapabilityStatus statusOf(CapabilityCode capability) {
		return capabilities.getOrDefault(capability, CapabilityStatus.UNAVAILABLE);
	}

	public boolean hasScenario() {
		return scenarioId != null;
	}
}
