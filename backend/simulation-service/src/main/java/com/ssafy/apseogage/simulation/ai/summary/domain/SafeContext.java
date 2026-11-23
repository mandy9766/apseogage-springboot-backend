package com.ssafy.apseogage.simulation.ai.summary.domain;

import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

/**
 * 외부 LLM 에 전달하는 유일한 입력 (NFR-034, FR-AI-019).
 *
 * <p><b>여기에 담을 수 없는 것은 LLM 에 갈 수 없다.</b> 원문 거래, 계좌번호, 거래 상대방
 * 실명을 담을 필드를 두지 않는다 — 마스킹을 잊는 실수를 코드로 막는다. 마스킹 함수를
 * 호출하는 방식은 호출을 빠뜨릴 수 있지만, 담을 자리가 없으면 빠뜨릴 수 없다.
 *
 * <p>{@code metrics} 는 {@link SummaryMetric} 목록 그대로다. 즉 LLM 이 보는 숫자와
 * 나중에 대조하는 숫자가 같은 출처다 — 그래서 LLM 이 값을 바꾸면 반드시 잡힌다.
 *
 * @param month             요약 대상 월
 * @param metrics           인용 가능한 확정 수치. 이 밖의 숫자를 쓰면 폐기된다
 * @param unclassifiedCount 미분류 거래 수. 요약이 다루지 못한 범위 (Spec 설계 5)
 * @param unmatchedCount    미대사 정산 수
 * @param dataCoverageDays  데이터가 있는 일수. null 이면 알 수 없음
 * @param confidenceLevel   Twin 신뢰 수준
 * @param mismatched        재생성 요청일 때 앞선 시도에서 어긋난 지표 코드. <b>값은 담지 않는다</b>
 * @param period            한 달 요약인지 최근 1년 요약인지 (OQ-065). 문장 생성 용도가 갈린다
 */
public record SafeContext(
		YearMonth month,
		List<SummaryMetric> metrics,
		int unclassifiedCount,
		int unmatchedCount,
		Integer dataCoverageDays,
		String confidenceLevel,
		List<String> mismatched,
		boolean retry,
		SummaryPeriod period) {

	/** 기존 호출 호환. 기간을 밝히지 않으면 한 달 요약이다. */
	public SafeContext(YearMonth month, List<SummaryMetric> metrics,
			int unclassifiedCount, int unmatchedCount, Integer dataCoverageDays,
			String confidenceLevel, List<String> mismatched, boolean retry) {
		this(month, metrics, unclassifiedCount, unmatchedCount, dataCoverageDays,
				confidenceLevel, mismatched, retry, SummaryPeriod.MONTH);
	}

	/** 기존 호출 호환. 코드 없는 재생성은 retryWith로 명시한다. */
	public SafeContext(YearMonth month, List<SummaryMetric> metrics,
			int unclassifiedCount, int unmatchedCount, Integer dataCoverageDays,
			String confidenceLevel, List<String> mismatched) {
		this(month, metrics, unclassifiedCount, unmatchedCount, dataCoverageDays,
				confidenceLevel, mismatched, mismatched != null && !mismatched.isEmpty());
	}

	public SafeContext {
		Objects.requireNonNull(month, "month");
		metrics = List.copyOf(Objects.requireNonNull(metrics, "metrics"));
		mismatched = List.copyOf(Objects.requireNonNullElse(mismatched, List.of()));
		period = Objects.requireNonNullElse(period, SummaryPeriod.MONTH);
	}

	/** 첫 시도. */
	public SafeContext(
			YearMonth month,
			List<SummaryMetric> metrics,
			int unclassifiedCount,
			int unmatchedCount,
			Integer dataCoverageDays,
			String confidenceLevel) {

		this(month, metrics, unclassifiedCount, unmatchedCount,
				dataCoverageDays, confidenceLevel, List.of());
	}

	/**
	 * 재생성 시도.
	 *
	 * <p>어긋난 <b>지표 코드만</b> 알려 준다. 값을 보내면 모델이 그 값을 문장에 그대로
	 * 박아 통과시키므로, 검증이 "AI 가 맞는지"가 아니라 "AI 가 지시를 따랐는지"를 보는
	 * 것이 된다. 챗봇·결과 설명과 같은 규칙이다.
	 */
	public SafeContext retryWith(List<String> mismatchedCodes) {
		return new SafeContext(month, metrics, unclassifiedCount, unmatchedCount,
				dataCoverageDays, confidenceLevel, mismatchedCodes, true, period);
	}

	public boolean isRetry() {
		return retry;
	}
}
