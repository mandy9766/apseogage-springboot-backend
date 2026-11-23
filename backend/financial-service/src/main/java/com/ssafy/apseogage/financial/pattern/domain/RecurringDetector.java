package com.ssafy.apseogage.financial.pattern.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * 반복 지출 후보를 찾는다 (AI-001, FR-NORM-004).
 *
 * <p>Spec 핵심 설계 2 의 <b>1 층</b>이다. 숫자만 만든다 — 의미는 2 층(Rule) 과
 * 3 층(AI) 이 얹는다. "숫자 판정은 Backend, 의미 해석은 AI" (CLAUDE.md 제1원칙).
 *
 * <h2>결정론 (FR-NORM-004)</h2>
 * 같은 {@code (businessId, storeId, 기준일, 거래 집합)} 이면 같은 후보 집합·같은 값·
 * 같은 순서가 나온다. 그것을 위해 지키는 것들이다.
 * <ul>
 *   <li>{@link TreeMap} 만 쓴다. {@link java.util.HashMap} 은 순회 순서가 보장되지
 *       않아 후보 순서가 실행마다 흔들린다
 *   <li>{@code LocalDate.now()} 를 부르지 않는다. 기준일을 인자로 받는다.
 *       현재 시각을 읽으면 어제 통과한 테스트가 오늘 깨진다
 *   <li>금액은 원 단위 정수다. 실수 연산이 계산 경로에 없다 (FR-NORM-003)
 *   <li>입력 순서에 의존하지 않는다. 안에서 정렬한다
 * </ul>
 *
 * <h2>거래처당 후보 하나다</h2>
 * 건물관리 업체에 <b>매월 월세</b>와 <b>매주 청소료</b>를 함께 보내는 경우가 있다. 그런
 * 거래처는 후보가 하나 나오고 평균 금액이 두 흐름의 혼합이 된다 — 매주 10 만원 13 건과
 * 매월 100 만원 3 건이면 268,750 원이다.
 *
 * <p>흐름을 날짜 구조로 나누려 시도했으나 <b>되돌렸다</b> (2026-09-09 2 차 리뷰). 요일로
 * 먼저 빼면 같은 요일에 걸린 월세가 주간에 흡수되고, 일자로 먼저 빼면 주간 거래의 흩어진
 * 일자가 가짜 월간을 만든다. 말일 반복({@code 1/31·2/28·3/31})과 평일 매일 반복도 깨졌다.
 * 한 거래처의 흐름을 가르는 실제 신호는 날짜가 아니라 <b>금액</b>이며, 그 정확도는
 * {@code AI-001} 의 인수조건이 요구하는 범위를 넘는다 (CLAUDE.md 8).
 *
 * <p>대신 <b>확정적인 평균으로 제시하지 않는다.</b>
 * {@link DetectedCandidate#amountsLookMixed()} 가 금액이 한 가지를 설명하지 못한다는
 * 사실을 알리고, 화면은 그것을 사용자 확인 대상으로 다룬다 (FR-NORM-013).
 *
 * <h2>유출만 다룬다</h2>
 * FR-NORM-005 가 제시하도록 요구한 여섯 항목(임대료·급여·대출/리스·공과금·구독·식자재)
 * 이 모두 유출이고, 반복 유입 탐지를 요구하는 요구사항이 없다. 정산 입금을 반복 유입
 * 후보로 만들면 {@code settlement_expectation} 경로와 같은 돈을 두 번 센다
 * (FR-REC-001, FR-REC-006). Twin 의 {@code recurringInflows} 는 대사 경로가 채운다.
 *
 * <p>{@code recurring_pattern.direction} 컬럼은 그대로 있으므로, 비정산 반복 유입을
 * 요구하는 요구사항이 생기면 스키마 변경 없이 확장할 수 있다.
 */
public final class RecurringDetector {

	/** 신뢰도에서 간격 일관성이 차지하는 몫 (10 분의 7). */
	private static final int CONSISTENCY_WEIGHT = 7;

	/** 신뢰도에서 발생 횟수가 차지하는 몫 (10 분의 3). */
	private static final int COUNT_WEIGHT = 3;

	/** 횟수 요소가 만점이 되는 발생 횟수. 6 회면 반년치 월 반복이다. */
	private static final int COUNT_SATURATION = 6;

	private RecurringDetector() {
	}

	/**
	 * 거래 집합에서 반복 후보를 찾는다.
	 *
	 * @param samples  거래. 순서는 상관없다. 탐지 대상이 아닌 것은 안에서 걸러낸다
	 * @param baseDate 기준일. {@code nextExpectedOn} 을 이 날짜 이후로 계산한다.
	 *                 <b>주입받는다</b> — 시계를 직접 읽지 않는다
	 * @return 후보 목록. {@link CandidateKey} 순서로 정렬돼 있다. 없으면 빈 목록.
	 *         상대방·주기당 하나다
	 */
	public static List<DetectedCandidate> detect(List<CashFlowSample> samples, LocalDate baseDate) {
		Objects.requireNonNull(samples, "samples");
		Objects.requireNonNull(baseDate, "baseDate");

		Map<MerchantGroup, List<CashFlowSample>> grouped = groupEligible(samples);

		List<DetectedCandidate> candidates = new ArrayList<>();
		for (Map.Entry<MerchantGroup, List<CashFlowSample>> entry : grouped.entrySet()) {
			buildCandidate(entry.getKey(), entry.getValue(), baseDate).ifPresent(candidates::add);
		}
		candidates.sort(null);
		return List.copyOf(candidates);
	}

	/**
	 * 탐지 대상만 묶는다.
	 *
	 * <p>{@link TreeMap} 인 이유는 결정론이다. 묶음 순서가 실행마다 달라지면 후보
	 * 순서도 달라지고, 그러면 "같은 입력 → 같은 결과"를 증명할 수 없다.
	 */
	private static Map<MerchantGroup, List<CashFlowSample>> groupEligible(List<CashFlowSample> samples) {
		Map<MerchantGroup, List<CashFlowSample>> grouped = new TreeMap<>();
		for (CashFlowSample sample : samples) {
			if (sample.direction() != Direction.OUT || !sample.eligibleForDetection()) {
				continue;
			}
			grouped.computeIfAbsent(sample.group(), key -> new ArrayList<>()).add(sample);
		}
		return grouped;
	}

	private static Optional<DetectedCandidate> buildCandidate(
			MerchantGroup group, List<CashFlowSample> groupSamples, LocalDate baseDate) {

		// 발생일 오름차순으로 고정한다. 같은 날 거래는 식별자 순으로 둬 순서를 재현 가능하게 만든다.
		List<CashFlowSample> ordered = new ArrayList<>(groupSamples);
		ordered.sort(Comparator
				.comparing(CashFlowSample::occurredOn)
				.thenComparingLong(CashFlowSample::cashFlowEventId));

		List<LocalDate> occurrences = new ArrayList<>(ordered.size());
		long[] amounts = new long[ordered.size()];
		List<Long> evidence = new ArrayList<>(ordered.size());
		for (int i = 0; i < ordered.size(); i++) {
			CashFlowSample sample = ordered.get(i);
			occurrences.add(sample.occurredOn());
			amounts[i] = sample.amount();
			evidence.add(sample.cashFlowEventId());
		}

		Optional<Periodicity> periodicity = Periodicity.analyze(occurrences);
		if (periodicity.isEmpty()) {
			return Optional.empty();
		}
		Periodicity found = periodicity.get();

		SampleStatistics amountStats = SampleStatistics.of(amounts);
		LocalDate first = occurrences.get(0);
		LocalDate last = occurrences.get(occurrences.size() - 1);

		return Optional.of(new DetectedCandidate(
				new CandidateKey(group, found.frequency()),
				found,
				amountStats.mean(),
				amountStats.standardDeviation(),
				ordered.size(),
				first,
				last,
				NextOccurrence.after(found.frequency(), found.expectedDayOfMonth(), last, baseDate),
				confidence(found.consistencyBasisPoints(), ordered.size()),
				evidence));
	}

	/**
	 * 반복성 신뢰도 (0~10000).
	 *
	 * <p>요구사항에 산식이 없다. 재현성을 위해 여기서 고정한다.
	 * <pre>
	 *   신뢰도 = (7 x 간격일관성 + 3 x 횟수요소) / 10
	 *   횟수요소 = min(발생횟수, 6) / 6
	 * </pre>
	 * 간격 일관성에 더 큰 몫을 준 이유는, 반복인지 아닌지를 가리는 것이 <b>간격의
	 * 규칙성</b>이기 때문이다. 횟수는 그 판단을 얼마나 믿을 수 있는지를 보탠다.
	 * 30 일 간격이 두 번 반복된 것보다 여섯 번 반복된 것이 더 확실하다.
	 *
	 * <p>정수만 쓴다. {@code double} 로 계산하면 같은 입력에서 같은 값이 나온다는 것을
	 * 증명하는 대신 오차 범위를 논의하게 된다.
	 */
	private static int confidence(int consistencyBasisPoints, int occurrences) {
		int countFactor = Math.min(occurrences, COUNT_SATURATION) * Periodicity.FULL_SCALE
				/ COUNT_SATURATION;
		int weighted = (CONSISTENCY_WEIGHT * consistencyBasisPoints + COUNT_WEIGHT * countFactor)
				/ (CONSISTENCY_WEIGHT + COUNT_WEIGHT);
		return Math.clamp(weighted, 0, Periodicity.FULL_SCALE);
	}
}
