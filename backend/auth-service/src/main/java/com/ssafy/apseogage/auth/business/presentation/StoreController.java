package com.ssafy.apseogage.auth.business.presentation;

import com.ssafy.apseogage.auth.business.application.StoreList;
import com.ssafy.apseogage.auth.business.application.StoreService;
import com.ssafy.apseogage.auth.business.application.StoreView;
import com.ssafy.apseogage.auth.common.api.ApiPaths;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping(ApiPaths.INTERNAL + "/businesses/{businessId}/stores")
public class StoreController {
    private final StoreService stores;
    public StoreController(StoreService stores) { this.stores = stores; }

    @PostMapping
    public ResponseEntity<StoreView> create(@RequestHeader("X-User-Id") long userId,
            @PathVariable String businessId, @RequestHeader("Idempotency-Key") UUID key, @RequestBody JsonNode body) {
        var request = StoreRequests.parse(body);
        var result = stores.create(userId, businessId, key, request.name(), request.address(), request.openedAt(),
                request.industry(), request.minimumReserveAmount());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .header(HttpHeaders.LOCATION, "/api/v1/businesses/" + businessId + "/stores/" + result.store().storeId())
                .body(result.store());
    }

    @GetMapping
    public StoreList list(@RequestHeader("X-User-Id") long userId, @PathVariable String businessId,
            @RequestParam(required = false) String status) {
        return stores.list(userId, businessId, status);
    }
}
