package com.ssafy.apseogage.simulation.run.infrastructure;

import com.ssafy.apseogage.simulation.run.domain.SimulationTimeline;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 조회 전용. 쓰기는 {@link SimulationTimelineBatchWriter}가 JDBC batch insert 로 한다
 * (Spec 2026-09-10-simulation-result-persistence §트랜잭션 경계 — "행 단위 42회 save 를 쓰지 않는다").
 */
public interface SimulationTimelineRepository extends JpaRepository<SimulationTimeline, Long> {

	@Query("""
			SELECT t FROM SimulationTimeline t
			 WHERE t.simulationRunId = :simulationRunId
			   AND t.granularity = :granularity
			 ORDER BY t.periodStart
			""")
	List<SimulationTimeline> findByRunAndGranularity(
			@Param("simulationRunId") long simulationRunId, @Param("granularity") String granularity);
}
