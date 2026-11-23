package com.ssafy.apseogage.simulation.ai.toolgateway.application;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SanitizedToolCall;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Tool 호출의 구조화 감사 로그 (FR-AI-015, NFR-024).
 *
 * <p>{@code requestId} 는 {@code RequestIdFilter} 가 MDC 에 넣어둔 값이 로그 패턴으로
 * 따라온다. 그래서 여기서 다시 찍지 않는다 — 중복이면 그 중 하나가 틀릴 수 있다.
 *
 * <p><b>payload 를 남기지 않는다.</b> 조심해서 안 넣는 것이 아니라 <b>로그 포맷에
 * payload 자리가 없다</b> — 값을 아예 읽지 않는다 (FR-AI-019, NFR-034).
 *
 * <p>BE-037-2 의 마스킹({@code redaction.py})이 붙었다고 해서 이 규칙이 풀리지 않는다.
 * 그쪽은 <b>외부 LLM 으로 나가는 자유 텍스트</b>를 지우는 것이고, Tool 조회 결과는
 * 대상이 아니다. 감사 로그에 조회 결과를 옮기면 마스킹을 지나지 않은 값이 그대로 남는다.
 * 이 제약은 임시가 아니라 영구다 — {@code ToolAuditLoggerTest} 가 고정한다.
 *
 * <p>프롬프트 원문과 내부 Chain-of-Thought 도 남기지 않는다 (AI 경계 가이드 §4·§8) —
 * 추적성을 이유로 민감 정보를 저장하지 않는다.
 *
 * <p>남기는 것: 누가(businessId·storeId) · 무엇을(toolCode) · 어느 기준으로(basis) ·
 * 결과가 어땠는지(outcome·warning) · 얼마나 걸렸는지(elapsed) · 버려진 예약 파라미터.
 */
@Component
public class ToolAuditLogger {

	private static final Logger log = LoggerFactory.getLogger(ToolAuditLogger.class);

	/**
	 * LLM 이 범위를 실어 보내려 한 흔적.
	 *
	 * <p>이름만 남기고 값은 남기지 않는다. 신뢰하지 않는 값을 로그로 옮길 이유가 없다.
	 * 이 로그가 늘어나면 프롬프트가 바뀌었거나 모델이 규약을 벗어나고 있다는 신호다.
	 */
	public void reservedParametersDropped(AiRequestContext context, SanitizedToolCall call) {
		if (!call.droppedAny()) {
			return;
		}
		log.warn("ai.tool.scope_override businessId={} storeId={} tool={} dropped={}",
				context.businessId(), context.storeId(), call.toolCode(),
				call.droppedParameters());
	}

	/** Tool 하나의 실행 결과. */
	public void completed(AiRequestContext context, ToolResult result) {
		Object warningCode = result.warning() == null ? "none" : result.warning().code();

		if (result.usable()) {
			log.info("ai.tool.completed businessId={} storeId={} tool={} capability={} "
							+ "outcome={} warning={} twinVersion={} scenarioVersion={} elapsedMs={}",
					context.businessId(), context.storeId(), result.toolCode(),
					result.capability(), result.outcome(), warningCode,
					result.basis().twinVersion(), result.basis().scenarioVersion(),
					result.elapsedMillis());
			return;
		}

		// 실패·비가용은 WARN 이다. 사용자가 답을 못 받은 경로이므로 조회 로그에 묻히면 안 된다.
		log.warn("ai.tool.completed businessId={} storeId={} tool={} capability={} "
						+ "outcome={} warning={} twinVersion={} scenarioVersion={} elapsedMs={}",
				context.businessId(), context.storeId(), result.toolCode(),
				result.capability(), result.outcome(), warningCode,
				result.basis().twinVersion(), result.basis().scenarioVersion(),
				result.elapsedMillis());
	}

	/**
	 * Tool 실행 중 발생한 예외.
	 *
	 * <p>메시지만 남기고 스택은 남기지 않는다. 스택에는 SQL·내부 클래스 경로가 섞이고,
	 * 그게 로그 수집기를 거쳐 밖으로 나갈 수 있다. 원인 추적은 {@code requestId} 로 한다.
	 */
	public void failed(AiRequestContext context, SanitizedToolCall call, Throwable cause) {
		log.warn("ai.tool.failed businessId={} storeId={} tool={} cause={}",
				context.businessId(), context.storeId(), call.toolCode(),
				cause.getClass().getSimpleName());
	}
}
