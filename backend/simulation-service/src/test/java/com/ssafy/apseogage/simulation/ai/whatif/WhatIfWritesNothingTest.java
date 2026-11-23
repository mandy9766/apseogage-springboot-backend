package com.ssafy.apseogage.simulation.ai.whatif;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolExecutor;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import com.ssafy.apseogage.simulation.run.support.StubTwinSnapshotPort;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * 챗봇의 가정 계산은 <b>아무 행도 남기지 않는다</b> (FR-AI-020, Spec 2026-09-26 §E).
 *
 * <p>목으로 "저장 메서드를 부르지 않았다"를 보는 대신 실제 DB 의 {@code simulation} 스키마 <b>모든 테이블</b>
 * 행 수를 호출 전후로 비교한다 — 다른 경로(저장소 직접 호출 등)가 행을 남겨도 잡힌다. Tool 은 실제
 * 배선(Spring 빈, Tool Gateway)으로 부른다.
 */
@SpringBootTest
@ActiveProfiles({"test", "api"})
@Import({PostgresTestSupport.class, StubTwinSnapshotPort.Config.class})
class WhatIfWritesNothingTest {

	@Autowired private ToolExecutor executor;
	@Autowired private StubTwinSnapshotPort twins;
	@Autowired private JdbcTemplate jdbc;

	@Test
	@DisplayName("계산 전후로 simulation 스키마의 모든 테이블 행 수가 같다")
	void writesNothing() {
		twins.reset();
		Map<String, Long> before = counts();

		Map<CapabilityCode, CapabilityStatus> capabilities = Map.of(
				CapabilityCode.WHAT_IF_SIMULATION, CapabilityStatus.AVAILABLE);
		AiRequestContext context = new AiRequestContext(7L, 77L, 42L, null, ToolBasis.ofTwin(18L), false,
				capabilities);
		List<ToolResult> results = executor.execute(context, List.of(ToolCallRequest.of(ToolCode.WHAT_IF_SIMULATE,
				Map.of("presetId", "hire-part-timer", "amount", "1200000", "startMonth", "2026-05"))));

		// 계산은 실제로 됐다 — "아무 일도 안 일어나서 행이 안 늘었다" 가 아니다.
		assertThat(results).singleElement().satisfies(result -> {
			assertThat(result.usable()).isTrue();
			assertThat(result.payload()).containsEntry("status", "COMPUTED");
			assertThat((List<?>) result.payload().get("plan")).hasSize(12);
		});
		assertThat(twins.fetchCount()).isEqualTo(1);

		assertThat(counts()).isEqualTo(before);
	}

	@Test
	@DisplayName("최적 시작 달·한도 찾기도 여러 번 계산하지만 행을 남기지 않고 Twin 은 각각 한 번만 읽는다")
	void exploreToolsWriteNothing() {
		twins.reset();
		Map<String, Long> before = counts();

		AiRequestContext context = new AiRequestContext(7L, 77L, 42L, null, ToolBasis.ofTwin(18L), false,
				Map.of(CapabilityCode.WHAT_IF_SIMULATION, CapabilityStatus.AVAILABLE));
		List<ToolResult> best = executor.execute(context, List.of(ToolCallRequest.of(ToolCode.WHAT_IF_BEST_START,
				Map.of("presetId", "hire-part-timer", "amount", "1200000"))));
		assertThat(best).singleElement().satisfies(result -> {
			assertThat(result.payload()).containsEntry("status", "COMPUTED");
			assertThat((List<?>) result.payload().get("candidates")).hasSize(12);
		});
		assertThat(twins.fetchCount()).isEqualTo(1);

		List<ToolResult> limit = executor.execute(context, List.of(ToolCallRequest.of(ToolCode.WHAT_IF_LIMIT,
				Map.of("presetId", "hire-part-timer"))));
		assertThat(limit).singleElement().satisfies(result ->
				assertThat(result.payload()).containsEntry("status", "COMPUTED"));
		assertThat(twins.fetchCount()).isEqualTo(2);

		assertThat(counts()).isEqualTo(before);
	}

	private Map<String, Long> counts() {
		List<String> tables = jdbc.queryForList("""
				SELECT table_name FROM information_schema.tables
				WHERE table_schema = 'simulation' AND table_type = 'BASE TABLE'
				ORDER BY table_name
				""", String.class);
		assertThat(tables).contains("scenario", "scenario_card", "scenario_card_effect", "simulation_run",
				"simulation_result", "simulation_job");
		Map<String, Long> counts = new LinkedHashMap<>();
		for (String table : tables) {
			counts.put(table, jdbc.queryForObject("SELECT count(*) FROM simulation." + table, Long.class));
		}
		return counts;
	}
}
