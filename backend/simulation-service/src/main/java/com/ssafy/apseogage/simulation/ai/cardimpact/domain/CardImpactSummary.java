package com.ssafy.apseogage.simulation.ai.cardimpact.domain;

import com.ssafy.apseogage.simulation.ai.summary.application.VerificationResult;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryStatus;
import java.util.List;
import java.util.Objects;

/**
 * 카드 영향 요약 판정 결과 (`CARD-09`).
 *
 * <p><b>내부는 3상태를 유지한다.</b> 공개 응답의 {@code status} 는
 * {@code AVAILABLE}/{@code UNAVAILABLE} 둘뿐이지만, 여기서 미리 합치면
 * {@code DISCARDED}(숫자가 어긋나 버렸다)와 {@code UNAVAILABLE}(AI 를 쓸 수 없었다)의
 * 구분이 로그에서도 사라진다. 두 경우는 원인이 다르고, 요청 ID 로 단계별 상태를
 * 추적하라는 것이 {@code FR-AI-015} 의 요구다. 축약은 응답 변환에서만 한다.
 *
 * @param status       내부 판정. 응답으로 나갈 때만 2상태로 줄인다
 * @param summary      요약 문장. {@code VERIFIED} 가 아니면 {@code null}
 * @param limitations  해석 한계 문구. 폐기된 문장의 한계 문구는 근거가 없어 함께 버린다
 * @param verification 교차검증 통계. 어긋난 <b>값</b>은 담기지 않는다
 */
public record CardImpactSummary(
	SummaryStatus status,
	String summary,
	List<String> limitations,
	VerificationResult verification) {

	public CardImpactSummary {
		Objects.requireNonNull(status, "status");
		limitations = List.copyOf(Objects.requireNonNullElse(limitations, List.<String>of()));
		Objects.requireNonNull(verification, "verification");
	}

	/** 문장을 보여줄 수 있는가. 공개 계약의 {@code AVAILABLE} 이 이것이다. */
	public boolean available() {
		return status == SummaryStatus.VERIFIED;
	}

	/** 숫자가 어긋나거나 안내 기준에 맞지 않아 버렸다. */
	public static CardImpactSummary discarded(VerificationResult verification) {
		return new CardImpactSummary(SummaryStatus.DISCARDED, null, List.of(), verification);
	}

	/** AI 를 쓸 수 없었다. 장애·타임아웃·빈 응답·미연동. */
	public static CardImpactSummary unavailable() {
		return new CardImpactSummary(
			SummaryStatus.UNAVAILABLE, null, List.of(), new VerificationResult(0, 0, List.of()));
	}

	/** 문장의 모든 숫자가 입력값과 일치한다. */
	public static CardImpactSummary verified(
		String summary, List<String> limitations, VerificationResult verification) {
		return new CardImpactSummary(SummaryStatus.VERIFIED, summary, limitations, verification);
	}
}
