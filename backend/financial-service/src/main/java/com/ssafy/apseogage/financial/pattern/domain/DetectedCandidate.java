package com.ssafy.apseogage.financial.pattern.domain;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 탐지가 만든 반복 후보 하나 (FR-NORM-004, FR-NORM-005).
 *
 * <h2>분류가 없는 이유</h2>
 * Spec 핵심 설계 2 가 층을 나눈다 — 1 은 반복성 탐지(결정론), 2 는 Rule 카테고리 판정,
 * 3 은 AI 의미 판정이다. 이 record 는 <b>1 의 산출물</b>이고 숫자만 담는다.
 * {@code suggestedCategory} · {@code categorySource} · {@code needsReview} 는 2 가
 * 얹는다. 아직 만들지 않은 값을 {@code UNCLASSIFIED} 로 채워두면 "Rule 이 판정했지만
 * 못 정했다"와 "Rule 이 아직 돌지 않았다"를 구분할 수 없게 된다.
 *
 * <h2>{@code endsAt} 이 없는 이유</h2>
 * 계약에는 {@code endsAt}(반복 종료 예정일)이 있지만 <b>탐지가 알 수 없는 값</b>이다.
 * 과거 거래만 보고 "이 반복이 언제 끝나는지"를 만들면 근거 없는 숫자가 된다 (BR-013).
 * 대출 상환 회차나 계약 종료일처럼 외부에서 들어오는 값이며, 그것을 다루는 것은 이
 * 작업 범위가 아니다.
 *
 * <p>급여성 수취인 수(FR-NORM-007)도 여기 없다. 급여라는 판정이 있어야 셀 수 있고,
 * 그 판정은 2 의 몫이다.
 *
 * <h2>금액이 섞였는지는 숫자로 판단한다</h2>
 * 탐지는 거래처당 후보 하나를 만든다. 한 거래처에 성격이 다른 반복이 함께 있으면
 * {@link #averageAmount()} 가 두 흐름의 혼합이 된다 — 매주 10 만원 13 건과 매월 100 만원
 * 3 건이면 268,750 원이다. 그 값을 확정된 평균처럼 내보내면 사용자가 검산할 수 없다.
 *
 * <p>{@link #amountsLookMixed()} 가 그 사실을 알린다. <b>어떤 반복인지 해석하는 것이
 * 아니라 금액이 흩어져 있다는 데이터상의 사실</b>이므로 1 층에 둔다.
 *
 * @param key                     동일성 키 (Spec 핵심 설계 5)
 * @param periodicity             주기와 간격 일관성
 * @param averageAmount           평균 금액. 원 단위 정수 (FR-NORM-003)
 * @param amountVariance          금액의 표본표준편차 (Spec 핵심 설계 4)
 * @param occurrenceCount         발생 횟수. {@code evidenceEventIds.size()} 와 같다
 * @param firstOccurredOn         가장 이른 발생일
 * @param lastOccurredOn          가장 늦은 발생일
 * @param nextExpectedOn          기준일 이후 다음 예상 발생일
 * @param detectionConfidenceBasisPoints 반복성 신뢰도. 0~10000
 * @param evidenceEventIds        근거 거래 (FR-NORM-005). 발생일 오름차순
 */
public record DetectedCandidate(
		CandidateKey key,
		Periodicity periodicity,
		long averageAmount,
		long amountVariance,
		int occurrenceCount,
		LocalDate firstOccurredOn,
		LocalDate lastOccurredOn,
		LocalDate nextExpectedOn,
		int detectionConfidenceBasisPoints,
		List<Long> evidenceEventIds) implements Comparable<DetectedCandidate> {

	private static final Comparator<DetectedCandidate> ORDER =
			Comparator.comparing(DetectedCandidate::key);

	public DetectedCandidate {
		Objects.requireNonNull(key, "key");
		Objects.requireNonNull(periodicity, "periodicity");
		Objects.requireNonNull(firstOccurredOn, "firstOccurredOn");
		Objects.requireNonNull(lastOccurredOn, "lastOccurredOn");
		Objects.requireNonNull(nextExpectedOn, "nextExpectedOn");
		Objects.requireNonNull(evidenceEventIds, "evidenceEventIds");
		evidenceEventIds = List.copyOf(evidenceEventIds);
		if (occurrenceCount != evidenceEventIds.size()) {
			throw new IllegalArgumentException(
					"발생 횟수와 근거 거래 수가 다르다 — 한쪽이 틀렸다: "
							+ occurrenceCount + " vs " + evidenceEventIds.size());
		}
	}

	/**
	 * 이 값 이상이면 금액이 한 가지를 설명하지 못한다고 본다. 변동계수 50 % 다.
	 *
	 * <p>요구사항에 값이 없어 여기서 고정한다.
	 * <pre>
	 *   완전 정액                              0.0 %
	 *   임대료 인상 (2.5M 3 회 → 2.6M 3 회)     2.1 %
	 *   공과금형 변동                           6.9 %
	 *   상여 있는 급여 (2M 5 회 + 4M 1 회)      35.0 %
	 *   월세와 청소료 혼합                     100.0 % (상한)
	 * </pre>
	 *
	 * <p><b>이것은 판별식이 아니라 휴리스틱이다.</b> 위 예시는 임계값을 정한 근거이고
	 * "50 % 를 넘으면 서로 다른 반복이 섞였다" 를 보증하지 않는다. 오탐과 미탐이 둘 다 있다.
	 * <pre>
	 *   미탐: 주간 10 만원 13 건 + 월간 15 만원 3 건  → 1842bp, 경고 없음
	 *         실제로 두 흐름인데 금액이 비슷해 걸리지 않는다
	 *   오탐: 한 공과금의 [10만, 10만, 10만, 40만]    → 8571bp, 경고
	 *         단일 비용의 변동인데 걸린다
	 * </pre>
	 * 그래서 이 값이 참이라고 <b>서로 다른 거래가 섞였다고 단정하지 않는다.</b> 화면은
	 * "금액 변동이 커 확인이 필요하다" 로 다루고 판단은 사용자에게 맡긴다 (FR-NORM-013).
	 */
	public static final int MIXED_AMOUNT_THRESHOLD_BASIS_POINTS = 5_000;

	/**
	 * 반복성 신뢰도를 {@code DECIMAL(5,4)} 자리수로 노출한다.
	 *
	 * <p>내부는 정수 basis point 다. 여기서만 {@link BigDecimal} 로 바꾸는 이유는
	 * 컬럼과 응답의 자리수가 소수점 4 자리이기 때문이다. 계산에는 쓰지 않는다.
	 */
	public BigDecimal detectionConfidence() {
		return BigDecimal.valueOf(detectionConfidenceBasisPoints, 4);
	}

	/**
	 * 금액의 변동계수 (0~10000). {@code amountVariance / averageAmount} 다.
	 *
	 * <p>이미 계산한 두 값의 비율이므로 새 산식이 아니다. 정수로만 계산하고 10000 에서
	 * 상한을 둔다 — 평균보다 편차가 큰 경우가 실제로 있고, 그때 비율의 크기 자체는 더
	 * 알려주는 것이 없다.
	 *
	 * <p><b>{@link BigInteger} 로 곱한다.</b> {@code amountVariance * 10000} 을
	 * {@code long} 으로 하면 편차가 9.2 x 10^14 를 넘는 순간 상한을 넘어 <b>음수로
	 * 감싸인다.</b> 그러면 {@code Math.min} 이 그것을 복구하지 못하고
	 * {@link #amountsLookMixed()} 가 {@code false} 를 돌려준다 — 확인이 필요한 후보를
	 * 안전하다고 판정하는 방향이라 가장 나쁘다. 결과를 0 으로 보정하는 것도 그 잘못된
	 * 판정을 숨기는 것이라 하지 않는다.
	 *
	 * <p>같은 이유로 {@link SampleStatistics} 도 편차 제곱합을 {@code BigInteger} 로
	 * 누적한다.
	 *
	 * <p>평균이 0 이면 0 이다. 금액 0 원 거래만 모인 반복은 편차도 0 이다.
	 */
	public int amountVariationBasisPoints() {
		return amountVariationBasisPoints(amountVariance, averageAmount);
	}

	/**
	 * 저장된 값으로 같은 판정을 한다.
	 *
	 * <p>저장 계층도 이 판정이 필요하다 — 사용자가 분류를 고친 뒤 어떤 검토 사유가
	 * 남는지 다시 계산할 때다. 산식을 두 벌 두면 한쪽만 고쳐진다.
	 */
	public static int amountVariationBasisPoints(long amountVariance, long averageAmount) {
		if (averageAmount == 0L) {
			return 0;
		}
		BigInteger ratio = BigInteger.valueOf(amountVariance)
				.multiply(BigInteger.valueOf(10_000L))
				.divide(BigInteger.valueOf(averageAmount));
		return ratio.min(BigInteger.valueOf(10_000L)).intValueExact();
	}

	/** @see #amountsLookMixed() */
	public static boolean amountsLookMixed(long amountVariance, long averageAmount) {
		return amountVariationBasisPoints(amountVariance, averageAmount)
				>= MIXED_AMOUNT_THRESHOLD_BASIS_POINTS;
	}

	/**
	 * 금액이 한 가지를 설명하지 못하는가 (FR-NORM-013).
	 *
	 * <p>참이면 {@link #averageAmount()} 를 확정된 평균으로 제시하지 않는다.
	 * `REC-01` 은 {@code needsReview} 와 {@code reviewReason = MIXED_AMOUNTS} 로 내린다.
	 */
	public boolean amountsLookMixed() {
		return amountsLookMixed(amountVariance, averageAmount);
	}

	@Override
	public int compareTo(DetectedCandidate other) {
		return ORDER.compare(this, other);
	}
}
