package com.ssafy.apseogage.simulation.run.infrastructure;

import com.ssafy.apseogage.simulation.run.domain.SimulationRun;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SimulationRunRepository extends JpaRepository<SimulationRun, Long> {

	/** jobId 당 최종 Run 은 하나다 (계약 §INF-004 결과). */
	Optional<SimulationRun> findBySimulationJobId(long simulationJobId);
}
