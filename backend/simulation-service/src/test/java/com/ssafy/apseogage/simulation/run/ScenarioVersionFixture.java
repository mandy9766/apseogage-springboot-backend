package com.ssafy.apseogage.simulation.run;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@code SimulationJobIntake.accept(...)} 가 접수 시점에 scenario_version_id 를 해석하면서
 * (BR-020) 이 패키지의 여러 테스트가 실제로 존재하는 {@code (business, store, scenarioPublicId,
 * versionNo)} 행을 요구하게 됐다. 최소한의 Scenario/ScenarioVersion 행을 멱등하게 만든다 —
 * 여러 테스트 클래스가 같은 테스트 컨테이너를 공유하므로 중복 호출에도 안전해야 한다.
 */
final class ScenarioVersionFixture {

	private ScenarioVersionFixture() {
	}

	static void ensure(JdbcTemplate jdbc, long businessId, long storeId, String scenarioPublicId, long versionNo) {
		List<Long> found = jdbc.query(
				"SELECT scenario_id FROM simulation.scenario WHERE public_id = ?",
				(rs, row) -> rs.getLong("scenario_id"), scenarioPublicId);
		Long scenarioId = found.isEmpty() ? null : found.get(0);
		if (scenarioId == null) {
			scenarioId = jdbc.queryForObject("""
					INSERT INTO simulation.scenario
					  (business_id, created_by_user_id, name, status, created_at, updated_at, store_id, public_id)
					VALUES (?, 7, ?, 'DRAFT', now(), now(), ?, ?)
					RETURNING scenario_id
					""", Long.class, businessId, "fixture-" + UUID.randomUUID(), storeId, scenarioPublicId);
		}
		Integer existing = jdbc.queryForObject("""
				SELECT count(*) FROM simulation.scenario_version WHERE scenario_id = ? AND version_no = ?
				""", Integer.class, scenarioId, versionNo);
		if (existing == null || existing == 0) {
			jdbc.update("""
					INSERT INTO simulation.scenario_version
					  (scenario_id, base_twin_version_id, version_no, created_at, created_by_user_id)
					VALUES (?, 1, ?, now(), 7)
					""", scenarioId, versionNo);
		}
	}
}
