package com.ssafy.apseogage.simulation.ai.toolgateway.domain;

import java.util.Map;
import java.util.Optional;

/**
 * 조회 전용 Tool. <b>쓰기 Tool 인터페이스는 존재하지 않는다</b> (FR-AI-020).
 *
 * <p>구현체가 상태를 바꾸지 않는다는 것을 타입으로 표현할 방법은 없다. 그래서 대신
 * 이 인터페이스만 두고, 쓰기 작업을 담을 자리를 아예 만들지 않는다. 상태를 바꾸고 싶으면
 * 새 인터페이스와 {@link ToolCode} 항목을 추가해야 하고, 그건 리뷰를 거친다.
 *
 * <p>구현체는 <b>{@link AiRequestContext} 의 범위 안에서만</b> 조회한다.
 * {@code params} 에는 범위 정보가 없다 — 예약 이름은 이미 걷어냈다.
 */
public interface ReadOnlyTool {

	/** 이 구현이 담당하는 Tool. {@code ToolRegistry} 가 이 값으로 찾는다. */
	ToolCode code();

	/**
	 * 조회한다.
	 *
	 * <p>반환값은 <b>Safe Context</b> 여야 한다 — 집계·마스킹된 최소 필드만 담는다
	 * (NFR-034). 원문 계좌번호·인증정보·타 사업장 데이터를 담지 않는다.
	 *
	 * <p>결과가 없으면 예외를 던지지 않고 빈 Map 을 돌려준다. 0건은 오류가 아니다 —
	 * 게이트가 {@link CapabilityReason#NO_DATA_AVAILABLE} 경고로 바꾼다.
	 *
	 * @throws RuntimeException 조회 실패. 게이트가 잡아 {@link ToolOutcome#FAILED} 로 격리한다
	 */
	Map<String, Object> read(AiRequestContext context, Map<String, String> params);

	/**
	 * 조회는 됐지만 함께 알려야 할 사유가 있는가 — <b>결과를 보고서야 아는 것</b>만.
	 *
	 * <p>{@code CapabilityGate.degradedReason} 과 나눠 두는 이유: 그쪽은 요청 문맥의
	 * {@link CapabilityStatus} 로 판정하므로 <b>조회 전에</b> 알 수 있는 것만 다룬다.
	 * 외부 상권 자료가 몇 분기 전 것인지는 조회해 봐야 알고, 그래서 Tool 이 판정한다
	 * (Spec {@code 2026-09-16-commercial-area-external-source} §핵심 설계 7).
	 *
	 * <p>{@code ToolExecutor} 가 성공한 결과에 대해서만 부른다. 여기서 사유를 돌려줘도
	 * <b>결과는 성공</b>이다 — 경고는 답변과 함께 나가지 사용자를 막지 않는다.
	 *
	 * @param payload {@link #read} 가 방금 돌려준 결과
	 * @return 함께 보낼 경고 사유. 없으면 {@link Optional#empty()}
	 */
	default Optional<CapabilityReason> warningFor(Map<String, Object> payload) {
		return Optional.empty();
	}
}
