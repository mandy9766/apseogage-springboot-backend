package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.ai.chat.domain.QueryCapability;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolRegistry;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 이 요청에서 어떤 질의 기능을 쓸 수 있는지 판정한다 (Spec 설계 7).
 *
 * <p><b>판정을 요청마다 새로 한다.</b> 외부 자료 동의는 요청 단위이고
 * ({@code FR-AI-017}), 계획 근거는 이 질문이 계획을 지정했는지에 달렸다.
 * 캐시하면 동의하지 않은 질문에 동의한 판정이 적용된다.
 *
 * <p>두 소비자가 있다.
 *
 * <ul>
 *   <li>{@code AI-11}(챗봇) — {@link #resolve(ChatQuestion)} 로 상태만 받는다.
 *       게이트가 Tool 실행을 막는 데 쓴다
 *   <li>{@code AI-14}(질의 가능 범위) — {@link #describe} 로 <b>사유까지</b> 받는다.
 *       화면이 "왜 못 쓰는지" 를 안내해야 한다 ({@code FR-AI-017})
 * </ul>
 */
@Component
public class CapabilityResolver {

	private final ToolRegistry registry;

	public CapabilityResolver(ToolRegistry registry) {
		this.registry = registry;
	}

	/**
	 * 기능별 가용 여부.
	 *
	 * <p>여기서 {@code UNAVAILABLE} 로 판정된 기능은 {@code CapabilityGate} 가 Tool
	 * 실행을 막고, 그 사유가 사용자 경고로 나간다.
	 */
	public Map<CapabilityCode, CapabilityStatus> resolve(ChatQuestion question) {
		Map<CapabilityCode, CapabilityStatus> out = new EnumMap<>(CapabilityCode.class);
		for (QueryCapability capability
				: describe(question.hasScenario(), question.allowExternalSources(), null, null)) {
			out.put(capability.code(), capability.status());
		}
		return out;
	}

	/**
	 * 기능별 가용 여부 <b>와 사유</b> ({@code AI-14} {@code capabilities[]}).
	 *
	 * <p>사유를 하나로 뭉치지 않는 이유: 사용자가 할 수 있는 행동이 다르다. 동의가 없으면
	 * 다시 허용하면 되고, 미연동이면 기다려야 하고, 연결이 끊겼으면 연결 센터로 가야 한다.
	 *
	 * @param hasScenario          기준 계획을 지정했는가
	 * @param allowExternalSources 이 요청에서 외부 자료를 허용했는가. {@code AI-14} 는
	 *                             요청 단위 동의를 받지 않으므로 {@code false} 를 넘긴다
	 * @param twinAsOf             내 가게 금융 데이터의 기준 시각. 모르면 {@code null}
	 * @param scenarioAsOf         기준 계획 버전의 생성 시각. 없으면 {@code null}
	 */
	public List<QueryCapability> describe(
			boolean hasScenario,
			boolean allowExternalSources,
			OffsetDateTime twinAsOf,
			OffsetDateTime scenarioAsOf) {

		List<QueryCapability> out = new ArrayList<>(CapabilityCode.values().length);

		// ── 계획 근거 ─────────────────────────────────────────────
		// 계획을 지정하지 않으면 조회할 대상이 없다.
		//
		// 계약이 reasonCode 를 6개로 못박았는데 "조회할 대상을 지정하지 않았다" 에
		// 해당하는 값이 없다. 가장 가까운 NO_DATA_AVAILABLE 을 쓴다 — 값을 늘리면
		// 프런트가 모르는 코드를 받아 안내 문구를 분기할 수 없다 (OQ-026).
		out.add(hasScenario
				? QueryCapability.available(CapabilityCode.PLAN_RESULT_READ, scenarioAsOf)
				: QueryCapability.unavailable(
						CapabilityCode.PLAN_RESULT_READ, CapabilityReason.NO_DATA_AVAILABLE));

		// ── 내 가게 금융 ──────────────────────────────────────────
		// FIN-I02 연동 여부다. 구현체 빈이 없으면 주소가 설정되지 않은 것이다.
		out.add(registry.lookup(ToolCode.STORE_FINANCIAL_READ).isPresent()
				? QueryCapability.available(CapabilityCode.STORE_FINANCIAL_READ, twinAsOf)
				: QueryCapability.unavailable(
						CapabilityCode.STORE_FINANCIAL_READ,
						CapabilityReason.CAPABILITY_NOT_INTEGRATED));

		// ── 최근 알림 ─────────────────────────────────────────────
		// NOTI-I01 연동 여부다. Notification 주소가 없으면 구현체 빈이 없다.
		out.add(registry.lookup(ToolCode.ALERT_READ).isPresent()
				? QueryCapability.available(CapabilityCode.ALERT_READ, null)
				: QueryCapability.unavailable(
						CapabilityCode.ALERT_READ, CapabilityReason.CAPABILITY_NOT_INTEGRATED));

		// ── 외부 상권 ─────────────────────────────────────────────
		// 동의가 먼저다. 동의하지 않은 사용자에게 "아직 연동되지 않았습니다" 라고 답하면
		// 동의만 하면 쓸 수 있다는 오해를 준다 (Spec 설계 7).
		boolean integrated = registry.lookup(ToolCode.COMMERCIAL_AREA_READ).isPresent();
		if (!integrated) {
			out.add(QueryCapability.unavailable(
					CapabilityCode.COMMERCIAL_AREA_READ,
					CapabilityReason.CAPABILITY_NOT_INTEGRATED));
		} else if (!allowExternalSources) {
			out.add(QueryCapability.unavailable(
					CapabilityCode.COMMERCIAL_AREA_READ,
					CapabilityReason.EXTERNAL_SOURCE_CONSENT_REQUIRED));
		} else {
			// 외부 자료의 기준 시각은 제공 기관이 정한다. 조회 전에는 알 수 없다 (BR-045).
			out.add(QueryCapability.available(CapabilityCode.COMMERCIAL_AREA_READ, null));
		}

		// ── 가정 계산 ─────────────────────────────────────────────
		// 지금 Twin 위에서 계산하므로 기준 시각은 내 가게 금융 데이터와 같다 (Spec 2026-09-26 §E).
		out.add(registry.lookup(ToolCode.WHAT_IF_SIMULATE).isPresent()
				? QueryCapability.available(CapabilityCode.WHAT_IF_SIMULATION, twinAsOf)
				: QueryCapability.unavailable(
						CapabilityCode.WHAT_IF_SIMULATION,
						CapabilityReason.CAPABILITY_NOT_INTEGRATED));

		return List.copyOf(out);
	}

	/** 쓸 수 있는 기능이 하나라도 있는지. 하나도 없으면 {@code 422} 다 ({@code FR-AI-016}, {@code FR-AI-018}). */
	public static boolean anyAvailable(Map<CapabilityCode, CapabilityStatus> capabilities) {
		return capabilities.containsValue(CapabilityStatus.AVAILABLE);
	}
}
