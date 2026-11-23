package com.ssafy.apseogage.simulation.ai.summary.domain;

import java.util.List;
import java.util.Objects;

/**
 * AI 가 만든 요약 초안. <b>아직 검증되지 않았다.</b>
 *
 * <p>이 타입이 {@code SummaryStatus} 를 갖지 않는 것은 의도다 — AI 가 스스로 자기
 * 응답을 "검증됨"으로 표시할 수 없어야 한다. 판정은 {@code SummaryVerifier} 가 한다.
 *
 * <p>{@code limitations} 는 AI 가 쓴 해석 한계 문구다. 숫자를 포함하면 그 숫자도
 * 검증 대상이다 — 한계 문구에 슬쩍 들어간 숫자가 검증을 비켜가면 안 된다.
 *
 * @param headline          한 줄 요약
 * @param body              상황 설명 문단
 * @param limitations       해석 한계 문구
 * @param followUpQueries   이어 물을 만한 질문. 챗봇만 쓴다
 */
public record GeneratedSummary(
		String headline,
		List<String> body,
		List<String> limitations,
		List<String> followUpQueries) {

	public GeneratedSummary {
		body = List.copyOf(Objects.requireNonNullElse(body, List.of()));
		limitations = List.copyOf(Objects.requireNonNullElse(limitations, List.of()));
		followUpQueries = sanitize(followUpQueries);
	}

	/** 후속 질문이 없는 초안. 진단 요약({@code AI-15})은 이 형태를 쓴다. */
	public GeneratedSummary(String headline, List<String> body, List<String> limitations) {
		this(headline, body, limitations, List.of());
	}

	/**
	 * 후속 질문에서 <b>숫자가 든 것을 버린다.</b>
	 *
	 * <p>후속 질문은 {@link #allSentences()} 에 넣지 않는다 — 진단 요약은 이 값을
	 * 표시하지 않으므로, 검증 대상에 넣으면 화면에 없는 문장 때문에 정상 요약이 폐기된다.
	 *
	 * <p>그런데 챗봇은 이 값을 표시한다. 검증하지 않으면서 표시하면 근거 없는 숫자가
	 * 사용자에게 나간다. 그래서 <b>숫자가 있는 질문 자체를 버린다</b> — 질문에 숫자가
	 * 필요할 이유가 없고, 버려도 답변은 성립한다 (CLAUDE.md §7).
	 */
	private static List<String> sanitize(List<String> followUpQueries) {
		if (followUpQueries == null) {
			return List.of();
		}
		return followUpQueries.stream()
				.filter(q -> q != null && !q.isBlank())
				.filter(q -> q.chars().noneMatch(Character::isDigit))
				.map(String::trim)
				.toList();
	}

	/**
	 * 생성이 사실상 실패했는지.
	 *
	 * <p>예외 없이 빈 문장이 돌아오는 경우가 있다 — LLM 이 안전 필터로 응답을 비우거나,
	 * 구조화 출력이 빈 문자열로 채워질 때다. 이걸 통과시키면 빈 요약이 {@code VERIFIED} 로
	 * 나간다.
	 */
	public boolean isBlank() {
		return (headline == null || headline.isBlank()) && body.stream().allMatch(s -> s == null || s.isBlank());
	}

	/** 검증 대상 문장 전체. 한계 문구까지 포함한다. 후속 질문은 넣지 않는다. */
	public List<String> allSentences() {
		return java.util.stream.Stream.of(
						headline == null ? java.util.stream.Stream.<String>empty() : java.util.stream.Stream.of(headline),
						body.stream(),
						limitations.stream())
				.flatMap(s -> s)
				.filter(s -> s != null && !s.isBlank())
				.toList();
	}
}
