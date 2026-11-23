package com.ssafy.apseogage.financial.pattern.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 같은 주기·같은 날에 여러 수취인에게 나가는 묶음 (FR-NORM-007).
 *
 * <h2>이것은 사실이고 급여는 해석이다</h2>
 * 이 record 는 {@code PAYROLL} 이라고 말하지 않는다. 말하는 것은 <b>"같은 날 N 명에게
 * 나간다"</b> 는 구조적 사실뿐이다. 그것이 급여인지는 2 층(Rule)이 판단한다 —
 * Spec 핵심 설계 2 의 층 분리다.
 *
 * <p>구분이 중요한 이유는 오탐이 흔하기 때문이다. 5 일에 나가는 임대료와 공과금도
 * "수취인 2 명, 같은 날"이다. FR-NORM-007 이 <i>"직원 수를 확정하지 않고"</i>,
 * <i>"판단 불가 시 사용자 확인을 요청한다"</i> 고 쓴 것은 이 불확실성을 인정한
 * 문장이다. 여기서 급여라고 단정하면 그 요구사항을 어긴다.
 *
 * <h2>원본을 지우지 않는다</h2>
 * {@link #members()} 는 ① 이 만든 상대방별 후보를 그대로 들고 있다. 묶음이 오탐이면
 * 사용자가 상대방별로 되돌려야 하고, 그때 원본이 없으면 다시 탐지해야 한다.
 *
 * @param key            묶음 키
 * @param members        상대방별 후보. {@link CandidateKey} 순서다
 * @param payeeCount     수취인 수. <b>직원 수가 아니다</b> (FR-NORM-007).
 *                       기간이 겹치는 시점의 인원이며 이 상대방에게 나간 사람 총수가 아니다
 * @param totalAverageAmount 수취인별 평균 금액의 합. <b>함께 나가는 시점</b>의 합이다 —
 *                       직원 교체로 시기가 갈리면 그 사람들은 애초에 묶이지 않는다
 */
public record PayeeCluster(
		PayeeClusterKey key,
		List<DetectedCandidate> members,
		int payeeCount,
		long totalAverageAmount) implements Comparable<PayeeCluster> {

	/** 묶음으로 인정할 최소 수취인 수. */
	public static final int MINIMUM_PAYEES = 2;

	private static final Comparator<PayeeCluster> ORDER = Comparator.comparing(PayeeCluster::key);

	public PayeeCluster {
		Objects.requireNonNull(key, "key");
		Objects.requireNonNull(members, "members");
		members = List.copyOf(members);
		if (payeeCount != members.size()) {
			throw new IllegalArgumentException(
					"수취인 수와 구성 후보 수가 다르다: " + payeeCount + " vs " + members.size());
		}
		if (payeeCount < MINIMUM_PAYEES) {
			throw new IllegalArgumentException(
					"수취인이 " + MINIMUM_PAYEES + "명 미만이면 묶음이 아니다: " + payeeCount);
		}
	}

	/**
	 * 상대방별 후보에서 묶음을 만든다.
	 *
	 * <p>총액을 <b>평균의 합</b>으로 계산한다. 근거 거래 금액의 합으로 하면 발생 횟수가
	 * 다른 수취인끼리 왜곡된다 — 12 개월 근무자와 2 개월 근무자를 더하면 "매달 나가는
	 * 금액"이 아니라 "지금까지 나간 금액"이 된다.
	 */
	static PayeeCluster of(PayeeClusterKey key, List<DetectedCandidate> members) {
		List<DetectedCandidate> ordered = new ArrayList<>(members);
		ordered.sort(null);

		long total = 0L;
		for (DetectedCandidate member : ordered) {
			total = Math.addExact(total, member.averageAmount());
		}
		return new PayeeCluster(key, ordered, ordered.size(), total);
	}

	/**
	 * 이 묶음의 근거 거래 전체. 구성 후보의 근거를 합친 것이다 (FR-NORM-005).
	 *
	 * <p>{@link CandidateKey} 순서 안에서 각 후보의 발생일 순서를 유지한다. 전체를
	 * 발생일로 다시 정렬하지 않는 이유는, 화면이 "누구에게 언제" 를 보여줄 때 사람별로
	 * 묶여 있는 편이 읽기 쉽기 때문이다.
	 */
	public List<Long> evidenceEventIds() {
		List<Long> evidence = new ArrayList<>();
		for (DetectedCandidate member : members) {
			evidence.addAll(member.evidenceEventIds());
		}
		return List.copyOf(evidence);
	}

	@Override
	public int compareTo(PayeeCluster other) {
		return ORDER.compare(this, other);
	}
}
