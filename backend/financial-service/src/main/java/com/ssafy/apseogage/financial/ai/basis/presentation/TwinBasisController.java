package com.ssafy.apseogage.financial.ai.basis.presentation;

import com.ssafy.apseogage.financial.ai.basis.infrastructure.TwinBasisReader;
import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Twin 기준 버전 조회 ({@code FIN-I04}).
 *
 * <p><b>{@code AI-14} 의 전제 조건이다.</b> Simulation 은 {@code financial} 스키마를
 * 읽을 수 없으므로(CLAUDE.md §6) 최신 확정 Twin 의 버전 번호를 스스로 알 수 없다.
 * {@code AI-11} 이 {@code expectedBasis.twinVersion} 을 필수로 받고({@code OQ-020})
 * 그 값의 출처가 {@code AI-14} 인 이상, 이 계약 없이는 챗봇 진입 경로가 성립하지 않는다
 * ({@code OQ-026}).
 *
 * <p>{@code FIN-I02}·{@code FIN-I03} 이 세운 {@code /internal} 패턴을 그대로 따른다 —
 * 범위는 헤더가 정본이고({@code OQ-013}) 경로의 {@code storeId} 는 자원 식별자
 * 역할만 한다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}")
public class TwinBasisController {

	private final TwinBasisReader reader;

	public TwinBasisController(TwinBasisReader reader) {
		this.reader = reader;
	}

	/**
	 * 최신 확정 Twin 의 기준과, (선택) 지정한 버전의 번호.
	 *
	 * <p><b>{@code stale} 을 판정하지 않는다.</b> Financial 은 시나리오를 모른다.
	 * 두 숫자를 돌려주고 비교는 소비자({@code AI-14})가 한다.
	 *
	 * @param versionId {@code financial_twin_version.twin_version_id}. Simulation 의
	 *                  {@code scenario_version.base_twin_version_id} 가 이 PK 를 들고
	 *                  있어서 버전 번호로 바꿔야 한다 ({@code OQ-014})
	 */
	@GetMapping("/twin-basis")
	public TwinBasisResponse twinBasis(
			@PathVariable long storeId,
			@RequestParam(required = false) Long versionId,
			InternalContext context) {

		if (!context.matchesStore(storeId)) {
			// 403 을 쓰지 않는다 — 자원 존재를 알려주지 않는다 (공통규약 §13.4).
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
		if (versionId != null && versionId <= 0) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "기준 버전 식별자가 올바르지 않습니다.");
		}

		// 확정 Twin 이 없으면 여기서 409 다. 빈 기준으로 200 을 주지 않는다 —
		// 소비자가 그것을 AI-11 에 넘기면 근거 없는 버전으로 답변이 만들어진다.
		TwinBasisReader.Version latest = reader.latest(context.businessId(), storeId);

		TwinBasisReader.Version requested = versionId == null
				? null
				: reader.byId(context.businessId(), storeId, versionId)
						// 남의 매장 버전이면 404 다. "있지만 당신 것이 아니다"를 구분해
						// 알려주지 않는다.
						.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

		return TwinBasisResponse.of(latest, requested);
	}
}
