package com.ssafy.apseogage.financial.settlement.infrastructure;

import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import com.ssafy.apseogage.financial.settlement.application.SettlementExplanationService.Context;
import com.ssafy.apseogage.financial.settlement.application.SettlementExplanationService.Generator;
import com.ssafy.apseogage.financial.settlement.application.SettlementExplanationService.Narrative;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** 기존 AI-I02/LLM 설정을 재사용한다. 이 서비스는 직접 모델을 호출하지 않는다. */
@Component
@ConditionalOnExpression("!'${apseogage.ai.base-url:}'.isBlank()")
public class AiSettlementNarrativeClient implements Generator {

	private final RestClient client;

	public AiSettlementNarrativeClient(@Value("${apseogage.ai.base-url}") String baseUrl) {
		var factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(2));
		factory.setReadTimeout(Duration.ofSeconds(20));
		client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
	}

	@Override
	public Narrative generate(Context context) {
		String requestId = MDC.get(RequestIdFilter.MDC_KEY);
		if (requestId == null || requestId.isBlank()) requestId = UUID.randomUUID().toString();
		return client.post().uri("/internal/ai/narratives").contentType(MediaType.APPLICATION_JSON)
				.header(RequestIdFilter.HEADER, requestId).header("X-Internal-Caller", "financial")
				.body(Map.of("purpose", "SETTLEMENT_ASSUMPTION_REVIEW", "sources", List.of("STORE"),
						"metrics", context.metrics().stream().map(m -> Map.of("code", m.code(), "label", m.label(),
								"value", m.value(), "unit", m.unit().name(), "period", Map.of("from", m.from().toString(), "to", m.to().toString()))).toList(),
						"settlementReview", Map.of("estimateStatus", context.estimateStatus(), "decisionStatus", context.decisionStatus(),
								"dayBasis", context.dayBasis(), "isMock", context.isMock())))
				.retrieve().body(Narrative.class);
	}
}
