package com.ssafy.apseogage.financial.transaction.presentation;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.transaction.application.TransactionAuditService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 이벤트 감사 추적 API (BE-014 · 공개 계약 {@code TX-10} · 내부 {@code FIN-I28}).
 *
 * <p>{@code /internal} 아래에 두고 범위를 헤더로 받는 것은 이 서비스의 다른 내부 API 와
 * 같다 — 범위는 헤더가 정본이다 ({@code OQ-013}).
 *
 * <h2>{@code TX-01} 을 확장하지 않는다</h2>
 * 그쪽은 목록이고 계산에 쓸 값을 내며 소유가 다르다(박상은). 아직 구현도 없다. 목록 응답에
 * 원본 payload 위치와 변환 판까지 실으면 화면이 쓰지 않는 값이 매 행마다 나간다.
 *
 * <p>{@code TransactionClassificationController} 에 얹지 않은 이유도 같다. 그쪽은 분류를
 * <b>바꾸는</b> 계약이고 이쪽은 근거를 <b>읽는</b> 계약이다.
 *
 * <h2>없는 것은 404 다</h2>
 * 타 사업장의 이벤트를 지목해도 404 다. 403 으로 답하면 "그 거래는 있는데 네 것이 아니다"
 * 를 알려주게 된다 (NFR-007).
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}/transactions")
public class TransactionAuditController {

	private final TransactionAuditService service;

	public TransactionAuditController(TransactionAuditService service) {
		this.service = service;
	}

	/**
	 * 감사 추적 조회 ({@code TX-10}).
	 *
	 * <p>{@code transactionId} 는 {@code cash_flow_event.public_id} 이고 접두사는
	 * {@code cfe_} 다. 내부 PK 를 받지 않는다.
	 *
	 * <h3>매장을 두 번 본다 — 막는 것이 서로 다르다</h3>
	 * {@link #requireStore} 는 <b>헤더와 경로가 어긋난 호출</b>을 막고, 서비스로 내려가는
	 * {@code storeId} 는 <b>범위에 없는 이벤트</b>를 막는다. 앞의 것이 없으면 헤더가 매장 B 인
	 * 호출자가 매장 A 경로로 물어 매장 A 의 데이터를 받는다 — 조회 조건은 경로 값을 쓰므로
	 * 뒤의 것만으로는 걸리지 않는다.
	 *
	 * @param storeId 경로의 매장. <b>범위 조건으로 서비스까지 내려간다.</b> 사업장만 넘기면
	 *                매장 A 경로로 같은 사업장 매장 B 의 거래를 조회할 수 있다 (NFR-007).
	 *                공용 이벤트({@code store_id IS NULL})는 어느 매장 경로에서도 보인다 —
	 *                근거는 {@code TransactionAuditReader} javadoc
	 */
	@GetMapping("/{transactionId}/audit")
	public TransactionAuditResponse audit(@PathVariable long storeId,
			@PathVariable String transactionId, InternalContext context) {

		requireStore(context, storeId);

		return TransactionAuditResponse.from(
				service.read(context.businessId(), storeId, transactionId));
	}

	/** 경로와 헤더의 매장이 다르면 {@code 404} 다. {@code 403} 은 자원 존재를 알려준다. */
	private void requireStore(InternalContext context, long storeId) {
		if (!context.matchesStore(storeId)) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
	}
}
