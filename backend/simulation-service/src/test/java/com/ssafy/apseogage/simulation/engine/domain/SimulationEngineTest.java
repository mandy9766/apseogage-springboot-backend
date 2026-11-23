package com.ssafy.apseogage.simulation.engine.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link SimulationEngine} — 골든 데이터의 수작업 정답과 맞춘다 (FR-SIM-004 인수 조건).
 *
 * <p>이 테스트는 <b>컨테이너가 필요 없다.</b> DB · Kafka · Spring Context 없이 돈다.
 * 엔진이 Twin 을 조회하지 않고 인자로 받기 때문이고, 그게 이 설계의 이유다.
 */
class SimulationEngineTest {

	private static final LocalDate BASE = LocalDate.of(2026, 3, 2);
	private static final Money RESERVE = Money.of(500_000L);
	private static final long STORE_ID = 42L;

	private final SimulationEngine engine = new SimulationEngine();

	private static CashflowEntry inflow(int plusDays, long won) {
		return new CashflowEntry(
				BASE.plusDays(plusDays), Money.of(won), CashflowEntry.Origin.EXPECTED);
	}

	private static CashflowEntry outflow(int plusDays, long won) {
		return new CashflowEntry(
				BASE.plusDays(plusDays), Money.of(-won), CashflowEntry.Origin.PLANNED);
	}

	private static TwinSnapshot twin(long opening, List<CashflowEntry> entries) {
		return new TwinSnapshot(STORE_ID, 7L, Money.of(opening), RESERVE, entries);
	}

	/** 일 단위 5일짜리 짧은 기간. 손으로 검산할 수 있는 크기로 잡는다. */
	private static PlanningPeriod fiveDays() {
		return new PlanningPeriod(BASE, 5, 0);
	}

	@Nested
	@DisplayName("FR-SIM-004 — 구간별 시작·수입·지출·종료 잔액")
	class TimelineCalculation {

		@Test
		@DisplayName("손으로 계산한 정답과 원 단위까지 일치한다")
		void matchesHandComputedGolden() {
			// 시작 1,000,000
			// D+0  +300,000            ->  1,300,000
			// D+1  -200,000            ->  1,100,000
			// D+2  (없음)              ->  1,100,000
			// D+3  +50,000  -450,000   ->    700,000
			// D+4  -900,000            ->   -200,000
			TwinSnapshot snapshot = twin(1_000_000L, List.of(
					inflow(0, 300_000L),
					outflow(1, 200_000L),
					inflow(3, 50_000L),
					outflow(3, 450_000L),
					outflow(4, 900_000L)));

			List<CashflowTimeline.Point> points =
					engine.run(snapshot, fiveDays(), List.of()).timeline().points();

			assertThat(points).hasSize(5);
			assertThat(points).extracting(p -> p.closingBalance().won())
					.containsExactly(1_300_000L, 1_100_000L, 1_100_000L, 700_000L, -200_000L);
			assertThat(points).extracting(p -> p.openingBalance().won())
					.containsExactly(1_000_000L, 1_300_000L, 1_100_000L, 1_100_000L, 700_000L);

			// D+3 은 유입과 유출이 같은 날 있다. 상계하지 않고 각각 집계한다.
			assertThat(points.get(3).inflow()).isEqualTo(Money.of(50_000L));
			assertThat(points.get(3).outflow()).isEqualTo(Money.of(450_000L));
		}

		@Test
		@DisplayName("기간 시작 이전 흐름은 다시 반영하지 않는다 (이미 시작 잔액에 들어 있다)")
		void ignoresEntriesBeforeBaseDate() {
			TwinSnapshot snapshot = twin(1_000_000L, List.of(
					new CashflowEntry(
							BASE.minusDays(10), Money.of(-999_999_999L),
							CashflowEntry.Origin.OBSERVED),
					outflow(0, 100_000L)));

			CashflowTimeline.Point first =
					engine.run(snapshot, fiveDays(), List.of()).timeline().points().get(0);

			assertThat(first.closingBalance()).isEqualTo(Money.of(900_000L));
		}
	}

	@Nested
	@DisplayName("BR-005 / BR-006 — Cash Gap 과 최소 유지 잔액 위반은 다른 상태다")
	class GapVersusBreach {

		@Test
		@DisplayName("잔액이 양수지만 기준 미만이면 Cash Gap 이 아니라 위반이다 (FR-RES-014)")
		void positiveButBelowReserveIsBreachNotGap() {
			// 최소 유지 잔액 500,000. 종료 잔액 300,000 — 돈은 있다.
			TwinSnapshot snapshot = twin(1_000_000L, List.of(outflow(2, 700_000L)));

			SimulationOutcome outcome = engine.run(snapshot, fiveDays(), List.of());

			assertThat(outcome.cashGapIfAny())
					.as("양수 잔액을 Cash Gap 으로 표시하면 사용자에게 거짓말이 된다")
					.isEmpty();
			assertThat(outcome.reserveBreachIfAny()).isPresent();
			assertThat(outcome.reserveBreachIfAny().get().firstOccurredOn())
					.isEqualTo(BASE.plusDays(2));
			assertThat(outcome.maximumShortfall())
					.as("Cash Gap 이 없으면 최대 부족액은 0원이다 (FR-SIM-008)")
					.isEqualTo(Money.ZERO);
		}

		@Test
		@DisplayName("잔액이 음수면 Cash Gap 이다 (BR-005)")
		void negativeBalanceIsCashGap() {
			TwinSnapshot snapshot = twin(1_000_000L, List.of(outflow(1, 1_200_000L)));

			SimulationOutcome outcome = engine.run(snapshot, fiveDays(), List.of());

			assertThat(outcome.cashGapIfAny()).isPresent();
			assertThat(outcome.cashGapIfAny().get().firstOccurredOn()).isEqualTo(BASE.plusDays(1));
		}

		@Test
		@DisplayName("두 타입은 서로 다른 클래스다 — 하나로 합치지 않는다 (FR-RES-014)")
		void gapAndBreachAreDistinctTypes() {
			assertThat(ReserveBreach.class.isAssignableFrom(CashGap.class)).isFalse();
			assertThat(CashGap.class.isAssignableFrom(ReserveBreach.class)).isFalse();
		}
	}

	@Nested
	@DisplayName("FR-SIM-005~010 — 시점과 금액")
	class GapMetrics {

		/** 1,000,000 → D+1 -1,500,000 (=-500,000) → D+3 +900,000 (=400,000) */
		private SimulationOutcome dipThenRecover() {
			return engine.run(
					twin(1_000_000L, List.of(outflow(1, 1_500_000L), inflow(3, 900_000L))),
					fiveDays(), List.of());
		}

		@Test
		@DisplayName("FR-SIM-005 — 최초 발생일은 0원 미만이 된 첫 시점이다")
		void firstOccurrence() {
			assertThat(dipThenRecover().cashGapIfAny().orElseThrow().firstOccurredOn())
					.isEqualTo(BASE.plusDays(1));
		}

		@Test
		@DisplayName("FR-SIM-008 — 최대 부족액은 최저 잔액의 절댓값이다")
		void maximumShortfallIsAbsoluteOfLowest() {
			assertThat(dipThenRecover().maximumShortfall()).isEqualTo(Money.of(500_000L));
		}

		@Test
		@DisplayName("FR-SIM-007 — 최저 잔액과 그 시점")
		void lowestBalanceAndDate() {
			SafetyMargin margin = dipThenRecover().safetyMargin();

			assertThat(margin.lowestBalance()).isEqualTo(Money.of(-500_000L));
			assertThat(margin.lowestBalanceOn()).isEqualTo(BASE.plusDays(1));
		}

		@Test
		@DisplayName("FR-SIM-009 / BR-007 — 안전마진 = 최저 잔액 - 최소 유지 잔액")
		void safetyMarginFormula() {
			// -500,000 - 500,000 = -1,000,000
			assertThat(dipThenRecover().safetyMargin().amount()).isEqualTo(Money.of(-1_000_000L));
			assertThat(dipThenRecover().safetyMargin().isSufficient()).isFalse();
		}

		@Test
		@DisplayName("FR-SIM-010 — 0원 이상으로 돌아온 첫 시점이 회복 시점이다")
		void recoveryDate() {
			assertThat(dipThenRecover().cashGapIfAny().orElseThrow().recoveredOn())
					.isEqualTo(BASE.plusDays(3));
		}

		@Test
		@DisplayName("FR-SIM-010 — 기간 내 회복이 없으면 회복 시점이 없다")
		void noRecoveryWithinPeriod() {
			SimulationOutcome outcome = engine.run(
					twin(1_000_000L, List.of(outflow(1, 1_500_000L))), fiveDays(), List.of());

			CashGap gap = outcome.cashGapIfAny().orElseThrow();
			assertThat(gap.recoveredWithinPeriod()).isFalse();
			assertThat(gap.recoveredOn()).isNull();
		}

		@Test
		@DisplayName("부족이 전혀 없으면 안전마진은 양수고 Cash Gap 도 위반도 없다")
		void healthyScenario() {
			SimulationOutcome outcome = engine.run(
					twin(5_000_000L, List.of(inflow(2, 1_000_000L))), fiveDays(), List.of());

			assertThat(outcome.cashGapIfAny()).isEmpty();
			assertThat(outcome.reserveBreachIfAny()).isEmpty();
			assertThat(outcome.safetyMargin().isSufficient()).isTrue();
			assertThat(outcome.safetyMargin().amount()).isEqualTo(Money.of(4_500_000L));
		}
	}

	@Nested
	@DisplayName("NFR-001 / FR-SIM-002 — 결정론")
	class Determinism {

		@Test
		@DisplayName("같은 입력을 반복 실행하면 원 단위까지 같은 결과가 나온다")
		void sameInputProducesIdenticalResult() {
			TwinSnapshot snapshot = twin(2_000_000L, List.of(
					outflow(1, 700_000L), inflow(2, 300_000L), outflow(4, 1_900_000L)));

			SimulationOutcome first = engine.run(snapshot, fiveDays(), List.of());
			for (int i = 0; i < 20; i++) {
				assertThat(engine.run(snapshot, fiveDays(), List.of())).isEqualTo(first);
			}
		}

		@Test
		@DisplayName("입력 순서가 달라도 결과가 같다 — 엔진이 순서를 고정한다")
		void inputOrderDoesNotChangeResult() {
			List<CashflowEntry> entries = new ArrayList<>(List.of(
					outflow(1, 700_000L), inflow(1, 300_000L),
					outflow(3, 1_200_000L), inflow(3, 100_000L)));

			SimulationOutcome expected =
					engine.run(twin(1_500_000L, entries), fiveDays(), List.of());

			for (int i = 0; i < 10; i++) {
				Collections.shuffle(entries, new Random(i));
				assertThat(engine.run(twin(1_500_000L, entries), fiveDays(), List.of()))
						.as("셔플 시드 %d", i)
						.isEqualTo(expected);
			}
		}

		@Test
		@DisplayName("결과에 engineVersion 과 twinVersion 이 기록된다 (FR-SIM-015)")
		void recordsVersionsForReproducibility() {
			SimulationOutcome outcome =
					engine.run(twin(1_000_000L, List.of()), fiveDays(), List.of());

			assertThat(outcome.engineVersion()).isEqualTo(SimulationEngine.ENGINE_VERSION);
			assertThat(outcome.twinVersion()).isEqualTo(7L);
			assertThat(outcome.storeId())
					.as("어느 매장 기준 결과인지 남아야 한다 (기획서 §77)")
					.isEqualTo(STORE_ID);
		}

		@Test
		@DisplayName("기준일을 인자로 받으므로 과거 시점으로 그대로 돌릴 수 있다 (FR-BT-003)")
		void runsFromAnyBaseDateForBacktest() {
			LocalDate pastBase = LocalDate.of(2020, 1, 1);
			TwinSnapshot snapshot = new TwinSnapshot(STORE_ID, 3L, Money.of(1_000_000L), RESERVE,
					List.of(new CashflowEntry(
							pastBase.plusDays(2), Money.of(-1_500_000L),
							CashflowEntry.Origin.OBSERVED)));

			SimulationOutcome outcome =
					engine.run(snapshot, new PlanningPeriod(pastBase, 5, 0), List.of());

			assertThat(outcome.cashGapIfAny().orElseThrow().firstOccurredOn())
					.isEqualTo(pastBase.plusDays(2));
		}
	}

	@Nested
	@DisplayName("Decision Card 가 만들어낸 흐름")
	class ScenarioEntries {

		@Test
		@DisplayName("시나리오 흐름이 더해져 판정이 바뀐다 (FR-SIM-011 비교의 근거)")
		void scenarioEntriesChangeOutcome() {
			TwinSnapshot snapshot = twin(1_000_000L, List.of());

			SimulationOutcome baseline = engine.run(snapshot, fiveDays(), List.of());
			SimulationOutcome withCard = engine.run(snapshot, fiveDays(), List.of(
					new CashflowEntry(
							BASE.plusDays(2), Money.of(-1_800_000L),
							CashflowEntry.Origin.SCENARIO)));

			assertThat(baseline.cashGapIfAny()).isEmpty();
			assertThat(withCard.cashGapIfAny()).isPresent();
			assertThat(withCard.maximumShortfall()).isEqualTo(Money.of(800_000L));
		}
	}
}
