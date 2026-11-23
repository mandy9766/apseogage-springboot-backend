package com.ssafy.apseogage.simulation.optimization.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.optimization.application.SearchSpaceReducer;
import com.ssafy.apseogage.simulation.optimization.application.SearchSpaceReducer.ReductionRequest;
import com.ssafy.apseogage.simulation.optimization.domain.CardMonthScore;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link AiServiceSearchSpaceReducer} — {@code AI-I04} SSE 소비·진행 알림·최종 재검증
 * (AI-012, Spec 2026-09-15-ai012-reduction-progress-streaming §테스트 기준).
 *
 * <p>JDK 내장 {@link HttpServer}로 AI Service를 흉내낸다 — Docker가 필요하지 않다
 * ({@code AiServiceClientContractTest}와 같은 방식). 응답은 실제 계약처럼 SSE
 * 프레임(`event:`/`data:` + 빈 줄)으로 보낸다.
 */
class AiServiceSearchSpaceReducerTest {

	private HttpServer server;
	private String baseUrl;

	@BeforeEach
	void startServer() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
	}

	@AfterEach
	void stopServer() {
		if (server != null) {
			server.stop(0);
		}
	}

	/** {@code frames}를 순서대로 SSE 프레임으로 보낸다. 각 원소는 {@code "event\ndata"} 쌍이다. */
	private void respondWithSse(String... frames) {
		String body = String.join("", List.of(frames)).isEmpty()
				? ""
				: String.join("\n\n", frames) + "\n\n";
		respondRaw(200, "text/event-stream", body);
	}

	private void respondRaw(int status, String contentType, String body) {
		server.createContext("/internal/ai/search-reductions", exchange -> {
			exchange.getRequestBody().readAllBytes();
			byte[] payload = body.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", contentType);
			exchange.sendResponseHeaders(status, payload.length == 0 ? -1 : payload.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(payload);
			}
		});
		server.start();
	}

	private static String roundEvent(int round, int totalRounds, long remainingN) {
		return "event: round_completed\ndata: {\"round\":" + round + ",\"totalRounds\":" + totalRounds
				+ ",\"remainingN\":" + remainingN + "}";
	}

	private static String resultEvent(String json) {
		// SSE의 data: 한 줄은 개행을 못 담는다 — 테스트 편의로 쓴 텍스트 블록의
		// 줄바꿈·들여쓰기를 한 줄로 접는다.
		return "event: result\ndata: " + json.strip().replaceAll("\\s+", " ");
	}

	private static String errorEvent(String code, String message) {
		return "event: error\ndata: {\"code\":\"" + code + "\",\"message\":\"" + message + "\"}";
	}

	private static CardMonthScore score(long buffer) {
		return new CardMonthScore(null, 0, Money.of(buffer), false, false);
	}

	private static ReductionRequest request() {
		Map<String, List<YearMonth>> months = new LinkedHashMap<>();
		months.put("card_a", List.of(YearMonth.of(2026, 10), YearMonth.of(2026, 11), YearMonth.of(2026, 12)));
		months.put("card_b", List.of(YearMonth.of(2026, 10), YearMonth.of(2026, 11)));

		Map<String, Map<YearMonth, CardMonthScore>> scores = new LinkedHashMap<>();
		scores.put("card_a", Map.of(
				YearMonth.of(2026, 10), score(500_000L),
				YearMonth.of(2026, 11), score(400_000L),
				YearMonth.of(2026, 12), score(300_000L)));
		scores.put("card_b", Map.of(
				YearMonth.of(2026, 10), score(500_000L),
				YearMonth.of(2026, 11), score(400_000L)));

		return new ReductionRequest(OperatingPolicy.ProfileType.KEEP_RESERVE, months, scores, 3, 1);
	}

	/** 호출 인자를 기록하는 진행 리스너. */
	private static final class RecordingListener implements SearchSpaceReducer.RoundProgressListener {
		final List<int[]> calls = new ArrayList<>();
		int startedTotalRounds = -1;
		boolean startedBeforeFirstRound;

		@Override
		public void onReductionStarted(int totalRounds) {
			startedTotalRounds = totalRounds;
			startedBeforeFirstRound = calls.isEmpty();
		}

		@Override
		public void onRoundCompleted(int round, int totalRounds, long remainingN) {
			calls.add(new int[] {round, totalRounds, (int) remainingN});
		}
	}

	@Test
	@DisplayName("정상 응답이면 축소를 적용하고 rounds를 그대로 전달한다")
	void appliesValidReduction() {
		respondWithSse(
				roundEvent(1, 3, 2),
				resultEvent("""
						{"reducedCards":[
						  {"cardId":"card_a","months":["2026-10","2026-11"]},
						  {"cardId":"card_b","months":["2026-10"]}
						 ],"resultN":2,"rounds":1,"stopReason":"TARGET_REACHED","targetReached":true}
						"""));

		var reducer = new AiServiceSearchSpaceReducer(baseUrl);
		SearchSpaceReducer.Reduction result = reducer.reduce(request(), SearchSpaceReducer.RoundProgressListener.NO_OP);

		assertThat(result.applied()).isTrue();
		assertThat(result.rounds()).isEqualTo(1);
		assertThat(result.reducedMonthsByCard().get("card_a"))
				.containsExactly(YearMonth.of(2026, 10), YearMonth.of(2026, 11));
		assertThat(result.reducedMonthsByCard().get("card_b")).containsExactly(YearMonth.of(2026, 10));
	}

	@Test
	@DisplayName("round_completed 이벤트마다 진행 리스너를 부른다(AI-012)")
	void invokesProgressListenerForEachRound() {
		respondWithSse(
				roundEvent(1, 3, 32),
				roundEvent(2, 3, 4),
				resultEvent("""
						{"reducedCards":[
						  {"cardId":"card_a","months":["2026-10"]},
						  {"cardId":"card_b","months":["2026-10"]}
						 ],"resultN":1,"rounds":2,"stopReason":"TARGET_REACHED","targetReached":true}
						"""));

		var reducer = new AiServiceSearchSpaceReducer(baseUrl);
		var listener = new RecordingListener();
		reducer.reduce(request(), listener);

		assertThat(listener.calls).hasSize(2);
		assertThat(listener.calls.get(0)).containsExactly(1, 3, 32);
		assertThat(listener.calls.get(1)).containsExactly(2, 3, 4);
	}

	@Test
	@DisplayName("첫 라운드보다 먼저 축소 시작을 알린다 — 준비 단계에 멈춰 있지 않게 한다(AI-012)")
	void signalsReductionStartBeforeFirstRound() {
		respondWithSse(
				roundEvent(1, 3, 2),
				resultEvent("""
						{"reducedCards":[
						  {"cardId":"card_a","months":["2026-10","2026-11"]},
						  {"cardId":"card_b","months":["2026-10"]}
						 ],"resultN":2,"rounds":1,"stopReason":"TARGET_REACHED","targetReached":true}
						"""));

		var reducer = new AiServiceSearchSpaceReducer(baseUrl);
		var listener = new RecordingListener();
		reducer.reduce(request(), listener);

		assertThat(listener.startedTotalRounds).isEqualTo(3);
		assertThat(listener.startedBeforeFirstRound).isTrue();
	}

	@Test
	@DisplayName("진행 이벤트가 깨져도 뒤따라온 result는 살린다 — 진행 표시는 부가 정보다(REVIEW MEDIUM-1)")
	void keepsResultWhenProgressFrameIsMalformed() {
		respondWithSse(
				"event: round_completed\ndata: {\"round\":",
				resultEvent("""
						{"reducedCards":[
						  {"cardId":"card_a","months":["2026-10","2026-11"]},
						  {"cardId":"card_b","months":["2026-10"]}
						 ],"resultN":2,"rounds":1,"stopReason":"TARGET_REACHED","targetReached":true}
						"""));

		var reducer = new AiServiceSearchSpaceReducer(baseUrl);
		var listener = new RecordingListener();
		SearchSpaceReducer.Reduction result = reducer.reduce(request(), listener);

		assertThat(result.applied()).as("진행 프레임 하나가 깨졌다고 축소 결과를 버리지 않는다").isTrue();
		assertThat(listener.calls).isEmpty();
	}

	@Test
	@DisplayName("진행 리스너가 예외를 던져도 축소 결과는 살린다(REVIEW MEDIUM-1)")
	void keepsResultWhenProgressListenerThrows() {
		respondWithSse(
				roundEvent(1, 3, 2),
				resultEvent("""
						{"reducedCards":[
						  {"cardId":"card_a","months":["2026-10","2026-11"]},
						  {"cardId":"card_b","months":["2026-10"]}
						 ],"resultN":2,"rounds":1,"stopReason":"TARGET_REACHED","targetReached":true}
						"""));

		var reducer = new AiServiceSearchSpaceReducer(baseUrl);
		SearchSpaceReducer.Reduction result = reducer.reduce(request(),
				(round, totalRounds, remainingN) -> {
					throw new IllegalStateException("진행률 저장 실패");
				});

		assertThat(result.applied()).isTrue();
	}

	@Test
	@DisplayName("원본에 없는 월이 섞이면 fail-closed로 축소를 버린다")
	void rejectsMonthOutsideOriginalAllowedSet() {
		respondWithSse(resultEvent("""
				{"reducedCards":[
				  {"cardId":"card_a","months":["2026-10","2099-01"]},
				  {"cardId":"card_b","months":["2026-10"]}
				 ],"resultN":2,"rounds":1,"stopReason":"TARGET_REACHED","targetReached":true}
				"""));

		var reducer = new AiServiceSearchSpaceReducer(baseUrl);
		SearchSpaceReducer.Reduction result = reducer.reduce(request(), SearchSpaceReducer.RoundProgressListener.NO_OP);

		assertThat(result.applied()).isFalse();
	}

	@Test
	@DisplayName("카드가 통째로 빠지면 fail-closed로 축소를 버린다")
	void rejectsMissingCard() {
		respondWithSse(resultEvent("""
				{"reducedCards":[
				  {"cardId":"card_a","months":["2026-10"]}
				 ],"resultN":1,"rounds":1,"stopReason":"TARGET_REACHED","targetReached":true}
				"""));

		var reducer = new AiServiceSearchSpaceReducer(baseUrl);
		SearchSpaceReducer.Reduction result = reducer.reduce(request(), SearchSpaceReducer.RoundProgressListener.NO_OP);

		assertThat(result.applied()).isFalse();
	}

	@Test
	@DisplayName("resultN이 실제 곱과 다르면 fail-closed로 축소를 버린다")
	void rejectsResultNMismatch() {
		respondWithSse(resultEvent("""
				{"reducedCards":[
				  {"cardId":"card_a","months":["2026-10","2026-11"]},
				  {"cardId":"card_b","months":["2026-10"]}
				 ],"resultN":99,"rounds":1,"stopReason":"TARGET_REACHED","targetReached":true}
				"""));

		var reducer = new AiServiceSearchSpaceReducer(baseUrl);
		SearchSpaceReducer.Reduction result = reducer.reduce(request(), SearchSpaceReducer.RoundProgressListener.NO_OP);

		assertThat(result.applied()).isFalse();
	}

	@Test
	@DisplayName("error 이벤트로 끝나면 예외를 던지지 않고 Track A 강등(미적용)으로 흡수한다(FR-AI-013)")
	void absorbsErrorEventWithoutThrowing() {
		respondWithSse(errorEvent("AI_UNAVAILABLE", "AI 기능을 일시적으로 사용할 수 없습니다."));

		var reducer = new AiServiceSearchSpaceReducer(baseUrl);
		SearchSpaceReducer.Reduction result = reducer.reduce(request(), SearchSpaceReducer.RoundProgressListener.NO_OP);

		assertThat(result.applied()).isFalse();
		assertThat(result.rounds()).isZero();
	}

	@Test
	@DisplayName("제공자 5xx는 예외를 던지지 않고 Track A 강등(미적용)으로 흡수한다(FR-AI-013)")
	void absorbsProviderFailureWithoutThrowing() {
		respondRaw(503, "application/json", """
				{"code":"AI_UNAVAILABLE","message":"AI 기능을 일시적으로 사용할 수 없습니다."}
				""");

		var reducer = new AiServiceSearchSpaceReducer(baseUrl);
		SearchSpaceReducer.Reduction result = reducer.reduce(request(), SearchSpaceReducer.RoundProgressListener.NO_OP);

		assertThat(result.applied()).isFalse();
		assertThat(result.rounds()).isZero();
	}

	@Test
	@DisplayName("result 이벤트 없이 스트림이 끝나도 예외 없이 미적용으로 흡수한다")
	void absorbsStreamEndingWithoutResult() {
		respondWithSse(roundEvent(1, 3, 32));

		var reducer = new AiServiceSearchSpaceReducer(baseUrl);
		SearchSpaceReducer.Reduction result = reducer.reduce(request(), SearchSpaceReducer.RoundProgressListener.NO_OP);

		assertThat(result.applied()).isFalse();
	}
}
