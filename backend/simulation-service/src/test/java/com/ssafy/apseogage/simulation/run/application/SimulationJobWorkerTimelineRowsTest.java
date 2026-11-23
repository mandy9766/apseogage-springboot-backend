package com.ssafy.apseogage.simulation.run.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.DailyLedger;
import com.ssafy.apseogage.simulation.engine.domain.DailyLedgerInput;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjection;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import com.ssafy.apseogage.simulation.engine.domain.SimulationEngine;
import com.ssafy.apseogage.simulation.reevaluation.application.ScenarioRiskChangePublisher;
import com.ssafy.apseogage.simulation.run.domain.SimulationTimeline;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationResultRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationRunRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationTimelineBatchWriter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * QA-003 Phase B #9 — {@code SimulationJobWorker#buildTimelineRows}의 SCENARIO/BASELINE 라벨이
 * 뒤바뀌면 어떤 테스트가 잡는지
 * (docs/specs/2026-09-15-simulation-card-wiring-and-result-regression.md §구현범위 4,
 * 원안 docs/specs/2026-09-11-golden-regression-phase-b.md).
 *
 * <p>Worker의 SIMULATION 경로가 카드 0장이면 SCENARIO·BASELINE 월별 값이 항상 같다 — 값이 같으면
 * 라벨을 바꿔도 "두 계열이 같다"는 기존 단언이 그대로 통과한다. 이 클래스는 서로 <b>다른</b> 두
 * {@link MonthlyProjection}을 직접 넣어 각 축이 제 라벨의 값을 갖는지 확인한다.
 *
 * <p>{@code buildTimelineRows}는 {@code objectMapper} 필드(인스턴스 상태)를 쓰므로 순수 static
 * 호출이 안 된다 — Spring 컨텍스트·Testcontainer 없이 이 메서드 하나만 검증하려고 나머지 생성자
 * 의존성은 전부 Mockito mock으로 채운다. DB·Kafka·외부 HTTP 어느 것도 실제로 타지 않는다.
 */
class SimulationJobWorkerTimelineRowsTest {

	private static final long STORE_ID = 42L;
	private static final long TWIN_VERSION = 1L;
	private static final LocalDate BASE_DATE = LocalDate.of(2026, 9, 1);
	private static final long RUN_ID = 999L;
	private static final Instant NOW = Instant.parse("2026-09-11T00:00:00Z");

	private final SimulationEngine engine = new SimulationEngine();
	private final SimulationJobWorker worker = newWorkerForPureRowBuilding();

	@Test
	@DisplayName("서로 다른 두 MonthlyProjection 을 넣으면 SCENARIO·BASELINE 각 12행이 제 라벨의 값을 갖는다 — 라벨 스왑을 잡는다")
	void timelineRowsKeepScenarioAndBaselineSeparate() {
		DailyLedger daily = runDaily(List.of());
		// scenario 계열에만 있는 추가 현금 유입 — 두 계열이 실제로 달라야 스왑을 검출할 수 있다.
		CashflowEntry scenarioOnlyEntry = new CashflowEntry(
				BASE_DATE.plusDays(5), Money.of(1_000_000L), CashflowEntry.Origin.PLANNED);
		MonthlyProjection baselineMonthly = runMonthly(List.of());
		MonthlyProjection scenarioMonthly = runMonthly(List.of(scenarioOnlyEntry));

		assertThat(scenarioMonthly.months().get(0).endingBalance())
				.as("픽스처가 실제로 서로 달라야 이 테스트가 의미가 있다")
				.isNotEqualTo(baselineMonthly.months().get(0).endingBalance());

		List<SimulationTimeline> rows = worker.buildTimelineRows(
				RUN_ID, daily, baselineMonthly, scenarioMonthly, NOW);

		assertThat(rows).hasSize(54);

		List<SimulationTimeline> scenarioRows = filterMonthly(rows, "SCENARIO");
		List<SimulationTimeline> baselineRows = filterMonthly(rows, "BASELINE");
		assertThat(scenarioRows).hasSize(12);
		assertThat(baselineRows).hasSize(12);

		for (int i = 0; i < 12; i++) {
			assertThat(scenarioRows.get(i).getClosingBalance())
					.as("SCENARIO 월 %d 행은 scenarioMonthly 값이어야 한다 — BASELINE 값이 들어오면 라벨이 뒤바뀐 것이다", i)
					.isEqualTo(scenarioMonthly.months().get(i).endingBalance().won());
			assertThat(baselineRows.get(i).getClosingBalance())
					.as("BASELINE 월 %d 행은 baselineMonthly 값이어야 한다", i)
					.isEqualTo(baselineMonthly.months().get(i).endingBalance().won());
		}

		List<SimulationTimeline> dailyRows = rows.stream()
				.filter(row -> "DAILY".equals(row.getGranularity())).toList();
		assertThat(dailyRows).hasSize(30);
		dailyRows.forEach(row -> assertThat(row.getDataType())
				.as("DAILY 축은 SCENARIO 하나만 저장한다").isEqualTo("SCENARIO"));
	}

	private static List<SimulationTimeline> filterMonthly(List<SimulationTimeline> rows, String dataType) {
		return rows.stream()
				.filter(row -> "MONTHLY".equals(row.getGranularity()) && dataType.equals(row.getDataType()))
				.toList();
	}

	private DailyLedger runDaily(List<CashflowEntry> extraEntries) {
		DailyLedgerInput input = new DailyLedgerInput(STORE_ID, TWIN_VERSION, BASE_DATE, BASE_DATE,
				Money.of(1_000_000L), Money.of(300_000L), "HIGH", List.of(), extraEntries);
		return engine.runDaily(input);
	}

	private MonthlyProjection runMonthly(List<CashflowEntry> extraEntries) {
		YearMonth baseMonth = YearMonth.from(BASE_DATE);
		MonthlyProjectionInput input = new MonthlyProjectionInput(STORE_ID, TWIN_VERSION, BASE_DATE, BASE_DATE,
				Money.of(1_000_000L), Money.of(1_000_000L), Money.ZERO, Money.ZERO,
				Money.of(300_000L), null, baseMonth.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), extraEntries);
		return engine.runMonthly(input);
	}

	/**
	 * {@code buildTimelineRows}/{@code buildDailyEventsJson} 만 검증할 것이므로 나머지 생성자
	 * 의존성은 전부 mock이다 — claim·lease·Job 조회·Twin HTTP·Kafka 어느 것도 이 테스트가 건드리지
	 * 않는다. {@code JobWorkerProperties}만 실제 기본값으로 만든다(compact 생성자가 null을 기본값으로
	 * 채운다).
	 */
	private static SimulationJobWorker newWorkerForPureRowBuilding() {
		return new SimulationJobWorker(
				mock(SimulationJobRepository.class),
				mock(SimulationRunRepository.class),
				mock(SimulationResultRepository.class),
				mock(SimulationTimelineBatchWriter.class),
				mock(TwinSnapshotPort.class),
				mock(JdbcCardSnapshotRepository.class),
				mock(TransactionTemplate.class),
				new ObjectMapper(),
				Clock.fixed(NOW, java.time.ZoneOffset.UTC),
				new JobWorkerProperties(null, null, 0, null, null, null, null, 0),
				mock(Executor.class),
				mock(ScheduledExecutorService.class),
				mock(MeterRegistry.class),
				"test-worker",
				mock(JdbcTemplate.class),
				50,
				1_000_000L,
				20L,
				mock(ScenarioRiskChangePublisher.class),
				// AI-005(Develop) — 추천안 설명 포트. 이 테스트는 순수 행 조립만 보므로 비워 둔다.
				Optional.empty());
	}
}
