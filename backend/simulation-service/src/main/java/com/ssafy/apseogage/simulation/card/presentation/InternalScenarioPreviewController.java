package com.ssafy.apseogage.simulation.card.presentation;

import com.ssafy.apseogage.simulation.card.application.CardStorageService.Scope;
import com.ssafy.apseogage.simulation.card.application.ScenarioPreviewService;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.web.InternalContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * CARD-08 편집기 미리보기 내부 API (BE-044, docs/api-spec/endpoints/card.md [CARD-08]).
 *
 * <p>{@link InternalTimelineController}(CARD-07) 와 같은 규약이다 — 호출자는 Gateway 뿐이고,
 * {@code /internal/**} 은 Nginx 가 외부에서 차단하는 private-network 전용 경로이며,
 * {@code @Profile("api")} 로 worker 노드가 두 번째 진입점이 되지 않게 한다(NFR-009).
 * 사용자 인증·Ownership 판정은 Gateway 가 이미 끝냈고, 그래도 저장 계층이 {@code businessId}·
 * {@code storeId} 를 다시 조건에 넣는다(NFR-007).
 *
 * <p><b>공개 라우팅은 이 작업 범위가 아니다.</b> Gateway 가 {@code POST /api/v1/businesses/
 * {businessId}/stores/{storeId}/scenarios/{scenarioId}/preview} 를 이 경로로 중계하는 설정은
 * 별도 작업이다(Spec §제외 범위 — CARD-06·CARD-07 과 같은 관례).
 */
@RestController
@Profile("api")
@RequestMapping("/internal/scenarios")
@Tag(name = "편집기 미리보기 (내부)", description = """
		CARD-08 — 저장된 카드 배치를 12개월 월말 잔액으로 계산해 응답만 돌려준다.
		결과를 저장하지 않으며 resultId 를 발급하지 않는다 (BR-016).
		계약 정본: docs/api-spec/endpoints/card.md [CARD-08]""")
public class InternalScenarioPreviewController {

	private final ScenarioPreviewService preview;

	public InternalScenarioPreviewController(ScenarioPreviewService preview) {
		this.preview = preview;
	}

	@PostMapping("/{scenarioId}/preview")
	@Operation(summary = "CARD-08 편집기 미리보기", description = """
			카드를 편집하는 중에 결과가 어떻게 되는지 가볍게 확인한다.
			저장된 실행 월 그대로 12개월 월말 잔액과 같은 월의 목표선을 계산해 응답만 돌려준다.

			결과를 저장하지 않고 resultId 도 발급하지 않는다 (BR-016). 편집 중 미리보기가 정식 결과로
			남으면 히스토리가 확정되지 않은 중간 상태로 가득 차고, 무엇이 사용자가 실제로 실행한
			미래인지 구분할 수 없게 된다. 저장이 필요하면 SIM-01 로 실행한다.

			요청의 inputVersion 은 손대지 않고 그대로 돌려준다 — 편집기가 늦게 도착한 응답이
			어느 입력에 대한 것인지 가려내는 데 쓴다.

			요청의 scenarioVersion 이 실제 계산 버전과 다르면 previewStatus=STALE 로 알린다.
			그때도 계산은 막지 않는다 — 결과는 항상 현재 저장된 최신 상태로 낸다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "계산 성공 (저장하지 않는다)"),
			@ApiResponse(responseCode = "409", description = "TWIN_NOT_READY"),
			@ApiResponse(responseCode = "422", description = "INCOMPLETE_CARD_EXISTS · INVALID_EXECUTION_MONTHS"),
			@ApiResponse(responseCode = "503", description = "ENGINE_UNAVAILABLE")
	})
	public ScenarioPreviewService.Preview preview(
			@Parameter(description = "미리 볼 시나리오의 공개 식별자", example = "scn_01JG2M7XKPZ9WY2RTBCDEF")
			@PathVariable String scenarioId,
			InternalContext context,
			@Parameter(description = "요청 추적 ID. 없으면 서버가 만든다 (NFR-024)")
			@RequestHeader(value = "X-Request-Id", required = false) String requestId,
			@Valid @RequestBody ScenarioPreviewRequest request) {

		if (!context.hasStore()) {
			// 매장 범위가 없는 호출은 이 자원을 지목할 수 없다. 존재 여부를 알려주지 않는다.
			throw BusinessException.notFound();
		}
		Scope scope = new Scope(context.userId(), context.businessId(), context.storeId());
		List<ScenarioPreviewService.PlacementOverride> placements = request.placements() == null ? List.of()
				: request.placements().stream().map(p -> new ScenarioPreviewService.PlacementOverride(
						p.cardId(), YearMonth.parse(p.executionMonth()))).toList();
		return preview.preview(scope, scenarioId, request.twinVersion(), request.scenarioVersion(),
				request.inputVersion(), placements, traceId(requestId));
	}

	private static String traceId(String value) {
		return (value == null || value.isBlank()) ? UUID.randomUUID().toString() : value;
	}
}
