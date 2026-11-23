package com.ssafy.apseogage.simulation.ai.cardrecommendation.application;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 추천 문장에 <b>정량·기간 표현이 없는지</b> 본다 (`FR-AI-010`, `BR-035`).
 *
 * <p><b>{@code CARD-09} 와 판정이 반대다.</b> 저쪽은 문장의 숫자가 확정 수치 목록과
 * <b>일치</b>하는지 대조했다. 이쪽은 숫자가 <b>있으면 안 된다</b>. 같은 공유 추출기를
 * 쓰되 단언만 뒤집는다 — 뽑힌 것이 하나라도 있으면 폐기다.
 *
 * <p><b>공유 계층을 건드리지 않는다.</b> {@code MetricUnit}·{@code SummaryMetric}·
 * {@code SummaryVerifier} 는 parity 대상이라 financial·simulation 양쪽이 함께 바뀌고
 * 챗봇·결과 설명·진단 요약이 같은 것을 읽는다. 이 가드는 {@code ai/cardrecommendation}
 * 안에만 산다.
 *
 * <h2>검사 대상</h2>
 *
 * <p>{@code title}·{@code reason}·<b>추천별 {@code limitations}</b>·<b>전체
 * {@code limitations}</b> 전부다. 숫자 필드가 없다는 사실이 자유 텍스트의 안전을
 * 보장하지 않는다 — 한계 문구에도 "3개월 안에" 가 섞일 수 있다.
 *
 * <h2>무엇을 잡는가</h2>
 *
 * <table>
 *   <tr><td>아라비아 숫자</td><td>{@code 10%} · {@code 3개월} · {@code 2026-12} · {@code 5만원}</td><td>폐기</td></tr>
 *   <tr><td>한국어 수사 + 단위</td><td>{@code 두 달} · {@code 세 번} · {@code 다섯 배}</td><td>폐기</td></tr>
 *   <tr><td>수량 명사</td><td>{@code 절반} · {@code 두 배} · {@code 십 퍼센트}</td><td>폐기</td></tr>
 *   <tr><td>정도 부사</td><td>{@code 조금} · {@code 크게} · {@code 자주}</td><td>통과</td></tr>
 * </table>
 *
 * <p>경계는 "<b>수를 가리키는가</b>" 다. {@code 크게 늘어날 수 있어요} 는 정성이고
 * {@code 두 배로 늘어날 수 있어요} 는 정량이다.
 *
 * <p><b>이 목록이 완전하다고 주장하지 않는다.</b> 빈틈은 폐기가 아니라 <b>통과</b>로
 * 샌다. 그래서 프롬프트가 애초에 수치를 말하지 말라고 지시하는 것과 응답 스키마에 숫자
 * 필드를 두지 않는 것이 함께 있어야 한다. 이 검사는 마지막 그물이지 유일한 그물이 아니다.
 */
@Component
public class RecommendationTextGuard {

	/** 어긋난 표기의 종류. 값은 담지 않는다 (`NFR-034`). */
	public enum Reason {

		/** 아라비아 숫자를 썼다. */
		DIGIT,

		/** 한국어 수량 표현을 썼다. */
		KOREAN_QUANTITY
	}

	/** 판정 결과. 비어 있으면 통과다. */
	public record Verdict(List<Reason> reasons, int checked) {

		public Verdict {
			reasons = List.copyOf(reasons);
		}

		public boolean passed() {
			return reasons.isEmpty();
		}
	}

	/**
	 * 아라비아 숫자.
	 *
	 * <p>단위를 요구하지 않는다 — {@code CARD-09} 는 확정 수치와 대조해야 해서 단위별
	 * 패턴이 필요했지만, 여기서는 <b>숫자가 보이면 끝</b>이다. 단위를 요구하면
	 * {@code 매출이 2 늘어요} 같은 표기가 빠져나간다.
	 */
	private static final Pattern DIGIT = Pattern.compile("[0-9]");

	/**
	 * 한국어 수사 + 수량 단위.
	 *
	 * <p>공유 추출기가 아라비아 숫자만 잡으므로 여기서 따로 본다. 수사와 단위가
	 * <b>붙어 있을 때만</b> 잡는다 — {@code 한 가지 방법} 의 {@code 한} 이나
	 * {@code 세심하게} 의 {@code 세} 를 수량으로 오인하지 않기 위해서다.
	 */
	private static final Pattern KOREAN_QUANTITY = Pattern.compile(
			"(한|두|세|네|다섯|여섯|일곱|여덟|아홉|열|스무|백|천|만|십|이십|삼십)[ ]*"
					+ "(배|달|개월|번|차례|퍼센트|프로|할|갑절|곱)");

	/** 수사 없이도 수를 가리키는 말. */
	private static final Pattern QUANTITY_NOUN =
			Pattern.compile("(절반|반절|갑절|두배|배가[ ]*되|곱절)");

	/**
	 * 문장 묶음을 검사한다.
	 *
	 * @param texts {@code title}·{@code reason}·추천별·전체 한계 문구 전부
	 */
	public Verdict inspect(List<String> texts) {
		List<Reason> reasons = new ArrayList<>();
		int checked = 0;

		for (String text : texts) {
			if (text == null || text.isBlank()) {
				continue;
			}
			checked++;

			if (DIGIT.matcher(text).find()) {
				reasons.add(Reason.DIGIT);
				continue;
			}
			if (matches(KOREAN_QUANTITY, text) || matches(QUANTITY_NOUN, text)) {
				reasons.add(Reason.KOREAN_QUANTITY);
			}
		}

		return new Verdict(reasons, checked);
	}

	private static boolean matches(Pattern pattern, String text) {
		Matcher matcher = pattern.matcher(text);
		return matcher.find();
	}
}
