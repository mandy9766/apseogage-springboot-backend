package com.ssafy.apseogage.financial.settlement.presentation;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import com.ssafy.apseogage.financial.settlement.application.ReconciliationCommandService;
import com.ssafy.apseogage.financial.settlement.application.SettlementQueryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import java.net.URI;
import java.time.LocalDate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 정산 현황과 대사 API (BE-017 · {@code SET-01}~{@code SET-04} ·
 * 내부 {@code FIN-I32}~{@code FIN-I35}).
 *
 * <p>{@code /internal} 아래에 두고 범위를 헤더로 받는 것은 이 서비스의 다른 내부 API 와
 * 같다 — 범위는 헤더가 정본이다 ({@code OQ-013}). Gateway 라우팅은 아직 없다 (OI-025).
 *
 * <h2>경로의 매장을 두 번 본다</h2>
 * {@link #requireStore} 가 <b>헤더와 경로가 어긋난 호출</b>을 막고, 서비스로 내려가는
 * {@code storeId} 가 <b>범위 밖 자원</b>을 막는다. 앞의 것이 없으면 헤더가 매장 B 인
 * 호출자가 매장 A 경로로 물어 매장 A 의 데이터를 받는다 — 조회 조건은 경로 값을 쓰므로
 * 뒤의 것만으로는 걸리지 않는다.
 *
 * <p>BE-014 에서 경로의 {@code storeId} 를 받아놓고 서비스에 안 넘긴 것이 리뷰에 걸렸다.
 * 네 핸들러 전부 두 가지를 다 한다.
 *
 * <h2>없는 것은 404 다</h2>
 * 타 사업장·타 매장의 자원을 지목해도 404 다. 403 으로 답하면 그 자원이 존재한다는 사실을
 * 알려준다 (NFR-007 · 공통규약 §2).
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}")
public class ReconciliationController {

	private final SettlementQueryService query;
	private final ReconciliationCommandService command;

	public ReconciliationController(SettlementQueryService query,
			ReconciliationCommandService command) {
		this.query = query;
		this.command = command;
	}

	/**
	 * 정산 현황 조회 ({@code SET-01} · {@code FIN-I32}).
	 *
	 * @param storeId 경로의 매장. 헤더와 맞는지 보고, <b>범위 조건으로 서비스까지
	 *                내려간다.</b> 사업장만 넘기면 매장 A 경로로 같은 사업장 매장 B 의
	 *                정산을 조회할 수 있다 (NFR-007)
	 */
	@GetMapping("/settlements")
	public SettlementQueryResponses.Settlements settlements(
			@PathVariable long storeId,
			@RequestParam(required = false) LocalDate from,
			@RequestParam(required = false) LocalDate to,
			@RequestParam(required = false) String platform,
			InternalContext context) {

		requireStore(context, storeId);
		return SettlementQueryResponses.Settlements.from(
				query.settlements(context.businessId(), storeId, from, to, platform));
	}

	/**
	 * 대사 결과 조회 ({@code SET-02} · {@code FIN-I33}).
	 *
	 * @param status {@code MATCHED} 또는 {@code UNMATCHED}. 없으면 전체
	 */
	@GetMapping("/reconciliations")
	public SettlementQueryResponses.Reconciliations reconciliations(
			@PathVariable long storeId,
			@RequestParam(required = false) String status,
			InternalContext context) {

		requireStore(context, storeId);
		return SettlementQueryResponses.Reconciliations.from(
				query.reconciliations(context.businessId(), storeId, status));
	}

	/** {@code SET-03} 요청 본문. */
	public record LinkRequest(
			@NotBlank String expectedEventId,
			@NotBlank String depositEventId,
			@jakarta.validation.constraints.Size(max = 200) String reason) {}

	/**
	 * 대사 수동 연결 ({@code SET-03} · {@code FIN-I34}).
	 *
	 * <p>{@code Location} 은 이 서비스에서 실제로 조회되는 경로를 낸다. 공개 경로로의 변환은
	 * Gateway 몫이고 지금 그 주소가 없다 — {@code TransactionAuditController} 와
	 * {@code SyncJobController} 가 같은 규칙이다.
	 */
	@PostMapping("/reconciliations")
	public ResponseEntity<SettlementQueryResponses.Linked> link(
			@PathVariable long storeId,
			@org.springframework.web.bind.annotation.RequestHeader("Idempotency-Key") java.util.UUID key,
			@RequestBody @jakarta.validation.Valid LinkRequest request,
			InternalContext context,
			HttpServletRequest httpRequest) {

		requireStore(context, storeId);
		String requestId = (String) httpRequest.getAttribute(RequestIdFilter.ATTRIBUTE);

		var result = command.linkIdempotent(context.businessId(), storeId, request.expectedEventId(),
				request.depositEventId(), request.reason(), context.userId(), requestId, key);
		var linked = result.linked();
		if (result.replayed()) return ResponseEntity.ok(SettlementQueryResponses.Linked.from(linked));

		return ResponseEntity
				.created(URI.create(ApiPaths.INTERNAL + "/stores/" + storeId
						+ "/reconciliations/" + linked.reconciliationId()))
				.body(SettlementQueryResponses.Linked.from(linked));
	}

	/**
	 * 대사 연결 해제 ({@code SET-04} · {@code FIN-I35}).
	 *
	 * <p>본문이 없다 ({@code 204}). 없는 대사를 지목하면 404 다 — 이미 지워진 것을 다시
	 * 지우는 것도 그렇다. 멱등하게 204 를 내면 사용자가 방금 자기가 지웠다고 읽는다.
	 */
	@DeleteMapping("/reconciliations/{reconciliationId}")
	public ResponseEntity<Void> unlink(
			@PathVariable long storeId,
			@PathVariable String reconciliationId,
			InternalContext context,
			HttpServletRequest httpRequest) {

		requireStore(context, storeId);
		String requestId = (String) httpRequest.getAttribute(RequestIdFilter.ATTRIBUTE);

		command.unlink(context.businessId(), storeId, reconciliationId, context.userId(), requestId);
		return ResponseEntity.noContent().build();
	}

	/** 경로와 헤더의 매장이 다르면 {@code 404} 다. {@code 403} 은 자원 존재를 알려준다. */
	private void requireStore(InternalContext context, long storeId) {
		if (!context.matchesStore(storeId)) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
	}
}
