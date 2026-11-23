package com.ssafy.apseogage.simulation.ai.cardrecommendation.infrastructure;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.RecommendationNarrator;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardEffectMeaning;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendationSafeContext;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.RecommendationSuggestion;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryGenerationException;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * AI Service 의 {@code AI-I05}(정성 추천 생성)를 부른다.
 *
 * <p><b>{@code AI-I02} 를 쓰지 않는다.</b> 그 계약은 확정 수치 목록을 받아 문장의 숫자가
 * 목록과 <b>일치</b>하는지 대조하는 용도다. 이쪽은 숫자가 <b>없어야</b> 하고 응답 모양도
 * {@code suggestions[]} 로 다르다.
 *
 * <h2>보내지 않는 것</h2>
 *
 * <ul>
 *   <li><b>숫자 전부</b> — 요청 본문에 금액·비율·기간·건수·날짜를 담을 자리가 없다.
 *       모델에게 인용할 근거를 주지 않는 것이 이 기능의 전제다 (Spec 설계 1)
 *   <li><b>Twin 원본</b> — 잔액·흐름 금액·내부 식별자·자유 텍스트 분류명은
 *       {@link CardRecommendationSafeContext} 에 담을 자리가 없다 ({@code NFR-034})
 *   <li><b>출처 메타데이터</b> — {@code referenceId}·{@code label}·{@code asOf} 는 서버가
 *       채운다. 모델은 키를 고르기만 한다 ({@code BR-042})
 * </ul>
 */
@Component
@ConditionalOnExpression("!'${apseogage.ai.base-url:}'.isBlank()")
public class AiServiceRecommendationNarrator implements RecommendationNarrator {

	private static final Logger log = LoggerFactory.getLogger(AiServiceRecommendationNarrator.class);

	/** AI Service 호출 상한 (공통 규약 §13.5). 재시도는 두지 않는다. */
	private static final Duration TIMEOUT = Duration.ofSeconds(20);

	private final RestClient restClient;
	private final String baseUrl;

	public AiServiceRecommendationNarrator(@Value("${apseogage.ai.base-url}") String baseUrl) {
		this.baseUrl = baseUrl;
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(2));
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder().requestFactory(factory).build();
	}

	@Override
	public List<RecommendationSuggestion> narrate(CardRecommendationSafeContext safe) {
		Response body;
		try {
			body = restClient.post()
				.uri(baseUrl + "/internal/ai/recommendations")
				.contentType(MediaType.APPLICATION_JSON)
				.header(RequestIdFilter.HEADER, currentRequestId())
				.header("X-Internal-Caller", "simulation")
				.body(request(safe))
				.retrieve()
				.body(Response.class);
		} catch (RuntimeException e) {
			// 응답 본문을 메시지에 담지 않는다 — 프롬프트가 되돌아올 수 있다 (NFR-034).
			// AI-I05 의 422(빈 추천·미지원 유형)도 여기로 온다. 소비자가 UNAVAILABLE 로 바꾼다.
			throw new SummaryGenerationException(
				"카드 추천 생성 호출 실패: " + e.getClass().getSimpleName(), e);
		}

		if (body == null || body.suggestions() == null) {
			return List.of();
		}

		log.debug("카드 추천 수신. count={}", body.suggestions().size());
		return body.suggestions().stream()
			.map(s -> new RecommendationSuggestion(
				s.title(), s.reason(), s.effectType(), s.direction(),
				s.rateBasis(), s.sourceKey(), s.limitations()))
			.toList();
	}

	/** {@code AI-I05} 요청 본문. */
	private static Map<String, Object> request(CardRecommendationSafeContext safe) {
		Map<String, Object> card = new LinkedHashMap<>();
		card.put("presetLabel", safe.presetLabel());
		card.put("customTitle", safe.customTitle());
		card.put("directEffects", effects(safe.effects()));

		Map<String, Object> body = new LinkedHashMap<>();
		body.put("card", card);
		body.put("twinFacts", safe.twinFacts());
		body.put("allowedSourceKeys", safe.allowedSourceKeys());
		return body;
	}

	private static List<Map<String, Object>> effects(List<CardEffectMeaning> effects) {
		List<Map<String, Object>> mapped = new ArrayList<>();
		for (CardEffectMeaning effect : effects) {
			Map<String, Object> one = new LinkedHashMap<>();
			one.put("effectType", effect.effectType());
			one.put("direction", effect.direction());
			one.put("rateBasis", effect.rateBasis());
			mapped.add(one);
		}
		return mapped;
	}

	private static String currentRequestId() {
		String id = MDC.get(RequestIdFilter.MDC_KEY);
		return id == null ? "" : id;
	}

	/** {@code AI-I05} 응답. */
	private record Response(List<Item> suggestions) {

		private record Item(
			String title,
			String reason,
			String effectType,
			String direction,
			String rateBasis,
			String sourceKey,
			List<String> limitations) {
		}
	}
}
