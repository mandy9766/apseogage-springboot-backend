package com.ssafy.apseogage.simulation.ai.explanation.application;

import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * AI 가 만든 설명 초안. <b>아직 검증되지 않았다.</b>
 *
 * <p>문단에 이름이 붙어 있는 것이 핵심이다. 내부 계약 {@code AI-I02} 의 기본 응답은
 * {@code body[]} 라는 <b>순서만 있는 배열</b>인데, {@code AI-06} 은 {@code when} ·
 * {@code howMuch} · {@code whatIf} 라는 이름 붙은 세 문장을 요구한다.
 *
 * <p><b>순서로 맞추지 않는 이유.</b> {@code body[0]}=when, {@code body[1]}=howMuch 로
 * 정하면 모델이 문단을 두 개만 주거나 순서를 바꿨을 때 <b>엉뚱한 자리에 들어가는데도
 * 교차검증은 통과한다</b> — 숫자는 맞으니까. "언제"에 금액 설명이, "얼마"에 시점
 * 설명이 들어가도 아무도 잡지 못한다. 조용히 틀리는 종류라 순서 의존을 만들지 않는다.
 *
 * @param when        언제 문제가 생기는가
 * @param howMuch     얼마가 부족한가
 * @param whatIf      무엇을 바꾸면 해결되는가. 근거가 없으면 {@code null}
 * @param limitations 해석 한계 문구
 */
public record GeneratedExplanation(
		String when,
		String howMuch,
		String whatIf,
		List<String> limitations) {

	public GeneratedExplanation {
		limitations = List.copyOf(Objects.requireNonNullElse(limitations, List.of()));
	}

	/**
	 * 생성이 사실상 실패했는지.
	 *
	 * <p>예외 없이 빈 문장이 돌아오는 경우가 있다 — 안전 필터가 응답을 비우거나 구조화
	 * 출력이 빈 문자열로 채워질 때다. 통과시키면 빈 설명이 {@code VERIFIED} 로 나간다.
	 *
	 * <p>{@code whatIf} 는 판단에 넣지 않는다 — 근거가 없어 비는 것이 정상이다.
	 */
	public boolean isBlank() {
		return blank(when) && blank(howMuch);
	}

	/**
	 * 교차검증기에 넣을 형태로 바꾼다.
	 *
	 * <p>{@link GeneratedSummary} 를 <b>문장 담는 그릇으로만</b> 빌려 쓴다. 검증기가
	 * 보는 것은 {@code allSentences()} 뿐이고 headline/body 의 구분은 쓰지 않는다.
	 * 검증기를 결과 설명용으로 따로 만들면 같은 문장을 두 곳이 다르게 판정하게 된다
	 * ({@code FR-AI-010} — 진단 요약·챗봇과 판정이 갈리면 안 된다).
	 *
	 * <p><b>세 문장을 함께 넣는다.</b> 하나라도 어긋나면 셋 다 버려야 하기 때문이다 —
	 * 한 결과에 대한 하나의 설명이므로 폐기 단위도 전체다.
	 */
	public GeneratedSummary toVerifiable() {
		List<String> body = new ArrayList<>(2);
		if (!blank(howMuch)) {
			body.add(howMuch);
		}
		if (!blank(whatIf)) {
			body.add(whatIf);
		}
		return new GeneratedSummary(when, body, limitations);
	}

	private static boolean blank(String s) {
		return s == null || s.isBlank();
	}
}
