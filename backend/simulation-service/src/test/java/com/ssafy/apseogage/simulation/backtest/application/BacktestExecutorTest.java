package com.ssafy.apseogage.simulation.backtest.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.backtest.infrastructure.BacktestSeedDataset;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * QA-009 §핵심설계 8(결정론)·§핵심설계 3(정산 절단)·§Edge Case(계좌별 잔액 이월).
 *
 * <p>Spring 컨텍스트 없이 돈다 — {@code BacktestExecutor} 는 Engine·Clock·Repository 를 받지
 * 않고 Fixture 만 받는다. 이 테스트가 Spring 없이 돌아간다는 사실 자체가 그 계약의 증거다.
 */
class BacktestExecutorTest {

	private static final String SEED_VERSION = "1.0.0";
	private static final YearMonth EVALUATION_BASE_MONTH = YearMonth.of(2026, 6);
	private static final long STORE_ID = 502L;

	private static BacktestExecutor.Result run() {
		return BacktestExecutor.run(STORE_ID, BacktestSeedDataset.load(SEED_VERSION), EVALUATION_BASE_MONTH);
	}

	@Test
	@DisplayName("결정론 — 같은 버전 묶음으로 20회 반복해도 전 지표·타임라인 3행이 원 단위로 같다 (NFR-001)")
	void repeatedRunsProduceIdenticalResultsToTheWon() {
		BacktestExecutor.Result first = run();

		for (int i = 2; i <= 20; i++) {
			BacktestExecutor.Result again = run();
			// record 의 equals 는 모든 구성요소를 비교한다 — long 지표·BigDecimal WAPE·3행
			// MonthResult 까지 전부 포함이라, 한 원이라도 다르면 여기서 깨진다.
			assertThat(again).as("%d 번째 실행", i).isEqualTo(first);
		}
	}

	@Test
	@DisplayName("결정론 — 실행 시각을 읽는 곳이 없다. 재로드한 Fixture 로도 같은 값이 나온다")
	void resultDoesNotDependOnSystemDate() {
		// 시스템 날짜를 바꾸는 대신 "바뀐 날짜가 들어올 통로가 없다"를 고정한다 —
		// run() 은 Clock·Instant·LocalDate.now() 를 인자로도 필드로도 받지 않고,
		// ArchitectureRulesTest#engineDomainDoesNotReadCurrentTime 이 backtest.application 에서
		// now() 호출 자체를 금지한다. 여기서는 그 결과로 두 번의 독립 로드가 같음을 확인한다.
		assertThat(run()).isEqualTo(run());
	}

	@Test
	@DisplayName("정산 절단 — 5월 매출이라도 입금 예정일이 6월이면 학습 입력에 없다 (FR-BT-004, BR-003)")
	void mayRevenueSettledInJuneIsNotInTrainingInput() {
		// raw/settlements.json 의 두 건 — 매출 기간은 5월인데 입금은 6월이다.
		//   stl-card-2026-05-25     salesPeriod 2026-05-25~05-31  3,330,400  → 2026-06-03
		//   stl-delivery-2026-05-16 salesPeriod 2026-05-16~05-31  2,643,700  → 2026-06-05
		// 매출일로 자르면 학습에 들어오고, 입금일로 자르면 들어오지 않는다. 이 Fixture 에서
		// 두 기준이 실제로 갈리는 유일한 지점이라 여기가 절단 키의 시금석이다.
		long cardSettlement = 3_330_400L;
		long deliverySettlement = 2_643_700L;

		BacktestSeedDataset dataset = BacktestSeedDataset.load(SEED_VERSION);
		LocalDate cutoff = LocalDate.of(2026, 5, 31);
		List<CashflowEntry> training = dataset.entriesUpTo(cutoff);

		assertThat(training).as("학습 입력에 6월 입금건이 섞이면 안 된다")
				.noneMatch(e -> e.amount().won() == cardSettlement)
				.noneMatch(e -> e.amount().won() == deliverySettlement);

		// 반대편도 고정한다 — 두 건이 애초에 Fixture 에 없다면 위 단언은 공회전이다.
		assertThat(dataset.dailyNetCashFlow(LocalDate.of(2026, 6, 3), LocalDate.of(2026, 6, 3)))
				.as("2026-06-03 에 카드 정산 입금이 실재한다")
				.containsEntry(LocalDate.of(2026, 6, 3), cardSettlement);
		assertThat(dataset.dailyNetCashFlow(LocalDate.of(2026, 6, 5), LocalDate.of(2026, 6, 5)).values())
				.as("2026-06-05 에 배달 정산 입금이 실재한다(같은 날 재료비와 합산된 순액)")
				.isNotEmpty();
	}

	@Test
	@DisplayName("학습 입력은 cutoff 이하만 있고, Fixture 의 status 를 그대로 옮긴다 (BR-002, CLAUDE.md §14)")
	void trainingEntriesKeepFixtureStatusAndStayBeforeCutoff() {
		LocalDate cutoff = LocalDate.of(2026, 5, 31);
		List<CashflowEntry> training = BacktestSeedDataset.load(SEED_VERSION).entriesUpTo(cutoff);

		assertThat(training).isNotEmpty().allSatisfy(e -> {
			assertThat(e.date()).isBeforeOrEqualTo(cutoff);
			// 이 구간은 전부 은행 실입금·실출금이다. 분류를 Simulation 이 덮어쓰지 않고
			// Financial 이 만든 status 를 그대로 싣는다 — 덮어쓰면 같은 사건이 계층마다
			// 다른 상태를 갖게 된다.
			assertThat(e.origin()).isEqualTo(CashflowEntry.Origin.OBSERVED);
		});
	}

	@Test
	@DisplayName("검증 구간 실제 잔액 3개월 — 마지막 값이 골든 Twin 의 openingBalance 와 같다 (hand-check §9.3)")
	void actualClosingBalancesMatchGoldenTwinOpeningBalance() {
		BacktestExecutor.Result result = run();

		assertThat(result.trainingEndBalance())
				.as("학습 마지막 월말 잔액 = main 6,456,900 + reserve 2,443,500").isEqualTo(8_900_400L);

		List<BacktestExecutor.MonthResult> monthly = result.forecast().monthly();
		assertThat(monthly).hasSize(3);
		assertThat(monthly.get(0).actualClosingBalance()).isEqualTo(10_774_900L);
		assertThat(monthly.get(1).actualClosingBalance()).isEqualTo(16_731_900L);
		assertThat(monthly.get(2).actualClosingBalance())
				.as("12개월 누적의 끝은 golden/financial-twin.json 의 openingBalance 와 일치해야 한다")
				.isEqualTo(18_007_900L);

		// reserve 계좌는 분기 이자만 움직인다(2026-06 에 +14,700). 계좌별로 나눠 계산하면
		// 그 이월을 빠뜨리기 쉬운데, 이 경로는 계좌 합산이라 구조적으로 그 함정이 없다 —
		// 6월 순현금흐름 1,874,500 = main 증분 1,859,800 + reserve 증분 14,700.
		assertThat(monthly.get(0).actualNetCashFlow()).isEqualTo(1_874_500L);
		assertThat(monthly.get(1).actualNetCashFlow()).isEqualTo(5_957_000L);
		assertThat(monthly.get(2).actualNetCashFlow()).isEqualTo(1_276_000L);
	}

	@Test
	@DisplayName("fold 하한 — periodStart 이전 흐름은 버리고, periodStart~trainStart 사이만 첫 달에 접는다")
	void foldOnlyAppliesBetweenPeriodStartAndTrainStart() {
		// 합성 Fixture(src/test/resources/seed/9.9.0-fold-test) — SEED 1.0.0 은 periodStart ==
		// trainStartMonth 라 fold 분기가 죽은 코드다(2026-09-16 3라운드 리뷰). 이 Fixture 는
		// periodStart(2025-08-01) 를 trainStartMonth(2025-09, evaluationBaseMonth=2026-06 기준)
		// 보다 한 달 앞에 둬서 두 경계를 모두 실행시킨다:
		//   2025-07-15  -500,000  periodStart(2025-08) 이전 → 버려야 한다(이미 openingBalance 에 반영)
		//   2025-08-10  +300,000  periodStart 월, trainStart 이전 → 첫 학습월(2025-09)에 접어야 한다
		//   2025-09~2026-05 매달 +100,000 (9개월), 2026-06~08 매달 +200,000(검증 실제값)
		//
		// 세 가지 구현이 서로 다른 값을 낸다 — 이 테스트는 그 중 정답 하나만 통과시킨다.
		//   버리지도 접지도 않음(원래 있던 continue) → 11,200,000 - 300,000 = 10,900,000
		//   하한 없이 전부 접음(직전 라운드의 fold)      → 11,200,000 - 300,000 - 100,000 = 10,700,000
		//   버리고 나서 접음(이번 정정)                  → 11,200,000  ← 정답
		BacktestExecutor.Result result = BacktestExecutor.run(
				STORE_ID, BacktestSeedDataset.load("9.9.0-fold-test"), YearMonth.of(2026, 6));

		assertThat(result.trainingEndBalance())
				.as("openingBalance 10,000,000 + (2025-09 월: 100,000 own + 300,000 folded) + "
						+ "2025-10~2026-05 8개월 × 100,000")
				.isEqualTo(11_200_000L);
	}

	@Test
	@DisplayName("검증 구간 실제값은 예측에 영향을 주지 않는다 — 학습 구간만으로 예측이 정해진다")
	void predictionsDependOnlyOnTrainingWindow() {
		BacktestExecutor.Result result = run();

		// 예측 3개월은 학습 마지막 3개월(2026-03·04·05)의 영업일당 평균에서만 나온다.
		// 검증 구간 실제값(1,874,500 / 5,957,000 / 1,276,000)과 완전히 다른 값이라는 사실이
		// "실제값을 베끼지 않았다"를 보여준다 — 베꼈다면 MAE 가 0 이었을 것이다.
		assertThat(result.forecast().monthly()).extracting(BacktestExecutor.MonthResult::predictedNetCashFlow)
				.containsExactly(514_487L, 555_646L, 514_487L);
		assertThat(result.forecast().netCashFlowOverall().mae()).isEqualTo(2_507_627L);
	}
}
