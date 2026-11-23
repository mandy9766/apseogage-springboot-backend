package com.ssafy.apseogage.gateway.store;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** STORE-01·02 public allowlist. Internal Auth identifiers never belong in these types. */
public final class StoreResponses {
    private StoreResponses() {}

    @Schema(name = "StoreStatus")
    public enum Status { PREPARING, ACTIVE, CLOSED }
    @Schema(name = "StoreIndustry")
    public enum Industry { CAFE, RESTAURANT, BAKERY, BAR, OTHER }

    @Schema(name = "StoreCreateRequest", requiredProperties = {"name"})
    public record CreateRequest(
        @Schema(minLength = 1, maxLength = 50) String name,
        String address, LocalDate openedAt, Industry industry,
        @Schema(minimum = "0") Long minimumReserveAmount) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name = "StoreCreateResponse", requiredProperties = {"storeId", "businessId", "name", "address",
        "status", "isPrimary", "industry", "minimumReserveAmount", "inheritedFields", "openedAt",
        "twinVersion", "dataSourceCount", "createdAt"})
    public record Created(String storeId, String businessId, String name,
        @Schema(types = {"string", "null"}) String address, Status status, boolean isPrimary,
        Industry industry, long minimumReserveAmount, List<String> inheritedFields,
        @Schema(types = {"string", "null"}, format = "date") LocalDate openedAt,
        @Schema(types = {"integer", "null"}, format = "int64") Long twinVersion,
        int dataSourceCount, OffsetDateTime createdAt) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name = "StoreSummary", requiredProperties = {"storeId", "name", "status", "isPrimary",
        "address", "twinVersion", "dataSourceCount", "posLinked", "onboardingComplete"})
    public record Summary(String storeId, String name, Status status, boolean isPrimary,
        @Schema(types = {"string", "null"}) String address,
        @Schema(types = {"integer", "null"}, format = "int64") Long twinVersion,
        int dataSourceCount, boolean posLinked, boolean onboardingComplete) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name = "StoreListResponse", requiredProperties = {"stores", "primaryStoreId", "storeLimit"})
    public record ListResponse(List<Summary> stores,
        @Schema(types = {"string", "null"}) String primaryStoreId, int storeLimit) {}
}
