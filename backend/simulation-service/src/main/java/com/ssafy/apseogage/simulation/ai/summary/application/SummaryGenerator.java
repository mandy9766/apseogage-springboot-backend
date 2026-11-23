package com.ssafy.apseogage.simulation.ai.summary.application;

import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.simulation.ai.summary.domain.SafeContext;

/**
 * AI Service 에 요약 문장 생성을 요청한다.
 *
 * <p><b>인터페이스로 끊어 둔 이유.</b> AI Service 를 부를 계약이 명세에 없다 —
 * {@code docs/api-spec/**} 에 {@code /internal} 경로가 0건이고, 그게
 * {@code docs/open-questions.md} 의 {@code OQ-012} 다. 구현체 없이도 검증 로직 전체를
 * 실제로 테스트할 수 있게 하려고 경계를 여기 둔다.
 *
 * <p>{@code S15P21A308-340} 의 {@code StoreFinancialReadTool} 과 같은 방식이다.
 *
 * <h2>구현체가 지켜야 할 것</h2>
 *
 * <ul>
 *   <li><b>{@link SafeContext} 밖의 것을 LLM 에 보내지 않는다</b> (NFR-034, FR-AI-019).
 *       원문 거래·계좌번호·거래 상대방 실명은 이 타입에 담을 자리조차 없다
 *   <li><b>숫자를 어림하지 말라고 지시한다.</b> "약 124만원" 같은 표기는 교차검증에서
 *       폐기된다 (Spec E3). 오탐을 줄이는 실제 해법은 프롬프트다
 *   <li><b>예측값을 요청하지 않는다.</b> 향후 전망은 {@code TWIN-05}·{@code SIM-*} 영역이다.
 *       예측 숫자는 확정 수치에 없으므로 교차검증이 자동으로 잡지만, 애초에 만들지 않는 편이 낫다
 *   <li><b>프롬프트와 응답 본문을 로그에 남기지 않는다</b> (AI-15 명세 §6)
 * </ul>
 *
 * <h2>실패 처리</h2>
 *
 * 예외를 던지거나 {@link GeneratedSummary#isBlank()} 인 값을 돌려주면 호출자가
 * {@code UNAVAILABLE} 로 처리한다. <b>실패를 감추려고 빈 문장을 정상처럼 돌려주지 않는다.</b>
 */
public interface SummaryGenerator {

	/**
	 * 요약 문장을 만든다.
	 *
	 * @param context LLM 에 전달할 유일한 입력
	 * @return 검증되지 않은 요약 초안
	 * @throws SummaryGenerationException 생성 실패 (장애·타임아웃·형식 오류)
	 */
	GeneratedSummary generate(SafeContext context);
}
