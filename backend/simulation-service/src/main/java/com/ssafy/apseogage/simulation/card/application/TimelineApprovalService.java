package com.ssafy.apseogage.simulation.card.application;

import com.ssafy.apseogage.simulation.ai.chat.application.TwinBasisPort;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Scope;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Snapshot;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.TimelineMove;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * CARD-07 승인 오케스트레이션 (BE-032, Spec 2026-09-14-be032-...).
 *
 * <p><b>왜 {@link CardStorageService} 와 분리했는가.</b> {@code source.twinVersion} 재검증은
 * Financial 로의 Internal REST 호출({@code FIN-I04})이고, 그것을 저장 트랜잭션 안에서 하면
 * 외부 응답을 기다리는 동안 {@code scenario} 행의 {@code FOR UPDATE} 를 쥐고 있게 된다
 * (리뷰 체크리스트 §4 — "Transaction 안에서 외부 REST 호출을 하지 않는다"). 빈을 나눠
 * <b>검증을 먼저 끝내고</b> 그 다음에 트랜잭션 경계를 여는 순서를 강제한다.
 *
 * <p>{@code engineVersion}·{@code policyVersion} 대조는 하지 않는다 — 비교 대상인 CARD-06
 * 후보를 만드는 주체가 BE-033 이고 아직 없다. 이 값들이 생기면 여기에 추가한다.
 */
@Service
public class TimelineApprovalService {

	private static final Logger log = LoggerFactory.getLogger(TimelineApprovalService.class);

	private final CardStorageService storage;
	/** {@code financial.base-url} 이 비면 {@link TwinBasisPort} 빈 자체가 없다 — 그래서 Provider 다. */
	private final ObjectProvider<TwinBasisPort> twinBasis;

	public TimelineApprovalService(CardStorageService storage, ObjectProvider<TwinBasisPort> twinBasis) {
		this.storage = storage;
		this.twinBasis = twinBasis;
	}

	/**
	 * @param expectedTwinVersion CARD-06 후보가 딛고 선 Twin 버전. 계약상 조건부 필수이며
	 *     {@code null} 이면 Twin 대조를 건너뛴다(정책만 바꾸는 승인 등).
	 * @throws BusinessException {@code VERSION_CONFLICT} Twin 이 그 사이 바뀌었다 ·
	 *     {@code TWIN_NOT_READY} 확정 Twin 이 없다 · {@code SERVICE_UNAVAILABLE} 검증할 수 없다
	 */
	public Snapshot approve(Scope scope, String scenarioId, long expectedScenarioVersion,
			Long expectedTwinVersion, List<TimelineMove> moves, OperatingPolicy operatingPolicy) {

		if (expectedTwinVersion != null) {
			verifyTwinVersion(scope, expectedTwinVersion);
		}
		return storage.applyTimeline(scope, scenarioId, expectedScenarioVersion, moves, operatingPolicy);
	}

	private void verifyTwinVersion(Scope scope, long expectedTwinVersion) {
		TwinBasisPort port = twinBasis.getIfAvailable();
		if (port == null) {
			// 검증할 수단이 없는데 승인해 버리면 "확인했다"는 거짓이 된다. fail-closed 다.
			log.warn("Twin 기준 조회 포트가 없어 CARD-07 승인을 거절한다. businessId={}", scope.businessId());
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
		TwinBasisPort.Basis basis;
		try {
			// baseTwinVersionId 는 넘기지 않는다 — 필요한 것은 "지금 최신 확정 Twin 번호" 하나다.
			basis = port.fetch(scope.userId(), scope.businessId(), scope.storeId(), null);
		} catch (TwinBasisPort.TwinNotReadyException e) {
			throw new BusinessException(ErrorCode.TWIN_NOT_READY);
		} catch (TwinBasisPort.TwinBasisUnavailableException e) {
			log.info("Twin 기준 조회 실패로 CARD-07 승인을 거절한다. cause={}", e.getClass().getSimpleName());
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
		if (basis.twinVersion() != expectedTwinVersion) {
			// 후보를 계산한 뒤 Twin 이 갱신됐다. 그 배치는 더 이상 그 근거 위에 있지 않다.
			throw new BusinessException(ErrorCode.VERSION_CONFLICT);
		}
	}
}
