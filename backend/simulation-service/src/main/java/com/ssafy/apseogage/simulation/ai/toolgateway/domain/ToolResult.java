package com.ssafy.apseogage.simulation.ai.toolgateway.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tool 하나의 실행 결과.
 *
 * <p>{@code payload} 는 <b>Safe Context 만</b> 담는다 — 이미 집계·마스킹된 값이다
 * (FR-AI-019, NFR-034). 원문 계좌번호·인증정보는 여기 들어오지 않는다.
 *
 * <p>{@code basis} 를 결과마다 붙이는 이유는 추적성이다. 답변의 숫자가 어느 Twin 버전
 * 기준인지 결과 자체에 남아 있어야 사후에 대조할 수 있다 (FR-AI-014).
 *
 * @param toolCode      실행한 Tool
 * @param capability    공개 기능 코드. 화면·경고에 쓰는 값이다
 * @param outcome       결과 종류
 * @param payload       조회 결과. 성공이 아니면 비어 있다
 * @param warning       비치명 경고. 없으면 {@code null}
 * @param basis         조회에 사용한 기준 버전
 * @param elapsedMillis 소요 시간 (FR-AI-015 단계별 지연 추적)
 */
public record ToolResult(
		ToolCode toolCode,
		CapabilityCode capability,
		ToolOutcome outcome,
		Map<String, Object> payload,
		Warning warning,
		ToolBasis basis,
		long elapsedMillis) {

	public ToolResult {
		// Map.copyOf 를 쓰지 않는다 — null 값을 거부한다.
		// 조회 결과의 null 은 결함이 아니라 의미다: firstCashGapAt 이 null 이면
		// "자금 부족이 발생하지 않는다"는 뜻이고, 그건 가장 좋은 결과다 (FR-SIM-009).
		// 키를 빼버리면 "값이 없음"과 "조회하지 않음"을 구분할 수 없다.
		payload = payload == null
				? Map.of()
				: Collections.unmodifiableMap(new LinkedHashMap<>(payload));
	}

	public static ToolResult succeeded(ToolCode toolCode, Map<String, Object> payload,
			ToolBasis basis, long elapsedMillis) {
		return new ToolResult(toolCode, toolCode.capability(), ToolOutcome.SUCCEEDED,
				payload, null, basis, elapsedMillis);
	}

	/** 조회는 됐지만 자료가 오래됐거나 일부만 가능한 경우. 결과와 경고를 함께 준다. */
	public static ToolResult succeededWithWarning(ToolCode toolCode, Map<String, Object> payload,
			ToolBasis basis, long elapsedMillis, Warning warning) {
		return new ToolResult(toolCode, toolCode.capability(), ToolOutcome.SUCCEEDED,
				payload, warning, basis, elapsedMillis);
	}

	public static ToolResult unavailable(ToolCode toolCode, CapabilityReason reason,
			ToolBasis basis) {
		return new ToolResult(toolCode, toolCode.capability(), ToolOutcome.UNAVAILABLE,
				Map.of(), new Warning(reason, toolCode.capability(), false), basis, 0L);
	}

	public static ToolResult failed(ToolCode toolCode, CapabilityReason reason,
			ToolBasis basis, long elapsedMillis) {
		return new ToolResult(toolCode, toolCode.capability(), ToolOutcome.FAILED,
				Map.of(), new Warning(reason, toolCode.capability(), true), basis, elapsedMillis);
	}

	public boolean usable() {
		return outcome == ToolOutcome.SUCCEEDED;
	}

	/**
	 * 사용자에게 표시할 비치명 경고 (AI-12 {@code warnings[]}).
	 *
	 * <p>문구를 여기 넣지 않는다 — 코드만 넘기고 표현은 화면이 정한다.
	 * 문구를 서버가 만들면 다국어·톤 변경 때마다 배포해야 한다.
	 *
	 * @param code       비가용·경고 사유
	 * @param capability 영향받은 공개 기능. 답변 전체에 걸리면 {@code null}
	 * @param retryable  같은 질문을 다시 보내 시도할 수 있는지
	 */
	public record Warning(CapabilityReason code, CapabilityCode capability, boolean retryable) {
	}
}
