package com.ssafy.apseogage.simulation.card;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Scope;
import com.ssafy.apseogage.simulation.card.application.ScenarioPreviewService;
import com.ssafy.apseogage.simulation.card.application.ScenarioPreviewService.Preview;
import com.ssafy.apseogage.simulation.run.support.StubTwinSnapshotPort;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * CARD-08 미리보기는 <b>아무 행도 남기지 않는다</b> (BE-044 리뷰 M-1, OQ-046 ②, BR-016).
 *
 * <p>{@code ScenarioPreviewServiceTest} 는 목으로 "Job 접수를 부르지 않는다"까지만 본다 — 그
 * 확인으로는 다른 경로(저장소 직접 호출 등)가 행을 남겨도 잡히지 않는다. 여기서는 실제 DB의
 * 행 수를 호출 전후로 비교해 <b>저장 경로가 없다는 사실 자체</b>를 고정한다.
 */
@SpringBootTest
@ActiveProfiles({"test", "api"})
@Import({PostgresTestSupport.class, StubTwinSnapshotPort.Config.class})
class ScenarioPreviewPersistenceTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final long USER_ID = 7L;
	private static final String SCENARIO_ID = "scn_preview_persistence_0001";
	private static final long VERSION_NO = 1L;
	private static final long TWIN_VERSION = 18L;

	/** 미리보기가 절대 건드리면 안 되는 테이블 (Spec §테스트 기준 "저장하지 않음"). */
	private static final List<String> WRITE_TARGETS = List.of(
			"simulation.simulation_run",
			"simulation.simulation_result",
			"simulation.simulation_timeline",
			"simulation.simulation_job",
			"simulation.scenario_evaluation");

	@Autowired private ScenarioPreviewService preview;
	@Autowired private StubTwinSnapshotPort twins;
	@Autowired private JdbcTemplate jdbc;

	@BeforeEach
	void ensureScenario() {
		twins.reset();
		List<Long> found = jdbc.query("SELECT scenario_id FROM simulation.scenario WHERE public_id = ?",
				(rs, row) -> rs.getLong("scenario_id"), SCENARIO_ID);
		if (found.isEmpty()) {
			Long scenarioId = jdbc.queryForObject("""
					INSERT INTO simulation.scenario
					  (business_id, created_by_user_id, name, status, created_at, updated_at, store_id, public_id)
					VALUES (?, ?, 'preview-persistence', 'DRAFT', now(), now(), ?, ?)
					RETURNING scenario_id
					""", Long.class, BUSINESS_ID, USER_ID, STORE_ID, SCENARIO_ID);
			Long versionId = jdbc.queryForObject("""
					INSERT INTO simulation.scenario_version
					  (scenario_id, base_twin_version_id, version_no, created_at, created_by_user_id)
					VALUES (?, 1, ?, now(), ?)
					RETURNING scenario_version_id
					""", Long.class, scenarioId, VERSION_NO, USER_ID);
			// current 포인터가 있어야 CARD-08 이 "지금 편집 중인 버전" 을 해석할 수 있다.
			jdbc.update("UPDATE simulation.scenario SET current_version_id = ? WHERE scenario_id = ?",
					versionId, scenarioId);
		}
	}

	@Test
	@DisplayName("미리보기 호출 전후로 Run·Result·Timeline·Job·Evaluation 행 수가 변하지 않는다")
	void writesNothing() {
		Map<String, Long> before = counts();

		Preview result = preview.preview(new Scope(USER_ID, BUSINESS_ID, STORE_ID), SCENARIO_ID,
				TWIN_VERSION, VERSION_NO, 7L, List.of(), "req-persistence");

		// 계산은 실제로 됐다 — "아무 일도 안 일어나서 행이 안 늘었다" 가 아니다.
		assertThat(result.resultKind()).isEqualTo("PREVIEW");
		assertThat(result.monthly()).hasSize(12);

		assertThat(counts()).isEqualTo(before);
	}

	private Map<String, Long> counts() {
		Map<String, Long> counts = new LinkedHashMap<>();
		for (String table : WRITE_TARGETS) {
			counts.put(table, jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class));
		}
		return counts;
	}
}
