package com.ssafy.apseogage.simulation.ai.explanation.presentation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ResultExplanation;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryStatus;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * {@code AI-06} 응답 본문.
 *
 * <p>도메인 타입을 그대로 직렬화하지 않는다. 도메인은 조립에 편한 모양이고 응답은
 * 계약이 정한 모양이다 — 도메인을 고칠 때 프런트가 같이 깨지면 안 된다.
 *
 * <p>{@code why}·{@code basis}·{@code verification} 은 <b>어떤 상태에서도</b> 채워진다.
 * Engine 값이라 AI 장애와 무관하게 동작해야 한다 ({@code FR-AI-013}).
 *
 * @param resultId          결과 공개 ID
 * @param explanationStatus 교차검증 결과
 * @param when              언제 문제가 생기는가. 폐기·미제공이면 {@code null}
 * @param howMuch           얼마가 부족한가. 폐기·미제공이면 {@code null}
 * @param why               원인 기여도. <b>Engine 값</b>
 * @param whatIf            무엇을 바꾸면 해결되는가. 근거가 없으면 {@code null}
 * @param basis             버전·기준 시각·가정
 * @param verification      교차검증 통계
 * @param limitations       해석 한계 문구
 * @param notice            비어 있는 이유. 없으면 {@code null}
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ResultExplanationResponse(
		String resultId,
		SummaryStatus explanationStatus,
		String when,
		String howMuch,
		List<Cause> why,
		String whatIf,
		Basis basis,
		Verification verification,
		List<String> limitations,
		String notice) {

	/**
	 * 원인 하나.
	 *
	 * @param cardId 원인 카드의 <b>공개 ID</b>. 가정에서 온 원인이면 {@code null}
	 * @param share  기여 비율 {@code 0.0 ~ 1.0}
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Cause(String cardId, String label, long impactAmount, BigDecimal share) {
	}

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Basis(
			long twinVersion,
			Long scenarioVersion,
			String engineVersion,
			OffsetDateTime dataSyncedAt,
			List<String> assumptions) {
	}

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Verification(int checkedFigures, int mismatchCount) {
	}

	/** 도메인 결과를 계약 모양으로 옮긴다. */
	public static ResultExplanationResponse from(ResultExplanation explanation) {
		return new ResultExplanationResponse(
				explanation.resultPublicId(),
				explanation.status(),
				explanation.when(),
				explanation.howMuch(),
				explanation.why().stream()
						.map(c -> new Cause(c.cardPublicId(), c.label(),
								c.impactAmount(), c.share()))
						.toList(),
				explanation.whatIf(),
				new Basis(
						explanation.basis().twinVersion(),
						explanation.basis().scenarioVersion(),
						explanation.basis().engineVersion(),
						explanation.basis().dataSyncedAt(),
						explanation.basis().assumptions()),
				// 어긋난 지표 코드는 내보내지 않는다 — 내부 지표 체계가 드러난다.
				new Verification(
						explanation.verification().checkedFigures(),
						explanation.verification().mismatchCount()),
				explanation.limitations(),
				explanation.notice());
	}
}
