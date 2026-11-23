package com.ssafy.apseogage.gateway.ai;

import com.ssafy.apseogage.gateway.ai.RestAiClient.Scope;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.api.PublicId;
import com.ssafy.apseogage.gateway.common.api.PublicId.Prefix;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * {@code AI-06}·{@code AI-11}·{@code AI-14}·{@code AI-15} 공개 경로
 * ({@code S15P21A308-443}, Spec 2026-09-16-ai-public-routing).
 *
 * <p>Ownership 은 Gateway 에서 판정하고 내부 서비스에는 <b>검증된 내부 ID</b>만 전달한다
 * ({@code REC-01~03} 과 같은 방식).
 *
 * <p><b>응답을 재가공하지 않는다.</b> {@code JsonNode} 를 그대로 내린다 — Gateway 에 DTO 를
 * 만들면 계약 정본이 둘이 되고, 필드 하나를 빠뜨려도 컴파일도 테스트도 통과한 채 화면에서만
 * 근거 배지가 사라진다. Gateway 는 금융·시나리오 계산을 하지 않는다 ({@code CLAUDE.md} §5).
 *
 * <p><b>{@code AI} 장애는 오류가 아니다.</b> 하류는 AI 가 죽어도 {@code 200} 에 상태값
 * ({@code UNAVAILABLE}/{@code DISCARDED})으로 답한다 ({@code OQ-016}). 그 {@code 200} 을
 * {@code 5xx} 로 바꾸지 않는다 — 숫자는 확정돼 있고 화면은 그 숫자를 보여줘야 한다.
 *
 * <p>{@code AI-12}·{@code AI-13}(대화 상세·목록)은 열지 않는다. 챗봇 대화를 서버에 저장하지
 * 않기로 한 뒤 ({@code FR-AI-021}·{@code BR-044}) {@code AI-10} 은 {@code DEPRECATED} 다.
 */
@RestController
@RequestMapping(
		value = "/api/v1/businesses/{businessId}/stores/{storeId}",
		produces = MediaType.APPLICATION_JSON_VALUE)
public class AiGatewayController {

	/**
	 * 공개 명세에 담는 응답 설명.
	 *
	 * <p><b>{@code JsonNode} 를 OpenAPI 에 그대로 노출하지 않는다.</b> springdoc 이 Jackson 의 내부 구조
	 * ({@code isArray}·{@code isBigDecimal} …)를 스키마로 적어 버리고, 그것이 프런트 타입
	 * 생성기까지 그대로 흘러 <b>계약에 없는 Java 구현 세부가 프런트 타입이 된다.</b>
	 *
	 * <p>런타임 반환형은 {@code JsonNode} 를 유지하고, OpenAPI 에만 {@link AiPublicContract}
	 * Schema를 연결한다. 따라서 하류 응답은 재가공하지 않으면서 프런트에는 구체 타입을 제공한다.
	 */
	private final GatewayUserContext context;
	private final RestAiClient client;

	public AiGatewayController(GatewayUserContext context, RestAiClient client) {
		this.context = context;
		this.client = client;
	}

	/** {@code AI-14} — 질의 가능 범위·기준 시점. 화면이 질문 전에 먼저 부른다. */
	@Operation(summary = "AI-14 — 질의 가능 범위")
	@ApiResponse(responseCode = "200", description = "AI-14 응답",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = AiPublicContract.QueryContextResponse.class)))
	@GetMapping("/ai/context")
	public JsonNode aiContext(
			@PathVariable String businessId,
			@PathVariable String storeId,
			@RequestParam(required = false) String scenarioId,
			HttpServletRequest request) {

		return client.context(scope(request, businessId, storeId), publicId(scenarioId, Prefix.SCENARIO));
	}

	/**
	 * {@code AI-11} — 질문 전송. 동기 {@code 200} 이다 (폴링 없음).
	 *
	 * <p>본문을 여기서 검증하지 않는다. {@code history} 최근 10턴·4000자 같은 한계는 하류가
	 * 이미 센다 — 두 곳에서 세면 언젠가 어긋나고, 그때 어느 쪽이 계약인지 알 수 없다.
	 */
	@Operation(summary = "AI-11 — 질문 전송")
	@ApiResponse(responseCode = "200", description = "AI-11 응답",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = AiPublicContract.ChatAnswerResponse.class)))
	@io.swagger.v3.oas.annotations.parameters.RequestBody(
			description = "AI-11 요청. 모양의 정본은 docs/api-spec/endpoints/ai.md 다.",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = AiPublicContract.ChatQuestionRequest.class)))
	@PostMapping(value = "/ai/questions", consumes = MediaType.APPLICATION_JSON_VALUE)
	public JsonNode ask(
			@PathVariable String businessId,
			@PathVariable String storeId,
			@RequestBody JsonNode body,
			HttpServletRequest request) {

		return client.ask(scope(request, businessId, storeId), body);
	}

	/** {@code AI-06} — 시뮬레이션 결과 설명. */
	@Operation(summary = "AI-06 — 시뮬레이션 결과 설명")
	@ApiResponse(responseCode = "200", description = "AI-06 응답",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = AiPublicContract.ResultExplanationResponse.class)))
	@GetMapping("/simulation-results/{resultId}/explanation")
	public JsonNode explanation(
			@PathVariable String businessId,
			@PathVariable String storeId,
			@PathVariable String resultId,
			HttpServletRequest request) {

		return client.explanation(
				scope(request, businessId, storeId), requirePublicId(resultId, Prefix.RESULT));
	}

	/** {@code AI-15} — 내 가게 진단 요약. 이것만 Financial 이 소유한다. */
	@Operation(summary = "AI-15 — 내 가게 진단 요약")
	@ApiResponse(responseCode = "200", description = "AI-15 응답",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = AiPublicContract.DiagnosticsSummaryResponse.class)))
	@GetMapping("/diagnostics/summary")
	public JsonNode diagnosticsSummary(
			@PathVariable String businessId,
			@PathVariable String storeId,
			@RequestParam(required = false) String month,
			@Parameter(description = "요약 기간. 없으면 MONTH. YEAR 는 최근 1년(Twin 분석 기간) 요약이며 month 를 쓰지 않는다",
					schema = @Schema(allowableValues = {"MONTH", "YEAR"}))
			@RequestParam(required = false) String period,
			HttpServletRequest request) {

		return client.diagnosticsSummary(scope(request, businessId, storeId), month(month), period(period));
	}

	// ─────────────────────────────────────────────────────────

	/**
	 * 공개 ID 를 내부 ID 로 바꾼다.
	 *
	 * <p>여기서 {@code 404} 가 나는 경우와 {@code 403} 이 날 법한 경우를 구분하지 않는다 —
	 * 남의 자원인지 없는 자원인지 알려주지 않는다 (공통규약 §13.4).
	 */
	private Scope scope(HttpServletRequest request, String businessId, String storeId) {
		var permissions = context.permissions(request);
		long userId = GatewayUserContext.requireInternalUserId(permissions);
		UserPermissions.BusinessAccess access =
				permissions.access(businessId).orElseThrow(BusinessException::notFound);
		if (userId <= 0 || !access.hasInternalMapping()) {
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
		Long internalStoreId = access.internalStoreIds().get(storeId);
		if (!access.storeIds().contains(storeId) || internalStoreId == null || internalStoreId <= 0) {
			throw BusinessException.notFound();
		}
		return new Scope(userId, access.internalBusinessId(), internalStoreId,
				GatewayUserContext.requestId(request));
	}

	/**
	 * 내부 호출 URL 에 들어가는 공개 ID. 형식이 어긋나면 {@code 400} 이다.
	 *
	 * <p>하류까지 가서 {@code 404} 를 받는 것보다 낫고, 경로 조작을 Gateway 에서 끊는다
	 * ({@code REC-01~03} 의 {@code segment()} 와 같은 관례).
	 */
	private static String requirePublicId(String value, Prefix prefix) {
		return PublicId.parse(prefix, value).toString();
	}

	/** 선택 값이라 없으면 {@code null} 이다. 주어졌으면 형식을 지켜야 한다. */
	private static String publicId(String value, Prefix prefix) {
		return value == null ? null : requirePublicId(value, prefix);
	}

	/** {@code YYYY-MM}. 미래 월 판정은 하류가 한다 — 기준 시각을 갖고 있는 쪽이 판정한다. */
	private static String month(String value) {
		if (value == null) {
			return null;
		}
		if (!value.matches("\\d{4}-\\d{2}")) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		return value;
	}

	/** {@code MONTH} · {@code YEAR} 만 내부 질의로 넘긴다. 다른 값은 하류에 닿기 전에 {@code 400} 이다. */
	private static String period(String value) {
		if (value == null) {
			return null;
		}
		if (!value.equals("MONTH") && !value.equals("YEAR")) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		return value;
	}
}
