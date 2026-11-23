package com.ssafy.apseogage.financial.ai.summary.domain;

import com.ssafy.apseogage.financial.ai.summary.application.VerificationResult;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

/**
 * AI-15 응답 본문.
 *
 * <p>{@code headline} · {@code body} 는 {@link SummaryStatus#VERIFIED} 일 때만 채워진다.
 * {@code metrics} · {@code basis} · {@code coverage} 는 <b>어떤 상태에서도 채워진다</b> —
 * 수치·차트·탭 이동은 AI 장애와 무관하게 동작해야 한다 (FR-AI-013).
 *
 * @param month        요약 대상 월
 * @param status       교차검증 결과
 * @param headline     한 줄 요약. 폐기·미제공 시 null
 * @param body         상황 설명 문단. 폐기·미제공 시 null
 * @param metrics      요약이 인용할 수 있는 확정 수치. 항상 Tool payload 에서만 나온다
 * @param basis        근거 기준 (Twin 버전·기준 시각)
 * @param coverage     요약이 다루지 못한 범위
 * @param limitations  해석 한계. 폐기 시 비운다 — 폐기된 문장의 한계 문구는 근거가 없다
 * @param notice       폐기·미제공 안내. 정상이면 null
 * @param verification 교차검증 결과 수치
 */
public record DiagnosticsSummary(
		YearMonth month,
		SummaryStatus status,
		String headline,
		List<String> body,
		List<SummaryMetric> metrics,
		Basis basis,
		Coverage coverage,
		List<String> limitations,
		String notice,
		VerificationResult verification) {

	public DiagnosticsSummary {
		Objects.requireNonNull(month, "month");
		Objects.requireNonNull(status, "status");
		metrics = List.copyOf(Objects.requireNonNullElse(metrics, List.of()));
		limitations = List.copyOf(Objects.requireNonNullElse(limitations, List.of()));
	}

	/**
	 * 근거 기준 (FR-AI-014).
	 *
	 * @param twinVersion     사용한 Twin 버전 번호. financial 은 {@code version_no} 다
	 * @param asOf            데이터 기준 시각. KST offset
	 * @param sourceSyncedAt  원자료 마지막 동기화 시각
	 * @param stale           최신 Twin 보다 오래됐는지
	 */
	public record Basis(long twinVersion, OffsetDateTime asOf, OffsetDateTime sourceSyncedAt, boolean stale) {
	}

	/**
	 * 요약이 다루지 못한 범위 (Spec 설계 5).
	 *
	 * <p>0이어도 반환한다. 감추면 요약이 거짓이 된다 — 미분류 거래 40건이 있는데
	 * "순현금흐름 +50만원"만 보여주면 사용자는 그 수치를 완전한 것으로 믿는다.
	 */
	public record Coverage(int unclassifiedTransactionCount, int unmatchedSettlementCount) {
	}
}
