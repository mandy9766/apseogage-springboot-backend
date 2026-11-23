package com.ssafy.apseogage.financial.pattern.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 다음 예상 발생일 계산 (FR-NORM-004, BR-013).
 *
 * <p>확인하는 것:
 * <ul>
 *   <li>규칙이 {@link RecurringDetector} 에서 옮겨온 그대로다 — 탐지 시점 값과 조회 시점 값이 같다
 *   <li>월말·윤년·연말 경계에서 존재하지 않는 날짜를 만들지 않는다
 *   <li>종료된 반복과 시작점 없는 {@code V1} 행은 날짜를 지어내지 않는다
 * </ul>
 *
 * <p>기대값은 구현을 호출해 얻은 것이 아니라 달력을 보고 적은 것이다.
 */
class NextOccurrenceTest {

	/** 2026-09-09 수요일. */
	private static final LocalDate BASE = LocalDate.of(2026, 9, 9);

	@Nested
	@DisplayName("MONTHLY — 기준일 이후 첫 expected_day")
	class Monthly {

		@Test
		@DisplayName("예상 일자가 이미 지났으면 다음 달이다")
		void rollsToNextMonthWhenDayPassed() {
			assertThat(NextOccurrence.after(Frequency.MONTHLY, 5, null, BASE))
					.isEqualTo(LocalDate.of(2026, 10, 5));
		}

		@Test
		@DisplayName("예상 일자가 아직 안 왔으면 이번 달이다")
		void staysInSameMonthWhenDayAhead() {
			assertThat(NextOccurrence.after(Frequency.MONTHLY, 25, null, BASE))
					.isEqualTo(LocalDate.of(2026, 9, 25));
		}

		@Test
		@DisplayName("기준일 당일은 세지 않는다 — 오늘 나갔는지는 거래 데이터가 답한다")
		void baseDateItselfDoesNotCount() {
			assertThat(NextOccurrence.after(Frequency.MONTHLY, 9, null, BASE))
					.isEqualTo(LocalDate.of(2026, 10, 9));
		}

		@Test
		@DisplayName("31 일 패턴이 2 월을 만나면 28 일이다")
		void clampsToEndOfFebruary() {
			assertThat(NextOccurrence.after(Frequency.MONTHLY, 31, null, LocalDate.of(2027, 2, 1)))
					.isEqualTo(LocalDate.of(2027, 2, 28));
		}

		@Test
		@DisplayName("윤년 2 월은 29 일이다")
		void clampsToLeapDay() {
			assertThat(NextOccurrence.after(Frequency.MONTHLY, 31, null, LocalDate.of(2028, 2, 1)))
					.isEqualTo(LocalDate.of(2028, 2, 29));
		}

		@Test
		@DisplayName("31 일 패턴의 기준일이 2 월 말일이면 3 월 31 일이다 — 말일에 붙어 있지 않는다")
		void returnsToFullDayAfterShortMonth() {
			assertThat(NextOccurrence.after(Frequency.MONTHLY, 31, null, LocalDate.of(2027, 2, 28)))
					.isEqualTo(LocalDate.of(2027, 3, 31));
		}

		@Test
		@DisplayName("12 월 기준일은 다음 해 1 월로 넘어간다")
		void crossesYearBoundary() {
			assertThat(NextOccurrence.after(Frequency.MONTHLY, 5, null, LocalDate.of(2026, 12, 20)))
					.isEqualTo(LocalDate.of(2027, 1, 5));
		}

		@Test
		@DisplayName("예상 일자 없이 부르면 탐지의 불변식 위반이다")
		void requiresExpectedDay() {
			assertThatThrownBy(() -> NextOccurrence.after(Frequency.MONTHLY, null, null, BASE))
					.isInstanceOf(NullPointerException.class);
		}
	}

	@Nested
	@DisplayName("WEEKLY — 마지막 발생일 + 7k")
	class Weekly {

		/** 2026-08-31 월요일. */
		private final LocalDate lastMonday = LocalDate.of(2026, 8, 31);

		@Test
		@DisplayName("기준일을 넘는 첫 7 일 배수다")
		void stepsBySevenDays() {
			assertThat(NextOccurrence.after(Frequency.WEEKLY, null, lastMonday, BASE))
					.as("08-31 → 09-07(기준일 이전) → 09-14")
					.isEqualTo(LocalDate.of(2026, 9, 14));
		}

		@Test
		@DisplayName("기준일이 6 주 뒤여도 한 번에 넘는다")
		void catchesUpAcrossManyWeeks() {
			assertThat(NextOccurrence.after(Frequency.WEEKLY, null, lastMonday, LocalDate.of(2026, 10, 14)))
					.isEqualTo(LocalDate.of(2026, 10, 19));
		}

		@Test
		@DisplayName("마지막 발생일이 기준일보다 뒤면 그 날이 다음 발생일이다")
		void lastOccurrenceAheadOfBaseIsNext() {
			assertThat(NextOccurrence.after(Frequency.WEEKLY, null, lastMonday, LocalDate.of(2026, 8, 20)))
					.isEqualTo(lastMonday);
		}

		@Test
		@DisplayName("요일이 유지된다 — 월요일 발주는 월요일에 예상된다")
		void preservesDayOfWeek() {
			LocalDate next = NextOccurrence.after(Frequency.WEEKLY, null, lastMonday, BASE);

			assertThat(next.getDayOfWeek()).isEqualTo(lastMonday.getDayOfWeek());
		}

		@Test
		@DisplayName("시작점 없이 부르면 탐지의 불변식 위반이다")
		void requiresLastOccurrence() {
			assertThatThrownBy(() -> NextOccurrence.after(Frequency.WEEKLY, null, null, BASE))
					.isInstanceOf(NullPointerException.class);
		}
	}

	@Nested
	@DisplayName("BUSINESS_DAY — 기준일 다음 평일")
	class BusinessDay {

		@Test
		@DisplayName("수요일 다음은 목요일이다")
		void midweekIsNextDay() {
			assertThat(NextOccurrence.after(Frequency.BUSINESS_DAY, null, null, BASE))
					.isEqualTo(LocalDate.of(2026, 9, 10));
		}

		@Test
		@DisplayName("금요일 다음은 월요일이다 — 주말을 건너뛴다")
		void fridaySkipsToMonday() {
			assertThat(NextOccurrence.after(Frequency.BUSINESS_DAY, null, null, LocalDate.of(2026, 9, 11)))
					.isEqualTo(LocalDate.of(2026, 9, 14));
		}

		@Test
		@DisplayName("토요일·일요일 기준일도 월요일이다")
		void weekendBaseIsMonday() {
			assertThat(NextOccurrence.after(Frequency.BUSINESS_DAY, null, null, LocalDate.of(2026, 9, 12)))
					.isEqualTo(LocalDate.of(2026, 9, 14));
			assertThat(NextOccurrence.after(Frequency.BUSINESS_DAY, null, null, LocalDate.of(2026, 9, 13)))
					.isEqualTo(LocalDate.of(2026, 9, 14));
		}

		@Test
		@DisplayName("공휴일은 모른다 — 한글날(10/9 금) 전날 기준일도 그냥 다음 날이다")
		void doesNotKnowPublicHolidays() {
			// 2026-10-08 목요일 → 10-09 금요일(한글날). 공휴일을 몰라서 그대로 낸다.
			assertThat(NextOccurrence.after(Frequency.BUSINESS_DAY, null, null, LocalDate.of(2026, 10, 8)))
					.as("휴업일 정보가 없다는 사실을 값의 의미로 남긴다")
					.isEqualTo(LocalDate.of(2026, 10, 9));
		}
	}

	@Nested
	@DisplayName("저장된 행 — 결측과 종료일")
	class Stored {

		@Test
		@DisplayName("종료일이 다음 발생일보다 앞이면 비어 있다 — 종료된 반복의 날짜를 만들지 않는다")
		void emptyWhenEnded() {
			assertThat(NextOccurrence.forStored(Frequency.MONTHLY, 5, null, LocalDate.of(2026, 9, 30), BASE))
					.isEmpty();
		}

		@Test
		@DisplayName("종료일 당일은 유효하다")
		void endsAtItselfIsStillValid() {
			assertThat(NextOccurrence.forStored(Frequency.MONTHLY, 5, null, LocalDate.of(2026, 10, 5), BASE))
					.contains(LocalDate.of(2026, 10, 5));
		}

		@Test
		@DisplayName("종료일이 없으면 탐지와 같은 값이다")
		void noEndsAtBehavesLikeDetection() {
			assertThat(NextOccurrence.forStored(Frequency.MONTHLY, 5, null, null, BASE))
					.contains(NextOccurrence.after(Frequency.MONTHLY, 5, null, BASE));
		}

		@Test
		@DisplayName("V1 시절 WEEKLY 행은 시작점이 없어 비어 있다 (BR-013)")
		void weeklyWithoutLastOccurrenceIsEmpty() {
			assertThat(NextOccurrence.forStored(Frequency.WEEKLY, null, null, null, BASE)).isEmpty();
		}

		@Test
		@DisplayName("expected_day 없는 MONTHLY 행도 비어 있다")
		void monthlyWithoutExpectedDayIsEmpty() {
			assertThat(NextOccurrence.forStored(Frequency.MONTHLY, null, null, null, BASE)).isEmpty();
		}

		@Test
		@DisplayName("BUSINESS_DAY 는 시작점이 없어도 계산된다 — 기준일만 있으면 된다")
		void businessDayNeedsOnlyBaseDate() {
			assertThat(NextOccurrence.forStored(Frequency.BUSINESS_DAY, null, null, null, BASE))
					.contains(LocalDate.of(2026, 9, 10));
		}
	}

	@Nested
	@DisplayName("탐지와 조회는 같은 값을 낸다")
	class SameAsDetection {

		@Test
		@DisplayName("MONTHLY 후보 — RecurringDetector 가 만든 값과 저장 행 계산이 같다")
		void monthlyMatchesDetector() {
			List<CashFlowSample> samples = new ArrayList<>();
			for (int month = 3; month <= 8; month++) {
				samples.add(sample(month, "가나부동산", 2_500_000L, LocalDate.of(2026, month, 5)));
			}
			DetectedCandidate rent = RecurringDetector.detect(samples, BASE).get(0);

			assertThat(NextOccurrence.forStored(
					rent.key().frequency(), rent.periodicity().expectedDayOfMonth(),
					rent.lastOccurredOn(), null, BASE))
					.as("같은 기준일이면 탐지 시점과 조회 시점이 같아야 한다 — 같은 함수의 증거")
					.contains(rent.nextExpectedOn())
					.contains(LocalDate.of(2026, 10, 5));
		}

		@Test
		@DisplayName("WEEKLY 후보 — RecurringDetectorTest 가 잠근 09-14 와 같다")
		void weeklyMatchesDetector() {
			List<CashFlowSample> samples = List.of(
					sample(101L, "마바식자재", 450_000L, LocalDate.of(2026, 8, 3)),
					sample(102L, "마바식자재", 470_000L, LocalDate.of(2026, 8, 10)),
					sample(103L, "마바식자재", 460_000L, LocalDate.of(2026, 8, 17)),
					sample(104L, "마바식자재", 480_000L, LocalDate.of(2026, 8, 24)));
			DetectedCandidate supply = RecurringDetector.detect(samples, BASE).get(0);

			assertThat(NextOccurrence.forStored(
					Frequency.WEEKLY, null, supply.lastOccurredOn(), null, BASE))
					.contains(supply.nextExpectedOn())
					.contains(LocalDate.of(2026, 9, 14));
		}

		@Test
		@DisplayName("같은 입력이면 몇 번 불러도 같다 — 시계를 읽지 않는다 (FR-NORM-004)")
		void deterministic() {
			LocalDate first = NextOccurrence.after(Frequency.WEEKLY, null, LocalDate.of(2026, 8, 31), BASE);
			LocalDate second = NextOccurrence.after(Frequency.WEEKLY, null, LocalDate.of(2026, 8, 31), BASE);

			assertThat(first).isEqualTo(second);
		}
	}

	private static CashFlowSample sample(long id, String merchant, long amount, LocalDate occurredOn) {
		return new CashFlowSample(
				id, 1L, 10L, Direction.OUT, amount, occurredOn,
				merchant, merchant + " 자동이체", true, true, false);
	}
}
