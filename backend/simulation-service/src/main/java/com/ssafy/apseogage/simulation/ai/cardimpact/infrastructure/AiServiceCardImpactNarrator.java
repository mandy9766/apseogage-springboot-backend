package com.ssafy.apseogage.simulation.ai.cardimpact.infrastructure;

import com.ssafy.apseogage.simulation.ai.cardimpact.application.CardImpactMetricAssembler;
import com.ssafy.apseogage.simulation.ai.cardimpact.application.CardImpactNarrator;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardEffectInput;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardSafeContext;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryGenerationException;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.Duration;
import java.time.YearMonth;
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
 * AI Service 의 {@code AI-I02}(문장 생성)를 카드 영향 요약 용도로 부른다.
 *
 * <p>{@code purpose} 가 {@code CARD_IMPACT_SUMMARY} 다. 다른 용도와 갈리는 지점은
 * <b>카드 문맥({@code cardImpact})을 함께 보낸다</b>는 것이다. 문맥 없이 지표만 보내면
 * 모델이 설명 대상을 지표 이름에서 추측하는데, 그 추측은 숫자가 아니라 <b>뜻</b>이라
 * 교차검증이 잡지 못한다 — 틀린 설명이 조용히 통과한다.
 *
 * <p><b>{@code @ConditionalOnExpression} 을 쓰는 이유.</b> {@code @ConditionalOnProperty}
 * 는 빈 문자열도 "설정됨"으로 본다. 주소가 비어 있는데 빈이 만들어지면 매 요청이 연결
 * 실패로 끝난다. 미연동은 조용한 {@code UNAVAILABLE} 이어야 한다 ({@code FR-AI-013}).
 *
 * <h2>보내지 않는 것</h2>
 *
 * <ul>
 *   <li><b>원문 거래·계좌번호·상대방 실명</b> — {@link CardSafeContext} 에 담을 자리가
 *       없다 ({@code NFR-034})
 *   <li><b>내부 PK·카드 ID</b> — 저장 전 카드라 ID 자체가 없다
 *   <li><b>효과의 금액·비율</b> — 숫자는 {@code metrics} 로만 간다. 같은 값을 두 곳에
 *       실으면 모델이 표기가 다른 쪽을 베끼고, 소비자는 {@code metrics} 하고만 대조하므로
 *       멀쩡한 요약이 폐기된다
 * </ul>
 */
@Component
@ConditionalOnExpression("!'${apseogage.ai.base-url:}'.isBlank()")
public class AiServiceCardImpactNarrator implements CardImpactNarrator {

	private static final Logger log = LoggerFactory.getLogger(AiServiceCardImpactNarrator.class);

	/**
	 * AI Service 호출 상한 (공통 규약 §13.5).
	 *
	 * <p>Nginx {@code proxy_read_timeout 60s} 보다 서버가 먼저 끊는다. 재시도가 없으므로
	 * 이 값이 요약 단계 전체의 예산이다.
	 */
	private static final Duration TIMEOUT = Duration.ofSeconds(20);

	private static final String PURPOSE = "CARD_IMPACT_SUMMARY";

	private final RestClient restClient;
	private final String baseUrl;

	public AiServiceCardImpactNarrator(@Value("${apseogage.ai.base-url}") String baseUrl) {
		this.baseUrl = baseUrl;
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(2));
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder().requestFactory(factory).build();
	}

	@Override
	public GeneratedSummary narrate(CardSafeContext safe) {
		Response body;
		try {
			body = restClient.post()
				.uri(baseUrl + "/internal/ai/narratives")
				.contentType(MediaType.APPLICATION_JSON)
				.header(RequestIdFilter.HEADER, currentRequestId())
				.header("X-Internal-Caller", "simulation")
				.body(request(safe))
				.retrieve()
				.body(Response.class);
		} catch (RuntimeException e) {
			// 응답 본문을 메시지에 담지 않는다 — 프롬프트가 되돌아올 수 있다 (NFR-034).
			throw new SummaryGenerationException(
				"카드 영향 요약 생성 호출 실패: " + e.getClass().getSimpleName(), e);
		}

		if (body == null) {
			throw new SummaryGenerationException("카드 영향 요약 응답이 비어 있다");
		}

		log.debug("카드 영향 요약 문장 수신. body={} limitations={}",
			body.body() == null ? 0 : body.body().size(),
			body.limitations() == null ? 0 : body.limitations().size());

		return new GeneratedSummary(body.headline(), body.body(), body.limitations());
	}

	/** {@code AI-I02} 요청 본문. */
	private static Map<String, Object> request(CardSafeContext safe) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("purpose", PURPOSE);
		body.put("metrics", safe.metrics().stream()
			.map(AiServiceCardImpactNarrator::metric)
			.toList());
		body.put("cardImpact", cardImpact(safe));
		// sources 는 PLAN/STORE/EXTERNAL 뿐이다. 저장 전 카드 입력은 그중 어느 것도
		// 아니므로 비워 둔다 — 없는 출처를 붙이면 요약이 근거를 가진 것처럼 보인다.
		return body;
	}

	private static Map<String, Object> cardImpact(CardSafeContext safe) {
		List<Map<String, Object>> effects = new ArrayList<>();
		List<CardEffectInput> included = safe.effects();
		for (int i = 0; i < included.size(); i++) {
			effects.add(effect(included.get(i), i + 1));
		}

		Map<String, Object> card = new LinkedHashMap<>();
		card.put("title", safe.title());
		card.put("effects", effects);
		card.put("scheduleMode", safe.scheduleMode());
		card.put("executionMonths", months(safe.executionMonths()));
		card.put("allowedMonths", months(safe.allowedMonths()));
		return card;
	}

	/**
	 * 효과 하나의 <b>뜻</b>. 값은 담지 않는다.
	 *
	 * <p>{@code metricCode} 가 이 효과와 {@code metrics} 의 숫자를 잇는다. 코드 형식은
	 * {@link CardImpactMetricAssembler#valueMetricCode} 한 곳에만 있다 — 두 곳에 적으면
	 * 한쪽만 바뀌었을 때 모델이 존재하지 않는 코드를 받고, 그 오류는 조용하다.
	 */
	private static Map<String, Object> effect(CardEffectInput effect, int sequence) {
		Map<String, Object> mapped = new LinkedHashMap<>();
		mapped.put("metricCode", CardImpactMetricAssembler.valueMetricCode(sequence));
		mapped.put("role", effect.effectRole());
		mapped.put("effectType", effect.effectType());
		mapped.put("direction", effect.direction());
		// 단위는 값이 아니라 뜻이다. RATE 와 RATE_POINT 가 같은 PERCENT 지표가 되므로
		// 이걸 안 보내면 "원가율 2%p 인상"이 "2% 인상"으로 설명되고, 공유 추출기가
		// % 와 %p 를 같은 패턴으로 잡아 교차검증도 구분하지 못한다.
		mapped.put("valueUnit", effect.valueUnit());
		mapped.put("valueOperation", effect.valueOperation());
		mapped.put("rateBasis", effect.rateBasis());
		mapped.put("recurrence", effect.recurrence());
		return mapped;
	}

	private static List<String> months(List<YearMonth> months) {
		return months.stream().map(YearMonth::toString).toList();
	}

	private static Map<String, Object> metric(SummaryMetric m) {
		return Map.of(
			"code", m.code(),
			"label", m.label(),
			"value", m.value(),
			"unit", m.unit().name(),
			"period", Map.of("from", m.from().toString(), "to", m.to().toString()));
	}

	private static String currentRequestId() {
		String id = MDC.get(RequestIdFilter.MDC_KEY);
		return id == null ? "" : id;
	}

	/** {@code AI-I02} 응답. {@code sections} 는 이 purpose 가 쓰지 않는다. */
	private record Response(
		String headline,
		List<String> body,
		List<String> limitations,
		List<String> followUpQuestions) {
	}
}
