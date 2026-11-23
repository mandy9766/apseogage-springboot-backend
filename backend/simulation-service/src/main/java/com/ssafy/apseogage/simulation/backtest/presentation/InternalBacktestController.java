package com.ssafy.apseogage.simulation.backtest.presentation;

import com.ssafy.apseogage.simulation.backtest.infrastructure.JdbcBacktestRunRepository;
import com.ssafy.apseogage.simulation.backtest.infrastructure.JdbcBacktestRunRepository.PersistedRun;
import com.ssafy.apseogage.simulation.backtest.infrastructure.JdbcBacktestTimelineRepository;
import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * BT-02 내부 API (QA-009 Spec §구현범위 8, docs/api-spec/endpoints/bt.md [BT-02]).
 *
 * <p>호출자는 Gateway 뿐이다 — {@code InternalSimulationResultController}와 같은 방식으로
 * {@code businessId}·{@code storeId} 를 DB 조건에 다시 넣는다(NFR-007).
 *
 * <p><b>{@code @Profile("api")}</b> — worker 전용 프로세스가 두 번째 진입점이 되지 않게 한다.
 *
 * <p>{@code SUCCEEDED} 결과만 {@code 200} 이다. 그 외 상태·실패 원인은 JOB-01 에서 조회한다 —
 * 이 Controller 는 완료 상태를 섞어 반환하지 않는다.
 */
@RestController
@Profile("api")
@RequestMapping("/internal/backtests")
@Tag(name = "Backtest (내부)", description = """
		QA-009 SEED 9→3 Holdout 백테스트 결과 조회 서비스 간 전용 API.
		호출자는 Gateway 뿐이며 사용자 인증·Ownership 은 Gateway 가 이미 검증했다.
		계약 정본: docs/api-spec/endpoints/bt.md [BT-02]""")
public class InternalBacktestController {

	private final JdbcBacktestRunRepository backtestRuns;
	private final JdbcBacktestTimelineRepository backtestTimelines;

	public InternalBacktestController(DataSource dataSource) {
		this.backtestRuns = new JdbcBacktestRunRepository(dataSource);
		this.backtestTimelines = new JdbcBacktestTimelineRepository(dataSource);
	}

	/** BT-02 — 없거나 타 사업장이면 404 BACKTEST_NOT_FOUND. 완료가 아니면 409 BACKTEST_NOT_COMPLETED. */
	@Operation(summary = "BT-02 — 백테스트 결과 조회", description = """
			이 서비스의 예측이 실제로 얼마나 맞았는지를 숫자로 보여준다.

			12개월 Seed 데이터에서 앞 9개월로만 학습해 뒤 3개월을 예측하고, 그 3개월의 실제값과
			맞춰본 결과다 (9 to 3 Holdout). 학습에 쓴 구간으로 스스로를 평가하면 항상 잘 맞는 것처럼
			보이기 때문에 뒷 3개월은 계산에서 완전히 가려둔다 (QA-009).

			정확도를 하나의 퍼센트로 요약하지 않는다. 데이터 범위 · 지표 · 한계를 함께 내려서
			사용자가 이 숫자를 어디까지 믿어야 하는지 알 수 있게 한다.

			매출 · 비용 지표는 null 로 내려가며 그것이 정상이다. null 인 이유를 구조화해 같이 준다 —
			예측값은 아직 생산자가 없어서 (OQ-031 · OQ-036), 실제값은 집계 방식이 정해지지 않아서
			(OQ-053) 이며 두 사유는 서로 다른 문제다. 하나로 묶어 0 이나 빈 값으로 내리지 않는다.

			SUCCEEDED 인 결과만 200 이다. 진행 중 · 실패 · 취소 상태와 실패 원인은 JOB-01 에서 본다 —
			이 API 가 완료와 미완료를 섞어 반환하면 화면이 무엇을 그려야 할지 판단할 수 없다.

			본문은 Map 으로 내려가 이 명세에 스키마가 생성되지 않는다. 구성은 다음과 같다.
			· backtestId
			· dataset — type · seedVersion · twinVersion
			· trainPeriod / testPeriod — 학습 구간과 평가 구간의 from · to
			· evaluationMethod · sampleCount · evaluatedHorizons (1 · 2 · 3개월 앞)
			· metrics — 전체 MAE · WAPE
			· metricsByHorizon — 1개월 앞 / 2개월 앞 / 3개월 앞으로 나눈 같은 지표
			· benchmarks — 비교 기준 (예: 직전 값 그대로 쓰기)
			· monthly[] — 월별 실제값과 예측값. 그래프가 이걸로 그려진다
			· versions — 데이터 · 모델 버전
			· limitations — 이 숫자를 믿을 때의 한계 설명""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "조회 성공 — SUCCEEDED 인 백테스트만"),
			@ApiResponse(responseCode = "400", description = "VALIDATION_ERROR — backtestId 형식이 규약을 벗어났다"),
			@ApiResponse(responseCode = "404", description = "BACKTEST_NOT_FOUND — 없거나 다른 사업장의 백테스트"),
			@ApiResponse(responseCode = "409", description = "BACKTEST_NOT_COMPLETED — 아직 끝나지 않았거나 지표가 비어 있다. 상태는 JOB-01 로 확인한다")
	})
	@GetMapping("/{backtestId}")
	public Map<String, Object> report(
			@Parameter(description = "조회할 백테스트의 공개 식별자. BACKTEST Job 이 SUCCEEDED 되면 JOB-01 이 알려준다",
					example = "bt_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			@PathVariable String backtestId,
			@Parameter(description = "권한 경계. 저장 계층이 조건에 다시 넣는다 (NFR-007)", example = "77")
			@RequestParam long businessId,
			@Parameter(description = "분석 단위", example = "42") @RequestParam long storeId) {
		PersistedRun run = backtestRuns.findByPublicId(businessId, storeId, backtestId(backtestId))
				.orElseThrow(() -> new BusinessException(ErrorCode.BACKTEST_NOT_FOUND));
		if (!"SUCCEEDED".equals(run.status())) {
			// 상태·실패 원인은 JOB-01 이 준다 — 이 Controller 는 완료 결과만 섞이지 않게 지킨다.
			throw new BusinessException(ErrorCode.BACKTEST_NOT_COMPLETED);
		}
		return toResponse(run, backtestTimelines.findMonthlyByBacktestPublicId(run.backtestId()));
	}

	private static Map<String, Object> toResponse(PersistedRun run, java.util.List<Map<String, Object>> monthly) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("backtestId", run.backtestId());

		Map<String, Object> dataset = new LinkedHashMap<>();
		dataset.put("type", run.datasetType());
		dataset.put("seedVersion", run.dataVersion());
		dataset.put("twinVersion", run.twinVersion());
		body.put("dataset", dataset);

		Map<String, Object> trainPeriod = new LinkedHashMap<>();
		trainPeriod.put("from", run.trainStart().atZone(java.time.ZoneOffset.UTC).toLocalDate().toString());
		trainPeriod.put("to", run.trainEnd().atZone(java.time.ZoneOffset.UTC).toLocalDate().toString());
		body.put("trainPeriod", trainPeriod);

		Map<String, Object> testPeriod = new LinkedHashMap<>();
		testPeriod.put("from", run.validationStart().atZone(java.time.ZoneOffset.UTC).toLocalDate().toString());
		testPeriod.put("to", run.validationEnd().atZone(java.time.ZoneOffset.UTC).toLocalDate().toString());
		body.put("testPeriod", testPeriod);

		body.put("evaluationMethod", run.evaluationMethod());
		body.put("sampleCount", run.sampleCount());
		body.put("evaluatedHorizons", java.util.List.of(1, 2, 3));

		// 지표 JSONB 가 비어 있으면 완료로 표시된 행이 실제로는 결과를 갖지 못했다는 뜻이다 —
		// NullPointerException 으로 500 을 내지 않고 미완료와 같은 409 로 돌려준다.
		if (!(run.metricsByHorizon() instanceof Map<?, ?> stored) || stored.isEmpty()) {
			throw new BusinessException(ErrorCode.BACKTEST_NOT_COMPLETED);
		}
		body.put("metrics", stored.get("overall"));
		body.put("metricsByHorizon", stored.get("byHorizon"));
		body.put("benchmarks", run.benchmarks());
		body.put("monthly", monthly);
		body.put("versions", run.versions());
		body.put("limitations", run.limitations());
		return body;
	}

	private static String backtestId(String raw) {
		return PublicId.parse(PublicId.Prefix.BACKTEST, raw).value();
	}
}
