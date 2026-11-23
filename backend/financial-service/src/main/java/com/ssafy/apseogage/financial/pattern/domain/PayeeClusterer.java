package com.ssafy.apseogage.financial.pattern.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * 같은 날 여러 수취인에게 나가는 묶음을 찾는다 (AI-001, FR-NORM-007).
 *
 * <p>{@link RecurringDetector} 가 상대방별로 만든 후보를 입력으로 받는 <b>후처리</b>다.
 * 탐지를 다시 하지 않는다.
 *
 * <h2>왜 별도 단계인가</h2>
 * 급여는 사람마다 계좌가 다르다. 상대방으로 묶으면 6 명이 6 개의 후보가 되고,
 * FR-NORM-007 이 요구하는 <i>"급여성 반복 수취인 수"</i> 를 셀 수 없다. 사람 이름
 * ({@code 박○○}) 에는 걸릴 키워드도 없으므로 <b>날짜 구조</b>가 유일한 신호다.
 *
 * <h2>묶는 조건</h2>
 * <ul>
 *   <li>같은 사업자·매장
 *   <li>주기가 {@link Frequency#MONTHLY}
 *   <li>{@code expectedDayOfMonth} 가 <b>정확히</b> 같다
 *   <li>서로 다른 상대방이 {@link PayeeCluster#MINIMUM_PAYEES} 명 이상
 *   <li><b>그 사람들이 같은 시기에 함께 나간다</b> — 기간이 겹치지 않으면 묶지 않는다
 * </ul>
 *
 * <h2>일부러 넣지 않은 조건</h2>
 * <b>금액 유사성을 요구하지 않는다.</b> 점장 500 만원과 알바 80 만원은 둘 다 급여다.
 * 유사성을 조건에 넣으면 실제 급여가 잡히지 않는다.
 *
 * <p><b>날짜에 허용 오차를 두지 않는다.</b> 25 일 급여가 주말이면 24 일이나 27 일로
 * 밀리므로 오차를 허용하고 싶어진다. 그러나 오차를 두면 25·26·27 이 사슬로 이어져
 * 어디서 끊는지가 입력 순서에 달리고, 묶기가 <b>비결정적</b>이 된다 (FR-NORM-004).
 * 정확 일치로 두고 놓치는 경우는 사용자 확인에 맡긴다.
 *
 * <h2>{@code MONTHLY} 만 묶는 이유</h2>
 * {@code expectedDayOfMonth} 가 {@code MONTHLY} 에만 있다. 주급 급여를 묶으려면 요일
 * 신호가 필요한데 {@link Periodicity} 가 그 값을 갖고 있지 않다. 필요해지면 그때
 * {@code Periodicity} 에 요일을 더한다 — 지금 넣으면 쓰지 않는 값이 생긴다.
 */
public final class PayeeClusterer {

	private PayeeClusterer() {
	}

	/**
	 * 후보 목록에서 같은 날 여러 수취인 묶음을 찾는다.
	 *
	 * @param candidates {@link RecurringDetector#detect} 의 결과
	 * @return 원본 후보를 <b>그대로 담은</b> 결과와 묶음 목록
	 */
	public static ClusteringResult cluster(List<DetectedCandidate> candidates) {
		Objects.requireNonNull(candidates, "candidates");

		// TreeMap 인 이유는 결정론이다 — 묶음 순서가 실행마다 달라지면
		// 같은 입력에서 같은 결과가 나온다는 것을 증명할 수 없다 (FR-NORM-004).
		Map<PayeeClusterKey, List<DetectedCandidate>> byDay = new TreeMap<>();
		for (DetectedCandidate candidate : candidates) {
			clusterKeyOf(candidate).ifPresent(key ->
					byDay.computeIfAbsent(key, unused -> new ArrayList<>()).add(candidate));
		}

		List<PayeeCluster> clusters = new ArrayList<>();
		for (Map.Entry<PayeeClusterKey, List<DetectedCandidate>> entry : byDay.entrySet()) {
			simultaneousMembers(entry.getValue())
					.ifPresent(members -> clusters.add(PayeeCluster.of(entry.getKey(), members)));
		}
		clusters.sort(null);

		return new ClusteringResult(candidates, clusters);
	}

	private static java.util.Optional<PayeeClusterKey> clusterKeyOf(DetectedCandidate candidate) {
		if (candidate.key().frequency() != Frequency.MONTHLY) {
			return java.util.Optional.empty();
		}
		MerchantGroup group = candidate.key().group();
		return java.util.Optional.of(new PayeeClusterKey(
				group.businessId(),
				group.storeId(),
				Frequency.MONTHLY,
				candidate.periodicity().expectedDayOfMonth()));
	}

	/**
	 * 실제로 <b>같은 시기에 함께</b> 나가는 구성원을 고른다 (FR-NORM-007).
	 *
	 * <p>월 중 일자가 같다는 것만으로는 동시 지급이 아니다. 직원 A 가 1~4 월, 직원 B 가
	 * 5~8 월에 각각 25 일에 200 만원을 받았다면 두 사람이 함께 나간 달이 없다 —
	 * <b>직원 교체</b>다. 그런데도 묶으면 "매월 400 만원이 두 사람에게 나간다" 는 근거
	 * 없는 숫자가 만들어진다. 실제 급여 지출은 매월 200 만원이다.
	 *
	 * <p>각 구성원의 첫 발생일을 후보 시점으로 삼아 그 시점을 자기 기간
	 * {@code [firstOccurredOn, lastOccurredOn]} 안에 담는 구성원을 센다. 가장 많이
	 * 겹치는 시점의 구성원들이 묶음이 된다. 동점이면 <b>이른 시점</b>을 쓴다 —
	 * 순회 순서에 결과가 달리지 않게 고정한다 (FR-NORM-004).
	 *
	 * <p><b>한계.</b> 기간의 시작과 끝만 보므로 중간의 공백은 보이지 않는다. 정확히
	 * 하려면 {@link DetectedCandidate} 가 발생일 목록을 들고 있어야 하는데 그것은 1 층의
	 * 산출물을 키우는 일이다. 리뷰가 든 직원 교체 사례는 이 판정으로 걸러진다.
	 *
	 * @return 동시에 나가는 구성원이 {@link PayeeCluster#MINIMUM_PAYEES} 명 이상일 때만
	 */
	private static Optional<List<DetectedCandidate>> simultaneousMembers(
			List<DetectedCandidate> members) {

		List<LocalDate> points = members.stream()
				.map(DetectedCandidate::firstOccurredOn)
				.distinct()
				.sorted()
				.toList();

		List<DetectedCandidate> best = List.of();
		for (LocalDate point : points) {
			List<DetectedCandidate> covering = members.stream()
					.filter(member -> covers(member, point))
					.toList();
			// 크기가 같으면 바꾸지 않는다 — 이른 시점이 남는다.
			if (covering.size() > best.size()) {
				best = covering;
			}
		}

		long payees = best.stream()
				.map(member -> member.key().group().merchantNameNormalized())
				.distinct()
				.count();
		return payees >= PayeeCluster.MINIMUM_PAYEES ? Optional.of(best) : Optional.empty();
	}

	private static boolean covers(DetectedCandidate member, LocalDate point) {
		return !member.firstOccurredOn().isAfter(point) && !member.lastOccurredOn().isBefore(point);
	}
}
