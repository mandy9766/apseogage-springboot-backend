package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.chat.domain.ChatIntent;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.util.List;
import java.util.Objects;

/**
 * {@code AI-I01} — 질문에 필요한 Tool 을 AI 에게 <b>제안받는다</b>.
 *
 * <p><b>제안일 뿐이다.</b> 반환된 Tool 은 Registry → OwnershipGuard → Validator →
 * BasisGuard → CapabilityGate 를 거쳐 검증·거절된다. LLM 은 Tool 을 <i>선택</i>할 수
 * 있으나 <i>실행 권한</i>을 갖지 않는다 (CLAUDE.md §7).
 *
 * <p>인터페이스로 끊어 두는 이유는 오케스트레이션 전체를 LLM 없이 테스트하기
 * 위해서다 — 재생성 루프·예산·폐기 판정은 실제 LLM 없이도 검증할 수 있어야 한다.
 */
public interface AnswerPlanner {

	/**
	 * 어떤 Tool 이 필요한지 제안받는다.
	 *
	 * @param question      사용자 질문과 맥락. <b>맥락은 여기에만 넘긴다</b> (Spec 설계 8)
	 * @param availableTools 호출 가능한 Tool. <b>Allowlist 정본은 Backend 다</b> —
	 *                       AI Service 는 Tool 목록을 갖지 않는다
	 * @return 제안. 실패는 예외다
	 * @throws PlanningException 장애·타임아웃·형식 오류
	 */
	Plan plan(ChatQuestion question, List<ToolCode> availableTools);

	/**
	 * Tool 계획.
	 *
	 * @param toolCalls               제안된 호출. 서버가 이미 3개로 잘랐다
	 * @param answerableWithoutTools  Tool 없이 답할 수 있다고 AI 가 판단했는지.
	 *                                <b>분기는 {@code intent} 로 한다</b> — 이 값은
	 *                                "조회가 필요 없다" 만 말하고 무엇으로 답해야
	 *                                하는지는 말하지 않는다 ({@code S15P21A308-453})
	 * @param intent                  답변의 종류. {@code null} 이면 {@code DATA} 다
	 */
	record Plan(
			List<ToolCallRequest> toolCalls,
			boolean answerableWithoutTools,
			ChatIntent intent) {

		public Plan {
			toolCalls = List.copyOf(Objects.requireNonNullElse(toolCalls, List.of()));
			intent = Objects.requireNonNullElse(intent, ChatIntent.DATA);
		}

		/** 서비스 범위를 벗어난 질문인지. 호출자가 {@code 422} 로 바꾼다. */
		public boolean outOfScope() {
			return intent == ChatIntent.OUT_OF_SCOPE;
		}
	}

	/** 계획 수립 실패. 호출자가 {@code UNAVAILABLE} 로 바꾼다. */
	class PlanningException extends RuntimeException {

		public PlanningException(String message) {
			super(message);
		}

		public PlanningException(String message, Throwable cause) {
			super(message, cause);
		}
	}
}
