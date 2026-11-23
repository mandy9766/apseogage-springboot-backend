package com.ssafy.apseogage.auth.business.application;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.ssafy.apseogage.auth.business.domain.Industry;
import com.ssafy.apseogage.auth.business.domain.Store;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Private Auth response. Gateway removes numeric IDs and adds Financial-owned data. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record StoreView(long internalBusinessId, long internalStoreId, String storeId, String businessId,
        String name, String address, String status, @JsonProperty("isPrimary") boolean isPrimary,
        Industry industry, long minimumReserveAmount, List<String> inheritedFields,
        LocalDate openedAt, Instant createdAt) {
    public static StoreView of(Store store) {
        return new StoreView(store.business().internalId(), store.internalId(), store.publicId().value(),
                store.business().publicId().value(), store.name(), store.address(), store.status(), store.isPrimary(),
                store.industry(), store.minimumReserveAmount(), store.inheritedFields(), store.openedAt(), store.createdAt());
    }
}
