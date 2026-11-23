package com.ssafy.apseogage.simulation.engine.application;

import com.ssafy.apseogage.simulation.engine.domain.DailyLedgerInput;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/**
 * Financial Twin Snapshot 을 받아오는 경계 (FIN-I01, CLAUDE.md §6).
 *
 * <p>Simulation 은 {@code financial} 스키마를 읽을 수 없다. Twin 은 Internal REST 로만 받는다.
 * <b>1 SimulationRun = 1 Snapshot</b> — Run 시작 시 한 번 부르고, 후보마다 다시 부르지 않는다.
 *
 * <p>Port 로 나눈 이유는 테스트다. Financial 이 아직 FIN-I01 을 구현하지 않았고,
 * 구현돼도 Worker 테스트가 다른 서비스 기동에 묶이면 안 된다.
 *
 * <p><b>이 포트는 "최신" 을 요청하지 않는다.</b> Job 은 접수 시점에 고정한 {@code twinVersion} 으로
 * 끝까지 계산한다 (BR-020 — "장기 Job 은 시작 시점 Twin 버전으로 완료한다"). 계약 자체는
 * {@code latest} 를 허용하지만(FIN-I01 §1) 그것을 쓰지 않는 것은 이 경로의 선택이지 계약의
 * 제약이 아니다.
 */
public interface TwinSnapshotPort {

	/** Dedicated service identity; implementations must explicitly opt in. */
	default ProjectionInputs fetchSystemProjectionInputs(long businessId, long storeId, long twinVersion,
			Money minimumReserve, String requestId) {
		throw new IllegalArgumentException("System Twin snapshot reads are not configured");
	}


	/**
	 * 30일 일별·기준월 포함 12개월 월별 두 축의 입력을 <b>한 번의 조회</b>로 만든다
	 * (BE-023, Spec 2026-09-10-simulation-result-persistence §구현범위 1).
	 *
	 * <p>{@code runDaily}·{@code runMonthly}(BE-021·BE-022) 두 진입점은 서로 다른 입력 타입
	 * ({@link DailyLedgerInput}·{@link MonthlyProjectionInput})을 받는데, 그 둘을 각각 만들려고
	 * Twin 을 두 번 조회하면 그 사이 Twin 이 갱신됐을 때 두 축이 서로 다른 Snapshot 을 보게 된다.
	 * 이 메서드는 FIN-I01 응답 하나를 양쪽 입력으로 정규화해 <b>1 SimulationRun = 1 Twin Snapshot</b>
	 * (CLAUDE.md §6) 을 지킨다.
	 *
	 * <p>{@code monthlyGoals}는 여기서 받지 않는다 — 월별 목표 산정은 BE-024(OperatingPolicy)
	 * 소유다. BE-023 은 목표가 없는 것으로 두고 {@code minimumGoalMargin}을 {@code null}로 남긴다
	 * (BR-007).
	 *
	 * @param minimumReserve 접수 시 고정한 최소 유지 잔액. Twin Snapshot 에는 없어 호출자가 넘긴다 (BR-006)
	 * @param requestedByUserId 접수 시 인증된 실행 사용자. 없으면 HTTP 어댑터가 호출 전에 거절한다
	 * @throws TwinUnavailableException Financial 연결 불가·타임아웃·5xx — 재시도 가능
	 * @throws TwinNotFoundException 그 버전이 없다 — 재시도해도 같다
	 * @throws IllegalArgumentException FIN-I01 응답이 계약과 다르거나, 12개월 월별 전망 입력이
	 *     불완전하다(OQ-031). 재시도해도 같은 결과라 {@code INVALID_JOB_INPUT}으로 옮긴다
	 */
	ProjectionInputs fetchProjectionInputs(
			long businessId, long storeId, long twinVersion, Money minimumReserve, String requestId,
			Long requestedByUserId);

	/** Legacy callers have no actor; the HTTP adapter must reject them without fabricating one. */
	default ProjectionInputs fetchProjectionInputs(
			long businessId, long storeId, long twinVersion, Money minimumReserve, String requestId) {
		return fetchProjectionInputs(businessId, storeId, twinVersion, minimumReserve, requestId, null);
	}

	/**
	 * @param twinVersionId Financial 내부 PK (OQ-014)
	 */
	record ProjectionInputs(DailyLedgerInput daily, MonthlyProjectionInput monthly, long twinVersionId,
			List<Money> baselineRevenue, Map<YearMonth, Money> baselineOperatingExpense,
			BaselineProvenance baselineProvenance) {
		public ProjectionInputs {
			baselineRevenue = baselineRevenue == null ? null : List.copyOf(baselineRevenue);
			baselineOperatingExpense = baselineOperatingExpense == null ? null : Map.copyOf(baselineOperatingExpense);
		}

		public ProjectionInputs(DailyLedgerInput daily, MonthlyProjectionInput monthly, long twinVersionId) {
			this(daily, monthly, twinVersionId, null, null, null);
		}

		public ProjectionInputs(DailyLedgerInput daily, MonthlyProjectionInput monthly, long twinVersionId,
				List<Money> baselineRevenue, Map<YearMonth, Money> baselineOperatingExpense) {
			this(daily, monthly, twinVersionId, baselineRevenue, baselineOperatingExpense, null);
		}
	}

	/** Frozen FIN-I01 provenance; no lookup of current sources is needed to replay the version. */
	record BaselineProvenance(Instant asOf, String modelVersion, String assumptionVersion, String sourceScope) {}

	class TwinUnavailableException extends RuntimeException {
		public TwinUnavailableException(String message, Throwable cause) {
			super(message, cause);
		}
	}

	class TwinNotFoundException extends RuntimeException {
		public TwinNotFoundException(String message) {
			super(message);
		}
	}
}
