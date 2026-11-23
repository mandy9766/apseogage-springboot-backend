package com.ssafy.apseogage.simulation.run.infrastructure;

import com.ssafy.apseogage.simulation.run.domain.SimulationResult;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SimulationResultRepository extends JpaRepository<SimulationResult, Long> {

	/**
	 * JOB-01 의 {@code resultRef} — Job 이 SUCCEEDED 면 결과 위치를 함께 준다.
	 * Run 을 거쳐 찾는다. Job 행에 결과 ID 를 복사해 두지 않는 이유는 두 곳이 어긋날 수 있기 때문이다.
	 */
	@Query("""
			SELECT r FROM SimulationResult r, SimulationRun run
			 WHERE r.simulationRunId = run.simulationRunId
			   AND run.simulationJobId = :simulationJobId
			""")
	Optional<SimulationResult> findByJobId(@Param("simulationJobId") long simulationJobId);
}
