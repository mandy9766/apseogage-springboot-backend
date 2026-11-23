package com.ssafy.apseogage.simulation.run.presentation;

import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.run.application.SimulationResultQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * SIM-02·SIM-03 내부 API (docs/api-spec/internal/simulation.md, docs/api-spec/endpoints/sim.md).
 *
 * <p>호출자는 Gateway 뿐이다. {@code businessId}·{@code storeId} 는 Gateway 가 이미 검증한
 * 권한 문맥으로 신뢰하되, 조회는 {@link SimulationResultQuery} 가 DB 조건에 다시 넣는다 (NFR-007) —
 * {@code InternalSimulationJobController} 와 같은 방식이다.
 *
 * <p><b>{@code @Profile("api")}</b> — worker 전용 프로세스가 두 번째 진입점이 되지 않게 한다.
 *
 * <p>Gateway 의 공개 프록시 Controller(`/api/v1/businesses/{businessId}/stores/{storeId}/
 * simulation-results/**`)는 이번 범위가 아니다 — SIM-01(Job 접수)도 아직 그 단계까지 가지 않은
 * 기존 관례를 따른다.
 */
@RestController
@Profile("api")
@RequestMapping("/internal/simulation-results")
@Tag(name = "Simulation Result (내부)", description = """
		시뮬레이션 결과 리포트·일별 상세 조회 서비스 간 전용 API.
		호출자는 Gateway 뿐이며 사용자 인증·Ownership 은 Gateway 가 이미 검증했다.
		계약 정본: docs/api-spec/endpoints/sim.md [SIM-02]·[SIM-03]""")
public class InternalSimulationResultController {

	private final SimulationResultQuery query;

	public InternalSimulationResultController(SimulationResultQuery query) {
		this.query = query;
	}

	/** SIM-02 — 없거나 타 사업장이면 404 RESULT_NOT_FOUND. */
	@Operation(summary = "SIM-02 — 시뮬레이션 결과 리포트 조회", description = """
			완료된 SIMULATION Job 이 남긴 결과 하나를 리포트 한 벌로 읽는다.
			화면의 네 가지 질문에 대응한다 — WHEN(언제 부족해지나) · HOW MUCH(얼마가 모자라나) ·
			WHY(무엇 때문인가, 카드별 기여도) · WHAT IF(기본 예상과 얼마나 다른가).

			조회 시점에 다시 계산하지 않는다. Engine 이 실행 시점에 확정해 저장한 값을 그대로 옮긴다 —
			같은 resultId 를 몇 번을 읽어도 같은 숫자가 나와야 하고, 화면·리포트·AI 설명이
			서로 다른 값을 말하지 않게 하는 근거가 이것이다 (BE-023).

			본문은 Map 으로 내려가 이 명세에 스키마가 생성되지 않는다. 구성은 다음과 같다.
			· resultId · scenarioId · scenarioVersion · twinVersion — 이 결과가 딛고 선 버전들
			· resultKind — PREVIEW / FINAL / REEVALUATED / BACKTEST
			· monthly[] — 기준월 포함 12개월. month · endingBalance · inflow · outflow · targetLine
			· kpi — 최저 잔액 · 최대 부족액 · 안전마진 · 회복 시점 · 최소 유지 잔액 위반 여부
			· cardContributions[] — 카드별 기여 금액 (BE-025 · BE-025-1)
			· comparison — 기본 예상 대비 차이 (WHAT IF)

			모든 금액은 원 단위 정수다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "조회 성공 — 저장된 결과를 그대로 반환"),
			@ApiResponse(responseCode = "400", description = "VALIDATION_ERROR — resultId 형식이 res_ 접두어 규약을 벗어났다"),
			@ApiResponse(responseCode = "404", description = "RESULT_NOT_FOUND — 없거나 다른 사업장의 결과. 존재 여부 자체를 숨긴다 (NFR-007)")
	})
	@GetMapping("/{resultId}")
	public Map<String, Object> report(
			@Parameter(description = "조회할 결과의 공개 식별자. JOB-01 이 SUCCEEDED 와 함께 알려준다",
					example = "res_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			@PathVariable String resultId,
			@Parameter(description = "권한 경계. Gateway 가 Ownership 을 검증한 사업장이며 저장 계층이 조건에 다시 넣는다",
					example = "77")
			@RequestParam long businessId,
			@Parameter(description = "분석 단위. Financial Twin 은 매장과 1:1 이다", example = "42")
			@RequestParam long storeId) {
		return query.report(businessId, storeId, resultId(resultId));
	}

	/** SIM-03 — {@code from}/{@code to} 는 함께 생략하거나 함께 지정한다. */
	@Operation(summary = "SIM-03 — 일별 상세 조회", description = """
			SIM-02 의 월 단위 요약을 하루 단위로 펼쳐 본다. 30일 구간의 날짜별 시작 잔액 ·
			종료 잔액 · 유입 · 유출과, 그날 잔액을 움직인 이벤트 목록을 반환한다.

			월 요약만으로는 왜 그 달에 잔액이 무너졌는지 알 수 없다 — 월 중간에 카드 지출과
			정산 입금이 겹치는 날이 원인인 경우가 많기 때문이다. 그 하루를 짚는 것이 이 API 다 (BE-021).

			from/to 는 둘 다 주거나 둘 다 생략한다. 둘 다 생략하면 저장된 30일 전체를 준다.
			한쪽만 주거나 저장 범위 밖을 요청하면 400 INVALID_DATE_RANGE 다 —
			없는 구간을 빈 배열로 돌려주면 계산이 안 된 것인지 그날 거래가 없었던 것인지 구분할 수 없다.

			본문은 Map 으로 내려가 이 명세에 스키마가 생성되지 않는다. 구성은 다음과 같다.
			· resultId · from · to — 실제로 반환한 구간
			· daily[] — date · openingBalance · closingBalance · inflow · outflow
			· daily[].events[] — 그날의 현금 이동. 종류 · 금액 · 출처 카드""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "조회 성공"),
			@ApiResponse(responseCode = "400", description = "INVALID_DATE_RANGE — from/to 중 한쪽만 주었거나 저장 범위를 벗어났다"),
			@ApiResponse(responseCode = "404", description = "RESULT_NOT_FOUND — 없거나 다른 사업장의 결과")
	})
	@GetMapping("/{resultId}/daily")
	public Map<String, Object> daily(
			@Parameter(description = "조회할 결과의 공개 식별자", example = "res_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			@PathVariable String resultId,
			@Parameter(description = "권한 경계", example = "77") @RequestParam long businessId,
			@Parameter(description = "분석 단위", example = "42") @RequestParam long storeId,
			@Parameter(description = "구간 시작일. to 와 함께 주거나 함께 생략한다", example = "2026-09-01")
			@RequestParam(required = false) LocalDate from,
			@Parameter(description = "구간 종료일. from 과 함께 주거나 함께 생략한다", example = "2026-09-30")
			@RequestParam(required = false) LocalDate to) {
		if ((from == null) != (to == null)) {
			throw new BusinessException(ErrorCode.INVALID_DATE_RANGE);
		}
		return query.daily(businessId, storeId, resultId(resultId), from, to);
	}

	/** 형식이 틀린 값은 DB 까지 가기 전에 400 으로 끊는다 (PublicId.parse). */
	private static String resultId(String raw) {
		return PublicId.parse(PublicId.Prefix.RESULT, raw).value();
	}
}
