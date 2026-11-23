package com.ssafy.apseogage.financial.ai.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.ai.summary.application.DiagnosticsSummaryService;
import com.ssafy.apseogage.financial.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.financial.ai.summary.application.MetricAssembler;
import com.ssafy.apseogage.financial.ai.summary.application.SummaryGenerationException;
import com.ssafy.apseogage.financial.ai.summary.application.SummaryGenerator;
import com.ssafy.apseogage.financial.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.financial.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.financial.ai.summary.domain.DiagnosticsSummary;
import com.ssafy.apseogage.financial.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.financial.ai.summary.domain.SafeContext;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryPeriod;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryStatus;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 조회 → 생성 → 검증 → 조립 전 과정.
 *
 * <p><b>Docker 가 필요하지 않다.</b> {@code TwinReadTool} 은 통합 테스트로 이미 검증했고
 * ({@code TwinReadToolIntegrationTest}), 이 테스트는 그 payload 를 입력으로 받는다.
 *
 * <p>{@link SummaryGenerator} 를 Fake 로 바꿔 <b>환각·예측값·장애·타임아웃·빈 응답을
 * 모두 주입</b>한다 — 실제 LLM 보다 재현성 있게 검증된다.
 */
class DiagnosticsSummaryServiceTest {

	@Test
	void decimalSuffixMismatchDiscardsTextButKeepsMetrics() {
		var data = payload();
		data.put("netCashFlow", 50_000L);
		DiagnosticsSummary result = service(data, ctx -> new GeneratedSummary(
				"순현금흐름은 1.5만원입니다.", List.of(), List.of())).summarize(CONTEXT, MONTH);
		assertThat(result.status()).isEqualTo(SummaryStatus.DISCARDED);
		assertThat(result.headline()).isNull();
		assertThat(result.body()).isNull();
		assertThat(result.metrics()).anySatisfy(metric ->
				assertThat(metric.value()).isEqualByComparingTo("50000"));
	}

	private static final YearMonth MONTH = YearMonth.of(2026, 8);

	private static final AiRequestContext CONTEXT = new AiRequestContext(
			10L, 20L, 30L, null, ToolBasis.ofTwin(18L), false,
			Map.of(CapabilityCode.STORE_FINANCIAL_READ, CapabilityStatus.AVAILABLE));

	/** {@code TwinReadTool} 이 실제로 돌려주는 모양의 payload. */
	private static Map<String, Object> payload() {
		Map<String, Object> p = new LinkedHashMap<>();
		p.put("month", "2026-08");
		p.put("cashIn", 40_000_000L);
		p.put("cashOut", 38_760_000L);
		p.put("netCashFlow", 1_240_000L);
		p.put("currentCashBalance", 8_700_000L);
		p.put("sales", 32_400_000L);
		p.put("materialCost", 8_262_000L);
		p.put("materialCostRatio", 25.5);
		p.put("twinVersion", 18L);
		p.put("asOf", OffsetDateTime.of(2026, 9, 1, 9, 0, 0, 0, ZoneOffset.ofHours(9)));
		p.put("sourceSyncedAt", OffsetDateTime.of(2026, 9, 1, 8, 55, 0, 0, ZoneOffset.ofHours(9)));
		p.put("confidenceLevel", "HIGH");
		p.put("dataCoverageDays", 45);
		p.put("unclassifiedTransactionCount", 3);
		p.put("unmatchedSettlementCount", 0);
		return p;
	}

	/** payload 를 그대로 돌려주는 Fake Tool. */
	private static ReadOnlyTool tool(Map<String, Object> result) {
		return new ReadOnlyTool() {
			@Override
			public ToolCode code() {
				return ToolCode.TWIN_SUMMARY_READ;
			}

			@Override
			public Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
				return result;
			}
		};
	}

	private static DiagnosticsSummaryService service(
			Map<String, Object> toolResult, Function<SafeContext, GeneratedSummary> generator) {

		return new DiagnosticsSummaryService(
				List.of(tool(toolResult)),
				new MetricAssembler(),
				java.util.Optional.of(generator::apply),
				new SummaryVerifier(new FigureExtractor()),
				new SafetyPolicyGuard());
	}

	/** AI Service 미연동 — SummaryGenerator 빈이 없는 상태. */
	private static DiagnosticsSummaryService withoutGenerator(Map<String, Object> toolResult) {
		return new DiagnosticsSummaryService(
				List.of(tool(toolResult)),
				new MetricAssembler(),
				java.util.Optional.empty(),
				new SummaryVerifier(new FigureExtractor()),
				new SafetyPolicyGuard());
	}

	@Nested
	@DisplayName("정상 흐름")
	class Verified {

		@Test
		@DisplayName("숫자가 모두 일치하면 VERIFIED 이고 문장이 담긴다")
		void verified() {
			DiagnosticsSummary result = service(payload(), ctx -> new GeneratedSummary(
					"8월은 순현금흐름이 1,240,000원 늘었습니다.",
					List.of("매출은 32,400,000원입니다.", "재료비 비중은 25.5%입니다."),
					List.of("미분류 거래 3건은 요약에 반영되지 않았습니다.")))
					.summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.VERIFIED);
			assertThat(result.headline()).contains("1,240,000원");
			assertThat(result.body()).hasSize(2);
			assertThat(result.limitations()).hasSize(1);
			assertThat(result.notice()).isNull();
			assertThat(result.verification().mismatchCount()).isZero();
			// 숫자 4개 + 헤드라인의 "8월" 1개. 달도 확정 수치의 기간과 대조된다.
			assertThat(result.verification().checkedFigures()).isEqualTo(5);
		}

		@Test
		@DisplayName("basis 에 Twin 버전과 기준 시각이 담긴다 (FR-AI-014)")
		void basis() {
			DiagnosticsSummary result = service(payload(), ctx -> new GeneratedSummary(
					"순현금흐름 1,240,000원.", List.of(), List.of())).summarize(CONTEXT, MONTH);

			assertThat(result.basis().twinVersion()).isEqualTo(18L);
			assertThat(result.basis().asOf().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
			assertThat(result.basis().sourceSyncedAt()).isNotNull();
		}

		@Test
		@DisplayName("coverage 는 0이어도 담긴다 (감추면 요약이 거짓이 된다)")
		void coverageAlwaysPresent() {
			DiagnosticsSummary result = service(payload(), ctx -> new GeneratedSummary(
					"순현금흐름 1,240,000원.", List.of(), List.of())).summarize(CONTEXT, MONTH);

			assertThat(result.coverage().unclassifiedTransactionCount()).isEqualTo(3);
			assertThat(result.coverage().unmatchedSettlementCount()).isZero();
		}

		@Test
		@DisplayName("metrics 는 Tool payload 에서만 조립된다 (Spec 설계 5)")
		void metricsFromToolOnly() {
			DiagnosticsSummary result = service(payload(), ctx -> new GeneratedSummary(
					"순현금흐름 1,240,000원.", List.of(), List.of())).summarize(CONTEXT, MONTH);

			assertThat(result.metrics())
					.extracting(m -> m.code())
					.contains("NET_CASH_FLOW", "SALES", "MATERIAL_COST",
							"MATERIAL_COST_RATIO", "CURRENT_CASH_BALANCE",
							"UNCLASSIFIED_TRANSACTION_COUNT", "DATA_COVERAGE_DAYS");
			assertThat(MetricAssembler.valueOf(result.metrics(), "NET_CASH_FLOW"))
					.isEqualByComparingTo("1240000");
		}

		@Test
		@DisplayName("매출이 0이면 materialCostRatio 지표를 만들지 않는다")
		void noRatioWhenNoSales() {
			Map<String, Object> p = payload();
			p.put("sales", 0L);
			p.put("materialCostRatio", null);

			DiagnosticsSummary result = service(p, ctx -> new GeneratedSummary(
					"순현금흐름 1,240,000원.", List.of(), List.of())).summarize(CONTEXT, MONTH);

			assertThat(result.metrics()).extracting(m -> m.code())
					.doesNotContain("MATERIAL_COST_RATIO");
		}
	}

	/**
	 * 지정한 순서대로 요약을 내놓고 호출 횟수·입력을 기록하는 Generator.
	 *
	 * <p>목록보다 많이 불리면 마지막 것을 계속 낸다 — "3차가 없다"를 호출 횟수로 검증한다.
	 */
	private static final class ScriptedGenerator
			implements Function<SafeContext, GeneratedSummary> {

		private final List<GeneratedSummary> scripted;
		private final List<SafeContext> received = new java.util.ArrayList<>();

		private ScriptedGenerator(GeneratedSummary... scripted) {
			this.scripted = List.of(scripted);
		}

		@Override
		public GeneratedSummary apply(SafeContext context) {
			received.add(context);
			return scripted.get(Math.min(received.size() - 1, scripted.size() - 1));
		}

		int calls() {
			return received.size();
		}

		SafeContext lastContext() {
			return received.get(received.size() - 1);
		}
	}

	@Nested
	@DisplayName("재생성 (S15P21A308-298)")
	class Regeneration {

		@Test
		@DisplayName("1차가 통과하면 생성기를 한 번만 부른다 — 정상 응답에 추가 비용이 없다")
		void noRetryWhenFirstPasses() {
			ScriptedGenerator generator = new ScriptedGenerator(new GeneratedSummary(
					"8월은 순현금흐름이 1,240,000원 늘었습니다.", List.of(), List.of()));

			DiagnosticsSummary result = service(payload(), generator).summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.VERIFIED);
			assertThat(generator.calls()).isEqualTo(1);
		}

		@Test
		@DisplayName("1차 불일치 → 재생성이 맞으면 VERIFIED 다")
		void retrySucceeds() {
			ScriptedGenerator generator = new ScriptedGenerator(
					new GeneratedSummary("순현금흐름이 9,999,999원 늘었습니다.", List.of(), List.of()),
					new GeneratedSummary("순현금흐름이 1,240,000원 늘었습니다.", List.of(), List.of()));

			DiagnosticsSummary result = service(payload(), generator).summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.VERIFIED);
			assertThat(generator.calls()).isEqualTo(2);
		}

		@Test
		@DisplayName("재생성도 어긋나면 폐기하고 3차는 없다")
		void retryExhausted() {
			ScriptedGenerator generator = new ScriptedGenerator(new GeneratedSummary(
					"순현금흐름이 9,999,999원 늘었습니다.", List.of(), List.of()));

			DiagnosticsSummary result = service(payload(), generator).summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(generator.calls()).as("최대 2회다").isEqualTo(2);
			// 수치는 남는다 (FR-AI-013).
			assertThat(result.metrics()).isNotEmpty();
		}

		@Test
		@DisplayName("재생성 요청에 어긋난 지표 코드만 실리고 값은 실리지 않는다")
		void retryCarriesCodesNotValues() {
			ScriptedGenerator generator = new ScriptedGenerator(new GeneratedSummary(
					"순현금흐름이 9,999,999원 늘었습니다.", List.of(), List.of()));

			service(payload(), generator).summarize(CONTEXT, MONTH);

			SafeContext retry = generator.lastContext();
			assertThat(retry.isRetry()).isTrue();
			assertThat(retry.mismatched()).isNotEmpty();
			assertThat(retry.mismatched()).allSatisfy(code ->
					assertThat(code).doesNotContain("9,999,999").doesNotContain("9999999"));
		}

		@Test
		@DisplayName("숫자 불일치와 안전 위반이 겹치면 재생성하지 않고 폐기한다")
		void simultaneousMismatchAndSafetyIsNotRetried() {
			// 숫자 불일치는 재생성 대상이고 안전 위반은 폐기 대상이다. 순서를 숫자 먼저로
			// 두면 안전 위반 문장을 한 번 더 만들게 된다 — 폐기가 우선이다.
			ScriptedGenerator generator = new ScriptedGenerator(new GeneratedSummary(
					"8월은 순현금흐름이 999,999,999원 늘었습니다.",
					List.of("사업자대출을 알아보세요."), List.of()));

			DiagnosticsSummary result = service(payload(), generator).summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(generator.calls()).as("재생성하지 않는다").isEqualTo(1);
			assertThat(result.notice()).contains("안내 기준");
			// 폐기해도 숫자 불일치 사실은 결과에 남는다 — 운영이 원인을 가릴 수 있어야 한다.
			assertThat(result.verification().passed()).isFalse();
		}

		@Test
		@DisplayName("안전정책 위반은 재생성하지 않는다 — 같은 성향이 재현된다")
		void safetyViolationIsNotRetried() {
			ScriptedGenerator generator = new ScriptedGenerator(new GeneratedSummary(
					"8월은 순현금흐름이 1,240,000원 늘었습니다.",
					List.of("사업자대출을 알아보세요."), List.of()));

			DiagnosticsSummary result = service(payload(), generator).summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(generator.calls()).as("재생성하지 않는다").isEqualTo(1);
			assertThat(result.notice()).contains("안내 기준");
		}
	}

	@Nested
	@DisplayName("폐기 흐름 — AI 가 틀린 숫자를 말했다")
	class Discarded {

		@Test
		@DisplayName("숫자가 어긋나면 DISCARDED 이고 문장은 null, 수치는 남는다")
		void discarded() {
			DiagnosticsSummary result = service(payload(), ctx -> new GeneratedSummary(
					"8월은 순현금흐름이 9,999,999원 늘었습니다.", List.of(), List.of()))
					.summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(result.headline()).isNull();
			assertThat(result.body()).isNull();
			// 수치는 남는다. 화면이 계속 동작해야 한다 (FR-AI-013).
			assertThat(result.metrics()).isNotEmpty();
			assertThat(result.basis()).isNotNull();
			assertThat(result.notice()).isNotBlank();
			assertThat(result.verification().mismatchCount()).isEqualTo(1);
		}

		@Test
		@DisplayName("폐기 시 한계 문구도 함께 버린다 (근거가 없다)")
		void limitationsDropped() {
			DiagnosticsSummary result = service(payload(), ctx -> new GeneratedSummary(
					"순현금흐름이 9,999,999원 늘었습니다.", List.of(),
					List.of("미분류 거래 3건은 반영되지 않았습니다.")))
					.summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(result.limitations()).isEmpty();
		}

		@Test
		@DisplayName("숫자가 맞아도 금융상품을 권유하면 폐기한다 (FR-AI-011)")
		void safetyDiscarded() {
			// 인용한 숫자는 전부 확정 수치다 — 교차검증만으로는 통과한다.
			DiagnosticsSummary result = service(payload(), ctx -> new GeneratedSummary(
					"8월은 순현금흐름이 1,240,000원 늘었습니다.",
					List.of("사업자대출을 알아보세요."), List.of()))
					.summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(result.headline()).isNull();
			// 수치는 남는다 (FR-AI-013).
			assertThat(result.metrics()).isNotEmpty();
			// 숫자는 맞았으므로 불일치는 0이다. 폐기 사유가 다르다는 증거다.
			assertThat(result.verification().mismatchCount()).isZero();
			assertThat(result.notice()).contains("안내 기준");
		}

		@Test
		@DisplayName("대출 상환을 설명하는 정상 문장은 막지 않는다 (오탐 방지)")
		void loanRepaymentDescriptionSurvives() {
			DiagnosticsSummary result = service(payload(), ctx -> new GeneratedSummary(
					"8월은 순현금흐름이 1,240,000원 늘었습니다.",
					List.of("대출 상환이 8월에 몰려 있습니다."), List.of()))
					.summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.VERIFIED);
		}

		@Test
		@DisplayName("예측값을 넣으면 폐기된다 (Spec E2)")
		void forecastDiscarded() {
			DiagnosticsSummary result = service(payload(), ctx -> new GeneratedSummary(
					"순현금흐름이 1,240,000원 늘었습니다.",
					List.of("다음 달 예상 매출은 35,000,000원입니다."), List.of()))
					.summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.DISCARDED);
		}

		@Test
		@DisplayName("근거 숫자가 없는 문장도 폐기된다 (Spec 설계 2)")
		void noFiguresDiscarded() {
			DiagnosticsSummary result = service(payload(), ctx -> new GeneratedSummary(
					"이번 달은 전반적으로 어려운 달이었습니다.", List.of(), List.of()))
					.summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(result.verification().checkedFigures()).isZero();
		}
	}

	@Nested
	@DisplayName("미제공 흐름 — AI 장애가 화면을 막지 않는다 (FR-AI-013, Spec 설계 6)")
	class Unavailable {

		@Test
		@DisplayName("생성기가 예외를 던지면 UNAVAILABLE 이고 수치는 남는다")
		void generatorThrows() {
			DiagnosticsSummary result = service(payload(), ctx -> {
				throw new SummaryGenerationException("AI 응답 실패");
			}).summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
			assertThat(result.headline()).isNull();
			assertThat(result.metrics()).isNotEmpty();
			assertThat(result.basis().twinVersion()).isEqualTo(18L);
			assertThat(result.notice()).isNotBlank();
		}

		@Test
		@DisplayName("예상 못 한 런타임 예외도 화면을 막지 않는다")
		void anyRuntimeException() {
			DiagnosticsSummary result = service(payload(), ctx -> {
				throw new IllegalStateException("커넥션 풀 고갈");
			}).summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
			assertThat(result.metrics()).isNotEmpty();
		}

		@Test
		@DisplayName("타임아웃도 UNAVAILABLE 이다 (503 이 아니다)")
		void timeout() {
			DiagnosticsSummary result = service(payload(), ctx -> {
				throw new SummaryGenerationException(
						"예산 초과", new java.util.concurrent.TimeoutException());
			}).summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
			assertThat(result.metrics()).isNotEmpty();
		}

		@Test
		@DisplayName("빈 문장을 정상처럼 통과시키지 않는다")
		void blankSummary() {
			DiagnosticsSummary result = service(payload(),
					ctx -> new GeneratedSummary("   ", List.of("", "  "), List.of()))
					.summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
		}

		@Test
		@DisplayName("생성기가 null 을 돌려줘도 죽지 않는다")
		void nullSummary() {
			DiagnosticsSummary result = service(payload(), ctx -> null).summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
		}

		@Test
		@DisplayName("AI Service 미연동이면 UNAVAILABLE 이고 수치는 정상 반환된다")
		void generatorNotWired() {
			// 구현체가 없을 때 Fake 를 기본 빈으로 두면 운영에 가짜 요약이 나간다.
			// 미연동은 오류가 아니라 "아직 안 된 것" 이다 (S15P21A308-340 과 같은 원칙).
			DiagnosticsSummary result = withoutGenerator(payload()).summarize(CONTEXT, MONTH);

			assertThat(result.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
			assertThat(result.headline()).isNull();
			assertThat(result.metrics()).isNotEmpty();
			assertThat(result.basis().twinVersion()).isEqualTo(18L);
			assertThat(result.coverage().unclassifiedTransactionCount()).isEqualTo(3);
			assertThat(result.notice()).isNotBlank();
		}

		@Test
		@DisplayName("미연동 상태에서도 확정 Twin 이 없으면 TWIN_NOT_READY 다")
		void notWiredButNoTwin() {
			// 미연동을 이유로 근거 없는 응답을 만들지 않는다.
			assertThatThrownBy(() -> withoutGenerator(Map.of()).summarize(CONTEXT, MONTH))
					.isInstanceOf(BusinessException.class);
		}
	}

	@Nested
	@DisplayName("근거가 없으면 요약하지 않는다")
	class NoBasis {

		@Test
		@DisplayName("확정 Twin 이 없으면 TWIN_NOT_READY 다 (0원 요약을 만들지 않는다)")
		void twinNotReady() {
			assertThatThrownBy(() -> service(Map.of(), ctx -> new GeneratedSummary(
					"요약", List.of(), List.of())).summarize(CONTEXT, MONTH))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.TWIN_NOT_READY);
		}
	}

	@Nested
	@DisplayName("Safe Context — LLM 에 넘어가는 것 (NFR-034, FR-AI-019)")
	class SafeContextBoundary {

		@Test
		@DisplayName("생성기가 받는 값은 집계 수치뿐이다")
		void onlyAggregates() {
			AtomicReference<SafeContext> captured = new AtomicReference<>();

			service(payload(), ctx -> {
				captured.set(ctx);
				return new GeneratedSummary("순현금흐름 1,240,000원.", List.of(), List.of());
			}).summarize(CONTEXT, MONTH);

			SafeContext ctx = captured.get();
			assertThat(ctx.month()).isEqualTo(MONTH);
			assertThat(ctx.metrics()).isNotEmpty();
			assertThat(ctx.unclassifiedCount()).isEqualTo(3);
			assertThat(ctx.confidenceLevel()).isEqualTo("HIGH");

			// 원문 거래·계좌번호를 담을 필드 자체가 없다. 타입이 경계를 강제한다.
			// mismatched 는 재생성용 **지표 코드**만 담는다 — 값도 원문도 담지 않는다.
			assertThat(SafeContext.class.getRecordComponents())
					.extracting(java.lang.reflect.RecordComponent::getName)
					.containsExactlyInAnyOrder("month", "metrics", "unclassifiedCount",
							"unmatchedCount", "dataCoverageDays", "confidenceLevel",
							"mismatched", "retry", "period");
			// period 는 MONTH·YEAR 두 값뿐인 enum 이다 — 자유 텍스트를 실을 자리가 아니다.
			assertThat(SafeContext.class.getRecordComponents())
					.filteredOn(c -> c.getName().equals("period"))
					.extracting(java.lang.reflect.RecordComponent::getType)
					.containsExactly(SummaryPeriod.class);
			// retry는 값이나 원문을 담지 않는 내부 호출 상태이며 HTTP 본문에는 싣지 않는다.
			assertThat(SafeContext.class.getRecordComponents())
					.filteredOn(c -> c.getName().equals("retry"))
					.extracting(java.lang.reflect.RecordComponent::getType)
					.containsExactly(boolean.class);

			// 첫 시도에는 비어 있다.
			assertThat(ctx.isRetry()).isFalse();
		}

		@Test
		@DisplayName("어긋난 코드를 특정하지 못한 재생성도 재생성이다")
		void retryWithoutCodesIsStillRetry() {
			SafeContext first = new SafeContext(MONTH, List.of(), 0, 0, null, "HIGH");
			assertThat(first.isRetry()).isFalse();

			// 검증이 불일치를 잡았어도 지표 코드를 못 고르는 경우가 있다. 그때도 2차
			// 시도이므로 어댑터는 짧은 상한과 수정 지시를 써야 한다 — 그 근거가
			// mismatched 목록의 크기가 아니라 이 flag 다.
			SafeContext retry = first.retryWith(List.of());
			assertThat(retry.isRetry()).isTrue();
			assertThat(retry.mismatched()).isEmpty();

			assertThat(first.retryWith(List.of("NET_CASHFLOW")).isRetry()).isTrue();
		}

		@Test
		@DisplayName("LLM 이 보는 숫자와 대조하는 숫자가 같은 출처다")
		void sameSource() {
			AtomicReference<SafeContext> captured = new AtomicReference<>();

			DiagnosticsSummary result = service(payload(), ctx -> {
				captured.set(ctx);
				return new GeneratedSummary("순현금흐름 1,240,000원.", List.of(), List.of());
			}).summarize(CONTEXT, MONTH);

			// 같은 출처라서 LLM 이 값을 바꾸면 반드시 잡힌다.
			assertThat(captured.get().metrics()).isEqualTo(result.metrics());
			assertThat(captured.get().period()).isEqualTo(SummaryPeriod.MONTH);
		}
	}

	@Nested
	@DisplayName("월 요약 — 1년 월평균 비교와 입금 라벨 (Spec 2026-09-26-ai-answer-polish 5)")
	class MonthVsYearAverage {

		private static Map<String, Object> withAverage(long vsAverage, boolean inProgress) {
			Map<String, Object> p = payload();
			p.put("averageFromMonth", "2025-08");
			p.put("averageToMonth", "2026-07");
			p.put("monthlyAverageNetCashFlow", 1_240_000L - vsAverage);
			p.put("netCashFlowVsAverage", vsAverage);
			p.put("monthInProgress", inProgress);
			return p;
		}

		private static com.ssafy.apseogage.financial.ai.summary.domain.SummaryMetric metric(
				DiagnosticsSummary result, String code) {
			return result.metrics().stream().filter(m -> m.code().equals(code)).findFirst().orElseThrow();
		}

		@Test
		@DisplayName("차이는 크기만 싣고 방향은 라벨에 적는다 — 음수면 '덜'")
		void negativeGapIsMagnitudeWithDirectionLabel() {
			DiagnosticsSummary result = withoutGenerator(withAverage(-760_000L, false))
					.summarize(CONTEXT, MONTH);

			var gap = metric(result, "NET_CASH_FLOW_VS_YEAR_AVERAGE");
			assertThat(gap.value()).isEqualByComparingTo("760000");
			assertThat(gap.label()).isEqualTo("8월 순현금흐름이 최근 1년 월평균보다 덜 남은 금액");
			assertThat(gap.from()).isEqualTo(java.time.LocalDate.of(2026, 8, 1));
			var average = metric(result, "MONTHLY_AVERAGE_NET_CASH_FLOW");
			assertThat(average.value()).isEqualByComparingTo("2000000");
			assertThat(average.from()).isEqualTo(java.time.LocalDate.of(2025, 8, 1));
			assertThat(average.to()).isEqualTo(java.time.LocalDate.of(2026, 7, 31));
		}

		@Test
		@DisplayName("양수면 '더', 진행 중인 달이면 라벨에 밝힌다")
		void positiveGapInProgress() {
			DiagnosticsSummary result = withoutGenerator(withAverage(500_000L, true))
					.summarize(CONTEXT, MONTH);

			assertThat(metric(result, "NET_CASH_FLOW_VS_YEAR_AVERAGE").label())
					.isEqualTo("8월 순현금흐름이 최근 1년 월평균보다 더 남은 금액(이번 달은 아직 진행 중)");
		}

		@Test
		@DisplayName("차이가 0이거나 비교 근거가 없으면 차이 지표를 싣지 않는다")
		void noGapMetricWhenZeroOrAbsent() {
			assertThat(withoutGenerator(withAverage(0L, false)).summarize(CONTEXT, MONTH).metrics())
					.extracting(m -> m.code())
					.contains("MONTHLY_AVERAGE_NET_CASH_FLOW")
					.doesNotContain("NET_CASH_FLOW_VS_YEAR_AVERAGE");
			assertThat(withoutGenerator(payload()).summarize(CONTEXT, MONTH).metrics())
					.extracting(m -> m.code())
					.doesNotContain("MONTHLY_AVERAGE_NET_CASH_FLOW", "NET_CASH_FLOW_VS_YEAR_AVERAGE");
		}

		@Test
		@DisplayName("통장 기준 매출은 '입금' 으로 부른다 — POS 매출로 읽히지 않게")
		void depositSalesIsCalledDeposit() {
			DiagnosticsSummary result = withoutGenerator(payload()).summarize(CONTEXT, MONTH);

			assertThat(metric(result, "SALES").label()).isEqualTo("가게 입금(통장 기준)");
			assertThat(metric(result, "MATERIAL_COST_RATIO").label()).isEqualTo("가게 입금 대비 재료비 비중");
		}

		@Test
		@DisplayName("사장님 말투 요약이 차이 금액을 그대로 쓰면 통과, 부호를 붙여 옮기면 폐기")
		void verifierChecksTheGap() {
			DiagnosticsSummary ok = service(withAverage(-760_000L, false), ctx -> new GeneratedSummary(
					"8월에는 1,240,000원이 남았어요.",
					List.of("최근 1년 월평균보다 760,000원 덜 남았어요."), List.of()))
					.summarize(CONTEXT, MONTH);
			assertThat(ok.status()).isEqualTo(SummaryStatus.VERIFIED);

			DiagnosticsSummary wrong = service(withAverage(-760_000L, false), ctx -> new GeneratedSummary(
					"8월에는 1,240,000원이 남았어요.",
					List.of("최근 1년 월평균과 비교하면 -760,000원이에요."), List.of()))
					.summarize(CONTEXT, MONTH);
			assertThat(wrong.status()).isEqualTo(SummaryStatus.DISCARDED);
		}
	}

	@Nested
	@DisplayName("최근 1년 요약 (OQ-065)")
	class Year {

		/** {@code TwinReadTool} 의 YEAR payload 모양. */
		private static Map<String, Object> yearPayload() {
			Map<String, Object> p = new LinkedHashMap<>();
			p.put("period", "YEAR");
			p.put("fromMonth", "2025-10");
			p.put("month", "2026-09");
			p.put("yearCashIn", 120_000_000L);
			p.put("yearCashOut", 110_000_000L);
			p.put("yearNetCashFlow", 10_000_000L);
			p.put("averageFromMonth", "2025-09");
			p.put("averageToMonth", "2026-08");
			p.put("monthlyAverageCashIn", 10_000_000L);
			p.put("monthlyAverageCashOut", 9_200_000L);
			p.put("monthlyAverageNetCashFlow", 800_000L);
			p.put("bestCashIn", 14_000_000L);
			p.put("bestCashInMonth", "2026-03");
			p.put("worstCashIn", 7_000_000L);
			p.put("worstCashInMonth", "2026-01");
			p.put("bestNetCashFlow", 2_500_000L);
			p.put("bestNetCashFlowMonth", "2026-03");
			p.put("worstNetCashFlow", -1_200_000L);
			p.put("worstNetCashFlowMonth", "2026-01");
			p.put("currentCashBalance", 8_700_000L);
			p.put("twinVersion", 18L);
			p.put("asOf", OffsetDateTime.of(2026, 9, 22, 9, 0, 0, 0, ZoneOffset.ofHours(9)));
			p.put("sourceSyncedAt", OffsetDateTime.of(2026, 9, 22, 8, 55, 0, 0, ZoneOffset.ofHours(9)));
			p.put("confidenceLevel", "LOW");
			p.put("dataCoverageDays", 365);
			p.put("unclassifiedTransactionCount", 0);
			p.put("unmatchedSettlementCount", 0);
			return p;
		}

		@Test
		@DisplayName("metrics 는 payload 값 그대로이고 최고·최저 달 지표의 기간은 그 달이다")
		void metricsComeFromPayload() {
			DiagnosticsSummary result = withoutGenerator(yearPayload()).summarizeYear(CONTEXT);

			assertThat(result.month()).isEqualTo(YearMonth.of(2026, 9));
			assertThat(result.metrics()).extracting(m -> m.code()).containsExactly(
					"YEAR_CASH_IN", "YEAR_CASH_OUT", "YEAR_NET_CASH_FLOW",
					"MONTHLY_AVERAGE_CASH_IN", "MONTHLY_AVERAGE_CASH_OUT", "MONTHLY_AVERAGE_NET_CASH_FLOW",
					"BEST_CASH_IN_MONTH", "WORST_CASH_IN_MONTH",
					"BEST_NET_CASH_FLOW_MONTH", "WORST_NET_CASH_FLOW_MONTH",
					"CURRENT_CASH_BALANCE", "UNCLASSIFIED_TRANSACTION_COUNT",
					"UNMATCHED_SETTLEMENT_COUNT", "DATA_COVERAGE_DAYS");
			assertThat(MetricAssembler.valueOf(result.metrics(), "YEAR_NET_CASH_FLOW"))
					.isEqualByComparingTo("10000000");
			var best = result.metrics().stream().filter(m -> m.code().equals("BEST_CASH_IN_MONTH")).findFirst().orElseThrow();
			assertThat(best.label()).contains("2026년 3월");
			assertThat(best.from()).isEqualTo(java.time.LocalDate.of(2026, 3, 1));
			assertThat(best.to()).isEqualTo(java.time.LocalDate.of(2026, 3, 31));
			var total = result.metrics().getFirst();
			assertThat(total.from()).isEqualTo(java.time.LocalDate.of(2025, 10, 1));
			assertThat(total.to()).isEqualTo(java.time.LocalDate.of(2026, 9, 30));
			assertThat(result.status()).isEqualTo(SummaryStatus.UNAVAILABLE);
		}

		@Test
		@DisplayName("모든 수치와 달이 맞으면 VERIFIED, 생성기는 YEAR 로 부른다")
		void verified() {
			AtomicReference<SafeContext> captured = new AtomicReference<>();
			DiagnosticsSummary result = service(yearPayload(), ctx -> {
				captured.set(ctx);
				return new GeneratedSummary(
						"최근 1년 동안 10,000,000원이 남았어요.",
						List.of("3월에 14,000,000원으로 가장 많이 들어왔고, 1월은 -1,200,000원으로 가장 빠듯했어요.",
								"한 달 평균 80만원씩 남았고 지금 잔액은 8,700,000원이에요."),
						List.of());
			}).summarizeYear(CONTEXT);

			assertThat(result.status()).isEqualTo(SummaryStatus.VERIFIED);
			assertThat(result.verification().mismatchCount()).isZero();
			assertThat(captured.get().period()).isEqualTo(SummaryPeriod.YEAR);
		}

		@Test
		@DisplayName("금액 하나가 틀리면 폐기하고 수치만 남긴다")
		void wrongAmountDiscards() {
			DiagnosticsSummary result = service(yearPayload(), ctx -> new GeneratedSummary(
					"최근 1년 동안 10,500,000원이 남았어요.", List.of(), List.of()))
					.summarizeYear(CONTEXT);

			assertThat(result.status()).isEqualTo(SummaryStatus.DISCARDED);
			assertThat(result.headline()).isNull();
			assertThat(result.metrics()).isNotEmpty();
		}

		@Test
		@DisplayName("근거에 없는 달을 말하면 폐기한다")
		void unknownMonthDiscards() {
			DiagnosticsSummary result = service(yearPayload(), ctx -> new GeneratedSummary(
					"5월에 14,000,000원으로 가장 많이 들어왔어요.", List.of(), List.of()))
					.summarizeYear(CONTEXT);

			assertThat(result.status()).isEqualTo(SummaryStatus.DISCARDED);
		}

		@Test
		@DisplayName("Twin 이 없으면 TWIN_NOT_READY")
		void noTwin() {
			assertThatThrownBy(() -> withoutGenerator(Map.of()).summarizeYear(CONTEXT))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.TWIN_NOT_READY);
		}
	}
}
