package com.ssafy.apseogage.financial.twin.presentation;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.twin.application.TwinSnapshotService;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * FIN-I01 확정 Twin Snapshot 조회 (BE-018).
 *
 * <p>{@code 1 SimulationRun = 1 Financial Twin Snapshot} — Job 이 시작할 때 한 번 받아
 * 고정한다. 계산 중 Twin 이 바뀌어도 그 Run 의 기준은 변하지 않는다 (CLAUDE.md §6, BR-020).
 *
 * <h2>경로에 {@code businessId} 가 있다</h2>
 * 같은 서비스의 다른 내부 API 는 범위를 헤더로만 받는다 (OQ-013 "범위는 헤더가 정본").
 * 여기만 경로에 두는 것은 <b>계약이 그렇게 정했고 호출자가 이미 그렇게 부르기 때문이다</b> —
 * {@code RestTwinSnapshotClient} 가
 * {@code /internal/twins/{businessId}/versions/{twinVersion}} 로 호출한다.
 *
 * <p>그래서 출처가 둘이 된다. <b>경로와 헤더가 다르면 거절한다</b> — 어느 쪽을 믿을지를
 * 또 하나의 규약으로 만들지 않는다. 판정은 헤더가 하고 경로는 그것과 일치해야 하는 값이다.
 *
 * <h2>없는 버전은 404 다</h2>
 * 다른 사업장의 버전 번호로 물어도 404 다. 403 으로 답하면 "그 버전은 있는데 네 것이
 * 아니다" 를 알려주게 된다 (NFR-007).
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/twins")
public class TwinSnapshotController {

	/** {@code financial_twin_version.generation_reason} 허용값 (V1 주석). */
	private static final java.util.Set<String> REASONS = java.util.Set.of(
			"INITIAL_SYNC", "INCREMENTAL_SYNC", "RECONCILIATION", "USER_CORRECTION", "ASSUMPTION_CHANGE");

	private final TwinSnapshotService service;
	private final TwinVersionWriter writer;

	public TwinSnapshotController(TwinSnapshotService service, TwinVersionWriter writer) {
		this.service = service;
		this.writer = writer;
	}

	/**
	 * Twin 버전을 만든다.
	 *
	 * <p>기존 명시적 내부 생성 경로다. BE-019 배치는 별도로 실제 입력 변경을 비교한다.
	 * 같은 {@code Idempotency-Key} 재요청은 당시 버전을 돌려준다. 공개 TWIN-01의
	 * 비동기 Job 접수 계약과는 다른 경로이며 Gateway에 그대로 노출하지 않는다.
	 *
	 * <p>범위는 헤더가 정본이다 (OQ-013). 매장 헤더가 없으면 사업자 공용 Twin 이다 (OI-040).
	 *
	 * @param reason {@code generation_reason} 허용값 하나. 모르는 값이면 거절한다 —
	 *               임의 문자열을 받으면 나중에 무엇이 버전을 만들었는지 셀 수 없다
	 */
	@PostMapping("/{businessId}/versions")
	@ResponseStatus(HttpStatus.CREATED)
	public TwinVersionWriter.CreatedVersion create(
			@PathVariable long businessId,
			@RequestParam(defaultValue = "INCREMENTAL_SYNC") String reason,
			@RequestHeader(value = "Idempotency-Key", required = false) java.util.UUID idempotencyKey,
			InternalContext context) {

		if (context.businessId() != businessId) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
		if (!REASONS.contains(reason)) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		return writer.create(new TwinScope(businessId, context.storeId()), reason,
				idempotencyKey == null ? java.util.UUID.randomUUID() : idempotencyKey);
	}

	/**
	 * @param twinVersion <b>버전 번호</b>({@code version_no})다. 내부 PK 가 아니고
	 *                    {@code latest} 도 허용하지 않는다 — 실행 시점에 최신을 다시
	 *                    해석하면 접수 Snapshot 과 다른 Twin 으로 계산된다 (BR-020)
	 */
	@GetMapping("/{businessId}/versions/{twinVersion}")
	public TwinSnapshotResponse snapshot(
			@PathVariable long businessId,
			@PathVariable long twinVersion,
			InternalContext context) {

		if (context.businessId() != businessId) {
			// 경로와 헤더가 어긋났다. 존재 여부를 알려주지 않도록 404 로 낸다.
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
		return service.find(businessId, context.storeId(), twinVersion)
				.map(s -> TwinSnapshotResponse.from(businessId, s))
				.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
	}
}
