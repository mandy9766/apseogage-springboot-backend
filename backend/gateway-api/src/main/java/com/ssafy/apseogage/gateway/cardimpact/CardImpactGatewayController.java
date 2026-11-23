package com.ssafy.apseogage.gateway.cardimpact;

import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code CARD-09} 저장 전 직접 카드 영향 요약.
 *
 * <p>Gateway 가 하는 일은 셋이다 — 인증된 사용자인지, 그 사업장·매장이 이 사용자의
 * 것인지, 그리고 Simulation 내부 경로로 넘기는 것. <b>판정과 계산은 하지 않는다.</b>
 *
 * <p><b>남의 매장은 {@code 404} 다.</b> {@code 403} 을 주면 "그 매장은 존재한다"는
 * 정보가 새어 나간다 (공통규약 §7).
 *
 * <p>저장하지 않는 요청이라 {@code Idempotency-Key} 를 받지 않는다. 같은 요청을 두 번
 * 보내도 서버 상태가 달라지지 않는다.
 */
@RestController
@RequestMapping(
	value = "/api/v1/businesses/{businessId}",
	produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Card Impact Summary",
	description = "아직 저장하지 않은 계획 카드의 입력 효과를 문장으로 요약한다. "
		+ "AI가 금액·날짜를 새로 만들지 않으며, 만들면 요약 전체가 버려진다.")
public class CardImpactGatewayController {

	private final GatewayUserContext context;
	private final RestCardImpactClient client;

	public CardImpactGatewayController(GatewayUserContext context, RestCardImpactClient client) {
		this.context = context;
		this.client = client;
	}

	@Operation(
		summary = "저장 전 카드 영향 요약 (CARD-09)",
		description = "입력한 효과·실행 월만 근거로 예상 변화 방향과 주요 부담을 문장으로 "
			+ "요약한다. 잔액·자금 부족은 계산하지 않는다 — 시뮬레이션 결과에서 확인한다. "
			+ "AI 장애·타임아웃·입력과 어긋난 출력은 200 + status=UNAVAILABLE 이며, "
			+ "카드 저장과 Simulation 경로는 그대로 쓸 수 있다.")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "요약 결과 또는 비가용",
			content = @Content(schema = @Schema(implementation = CardImpactResponses.Summary.class))),
		@ApiResponse(responseCode = "400", description = "효과·실행 월 형식 또는 범위 위반"),
		@ApiResponse(responseCode = "404", description = "매장 없음 또는 접근 불가"),
		@ApiResponse(responseCode = "429", description = "공통 AI 요청 제한 초과")})
	@PostMapping(
		value = "/stores/{storeId}/card-impact-summary",
		consumes = MediaType.APPLICATION_JSON_VALUE)
	public CardImpactResponses.Summary summarize(
		@PathVariable String businessId,
		@PathVariable String storeId,
		@RequestBody CardImpactResponses.Request body,
		@Parameter(hidden = true) HttpServletRequest request) {

		if (body == null) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		return client.summarize(storeScope(request, businessId, storeId), body);
	}

	/**
	 * 공개 ID 를 내부 ID 로 바꾸며 소유권을 판정한다.
	 *
	 * <p>{@code DeliveryImportGatewayController} 와 같은 절차다 — 사업장 권한을 먼저 보고,
	 * 그 사업장이 가진 매장 목록에서 공개 ID 를 찾는다. 목록에 없으면 <b>남의 매장이거나
	 * 없는 매장이고, 둘을 구분해 알려주지 않는다.</b>
	 */
	private RestCardImpactClient.Scope storeScope(
		HttpServletRequest request, String businessId, String storeId) {

		UserPermissions permissions = context.permissions(request);
		long userId = GatewayUserContext.requireInternalUserId(permissions);
		UserPermissions.BusinessAccess access =
			permissions.access(businessId).orElseThrow(BusinessException::notFound);

		if (userId <= 0 || !access.hasInternalMapping()) {
			// 권한 캐시가 내부 ID 를 못 채웠다. 추측해서 넘기지 않는다 — fail-closed.
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}

		Long internalStoreId = access.internalStoreIds().get(storeId);
		if (!access.storeIds().contains(storeId) || internalStoreId == null || internalStoreId <= 0) {
			throw BusinessException.notFound();
		}

		return new RestCardImpactClient.Scope(
			userId, access.internalBusinessId(), internalStoreId,
			GatewayUserContext.requestId(request));
	}
}
