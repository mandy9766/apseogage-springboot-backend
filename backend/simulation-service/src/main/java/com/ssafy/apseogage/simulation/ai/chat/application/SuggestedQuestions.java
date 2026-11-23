package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.chat.domain.QueryCapability;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * 화면에 노출할 추천 질문 ({@code AI-14} {@code suggestedQuestions}).
 *
 * <p><b>LLM 을 부르지 않는다.</b> 챗봇 진입 화면이 문장 생성에 20초를 기다릴 이유가 없고,
 * 추천 질문은 창의성이 필요한 대상이 아니다 — 지금 조회할 수 있는 것을 사용자 말로
 * 바꿔 주면 된다. AI Service 장애가 진입을 막지 않는 부수 효과도 있다.
 *
 * <p><b>{@code AVAILABLE} 인 기능만으로 만든다</b> ({@code AI-14} §5). 쓸 수 없는 기능을
 * 유도하는 질문을 보여 주면 사용자가 그것을 눌렀을 때 "답할 수 없습니다" 가 돌아온다 —
 * 화면이 스스로 실패를 유도하는 셈이다.
 *
 * <p><b>그것만으로는 부족했다</b> ({@code S15P21A308-455}). 기능이 가용해도 질문이
 * "지난달 대비 재료비가 얼마나 늘었어?" 처럼 상대 표현이면 두 가지가 나빴다 —
 * 그 달에 자료가 있는지 모르는 채로 권했고, "지난달" 이 어느 달인지 모호해 모델이
 * 엉뚱한 달로 조회했다. 이제 <b>실적이 닫힌 달</b>을 명시한다.
 *
 * <p><b>항목별 유무까지는 알 수 없다.</b> 재료비가 실제로 채워져 있는지는
 * {@code FIN-I04} 가 알려 주지 않는다 — 기준 버전과 시각만 준다. 그것까지 보려면
 * Financial 쪽 계약을 넓혀야 하므로 지금은 달을 맞추는 데까지만 한다.
 */
public final class SuggestedQuestions {

	/** 계약이 상한을 정하지 않았다. 진입 화면에 4개를 넘기면 고르는 것이 일이 된다. */
	private static final int MAX = 4;

	private SuggestedQuestions() {
	}

	/**
	 * 가용한 기능 조합으로 질문을 만든다.
	 *
	 * <p>계획 질문을 먼저 둔다 — 계획을 지정해 들어온 사용자는 그 계획을 물으러 온 것이다.
	 *
	 * @param asOf         Twin 의 데이터 기준 시각. 여기서 실적이 닫힌 달을 뽑는다
	 * @param scenarioName 기준 계획 이름. 없으면 {@code null}
	 */
	public static List<String> of(
			List<QueryCapability> capabilities, OffsetDateTime asOf, String scenarioName) {

		List<String> out = new ArrayList<>(MAX);

		if (usable(capabilities, CapabilityCode.PLAN_RESULT_READ)) {
			out.addAll(ChatPhrases.planQuestions(scenarioName));
		}
		if (usable(capabilities, CapabilityCode.STORE_FINANCIAL_READ)) {
			out.addAll(ChatPhrases.storeQuestions(lastClosedMonth(asOf)));
		}
		if (usable(capabilities, CapabilityCode.COMMERCIAL_AREA_READ)) {
			// 상권 인사이트 질문이 계획·가게 질문에 밀려 잘리지 않게 한 칸을 남긴다
			// (Spec 2026-09-27-chat-agent-and-area-insights — 첫 화면에 순위·추세·2호점 중 하나 이상).
			List<String> head = out.size() > MAX - 1 ? new ArrayList<>(out.subList(0, MAX - 1)) : out;
			head.addAll(ChatPhrases.AREA_QUESTIONS);
			out = head;
		}

		return List.copyOf(out.size() > MAX ? out.subList(0, MAX) : out);
	}

	/**
	 * 실적이 닫힌 마지막 달.
	 *
	 * <p>기준 시각이 속한 달은 <b>아직 진행 중</b>이라 확정 실적이 없다. 그 달을 권하면
	 * 사용자가 눌렀을 때 "자료가 없습니다" 가 돌아온다 — 화면이 스스로 실패를 유도한다.
	 *
	 * <p>기준 시각이 없으면(포트 구현이 주지 않으면) 서버 날짜를 쓴다. 추천 질문은
	 * 보조 정보라 여기서 실패할 이유가 없다.
	 */
	private static YearMonth lastClosedMonth(OffsetDateTime asOf) {
		YearMonth base = asOf == null ? YearMonth.now() : YearMonth.from(asOf);
		return base.minusMonths(1);
	}

	private static boolean usable(List<QueryCapability> capabilities, CapabilityCode code) {
		return capabilities.stream().anyMatch(c -> c.code() == code && c.usable());
	}
}
