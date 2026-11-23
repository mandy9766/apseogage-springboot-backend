package com.ssafy.apseogage.simulation.engine.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * QA-003 Phase A — Simulation 골든 회귀·KPI·결과 계약 일관성 검증
 * (docs/specs/2026-09-10-simulation-golden-regression.md).
 *
 * <p>{@link GoldenBaselineTest}가 손검산 앵커와 두 축의 기본 형태를 고정한다면, 이 클래스는
 * <b>SCENARIO 9개 케이스 전체</b>를 {@link SimulationEngine#runDaily}·{@link SimulationEngine#runMonthly}
 * (BE-021·BE-022 신규 API)로 돌려 대조한다. 두 축 결합 경로({@link SimulationEngine#run})가
 * 아직 프로덕션 Worker 가 쓰는 경로이고 {@code DailyRisk}·{@code MonthlyRisk}(BE-023 이 저장할
 * 실제 타입)를 만들지 않으므로, 이 클래스는 신규 API 만 검증 대상으로 삼는다.
 *
 * <h2>자기 검증을 피한다</h2>
 * {@link #independentEndingBalances} 는 Engine·DailyLedger·MonthlyProjection 을 전혀 호출하지
 * 않고 Fixture 원본 흐름을 브루트포스(버킷마다 전체 엔트리 스캔)로 다시 누적한다. Engine 이
 * 쓰는 정렬-커서 단일 패스 알고리즘과 다른 전략이라, 같은 버그가 양쪽에 동시에 날 확률이 낮다.
 * Engine 결과·독립 재계산·동결된 골든 정답 세 곳이 맞아야 통과한다.
 *
 * <h2>세 지표를 섞지 않는다</h2>
 * Fixture 의 {@code monthly.safetyMargin} 은 계약의 {@code minimumGoalMargin} 이 아니라
 * {@code minimumMonthEndBalance - minimumReserve} 파생값이다. {@link #threeMetricsAreDistinct()}
 * 가 이 구분을 리터럴로 고정한다.
 *
 * <h2>Fixture 의 옛 reserveBreach 규칙</h2>
 * 골든 생성기는 <b>음수 달을 reserveBreach 에서 제외</b>했다(개정 전 BR-006). 이 프로젝트는
 * BR-006 을 "0 이상이든 음수든 minimumReserve 미만이면 위반"으로 개정했다(BR-005 와 겹칠 수
 * 있음). 그래서 Cash Gap 이 있는 축·케이스는 golden 의 {@code reserveBreach} 필드를 직접
 * 대조하지 않는다. 대신 모든 SCENARIO에서 독립 재계산한 위반·회복 시점과 Engine 값을 직접
 * 대조하고, {@link #assertReserveBreachConsistent}는 golden 호환성 불변식만 보조로 확인한다.
 *
 * <p><b>어긋나면 골든 파일을 고치지 않는다.</b> 요구사항 → 계산 근거 → 구현 순으로 재검토한다.
 */
class GoldenScenarioRegressionTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final JsonNode twin = read("golden/financial-twin.json");
	private final JsonNode caseInputs = read("golden/scenario-inputs.json").path("cases");
	private final JsonNode caseResults = read("golden/scenario-results.json").path("cases");
	private final JsonNode baseline = read("golden/baseline-result.json");
	private final JsonNode manifest = read("manifest.json");
	private final SimulationEngine engine = new SimulationEngine();

	private final Money minimumReserve = Money.of(twin.path("minimumReserve").asLong());
	private final LocalDate baseDate = LocalDate.parse(
			baseline.path("engineContract").path("baseDate").asText());
	private final LocalDate balanceAsOf = LocalDate.parse(twin.path("asOfDate").asText());

	// ────────────────────────────────────────────────────────────
	// 1. SCENARIO 9개 케이스 전체 — runDaily·runMonthly(신규 API) 대 골든 정답

	@TestFactory
	@DisplayName("SCENARIO 9개 케이스 전체가 runDaily·runMonthly 신규 API 로 골든과 원 단위 일치한다 (FR-BT-002)")
	List<DynamicTest> allScenarioCasesMatchGoldenViaNewApi() {
		List<DynamicTest> tests = new ArrayList<>();
		for (JsonNode input : caseInputs) {
			if (!"SCENARIO".equals(input.path("kind").asText())) {
				continue;
			}
			String caseId = input.path("caseId").asText();
			JsonNode expected = caseOf(caseResults, caseId);
			List<CashflowEntry> scenarioEntries = entriesOf(input.path("entries"));

			tests.add(DynamicTest.dynamicTest(caseId + " [daily/runDaily]",
					() -> assertDailyRiskMatchesGolden(
							runDaily(scenarioEntries).risk(), expected.path("daily"), caseId)));
			tests.add(DynamicTest.dynamicTest(caseId + " [monthly/runMonthly]",
					() -> assertMonthlyRiskMatchesGolden(
							runMonthly(scenarioEntries).risk(), expected.path("monthly"), minimumReserve, caseId)));
		}
		assertThat(tests).as("SCENARIO 케이스가 하나도 없다").isNotEmpty();
		return tests;
	}

	// ────────────────────────────────────────────────────────────
	// 2. 동일 입력 2회 실행 — 9개 케이스 전체 결정론 (NFR-001)

	@TestFactory
	@DisplayName("SCENARIO 9개 케이스 전체가 동일 입력 2회 실행에서 원 단위까지 같다 (NFR-001)")
	List<DynamicTest> allScenarioCasesAreDeterministic() {
		List<DynamicTest> tests = new ArrayList<>();
		for (JsonNode input : caseInputs) {
			if (!"SCENARIO".equals(input.path("kind").asText())) {
				continue;
			}
			String caseId = input.path("caseId").asText();
			List<CashflowEntry> scenarioEntries = entriesOf(input.path("entries"));

			tests.add(DynamicTest.dynamicTest(caseId + " [daily 반복]",
					() -> assertThat(runDaily(scenarioEntries)).isEqualTo(runDaily(scenarioEntries))));
			tests.add(DynamicTest.dynamicTest(caseId + " [monthly 반복]",
					() -> assertThat(runMonthly(scenarioEntries)).isEqualTo(runMonthly(scenarioEntries))));
		}
		assertThat(tests).isNotEmpty();
		return tests;
	}

	// ────────────────────────────────────────────────────────────
	// 3. 세 지표 분리 (Spec §2 — safety_margin 혼동 방지)

	@Test
	@DisplayName("일별 minimumReserveMargin·월별 minimumGoalMargin·Fixture monthly.safetyMargin(파생값)은 서로 다른 지표다")
	void threeMetricsAreDistinct() {
		DailyLedger daily = runDaily(List.of());
		MonthlyProjection monthly = runMonthly(List.of());

		// ① 일별 최소 유지 마진 — Baseline 손검산 12,628,700원 (hand-check.md §6)
		long dailyReserveMargin = daily.risk().minimumReserveMargin().won();
		assertThat(dailyReserveMargin).isEqualTo(12_628_700L);

		// ② 월별 목표 마진 — OperatingPolicy 가 없는 골든에서는 null. 0원이 아니다 (BR-007)
		assertThat(monthly.risk().minimumGoalMargin())
				.as("월별 목표가 없으면 minimumGoalMargin 은 null 이지 0 이 아니다")
				.isNull();

		// ③ Fixture 옛 이름 monthly.safetyMargin — minimumMonthEndBalance - minimumReserve 파생값.
		//    ②(minimumGoalMargin, null)와 다른 값이고 ①(일별)과도 다른 값이다.
		long derivedThirdMetric = monthly.risk().minimumMonthEndBalance().minus(minimumReserve).won();
		long fixtureMonthlySafetyMargin = monthlyReserveMargin(baseline.path("monthly"));
		assertThat(derivedThirdMetric)
				.as("Fixture monthly.safetyMargin 은 minimumMonthEndBalance - minimumReserve 파생값이다")
				.isEqualTo(fixtureMonthlySafetyMargin);
		assertThat(derivedThirdMetric)
				.as("세 번째 지표(월별 파생)는 일별 minimumReserveMargin 과 다른 값이다 — 해상도가 다르다")
				.isNotEqualTo(dailyReserveMargin);

		// 세 지표가 서로 다른 자리에서 온다는 것을 축 형태로도 고정한다.
		assertThat(daily.days()).as("일별 축은 30칸").hasSize(30);
		assertThat(monthly.months()).as("월별 축은 12칸").hasSize(12);
		assertThat(monthly.months().get(11).month())
				.as("월별 마지막 칸은 baseMonth+11 — 30일 뒤에 붙이지 않는다 (BR-008)")
				.isEqualTo(YearMonth.from(baseDate).plusMonths(11));
	}

	// ────────────────────────────────────────────────────────────
	// 4. Engine 독립 재계산기 — Baseline·Cash Gap·Reserve Breach·회복/미회복 케이스

	@TestFactory
	@DisplayName("독립 재계산기(Engine 미호출)가 Engine 결과·골든 정답과 원 단위 일치한다")
	List<DynamicTest> independentRecalculationMatchesEngineAndGolden() {
		List<DynamicTest> tests = new ArrayList<>();
		addIndependentRecalculationTests(tests, "BASELINE", List.of(), baseline);
		for (JsonNode input : caseInputs) {
			if (!"SCENARIO".equals(input.path("kind").asText())) {
				continue;
			}
			String caseId = input.path("caseId").asText();
			addIndependentRecalculationTests(
					tests, caseId, entriesOf(input.path("entries")), caseOf(caseResults, caseId));
		}
		assertThat(tests).as("독립 재계산 대상이 없다").isNotEmpty();
		return tests;
	}

	private void addIndependentRecalculationTests(
			List<DynamicTest> tests, String caseId, List<CashflowEntry> scenarioEntries, JsonNode expected) {
		tests.add(DynamicTest.dynamicTest(caseId + " [daily 독립 재계산]",
				() -> assertIndependentDailyMatches(scenarioEntries, expected.path("daily"), caseId)));
		tests.add(DynamicTest.dynamicTest(caseId + " [monthly 독립 재계산]",
				() -> assertIndependentMonthlyMatches(scenarioEntries, expected.path("monthly"), caseId)));
	}

	private void assertIndependentDailyMatches(List<CashflowEntry> scenarioEntries, JsonNode expected, String label) {
		List<Bucket> buckets = new ArrayList<>();
		for (int i = 0; i < 30; i++) {
			LocalDate day = baseDate.plusDays(i);
			buckets.add(new Bucket(day, day));
		}
		List<CashflowEntry> entries = combinedEntries(scenarioEntries);
		Money opening = Money.of(twin.path("openingBalance").asLong());
		List<Money> endings = independentEndingBalances(opening, balanceAsOf, buckets, entries, false);
		LedgerCheck check = evaluate(buckets, endings, minimumReserve);

		JsonNode lowest = expected.path("lowestPoint");
		assertThat(check.lowestBalance().won()).as("%s 독립 재계산 최저 잔액", label)
				.isEqualTo(lowest.path("closingBalance").asLong());
		assertThat(check.lowestBalanceOn()).as("%s 독립 재계산 최저 잔액일", label)
				.isEqualTo(LocalDate.parse(lowest.path("date").asText()));

		// Engine(runDaily)과도 일치해야 한다 — 골든 하나에만 우연히 맞은 것이 아님을 확인한다.
		DailyRisk engineRisk = runDaily(scenarioEntries).risk();
		assertThat(check.lowestBalance()).as("%s 독립 재계산 vs Engine 최저 잔액", label)
				.isEqualTo(engineRisk.minimumBalance());
		assertThat(check.lowestBalanceOn()).as("%s 독립 재계산 vs Engine 최저 잔액일", label)
				.isEqualTo(engineRisk.minimumBalanceAt());
		assertThat(check.firstGapOn()).as("%s 독립 재계산 vs Engine Cash Gap 시작", label)
				.isEqualTo(engineRisk.firstCashGapAt());
		assertThat(check.gapRecoveredOn()).as("%s 독립 재계산 vs Engine Cash Gap 회복", label)
				.isEqualTo(engineRisk.cashGapRecoveryAt());
		assertThat(check.firstBreachOn()).as("%s 독립 재계산 vs Engine 최소 유지 잔액 위반 시작", label)
				.isEqualTo(engineRisk.firstReserveBreachAt());
		assertThat(check.breachRecoveredOn()).as("%s 독립 재계산 vs Engine 최소 유지 잔액 위반 회복", label)
				.isEqualTo(engineRisk.reserveRecoveryAt());
	}

	private void assertIndependentMonthlyMatches(List<CashflowEntry> scenarioEntries, JsonNode expected, String label) {
		YearMonth baseMonth = YearMonth.from(baseDate);
		List<Bucket> buckets = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			YearMonth ym = baseMonth.plusMonths(i);
			buckets.add(new Bucket(ym.atDay(1), ym.atEndOfMonth()));
		}
		List<CashflowEntry> entries = combinedEntries(scenarioEntries);
		Money opening = Money.of(twin.path("openingBalance").asLong());
		List<Money> endings = independentEndingBalances(opening, balanceAsOf, buckets, entries, true);
		LedgerCheck check = evaluate(buckets, endings, minimumReserve);

		JsonNode lowest = expected.path("lowestPoint");
		assertThat(check.lowestBalance().won()).as("%s 독립 재계산 최저 월말 잔액", label)
				.isEqualTo(lowest.path("closingBalance").asLong());
		assertThat(YearMonth.from(check.lowestBalanceOn())).as("%s 독립 재계산 최저 월", label)
				.isEqualTo(YearMonth.from(LocalDate.parse(lowest.path("date").asText())));

		MonthlyRisk engineRisk = runMonthly(scenarioEntries).risk();
		assertThat(check.lowestBalance()).as("%s 독립 재계산 vs Engine 최저 월말 잔액", label)
				.isEqualTo(engineRisk.minimumMonthEndBalance());
		assertThat(YearMonth.from(check.lowestBalanceOn())).as("%s 독립 재계산 vs Engine 최저 월", label)
				.isEqualTo(engineRisk.minimumMonthEndBalanceMonth());
		assertThat(check.firstGapOn() == null ? null : YearMonth.from(check.firstGapOn()))
				.as("%s 독립 재계산 vs Engine Cash Gap 시작월", label)
				.isEqualTo(engineRisk.firstCashGapMonth());
		assertThat(check.gapRecoveredOn() == null ? null : YearMonth.from(check.gapRecoveredOn()))
				.as("%s 독립 재계산 vs Engine Cash Gap 회복월", label)
				.isEqualTo(engineRisk.cashGapRecoveryMonth());
		assertThat(check.firstBreachOn() == null ? null : YearMonth.from(check.firstBreachOn()))
				.as("%s 독립 재계산 vs Engine 최소 유지 잔액 위반 시작월", label)
				.isEqualTo(engineRisk.firstReserveBreachMonth());
		assertThat(check.breachRecoveredOn() == null ? null : YearMonth.from(check.breachRecoveredOn()))
				.as("%s 독립 재계산 vs Engine 최소 유지 잔액 위반 회복월", label)
				.isEqualTo(engineRisk.reserveRecoveryMonth());
	}

	@Test
	@DisplayName("골든 Fixture 파일은 manifest SHA-256과 일치한다")
	void goldenFixturesMatchManifestSha256() {
		List<String> mismatched = new ArrayList<>();
		int goldenFileCount = 0;
		for (JsonNode entry : manifest.path("files")) {
			if (!"GOLDEN".equals(entry.path("scope").asText())) {
				continue;
			}
			goldenFileCount++;
			String path = entry.path("path").asText();
			if (!entry.path("sha256").asText().equals(sha256(readBytes(path)))) {
				mismatched.add(path);
			}
		}
		assertThat(goldenFileCount).as("manifest GOLDEN 파일 수").isPositive();
		assertThat(mismatched).as("manifest SHA-256과 다른 골든 Fixture").isEmpty();
	}

	// ────────────────────────────────────────────────────────────
	// 5. 두 축이 같은 흐름을 이중 계산하지 않는다 (BR-008) — 케이스별 교차 검증

	@TestFactory
	@DisplayName("SCENARIO 케이스마다 일별 30칸 유입 합이 월별 기준월 칸 유입과 같다 — 이중 계산 없음 (BR-008)")
	List<DynamicTest> baseMonthDoesNotDoubleCount() {
		List<DynamicTest> tests = new ArrayList<>();
		for (JsonNode input : caseInputs) {
			if (!"SCENARIO".equals(input.path("kind").asText())) {
				continue;
			}
			String caseId = input.path("caseId").asText();
			List<CashflowEntry> scenarioEntries = entriesOf(input.path("entries"));

			tests.add(DynamicTest.dynamicTest(caseId, () -> {
				DailyLedger daily = runDaily(scenarioEntries);
				MonthlyProjection monthly = runMonthly(scenarioEntries);

				assertThat(daily.days()).as(caseId + " 일별 축은 30칸").hasSize(30);
				assertThat(monthly.months()).as(caseId + " 월별 축은 12칸").hasSize(12);
				assertThat(monthly.months().get(11).month())
						.as(caseId + " 월별 마지막 칸은 baseMonth+11 (BR-008)")
						.isEqualTo(YearMonth.from(baseDate).plusMonths(11));

				assertThat(daily.days()).as(caseId + " 일별 30칸은 전부 기준월 안에 있다 (baseDate 가 월초인 골든)")
						.allSatisfy(day -> assertThat(YearMonth.from(day.date()))
								.isEqualTo(monthly.months().get(0).month()));

				Money dailySumInflow = daily.days().stream().map(DailyLedger.Day::cashIn)
						.reduce(Money.ZERO, Money::plus);
				Money dailySumOutflow = daily.days().stream().map(DailyLedger.Day::cashOut)
						.reduce(Money.ZERO, Money::plus);
				assertThat(monthly.months().get(0).cashIn())
						.as(caseId + " 기준월 칸 유입 == 일별 30칸 유입 합")
						.isEqualTo(dailySumInflow);
				assertThat(monthly.months().get(0).cashOut())
						.as(caseId + " 기준월 칸 유출 == 일별 30칸 유출 합")
						.isEqualTo(dailySumOutflow);
			}));
		}
		assertThat(tests).isNotEmpty();
		return tests;
	}

	// ────────────────────────────────────────────────────────────
	// 골든 대조 헬퍼

	private static void assertDailyRiskMatchesGolden(DailyRisk risk, JsonNode expected, String label) {
		JsonNode lowest = expected.path("lowestPoint");
		assertThat(risk.minimumBalance().won()).as("%s 최저 잔액", label)
				.isEqualTo(lowest.path("closingBalance").asLong());
		assertThat(risk.minimumBalanceAt()).as("%s 최저 잔액 시점", label)
				.isEqualTo(LocalDate.parse(lowest.path("date").asText()));

		assertThat(risk.minimumReserveMargin().won()).as("%s 일별 최소 유지 마진", label)
				.isEqualTo(dailyReserveMargin(expected));

		JsonNode gap = expected.path("cashGap");
		if (gap.isNull() || gap.isMissingNode()) {
			assertThat(risk.firstCashGapAt()).as("%s Cash Gap 없음", label).isNull();
			assertThat(risk.cashGapRecoveryAt()).as("%s Cash Gap 없으니 회복도 없음", label).isNull();
			assertThat(risk.maximumShortfall()).as("%s 최대 부족액 0원", label).isEqualTo(Money.ZERO);
		} else {
			assertThat(risk.firstCashGapAt()).as("%s Cash Gap 시작", label)
					.isEqualTo(LocalDate.parse(gap.path("firstOccurredOn").asText()));
			assertThat(risk.maximumShortfall().won()).as("%s 최대 부족액", label)
					.isEqualTo(gap.path("maximumShortfall").asLong());
			assertThat(risk.cashGapRecoveryAt()).as("%s Cash Gap 회복", label)
					.isEqualTo(dateOrNull(gap.path("recoveredOn")));
		}

		assertReserveBreachConsistent(
				risk.firstReserveBreachAt(), risk.reserveRecoveryAt(), risk.firstCashGapAt(),
				expected.path("reserveBreach"), gap, label);
	}

	private static void assertMonthlyRiskMatchesGolden(
			MonthlyRisk risk, JsonNode expected, Money minimumReserve, String label) {
		JsonNode lowest = expected.path("lowestPoint");
		assertThat(risk.minimumMonthEndBalance().won()).as("%s 최저 월말 잔액", label)
				.isEqualTo(lowest.path("closingBalance").asLong());
		assertThat(risk.minimumMonthEndBalanceMonth()).as("%s 최저 월말 잔액 월", label)
				.isEqualTo(YearMonth.from(LocalDate.parse(lowest.path("date").asText())));

		JsonNode gap = expected.path("cashGap");
		if (gap.isNull() || gap.isMissingNode()) {
			assertThat(risk.firstCashGapMonth()).as("%s Cash Gap 없음", label).isNull();
			assertThat(risk.cashGapRecoveryMonth()).as("%s Cash Gap 없으니 회복도 없음", label).isNull();
			assertThat(risk.maximumMonthEndShortfall()).as("%s 최대 부족액 0원", label).isEqualTo(Money.ZERO);
		} else {
			assertThat(risk.firstCashGapMonth()).as("%s Cash Gap 시작월", label)
					.isEqualTo(YearMonth.from(LocalDate.parse(gap.path("firstOccurredOn").asText())));
			assertThat(risk.maximumMonthEndShortfall().won()).as("%s 최대 부족액", label)
					.isEqualTo(gap.path("maximumShortfall").asLong());
			assertThat(risk.cashGapRecoveryMonth()).as("%s Cash Gap 회복월", label)
					.isEqualTo(monthOrNull(gap.path("recoveredOn")));
		}

		LocalDate firstGapMonthAsDate = risk.firstCashGapMonth() == null ? null : risk.firstCashGapMonth().atDay(1);
		LocalDate firstBreachMonthAsDate =
				risk.firstReserveBreachMonth() == null ? null : risk.firstReserveBreachMonth().atDay(1);
		LocalDate breachRecoveredAsDate =
				risk.reserveRecoveryMonth() == null ? null : risk.reserveRecoveryMonth().atDay(1);
		assertReserveBreachConsistent(
				firstBreachMonthAsDate, breachRecoveredAsDate, firstGapMonthAsDate,
				expected.path("reserveBreach"), gap, label);

		// 세 번째 지표(Fixture monthly.safetyMargin, 파생값) — minimumGoalMargin 과 절대 대조하지 않는다.
		if (expected.has("safetyMargin")) {
			long derived = risk.minimumMonthEndBalance().minus(minimumReserve).won();
			assertThat(derived).as("%s Fixture monthly.safetyMargin (파생값)", label)
					.isEqualTo(monthlyReserveMargin(expected));
		}
	}

	/**
	 * Cash Gap 이 있는 축·케이스는 golden 의 {@code reserveBreach} 필드가 개정 전 규칙(음수 제외)을
	 * 쓰므로 직접 대조하지 않는다. 대신 <b>위반이 Gap 보다 늦게 시작할 수 없다</b>는 불변식만
	 * 확인한다 — {@code minimumReserve}(양수) 기준이 {@code 0}원 기준보다 항상 느슨하므로,
	 * 위반은 Gap 과 같거나 그보다 먼저 시작해야 한다.
	 *
	 * <p>Gap 이 없으면 두 규칙이 일치하므로 golden 값과 직접 대조한다.
	 */
	private static void assertReserveBreachConsistent(
			LocalDate actualBreachStart, LocalDate actualBreachRecovered, LocalDate actualGapStart,
			JsonNode expectedBreach, JsonNode expectedGap, String label) {

		boolean goldenHasGap = !(expectedGap.isNull() || expectedGap.isMissingNode());

		if (!goldenHasGap) {
			if (expectedBreach.isNull() || expectedBreach.isMissingNode()) {
				assertThat(actualBreachStart).as("%s 위반 없음 (Gap 없는 축 — golden 규칙과 일치)", label).isNull();
				assertThat(actualBreachRecovered).as("%s 위반 없으니 회복도 없음", label).isNull();
			} else {
				assertThat(actualBreachStart).as("%s 위반 시작 (Gap 없는 축 — golden 과 직접 대조)", label)
						.isEqualTo(LocalDate.parse(expectedBreach.path("firstOccurredOn").asText()));
				assertThat(actualBreachRecovered).as("%s 위반 회복", label)
						.isEqualTo(dateOrNull(expectedBreach.path("recoveredOn")));
			}
			return;
		}

		// Gap 이 있는 축 — golden.reserveBreach 는 개정 전 규칙(음수 제외)이라 직접 대조하지 않는다.
		assertThat(actualBreachStart)
				.as("%s Cash Gap 이 있으면 개정 BR-006 상 위반도 반드시 있어야 한다 (음수는 위반이기도 하다)", label)
				.isNotNull();
		assertThat(actualBreachStart)
				.as("%s 위반은 Gap 과 같거나 그보다 먼저 시작한다 (minimumReserve > 0 이 0 보다 느슨한 기준)", label)
				.isBeforeOrEqualTo(actualGapStart);
	}

	// ────────────────────────────────────────────────────────────
	// 독립 재계산기 — Engine·DailyLedger·MonthlyProjection 을 호출하지 않는다

	private record Bucket(LocalDate start, LocalDate end) {
	}

	private record LedgerCheck(
			Money lowestBalance, LocalDate lowestBalanceOn,
			LocalDate firstGapOn, LocalDate gapRecoveredOn,
			LocalDate firstBreachOn, LocalDate breachRecoveredOn) {
	}

	/**
	 * 버킷마다 <b>전체 엔트리를 다시 스캔</b>해 유입·유출을 누적한다 (브루트포스, O(버킷×엔트리)).
	 * Engine 이 쓰는 정렬-커서 단일 패스와 다른 전략이다. {@code balanceAsOf} 이전 흐름은
	 * 이미 {@code openingAtBalanceAsOf}에 반영된 것으로 보고 건너뛴다. 월별 축은 당일도 제외하고,
	 * 일별 축은 당일을 포함한다. 첫 버킷 시작 전의 남은 흐름은 첫 버킷에 접는다 —
	 * FIN-I01·BE-021·BE-022 계약과 같은 규칙이지만 별도 코드로 구현한다.
	 */
	private static List<Money> independentEndingBalances(
			Money openingAtBalanceAsOf, LocalDate balanceAsOf, List<Bucket> buckets, List<CashflowEntry> entries,
			boolean excludeBalanceAsOf) {

		List<Money> endings = new ArrayList<>();
		Money running = openingAtBalanceAsOf;
		LocalDate firstBucketStart = buckets.get(0).start();

		for (int i = 0; i < buckets.size(); i++) {
			Bucket bucket = buckets.get(i);
			Money in = Money.ZERO;
			Money out = Money.ZERO;
			for (CashflowEntry entry : entries) {
				LocalDate date = entry.date();
				if (date.isBefore(balanceAsOf) || (excludeBalanceAsOf && date.isEqual(balanceAsOf))) {
					continue; // 이미 openingAtBalanceAsOf 에 반영됐다.
				}
				boolean withinThisBucket = !date.isBefore(bucket.start()) && !date.isAfter(bucket.end());
				boolean foldedIntoFirstBucket = i == 0 && date.isBefore(firstBucketStart);
				if (!withinThisBucket && !foldedIntoFirstBucket) {
					continue;
				}
				if (entry.amount().isNegative()) {
					out = out.plus(entry.amount().negated());
				} else {
					in = in.plus(entry.amount());
				}
			}
			running = running.plus(in).minus(out);
			endings.add(running);
		}
		return endings;
	}

	/** 버킷별 종료 잔액 시퀀스에서 최저점·Cash Gap·Reserve Breach 최초 발생·회복을 뽑아낸다. */
	private static LedgerCheck evaluate(List<Bucket> buckets, List<Money> endings, Money minimumReserve) {
		Money lowest = null;
		LocalDate lowestOn = null;
		LocalDate gapStart = null;
		LocalDate gapRecovered = null;
		LocalDate breachStart = null;
		LocalDate breachRecovered = null;

		for (int i = 0; i < buckets.size(); i++) {
			Money balance = endings.get(i);
			LocalDate at = buckets.get(i).start();

			if (lowest == null || balance.isLessThan(lowest)) {
				lowest = balance;
				lowestOn = at;
			}
			if (balance.isNegative()) {
				if (gapStart == null) {
					gapStart = at;
				}
			} else if (gapStart != null && gapRecovered == null) {
				gapRecovered = at;
			}
			if (balance.isLessThan(minimumReserve)) {
				if (breachStart == null) {
					breachStart = at;
				}
			} else if (breachStart != null && breachRecovered == null) {
				breachRecovered = at;
			}
		}
		return new LedgerCheck(lowest, lowestOn, gapStart, gapRecovered, breachStart, breachRecovered);
	}

	// ────────────────────────────────────────────────────────────
	// 공용 헬퍼 (GoldenBaselineTest 와 별도 — 두 테스트 클래스는 서로 의존하지 않는다)

	private List<CashflowEntry> combinedEntries(List<CashflowEntry> scenarioEntries) {
		List<CashflowEntry> entries = new ArrayList<>(entriesOf(twin.path("entries")));
		entries.addAll(scenarioEntries);
		return entries;
	}

	private DailyLedger runDaily(List<CashflowEntry> scenarioEntries) {
		DailyLedgerInput input = new DailyLedgerInput(
				twin.path("storeId").asLong(),
				twin.path("twinVersion").asLong(),
				baseDate,
				balanceAsOf,
				Money.of(twin.path("openingBalance").asLong()),
				minimumReserve,
				"HIGH",
				List.of(),
				combinedEntries(scenarioEntries));

		return engine.runDaily(input);
	}

	/** 골든 Fixture 로 {@link SimulationEngine#runMonthly} 를 돌린다 — GoldenBaselineTest#runMonthly 와 같은 가정. */
	private MonthlyProjection runMonthly(List<CashflowEntry> scenarioEntries) {
		YearMonth baseMonth = YearMonth.from(baseDate);
		MonthlyProjectionInput input = new MonthlyProjectionInput(
				twin.path("storeId").asLong(),
				twin.path("twinVersion").asLong(),
				baseDate,
				balanceAsOf,
				Money.of(twin.path("openingBalance").asLong()),
				Money.of(twin.path("openingBalance").asLong()),
				Money.ZERO,
				Money.ZERO,
				minimumReserve,
				null,
				baseMonth.plusMonths(11).atEndOfMonth(),
				"HIGH",
				List.of(),
				combinedEntries(scenarioEntries));

		return engine.runMonthly(input);
	}

	private static List<CashflowEntry> entriesOf(JsonNode node) {
		List<CashflowEntry> entries = new ArrayList<>();
		for (JsonNode entry : node) {
			entries.add(new CashflowEntry(
					LocalDate.parse(entry.path("date").asText()),
					Money.of(entry.path("amount").asLong()),
					CashflowEntry.Origin.valueOf(entry.path("origin").asText())));
		}
		return entries;
	}

	private static JsonNode caseOf(JsonNode cases, String caseId) {
		for (JsonNode node : cases) {
			if (caseId.equals(node.path("caseId").asText())) {
				return node;
			}
		}
		throw new AssertionError("골든 파일에 사례가 없다: " + caseId);
	}

	private static LocalDate dateOrNull(JsonNode node) {
		return node.isNull() || node.isMissingNode() ? null : LocalDate.parse(node.asText());
	}

	private static YearMonth monthOrNull(JsonNode node) {
		LocalDate date = dateOrNull(node);
		return date == null ? null : YearMonth.from(date);
	}

	/** Fixture의 옛 daily.safetyMargin은 계약의 minimumReserveMargin에 대응한다. */
	private static long dailyReserveMargin(JsonNode expected) {
		return expected.path("safetyMargin").path("amount").asLong();
	}

	/** Fixture의 옛 monthly.safetyMargin은 월말 잔액과 minimumReserve의 파생 차이다. */
	private static long monthlyReserveMargin(JsonNode expected) {
		return expected.path("safetyMargin").path("amount").asLong();
	}

	private static byte[] readBytes(String relativePath) {
		String location = "seed/1.0.0/" + relativePath;
		try (InputStream in = GoldenScenarioRegressionTest.class.getClassLoader().getResourceAsStream(location)) {
			return Objects.requireNonNull(in, "classpath 에 Fixture 가 없다: " + location).readAllBytes();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static String sha256(byte[] content) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 은 모든 JVM 에 있다", e);
		}
	}

	private static JsonNode read(String relativePath) {
		String location = "seed/1.0.0/" + relativePath;
		try (InputStream in = GoldenScenarioRegressionTest.class.getClassLoader().getResourceAsStream(location)) {
			Objects.requireNonNull(in, "classpath 에 골든 픽스처가 없다: " + location
					+ " — 빌드가 infra/seed 를 복사했는지 확인한다");
			return MAPPER.readTree(in);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
