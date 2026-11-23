package com.ssafy.apseogage.financial.ai.summary.presentation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.financial.ai.summary.domain.DiagnosticsSummary;
import com.ssafy.apseogage.financial.ai.summary.domain.MetricUnit;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * {@code AI-15} 응답 본문.
 *
 * <p>도메인 타입을 그대로 직렬화하지 않는다. 도메인은 계산에 편한 모양이고
 * 응답은 계약이 정한 모양이다 — 도메인을 리팩터링할 때 계약이 따라 바뀌면 안 된다.
 *
 * <p>{@code headline}·{@code body} 는 {@link SummaryStatus#VERIFIED} 일 때만 채워진다.
 * {@code metrics}·{@code basis}·{@code coverage} 는 <b>어떤 상태에서도</b> 채워진다 —
 * 수치·차트·탭 이동은 AI 장애와 무관하게 동작해야 한다 (FR-AI-013).
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record DiagnosticsSummaryResponse(
		String month,
		SummaryStatus summaryStatus,
		String headline,
		List<String> body,
		List<Metric> metrics,
		Basis basis,
		Coverage coverage,
		List<String> limitations,
		String notice,
		Verification verification) {

	/**
	 * 요약이 인용한 확정 수치.
	 *
	 * <p>프런트는 이 값·단위만 렌더링하고 <b>본문에서 숫자를 다시 파싱하지 않는다</b>
	 * (AI-15 명세 §5). 그래야 표시값과 검증된 값이 같다.
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Metric(
			String code, String label, BigDecimal value, MetricUnit unit, Period period) {
	}

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Period(LocalDate from, LocalDate to) {
	}

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Basis(
			long twinVersion, OffsetDateTime asOf, OffsetDateTime sourceSyncedAt, boolean stale) {
	}

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Coverage(int unclassifiedTransactionCount, int unmatchedSettlementCount) {
	}

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Verification(int checkedFigures, int mismatchCount) {
	}

	/** 도메인 결과를 계약 모양으로 옮긴다. */
	public static DiagnosticsSummaryResponse from(DiagnosticsSummary s) {
		return new DiagnosticsSummaryResponse(
				s.month().toString(),
				s.status(),
				s.headline(),
				// 폐기·미제공이면 null 이다. 빈 배열이 아니다 —
				// 빈 배열은 "요약했는데 할 말이 없다"로 읽힌다.
				s.body(),
				s.metrics().stream()
						.map(m -> new Metric(m.code(), m.label(), m.value(), m.unit(),
								new Period(m.from(), m.to())))
						.toList(),
				new Basis(s.basis().twinVersion(), s.basis().asOf(),
						s.basis().sourceSyncedAt(), s.basis().stale()),
				new Coverage(s.coverage().unclassifiedTransactionCount(),
						s.coverage().unmatchedSettlementCount()),
				s.limitations(),
				s.notice(),
				// 어긋난 지표 코드는 응답에 넣지 않는다. 개수만 알린다 —
				// 코드를 노출하면 AI 가 무엇을 틀렸는지가 사용자 화면에 드러난다.
				new Verification(s.verification().checkedFigures(),
						s.verification().mismatchCount()));
	}
}
