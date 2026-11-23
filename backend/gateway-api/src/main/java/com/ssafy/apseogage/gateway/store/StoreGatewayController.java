package com.ssafy.apseogage.gateway.store;

import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.api.ApiPaths;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.common.error.ErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping(ApiPaths.V1 + "/businesses/{businessId}/stores")
@Tag(name = "Store", description = "매장 등록·조회 (S15P21A308-333 / BE-002-3)")
public class StoreGatewayController {
    private final GatewayUserContext context;
    private final RestStoreClient client;
    private final Clock clock;

    public StoreGatewayController(GatewayUserContext context, RestStoreClient client, Clock clock) {
        this.context = context; this.client = client; this.clock = clock;
    }

    @PostMapping
    @Operation(operationId = "createStore", summary = "매장 등록 (STORE-01)")
    @ApiResponse(responseCode = "201", description = "매장 생성", content = @Content(mediaType = "application/json", schema = @Schema(implementation = StoreResponses.Created.class)))
    @ApiResponse(responseCode = "200", description = "멱등 재요청", content = @Content(mediaType = "application/json", schema = @Schema(implementation = StoreResponses.Created.class)))
    @ApiResponse(responseCode = "400", description = "입력 형식 오류", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "401", description = "인증 필요", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "사업장 없음·접근 불가", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "409", description = "매장 제한·멱등 키 충돌", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "422", description = "영업 시작일 검증 실패", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "503", description = "Auth·Financial 조회 불가", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<?> create(@PathVariable String businessId,
            @RequestHeader("Idempotency-Key") UUID key,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                content = @Content(mediaType = "application/json", schema = @Schema(implementation = StoreResponses.CreateRequest.class)))
            @RequestBody String body, HttpServletRequest request) {
        Scope scope = scope(request, businessId);
        var reply = client.create(scope.userId(), businessId, key, scope.requestId(), body);
        if (reply.status() >= 400) return error(reply, scope.requestId());
        if (reply.status() != 201 && reply.status() != 200) throw unavailable();
        Store store = store(reply.body(), scope);
        var summary = client.summary(scope.userId(), scope.businessId(), store.internalId(), scope.requestId());
        var result = new StoreResponses.Created(store.publicId(), businessId, store.name(), store.address(), store.status(),
            store.primary(), store.industry(), store.reserve(), store.inheritedFields(), store.openedAt(),
            summary.twinVersion(), summary.dataSourceCount(), store.createdAt());
        var response = ResponseEntity.status(reply.status()).contentType(MediaType.APPLICATION_JSON);
        if (reply.location() != null && reply.location().equals(ApiPaths.V1 + "/businesses/" + businessId + "/stores/" + store.publicId())) {
            response.header("Location", reply.location());
        }
        return response.body(result);
    }

    @GetMapping
    @Operation(operationId = "listStores", summary = "매장 목록 조회 (STORE-02)")
    @ApiResponse(responseCode = "200", description = "실제 매장·데이터 연결·Twin 상태", content = @Content(mediaType = "application/json", schema = @Schema(implementation = StoreResponses.ListResponse.class)))
    @ApiResponse(responseCode = "400", description = "status 형식 오류", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "401", description = "인증 필요", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "사업장 없음·접근 불가", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "503", description = "Auth·Financial 조회 불가", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<?> list(@PathVariable String businessId, @RequestParam(required = false) String status,
            HttpServletRequest request) {
        Scope scope = scope(request, businessId);
        var reply = client.list(scope.userId(), businessId, status, scope.requestId());
        if (reply.status() >= 400) return error(reply, scope.requestId());
        JsonNode body = reply.body();
        if (reply.status() != 200 || positive(body, "internalBusinessId") != scope.businessId()
                || !body.path("stores").isArray() || !body.path("storeLimit").isIntegralNumber()
                || body.path("storeLimit").intValue() != 1 || !body.has("primaryStoreId")) throw unavailable();
        String primary = nullableText(body, "primaryStoreId");
        var stores = new ArrayList<StoreResponses.Summary>();
        var publicIds = new HashSet<String>();
        var internalIds = new HashSet<Long>();
        for (JsonNode node : body.path("stores")) {
            Store store = store(node, scope);
            if (!publicIds.add(store.publicId()) || !internalIds.add(store.internalId())) throw unavailable();
            var summary = client.summary(scope.userId(), scope.businessId(), store.internalId(), scope.requestId());
            stores.add(new StoreResponses.Summary(store.publicId(), store.name(), store.status(), store.primary(), store.address(),
                summary.twinVersion(), summary.dataSourceCount(), summary.posLinked(),
                summary.dataSourceCount() > 0 && summary.twinVersion() != null));
        }
        if (primary != null && stores.stream().noneMatch(store -> store.storeId().equals(primary) && store.isPrimary())) throw unavailable();
        return ResponseEntity.ok(new StoreResponses.ListResponse(List.copyOf(stores), primary, 1));
    }

    private Scope scope(HttpServletRequest request, String businessId) {
        UserPermissions permissions = context.permissions(request);
        var access = permissions.access(businessId).orElseThrow(BusinessException::notFound);
        long user = GatewayUserContext.requireInternalUserId(permissions);
        if (user <= 0 || access.internalBusinessId() == null || access.internalBusinessId() <= 0) throw unavailable();
        return new Scope(user, access.internalBusinessId(), businessId, GatewayUserContext.requestId(request));
    }

    private ResponseEntity<ErrorResponse> error(RestStoreClient.AuthReply reply, String requestId) {
        String code = reply.body().path("code").asText();
        ErrorCode known;
        try { known = ErrorCode.valueOf(code); } catch (IllegalArgumentException invalid) { throw unavailable(); }
        if (!Set.of("VALIDATION_ERROR", "UNAUTHORIZED", "RESOURCE_NOT_FOUND", "STORE_LIMIT_EXCEEDED", "IDEMPOTENCY_KEY_REUSED").contains(code)
                || reply.status() != known.status().value() && !(known == ErrorCode.VALIDATION_ERROR && reply.status() == 422)) throw unavailable();
        var details = new ArrayList<ErrorResponse.FieldError>();
        if (known == ErrorCode.VALIDATION_ERROR && reply.body().path("details").isArray()) {
            for (JsonNode detail : reply.body().path("details")) {
                String field = detail.path("field").asText();
                String reason = detail.path("reason").asText();
                if (Set.of("name", "address", "openedAt", "industry", "minimumReserveAmount", "status", "Idempotency-Key").contains(field)
                        && !reason.isBlank() && reason.length() <= 240 && details.size() < 10) details.add(ErrorResponse.FieldError.of(field, reason));
            }
        }
        return ResponseEntity.status(reply.status()).body(new ErrorResponse(clock.instant(), reply.status(), code,
            known.message(), List.copyOf(details), requestId));
    }

    private static Store store(JsonNode node, Scope scope) {
        try {
            if (positive(node, "internalBusinessId") != scope.businessId() || !text(node, "businessId").equals(scope.publicBusinessId())
                    || !node.path("isPrimary").isBoolean() || !node.path("minimumReserveAmount").isIntegralNumber()
                    || !node.path("minimumReserveAmount").canConvertToLong() || node.path("minimumReserveAmount").longValue() < 0
                    || !node.path("inheritedFields").isArray()) throw unavailable();
            String id = text(node, "storeId");
            if (!id.matches("str_[A-Za-z0-9_]+")) throw unavailable();
            var inherited = new ArrayList<String>();
            for (JsonNode field : node.path("inheritedFields")) {
                if (!field.isTextual() || !Set.of("industry", "minimumReserveAmount").contains(field.asText())) throw unavailable();
                inherited.add(field.asText());
            }
            String opened = nullableText(node, "openedAt");
            return new Store(positive(node, "internalStoreId"), id, text(node, "name"), nullableText(node, "address"),
                StoreResponses.Status.valueOf(text(node, "status")), node.path("isPrimary").booleanValue(),
                StoreResponses.Industry.valueOf(text(node, "industry")), node.path("minimumReserveAmount").longValue(),
                List.copyOf(inherited), opened == null ? null : LocalDate.parse(opened), OffsetDateTime.parse(text(node, "createdAt")));
        } catch (RuntimeException invalid) { throw unavailable(); }
    }

    private static long positive(JsonNode node, String field) {
        if (!node.path(field).isIntegralNumber() || !node.path(field).canConvertToLong() || node.path(field).longValue() <= 0) throw unavailable();
        return node.path(field).longValue();
    }
    private static String text(JsonNode node, String field) {
        if (!node.path(field).isTextual() || node.path(field).asText().isBlank()) throw unavailable();
        return node.path(field).asText();
    }
    private static String nullableText(JsonNode node, String field) {
        if (!node.has(field) || !node.path(field).isNull() && !node.path(field).isTextual()) throw unavailable();
        return node.path(field).isNull() ? null : node.path(field).asText();
    }
    private static BusinessException unavailable() { return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
    private record Scope(long userId, long businessId, String publicBusinessId, String requestId) {}
    private record Store(long internalId, String publicId, String name, String address, StoreResponses.Status status,
        boolean primary, StoreResponses.Industry industry, long reserve, List<String> inheritedFields,
        LocalDate openedAt, OffsetDateTime createdAt) {}
}
