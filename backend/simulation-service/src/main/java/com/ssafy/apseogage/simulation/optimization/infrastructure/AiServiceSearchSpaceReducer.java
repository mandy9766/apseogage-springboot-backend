package com.ssafy.apseogage.simulation.optimization.infrastructure;

import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import com.ssafy.apseogage.simulation.optimization.application.SearchSpaceReducer;
import com.ssafy.apseogage.simulation.optimization.domain.AutoPlacementSearch;
import com.ssafy.apseogage.simulation.optimization.domain.CardMonthScoreNormalizer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * AI Service 의 {@code AI-I04}(탐색공간 축소)를 부른다(AI-012, SSE 전환 —
 * {@code docs/api-spec/internal/ai.md} §AI-I04, Spec 2026-09-15-ai012-reduction-progress-streaming).
 *
 * <p><b>응답이 SSE(`text/event-stream`)다.</b> Spring MVC의 {@link RestClient}는
 * 블로킹 클라이언트라 WebFlux의 {@code bodyToFlux(ServerSentEvent)} 같은 편의 API가
 * 없다 — {@code .exchange(...)}로 원시 {@link java.io.InputStream}을 받아 직접 프레임을
 * 나눈다. 이 서비스가 원래 블로킹(Worker 스레드)이라 그대로 맞다 — 리액티브로 바꿀
 * 이유가 없다.
 *
 * <p><b>{@code @ConditionalOnExpression}을 쓰는 이유</b>는 {@link
 * com.ssafy.apseogage.simulation.ai.explanation.infrastructure.AiServiceExplanationNarrator}와
 * 같다 — 주소가 비어 있으면 이 빈 자체가 만들어지지 않아 호출자가 {@code Optional}로 감지하고
 * Track A로 강등한다(FR-AI-013). {@code @ConditionalOnProperty}는 빈 문자열도 "설정됨"으로 본다.
 *
 * <p><b>예외를 던지지 않는다.</b> 이 클래스가 만나는 모든 실패(미연동·타임아웃·5xx·스트림 중단·
 * 응답 모양 이상·최종 재검증 실패)는 {@link Reduction#notApplied()}로 흡수한다 — {@link
 * SearchSpaceReducer} 계약이 그렇게 정했다. AI 호출은 트랜잭션 밖이라(Spec §핵심설계 8) 예외로
 * 롤백을 유도할 이유가 없고, 호출자는 실패 종류를 구분할 필요 없이 이 플래그 하나만 본다.
 *
 * <p><b>진행 알림(`round_completed`)이 끊겨도 축소 자체는 실패하지 않는다.</b> 진행 표시는
 * 부가 정보다 — 최종 {@code result} 이벤트를 못 받았을 때만 Track A로 강등한다.
 */
@Component
@ConditionalOnExpression("!'${apseogage.ai.base-url:}'.isBlank()")
public class AiServiceSearchSpaceReducer implements SearchSpaceReducer {

	private static final Logger log = LoggerFactory.getLogger(AiServiceSearchSpaceReducer.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	// AI 예산(20초, AI-I04 계약)보다 길게 둔다 — 계약 §4. 5초 여유는 네트워크 왕복·JSON
	// 직렬화 몫이다. 같은 20초로 맞추면 Python 이 제때 뱉은 부분 축소안을 이쪽이 먼저 끊는다.
	//
	// **SSE 전환(AI-012) 이후 이 값은 "총 시간"이 아니라 "무응답 간격" 상한이다.**
	// SimpleClientHttpRequestFactory 의 readTimeout 은 읽기 1회 기준이라, 프레임이
	// 25초 안에만 오면 스트림 전체는 얼마든지 길어질 수 있다. 총 시간을 실제로 묶는 것은
	// AI Service 쪽 20초 deadline 이다 — 이쪽은 "상대가 아예 말이 없을 때" 끊는 안전장치다.
	// Job 전체 예산이 60초라(optimization-timeout) 정상 경로에서는 부담이 아니다.
	private static final Duration TIMEOUT = Duration.ofSeconds(25);

	// Java 쪽 하드 상한 3 — 계약과 같다. AI-I04 요청 필드로도 보낸다.
	private static final int MAX_ROUNDS = 3;

	private final RestClient restClient;
	private final String baseUrl;

	public AiServiceSearchSpaceReducer(@Value("${apseogage.ai.base-url}") String baseUrl) {
		this.baseUrl = baseUrl;
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(2));
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder().requestFactory(factory).build();
	}

	@Override
	public Reduction reduce(ReductionRequest request, RoundProgressListener progressListener) {
		long currentN = AutoPlacementSearch.searchSpaceSize(request.rankedMonthsByCard());
		// 라운드 상한을 아는 것은 이 어댑터뿐이라 시작 신호도 여기서 낸다(AI-012).
		// 호출자는 이 시점에 phase 를 REDUCING 0/3 으로 바꾼다 — 첫 라운드가 끝나기 전까지
		// 화면이 준비 단계에 멈춰 있지 않게 한다.
		progressListener.onReductionStarted(MAX_ROUNDS);

		Response body;
		try {
			body = restClient.post()
					.uri(baseUrl + "/internal/ai/search-reductions")
					.contentType(MediaType.APPLICATION_JSON)
					.header("Accept", "text/event-stream")
					.header(RequestIdFilter.HEADER, currentRequestId())
					.header("X-Internal-Caller", "simulation")
					.body(requestBody(request, currentN))
					.exchange((req, res) -> {
						if (!res.getStatusCode().is2xxSuccessful()) {
							// 정상 경로에서는 스트림이 열리면 항상 200이다(오류도 error
							// 이벤트로 온다) — 이 분기는 연결 자체가 비정상으로 끝난 경우다.
							log.warn("탐색공간 축소 호출이 비정상 상태로 끝났다. status={}",
									res.getStatusCode().value());
							return null;
						}
						return readEvents(res.getBody(), progressListener);
					});
		} catch (RuntimeException e) {
			// 응답 본문을 로그에 남기지 않는다 — 프롬프트가 되돌아올 수 있다 (NFR-034).
			log.warn("탐색공간 축소 호출 실패 — Track A로 강등한다. class={}", e.getClass().getSimpleName());
			return Reduction.notApplied();
		}

		if (body == null || body.reducedCards() == null || body.reducedCards().isEmpty()) {
			// error 이벤트를 받았거나, result 이벤트 없이 스트림이 끝났다.
			log.warn("탐색공간 축소 결과를 받지 못했다 — Track A로 강등한다");
			return Reduction.notApplied();
		}

		Map<String, List<YearMonth>> reduced =
				verifyAndConvert(request.rankedMonthsByCard(), body.reducedCards(), body.resultN());
		if (reduced == null) {
			// 최종 재검증 실패 — fail-closed(계약 §4). 재시도하지 않는다.
			log.warn("탐색공간 축소 결과가 재검증에 실패했다 — Track A로 강등한다");
			return Reduction.notApplied();
		}

		// stopReason 을 남긴다 — "줄이긴 했는데 왜 아직 N 이 큰가"를 운영에서 답할 유일한 단서다
		// (TARGET_REACHED 인지 FLOOR_REACHED·LOW_YIELD·PROVIDER_ERROR 인지). 카드 내용·금액은
		// 남기지 않는다(NFR-034).
		log.info("탐색공간 축소 완료. currentN={} resultN={} rounds={} stopReason={} targetReached={}",
				currentN, body.resultN(), body.rounds(), body.stopReason(), body.targetReached());
		return new Reduction(reduced, body.rounds(), true);
	}

	/**
	 * SSE 프레임을 순서대로 읽는다(AI-012). {@code round_completed}마다
	 * {@code progressListener}를 부르고, {@code result}를 만나면 그 본문을 돌려준다.
	 * {@code error}를 만나거나 {@code result} 없이 스트림이 끝나면 {@code null} —
	 * 호출자가 Track A로 강등한다. 코드는 로그에 남기되 메시지 본문은 남기지 않는다
	 * (`NFR-034`).
	 */
	private static Response readEvents(InputStream body, RoundProgressListener progressListener) {
		try (BufferedReader reader = new BufferedReader(
				new InputStreamReader(body, StandardCharsets.UTF_8))) {
			String event = null;
			String line;
			while ((line = reader.readLine()) != null) {
				if (line.startsWith("event: ")) {
					event = line.substring("event: ".length());
				} else if (line.startsWith("data: ") && event != null) {
					String data = line.substring("data: ".length());
					if ("round_completed".equals(event)) {
						// 진행 알림은 부가 정보다 — 여기서 터져도 스트림을 계속 읽는다.
						// 안 감싸면 진행 프레임 하나가 깨졌을 때 뒤따라올 정상 result 까지
						// 못 읽고 Track A 로 강등된다(REVIEW MEDIUM-1 정정). Jackson 3 의
						// 파싱 예외는 RuntimeException 이라 아래 IOException catch 에 안 걸린다.
						try {
							RoundCompletedEvent parsed = JSON.readValue(data, RoundCompletedEvent.class);
							progressListener.onRoundCompleted(
									parsed.round(), parsed.totalRounds(), parsed.remainingN());
						} catch (RuntimeException e) {
							log.warn("축소 진행 알림 처리 실패 — 축소는 계속한다. class={}",
									e.getClass().getSimpleName());
						}
					} else if ("result".equals(event)) {
						return JSON.readValue(data, Response.class);
					} else if ("error".equals(event)) {
						ErrorEvent error = JSON.readValue(data, ErrorEvent.class);
						log.warn("탐색공간 축소가 error 이벤트로 끝났다. code={}", error.code());
						return null;
					}
					event = null;
				}
			}
			// result 도 error 도 못 보고 스트림이 끝났다 — 연결이 중간에 끊긴 것이다.
			log.warn("탐색공간 축소 스트림이 result 없이 끝났다");
			return null;
		} catch (IOException e) {
			log.warn("탐색공간 축소 스트림 읽기 실패. class={}", e.getClass().getSimpleName());
			return null;
		}
	}

	/**
	 * 최종 결과를 1회 재검증한다(계약 §4): ① 카드 집합이 원본과 같은가 ② 남긴 월이 원본 허용월의
	 * 부분집합인가 ③ {@code resultN}이 실제 곱과 맞는가. 하나라도 어기면 {@code null} — 호출자는
	 * fail-closed로 처리한다.
	 */
	private static Map<String, List<YearMonth>> verifyAndConvert(
			Map<String, List<YearMonth>> original, List<ReducedCard> proposal, long claimedResultN) {

		Set<String> proposedIds = proposal.stream().map(ReducedCard::cardId).collect(Collectors.toSet());
		if (!original.keySet().equals(proposedIds)) {
			return null;
		}

		Map<String, List<YearMonth>> result = new LinkedHashMap<>();
		long product = 1;
		for (ReducedCard card : proposal) {
			List<YearMonth> allowed = original.get(card.cardId());
			Set<String> allowedNames = allowed.stream()
					.map(YearMonth::toString)
					.collect(Collectors.toCollection(LinkedHashSet::new));
			List<String> keptNames = card.months();
			if (keptNames == null || keptNames.isEmpty() || !allowedNames.containsAll(keptNames)) {
				return null;
			}
			// 원본 순서(점수 내림차순)를 유지한다 — RankSumEnumerator가 이 순서로 열거한다.
			List<YearMonth> kept = allowed.stream()
					.filter(m -> keptNames.contains(m.toString()))
					.toList();
			result.put(card.cardId(), kept);
			product = Math.multiplyExact(product, kept.size());
		}

		if (product != claimedResultN) {
			return null;
		}
		return result;
	}

	private static Map<String, Object> requestBody(ReductionRequest request, long currentN) {
		Map<String, Map<YearMonth, Integer>> normalized =
				CardMonthScoreNormalizer.normalize(request.scoresByCard(), request.profileType());

		List<Map<String, Object>> cards = new ArrayList<>();
		for (Map.Entry<String, List<YearMonth>> e : request.rankedMonthsByCard().entrySet()) {
			String cardId = e.getKey();
			Map<YearMonth, Integer> scores = normalized.getOrDefault(cardId, Map.of());
			List<Map<String, Object>> months = e.getValue().stream()
					.map(m -> Map.<String, Object>of(
							"month", m.toString(),
							"score", scores.getOrDefault(m, 0)))
					.toList();
			// 잠긴 카드는 rankedMonthsByCard 에 애초에 없다 — 이 서비스는 locked=false만 보낸다.
			cards.add(Map.of("cardId", cardId, "locked", false, "months", months));
		}

		Map<String, Object> body = new LinkedHashMap<>();
		body.put("currentN", currentN);
		body.put("targetN", request.targetN());
		body.put("floorN", request.floorN());
		body.put("operatingPolicy", request.profileType().name());
		body.put("cards", cards);
		body.put("maxRounds", MAX_ROUNDS);
		return body;
	}

	private static String currentRequestId() {
		String id = MDC.get(RequestIdFilter.MDC_KEY);
		return id == null ? "" : id;
	}

	private record ReducedCard(String cardId, List<String> months) {
	}

	/** {@code AI-I04}의 {@code result} 이벤트 본문. */
	private record Response(
			List<ReducedCard> reducedCards, long resultN, int rounds, String stopReason, boolean targetReached) {
	}

	/** {@code round_completed} 이벤트 본문 — 금액·카드 내용을 담지 않는다(`NFR-034`). */
	private record RoundCompletedEvent(int round, int totalRounds, long remainingN) {
	}

	/** {@code error} 이벤트 본문. 기존 오류 봉투(`code`·`message`)와 같은 모양. */
	private record ErrorEvent(String code, String message) {
	}
}
