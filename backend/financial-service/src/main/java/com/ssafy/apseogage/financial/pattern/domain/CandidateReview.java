package com.ssafy.apseogage.financial.pattern.domain;

import java.util.Objects;
import java.util.Optional;

/**
 * 후보 하나의 최종 검토 상태 (FR-NORM-013).
 *
 * <p>탐지(1 층)와 분류(2 층)가 각각 만든 사실을 합쳐 <b>화면에 내려갈 하나의 판정</b>을
 * 만든다. {@code recurring_pattern} 의 {@code needs_review}·{@code review_reason} 이
 * 이 값이다.
 *
 * <h2>왜 별도 타입인가</h2>
 * 금액 혼합은 {@link DetectedCandidate} 가 아는 사실이고 분류 신뢰도·미분류는
 * {@link CategoryJudgement} 가 아는 사실이다. 둘 중 한쪽에 메서드를 더하면 그 계층이
 * 다른 계층을 알아야 한다. 합치는 것은 제3의 관심사이므로 여기서 한다.
 *
 * <h2>사유가 여럿일 때 하나를 고른다</h2>
 * {@code review_reason} 컬럼은 하나인데 사유는 동시에 해당할 수 있다 — 미분류인데 금액도
 * 섞인 후보, 급여 후보인데 신뢰도도 낮은 경우가 흔하다. 순위는 <b>사용자가 답할 수 있는
 * 질문이 구체적인 순서</b>다.
 *
 * <pre>
 *   1. PAYEE_COUNT_UNCERTAIN  "직원이 6명 맞나요"        → 바로 답한다
 *   2. MIXED_AMOUNTS          "금액이 섞인 것 같습니다"   → 근거 거래를 보면 확인된다
 *   3. UNCLASSIFIED           "분류를 못 했습니다"        → 선택지를 줘야 답한다
 *   4. LOW_CONFIDENCE         "신뢰도가 낮습니다"         → 사용자가 할 일이 가장 모호하다
 * </pre>
 *
 * <p>순위를 {@link ReviewReason} 선언 순서에 기대지 않고 여기에 따로 적는다. enum 에 값을
 * 더하거나 순서를 바꾸면 우선순위가 조용히 달라진다.
 *
 * @param needsReview  확인이 필요한가
 * @param reason       가장 우선하는 사유. {@code needsReview} 가 거짓이면 {@code null}
 */
public record CandidateReview(boolean needsReview, ReviewReason reason) {

	/**
	 * 사유 우선순위. 앞이 강하다.
	 *
	 * <p>{@link ReviewReason} 에 값이 늘면 여기에도 넣어야 한다 —
	 * {@code CandidateReviewTest} 가 두 집합이 같은지 검사한다.
	 */
	private static final ReviewReason[] PRIORITY = {
			ReviewReason.EVIDENCE_CHANGED,
			ReviewReason.PAYEE_COUNT_UNCERTAIN,
			ReviewReason.MIXED_AMOUNTS,
			ReviewReason.UNCLASSIFIED,
			ReviewReason.LOW_CONFIDENCE,
	};

	/** 확인이 필요 없는 상태. */
	public static final CandidateReview NOT_NEEDED = new CandidateReview(false, null);

	public CandidateReview {
		if (needsReview == (reason == null)) {
			throw new IllegalArgumentException(
					"검토가 필요하면 사유가 있어야 하고, 필요 없으면 사유가 없어야 한다: "
							+ needsReview + " / " + reason);
		}
	}

	/**
	 * 탐지 사실과 분류 판정을 합친다.
	 *
	 * <p>분류가 이미 사유를 갖고 있으면 그것을 후보로 삼고, 금액이 섞였다는 탐지 사실을
	 * 함께 넣어 순위로 고른다.
	 *
	 * @param candidate 1 층 산출물. {@link DetectedCandidate#amountsLookMixed()} 를 본다
	 * @param judgement 2 층 산출물. 분류 사유를 갖고 있을 수 있다
	 */
	public static CandidateReview of(DetectedCandidate candidate, CategoryJudgement judgement) {
		Objects.requireNonNull(candidate, "candidate");
		Objects.requireNonNull(judgement, "judgement");

		ReviewReason fromAmount = candidate.amountsLookMixed() ? ReviewReason.MIXED_AMOUNTS : null;
		return strongest(judgement.reviewReason(), fromAmount);
	}

	/**
	 * 해당하는 사유 중 가장 우선하는 것을 고른다. 하나도 없으면 확인이 필요 없다.
	 *
	 * <p>{@code null} 을 섞어 넘겨도 된다 — 사유는 대부분 없기 때문이다.
	 */
	public static CandidateReview strongest(ReviewReason... reasons) {
		for (ReviewReason ranked : PRIORITY) {
			for (ReviewReason given : reasons) {
				if (ranked == given) {
					return new CandidateReview(true, ranked);
				}
			}
		}
		return NOT_NEEDED;
	}

	/** 순위 정의. 테스트가 {@link ReviewReason} 전체를 덮는지 검사한다. */
	static ReviewReason[] priority() {
		return PRIORITY.clone();
	}

	public Optional<ReviewReason> reasonIfAny() {
		return Optional.ofNullable(reason);
	}
}
