package com.ssafy.apseogage.simulation.engine.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link SimulationEngine#runDaily} — BE-021, Spec 2026-09-10-daily-cashflow-engine.
 *
 * <p>기존 {@link SimulationEngineTest}(두 축 결합 경로)와 별도다. 30일 전용 진입점의 경계
 * 판정(0원·기준액 동일, 동률 최저 잔액, 두 회복 시점)을 검증한다.
 */
class RunDailyTest {

	private static final LocalDate BASE = LocalDate.of(2026, 9, 1);
	private static final long STORE_ID = 42L;
	private static final long TWIN_VERSION = 7L;

	private final SimulationEngine engine = new SimulationEngine();

	private static CashflowEntry entry(int plusDays, long won, String eventId) {
		return new CashflowEntry(BASE.plusDays(plusDays), Money.of(won), CashflowEntry.Origin.EXPECTED,
				eventId, "BANK_ACCOUNT", null);
	}

	private static DailyLedgerInput input(Money opening, Money reserve, List<CashflowEntry> entries) {
		return new DailyLedgerInput(
				STORE_ID, TWIN_VERSION, BASE, BASE, opening, reserve, "HIGH", List.of(), entries);
	}

	@Nested
	@DisplayName("원장 항등식")
	class LedgerIdentity {

		@Test
		@DisplayName("정확히 30칸이고 각 칸이 시작+유입-유출=종료를 만족하며 다음 칸 시작으로 이어진다")
		void thirtyDaysChained() {
			DailyLedger ledger = engine.runDaily(input(Money.of(1_000_000L), Money.of(100_000L),
					List.of(entry(0, 500_000L, "e1"), entry(3, -200_000L, "e2"))));

			assertThat(ledger.days()).hasSize(30);
			assertThat(ledger.days().get(0).date()).isEqualTo(BASE);
			assertThat(ledger.days().get(29).date()).isEqualTo(BASE.plusDays(29));
			assertThat(ledger.days().get(0).startingBalance()).isEqualTo(Money.of(1_000_000L));

			for (int i = 0; i < ledger.days().size(); i++) {
				DailyLedger.Day day = ledger.days().get(i);
				assertThat(day.startingBalance().plus(day.cashIn()).minus(day.cashOut()))
						.isEqualTo(day.endingBalance());
				if (i + 1 < ledger.days().size()) {
					assertThat(ledger.days().get(i + 1).startingBalance()).isEqualTo(day.endingBalance());
				}
			}
		}
	}

	@Nested
	@DisplayName("경계 — 0원과 minimumReserve 동일")
	class Boundaries {

		@Test
		@DisplayName("종료 잔액이 정확히 0원이면 Cash Gap 이 아니다")
		void zeroIsNotCashGap() {
			DailyLedger ledger = engine.runDaily(input(Money.of(0L), Money.of(0L), List.of()));
			assertThat(ledger.risk().firstCashGapAt()).isNull();
		}

		@Test
		@DisplayName("종료 잔액이 정확히 minimumReserve 와 같으면 위반이 아니다")
		void exactReserveIsNotBreach() {
			DailyLedger ledger = engine.runDaily(input(Money.of(500_000L), Money.of(500_000L), List.of()));
			assertThat(ledger.risk().firstReserveBreachAt()).isNull();
		}

		@Test
		@DisplayName("minimumReserve 보다 1원 적으면 위반이다")
		void oneWonBelowReserveIsBreach() {
			DailyLedger ledger = engine.runDaily(input(Money.of(499_999L), Money.of(500_000L), List.of()));
			assertThat(ledger.risk().firstReserveBreachAt()).isEqualTo(BASE);
		}

		@Test
		@DisplayName("종료 잔액이 음수인 날은 Cash Gap 이면서 동시에 위반이다")
		void negativeIsBothGapAndBreach() {
			DailyLedger ledger = engine.runDaily(
					input(Money.of(-100_000L), Money.of(500_000L), List.of()));
			assertThat(ledger.risk().firstCashGapAt()).isEqualTo(BASE);
			assertThat(ledger.risk().firstReserveBreachAt()).isEqualTo(BASE);
		}

		@Test
		@DisplayName("회복일 잔액이 정확히 0원이면 cashGapRecoveryAt 이다")
		void recoveryAtExactlyZero() {
			DailyLedger ledger = engine.runDaily(input(Money.of(-100_000L), Money.of(500_000L),
					List.of(entry(1, 100_000L, "e1"))));
			assertThat(ledger.risk().firstCashGapAt()).isEqualTo(BASE);
			assertThat(ledger.risk().cashGapRecoveryAt()).isEqualTo(BASE.plusDays(1));
		}

		@Test
		@DisplayName("회복일 잔액이 정확히 minimumReserve 면 reserveRecoveryAt 이다")
		void recoveryAtExactlyReserve() {
			DailyLedger ledger = engine.runDaily(input(Money.of(400_000L), Money.of(500_000L),
					List.of(entry(1, 100_000L, "e1"))));
			assertThat(ledger.risk().firstReserveBreachAt()).isEqualTo(BASE);
			assertThat(ledger.risk().reserveRecoveryAt()).isEqualTo(BASE.plusDays(1));
		}

		@Test
		@DisplayName("30일 안에 미회복이면 해당 recoveryAt 만 null 이다")
		void noRecoveryWithinPeriod() {
			DailyLedger ledger = engine.runDaily(input(Money.of(-100_000L), Money.of(500_000L), List.of()));
			assertThat(ledger.risk().cashGapRecoveryAt()).isNull();
			assertThat(ledger.risk().firstCashGapAt()).isNotNull();
		}

		@Test
		@DisplayName("최저 잔액이 양수면 maximumShortfall 은 0원이다")
		void positiveMinimumMeansZeroShortfall() {
			DailyLedger ledger = engine.runDaily(input(Money.of(1_000_000L), Money.of(500_000L), List.of()));
			assertThat(ledger.risk().maximumShortfall()).isEqualTo(Money.ZERO);
		}

		@Test
		@DisplayName("최저 잔액이 여러 날 동률이면 가장 이른 날을 선택한다")
		void tiedMinimumPicksEarliest() {
			DailyLedger ledger = engine.runDaily(input(Money.of(1_000_000L), Money.of(500_000L), List.of(
					entry(2, -500_000L, "e1"), entry(3, 500_000L, "e2"),
					entry(5, -500_000L, "e3"))));
			// D+2 종료 500,000 (동률 최저), D+3 회복 1,000,000, D+5 종료 500,000 (동률) -> 가장 이른 D+2
			assertThat(ledger.risk().minimumBalanceAt()).isEqualTo(BASE.plusDays(2));
		}
	}

	@Nested
	@DisplayName("balanceAsOf 와 baseDate 사이 흐름")
	class BalanceAsOfFolding {

		@Test
		@DisplayName("balanceAsOf 가 baseDate 보다 이르면 그 사이 흐름을 첫 칸에 접는다")
		void foldsIntoFirstBucket() {
			LocalDate asOf = BASE.minusDays(2);
			CashflowEntry between = new CashflowEntry(
					asOf.plusDays(1), Money.of(300_000L), CashflowEntry.Origin.OBSERVED, "e1", "BANK_ACCOUNT", null);
			DailyLedgerInput in = new DailyLedgerInput(
					STORE_ID, TWIN_VERSION, BASE, asOf, Money.of(1_000_000L), Money.of(0L), "HIGH",
					List.of(), List.of(between));

			DailyLedger ledger = engine.runDaily(in);
			assertThat(ledger.days().get(0).cashIn()).isEqualTo(Money.of(300_000L));
			assertThat(ledger.days().get(0).endingBalance()).isEqualTo(Money.of(1_300_000L));
		}
	}

	@Nested
	@DisplayName("결정론 (NFR-001)")
	class Determinism {

		@Test
		@DisplayName("입력 순서를 뒤집어도 결과와 이벤트 배열 순서가 동일하다")
		void orderIndependent() {
			List<CashflowEntry> entries = new ArrayList<>(List.of(
					entry(1, 100_000L, "e-b"), entry(1, -50_000L, "e-a"), entry(1, 200_000L, "e-c")));
			DailyLedger first = engine.runDaily(input(Money.of(1_000_000L), Money.of(0L), entries));

			Collections.reverse(entries);
			DailyLedger second = engine.runDaily(input(Money.of(1_000_000L), Money.of(0L), entries));

			assertThat(first.days().get(1).events().stream().map(CashflowEntry::eventId).toList())
					.isEqualTo(second.days().get(1).events().stream().map(CashflowEntry::eventId).toList());
			assertThat(first.risk()).isEqualTo(second.risk());
		}
	}

	@Nested
	@DisplayName("거부 경로")
	class Rejections {

		@Test
		@DisplayName("balanceAsOf 가 baseDate 이후면 거부한다")
		void balanceAsOfAfterBaseDateRejected() {
			assertThatThrownBy(() -> new DailyLedgerInput(
					STORE_ID, TWIN_VERSION, BASE, BASE.plusDays(1), Money.of(0L), Money.of(0L), "HIGH",
					List.of(), List.of()))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("minimumReserve 가 음수면 거부한다")
		void negativeReserveRejected() {
			assertThatThrownBy(() -> new DailyLedgerInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(0L), Money.of(-1L), "HIGH",
					List.of(), List.of()))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("동일 eventId 중복이면 거부한다")
		void duplicateEventIdRejected() {
			assertThatThrownBy(() -> new DailyLedgerInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(0L), Money.of(0L), "HIGH", List.of(),
					List.of(entry(0, 1_000L, "dup"), entry(1, 2_000L, "dup"))))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("금액 overflow 는 IllegalArgumentException 으로 감싸진다 (원인은 ArithmeticException)")
		void overflowWrappedAsIllegalArgument() {
			List<CashflowEntry> entries = List.of(entry(0, Long.MAX_VALUE - 1, "e1"));
			DailyLedgerInput in = input(Money.of(2L), Money.of(0L), entries);

			assertThatThrownBy(() -> engine.runDaily(in))
					.isInstanceOf(IllegalArgumentException.class)
					.hasCauseInstanceOf(ArithmeticException.class);
		}

		@Test
		@DisplayName("eventId 가 null 인 흐름이 여러 건이어도 거부되지 않는다 — 의도된 동작이다, "
				+ "버그로 보고 \"고치지\" 않는다 (§핵심 설계 3, §예외상황 5)")
		void nullEventIdEntriesAreIntentionallyExemptFromDuplicateCheck() {
			DailyLedgerInput in = input(Money.of(0L), Money.of(0L), List.of(
					entry(0, 1_000L, null), entry(1, 2_000L, null), entry(2, 3_000L, null)));

			// eventId 가 null 이면 중복 검사에서 제외된다(CashflowEntry.java javadoc) — 기존 두 축
			// 결합 경로(SimulationEngine#run)를 위한 의도된 여유다. 생성자가 거부하지 않아야 한다.
			DailyLedger ledger = engine.runDaily(in);
			assertThat(ledger.days()).hasSize(30);
		}
	}
}
