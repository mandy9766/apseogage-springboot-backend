package com.ssafy.apseogage.financial.transaction.presentation;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.transaction.application.GeneralClassificationService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/stores/{storeId}/transactions")
public class GeneralClassificationController {
    private final GeneralClassificationService service;
    public GeneralClassificationController(GeneralClassificationService service) { this.service = service; }
    @PostMapping("/{transactionId}/classification-suggestion")
    public GeneralClassificationService.Proposal suggest(@PathVariable long storeId, @PathVariable String transactionId, InternalContext context) {
        if (!context.matchesStore(storeId)) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        if (!transactionId.matches("cfe_[A-Za-z0-9]{1,64}")) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        return service.suggest(context.businessId(), storeId, transactionId);
    }
}
