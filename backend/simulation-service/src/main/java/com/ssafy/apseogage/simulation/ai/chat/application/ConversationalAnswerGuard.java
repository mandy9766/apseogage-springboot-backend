package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 대화 답변이 넘지 말아야 할 선을 지킨다 ({@code S15P21A308-453}).
 *
 * <p><b>데이터 답변과 판정 방향이 반대다.</b> 저쪽은 "문장의 숫자가 확정 수치와
 * 다르면 폐기" 이고, 여기는 <b>"숫자가 하나라도 있으면 폐기"</b> 다. 대화 답변은
 * 아무것도 조회하지 않았으므로 문장에 나타난 금액·비율·날짜는 전부 지어낸 것이다.
 *
 * <p>이것이 {@code SMALL_TALK}·{@code CAPABILITY} 를 허용할 수 있는 근거다. 숫자를
 * 쓸 수 없으면 금융 판단을 할 수 없고, 그러면 AI 경계를 넘을 수 없다 (CLAUDE.md §7).
 *
 * <p><b>{@code ai/summary} 에 두지 않는 이유.</b> 그 패키지는 financial-service 와
 * 바이트 단위로 복제되고 {@code validate-ai-contract-parity} 가 강제한다. 챗봇에만
 * 필요한 판정을 그쪽에 넣으면 쓰지도 않는 코드가 복제된다. {@link FigureExtractor}
 * 는 <b>읽기만</b> 하므로 복제 정합이 깨지지 않는다.
 */
@Component
public class ConversationalAnswerGuard {

	/**
	 * 아라비아 숫자.
	 *
	 * <p><b>{@link FigureExtractor} 만으로는 부족하다.</b> 그쪽은 데이터 답변용이라
	 * 단위가 붙은 금액과 온전한 날짜를 잡는다 — "2026년 8월" 같은 연월은 통과한다.
	 * 대화 답변에는 숫자가 있을 이유가 아예 없으므로 자릿수 자체를 막는 것이
	 * 정확하고 단순하다.
	 */
	private static final Pattern DIGIT = Pattern.compile("[0-9]");

	/**
	 * 수치 없이도 할 수 있는 <b>판단</b>.
	 *
	 * <p>숫자를 막아도 "지금 안전하세요" 는 쓸 수 있다. 그것이 금액 근거 없는 금융
	 * 판단이고, 분류 오류가 났을 때 나올 수 있는 가장 나쁜 문장이다 — 사장님은
	 * 그 말을 믿고 자금을 준비하지 않는다.
	 *
	 * <p><b>어간만 보면 지표 이름에 걸린다.</b> "안전마진" 은 판단이 아니라 수치의
	 * 이름인데, 능력 안내가 그 이름을 말해야 한다. 그래서 서술어 어미가 이어질
	 * 때만 판단으로 본다 — "안전하다"·"안전해요"·"안전합니다"·"안전한 편" 은 잡고
	 * "안전마진" 은 통과시킨다.
	 */
	private static final Pattern VERDICT = Pattern.compile(
			"(안전|위험|건전|튼튼|양호|부족|불안)(하|해|합|한 )"
					+ "|괜찮|모자라|여유(가 있|롭)|나쁘|좋습니다|좋아요");

	private final FigureExtractor extractor;

	public ConversationalAnswerGuard(FigureExtractor extractor) {
		this.extractor = extractor;
	}

	/**
	 * 통과 여부.
	 *
	 * @return 숫자·날짜·판단이 없으면 {@code true}
	 */
	public boolean passes(GeneratedSummary draft) {
		List<String> sentences = draft.allSentences();

		// 자릿수를 먼저 본다. 가장 넓게 잡고 가장 싸다.
		if (sentences.stream().anyMatch(s -> s != null && DIGIT.matcher(s).find())) {
			return false;
		}
		// 한글로 쓴 금액("천만원")은 자릿수 검사를 빠져나간다. 추출기가 잡는다.
		if (!extractor.extract(sentences).isEmpty()) {
			return false;
		}
		if (!extractor.extractDates(sentences).isEmpty()) {
			return false;
		}
		return sentences.stream().noneMatch(s -> s != null && VERDICT.matcher(s).find());
	}
}
