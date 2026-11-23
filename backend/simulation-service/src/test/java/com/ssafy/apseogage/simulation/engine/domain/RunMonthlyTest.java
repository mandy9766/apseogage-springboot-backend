package com.ssafy.apseogage.simulation.engine.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link SimulationEngine#runMonthly} — BE-022, Spec 2026-09-10-monthly-projection-engine.
 *
 * <p>골든 대조·달력 경계·FIN-I01 입력 경계는 {@link GoldenBaselineTest}가 맡는다. 여기서는
 * 30일 축({@link RunDailyTest})과 같은 구조로 원장 항등식·경계·결정론·거부 경로를 검증한다.
 */
class RunMonthlyTest {

	private static final LocalDate BASE = LocalDate.of(2026, 9, 1);
	private static final YearMonth BASE_MONTH = YearMonth.of(2026, 9);
	private static final long STORE_ID = 42L;
	private static final long TWIN_VERSION = 7L;

	private final SimulationEngine engine = new SimulationEngine();

	private static CashflowEntry entry(LocalDate date, long won, String eventId) {
		return new CashflowEntry(date, Money.of(won), CashflowEntry.Origin.EXPECTED,
				eventId, "BANK_ACCOUNT", null);
	}

	/** {@code monthStartBalance = openingBalance}(당월 실제 0원)인 가장 단순한 입력. */
	private static MonthlyProjectionInput input(Money opening, Money reserve, List<CashflowEntry> entries) {
		return new MonthlyProjectionInput(
				STORE_ID, TWIN_VERSION, BASE, BASE, opening, opening, Money.ZERO, Money.ZERO,
				reserve, null, BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), entries);
	}

	@Nested
	@DisplayName("원장 항등식")
	class LedgerIdentity {

		@Test
		@DisplayName("정확히 12칸이고 각 칸이 시작+유입-유출=종료를 만족하며 다음 칸 시작으로 이어진다")
		void twelveMonthsChained() {
			MonthlyProjection projection = engine.runMonthly(input(Money.of(1_000_000L), Money.of(100_000L),
					List.of(entry(BASE, 500_000L, "e1"), entry(BASE.plusMonths(2), -200_000L, "e2"))));

			assertThat(projection.months()).hasSize(12);
			assertThat(projection.months().get(0).month()).isEqualTo(BASE_MONTH);
			assertThat(projection.months().get(11).month()).isEqualTo(BASE_MONTH.plusMonths(11));
			assertThat(projection.baseMonth()).isEqualTo(BASE_MONTH);

			for (int i = 0; i < projection.months().size(); i++) {
				MonthlyProjection.Month month = projection.months().get(i);
				assertThat(month.startingBalance().plus(month.cashIn()).minus(month.cashOut()))
						.isEqualTo(month.endingBalance());
				assertThat(month.netCashFlow()).isEqualTo(month.cashIn().minus(month.cashOut()));
				if (i + 1 < projection.months().size()) {
					assertThat(projection.months().get(i + 1).startingBalance())
							.isEqualTo(month.endingBalance());
				}
			}
		}

		@Test
		@DisplayName("순현금흐름은 유입-유출이다 — 매출-비용으로 대체하지 않는다 (BE-022 상세 동작)")
		void netCashFlowIsInflowMinusOutflow() {
			// balanceAsOf(=BASE) 당일은 제외되므로(OQ-034) BASE.plusDays(1) 로 흐름을 둔다 —
			// 이 테스트는 경계가 아니라 순현금흐름 계산식을 검증한다.
			MonthlyProjection projection = engine.runMonthly(input(Money.of(1_000_000L), Money.of(0L),
					List.of(entry(BASE.plusDays(1), 700_000L, "e1"), entry(BASE.plusDays(1), -300_000L, "e2"))));

			assertThat(projection.months().get(0).netCashFlow()).isEqualTo(Money.of(400_000L));
		}
	}

	@Nested
	@DisplayName("경계 — 0원과 minimumReserve 동일")
	class Boundaries {

		@Test
		@DisplayName("월말 잔액이 정확히 0원이면 Cash Gap 이 아니다")
		void zeroIsNotCashGap() {
			MonthlyProjection projection = engine.runMonthly(input(Money.of(0L), Money.of(0L), List.of()));
			assertThat(projection.risk().firstCashGapMonth()).isNull();
		}

		@Test
		@DisplayName("월말 잔액이 정확히 minimumReserve 와 같으면 위반이 아니다")
		void exactReserveIsNotBreach() {
			MonthlyProjection projection = engine.runMonthly(
					input(Money.of(500_000L), Money.of(500_000L), List.of()));
			assertThat(projection.risk().firstReserveBreachMonth()).isNull();
			assertThat(projection.risk().reserveBreachMonthCount()).isZero();
		}

		@Test
		@DisplayName("minimumReserve 보다 1원 적으면 위반이다")
		void oneWonBelowReserveIsBreach() {
			MonthlyProjection projection = engine.runMonthly(
					input(Money.of(499_999L), Money.of(500_000L), List.of()));
			assertThat(projection.risk().firstReserveBreachMonth()).isEqualTo(BASE_MONTH);
			assertThat(projection.risk().reserveBreachMonthCount()).isEqualTo(12);
		}

		@Test
		@DisplayName("월말 잔액이 음수인 달은 Cash Gap 이면서 동시에 위반이고 위반 월 수에 포함된다")
		void negativeIsBothGapAndBreachAndCountedAsBreach() {
			MonthlyProjection projection = engine.runMonthly(
					input(Money.of(-100_000L), Money.of(500_000L), List.of()));
			assertThat(projection.risk().firstCashGapMonth()).isEqualTo(BASE_MONTH);
			assertThat(projection.risk().firstReserveBreachMonth()).isEqualTo(BASE_MONTH);
			assertThat(projection.risk().reserveBreachMonthCount()).isEqualTo(12);
		}

		@Test
		@DisplayName("회복 월 잔액이 정확히 0원이면 cashGapRecoveryMonth 다")
		void recoveryAtExactlyZero() {
			MonthlyProjection projection = engine.runMonthly(input(Money.of(-100_000L), Money.of(500_000L),
					List.of(entry(BASE.plusMonths(1), 100_000L, "e1"))));
			assertThat(projection.risk().firstCashGapMonth()).isEqualTo(BASE_MONTH);
			assertThat(projection.risk().cashGapRecoveryMonth()).isEqualTo(BASE_MONTH.plusMonths(1));
		}

		@Test
		@DisplayName("12개월 안에 미회복이면 해당 recoveryMonth 만 null 이다")
		void noRecoveryWithinPeriod() {
			MonthlyProjection projection = engine.runMonthly(
					input(Money.of(-100_000L), Money.of(500_000L), List.of()));
			assertThat(projection.risk().cashGapRecoveryMonth()).isNull();
			assertThat(projection.risk().firstCashGapMonth()).isNotNull();
		}

		@Test
		@DisplayName("최저 월말 잔액이 여러 달 동률이면 가장 이른 달을 선택한다")
		void tiedMinimumPicksEarliest() {
			MonthlyProjection projection = engine.runMonthly(input(Money.of(1_000_000L), Money.of(500_000L),
					List.of(entry(BASE.plusMonths(2), -500_000L, "e1"),
							entry(BASE.plusMonths(3), 500_000L, "e2"),
							entry(BASE.plusMonths(5), -500_000L, "e3"))));
			assertThat(projection.risk().minimumMonthEndBalanceMonth()).isEqualTo(BASE_MONTH.plusMonths(2));
		}

		@Test
		@DisplayName("최저 월말 잔액이 양수면 maximumMonthEndShortfall 은 0원이다")
		void positiveMinimumMeansZeroShortfall() {
			MonthlyProjection projection = engine.runMonthly(
					input(Money.of(1_000_000L), Money.of(500_000L), List.of()));
			assertThat(projection.risk().maximumMonthEndShortfall()).isEqualTo(Money.ZERO);
		}
	}

	@Nested
	@DisplayName("기준월 결합 (FR-TWIN-007)")
	class CurrentMonthBasisFolding {

		@Test
		@DisplayName("balanceAsOf 가 기준월 1일보다 이르면 그 사이 흐름을 첫 칸에 접는다")
		void foldsIntoFirstMonth() {
			// asOf(2026-08-30)가 기준월 1일(09-01)보다 이르다 — Financial 의 monthToDate 는
			// "기준월이 아직 시작 전" 이므로 actualCashIn/Out=0 이고 monthStartBalance 가
			// openingBalance 와 같다. 08-31 의 예정 흐름(between)은 아직 Financial 원장에
			// 반영되지 않은 PLANNED/EXPECTED 항목이라 entries 로만 들어와 첫 칸에 접힌다.
			LocalDate asOf = BASE.minusDays(2);
			CashflowEntry between = new CashflowEntry(
					asOf.plusDays(1), Money.of(300_000L), CashflowEntry.Origin.OBSERVED, "e1", "BANK_ACCOUNT", null);
			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, asOf, Money.of(1_000_000L), Money.of(1_000_000L),
					Money.ZERO, Money.ZERO, Money.of(0L), null,
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of(between));

			MonthlyProjection projection = engine.runMonthly(in);
			assertThat(projection.months().get(0).cashIn()).isEqualTo(Money.of(300_000L));
			assertThat(projection.months().get(0).endingBalance()).isEqualTo(Money.of(1_300_000L));
			assertThat(projection.currentMonthBasis().expectedCashIn()).isEqualTo(Money.of(300_000L));
		}

		@Test
		@DisplayName("currentMonthBasis 는 실제 누적과 잔여 예상을 분리해 담고 그 합이 첫 칸과 같다")
		void currentMonthBasisMatchesFirstMonth() {
			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE.plusDays(4), BASE.plusDays(4),
					Money.of(1_600_000L), Money.of(1_000_000L), Money.of(700_000L), Money.of(100_000L),
					Money.of(0L), null, BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(),
					List.of(entry(BASE.plusDays(10), 400_000L, "e1"),
							entry(BASE.plusDays(20), -150_000L, "e2")));

			MonthlyProjection projection = engine.runMonthly(in);
			CurrentMonthBasis basis = projection.currentMonthBasis();

			assertThat(basis.month()).isEqualTo(BASE_MONTH);
			assertThat(basis.monthStartBalance()).isEqualTo(Money.of(1_000_000L));
			assertThat(basis.actualThrough()).isEqualTo(BASE.plusDays(4));
			assertThat(basis.actualCashIn()).isEqualTo(Money.of(700_000L));
			assertThat(basis.actualCashOut()).isEqualTo(Money.of(100_000L));
			assertThat(basis.expectedCashIn()).isEqualTo(Money.of(400_000L));
			assertThat(basis.expectedCashOut()).isEqualTo(Money.of(150_000L));

			MonthlyProjection.Month first = projection.months().get(0);
			assertThat(first.startingBalance()).isEqualTo(basis.monthStartBalance());
			assertThat(first.cashIn()).isEqualTo(basis.actualCashIn().plus(basis.expectedCashIn()));
			assertThat(first.cashOut()).isEqualTo(basis.actualCashOut().plus(basis.expectedCashOut()));
		}

		@Test
		@DisplayName("balanceAsOf 당일 흐름은 엔진이 임의로 버리지 않는다 — asOf 시각 판정은 어댑터 몫이다 (OQ-034, 리뷰 HIGH-1)")
		void sameDayEntriesAreTrustedAsAlreadyFilteredByAdapter() {
			// FIN-I01 의 asOf 는 시각이고 실제 응답도 일 중간 값(09:00 등)이라, "당일 흐름이
			// 이미 actualCashIn 에 반영됐는가"는 시각으로만 가릴 수 있다. CashflowEntry.date 는
			// 날짜뿐이라 엔진에는 그 정보가 없다 — 그래서 엔진은 date < balanceAsOf 만 방어적으로
			// 버리고, 당일 항목은 "어댑터가 이미 asOf 이후만 남겼다"고 보고 그대로 계산한다.
			// 엔진이 당일까지 잘라내면 어댑터가 정확히 살려 둔 asOf 이후 흐름까지 사라진다.
			CashflowEntry sameDayAfterAsOf = new CashflowEntry(
					BASE, Money.of(700_000L), CashflowEntry.Origin.EXPECTED, "e1", "BANK_ACCOUNT", null);
			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(1_000_000L), Money.of(1_000_000L),
					Money.ZERO, Money.ZERO, Money.of(0L), null,
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of(sameDayAfterAsOf));

			MonthlyProjection projection = engine.runMonthly(in);

			assertThat(projection.months().get(0).cashIn()).isEqualTo(Money.of(700_000L));
			assertThat(projection.currentMonthBasis().expectedCashIn()).isEqualTo(Money.of(700_000L));
		}

		@Test
		@DisplayName("balanceAsOf 이전 흐름은 방어적으로 버린다 — 실제 누적과 이중 계산하지 않는다")
		void entriesStrictlyBeforeBalanceAsOfAreDropped() {
			CashflowEntry beforeAsOf = new CashflowEntry(
					BASE.minusDays(3), Money.of(700_000L), CashflowEntry.Origin.OBSERVED, "e1", "BANK_ACCOUNT", null);
			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(1_700_000L), Money.of(1_000_000L),
					Money.of(700_000L), Money.ZERO, Money.of(0L), null,
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of(beforeAsOf));

			MonthlyProjection projection = engine.runMonthly(in);

			// actualCashIn(700,000)만 남고 entries 의 과거 흐름은 버려진다 — 1,400,000 이 아니다.
			assertThat(projection.months().get(0).cashIn()).isEqualTo(Money.of(700_000L));
		}
	}

	@Nested
	@DisplayName("계약 필드 — engineVersion·riskBasis (리뷰 H-1, H-2)")
	class ContractFields {

		@Test
		@DisplayName("engineVersion 이 SimulationEngine.ENGINE_VERSION 과 같다 (FR-SIM-015)")
		void engineVersionIsPresent() {
			MonthlyProjection projection = engine.runMonthly(input(Money.ZERO, Money.ZERO, List.of()));
			assertThat(projection.engineVersion()).isEqualTo(SimulationEngine.ENGINE_VERSION);
			assertThat(projection.engineVersion()).isNotBlank();
		}

		@Test
		@DisplayName("riskBasis 가 기준월~기준월+11, MONTHLY 해상도를 담는다 (BR-008)")
		void riskBasisReflectsMonthlyResolution() {
			MonthlyProjection projection = engine.runMonthly(input(Money.ZERO, Money.ZERO, List.of()));
			MonthlyRiskBasis basis = projection.risk().riskBasis();

			assertThat(basis.from()).isEqualTo(BASE_MONTH);
			assertThat(basis.to()).isEqualTo(BASE_MONTH.plusMonths(11));
			assertThat(basis.resolution()).isEqualTo("MONTHLY");
			assertThat(basis.limitations()).contains("월말 자료만으로 월중 위험을 판정하지 않습니다.");
		}

		@Test
		@DisplayName("입력 limitations(데이터 출처 한계)는 MonthlyProjection.limitations 에만 담긴다 — riskBasis.limitations 와 섞지 않는다 (리뷰 M-4)")
		void inputLimitationsGoOnlyToProjectionNotToRiskBasis() {
			// SIM-02·TWIN-05 계약상 dataBasis(→ MonthlyProjection.limitations)는 데이터 출처
			// 한계를, monthlyRisk.riskBasis 는 그 해상도 고유의 평가 한계만 갖는다. 같은
			// 리스트를 그대로 양쪽에 싣지 않는다.
			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.ZERO, Money.ZERO,
					Money.ZERO, Money.ZERO, Money.ZERO, null,
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "LOW",
					List.of("데이터 3개월 미만"), List.of());

			MonthlyProjection projection = engine.runMonthly(in);

			assertThat(projection.limitations()).contains("데이터 3개월 미만");
			assertThat(projection.risk().riskBasis().limitations())
					.doesNotContain("데이터 3개월 미만")
					.containsExactly("월말 자료만으로 월중 위험을 판정하지 않습니다.");
		}
	}

	@Nested
	@DisplayName("월별 목표 (BR-007, FR-SIM-009)")
	class MonthlyGoals {

		@Test
		@DisplayName("월별 목표가 null 이면 minimumGoalMargin 도 null 이다 — 0원이 아니다")
		void nullGoalsMeanNullMargin() {
			MonthlyProjection projection = engine.runMonthly(
					input(Money.of(1_000_000L), Money.of(0L), List.of()));
			assertThat(projection.risk().minimumGoalMargin()).isNull();
		}

		@Test
		@DisplayName("월마다 목표가 다르면 min(월말 잔액 - 그 달 목표)다 — 최저 잔액에서 평균 목표를 빼지 않는다")
		void perMonthGoalMinimum() {
			List<Money> goals = new ArrayList<>(Collections.nCopies(12, Money.of(1_000_000L)));
			goals.set(3, Money.of(2_500_000L)); // 4번째 달만 목표가 높다 — 잔액은 그대로 1,000,000

			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(1_000_000L), Money.of(1_000_000L),
					Money.ZERO, Money.ZERO, Money.of(0L), goals,
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of());

			MonthlyProjection projection = engine.runMonthly(in);
			// 모든 달 월말 잔액이 1,000,000 으로 동일. 4번째 달만 목표가 2,500,000 이라
			// margin = 1,000,000 - 2,500,000 = -1,500,000 이 최소값이어야 한다.
			assertThat(projection.risk().minimumGoalMargin()).isEqualTo(Money.of(-1_500_000L));
		}

		@Test
		@DisplayName("목표가 달마다 인덱스로 정확히 짝지어진다 — 한 칸 밀려 매핑되면 다른 값이 나온다")
		void goalsAreMatchedByExactMonthIndexNotShifted() {
			// 잔액을 달마다 서로 다르게 만든다(월별 +1,000,000 누적) — 잔액이 전부 같으면
			// goals 를 한 칸 밀어 넣어도(goals.get(i+1)) margin 집합이 그대로라 정렬 오류를
			// 구분하지 못한다(리뷰 M-6). 목표는 5번째 달(index=4)에만 극단적으로 높여
			// "정확히 그 달과 짝지어졌을 때만" 나오는 값을 만든다.
			List<CashflowEntry> entries = new ArrayList<>();
			for (int m = 1; m <= 11; m++) {
				entries.add(entry(BASE.plusMonths(m), 1_000_000L, "carry-" + m));
			}
			List<Money> goals = new ArrayList<>(Collections.nCopies(12, Money.ZERO));
			goals.set(4, Money.of(50_000_000L));

			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(1_000_000L), Money.of(1_000_000L),
					Money.ZERO, Money.ZERO, Money.of(0L), goals,
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), entries);

			MonthlyProjection projection = engine.runMonthly(in);
			// index=4(2027-01) 잔액 = 1,000,000 + 4*1,000,000 = 5,000,000.
			// margin = 5,000,000 - 50,000,000 = -45,000,000. goals 가 한 칸이라도 밀려
			// 다른 달 잔액(1,000,000 단위로 서로 다르다)과 짝지어지면 이 값이 나오지 않는다.
			assertThat(projection.months().get(4).endingBalance()).isEqualTo(Money.of(5_000_000L));
			assertThat(projection.risk().minimumGoalMargin()).isEqualTo(Money.of(-45_000_000L));
		}

		@Test
		@DisplayName("minimumGoalMargin 과 일별 minimumReserveMargin 은 서로 다른 지표다")
		void goalMarginIsIndependentOfReserveMargin() {
			List<Money> goals = Collections.nCopies(12, Money.of(2_000_000L));
			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(1_000_000L), Money.of(1_000_000L),
					Money.ZERO, Money.ZERO, Money.of(500_000L), goals,
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of());

			MonthlyProjection projection = engine.runMonthly(in);
			// minimumReserve(500,000) 대비는 위반이 아니지만(1,000,000 > 500,000),
			// goal(2,000,000) 대비는 부족하다 — 두 지표가 독립적으로 다른 값을 낸다.
			assertThat(projection.risk().firstReserveBreachMonth()).isNull();
			assertThat(projection.risk().minimumGoalMargin()).isEqualTo(Money.of(-1_000_000L));
		}
	}

	@Nested
	@DisplayName("캘린더 월 축 (Spec §핵심 설계 1 회귀 고정)")
	class CalendarMonthAxis {

		@Test
		@DisplayName("기준일이 월중이어도 첫 칸은 그 달 전체(1일~말일)를 덮는다 — PlanningPeriod 의 롤링 1개월이 아니다")
		void firstMonthCoversFullCalendarMonthEvenWhenBaseDateIsMidMonth() {
			// 리뷰 M-6: entries 가 비어 있으면 month() 라벨만 확인되고 버킷 경계 자체는
			// 검증되지 않는다(경계가 2026-09-05~2026-10-04 로 잘못 잡혀도 라벨은 그대로
			// "2026-09" 로 나올 수 있다). 09-30 과 10-02 에 흐름을 넣어 실제 버킷 소속을 고정한다.
			LocalDate midMonth = LocalDate.of(2026, 9, 5);
			YearMonth september = YearMonth.of(2026, 9);
			CashflowEntry lastDayOfSeptember =
					new CashflowEntry(LocalDate.of(2026, 9, 30), Money.of(500_000L),
							CashflowEntry.Origin.EXPECTED, "e-sep", "BANK_ACCOUNT", null);
			CashflowEntry earlyOctober =
					new CashflowEntry(LocalDate.of(2026, 10, 2), Money.of(700_000L),
							CashflowEntry.Origin.EXPECTED, "e-oct", "BANK_ACCOUNT", null);
			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, midMonth, midMonth, Money.of(1_000_000L), Money.of(1_000_000L),
					Money.ZERO, Money.ZERO, Money.of(0L), null,
					september.plusMonths(11).atEndOfMonth(), "HIGH", List.of(),
					List.of(lastDayOfSeptember, earlyOctober));

			MonthlyProjection projection = engine.runMonthly(in);

			assertThat(projection.baseMonth()).isEqualTo(september);
			assertThat(projection.months().get(0).month()).isEqualTo(september);
			assertThat(projection.months().get(11).month()).isEqualTo(YearMonth.of(2027, 8));
			// PlanningPeriod(baseDate, 0, 12) 였다면 첫 칸이 2026-09-05~2026-10-04 가 되어
			// 09-30 은 그대로 첫 칸에 남지만 10-02 도 함께 첫 칸에 들어가 버린다 — 아래 두 단언이
			// 그 오류를 구분한다: 09-30 은 첫 칸(9월)에, 10-02 는 둘째 칸(10월)에 들어가야 한다.
			assertThat(projection.months().get(0).cashIn()).isEqualTo(Money.of(500_000L));
			assertThat(projection.months().get(1).cashIn()).isEqualTo(Money.of(700_000L));
		}

		@Test
		@DisplayName("연말 경계를 정상적으로 넘는다 — 2026-12 기준월이면 2027-01 로 이어진다")
		void crossesYearBoundary() {
			LocalDate december = LocalDate.of(2026, 12, 1);
			YearMonth decMonth = YearMonth.of(2026, 12);
			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, december, december, Money.ZERO, Money.ZERO,
					Money.ZERO, Money.ZERO, Money.ZERO, null,
					decMonth.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of());

			MonthlyProjection projection = engine.runMonthly(in);

			assertThat(projection.months().get(0).month()).isEqualTo(YearMonth.of(2026, 12));
			assertThat(projection.months().get(1).month()).isEqualTo(YearMonth.of(2027, 1));
			assertThat(projection.months().get(11).month()).isEqualTo(YearMonth.of(2027, 11));
		}

		@Test
		@DisplayName("정확히 12칸이고 baseMonth ~ baseMonth+11, 빠진 달이 없다")
		void exactlyTwelveConsecutiveMonths() {
			MonthlyProjection projection = engine.runMonthly(input(Money.ZERO, Money.ZERO, List.of()));
			List<YearMonth> months = projection.months().stream().map(MonthlyProjection.Month::month).toList();

			assertThat(months).hasSize(12);
			for (int i = 0; i < 12; i++) {
				assertThat(months.get(i)).isEqualTo(BASE_MONTH.plusMonths(i));
			}
		}
	}

	@Nested
	@DisplayName("보존 항등식 — 빠진 흐름도 두 번 센 흐름도 없다 (BR-008, Spec §핵심 설계 3, 리뷰 M-2)")
	class ConservationIdentity {

		@Test
		@DisplayName("12칸 유입·유출 합 = actualCashIn/Out + [balanceAsOf, horizon] 구간 entries 합")
		void twelveMonthSumEqualsActualPlusEntriesInRange() {
			LocalDate horizonEnd = BASE_MONTH.plusMonths(11).atEndOfMonth();

			CashflowEntry beforeAsOf = entry(BASE.minusDays(5), 500_000L, "excluded-past"); // 제외
			CashflowEntry onBalanceAsOf = entry(BASE, 400_000L, "e-in-0");                  // 포함(어댑터가 걸러 온다)
			CashflowEntry midMonth = entry(BASE.plusDays(14), 300_000L, "e-in-1");          // 포함
			CashflowEntry outflow = entry(BASE.plusDays(19), -100_000L, "e-out-1");         // 포함
			CashflowEntry lastDayOfHorizon = entry(horizonEnd, 200_000L, "e-in-2");         // 포함
			CashflowEntry beyondHorizon = entry(horizonEnd.plusDays(1), 999_999L, "excluded-beyond"); // 제외

			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(1_000_000L), Money.of(1_000_000L),
					Money.ZERO, Money.ZERO, Money.of(0L), null, horizonEnd, "HIGH", List.of(),
					List.of(beforeAsOf, onBalanceAsOf, midMonth, outflow, lastDayOfHorizon, beyondHorizon));

			MonthlyProjection projection = engine.runMonthly(in);

			Money totalCashIn = projection.months().stream()
					.map(MonthlyProjection.Month::cashIn).reduce(Money.ZERO, Money::plus);
			Money totalCashOut = projection.months().stream()
					.map(MonthlyProjection.Month::cashOut).reduce(Money.ZERO, Money::plus);

			// actualCashIn/Out = 0 이므로 12칸 합은 정확히 포함돼야 할 entries 합과 같아야 한다.
			// 500,000(balanceAsOf 이전)·999,999(지평선 밖)는 빠지고,
			// 400,000+300,000+200,000=900,000 유입, 100,000 유출만 반영된다.
			assertThat(totalCashIn).isEqualTo(Money.of(900_000L));
			assertThat(totalCashOut).isEqualTo(Money.of(100_000L));
		}

		@Test
		@DisplayName("당일 순유출도 그대로 반영된다 — 제외가 유입·유출 중 한쪽만 치우치지 않는다 (리뷰 HIGH-2)")
		void sameDayNetOutflowIsAlsoReflected() {
			// 경계 처리가 부호에 따라 편향되면 유출을 버려 잔액을 과대평가하고 Cash Gap 을
			// 늦게 잡는다. 당일 순유출 케이스를 명시적으로 고정한다.
			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(1_000_000L), Money.of(1_000_000L),
					Money.ZERO, Money.ZERO, Money.of(0L), null,
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(),
					List.of(entry(BASE, -900_000L, "e-out-sameday")));

			MonthlyProjection projection = engine.runMonthly(in);

			assertThat(projection.months().get(0).cashOut()).isEqualTo(Money.of(900_000L));
			assertThat(projection.months().get(0).endingBalance()).isEqualTo(Money.of(100_000L));
		}

		@Test
		@DisplayName("지평선(baseMonth+11 말일) 밖 entries 는 어느 칸에도 들어가지 않는다")
		void entriesBeyondHorizonAreDropped() {
			LocalDate horizonEnd = BASE_MONTH.plusMonths(11).atEndOfMonth();
			CashflowEntry beyond = entry(horizonEnd.plusMonths(1), 1_000_000L, "e-far");

			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(1_000_000L), Money.of(1_000_000L),
					Money.ZERO, Money.ZERO, Money.of(0L), null, horizonEnd, "HIGH", List.of(),
					List.of(beyond));

			MonthlyProjection projection = engine.runMonthly(in);

			Money totalCashIn = projection.months().stream()
					.map(MonthlyProjection.Month::cashIn).reduce(Money.ZERO, Money::plus);
			assertThat(totalCashIn).isEqualTo(Money.ZERO);
		}
	}

	@Nested
	@DisplayName("결정론 (NFR-001)")
	class Determinism {

		@Test
		@DisplayName("입력 순서를 뒤집어도 결과가 동일하다")
		void orderIndependent() {
			List<CashflowEntry> entries = new ArrayList<>(List.of(
					entry(BASE.plusMonths(1), 100_000L, "e-b"),
					entry(BASE.plusMonths(1), -50_000L, "e-a"),
					entry(BASE.plusMonths(1), 200_000L, "e-c")));
			MonthlyProjection first = engine.runMonthly(input(Money.of(1_000_000L), Money.of(0L), entries));

			Collections.reverse(entries);
			MonthlyProjection second = engine.runMonthly(input(Money.of(1_000_000L), Money.of(0L), entries));

			assertThat(second.months()).isEqualTo(first.months());
			assertThat(second.risk()).isEqualTo(first.risk());
		}

		@Test
		@DisplayName("같은 입력을 두 번 계산해도 결과가 동일하다")
		void repeatedRunsAreIdentical() {
			MonthlyProjectionInput in = input(Money.of(1_000_000L), Money.of(0L),
					List.of(entry(BASE.plusMonths(1), 100_000L, "e1")));
			assertThat(engine.runMonthly(in)).isEqualTo(engine.runMonthly(in));
		}
	}

	@Nested
	@DisplayName("거부 경로")
	class Rejections {

		@Test
		@DisplayName("balanceAsOf 가 baseDate 이후면 거부한다")
		void balanceAsOfAfterBaseDateRejected() {
			assertThatThrownBy(() -> new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE.plusDays(1), Money.ZERO, Money.ZERO,
					Money.ZERO, Money.ZERO, Money.ZERO, null,
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of()))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("monthStartBalance + actualCashIn - actualCashOut != openingBalance 면 거부한다")
		void identityMismatchRejected() {
			assertThatThrownBy(() -> new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(1_000_000L), Money.of(900_000L),
					Money.of(50_000L), Money.ZERO, Money.ZERO, null,
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of()))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("openingBalance");
		}

		@Test
		@DisplayName("balanceAsOf 가 기준월 이전인데 actualCashIn/Out 이 0 이 아니면 거부한다")
		void actualFlowBeforeBaseMonthRejected() {
			assertThatThrownBy(() -> new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE.minusMonths(1), Money.of(1_000_000L),
					Money.of(900_000L), Money.of(100_000L), Money.ZERO, Money.ZERO, null,
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of()))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("coverageThrough 가 baseMonth+11 말일을 못 채우면 거부한다 (OQ-031)")
		void insufficientCoverageRejected() {
			assertThatThrownBy(() -> new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.ZERO, Money.ZERO,
					Money.ZERO, Money.ZERO, Money.ZERO, null,
					BASE.plusDays(29), "HIGH", List.of(), List.of()))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("OQ-031");
		}

		@Test
		@DisplayName("monthlyGoals 길이가 12 가 아니면 거부한다")
		void wrongGoalsLengthRejected() {
			assertThatThrownBy(() -> new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.ZERO, Money.ZERO,
					Money.ZERO, Money.ZERO, Money.ZERO, List.of(Money.of(1_000_000L)),
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of()))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("minimumReserve 가 음수면 거부한다")
		void negativeReserveRejected() {
			assertThatThrownBy(() -> new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.ZERO, Money.ZERO,
					Money.ZERO, Money.ZERO, Money.of(-1L), null,
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of()))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("동일 eventId 중복이면 거부한다")
		void duplicateEventIdRejected() {
			assertThatThrownBy(() -> input(Money.of(0L), Money.of(0L),
					List.of(entry(BASE, 1_000L, "dup"), entry(BASE.plusMonths(1), 2_000L, "dup"))))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("confidenceLevel 이 알 수 없는 값이면 거부한다")
		void unknownConfidenceLevelRejected() {
			assertThatThrownBy(() -> new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.ZERO, Money.ZERO,
					Money.ZERO, Money.ZERO, Money.ZERO, null,
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "GUESS", List.of(), List.of()))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("금액 overflow 는 IllegalArgumentException 으로 감싸진다 (원인은 ArithmeticException)")
		void overflowWrappedAsIllegalArgument() {
			// balanceAsOf(=BASE) 당일은 제외되므로(OQ-034) BASE.plusDays(1) 에 entry 를 둔다.
			List<CashflowEntry> entries = List.of(entry(BASE.plusDays(1), Long.MAX_VALUE - 1, "e1"));
			MonthlyProjectionInput in = input(Money.of(2L), Money.of(0L), entries);

			assertThatThrownBy(() -> engine.runMonthly(in))
					.isInstanceOf(IllegalArgumentException.class)
					.hasCauseInstanceOf(ArithmeticException.class);
		}

		@Test
		@DisplayName("eventId 가 null 인 흐름이 여러 건이어도 거부되지 않는다 — 의도된 동작이다, "
				+ "버그로 보고 \"고치지\" 않는다 (§핵심 설계 3, §예외상황 5)")
		void nullEventIdEntriesAreIntentionallyExemptFromDuplicateCheck() {
			MonthlyProjectionInput in = input(Money.of(0L), Money.of(0L), List.of(
					entry(BASE, 1_000L, null), entry(BASE.plusMonths(1), 2_000L, null),
					entry(BASE.plusMonths(2), 3_000L, null)));

			// eventId 가 null 이면 중복 검사에서 제외된다(CashflowEntry.java javadoc) — 기존 두 축
			// 결합 경로(SimulationEngine#run)를 위한 의도된 여유다. 생성자가 거부하지 않아야 한다.
			MonthlyProjection projection = engine.runMonthly(in);
			assertThat(projection.months()).hasSize(12);
		}
	}
}
