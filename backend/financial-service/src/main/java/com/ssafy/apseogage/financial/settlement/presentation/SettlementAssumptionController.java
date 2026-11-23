package com.ssafy.apseogage.financial.settlement.presentation;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.settlement.application.SettlementAssumptionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** FIN-I08/09. 공개 Gateway 라우트가 생기기 전에도 private 경계는 유지한다. */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}/settlement-assumptions/{posSourceId}/{bankSourceId}")
public class SettlementAssumptionController {

	private final SettlementAssumptionService service;
	public SettlementAssumptionController(SettlementAssumptionService service) { this.service = service; }

	/** BigDecimal로 원래 입력을 보존하여 2.5일/0.5버전을 정수로 잘라 저장하지 않는다. */
	public record DecisionBody(
			@NotNull @Digits(integer = 19, fraction = 0) @DecimalMin("0") @DecimalMax("9223372036854775806") BigDecimal expectedVersion,
			@NotBlank @Pattern(regexp = "[a-f0-9]{64}") String evidenceHash,
			@NotBlank @Pattern(regexp = "CONFIRMED|MODIFIED|DEFERRED") String status,
			@Digits(integer = 1, fraction = 6) @DecimalMin("0") @DecimalMax(value = "1", inclusive = false) BigDecimal effectiveDeductionRate,
			@Digits(integer = 2, fraction = 0) @DecimalMin("0") @DecimalMax("60") BigDecimal lagCalendarDays) {
		SettlementAssumptionService.DecisionRequest toRequest() {
			return new SettlementAssumptionService.DecisionRequest(expectedVersion.longValueExact(), evidenceHash, status,
					effectiveDeductionRate, lagCalendarDays == null ? null : lagCalendarDays.intValueExact());
		}
	}

	@GetMapping
	public SettlementAssumptionService.View inspect(@PathVariable long storeId, @PathVariable String posSourceId,
			@PathVariable String bankSourceId, InternalContext context) {
		checkStore(context, storeId);
		return service.inspect(context.businessId(), storeId, posSourceId, bankSourceId);
	}

	@PatchMapping
	public SettlementAssumptionService.Decision decide(@PathVariable long storeId, @PathVariable String posSourceId,
			@PathVariable String bankSourceId, @Valid @RequestBody DecisionBody request, InternalContext context) {
		checkStore(context, storeId);
		return service.decide(context.businessId(), storeId, posSourceId, bankSourceId, request.toRequest(), context.userId());
	}

	private static void checkStore(InternalContext context, long storeId) {
		if (!context.matchesStore(storeId)) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
	}
}
