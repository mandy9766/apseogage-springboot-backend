package com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 요청에 지정된 저장 계획을 읽는다 (FR-AI-016).
 *
 * <p><b>SELECT 만 한다.</b> {@code simulation} 스키마는 이 서비스가 소유하므로
 * 직접 조회가 정상 경로다 (CLAUDE.md §6).
 *
 * <p>JPA Entity 를 쓰지 않고 {@link JdbcClient} 로 필요한 컬럼만 고른다.
 * Safe Context 는 "필요한 집계·필드만" 담아야 하는데 (NFR-034), Entity 를 매핑하면
 * 전 컬럼이 메모리에 올라오고 그중 무엇이 프롬프트로 나가는지 추적이 어려워진다.
 *
 * <p><b>내부 PK 를 반환하지 않는다.</b> {@code public_id} 만 담는다 (API 공통규약 §5) —
 * 이 값은 답변의 출처(AI-12 {@code sources[].reference})로 흘러간다.
 */
@Component
public class ScenarioReadTool implements ReadOnlyTool {

	/**
	 * 사업장·매장 조건이 SQL 에 함께 들어간다.
	 *
	 * <p>{@code scenario_id} 만으로 조회하면 다른 사업장의 계획도 나온다.
	 * DB 계정 권한은 스키마 단위라 그걸 막지 못한다 — 격리는 이 WHERE 절이 한다
	 * (FR-AI-016, NFR-007).
	 */
	private static final String SQL = """
			SELECT s.public_id      AS scenario_public_id,
			       s.name           AS scenario_name,
			       s.status         AS scenario_status,
			       sv.version_no    AS scenario_version,
			       sv.operation_mode AS operation_mode
			  FROM simulation.scenario s
			  JOIN simulation.scenario_version sv
			    ON sv.scenario_id = s.scenario_id
			 WHERE s.scenario_id  = :scenarioId
			   AND s.business_id  = :businessId
			   AND s.store_id     = :storeId
			   AND s.deleted_at IS NULL
			   AND sv.version_no  = :scenarioVersion
			""";

	private final JdbcClient jdbcClient;

	public ScenarioReadTool(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public ToolCode code() {
		return ToolCode.SCENARIO_READ;
	}

	@Override
	public Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
		// 계획을 지정하지 않은 요청은 계획 데이터를 읽을 수 없다.
		// 오류가 아니다 — 게이트가 NO_DATA_AVAILABLE 경고로 바꾼다.
		if (!context.hasScenario() || !context.basis().hasScenario()) {
			return Map.of();
		}

		return jdbcClient.sql(SQL)
				.param("scenarioId", context.scenarioId())
				.param("businessId", context.businessId())
				.param("storeId", context.storeId())
				.param("scenarioVersion", context.basis().scenarioVersion())
				.query((rs, rowNum) -> {
					Map<String, Object> row = new LinkedHashMap<>();
					row.put("scenarioId", rs.getString("scenario_public_id"));
					row.put("name", rs.getString("scenario_name"));
					row.put("status", rs.getString("scenario_status"));
					row.put("scenarioVersion", rs.getLong("scenario_version"));
					row.put("operationMode", rs.getString("operation_mode"));
					return row;
				})
				.optional()
				.map(row -> (Map<String, Object>) row)
				.orElseGet(Map::of);
	}
}
