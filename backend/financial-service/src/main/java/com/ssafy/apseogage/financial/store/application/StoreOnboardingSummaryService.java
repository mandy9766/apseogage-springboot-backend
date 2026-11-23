package com.ssafy.apseogage.financial.store.application;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.store.infrastructure.StoreOnboardingSummaryReader;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StoreOnboardingSummaryService {
    private final StoreOnboardingSummaryReader reader;

    public StoreOnboardingSummaryService(StoreOnboardingSummaryReader reader) {
        this.reader = reader;
    }

    /** Auth verifies store ownership before Gateway supplies these internal identifiers. */
    @Transactional(readOnly = true)
    public Summary summary(InternalContext context, long storeId) {
        if (context == null || context.userId() <= 0 || context.businessId() <= 0
                || !context.hasStore() || context.storeId() <= 0
                || !"gateway-api".equals(context.caller())) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        if (!context.matchesStore(storeId)) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return reader.read(context.businessId(), storeId);
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Summary(int dataSourceCount, boolean posLinked, Long twinVersion) {}
}
