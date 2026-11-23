package com.ssafy.apseogage.financial.transaction.presentation;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.transaction.application.PlannedCashFlowService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 예정 현금흐름 API (BE-011 · 공개 계약 {@code TX-06} ~ {@code TX-09}).
 *
 * <p>{@code /internal} 아래에 두고 범위를 헤더로 받는 것은 이 서비스의 다른 내부 API 와
 * 같다 — 범위는 헤더가 정본이다 ({@code OQ-013}). Gateway 가 공개 경로
 * {@code /api/v1/businesses/{businessId}/stores/{storeId}/planned-cashflows} 를 여기로
 * 라우팅한다.
 *
 * <h2>{@code /transactions} 아래에 두지 않는다</h2>
 * TX-01 의 조회 대상과 성격이 다르다. 그쪽은 수집된 원본 거래이고 이쪽은 사용자가 만든
 * 예정이다. 같은 경로에 두면 {@code transactionId} 하나로 둘을 가리키게 되고,
 * <b>TX-02 의 PATCH 와 TX-08 의 PATCH 가 같은 주소에서 다른 일을 한다.</b>
 *
 * <h2>분석 제외는 여기 없다</h2>
 * {@code excluded} 를 응답에 싣지만 바꾸지는 않는다. 제외 지정은 <b>TX-02</b> 가 한다
 * (박상은, BE-012-1 머지됨). 같은 컬럼을 두 경로가 갱신하면 그쪽의 규칙 생성·되돌리기·
 * 감사 이력과 갈린다.
 *
 * <h2>없는 것은 404 다</h2>
 * 타 사업장의 예정을 지목해도, 수집 거래({@code OBSERVED})를 지목해도 404 다.
 * 403 으로 답하면 "그 행은 있는데 네 것이 아니다" 를 알려주게 된다 (NFR-007).
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}/planned-cashflows")
public class PlannedCashFlowController {

	private final PlannedCashFlowService service;

	public PlannedCashFlowController(PlannedCashFlowService service) {
		this.service = service;
	}

	/**
	 * 목록 조회 ({@code TX-06}).
	 *
	 * <p>페이지를 나누지 않는다. 사용자가 손으로 등록하는 항목이라 수가 적고, 화면이
	 * 예정일 순으로 한 번에 보여준다. 늘어나면 그때 {@code PageResponse} 로 바꾼다 —
	 * 지금 나누면 쓰지 않는 규약이 계약에 남는다.
	 */
	@GetMapping
	public List<PlannedCashFlowResponse> list(@PathVariable long storeId,
			InternalContext context) {
		verifyStore(storeId, context);
		return service.list(context.businessId(), context.storeId()).stream()
				.map(PlannedCashFlowResponse::from)
				.toList();
	}

	/** 한 건 조회. 목록에서 고른 항목을 다시 읽을 때 쓴다. */
	@GetMapping("/{plannedId}")
	public PlannedCashFlowResponse one(@PathVariable long storeId,
			@PathVariable String plannedId, InternalContext context) {
		verifyStore(storeId, context);
		return PlannedCashFlowResponse.from(service.find(context.businessId(), context.storeId(), plannedId));
	}

	/**
	 * 등록 ({@code TX-07}).
	 *
	 * <p>매장은 헤더에서 온다. 헤더에 매장이 없으면 사업자 공용 예정이다 —
	 * {@code cash_flow_event.store_id} 가 NULL 을 정상 상태로 둔다.
	 */
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public PlannedCashFlowResponse create(@PathVariable long storeId,
			@Valid @RequestBody PlannedCashFlowRequest request,
			@RequestHeader("Idempotency-Key") UUID idempotencyKey, InternalContext context) {
		verifyStore(storeId, context);
		return PlannedCashFlowResponse.from(
				service.create(context.businessId(), storeId, context.userId(), idempotencyKey, request.toDomain()));
	}

	/**
	 * 수정 ({@code TX-08}).
	 *
	 * <p><b>전체 교체다.</b> 반복을 없애려면 {@code recurrence} 를 빼고 보낸다. 부분 수정을
	 * 두지 않은 이유는 "반복을 없앤다" 와 "이번 요청에 반복을 안 보냈다" 를 구분할 표식을
	 * 계약에 새로 만들어야 하기 때문이다.
	 */
	@PatchMapping("/{plannedId}")
	public PlannedCashFlowResponse update(@PathVariable long storeId,
			@PathVariable String plannedId,
			@Valid @RequestBody PlannedCashFlowRequest request, InternalContext context) {

		verifyStore(storeId, context);
		return PlannedCashFlowResponse.from(
				service.update(context.businessId(), context.storeId(), plannedId, request.toDomain()));
	}

	/**
	 * 삭제 ({@code TX-09}).
	 *
	 * <p>행을 실제로 지운다. 수집 거래의 분석 제외(TX-02)와 다르다 — 그쪽은 원본이 있어
	 * 감사 이력이 필요하지만(FR-DATA-013), 사용자가 직접 만든 예정은 원본이 없다.
	 */
	@DeleteMapping("/{plannedId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@PathVariable long storeId, @PathVariable String plannedId,
			InternalContext context) {
		verifyStore(storeId, context);
		service.delete(context.businessId(), context.storeId(), plannedId);
	}

	private static void verifyStore(long storeId, InternalContext context) {
		if (!context.matchesStore(storeId)) {
			throw BusinessException.notFound();
		}
	}
}
