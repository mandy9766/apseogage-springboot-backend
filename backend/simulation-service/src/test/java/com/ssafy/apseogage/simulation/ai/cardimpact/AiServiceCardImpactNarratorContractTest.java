package com.ssafy.apseogage.simulation.ai.cardimpact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.simulation.ai.cardimpact.application.CardImpactMetricAssembler;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardEffectInput;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardImpactInput;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardSafeContext;
import com.ssafy.apseogage.simulation.ai.cardimpact.infrastructure.AiServiceCardImpactNarrator;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryGenerationException;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@code AI-I02} 카드 영향 요약 호출 규약 (Java → Python).
 *
 * <p><b>왜 필요한가.</b> 수신 측 {@code app/api/schemas.py} 의 모델은 {@code extra="forbid"}
 * 다. 필드 이름이 하나라도 어긋나면 런타임 {@code 400} 이 나고, 어댑터가 그것을
 * {@code SummaryGenerationException} 으로 바꿔 <b>모든 요약이 조용히
 * {@code UNAVAILABLE}</b> 이 된다. 계약상 정상 응답이라 화면도 로그도 고장으로 보이지
 * 않는다. 교차검증도 잡지 못한다 — 대조할 문장 자체가 없기 때문이다.
 *
 * <p>이 어댑터에만 Spec 대비 강화한 설계가 산다: <b>효과 payload 에 금액·비율을 싣지 않고
 * {@code metrics} 로만 보낸다.</b> {@code value} 한 줄이면 그 설계가 무너지는데, 그 무너짐이
 * 조용하다. 여기서 빌드 시점으로 끌어온다.
 *
 * <p><b>문맥을 손으로 만들지 않는다.</b> 실제 {@code CardImpactMetricAssembler} 를 태운다 —
 * 손으로 만들면 {@code metricCode} ↔ {@code metrics} 교차참조도 순번 규칙도 픽스처를
 * 검사하는 동어반복이 된다.
 *
 * <p>Docker 가 필요하지 않다. JDK 내장 {@link HttpServer} 로 AI Service 를 흉내낸다.
 * {@code ai/chat} 의 {@code AiServiceClientContractTest} 와 같은 방식이다.
 */
class AiServiceCardImpactNarratorContractTest {

	private static final ObjectMapper JSON = new ObjectMapper();

	private static final YearMonth OCTOBER = YearMonth.of(2026, 10);

	/**
	 * 수신 스키마 파일. Gradle 테스트 작업 디렉터리는 모듈 루트다.
	 *
	 * <p><b>옮겨 적지 않고 읽는다.</b> 목록을 복사해 두면 막는 방향이 한쪽뿐이다 —
	 * Java 가 필드를 더하면 잡지만, Python 이 필드를 고치거나 빼면 테스트는 계속 통과하고
	 * 운영에서만 {@code extra="forbid"} 가 거절해 조용한 {@code UNAVAILABLE} 이 된다.
	 * 정확히 이 테스트가 막으려던 실패 모양이다. {@code CardImpactContractParityTest} 가
	 * Gateway↔Simulation 에서 쓰는 방식과 같다.
	 */
	private static final Path SCHEMAS_PY =
		Path.of("..", "..", "ai", "ai-service", "app", "api", "schemas.py");

	/** 파이썬 클래스 본문의 필드 선언 한 줄. */
	private static final Pattern PYTHON_FIELD = Pattern.compile("^ {4}([A-Za-z_]\\w*)\\s*:");

	// 아래 세 목록은 위 두 상수를 쓴다. 정적 필드는 선언 순서대로 초기화되므로 반드시
	// 뒤에 온다 — 앞에 두면 SCHEMAS_PY 가 null 인 채로 읽혀 클래스 초기화가 통째로 깨진다.

	/** {@code NarrativeRequest} 가 허용하는 필드 전부. 수신 스키마에서 읽는다. */
	private static final List<String> NARRATIVE_FIELDS = pythonFields("NarrativeRequest");

	/** {@code CardEffect} 가 허용하는 필드 전부. 수신 스키마에서 읽는다. */
	private static final List<String> CARD_EFFECT_FIELDS = pythonFields("CardEffect");

	/** {@code CardImpact} 가 허용하는 필드 전부. 수신 스키마에서 읽는다. */
	private static final List<String> CARD_IMPACT_FIELDS = pythonFields("CardImpact");

	private static String schemasSource() {
		try {
			return Files.readString(SCHEMAS_PY, StandardCharsets.UTF_8);
		} catch (IOException e) {
			// 조용히 넘어가지 않는다. 읽지 못하면 이 테스트는 아무것도 막지 못한다.
			throw new UncheckedIOException(
				"수신 스키마를 찾지 못했다: " + SCHEMAS_PY.toAbsolutePath(), e);
		}
	}

	/**
	 * {@code class <name>(Strict):} 블록의 필드 이름을 뽑는다.
	 *
	 * <p>독스트링 안의 줄은 건너뛴다. 클래스 본문이 끝나면(들여쓰기가 사라지면) 멈춘다.
	 */
	private static List<String> pythonFields(String className) {
		String source = schemasSource();
		String header = "class " + className + "(Strict):";
		int at = source.indexOf(header);
		if (at < 0) {
			throw new AssertionError("수신 스키마에서 " + header + " 를 찾지 못했다");
		}

		List<String> names = new ArrayList<>();
		boolean inDocstring = false;
		for (String raw : source.substring(at + header.length()).split("\\n", -1)) {
			String line = raw.strip();
			if (line.isEmpty()) {
				continue;
			}
			if (!raw.startsWith("    ")) {
				break;
			}
			if (line.startsWith("\"\"\"")) {
				boolean oneLiner = line.length() > 3 && line.endsWith("\"\"\"");
				if (!oneLiner) {
					inDocstring = !inDocstring;
				}
				continue;
			}
			if (inDocstring) {
				if (line.endsWith("\"\"\"")) {
					inDocstring = false;
				}
				continue;
			}
			Matcher matched = PYTHON_FIELD.matcher(raw);
			if (matched.find()) {
				names.add(matched.group(1));
			}
		}
		return List.copyOf(names);
	}

	/**
	 * 효과 payload 에 <b>있으면 안 되는</b> 이름.
	 *
	 * <p>효과 공통 계약의 필드에서 수신 스키마가 받는 것을 뺀 것과, {@code CardEffectInput}
	 * 이 "일부러 두지 않은 필드" 로 적은 것을 합쳤다. 부분집합 검사와 겹치지만 둘 다 둔다 —
	 * 이쪽이 실패했을 때 무엇이 새어 나갔는지 이름으로 바로 보인다.
	 *
	 * <p><b>{@code valueUnit} 은 여기 없다.</b> 이 payload 가 막는 것은 <b>값</b>이지
	 * 값의 뜻이 아니다. {@code RATE} 와 {@code RATE_POINT} 는 소비자 쪽에서 같은
	 * {@code PERCENT} 지표가 되므로, 단위를 빼면 {@code 2%p} 를 {@code 2%} 로 쓴 문장이
	 * 교차검증을 통과한다. {@code value} 는 계속 금지다 — 숫자는 {@code metrics} 로만 간다.
	 */
	private static final List<String> FORBIDDEN_EFFECT_FIELDS = List.of(
		"value", "enabled", "inputMode", "startOffsetMonths", "durationMonths",
		"effectId", "scope", "changeCause", "costLink", "paymentTerms", "periodAnchor",
		"source", "confirmedByUser", "rangeMin", "rangeMax", "resolvedPeriod", "resolvedBasis");

	private HttpServer server;
	private String baseUrl;
	private final AtomicReference<String> lastBody = new AtomicReference<>();
	private final AtomicReference<String> lastCaller = new AtomicReference<>();
	private final AtomicReference<String> lastRequestId = new AtomicReference<>();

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

	private void respond(int status, String json) {
		server.createContext("/internal/ai/narratives", exchange -> {
			lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			lastCaller.set(exchange.getRequestHeaders().getFirst("X-Internal-Caller"));
			lastRequestId.set(exchange.getRequestHeaders().getFirst("X-Request-Id"));
			byte[] payload = json == null ? new byte[0] : json.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, payload.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(payload);
			}
			exchange.close();
		});
		server.start();
	}

	private static final String OK = """
		{"headline":"입력하신 1,000,000원 지출이 반영됩니다.","body":[],
		 "limitations":["직접 입력 효과 설명이며 금융 예측 결과가 아닙니다."],
		 "followUpQuestions":[]}
		""";

	private static CardEffectInput won() {
		return new CardEffectInput("DIRECT", "ONE_TIME_EXPENSE", true, "DIRECT",
			BigDecimal.valueOf(1_000_000), "KRW", "INCREASE", "DELTA", null, "NONE", 0, 1);
	}

	private static CardEffectInput rate() {
		return new CardEffectInput("BUTTERFLY", "EXPENSE_RATE_CHANGE", true, "DIRECT",
			new BigDecimal("0.10"), "RATE", "INCREASE", "DELTA",
			"BASELINE_OPERATING_EXPENSE", "NONE", 0, 3);
	}

	private static CardSafeContext context(String scheduleMode, List<YearMonth> execution,
		List<YearMonth> allowed, CardEffectInput... effects) {
		return new CardImpactMetricAssembler().assemble(new CardImpactInput(
			"직원 채용", List.of(effects), scheduleMode, execution, allowed));
	}

	private static CardSafeContext userSelected() {
		return context("USER_SELECTED", List.of(OCTOBER), List.of(), won(), rate());
	}

	private AiServiceCardImpactNarrator narrator() {
		return new AiServiceCardImpactNarrator(baseUrl);
	}

	private JsonNode sentBody() throws IOException {
		return JSON.readTree(lastBody.get());
	}

	private static List<String> fieldNames(JsonNode node) {
		List<String> names = new ArrayList<>();
		node.fieldNames().forEachRemaining(names::add);
		return names;
	}

	@Nested
	@DisplayName("발신 본문이 수신 스키마를 지킨다")
	class Wire {

		@Test
		@DisplayName("최상위 키가 허용 목록 안에 있고 purpose 와 카드 문맥이 함께 간다")
		void topLevelKeysAreAccepted() throws IOException {
			respond(200, OK);

			narrator().narrate(userSelected());

			assertThat(fieldNames(sentBody())).isSubsetOf(NARRATIVE_FIELDS);
			assertThat(sentBody().get("purpose").asText()).isEqualTo("CARD_IMPACT_SUMMARY");
			// schemas.py 가 용도와 문맥을 함께 요구한다. 하나만 보내면 400 이다.
			assertThat(sentBody().has("cardImpact")).isTrue();
		}

		@Test
		@DisplayName("현재 보내는 것은 셋뿐이다")
		void sendsExactlyThreeKeys() throws IOException {
			respond(200, OK);

			narrator().narrate(userSelected());

			assertThat(fieldNames(sentBody()))
				.containsExactlyInAnyOrder("purpose", "metrics", "cardImpact");
		}

		@Test
		@DisplayName("정산 문맥·질문·커버리지를 싣지 않는다")
		void otherPurposeContextsAreAbsent() throws IOException {
			respond(200, OK);

			narrator().narrate(userSelected());

			// settlementReview 를 실으면 용도와 짝이 맞지 않아 400 이다.
			assertThat(sentBody().has("settlementReview")).isFalse();
			assertThat(sentBody().has("question")).isFalse();
			assertThat(sentBody().has("coverage")).isFalse();
		}

		@Test
		@DisplayName("카드 문맥의 키가 정확히 다섯이다")
		void cardImpactKeysAreExact() throws IOException {
			respond(200, OK);

			narrator().narrate(userSelected());

			assertThat(fieldNames(sentBody().get("cardImpact")))
				.containsExactlyInAnyOrderElementsOf(CARD_IMPACT_FIELDS);
		}

		@Test
		@DisplayName("수신 스키마를 실제로 읽어 왔다")
		void receivingSchemaWasActuallyRead() {
			// 읽기에 실패하면 아래 부분집합 검사가 공허하게 통과한다.
			assertThat(NARRATIVE_FIELDS).contains("purpose", "metrics", "cardImpact");
			assertThat(CARD_EFFECT_FIELDS).contains("metricCode", "role", "effectType");
			assertThat(CARD_IMPACT_FIELDS).contains("title", "effects", "scheduleMode");
		}

		@Test
		@DisplayName("효과 키가 수신 스키마의 부분집합이고 필수 여섯이 모두 있다")
		void effectKeysMatchSchema() throws IOException {
			respond(200, OK);

			narrator().narrate(userSelected());

			for (JsonNode effect : sentBody().get("cardImpact").get("effects")) {
				assertThat(fieldNames(effect)).isSubsetOf(CARD_EFFECT_FIELDS);
				assertThat(fieldNames(effect)).contains("metricCode", "role", "effectType",
					"direction", "valueOperation", "recurrence");
			}
		}
	}

	@Nested
	@DisplayName("숫자는 metrics 로만 간다")
	class NoFiguresInEffects {

		@Test
		@DisplayName("효과 payload 에 금액·비율 필드 이름이 없다")
		void forbiddenFieldNamesAreAbsent() throws IOException {
			respond(200, OK);

			narrator().narrate(userSelected());

			for (JsonNode effect : sentBody().get("cardImpact").get("effects")) {
				assertThat(fieldNames(effect)).doesNotContainAnyElementsOf(FORBIDDEN_EFFECT_FIELDS);
			}
		}

		@Test
		@DisplayName("효과 payload 어디에도 입력값이 문자열로 남지 않는다")
		void inputValuesDoNotAppearInEffects() throws IOException {
			respond(200, OK);

			narrator().narrate(userSelected());

			// 검사 대상은 효과 블록뿐이다. 전체 본문에 걸면 metrics 의 값 때문에 항상 실패한다.
			String effects = sentBody().get("cardImpact").get("effects").toString();
			assertThat(effects).doesNotContain("1000000", "1,000,000", "100만", "0.10", "10.0", "10%");
		}

		@Test
		@DisplayName("효과가 가리키는 지표 코드가 같은 본문의 metrics 에 있다")
		void metricCodesCrossReference() throws IOException {
			respond(200, OK);

			narrator().narrate(userSelected());

			List<String> codes = new ArrayList<>();
			for (JsonNode metric : sentBody().get("metrics")) {
				codes.add(metric.get("code").asText());
			}
			for (JsonNode effect : sentBody().get("cardImpact").get("effects")) {
				assertThat(codes).contains(effect.get("metricCode").asText());
			}
		}

		@Test
		@DisplayName("꺼진 효과는 발신 본문까지 살아남지 않고 순번이 앞당겨진다")
		void disabledEffectsAreGoneFromTheWire() throws IOException {
			respond(200, OK);
			CardEffectInput disabled = new CardEffectInput("DIRECT", "ONE_TIME_EXPENSE", false,
				"DIRECT", BigDecimal.valueOf(9_999_999), "KRW", "INCREASE", "DELTA", null,
				"NONE", 0, 1);

			narrator().narrate(context("USER_SELECTED", List.of(OCTOBER), List.of(), disabled, rate()));

			JsonNode effects = sentBody().get("cardImpact").get("effects");
			assertThat(effects).hasSize(1);
			assertThat(effects.get(0).get("metricCode").asText()).isEqualTo("EFFECT_1_VALUE");
			assertThat(sentBody().toString()).doesNotContain("9999999");
		}
	}

	@Nested
	@DisplayName("실행 월 불변식이 전송 단계까지 산다")
	class Months {

		@Test
		@DisplayName("USER_SELECTED 는 확정 실행 월을 yyyy-MM 으로 보낸다")
		void userSelectedSendsConfirmedMonths() throws IOException {
			respond(200, OK);

			narrator().narrate(userSelected());

			JsonNode months = sentBody().get("cardImpact").get("executionMonths");
			assertThat(months).hasSize(1);
			assertThat(months.get(0).asText()).isEqualTo("2026-10");
		}

		@Test
		@DisplayName("AUTO_PLACED 는 확정 월 없이 허용 월만 보낸다")
		void autoPlacedSendsNoConfirmedMonth() throws IOException {
			respond(200, OK);

			narrator().narrate(context("AUTO_PLACED", List.of(), List.of(OCTOBER), won()));

			assertThat(sentBody().get("cardImpact").get("executionMonths")).isEmpty();
			assertThat(sentBody().get("cardImpact").get("allowedMonths")).isNotEmpty();
		}
	}

	@Nested
	@DisplayName("헤더와 실패")
	class HeadersAndFailure {

		@Test
		@DisplayName("호출자와 요청 ID 헤더를 보낸다")
		void sendsTracingHeaders() {
			respond(200, OK);

			narrator().narrate(userSelected());

			assertThat(lastCaller.get()).isEqualTo("simulation");
			assertThat(lastRequestId.get()).isNotNull();
		}

		@Test
		@DisplayName("상류 오류의 본문을 예외 메시지에 담지 않는다")
		void upstreamBodyNeverReachesTheException() {
			respond(400, "{\"code\":\"VALIDATION_ERROR\",\"message\":\"cardImpact 가 필요하다\"}");

			assertThatThrownBy(() -> narrator().narrate(userSelected()))
				.isInstanceOf(SummaryGenerationException.class)
				.hasMessageNotContaining("cardImpact 가 필요하다")
				.hasMessageNotContaining("VALIDATION_ERROR");
		}

		@Test
		@DisplayName("빈 응답은 예외다 — 정상으로 취급하지 않는다")
		void emptyResponseIsAFailure() {
			respond(200, null);

			assertThatThrownBy(() -> narrator().narrate(userSelected()))
				.isInstanceOf(SummaryGenerationException.class);
		}

		/**
		 * 수신 스키마는 소비자보다 빨리 자란다.
		 *
		 * <p>{@code NarrativeResponse} 에는 이 용도가 쓰지 않는 필드가 이미 있고
		 * ({@code sections}) 앞으로도 는다 ({@code actions}). 역직렬화가 모르는 필드에
		 * 걸려 터지면 <b>모든 요약이 조용한 {@code UNAVAILABLE}</b> 이 된다 — 계약상
		 * 정상 응답이라 아무도 모른다.
		 *
		 * <p>다른 어댑터들이 성립시켜 온 전제지만 어디에도 고정돼 있지 않았다.
		 */
		@Test
		@DisplayName("응답에 모르는 필드가 와도 초안을 읽는다")
		void unknownResponseFieldsAreTolerated() {
			respond(200, "{\"headline\":\"입력하신 1,000,000원 지출이 반영됩니다.\","
				+ "\"body\":[],\"limitations\":[],\"followUpQuestions\":[],"
				+ "\"sections\":{\"when\":\"x\"},\"actions\":[\"y\"],\"futureField\":1}");

			GeneratedSummary draft = narrator().narrate(userSelected());

			assertThat(draft.headline()).isEqualTo("입력하신 1,000,000원 지출이 반영됩니다.");
		}

		@Test
		@DisplayName("응답의 문장을 그대로 초안으로 옮긴다")
		void responseBecomesTheDraft() {
			respond(200, OK);

			GeneratedSummary draft = narrator().narrate(userSelected());

			assertThat(draft.headline()).isEqualTo("입력하신 1,000,000원 지출이 반영됩니다.");
			assertThat(draft.limitations()).isNotEmpty();
		}
	}
}
