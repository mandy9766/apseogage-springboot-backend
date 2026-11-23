package com.ssafy.apseogage.financial.twin.presentation;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.twin.application.TwinSnapshotService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/system/twins")
public class SystemTwinSnapshotController {
	private final TwinSnapshotService service;
	private final String serviceToken;
	public SystemTwinSnapshotController(TwinSnapshotService service,
			@Value("${apseogage.automatic-reevaluation.service-token:}") String serviceToken) {
		this.service = service;
		this.serviceToken = serviceToken;
	}
	@GetMapping("/{businessId}/stores/{storeId}/versions/{twinVersion}")
	public TwinSnapshotResponse snapshot(@PathVariable long businessId, @PathVariable long storeId,
			@PathVariable long twinVersion,
			@RequestHeader(value="Authorization", required=false) String authorization,
			@RequestHeader(value="X-Internal-Caller", required=false) String caller,
			@RequestHeader(value="X-Request-Id", required=false) String requestId) {
		if (serviceToken == null || serviceToken.length() < 32 || serviceToken.isBlank()
				|| authorization == null || !authorization.startsWith("Bearer ")
				|| !java.security.MessageDigest.isEqual(serviceToken.getBytes(java.nio.charset.StandardCharsets.UTF_8),
						authorization.substring(7).getBytes(java.nio.charset.StandardCharsets.UTF_8))
				|| !"simulation-service".equals(caller)
				|| requestId == null || !requestId.matches("[A-Za-z0-9_-]{1,64}")) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		if (businessId <= 0 || storeId <= 0 || twinVersion <= 0) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		return service.find(businessId, storeId, twinVersion)
				.map(snapshot -> TwinSnapshotResponse.from(businessId, snapshot))
				.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
	}
}
