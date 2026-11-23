package com.ssafy.apseogage.financial.store.presentation;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.store.application.StoreOnboardingSummaryService;
import com.ssafy.apseogage.financial.store.application.StoreOnboardingSummaryService.Summary;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores")
public class StoreOnboardingSummaryController {
    private final StoreOnboardingSummaryService service;

    public StoreOnboardingSummaryController(StoreOnboardingSummaryService service) {
        this.service = service;
    }

    @GetMapping("/{storeId}/onboarding-summary")
    public Summary summary(@PathVariable long storeId, InternalContext context) {
        return service.summary(context, storeId);
    }
}
