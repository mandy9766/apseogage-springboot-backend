package com.ssafy.apseogage.gateway.ai;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * AI 공개 경로의 OpenAPI 전용 계약.
 *
 * <p>이 타입들은 런타임 응답 변환에 사용하지 않는다. Gateway 는 하류의 {@code JsonNode}를
 * 그대로 전달하고, 이 클래스는 프런트 타입 생성기가 공개 필드와 중첩 구조를 알 수 있게만 한다.
 */
public final class AiPublicContract {

	private AiPublicContract() {
	}

	@Schema(types = {"null"}, name = "AiNull")
	public static final class NullValue {
		private NullValue() {
		}
	}

	public enum Retention { SESSION_ONLY }
	public enum SummaryStatus { VERIFIED, DISCARDED, UNAVAILABLE }
	public enum MetricUnit { KRW, PERCENT, COUNT, DAYS }
	public enum Role { USER, ASSISTANT }
	public enum SourceType { STORE, PLAN, EXTERNAL }
	public enum CapabilityStatus { AVAILABLE, DEGRADED, UNAVAILABLE, DISABLED_BY_USER }

	/** 외부 자료의 신선도 ({@code sources[].freshness}). */
	public enum Freshness { CURRENT, STALE }

	/** 원본 이동 링크의 종류. 내부 화면이면 {@code IN_APP}, 제공 기관 페이지면 {@code EXTERNAL}. */
	public enum NavigationKind { IN_APP, EXTERNAL }

	@Schema(name = "AiChatQuestionRequest", requiredProperties = {"content", "expectedBasis"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatQuestionRequest(
			@Schema(maxLength = 1000) String content,
			@Schema(types = {"string", "null"}) String scenarioId,
			Boolean allowExternalSources,
			ChatQuestionBasis expectedBasis,
			@ArraySchema(maxItems = 10) List<ChatTurn> history,
			@ArraySchema(maxItems = 5, arraySchema = @Schema(description =
					"직전 답변이 모은 가정 계산 계획들(collect.items 의 값). 서버가 이번 호출과 합쳐 바구니를 잇는다 — "
							+ "금액·시작 달은 서버가 다시 사장님 말로 거른다 (Spec 2026-09-27-chat-plan-basket)"))
			List<ChatActionPayloadItem> plan) {
	}

	@Schema(name = "AiChatQuestionBasis", requiredProperties = {"twinVersion"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatQuestionBasis(
			@Schema(minimum = "1") Long twinVersion,
			@Schema(types = {"integer", "null"}, format = "int64", minimum = "1")
			Long scenarioVersion) {
	}

	@Schema(name = "AiChatTurn", requiredProperties = {"role", "content"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatTurn(Role role, String content) {
	}

	@Schema(name = "AiQueryContextResponse",
			requiredProperties = {"retention", "retentionNotice", "scenario", "basis",
					"capabilities", "suggestedQuestions", "externalSourcesAvailable"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record QueryContextResponse(
			Retention retention,
			String retentionNotice,
			@Schema(implementation = Object.class, anyOf = {QueryScenario.class, NullValue.class})
			QueryScenario scenario,
			QueryBasis basis,
			List<QueryCapability> capabilities,
			List<String> suggestedQuestions,
			boolean externalSourcesAvailable) {
	}

	@Schema(name = "AiQueryScenario", requiredProperties = {"scenarioId", "name"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record QueryScenario(String scenarioId, String name) {
	}

	@Schema(name = "AiQueryBasis",
			requiredProperties = {"twinVersion", "scenarioVersion", "asOf", "stale"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record QueryBasis(
			long twinVersion,
			@Schema(types = {"integer", "null"}, format = "int64") Long scenarioVersion,
			OffsetDateTime asOf,
			boolean stale) {
	}

	@Schema(name = "AiQueryCapability",
			requiredProperties = {"code", "sourceType", "status", "reasonCode", "asOf"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record QueryCapability(
			String code,
			SourceType sourceType,
			CapabilityStatus status,
			@Schema(types = {"string", "null"}) String reasonCode,
			@Schema(types = {"string", "null"}, format = "date-time") OffsetDateTime asOf) {
	}

	@Schema(name = "AiChatAnswerResponse",
			requiredProperties = {"answer", "answerStatus", "metrics", "sources", "basis",
					"warnings", "limitations", "followUpQuestions", "notice", "elapsedMs"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatAnswerResponse(
			@Schema(types = {"string", "null"}) String answer,
			SummaryStatus answerStatus,
			List<ChatMetric> metrics,
			List<ChatSource> sources,
			ChatAnswerBasis basis,
			List<ChatWarning> warnings,
			List<String> limitations,
			List<String> followUpQuestions,
			@Schema(types = {"string", "null"}) String notice,
			long elapsedMs,
			@Schema(implementation = Object.class, anyOf = {ChatChart.class, NullValue.class},
					description = "그래프. 가정 계산·시작 달 비교·한도 찾기·상권 순위·추세·2호점 답변에만 있다")
			ChatChart chart,
			@Schema(description = "답변 아래 버튼. 화면 이동뿐이며 서버는 아무것도 저장하지 않는다")
			List<ChatAction> actions,
			@Schema(description = "답변 아래 이동 버튼. 계획 결과가 근거면 그 결과로 간다. "
					+ "경로는 화면이 만든다 — 서버는 종류와 공개 ID 만 준다. 없으면 빈 배열.")
			List<ChatLink> links,
			@Schema(implementation = Object.class, anyOf = {ChatCollect.class, NullValue.class},
					description = "가정 계산(WHAT_IF_SIMULATE·BEST_START·LIMIT) 턴에서 모은 조건. 되묻기·계산 완료 턴에만 있고 "
							+ "그 밖에는 null (Spec 2026-09-27-chat-agent-and-area-insights)")
			ChatCollect collect) {
	}

	/**
	 * 답변 그래프 — 가정 계산의 월말 잔액 (Spec 2026-09-26-ai-chat-demo-upgrade §E) ·
	 * 상권 인사이트 (Spec 2026-09-27-chat-agent-and-area-insights).
	 *
	 * <p>값은 전부 Engine·Tool 결과다. 문장이 검증에 실패해 폐기돼도 그래프는 남는다.
	 */
	@Schema(name = "AiChatChart", requiredProperties = {"kind", "months", "series", "reserve", "highlight"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatChart(
			@Schema(allowableValues = {"MONTHLY_BALANCE", "START_MONTH_COMPARISON", "AMOUNT_LIMIT",
					"AREA_RANKING", "AREA_TREND", "AREA_EXPANSION"},
					description = "MONTHLY_BALANCE·AMOUNT_LIMIT: 월말 잔액 선. START_MONTH_COMPARISON: 시작 달별 막대 "
							+ "(Spec 2026-09-26-chat-explore-tools). AREA_RANKING: 같은 구 동네 점포당 월평균 매출 순위 막대. "
							+ "AREA_TREND: 분기별 동네 점포당 월평균 vs 우리 가게 월평균 두 선. AREA_EXPANSION: 2호점 비교 후보 + "
							+ "마지막 칸 우리 동네 (Spec 2026-09-27-chat-agent-and-area-insights)") String kind,
			@Schema(description = "x축 라벨. 가정 계산은 YYYY-MM(선 그래프 12개, START_MONTH_COMPARISON 은 12개 이하). "
					+ "AREA_* 는 동 이름('역삼1동')·분기('2025년 1분기')·후보('마포구 서교동', 마지막 '우리 동네 역삼1동')")
			List<String> months,
			List<ChatChartSeries> series,
			@Schema(types = {"integer", "null"}, format = "int64",
					description = "최소 유지 잔액 선. 모르면 null. AREA_* 는 항상 null")
			Long reserve,
			@Schema(types = {"integer", "null"}, format = "int32",
					description = "months 에서 강조할 칸 인덱스(우리 동네). 없으면 null — 가정 계산·AREA_TREND 는 null")
			Integer highlight) {
	}

	@Schema(name = "AiChatChartSeries", requiredProperties = {"key", "label", "values"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatChartSeries(
			@Schema(allowableValues = {"BASELINE", "PLAN", "PLAN_MIN_BY_START", "PLAN_AT_LIMIT",
					"AREA_PER_STORE_SALES", "STORE_MONTHLY_SALES", "AREA_STORE_COUNT"}) String key,
			String label,
			@Schema(description = "months 와 같은 길이의 값. 월말 잔액·AREA_PER_STORE_SALES(점포당 월평균 매출)·"
					+ "STORE_MONTHLY_SALES(우리 가게 월평균 매출)는 원, AREA_STORE_COUNT(경쟁 점포 수)는 개") List<Long> values) {
	}

	/**
	 * 대화로 모은 계획 조건 (Spec 2026-09-27-chat-agent-and-area-insights).
	 *
	 * <p>사장님이 말한(가드를 통과한) 값만 담긴다. 서버가 찾거나 가정한 값(한도 금액·최적 시작 달 등)은 null 이다.
	 */
	@Schema(name = "AiChatCollect",
			description = "최상위 필드는 초점 계획 — 빠진 게 있는 첫 계획, 없으면 마지막 계획. "
					+ "계획 전부는 items (Spec 2026-09-27-chat-plan-basket)",
			requiredProperties = {"tool", "title", "presetId", "amount", "startMonth", "durationMonths", "missing"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatCollect(
			@Schema(allowableValues = {"WHAT_IF_SIMULATE", "WHAT_IF_BEST_START", "WHAT_IF_LIMIT"}) String tool,
			@Schema(types = {"string", "null"}) String title,
			@Schema(types = {"string", "null"}) String presetId,
			@Schema(types = {"integer", "null"}, format = "int64", description = "원. 반복 계획이면 한 달 금액") Long amount,
			@Schema(types = {"string", "null"}, description = "YYYY-MM") String startMonth,
			@Schema(types = {"integer", "null"}, format = "int32") Integer durationMonths,
			@ArraySchema(schema = @Schema(allowableValues = {"WHAT", "AMOUNT", "START_MONTH"}),
					arraySchema = @Schema(description = "그 도구가 요구하는 것 중 빠진 것. 계산 완료면 빈 배열"))
			List<String> missing,
			@ArraySchema(arraySchema = @Schema(description = "함께 모은 계획 전부. 늘 1개 이상 — 계획 하나면 최상위와 같은 원소 하나. "
					+ "시작 달 찾기·한도 찾기는 계획 하나 (Spec 2026-09-27-chat-plan-basket)"))
			List<ChatCollectItem> items) {
	}

	/** 모은 계획 하나 (Spec 2026-09-27-chat-plan-basket). 뜻은 {@link ChatCollect} 최상위 필드와 같다. */
	@Schema(name = "AiChatCollectItem",
			requiredProperties = {"title", "presetId", "amount", "startMonth", "durationMonths", "missing"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatCollectItem(
			@Schema(types = {"string", "null"}) String title,
			@Schema(types = {"string", "null"}) String presetId,
			@Schema(types = {"integer", "null"}, format = "int64", description = "원. 반복 계획이면 한 달 금액") Long amount,
			@Schema(types = {"string", "null"}, description = "YYYY-MM") String startMonth,
			@Schema(types = {"integer", "null"}, format = "int32") Integer durationMonths,
			@ArraySchema(schema = @Schema(allowableValues = {"WHAT", "AMOUNT", "START_MONTH"}),
					arraySchema = @Schema(description = "이 계획에서 빠진 것. 계산 완료면 빈 배열"))
			List<String> missing) {
	}

	@Schema(name = "AiChatAction", requiredProperties = {"type", "label", "payload"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatAction(
			@Schema(allowableValues = {"OPEN_SIMULATION"}) String type,
			String label,
			ChatActionPayload payload) {
	}

	/**
	 * 사장님이 말한 카드 초안. 모르는 값은 null 이다 — 추정해서 채우지 않는다.
	 * 최상위 필드는 첫 카드, 함께 계산한 카드 전부는 items (Spec 2026-09-27-chat-plan-basket).
	 */
	@Schema(name = "AiChatActionPayload",
			requiredProperties = {"presetId", "title", "amount", "startMonth", "durationMonths"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatActionPayload(
			@Schema(types = {"string", "null"}) String presetId,
			@Schema(types = {"string", "null"}) String title,
			@Schema(types = {"integer", "null"}, format = "int64") Long amount,
			@Schema(types = {"string", "null"}) String startMonth,
			@Schema(types = {"integer", "null"}, format = "int32") Integer durationMonths,
			@ArraySchema(arraySchema = @Schema(description = "화면이 채울 카드 전부. 늘 1개 이상 — 카드 하나면 최상위와 같은 원소 하나 "
					+ "(Spec 2026-09-27-chat-plan-basket)"))
			List<ChatActionPayloadItem> items) {
	}

	/** 카드 초안 한 장 (Spec 2026-09-27-chat-plan-basket). 뜻은 {@link ChatActionPayload} 최상위 필드와 같다. */
	@Schema(name = "AiChatActionPayloadItem",
			requiredProperties = {"presetId", "title", "amount", "startMonth", "durationMonths"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatActionPayloadItem(
			@Schema(types = {"string", "null"}) String presetId,
			@Schema(types = {"string", "null"}) String title,
			@Schema(types = {"integer", "null"}, format = "int64") Long amount,
			@Schema(types = {"string", "null"}) String startMonth,
			@Schema(types = {"integer", "null"}, format = "int32") Integer durationMonths) {
	}

	/** 결과 화면 이동 버튼 (Spec 2026-09-26 C3). */
	@Schema(name = "AiChatLink", requiredProperties = {"type", "resultId", "label"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatLink(
			@Schema(allowableValues = {"RESULT"}) String type,
			String resultId,
			String label) {
	}

	/**
	 * 답변이 근거로 쓴 확정 수치 하나.
	 *
	 * <p><b>{@code sourceIds} 는 이 지표가 실제로 온 곳만 가리킨다</b>
	 * ({@code S15P21A308-454}). 예전에는 모든 지표가 답변의 모든 출처를 가리켜
	 * "현재 현금 잔액 · 내 가게 금융 데이터 · 계획 계산 결과" 처럼 틀린 출처가
	 * 붙었다 — {@code FR-AI-018} 이 요구하는 구분이 되지 않았다.
	 */
	@Schema(name = "AiChatMetric",
			requiredProperties = {"code", "label", "value", "unit", "period", "sourceIds",
					"cited"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatMetric(
			String code,
			String label,
			BigDecimal value,
			MetricUnit unit,
			MetricPeriod period,
			List<String> sourceIds,
			@Schema(description = "답변 문장이 이 수치를 실제로 인용했는지. "
					+ "화면은 인용된 것을 먼저 보이고 나머지를 접는다.")
			boolean cited) {
	}

	@Schema(name = "AiMetricPeriod", requiredProperties = {"from", "to"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record MetricPeriod(LocalDate from, LocalDate to) {
	}

	/**
	 * 답변 근거 하나.
	 *
	 * <p><b>{@code reference} 와 {@code provider} 이하는 서로 배타적이다.</b> 내부 근거
	 * ({@code STORE}/{@code PLAN})는 {@code reference} 가 차고 외부 증적이 {@code null} 이며,
	 * {@code EXTERNAL} 은 그 반대다. 둘을 한 배열에 섞어도 프런트가 {@code type} 으로 구분한다
	 * ({@code FR-AI-018}).
	 *
	 * <p><b>외부 증적을 생략 가능한 필드로 두지 않는다.</b> {@code BR-045} 는 제공 기관·지역·
	 * 기간·갱신 시점의 표시를 조건이 아니라 의무로 둔다. 필드가 있는데 값이 없는 것과, 필드
	 * 자체가 없어 프런트가 표시할 수 없는 것은 다르다 — 후자는 계약 위반이다.
	 *
	 * <p>{@code navigation.href} 는 <b>Backend 가 만든 값만</b> 나간다. 외부 링크는 적재 시
	 * 참조 테이블에 고정한 URL 이고, LLM 이 만든 문자열을 쓰지 않는다 (AI-11 계약 §응답 규칙).
	 */
	@Schema(name = "AiChatSource",
			requiredProperties = {"sourceId", "type", "label", "reference", "provider",
					"dataset", "region", "period", "updatedAt", "retrievedAt",
					"freshness", "navigation"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatSource(
			String sourceId,
			SourceType type,
			String label,
			@Schema(implementation = Object.class, anyOf = {ChatReference.class, NullValue.class})
			ChatReference reference,
			@Schema(types = {"string", "null"}) String provider,
			@Schema(types = {"string", "null"}) String dataset,
			@Schema(implementation = Object.class, anyOf = {ChatRegion.class, NullValue.class})
			ChatRegion region,
			@Schema(implementation = Object.class, anyOf = {MetricPeriod.class, NullValue.class})
			MetricPeriod period,
			@Schema(types = {"string", "null"}, format = "date-time") OffsetDateTime updatedAt,
			@Schema(types = {"string", "null"}, format = "date-time") OffsetDateTime retrievedAt,
			@Schema(implementation = Object.class, anyOf = {Freshness.class, NullValue.class})
			Freshness freshness,
			@Schema(implementation = Object.class,
					anyOf = {ChatNavigation.class, NullValue.class})
			ChatNavigation navigation) {
	}

	/** 외부 자료의 기준 지역 ({@code BR-045}). 행정동코드와 표시 이름이다. */
	@Schema(name = "AiChatRegion", requiredProperties = {"code", "name"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatRegion(
			String code,
			@Schema(types = {"string", "null"}) String name) {
	}

	/** 원본으로 이동하는 링크. */
	@Schema(name = "AiChatNavigation", requiredProperties = {"kind", "href", "label"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatNavigation(
			NavigationKind kind,
			String href,
			@Schema(types = {"string", "null"}) String label) {
	}

	@Schema(name = "AiChatReference",
			requiredProperties = {"resourceType", "referenceId", "version"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatReference(
			String resourceType,
			String referenceId,
			@Schema(types = {"integer", "null"}, format = "int64") Long version) {
	}

	@Schema(name = "AiChatAnswerBasis", requiredProperties = {"twinVersion", "scenarioVersion"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatAnswerBasis(
			long twinVersion,
			@Schema(types = {"integer", "null"}, format = "int64") Long scenarioVersion) {
	}

	@Schema(name = "AiChatWarning", requiredProperties = {"code", "capabilityCode", "retryable"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ChatWarning(
			String code,
			@Schema(types = {"string", "null"}) String capabilityCode,
			boolean retryable) {
	}

	@Schema(name = "AiResultExplanationResponse",
			requiredProperties = {"resultId", "explanationStatus", "when", "howMuch", "why",
					"whatIf", "basis", "verification", "limitations", "notice"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ResultExplanationResponse(
			String resultId,
			SummaryStatus explanationStatus,
			@Schema(types = {"string", "null"}) String when,
			@Schema(types = {"string", "null"}) String howMuch,
			List<ExplanationCause> why,
			@Schema(types = {"string", "null"}) String whatIf,
			ExplanationBasis basis,
			Verification verification,
			List<String> limitations,
			@Schema(types = {"string", "null"}) String notice) {
	}

	@Schema(name = "AiExplanationCause",
			requiredProperties = {"cardId", "label", "impactAmount", "share"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ExplanationCause(
			@Schema(types = {"string", "null"}) String cardId,
			String label,
			long impactAmount,
			BigDecimal share) {
	}

	@Schema(name = "AiExplanationBasis",
			requiredProperties = {"twinVersion", "scenarioVersion", "engineVersion", "dataSyncedAt",
					"assumptions"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record ExplanationBasis(
			long twinVersion,
			@Schema(types = {"integer", "null"}, format = "int64") Long scenarioVersion,
			String engineVersion,
			OffsetDateTime dataSyncedAt,
			List<String> assumptions) {
	}

	@Schema(name = "AiVerification", requiredProperties = {"checkedFigures", "mismatchCount"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record Verification(int checkedFigures, int mismatchCount) {
	}

	@Schema(name = "AiDiagnosticsSummaryResponse",
			requiredProperties = {"month", "summaryStatus", "headline", "body", "metrics", "basis",
					"coverage", "limitations", "notice", "verification"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record DiagnosticsSummaryResponse(
			String month,
			SummaryStatus summaryStatus,
			@Schema(types = {"string", "null"}) String headline,
			@Schema(types = {"array", "null"}) List<String> body,
			List<DiagnosticsMetric> metrics,
			DiagnosticsBasis basis,
			DiagnosticsCoverage coverage,
			List<String> limitations,
			@Schema(types = {"string", "null"}) String notice,
			Verification verification) {
	}

	@Schema(name = "AiDiagnosticsMetric",
			requiredProperties = {"code", "label", "value", "unit", "period"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record DiagnosticsMetric(
			String code,
			String label,
			BigDecimal value,
			MetricUnit unit,
			MetricPeriod period) {
	}

	@Schema(name = "AiDiagnosticsBasis",
			requiredProperties = {"twinVersion", "asOf", "sourceSyncedAt", "stale"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record DiagnosticsBasis(
			long twinVersion,
			OffsetDateTime asOf,
			OffsetDateTime sourceSyncedAt,
			boolean stale) {
	}

	@Schema(name = "AiDiagnosticsCoverage",
			requiredProperties = {"unclassifiedTransactionCount", "unmatchedSettlementCount"},
			additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
	public record DiagnosticsCoverage(
			int unclassifiedTransactionCount,
			int unmatchedSettlementCount) {
	}
}
