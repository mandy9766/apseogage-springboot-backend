package com.ssafy.apseogage.financial.transaction.presentation;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.api.PageResponse;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.transaction.application.TransactionListService;
import com.ssafy.apseogage.financial.transaction.domain.TransactionCategory;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionListReader;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}")
public class TransactionListController {
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final Set<String> DIRECTIONS = Set.of("IN", "OUT");
	private static final Set<String> STATUSES = Set.of("OBSERVED", "EXPECTED", "PLANNED", "SCENARIO");
	private static final Set<String> CLASSIFICATIONS = Set.of("UNCLASSIFIED", "NEEDS_REVIEW", "CONFIRMED");
	private static final Set<String> CATEGORIES = Arrays.stream(TransactionCategory.values())
			.map(Enum::name).collect(Collectors.toUnmodifiableSet());
	private final TransactionListService service;
	public TransactionListController(TransactionListService service) { this.service = service; }

	@GetMapping("/transactions")
	public TransactionListResponse list(@PathVariable long storeId,
			@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
			@RequestParam(required = false) String direction, @RequestParam(required = false) String category,
			@RequestParam(required = false) String status, @RequestParam(required = false) String classification,
			@RequestParam(defaultValue = "false") boolean excluded, @RequestParam(required = false) String keyword,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
			@RequestParam(required = false) String eventId,
			InternalContext context) {
		if (!context.matchesStore(storeId)) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		if (page < 0 || size <= 0 || (direction != null && !DIRECTIONS.contains(direction))
				|| (status != null && !STATUSES.contains(status))
				|| (classification != null && !CLASSIFICATIONS.contains(classification))
				|| (keyword != null && keyword.length() > 100)
				|| (eventId != null && !eventId.matches("cfe_[A-Za-z0-9]{1,64}"))) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "조회 조건을 확인해 주세요.");
		}
		LocalDate today = LocalDate.now(KST);
		LocalDate effectiveTo = to == null ? today : to;
		LocalDate effectiveFrom = from == null ? effectiveTo.minusMonths(3) : from;
		boolean exactWithoutDates = eventId != null && from == null && to == null;
		if (effectiveFrom.isAfter(effectiveTo) || effectiveFrom.plusMonths(24).isBefore(effectiveTo)) {
			throw new BusinessException(ErrorCode.INVALID_DATE_RANGE);
		}
		int effectiveSize = Math.min(size, PageResponse.MAX_SIZE);
		List<String> categories = category == null ? List.of() : Arrays.stream(category.split(",", -1))
				.map(String::trim).toList();
		if (categories.stream().anyMatch(value -> value.isEmpty() || !CATEGORIES.contains(value))) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "분류를 확인해 주세요.");
		}
		var filter = new TransactionListReader.Filter(context.businessId(), storeId,
				exactWithoutDates ? null : ZonedDateTime.of(effectiveFrom.atStartOfDay(), KST).toOffsetDateTime(),
				exactWithoutDates ? null : ZonedDateTime.of(effectiveTo.plusDays(1).atStartOfDay(), KST).toOffsetDateTime(), direction, categories,
				status, classification, excluded, keyword == null || keyword.isBlank() ? null : keyword.trim(), eventId);
		return TransactionListResponse.from(service.list(filter, page, effectiveSize), page, effectiveSize);
	}
}
