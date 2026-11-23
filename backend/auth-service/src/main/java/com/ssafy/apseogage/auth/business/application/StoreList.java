package com.ssafy.apseogage.auth.business.application;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record StoreList(long internalBusinessId, List<StoreView> stores, String primaryStoreId, int storeLimit) {}
