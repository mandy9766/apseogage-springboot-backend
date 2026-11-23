package com.ssafy.apseogage.simulation.ai.toolgateway;

import static com.ssafy.apseogage.simulation.ai.toolgateway.ToolGatewayFixtures.BUSINESS_ID;
import static com.ssafy.apseogage.simulation.ai.toolgateway.ToolGatewayFixtures.SCENARIO_VERSION;
import static com.ssafy.apseogage.simulation.ai.toolgateway.ToolGatewayFixtures.STORE_ID;
import static com.ssafy.apseogage.simulation.ai.toolgateway.ToolGatewayFixtures.TWIN_VERSION;
import static com.ssafy.apseogage.simulation.ai.toolgateway.ToolGatewayFixtures.basis;
import static com.ssafy.apseogage.simulation.ai.toolgateway.ToolGatewayFixtures.context;
import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolAuditLogger;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SanitizedToolCall;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * 감사 로그가 <b>무엇을 남기고 무엇을 남기지 않는지</b> ({@code S15P21A308-341}).
 *
 * <p>{@code FR-AI-015} · {@code NFR-024} 는 Tool 호출을 추적할 수 있어야 한다고 하고,
 * {@code FR-AI-019} · {@code NFR-034} 는 민감정보를 로그에 남기지 말라고 한다.
 * 두 요구가 같은 코드에 걸려 있어 한쪽을 고치면 다른 쪽이 조용히 깨진다.
 *
 * <p><b>이 클래스가 없었다.</b> 341 완료 조건이 "마스킹·오류·감사 로그 테스트를 MR 에
 * 기록" 인데 감사 로그만 비어 있었다. 로그는 눈으로 보면 맞아 보인다 — 필드가 하나
 * 빠져도, payload 가 슬쩍 들어와도 아무 테스트도 실패하지 않는다.
 *
 * <p>{@code requestId} 는 여기서 찍지 않는다. MDC 에서 로그 패턴이 가져간다 —
 * 그 패턴이 실제로 출력되는지는 {@code RequestIdLoggingTest} 가 표준 출력으로 본다.
 */
class ToolAuditLoggerTest {

	/** payload 와 예외 메시지에 심어 두고 로그로 새는지 본다. */
	private static final String SENTINEL = "SYNTHETIC-PRIVATE-SENTINEL";

	private final ToolAuditLogger audit = new ToolAuditLogger();

	private Logger logger;
	private Level originalLevel;
	private ListAppender<ILoggingEvent> appender;

	@BeforeEach
	void attach() {
		logger = (Logger) LoggerFactory.getLogger(ToolAuditLogger.class);
		originalLevel = logger.getLevel();
		logger.setLevel(Level.INFO);

		appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
	}

	@AfterEach
	void detach() {
		logger.detachAppender(appender);
		logger.setLevel(originalLevel);
	}

	/** 로그 한 줄을 최종 문자열로 만든다 — 파라미터가 실제로 어떻게 찍히는지 본다. */
	private String rendered() {
		assertThat(appender.list).hasSize(1);
		return appender.list.get(0).getFormattedMessage();
	}

	private static ToolResult succeeded() {
		return ToolResult.succeeded(
				ToolCode.STORE_FINANCIAL_READ,
				// 민감값을 일부러 넣는다. 로거가 payload 를 받지 않는 구조여야 한다.
				Map.of("currentCashBalance", 8_700_000L, "accountNumber", SENTINEL),
				basis(), 12L);
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("추적할 수 있는가 (FR-AI-015 · NFR-024)")
	class Traceable {

		@Test
		@DisplayName("호출·출처·버전·결과·소요시간을 남긴다")
		void recordsWhatIsNeeded() {
			audit.completed(context(), succeeded());

			assertThat(rendered())
					.contains("ai.tool.completed")
					.contains("businessId=" + BUSINESS_ID)
					.contains("storeId=" + STORE_ID)
					.contains("tool=STORE_FINANCIAL_READ")
					.contains("capability=STORE_FINANCIAL_READ")
					.contains("outcome=SUCCEEDED")
					.contains("twinVersion=" + TWIN_VERSION)
					.contains("scenarioVersion=" + SCENARIO_VERSION)
					.contains("elapsedMs=12");
		}

		@Test
		@DisplayName("성공은 INFO 다")
		void successIsInfo() {
			audit.completed(context(), succeeded());

			assertThat(appender.list.get(0).getLevel()).isEqualTo(Level.INFO);
		}

		@Test
		@DisplayName("비가용은 WARN 이고 사유가 남는다 — 조회 로그에 묻히면 안 된다")
		void unavailableIsWarn() {
			audit.completed(context(), ToolResult.unavailable(
					ToolCode.COMMERCIAL_AREA_READ,
					CapabilityReason.EXTERNAL_SOURCE_CONSENT_REQUIRED, basis()));

			// 사용자가 답을 못 받은 경로다. INFO 로 남기면 사후에 찾을 수 없다.
			assertThat(appender.list.get(0).getLevel()).isEqualTo(Level.WARN);
			assertThat(rendered())
					.contains("outcome=UNAVAILABLE")
					.contains("warning=EXTERNAL_SOURCE_CONSENT_REQUIRED");
		}

		@Test
		@DisplayName("실패도 WARN 이다")
		void failedIsWarn() {
			audit.completed(context(), ToolResult.failed(
					ToolCode.STORE_FINANCIAL_READ,
					CapabilityReason.DATA_SOURCE_DISCONNECTED, basis(), 31L));

			assertThat(appender.list.get(0).getLevel()).isEqualTo(Level.WARN);
			assertThat(rendered()).contains("outcome=FAILED").contains("elapsedMs=31");
		}

		@Test
		@DisplayName("경고가 없으면 none 으로 남긴다 — 칸을 비워두지 않는다")
		void noWarningIsExplicit() {
			audit.completed(context(), succeeded());

			// 빈 칸이면 "경고 없음"과 "필드 누락"을 구분할 수 없다.
			assertThat(rendered()).contains("warning=none");
		}

		@Test
		@DisplayName("예외는 종류만 남긴다")
		void failureRecordsExceptionType() {
			audit.failed(context(),
					new SanitizedToolCall(ToolCode.STORE_FINANCIAL_READ, Map.of(), Set.of()),
					new IllegalStateException("조회 실패 " + SENTINEL));

			assertThat(rendered())
					.contains("ai.tool.failed")
					.contains("tool=STORE_FINANCIAL_READ")
					.contains("IllegalStateException")
					// 예외 메시지에 원문이 섞여 있어도 로그로 옮기지 않는다.
					.doesNotContain(SENTINEL);
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("남기지 않는가 (FR-AI-019 · NFR-034)")
	class Redacted {

		@Test
		@DisplayName("payload 를 남기지 않는다")
		void neverLogsPayload() {
			audit.completed(context(), succeeded());

			assertThat(rendered())
					.as("조회 결과가 로그로 새면 Safe Context 를 만든 의미가 없다")
					.doesNotContain(SENTINEL)
					.doesNotContain("accountNumber")
					.doesNotContain("currentCashBalance")
					.doesNotContain("8700000");
		}

		@Test
		@DisplayName("버려진 예약 파라미터는 이름만 남기고 값은 남기지 않는다")
		void droppedParametersKeepNamesOnly() {
			// OwnershipGuard 가 걷어낸 값 — LLM 이 실어 보낸 것이라 신뢰하지 않는다.
			audit.reservedParametersDropped(context(), new SanitizedToolCall(
					ToolCode.STORE_FINANCIAL_READ,
					Map.of("from", "2026-08-01"),
					Set.of("businessId", "storeId")));

			assertThat(rendered())
					.contains("ai.tool.scope_override")
					.contains("businessId")
					.contains("storeId")
					// 남은 파라미터 값도 옮기지 않는다 — 여기는 값을 남기는 자리가 아니다.
					.doesNotContain("2026-08-01");
		}

		@Test
		@DisplayName("버릴 것이 없으면 아무것도 남기지 않는다")
		void nothingDroppedNothingLogged() {
			audit.reservedParametersDropped(context(), new SanitizedToolCall(
					ToolCode.STORE_FINANCIAL_READ, Map.of(), Set.of()));

			// 정상 호출마다 한 줄씩 늘면 이상 신호를 찾을 수 없게 된다.
			assertThat(appender.list).isEmpty();
		}
	}
}
