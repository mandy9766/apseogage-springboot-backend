package com.ssafy.apseogage.gateway.recurring;

import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.recurring.RestRecurringCandidateClient.Scope;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

/** REC-01~03 공개 경로. Ownership은 Gateway에서 판정하고 Financial에는 검증된 숫자 범위만 전달한다. */
@RestController
@RequestMapping(value = "/api/v1/businesses/{businessId}/stores/{storeId}/recurring-candidates", produces = MediaType.APPLICATION_JSON_VALUE)
public class RecurringCandidateGatewayController {
	private final GatewayUserContext context;
	private final RestRecurringCandidateClient client;

	public RecurringCandidateGatewayController(GatewayUserContext context, RestRecurringCandidateClient client) {
		this.context = context;
		this.client = client;
	}

	@GetMapping
	public JsonNode list(@PathVariable String businessId, @PathVariable String storeId,
			@RequestParam(required = false) String status, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size, HttpServletRequest request) {
		if (status != null && !status.matches("[A-Z_]+")) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		return client.list(scope(request, businessId, storeId), status, page, size);
	}

	@PatchMapping(value = "/{candidateId}", consumes = MediaType.APPLICATION_JSON_VALUE)
	public JsonNode decide(@PathVariable String businessId, @PathVariable String storeId,
			@PathVariable String candidateId, @RequestBody JsonNode body, HttpServletRequest request) {
		return client.decide(scope(request, businessId, storeId), candidateId, body);
	}

	@PostMapping(value = "/bulk-confirm", consumes = MediaType.APPLICATION_JSON_VALUE)
	public JsonNode bulkConfirm(@PathVariable String businessId, @PathVariable String storeId,
			@RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body, HttpServletRequest request) {
		validateKey(key);
		return client.bulkConfirm(scope(request, businessId, storeId), key, body);
	}

	private Scope scope(HttpServletRequest request, String businessId, String storeId) {
		var permissions = context.permissions(request);
		long userId = GatewayUserContext.requireInternalUserId(permissions);
		UserPermissions.BusinessAccess access = permissions.access(businessId).orElseThrow(BusinessException::notFound);
		if (userId <= 0 || !access.hasInternalMapping()) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		Long internalStoreId = access.internalStoreIds().get(storeId);
		if (!access.storeIds().contains(storeId) || internalStoreId == null || internalStoreId <= 0) throw BusinessException.notFound();
		return new Scope(userId, access.internalBusinessId(), internalStoreId, GatewayUserContext.requestId(request));
	}

	private static void validateKey(String key) {
		try { UUID.fromString(key); }
		catch (IllegalArgumentException e) { throw new BusinessException(ErrorCode.VALIDATION_ERROR); }
	}
}
