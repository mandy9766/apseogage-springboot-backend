package com.ssafy.apseogage.financial.pattern.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Rule 이 내린 분류 판정 (FR-NORM-005, FR-NORM-009, FR-NORM-011).
 *
 * <p>{@code REC-01} 응답의 {@code suggestedCategory} · {@code classificationSource} ·
 * {@code categoryConfidence} · {@code categoryReason} · {@code needsReview} ·
 * {@code alternativeCategories} · {@code note} 에 대응한다.
 *
 * <h2>판정 실패도 판정이다</h2>
 * 일치하는 규칙이 없으면 {@link RecurringCategory#UNCLASSIFIED} 에 신뢰도 0 이다.
 * 그래도 {@code source} 는 {@link ClassificationSource#MERCHANT_RULE} 다 — Rule 이
 * <i>"일치 항목 없음"</i> 을 판정한 것이며, 그 덕에 {@code category_source} 를
 * {@code NOT NULL} 로 둘 수 있다.
 *
 * <p>{@link RecurringCategory#OTHER} 는 <b>사용자 규칙이 가리킬 때만</b> 나온다.
 * 자동 추정이 판정에 실패한 것을 기타로 내리지 않는다 — 그 보호는 {@code noMatch()} 가
 * {@code UNCLASSIFIED} 를 돌려주는 것과 내장 사전의 {@code OTHER} 금지가 담당한다.
 *
 * @param category      판정 결과
 * @param source        분류 출처. 이 클래스는 {@code MERCHANT_RULE} 만 만든다
 * @param confidenceBasisPoints 분류 신뢰도. 0~10000
 * @param reason        근거 문장 (FR-NORM-011). 사용자가 읽는다
 * @param needsReview   검토 필요 여부
 * @param reviewReason  검토 사유. {@code needsReview} 가 거짓이면 {@code null}
 * @param alternatives  화면 선택지. 일치했으나 채택하지 않은 분류. 없으면 빈 목록
 * @param note          사용자 확인 요청 문구 (FR-NORM-007). 필요 없으면 {@code null}
 */
public record CategoryJudgement(
		RecurringCategory category,
		ClassificationSource source,
		int confidenceBasisPoints,
		String reason,
		boolean needsReview,
		ReviewReason reviewReason,
		List<RecurringCategory> alternatives,
		String note) {

	/** 이 값 이상이면 검토 없이 적용한다. 계약 `REC-01` 의 0.85 다. */
	public static final int AUTO_APPLY_THRESHOLD = 8_500;

	/** 이 값 미만이면 분류하지 않는다. 계약 `REC-01` 의 0.60 다. */
	public static final int UNCLASSIFIED_THRESHOLD = 6_000;

	public CategoryJudgement {
		Objects.requireNonNull(category, "category");
		Objects.requireNonNull(source, "source");
		Objects.requireNonNull(reason, "reason");
		Objects.requireNonNull(alternatives, "alternatives");
		alternatives = List.copyOf(alternatives);

		if (category == RecurringCategory.UNCLASSIFIED && !needsReview) {
			throw new IllegalArgumentException(
					"미분류는 사용자가 확인할 대상이다. needsReview 없이 미분류로 두면 "
							+ "확인 목록에서 빠진다 (FR-NORM-009, FR-NORM-013)");
		}
		if (needsReview == (reviewReason == null)) {
			throw new IllegalArgumentException(
					"검토가 필요하면 사유가 있어야 하고, 필요 없으면 사유가 없어야 한다: "
							+ needsReview + " / " + reviewReason);
		}
		if (confidenceBasisPoints < 0 || confidenceBasisPoints > 10_000) {
			throw new IllegalArgumentException("신뢰도는 0~10000 이다: " + confidenceBasisPoints);
		}
	}

	/**
	 * 분류 신뢰도를 {@code DECIMAL(5,4)} 자리수로 노출한다.
	 *
	 * <p>내부는 정수 basis point 다. 계산에는 {@link BigDecimal} 을 쓰지 않는다.
	 */
	public BigDecimal confidence() {
		return BigDecimal.valueOf(confidenceBasisPoints, 4);
	}
}
