package com.ssafy.apseogage.simulation.backtest.application;

import com.ssafy.apseogage.simulation.backtest.domain.BenchmarkCalculator;
import com.ssafy.apseogage.simulation.backtest.domain.BenchmarkCalculator.BenchmarkResult;
import com.ssafy.apseogage.simulation.backtest.domain.ForecastRule;
import com.ssafy.apseogage.simulation.backtest.domain.LeakageGuard;
import com.ssafy.apseogage.simulation.backtest.domain.MetricsCalculator;
import com.ssafy.apseogage.simulation.backtest.domain.MetricsCalculator.ErrorMetric;
import com.ssafy.apseogage.simulation.backtest.infrastructure.BacktestSeedDataset;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * QA-009 백테스트 실행 오케스트레이션 (Spec 2026-09-15-seed-backtest-execution §구현범위 2~6).
 *
 * <p>{@code SimulationJobWorker.runBacktest}가 부른다.
 *
 * <p><b>{@code SimulationEngine} 을 부르지 않는다.</b> 엔진은 <b>12개월 전망</b> 도구라
 * {@code MonthlyProjectionInput} 이 "{@code coverageThrough} 까지 entries 가 빠짐없이 채워져
 * 있어야 한다 — 없는 구간을 0원·추정으로 채우지 않는다(OQ-031)"를 생성자에서 강제한다. 학습
 * 구간은 <b>9개월</b>이라 이 계약을 만족시킬 방법이 없고, 검증 구간 3개월을 채운 척하려면
 * {@code coverageThrough} 에 실제 데이터가 없는 날짜를 넣어야 한다 — 그 불변식이 막으려던
 * 상황을 불변식을 통과한 채로 만드는 것이다. 엔진이 이 경로에서 해주는 일은 "월별 합산 +
 * 러닝 잔액" 뿐이고(카드·목표·최소유지잔액이 전부 없다), 그것은 검증 구간 실제값을 구할 때
 * 이미 쓰고 있는 것과 같은 6줄이다. 그래서 두 구간을 같은 방식으로 집계한다 — 값은 원 단위로
 * 동일하며 {@code InternalBacktestControllerTest} 의 골든 단언이 그것을 판정한다.
 *
 * <p>같은 이유로 이 클래스는 {@code twinVersion} 센티널({@code 0L})도 만들지 않는다
 * (Spec §핵심설계 2 — 존재하지 않는 "Twin 버전 0번"을 도메인 객체에 넣지 않는다).
 */
public final class BacktestExecutor {

	/**
	 * 학습 구간 집계 로직의 버전 (FR-BT-007 — 동일 버전 묶음으로 원 단위 재현).
	 *
	 * <p>이 값이 없으면 {@code SimulationEngine.ENGINE_VERSION} 이 대신 이 계산식을 덮게 되는데,
	 * 이 클래스는 {@code SimulationEngine} 을 호출하지 않는다 — 학습 집계(월별 합산 + 러닝 잔액 +
	 * fold)를 고쳐도 {@code ENGINE_VERSION} 은 그대로라 재현 버전 묶음이 실제 계산식 변경을
	 * 반영하지 못한다(2026-09-16 리뷰). 이 상수를 {@code simulation_run.engine_version} 과
	 * 응답 {@code versions.simulationEngineVersion} 양쪽에 쓴다 — "이 실행을 계산한 것이 무엇인가"의
	 * 실제 답이 이 클래스이기 때문이다.
	 */
	public static final String VERSION = "backtest-holdout-aggregation-v1";

	/** 9개월 학습 / 3개월 검증 (FR-BT-004). Fixture 가 다른 길이를 갖게 되면 그때 파라미터화한다. */
	private static final int TRAIN_MONTHS = 9;
	private static final int VALIDATION_MONTHS = 3;

	private BacktestExecutor() {
	}

	/** 예측 거리(월) 하나의 실제·예측 짝 — MAE/WAPE 계산과 {@code backtest_timeline} 저장의 공통 단위. */
	public record MonthResult(YearMonth month, long predictedNetCashFlow, long actualNetCashFlow,
			long predictedClosingBalance, long actualClosingBalance) {

		public long balanceDifference() {
			// FR-BT-006 — 부호를 뒤집지 않는다.
			return actualClosingBalance - predictedClosingBalance;
		}
	}

	/** 예측 규칙 하나(또는 벤치마크 하나)의 3개월 결과 + 지표. */
	public record MethodOutcome(List<MonthResult> monthly, ErrorMetric netCashFlowOverall,
			List<ErrorMetric> netCashFlowByHorizon, ErrorMetric balanceOverall) {
	}

	public record Result(LocalDate trainStart, LocalDate trainEnd, LocalDate validationStart,
			LocalDate validationEnd, long trainingEndBalance, MethodOutcome forecast,
			MethodOutcome primaryBenchmark, MethodOutcome secondaryBenchmark) {
	}

	/**
	 * @param evaluationBaseMonth 검증 구간 첫 달 (SEED 실행은 {@code 2026-06} 고정, OQ-021 은
	 *     대신 확정하지 않는다 — Spec §관련 OQ)
	 * @throws LeakageGuard.FutureDataLeakageException 학습 입력에 검증 구간 날짜가 섞였으면
	 */
	public static Result run(long storeId, BacktestSeedDataset dataset, YearMonth evaluationBaseMonth) {
		Objects.requireNonNull(dataset, "dataset");
		Objects.requireNonNull(evaluationBaseMonth, "evaluationBaseMonth");

		YearMonth trainStartMonth = evaluationBaseMonth.minusMonths(TRAIN_MONTHS);
		YearMonth trainEndMonth = evaluationBaseMonth.minusMonths(1);
		List<YearMonth> validationMonths = new ArrayList<>(VALIDATION_MONTHS);
		for (int i = 0; i < VALIDATION_MONTHS; i++) {
			validationMonths.add(evaluationBaseMonth.plusMonths(i));
		}
		LocalDate trainStart = trainStartMonth.atDay(1);
		LocalDate trainEnd = trainEndMonth.atEndOfMonth();
		LocalDate validationStart = evaluationBaseMonth.atDay(1);
		LocalDate validationEnd = validationMonths.get(VALIDATION_MONTHS - 1).atEndOfMonth();

		// §구현범위 6 — 학습 입력을 만들기 전에 cutoff 로 자르고, 만든 뒤 한 번 더 확인한다.
		// 아래 학습 집계가 쓰는 것이 정확히 이 리스트다 — 검사 대상과 계산 대상이 같아야 검사가
		// 의미를 갖는다.
		List<CashflowEntry> trainingEntries = dataset.entriesUpTo(trainEnd);
		LeakageGuard.assertNoLeakage(trainingEntries, trainEnd);

		// ── 학습 구간 — 월별 합산 + 러닝 잔액 ──
		Map<YearMonth, Long> trainingMonthlyFlow = new LinkedHashMap<>();
		for (YearMonth month = trainStartMonth; !month.isAfter(trainEndMonth); month = month.plusMonths(1)) {
			trainingMonthlyFlow.put(month, 0L);
		}
		YearMonth periodStartMonth = dataset.periodStart();
		for (CashflowEntry entry : trainingEntries) {
			YearMonth month = YearMonth.from(entry.date());
			// ① 하한 스킵 — periodStart 이전 흐름은 이미 combinedOpeningBalance 에 반영된 값이다.
			// 한 번 더 더하면 이중 계상이라 버린다(SimulationEngine.runMonthly 의 balanceAsOf 이전
			// cursor 스킵과 같은 처리, 2026-09-16 리뷰에서 fold 만 넣고 이 하한을 빠뜨렸던 것을 정정).
			if (month.isBefore(periodStartMonth)) {
				continue;
			}
			// ② fold — cutoff 는 통과했지만 학습 시작월보다 이전인 흐름(Fixture 기간이 학습 구간보다
			// 긴 경우)은 버리지 않고 첫 학습월에 접는다 — SimulationEngine.foldIntoFirst 와 같은 처리.
			// 지금 SEED Fixture 는 periodStart == trainStartMonth 라 이 분기가 죽은 코드지만, 학습
			// 구간보다 긴 Fixture 가 들어오면 조용히 틀린 잔액을 낼 뻔했다.
			if (month.isBefore(trainStartMonth)) {
				month = trainStartMonth;
			}
			Long current = trainingMonthlyFlow.get(month);
			trainingMonthlyFlow.put(month, Math.addExact(current, entry.amount().won()));
		}

		long trainingEndBalance = dataset.combinedOpeningBalance();
		List<ForecastRule.TrainingMonth> last3 = new ArrayList<>(3);
		List<YearMonth> last3Months = new ArrayList<>(3);
		int index = 0;
		for (Map.Entry<YearMonth, Long> month : trainingMonthlyFlow.entrySet()) {
			trainingEndBalance = Math.addExact(trainingEndBalance, month.getValue());
			if (index >= TRAIN_MONTHS - 3) {
				last3.add(new ForecastRule.TrainingMonth(month.getKey(), month.getValue(),
						dataset.calendar().businessDaysIn(month.getKey())));
				last3Months.add(month.getKey());
			}
			index++;
		}

		// ── 검증 구간 실제값 — 학습과 완전히 분리된 경로다 ──
		List<Long> actualNetCashFlow = new ArrayList<>(VALIDATION_MONTHS);
		List<Long> actualClosingBalance = new ArrayList<>(VALIDATION_MONTHS);
		long runningActual = trainingEndBalance;
		for (YearMonth month : validationMonths) {
			long monthFlow = dataset.dailyNetCashFlow(month.atDay(1), month.atEndOfMonth()).values().stream()
					.mapToLong(Long::longValue).sum();
			runningActual = Math.addExact(runningActual, monthFlow);
			actualNetCashFlow.add(monthFlow);
			actualClosingBalance.add(runningActual);
		}

		List<ForecastRule.MonthPrediction> forecastPredictions =
				ForecastRule.predict(last3, trainingEndBalance, validationMonths, dataset.calendar());
		BenchmarkResult primary = BenchmarkCalculator.recentThreeMonthSameWeekdayAverage(
				last3Months, dataset.dailyNetCashFlow(last3Months.get(0).atDay(1), last3Months.get(2).atEndOfMonth()),
				trainingEndBalance, validationMonths);
		BenchmarkResult secondary = BenchmarkCalculator.previousMonthSameDay(
				trainEndMonth, dataset.dailyNetCashFlow(trainEndMonth.atDay(1), trainEndMonth.atEndOfMonth()),
				trainingEndBalance, validationMonths);

		MethodOutcome forecastOutcome = toOutcome(validationMonths, actualNetCashFlow, actualClosingBalance,
				forecastPredictions.stream().map(p -> new long[] {p.netCashFlow(), p.closingBalance()}).toList());
		MethodOutcome primaryOutcome = toOutcome(validationMonths, actualNetCashFlow, actualClosingBalance,
				primary.predictions().stream().map(p -> new long[] {p.netCashFlow(), p.closingBalance()}).toList());
		MethodOutcome secondaryOutcome = toOutcome(validationMonths, actualNetCashFlow, actualClosingBalance,
				secondary.predictions().stream().map(p -> new long[] {p.netCashFlow(), p.closingBalance()}).toList());

		return new Result(trainStart, trainEnd, validationStart, validationEnd, trainingEndBalance,
				forecastOutcome, primaryOutcome, secondaryOutcome);
	}

	private static MethodOutcome toOutcome(List<YearMonth> validationMonths, List<Long> actualNetCashFlow,
			List<Long> actualClosingBalance, List<long[]> predictedNetCashFlowAndBalance) {
		List<MonthResult> monthly = new ArrayList<>(validationMonths.size());
		List<Long> predictedNetCashFlow = new ArrayList<>(validationMonths.size());
		List<Long> predictedClosingBalance = new ArrayList<>(validationMonths.size());
		for (int i = 0; i < validationMonths.size(); i++) {
			long predNcf = predictedNetCashFlowAndBalance.get(i)[0];
			long predBal = predictedNetCashFlowAndBalance.get(i)[1];
			predictedNetCashFlow.add(predNcf);
			predictedClosingBalance.add(predBal);
			monthly.add(new MonthResult(validationMonths.get(i), predNcf, actualNetCashFlow.get(i),
					predBal, actualClosingBalance.get(i)));
		}
		ErrorMetric netCashFlowOverall = MetricsCalculator.compute(predictedNetCashFlow, actualNetCashFlow);
		List<ErrorMetric> byHorizon = new ArrayList<>(validationMonths.size());
		for (int i = 0; i < validationMonths.size(); i++) {
			byHorizon.add(MetricsCalculator.compute(
					List.of(predictedNetCashFlow.get(i)), List.of(actualNetCashFlow.get(i))));
		}
		ErrorMetric balanceOverall = MetricsCalculator.compute(predictedClosingBalance, actualClosingBalance);
		return new MethodOutcome(List.copyOf(monthly), netCashFlowOverall, List.copyOf(byHorizon), balanceOverall);
	}
}
