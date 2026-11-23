package com.ssafy.apseogage.simulation.ai.chat.presentation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.simulation.ai.chat.domain.QueryCapability;
import com.ssafy.apseogage.simulation.ai.chat.domain.QueryContext;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * {@code AI-14} 응답 본문.
 *
 * <p>도메인 record 를 그대로 직렬화하지 않는다. 도메인은 판정에 편한 모양이고 계약은
 * 화면이 읽기 좋은 모양이다 — 도메인을 고칠 때 계약이 따라 흔들리면 프런트가 깨진다.
 *
 * <p><b>내부 식별자를 담을 자리가 없다.</b> {@code scenario_id}·{@code twin_version_id}
 * 같은 PK 는 이 타입에 필드가 없으므로 실수로도 나가지 않는다 (API 공통규약 §5).
 *
 * @param retention              항상 {@code SESSION_ONLY} ({@code BR-044})
 * @param retentionNotice        화면이 질문 <b>전에</b> 표시할 안내
 * @param scenario               기준 계획. 지정하지 않았으면 {@code null}
 * @param basis                  {@code AI-11} 의 {@code expectedBasis} 로 그대로 넘긴다
 * @param capabilities           화면이 노출할 수 있는 기능과 현재 상태
 * @param suggestedQuestions     {@code AVAILABLE} 인 기능만으로 만든 추천 질문
 * @param externalSourcesAvailable 외부 자료 토글을 활성화해도 되는지
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record QueryContextResponse(
		String retention,
		String retentionNotice,
		Scenario scenario,
		Basis basis,
		List<Capability> capabilities,
		List<String> suggestedQuestions,
		boolean externalSourcesAvailable) {

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Scenario(String scenarioId, String name) {
	}

	/**
	 * @param stale 이 기준이 최신 Twin 보다 오래됐는가. 계획을 지정하지 않았으면 항상
	 *              {@code false} 다 — 기준이 곧 최신이다 ({@code OQ-026})
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Basis(
			long twinVersion,
			Long scenarioVersion,
			OffsetDateTime asOf,
			boolean stale) {
	}

	/**
	 * @param code       <b>공개</b> 기능 코드. 내부 Tool 목록·파라미터를 드러내지 않는다
	 * @param reasonCode 비가용 사유. 가용하면 {@code null}
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Capability(
			String code,
			String sourceType,
			String status,
			String reasonCode,
			OffsetDateTime asOf) {
	}

	public static QueryContextResponse from(QueryContext context) {
		return new QueryContextResponse(
				QueryContext.RETENTION,
				QueryContext.RETENTION_NOTICE,
				context.scenario() == null
						? null
						: new Scenario(context.scenario().scenarioId(), context.scenario().name()),
				new Basis(
						context.basis().twinVersion(),
						context.basis().scenarioVersion(),
						context.basis().asOf(),
						context.basis().stale()),
				context.capabilities().stream().map(QueryContextResponse::capability).toList(),
				context.suggestedQuestions(),
				context.externalSourcesAvailable());
	}

	private static Capability capability(QueryCapability source) {
		return new Capability(
				source.code().name(),
				source.sourceType().name(),
				source.status().name(),
				source.reasonCode() == null ? null : source.reasonCode().name(),
				source.asOf());
	}
}
