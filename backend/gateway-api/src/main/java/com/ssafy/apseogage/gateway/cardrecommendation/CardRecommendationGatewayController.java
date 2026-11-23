package com.ssafy.apseogage.gateway.cardrecommendation;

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
 * {@code CARD-10} 카드 나비효과 정성 추천.
 *
 * <p>Gateway 가 하는 일은 셋이다 — 인증된 사용자인지, 그 사업장·매장이 이 사용자의
 * 것인지, 그리고 Simulation 내부 경로({@code SIM-I05})로 넘기는 것. <b>판정과 추천은
 * 하지 않는다.</b>
 *
 * <p><b>남의 매장은 {@code 404} 다.</b> {@code 403} 을 주면 "그 매장은 존재한다"는
 * 정보가 새어 나간다 (공통규약 §7).
 *
 * <p>저장하지 않는 요청이라 {@code Idempotency-Key} 를 받지 않는다. 추천을 고르는 것만으로
 * 카드·효과·승인 상태가 생기지 않으므로, 같은 요청을 두 번 보내도 서버 상태가 달라지지 않는다.
 *
 * <p>{@code CARD-09} 의 {@link com.ssafy.apseogage.gateway.cardimpact.CardImpactGatewayController}
 * 와 같은 절차다. 다른 것은 오류 계약에 {@code 422} 가 하나 더 있다는 점뿐이고, 그 변환은
 * {@link RestCardRecommendationClient} 에 있다.
 */
@RestController
@RequestMapping(
	value = "/api/v1/businesses/{businessId}",
	produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Card Effect Recommendation",
	description = "값을 입력하기 전 카드가 어떤 변화를 일으킬 수 있는지 이유로 안내한다. "
		+ "금액·비율·기간은 만들지 않으며, 만들면 추천 전체가 버려진다.")
public class CardRecommendationGatewayController {

	private final GatewayUserContext context;
	private final RestCardRecommendationClient client;

	public CardRecommendationGatewayController(
		GatewayUserContext context, RestCardRecommendationClient client) {

		this.context = context;
		this.client = client;
	}

	@Operation(
		summary = "카드 나비효과 정성 추천 (CARD-10)",
		description = "선택한 카드와 권한이 확인된 매장 맥락으로 예상되는 변화의 이유를 "
			+ "제안한다. CARD-09 가 입력 완료 후 요약이라면 이쪽은 입력 전 후보 안내다. "
			+ "AI 장애·타임아웃·검증 실패는 200 + status=UNAVAILABLE 이며, 직접 입력과 "
			+ "카드 저장 경로는 그대로 쓸 수 있다. 추천을 고르는 것만으로 카드가 생기지 않는다.")
	@ApiResponses({
		@ApiResponse(responseCode = "200", description = "추천 결과 또는 비가용",
			content = @Content(schema = @Schema(
				implementation = CardRecommendationResponses.Recommendation.class))),
		@ApiResponse(responseCode = "400", description = "카드·직접 입력 형식 위반"),
		@ApiResponse(responseCode = "404", description = "매장 없음 또는 접근 불가"),
		@ApiResponse(responseCode = "422", description = "외부 자료 이용 동의 없음"),
		@ApiResponse(responseCode = "429", description = "공통 AI 요청 제한 초과")})
	@PostMapping(
		value = "/stores/{storeId}/card-effect-recommendations",
		consumes = MediaType.APPLICATION_JSON_VALUE)
	public CardRecommendationResponses.Recommendation recommend(
		@PathVariable String businessId,
		@PathVariable String storeId,
		@RequestBody CardRecommendationResponses.Request body,
		@Parameter(hidden = true) HttpServletRequest request) {

		if (body == null) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		return client.recommend(storeScope(request, businessId, storeId), body);
	}

	/**
	 * 공개 ID 를 내부 ID 로 바꾸며 소유권을 판정한다.
	 *
	 * <p>{@code CardImpactGatewayController} 와 같은 절차다 — 사업장 권한을 먼저 보고,
	 * 그 사업장이 가진 매장 목록에서 공개 ID 를 찾는다. 목록에 없으면 <b>남의 매장이거나
	 * 없는 매장이고, 둘을 구분해 알려주지 않는다.</b>
	 */
	private RestCardRecommendationClient.Scope storeScope(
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

		return new RestCardRecommendationClient.Scope(
			userId, access.internalBusinessId(), internalStoreId,
			GatewayUserContext.requestId(request));
	}
}
