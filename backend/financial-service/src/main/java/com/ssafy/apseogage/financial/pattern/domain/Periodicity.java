package com.ssafy.apseogage.financial.pattern.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 발생일 목록에서 읽어낸 주기 (FR-NORM-004).
 *
 * <h2>왜 중앙값 간격인가</h2>
 * 평균 간격은 이상치 하나에 끌려간다. 매달 5일에 나가던 임대료가 한 번 밀려 두 달 만에
 * 나가면 평균이 45일이 되어 월 주기 판정을 놓친다. 중앙값은 그 한 건을 무시한다.
 *
 * <h2>임계값은 왜 이 숫자인가</h2>
 * 요구사항에 없다. 재현성을 위해 여기서 고정한다 (Spec 핵심 설계 3).
 * <pre>
 *   BUSINESS_DAY : 중앙값 간격 1~3 일   최소 5 회
 *   WEEKLY       : 중앙값 간격 5~9 일   최소 3 회
 *   MONTHLY      : 중앙값 간격 25~35 일 최소 3 회
 * </pre>
 * 구간 사이가 비어 있는 것은 의도적이다. 간격 4 일이나 15 일인 지출은 주 단위도 월
 * 단위도 아니다. 억지로 한쪽에 넣으면 사용자가 "이게 왜 월 반복인가"를 묻게 되고,
 * 그때 답할 근거가 없다. <b>판정하지 못하면 후보로 만들지 않는다.</b>
 *
 * <p>최소 횟수를 {@code MONTHLY}·{@code WEEKLY} 에서 3 회로 둔 이유는 간격이 2 개
 * 있어야 일관성을 <i>측정</i>할 수 있기 때문이다. 2 회면 간격이 하나뿐이어서 우연히
 * 30 일 떨어진 두 지출과 구분되지 않는다. {@code BUSINESS_DAY} 는 간격이 짧아 우연이
 * 겹치기 쉬워 5 회로 둔다.
 *
 * @param frequency             판정된 주기
 * @param medianGapDays         발생 간격의 중앙값 (일)
 * @param expectedDayOfMonth    월 중 예상 일자. {@code MONTHLY} 가 아니면 {@code null}
 * @param consistencyBasisPoints 간격 일관성. 0~10000 (10000 = 간격이 완전히 일정)
 */
public record Periodicity(
		Frequency frequency,
		int medianGapDays,
		Integer expectedDayOfMonth,
		int consistencyBasisPoints) {

	/** 만점. 비율을 정수로 다루기 위한 단위다 — {@code double} 을 계산 경로에서 없앤다. */
	public static final int FULL_SCALE = 10_000;

	private static final int BUSINESS_DAY_MIN_GAP = 1;
	private static final int BUSINESS_DAY_MAX_GAP = 3;
	private static final int BUSINESS_DAY_MIN_OCCURRENCES = 5;

	private static final int WEEKLY_MIN_GAP = 5;
	private static final int WEEKLY_MAX_GAP = 9;

	private static final int MONTHLY_MIN_GAP = 25;
	private static final int MONTHLY_MAX_GAP = 35;

	/** {@code MONTHLY}·{@code WEEKLY} 최소 발생 횟수. */
	private static final int DEFAULT_MIN_OCCURRENCES = 3;

	public Periodicity {
		Objects.requireNonNull(frequency, "frequency");
		if (frequency == Frequency.MONTHLY) {
			Objects.requireNonNull(expectedDayOfMonth, "MONTHLY 는 expectedDayOfMonth 를 가진다");
		} else if (expectedDayOfMonth != null) {
			throw new IllegalArgumentException(
					frequency + " 는 월 중 일자를 갖지 않는다: " + expectedDayOfMonth);
		}
	}

	/**
	 * 오름차순으로 정렬된 발생일에서 주기를 읽는다.
	 *
	 * @param sortedOccurrences 오름차순 발생일. 중복 날짜를 허용한다 — 같은 날 두 번
	 *                          나간 지출은 간격 0 을 만들고, 그것도 신호다
	 * @return 판정하지 못하면 {@link Optional#empty()}. 후보로 만들지 않는다는 뜻이다
	 */
	public static Optional<Periodicity> analyze(List<LocalDate> sortedOccurrences) {
		Objects.requireNonNull(sortedOccurrences, "sortedOccurrences");
		int n = sortedOccurrences.size();
		if (n < 2) {
			return Optional.empty();
		}

		List<Long> gaps = new ArrayList<>(n - 1);
		for (int i = 1; i < n; i++) {
			gaps.add(sortedOccurrences.get(i).toEpochDay() - sortedOccurrences.get(i - 1).toEpochDay());
		}

		int medianGap = (int) median(gaps);
		Frequency frequency = classify(medianGap, n);
		if (frequency == null) {
			return Optional.empty();
		}

		int consistency = consistency(gaps, medianGap);
		Integer expectedDay = frequency == Frequency.MONTHLY
				? (int) median(dayOfMonthValues(sortedOccurrences))
				: null;

		return Optional.of(new Periodicity(frequency, medianGap, expectedDay, consistency));
	}

	/** 간격 일관성. 편차가 중앙값만큼 크면 0 이다. */
	private static int consistency(List<Long> gaps, int medianGap) {
		if (medianGap == 0) {
			// 모든 거래가 같은 날이다. 주기가 아니라 분할 결제로 보는 편이 맞다.
			return 0;
		}
		long deviation = SampleStatistics.of(gaps).standardDeviation();
		long score = FULL_SCALE - (deviation * FULL_SCALE / medianGap);
		return (int) Math.clamp(score, 0L, FULL_SCALE);
	}

	/** 임계값에 걸리지 않으면 {@code null} — 억지로 분류하지 않는다. */
	private static Frequency classify(int medianGap, int occurrences) {
		if (medianGap >= BUSINESS_DAY_MIN_GAP && medianGap <= BUSINESS_DAY_MAX_GAP) {
			return occurrences >= BUSINESS_DAY_MIN_OCCURRENCES ? Frequency.BUSINESS_DAY : null;
		}
		if (medianGap >= WEEKLY_MIN_GAP && medianGap <= WEEKLY_MAX_GAP) {
			return occurrences >= DEFAULT_MIN_OCCURRENCES ? Frequency.WEEKLY : null;
		}
		if (medianGap >= MONTHLY_MIN_GAP && medianGap <= MONTHLY_MAX_GAP) {
			return occurrences >= DEFAULT_MIN_OCCURRENCES ? Frequency.MONTHLY : null;
		}
		return null;
	}

	private static List<Long> dayOfMonthValues(List<LocalDate> occurrences) {
		List<Long> days = new ArrayList<>(occurrences.size());
		for (LocalDate date : occurrences) {
			days.add((long) date.getDayOfMonth());
		}
		return days;
	}

	/**
	 * 중앙값. 짝수 개면 가운데 두 값을 반올림해 평균한다.
	 *
	 * <p>입력을 정렬하지 않고 복사해 정렬한다 — 호출한 쪽의 목록을 바꾸면 같은 목록을
	 * 두 번 쓰는 코드가 조용히 달라진다.
	 */
	private static long median(List<Long> values) {
		List<Long> sorted = new ArrayList<>(values);
		sorted.sort(null);
		int size = sorted.size();
		int mid = size / 2;
		if (size % 2 == 1) {
			return sorted.get(mid);
		}
		long low = sorted.get(mid - 1);
		long high = sorted.get(mid);
		// 간격과 일자는 음수가 아니므로 +1 로 올림 반올림이 성립한다.
		return (low + high + 1) / 2;
	}
}
