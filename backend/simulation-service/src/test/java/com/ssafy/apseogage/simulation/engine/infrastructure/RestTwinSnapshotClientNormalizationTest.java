package com.ssafy.apseogage.simulation.engine.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.DailyLedgerInput;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link RestTwinSnapshotClient#toDailyLedgerInput} — FIN-I01 정규화
 * (BE-021, Spec 2026-09-10-daily-cashflow-engine §6, §테스트 기준 FIN-I01 입력 경계).
 */
class RestTwinSnapshotClientNormalizationTest {

	private static final LocalDate BASE = LocalDate.of(2026, 9, 1);
	private static final long STORE_ID = 1L;
	private static final long TWIN_VERSION = 7L;

	private static Map<String, Object> baseBody() {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("asOf", "2026-09-01T09:00:00+09:00");
		body.put("confidenceLevel", "HIGH");
		body.put("limitations", List.of());
		body.put("currentCashBalance", 1_000_000L);
		body.put("recurringFlows", List.of());
		body.put("expectedFlows", List.of());
		return body;
	}

	private static Map<String, Object> recurringFlow(String flowId, String direction, long amount,
			int dayOfMonth, String effectiveFrom, String effectiveTo, String invalidDayPolicy) {
		Map<String, Object> flow = new LinkedHashMap<>();
		flow.put("flowId", flowId);
		flow.put("direction", direction);
		flow.put("category", "RENT");
		flow.put("amount", amount);
		flow.put("dayOfMonth", dayOfMonth);
		flow.put("effectiveFrom", effectiveFrom);
		flow.put("effectiveTo", effectiveTo);
		flow.put("invalidDayPolicy", invalidDayPolicy);
		return flow;
	}

	private static Map<String, Object> expectedFlow(
			String flowId, String direction, long amount, String expectedAt, String reconciliationStatus) {
		Map<String, Object> flow = new LinkedHashMap<>();
		flow.put("flowId", flowId);
		flow.put("direction", direction);
		flow.put("category", "SETTLEMENT");
		flow.put("amount", amount);
		flow.put("expectedAt", expectedAt);
		flow.put("sourceType", "CARD_SETTLEMENT");
		flow.put("reconciliationStatus", reconciliationStatus);
		return flow;
	}

	private static DailyLedgerInput normalize(Map<String, Object> body) {
		return RestTwinSnapshotClient.toDailyLedgerInput(body, STORE_ID, TWIN_VERSION, Money.of(500_000L), BASE);
	}

	@Nested
	@DisplayName("정산 이중 계산 방지 (BR-002, BR-003)")
	class Reconciliation {

		@Test
		@DisplayName("reconciliationStatus 가 MATCHED 인 expectedFlow 는 원장에 없다")
		void matchedIsExcluded() {
			Map<String, Object> body = baseBody();
			body.put("expectedFlows", List.of(
					expectedFlow("flow_a", "IN", 300_000L, "2026-09-05T09:00:00+09:00", "MATCHED"),
					expectedFlow("flow_b", "IN", 200_000L, "2026-09-06T09:00:00+09:00", "UNMATCHED")));

			DailyLedgerInput input = normalize(body);

			assertThat(input.entries()).hasSize(1);
			assertThat(input.entries().get(0).eventId()).isEqualTo("flow_b");
		}
	}

	@Nested
	@DisplayName("반복 흐름 효력 구간 (effectiveFrom~effectiveTo)")
	class EffectivePeriod {

		@Test
		@DisplayName("effectiveTo 가 지난 반복 흐름은 그 이후 날짜에 찍히지 않는다")
		void expiredFlowNotProjectedAfterEffectiveTo() {
			// dayOfMonth=10 이 30일 창 안에 발생하는 유일한 날은 09-10 이다. effectiveTo 를
			// 그 하루 전(09-09)으로 두면 "그 이후엔 안 찍힌다"를 결과가 비는 것으로 증명할 수
			// 있다 — effectiveTo=09-10 처럼 발생일과 같은 날로 두면(이전 버전) 애초에 그 하나뿐인
			// 발생이 배제되는지 반영되는지 구분이 안 된다.
			Map<String, Object> body = baseBody();
			body.put("recurringFlows", List.of(recurringFlow(
					"flow_rent", "OUT", 500_000L, 10, "2026-01-01", "2026-09-09", "LAST_CALENDAR_DAY")));

			DailyLedgerInput input = normalize(body);

			assertThat(input.entries()).isEmpty();
		}

		@Test
		@DisplayName("effectiveFrom 이전 날짜에는 찍히지 않는다")
		void notProjectedBeforeEffectiveFrom() {
			Map<String, Object> body = baseBody();
			body.put("recurringFlows", List.of(recurringFlow(
					"flow_new", "OUT", 100_000L, 5, "2026-09-20", null, "LAST_CALENDAR_DAY")));

			DailyLedgerInput input = normalize(body);

			// dayOfMonth=5 인데 9월 5일은 effectiveFrom(09-20) 이전이라 제외되고, 10월 5일도
			// horizonEnd(09-30) 밖이라 제외된다 — 이 창에는 발생일이 아예 없다.
			assertThat(input.entries()).isEmpty();
		}

		@Test
		@DisplayName("dayOfMonth 가 31 이면 30일 달에서 말일로 간다")
		void day31ClampsToLastDayOfShortMonth() {
			Map<String, Object> body = baseBody();
			body.put("recurringFlows", List.of(recurringFlow(
					"flow_31", "OUT", 100_000L, 31, "2026-01-01", null, "LAST_CALENDAR_DAY")));

			DailyLedgerInput input = normalize(body);

			assertThat(input.entries()).extracting(CashflowEntry::date)
					.containsExactly(LocalDate.of(2026, 9, 30));
		}
	}

	@Nested
	@DisplayName("eventId — flowId 근간, 중복 없이 유일")
	class EventIdRule {

		@Test
		@DisplayName("expectedFlow 는 flowId 를 그대로 eventId 로 쓴다")
		void expectedFlowKeepsFlowIdVerbatim() {
			Map<String, Object> body = baseBody();
			body.put("expectedFlows", List.of(
					expectedFlow("flow_settlement_1", "IN", 100_000L, "2026-09-05T09:00:00+09:00", "UNMATCHED")));

			DailyLedgerInput input = normalize(body);

			assertThat(input.entries().get(0).eventId()).isEqualTo("flow_settlement_1");
		}

		@Test
		@DisplayName("recurringFlow 는 flowId 에 발생일을 붙여 30일 창 안에서 유일하다")
		void recurringFlowEventIdIsUniquePerOccurrence() {
			// dayOfMonth=31, baseDate=2026-01-31 이면 30일 창(~03-01) 안에 같은 flowId 가
			// 두 번 나온다 — 1월은 31일 그대로, 2월은 28일(2026 은 평년)로 clamp. flowId 를
			// 그대로 썼다면 이 테스트가 eventId 중복 거부에 걸려 실패했을 것이다.
			Map<String, Object> body = baseBody();
			body.put("asOf", "2026-01-31T09:00:00+09:00");
			body.put("recurringFlows", List.of(recurringFlow(
					"flow_rent", "OUT", 500_000L, 31, "2026-01-01", null, "LAST_CALENDAR_DAY")));

			DailyLedgerInput input = RestTwinSnapshotClient.toDailyLedgerInput(
					body, STORE_ID, TWIN_VERSION, Money.of(500_000L), LocalDate.of(2026, 1, 31));

			assertThat(input.entries()).extracting(CashflowEntry::date)
					.containsExactly(LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28));
			assertThat(input.entries()).extracting(CashflowEntry::eventId)
					.containsExactly("flow_rent:2026-01-31", "flow_rent:2026-02-28");
		}
	}

	@Nested
	@DisplayName("펼침 상한")
	class HorizonCap {

		@Test
		@DisplayName("펼침 상한이 baseDate + 29일이다 — 그 뒤 발생일은 만들지 않는다")
		void doesNotProjectBeyondTwentyNineDays() {
			Map<String, Object> body = baseBody();
			body.put("recurringFlows", List.of(recurringFlow(
					"flow_rent", "OUT", 500_000L, 25, "2026-01-01", null, "LAST_CALENDAR_DAY")));

			DailyLedgerInput input = normalize(body);

			// 09-25 는 창 안, 10-25 는 baseDate+29(09-30) 밖이라 없어야 한다.
			assertThat(input.entries()).extracting(CashflowEntry::date)
					.containsExactly(LocalDate.of(2026, 9, 25));
		}
	}

	@Nested
	@DisplayName("minimumReserve 0원 모호성 (OQ-040 결정 전 방침, Spec 2026-09-11-simulation-input-integrity §핵심 설계 2)")
	class ReserveAmbiguity {

		@Test
		@DisplayName("minimumReserve 가 0원이면 limitations 에 사유가 추가된다 — FIN-I01 이 준 항목은 지우지 않는다")
		void zeroReserveAddsNoticeWithoutLosingExistingLimitations() {
			Map<String, Object> body = baseBody();
			body.put("limitations", List.of("일별 자료가 없는 구간이 있습니다"));

			DailyLedgerInput input = RestTwinSnapshotClient.toDailyLedgerInput(
					body, STORE_ID, TWIN_VERSION, Money.ZERO, BASE);

			assertThat(input.limitations()).containsExactly(
					"일별 자료가 없는 구간이 있습니다",
					"최소 유지 잔액이 설정되지 않아 위반 판정을 하지 못했습니다");
		}

		@Test
		@DisplayName("minimumReserve 가 0원이고 limitations 가 빈 배열이면 문구 하나만 든 리스트가 된다")
		void zeroReserveWithEmptyLimitationsYieldsSingleItemList() {
			Map<String, Object> body = baseBody(); // limitations = List.of()

			DailyLedgerInput input = RestTwinSnapshotClient.toDailyLedgerInput(
					body, STORE_ID, TWIN_VERSION, Money.ZERO, BASE);

			assertThat(input.limitations())
					.containsExactly("최소 유지 잔액이 설정되지 않아 위반 판정을 하지 못했습니다");
		}

		@Test
		@DisplayName("minimumReserve 가 0원보다 크면 limitations 에 아무것도 추가하지 않는다 — 문구를 항상 싣지 않는다")
		void positiveReserveAddsNothing() {
			Map<String, Object> body = baseBody();
			body.put("limitations", List.of("일별 자료가 없는 구간이 있습니다"));

			DailyLedgerInput input = RestTwinSnapshotClient.toDailyLedgerInput(
					body, STORE_ID, TWIN_VERSION, Money.of(500_000L), BASE);

			assertThat(input.limitations()).containsExactly("일별 자료가 없는 구간이 있습니다");
		}

		@Test
		@DisplayName("limitations 를 추가해도 minimumReserve 값 자체는 바뀌지 않는다")
		void minimumReserveValueUnchanged() {
			DailyLedgerInput input = RestTwinSnapshotClient.toDailyLedgerInput(
					baseBody(), STORE_ID, TWIN_VERSION, Money.ZERO, BASE);

			assertThat(input.minimumReserve()).isEqualTo(Money.ZERO);
		}

		@Test
		@DisplayName("limitations 를 추가해도 DailyRisk 계산(minimumReserveAmount·minimumReserveMargin)은 "
				+ "원 단위로 그대로다 — 기록이 계산을 바꾸지 않는다 (Spec §테스트 기준 6)")
		void limitationsDoNotChangeDailyRiskCalculation() {
			Map<String, Object> body = baseBody();
			body.put("limitations", List.of("일별 자료가 없는 구간이 있습니다"));

			DailyLedgerInput withNotice = RestTwinSnapshotClient.toDailyLedgerInput(
					body, STORE_ID, TWIN_VERSION, Money.ZERO, BASE);
			assertThat(withNotice.limitations())
					.contains("최소 유지 잔액이 설정되지 않아 위반 판정을 하지 못했습니다");

			// withNotice 와 같은 storeId·baseDate·openingBalance·entries 지만 limitations 에 문구가
			// 없는 입력을 직접 구성해 같은 Engine 계산 결과가 나오는지 비교한다.
			com.ssafy.apseogage.simulation.engine.domain.DailyLedgerInput withoutNotice =
					new com.ssafy.apseogage.simulation.engine.domain.DailyLedgerInput(
							STORE_ID, TWIN_VERSION, BASE, BASE, withNotice.openingBalance(), Money.ZERO,
							withNotice.confidenceLevel(), List.of("일별 자료가 없는 구간이 있습니다"), withNotice.entries());

			com.ssafy.apseogage.simulation.engine.domain.DailyRisk riskWithNotice =
					new com.ssafy.apseogage.simulation.engine.domain.SimulationEngine().runDaily(withNotice).risk();
			com.ssafy.apseogage.simulation.engine.domain.DailyRisk riskWithoutNotice =
					new com.ssafy.apseogage.simulation.engine.domain.SimulationEngine().runDaily(withoutNotice).risk();

			assertThat(riskWithNotice.minimumReserveAmount()).isEqualTo(riskWithoutNotice.minimumReserveAmount());
			assertThat(riskWithNotice.minimumReserveMargin()).isEqualTo(riskWithoutNotice.minimumReserveMargin());
		}

		@Test
		@DisplayName("결정론 (NFR-001) — 같은 입력을 두 번 정규화해도 limitations 순서가 같다")
		void deterministicLimitationsOrder() {
			Map<String, Object> body = baseBody();
			body.put("limitations", List.of("일별 자료가 없는 구간이 있습니다"));

			DailyLedgerInput first = RestTwinSnapshotClient.toDailyLedgerInput(
					body, STORE_ID, TWIN_VERSION, Money.ZERO, BASE);
			DailyLedgerInput second = RestTwinSnapshotClient.toDailyLedgerInput(
					body, STORE_ID, TWIN_VERSION, Money.ZERO, BASE);

			assertThat(first.limitations()).isEqualTo(second.limitations());
		}
	}

	@Nested
	@DisplayName("거부 경로 — 재시도해도 같은 결과 (IllegalArgumentException)")
	class Rejections {

		@Test
		@DisplayName("confidenceLevel 이 없으면 거부한다")
		void missingConfidenceLevelRejected() {
			Map<String, Object> body = baseBody();
			body.remove("confidenceLevel");

			assertThatThrownBy(() -> normalize(body)).isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("confidenceLevel 이 알 수 없는 값이면 LOW 로 추정하지 않고 거부한다")
		void unknownConfidenceLevelRejected() {
			Map<String, Object> body = baseBody();
			body.put("confidenceLevel", "GARBAGE");

			assertThatThrownBy(() -> normalize(body)).isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("limitations 가 없으면 거부한다")
		void missingLimitationsRejected() {
			Map<String, Object> body = baseBody();
			body.remove("limitations");

			assertThatThrownBy(() -> normalize(body)).isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("currentCashBalance 가 없으면 거부한다 (재시도로 해결되지 않는 계약 위반)")
		void missingCurrentCashBalanceRejected() {
			Map<String, Object> body = baseBody();
			body.remove("currentCashBalance");

			assertThatThrownBy(() -> normalize(body)).isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("invalidDayPolicy 가 null 이면 거부한다 (LAST_CALENDAR_DAY 로 추정하지 않는다)")
		void nullInvalidDayPolicyRejected() {
			Map<String, Object> body = baseBody();
			Map<String, Object> flow = recurringFlow("flow_rent", "OUT", 500_000L, 25, "2026-01-01", null, null);
			body.put("recurringFlows", List.of(flow));

			assertThatThrownBy(() -> normalize(body)).isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("invalidDayPolicy 가 지원하지 않는 값이면 거부한다")
		void unsupportedInvalidDayPolicyRejected() {
			Map<String, Object> body = baseBody();
			body.put("recurringFlows", List.of(recurringFlow(
					"flow_rent", "OUT", 500_000L, 25, "2026-01-01", null, "FIRST_CALENDAR_DAY")));

			assertThatThrownBy(() -> normalize(body)).isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("effectiveFrom 이 없으면 NPE 대신 도메인 오류로 거부한다")
		void missingEffectiveFromRejectedNotNpe() {
			Map<String, Object> body = baseBody();
			Map<String, Object> flow = recurringFlow(
					"flow_rent", "OUT", 500_000L, 25, "2026-01-01", null, "LAST_CALENDAR_DAY");
			flow.remove("effectiveFrom");
			body.put("recurringFlows", List.of(flow));

			assertThatThrownBy(() -> normalize(body)).isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("asOf 형식이 틀리면 DateTimeParseException 대신 IllegalArgumentException 이다")
		void malformedAsOfRejectedNotDateTimeParseException() {
			Map<String, Object> body = baseBody();
			body.put("asOf", "2026-13-99");

			assertThatThrownBy(() -> normalize(body))
					.isInstanceOf(IllegalArgumentException.class)
					.hasCauseInstanceOf(java.time.format.DateTimeParseException.class);
		}

		@Test
		@DisplayName("effectiveTo 형식이 틀리면 IllegalArgumentException 으로 거부한다")
		void malformedEffectiveToRejected() {
			Map<String, Object> body = baseBody();
			body.put("recurringFlows", List.of(recurringFlow(
					"flow_rent", "OUT", 500_000L, 25, "2026-01-01", "어제", "LAST_CALENDAR_DAY")));

			assertThatThrownBy(() -> normalize(body))
					.isInstanceOf(IllegalArgumentException.class)
					.hasCauseInstanceOf(java.time.format.DateTimeParseException.class);
		}

		@Test
		@DisplayName("limitations 가 배열이 아니면 ClassCastException 대신 IllegalArgumentException 이다")
		void limitationsWrongTypeRejectedNotClassCastException() {
			Map<String, Object> body = baseBody();
			body.put("limitations", "없음");

			assertThatThrownBy(() -> normalize(body))
					.isInstanceOf(IllegalArgumentException.class)
					.hasCauseInstanceOf(ClassCastException.class);
		}
	}

	/**
	 * PII·로그 — 경로 B (Spec 2026-09-11-simulation-input-integrity §테스트 기준 16 정정).
	 *
	 * <p>위 테스트들은 {@link RestTwinSnapshotClient#toDailyLedgerInput}을 직접 호출해
	 * {@code RestClient}·HTTP 계층을 지나가지 않는다. 이 중첩 클래스는 {@link RestTwinSnapshotClient}를
	 * {@code ai.chat.RestTwinBasisClientTest}와 같은 기법(JDK 내장 {@link HttpServer}로 FIN-I01을
	 * 흉내낸다)으로 <b>실제로 실행</b>시켜 §핵심 설계 6이 고치는 두 지점(어댑터의 파싱 실패 메시지,
	 * Twin 조회 실패 로깅)을 검증한다.
	 */
	@Nested
	@DisplayName("PII·로그 — 경로 B: RestTwinSnapshotClient 를 실제로 실행시킨다")
	class PiiViaRealHttp {

		private static final String PII = "김민서 110-234-567890";

		private HttpServer server;
		private String baseUrl;
		private ch.qos.logback.classic.Logger clientLogger;
		private ch.qos.logback.classic.Level originalLevel;
		private ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender;

		@BeforeEach
		void setUp() throws IOException {
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

			clientLogger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(
					RestTwinSnapshotClient.class);
			originalLevel = clientLogger.getLevel();
			clientLogger.setLevel(ch.qos.logback.classic.Level.DEBUG);
			appender = new ch.qos.logback.core.read.ListAppender<>();
			appender.start();
			clientLogger.addAppender(appender);
		}

		@AfterEach
		void tearDown() {
			if (server != null) {
				server.stop(0);
			}
			clientLogger.detachAppender(appender);
			clientLogger.setLevel(originalLevel);
		}

		private String renderedLog() {
			StringBuilder sb = new StringBuilder();
			for (ch.qos.logback.classic.spi.ILoggingEvent event : appender.list) {
				sb.append(event.getFormattedMessage());
				if (event.getThrowableProxy() != null) {
					sb.append(' ').append(event.getThrowableProxy().getMessage());
				}
				sb.append('\n');
			}
			return sb.toString();
		}

		private RestTwinSnapshotClient respond(int status, String json) {
			server.createContext("/internal/twins/" + 1L + "/versions/" + TWIN_VERSION, exchange -> {
				byte[] payload = json.getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(status, payload.length);
				try (OutputStream out = exchange.getResponseBody()) {
					out.write(payload);
				}
				exchange.close();
			});
			server.start();
			return new RestTwinSnapshotClient(baseUrl);
		}

		@Test
		@DisplayName("FIN-I01 응답의 asOf 가 계약과 다른 타입(PII 문자열)이면 파싱이 실패하고 "
				+ "예외 메시지·로그 어디에도 그 문자열이 나타나지 않는다")
		void malformedAsOfWithPiiDoesNotLeak() {
			String body = """
					{"twinVersionId":99,"versionNo":%d,"asOf":"%s",
					 "confidenceLevel":"HIGH","limitations":[],"currentCashBalance":1000000,
					 "recurringFlows":[],"expectedFlows":[]}
					""".formatted(TWIN_VERSION, PII);
			RestTwinSnapshotClient client = respond(200, body);

			// 이 어댑터가 던지는 예외 자체(사용자 응답·상위 로그가 실제로 보는 값)의 메시지에 PII 가
			// 없음을 확인한다 — §핵심 설계 6이 고치는 대상은 이 래퍼 메시지다. cause 로 남는
			// java.time.format.DateTimeParseException 은 표준 라이브러리가 만드는 자체 메시지에
			// 파싱하려던 원문을 그대로 담는다(JDK 동작이라 이 Spec 범위에서 바꿀 수 없다) — 그래서
			// 이 어댑터는 그 원문을 wrapper 메시지로 복사하지 않는 방식으로 방어한다.
			assertThatThrownBy(() -> client.fetchProjectionInputs(1L, STORE_ID, TWIN_VERSION, Money.of(500_000L), "req-1", 7L))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageNotContaining(PII);

			assertThat(appender.list).as("이 경로에서는 RestTwinSnapshotClient 가 로깅하지 않는다 — 예외는 "
					+ "Worker.fail() 이 상위에서 찍는다").isEmpty();
		}

		@Test
		@DisplayName("Twin 조회 자체가 5xx 로 실패하고 응답 본문에 PII 가 있어도 "
				+ "예외 메시지·RestTwinSnapshotClient 로그 어디에도 그 값이 나타나지 않는다")
		void serverErrorWithPiiBodyDoesNotLeak() {
			RestTwinSnapshotClient client = respond(500, "{\"detail\":\"" + PII + "\"}");

			assertThatThrownBy(() -> client.fetchProjectionInputs(1L, STORE_ID, TWIN_VERSION, Money.of(500_000L), "req-2", 7L))
					.isInstanceOf(TwinSnapshotPort.TwinUnavailableException.class)
					.hasMessageNotContaining(PII);

			assertThat(appender.list).as("Twin 조회 실패 로그가 실제로 기록됐다").isNotEmpty();
			assertThat(renderedLog())
					.as("RestTwinSnapshotClient 로그에 응답 본문(PII)이 실리지 않는다 (NFR-006, NFR-032)")
					.doesNotContain(PII);
		}
	}
}
