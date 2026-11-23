package com.ssafy.apseogage.simulation.ai.whatif.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.whatif.domain.CollectedPlan;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 모은 조건({@code collect}) — 가드를 통과한 값만, 서버가 찾거나 가정한 값은 비운다
 * (Spec 2026-09-27-chat-agent-and-area-insights).
 */
class WhatIfCollectTest {

	private static Map<String, Object> payload(String status) {
		Map<String, Object> p = new LinkedHashMap<>();
		p.put("presetId", "hire-part-timer");
		p.put("title", "알바 채용");
		p.put("status", status);
		return p;
	}

	@Test
	@DisplayName("되묻기 — 도구가 판정한 빠진 항목과 사장님이 말한 값")
	void needsInput() {
		Map<String, Object> p = payload("NEEDS_INPUT");
		p.put("amount", 1_200_000L);
		p.put("startMonth", null);
		p.put("durationMonths", 3);
		p.put("missing", List.of("START_MONTH"));

		CollectedPlan c = WhatIfAnswers.collect(ToolCode.WHAT_IF_SIMULATE, p);

		assertThat(c).isEqualTo(new CollectedPlan("WHAT_IF_SIMULATE", "알바 채용", "hire-part-timer", 1_200_000L,
				null, 3, List.of("START_MONTH")));
	}

	@Test
	@DisplayName("한도 찾기 — 서버가 찾은 한도 금액·가정한 시작 달·가정한 기간은 싣지 않는다")
	void limitDropsServerValues() {
		Map<String, Object> p = payload("COMPUTED");
		p.put("startMonth", "2026-10");
		p.put("startAssumed", true);
		p.put("durationMonths", 12);
		p.put("durationAssumed", true);
		p.put("limitAmount", 1_500_000L);

		CollectedPlan c = WhatIfAnswers.collect(ToolCode.WHAT_IF_LIMIT, p);

		assertThat(c.amount()).isNull();
		assertThat(c.startMonth()).isNull();
		assertThat(c.durationMonths()).isNull();
		assertThat(c.missing()).isEmpty();
	}

	@Test
	@DisplayName("최적 시작 달 — 서버가 고른 시작 달은 싣지 않고, 말한 금액·기간은 싣는다")
	void bestStartDropsChosenMonth() {
		Map<String, Object> p = payload("COMPUTED");
		p.put("amount", 1_200_000L);
		p.put("durationMonths", 6);
		p.put("durationAssumed", false);
		p.put("best", Map.of("startMonth", "2027-01"));

		CollectedPlan c = WhatIfAnswers.collect(ToolCode.WHAT_IF_BEST_START, p);

		assertThat(c.amount()).isEqualTo(1_200_000L);
		assertThat(c.startMonth()).isNull();
		assertThat(c.durationMonths()).isEqualTo(6);
		assertThat(c.missing()).isEmpty();
	}
}
