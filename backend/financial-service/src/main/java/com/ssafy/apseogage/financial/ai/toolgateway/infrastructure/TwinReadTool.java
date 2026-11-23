package com.ssafy.apseogage.financial.ai.toolgateway.infrastructure;

import com.ssafy.apseogage.financial.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput;
import com.ssafy.apseogage.financial.twin.domain.BaselineProjection;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinBaselineRepository;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.ToLongFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 확정 Financial Twin 의 최신 버전과 요청 월 집계를 읽는다 (AI-15, FR-AI-022).
 *
 * <p><b>SELECT 만 한다.</b> {@code financial} 스키마는 이 서비스가 소유하므로
 * 직접 조회가 정상 경로다 (CLAUDE.md §6). Internal REST 가 필요하지 않다.
 *
 * <p><b>이 Tool 이 돌려주는 값이 요약의 금융 정본이다.</b> AI 는 이 숫자를 인용만 하고
 * 다시 계산하지 않는다 (FR-AI-010). 상위 계층은 요약 문장의 금액·비율이 여기 있는 값과
 * 일치하는지 교차검증하고, 다르면 요약 전체를 폐기한다.
 *
 * <p>금액은 모두 <b>원 단위 정수</b>다 (FR-NORM-003). 비율만 소수점을 쓴다 — 금액이
 * 아니므로 정수 규칙에 걸리지 않는다.
 */
@Component
public class TwinReadTool implements ReadOnlyTool {

	private static final Logger log = LoggerFactory.getLogger(TwinReadTool.class);

	/** 전 구간 KST 다 (컬럼 TIMESTAMPTZ / PostgreSQL / JVM / 컨테이너가 일치). */
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	/**
	 * 최신 확정 Twin 버전.
	 *
	 * <p>{@code business_id} · {@code store_id} 가 WHERE 절에 함께 들어간다.
	 * DB 계정 권한은 스키마 단위라 사업장을 구분하지 못한다 — 격리는 이 조건이 한다
	 * (FR-AI-016, NFR-007).
 *
	 * <p><b>{@code IS NOT DISTINCT FROM} 인 이유</b> — {@code financial_twin.store_id} 가
	 * V12 부터 NULL 을 허용한다 (OI-040). 매장 없는 사업장의 공용 Twin 이 그 값이다.
	 * {@code = :storeId} 로 두면 {@code NULL = NULL} 이 참이 아니라 공용 Twin 을 조용히
	 * 못 찾는다. 범위가 정확히 일치하는 Twin 만 본다.
	 *
	 * <p>월별로 버전을 되감지 않는다. 고정된 버전 하나를 쓰고 그 안에서 월을 자른다
	 * (Spec 의 API 영향 — {@code month} 와 Twin 버전 관계).
	 *
	 * <p><b>{@code context.basis()} 가 고정한 버전만 읽는다</b> (FR-AI-014).
	 * 이전에는 {@code ORDER BY version_no DESC LIMIT 1} 로 항상 최신을 읽었는데,
	 * 그러면 요청이 v18 을 고정했는데 조회 도중 v19 가 확정되면 v19 를 읽는다 —
	 * 응답의 숫자와 {@code basis.twinVersion} 이 어긋난다. 재현성이 깨지는 지점이었다.
	 *
	 * <p>버전을 정하는 주체는 경로에 따라 다르다. {@code AI-11}(챗봇)은 클라이언트가,
	 * {@code AI-15}(진단 요약)는 {@code TwinVersionResolver} 가 최신 확정본으로 정한다.
	 * 어느 쪽이든 <b>Tool 은 정해진 버전만 읽는다.</b>
	 */
	private static final String VERSION_SQL = """
			SELECT v.twin_version_id                 AS twin_version_id,
			       v.version_no                      AS version_no,
			       v.as_of_at                        AS as_of_at,
			       v.source_synced_at                AS source_synced_at,
			       v.current_cash_balance            AS current_cash_balance,
			       v.confidence_level                AS confidence_level,
			       v.data_coverage_days              AS data_coverage_days,
			       v.unclassified_transaction_count  AS unclassified_count,
			       v.unmatched_settlement_count      AS unmatched_count
			  FROM financial.financial_twin t
			  JOIN financial.financial_twin_version v
			    ON v.financial_twin_id = t.financial_twin_id
			 WHERE t.business_id = :businessId
			   AND t.store_id IS NOT DISTINCT FROM CAST(:storeId AS BIGINT)
			   AND v.version_no  = :versionNo
			""";

	/**
	 * 요청 월의 확정 현금흐름 집계.
	 *
	 * <p>조건이 각각 이유를 갖는다.
	 *
	 * <ul>
	 *   <li>{@code flow_status = 'OBSERVED'} — 확정 실적만. 예정·계획을 섞으면 사용자가
	 *       실적으로 읽는다 (FR-NORM-002, Spec 설계 2)
	 *   <li>{@code affects_cash_balance} — 잔액에 영향 없는 항목 제외
	 *   <li>{@code category <> 'INTERNAL_TRANSFER'} — 계좌 간 이동은 매출도 비용도 아니다
	 *       (기획서 §21)
	 *   <li>{@code COALESCE(occurred_at, expected_at)} — 확정 흐름은 occurred_at 이 있지만
	 *       null 대비로 둔다
	 * </ul>
	 *
	 * <p>월 경계는 KST 반열린 구간이다. UTC 로 자르면 1일 09:00 이전 거래가 앞 달로 밀린다
	 * (Spec 설계 3).
	 */
	private static final String FLOW_SQL = """
			SELECT cf.direction                       AS direction,
			       cf.category                        AS category,
			       SUM(cf.amount)                     AS total
			  FROM financial.financial_twin_cash_flow cf
			 WHERE cf.twin_version_id      = :twinVersionId
			   AND cf.flow_status          = 'OBSERVED'
			   AND cf.affects_cash_balance = TRUE
			   AND (cf.category IS NULL OR cf.category <> 'INTERNAL_TRANSFER')
			   AND COALESCE(cf.occurred_at, cf.expected_at) >= :from
			   AND COALESCE(cf.occurred_at, cf.expected_at) <  :to
			 GROUP BY cf.direction, cf.category
			""";

	private final JdbcClient jdbcClient;

	/** 최근 1년 요약의 근거 — 요약 리포트 화면이 그리는 동결 진단 그 자체다. */
	private final TwinBaselineRepository baselines;

	public TwinReadTool(JdbcClient jdbcClient, TwinBaselineRepository baselines) {
		this.jdbcClient = jdbcClient;
		this.baselines = baselines;
	}

	@Override
	public ToolCode code() {
		return ToolCode.TWIN_SUMMARY_READ;
	}

	@Override
	public Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
		boolean year = "YEAR".equals(params.get("period"));
		YearMonth month = year ? null : YearMonth.parse(params.get("month"));

		Optional<VersionRow> found = jdbcClient.sql(VERSION_SQL)
				.param("businessId", context.businessId())
				.param("storeId", context.storeId())
				// 고정한 기준 버전만 읽는다 (FR-AI-014). 최신을 다시 고르지 않는다.
				.param("versionNo", context.basis().twinVersion())
				.query((rs, rowNum) -> new VersionRow(
						rs.getLong("twin_version_id"),
						rs.getLong("version_no"),
						rs.getObject("as_of_at", OffsetDateTime.class),
						rs.getObject("source_synced_at", OffsetDateTime.class),
						rs.getLong("current_cash_balance"),
						rs.getString("confidence_level"),
						(Integer) rs.getObject("data_coverage_days"),
						rs.getInt("unclassified_count"),
						rs.getInt("unmatched_count")))
				.optional();

		if (found.isEmpty()) {
			// 확정 Twin 이 없다. 오류가 아니다 — 게이트가 NO_DATA_AVAILABLE 로 바꾸고
			// 상위 계층이 409 TWIN_NOT_READY 를 판정한다.
			return Map.of();
		}

		VersionRow version = found.get();
		if (year) {
			// 동결 진단이 없는 버전(Baseline 이전)은 1년 요약의 근거가 없다 → TWIN_NOT_READY.
			return baselines.find(version.twinVersionId())
					.map(BaselineProjection::diagnostic)
					.filter(d -> d != null && !d.analyzedMonths().isEmpty())
					.map(d -> yearAggregate(version, d))
					.orElse(Map.of());
		}
		rejectFutureMonth(month, version.asOfAt());

		return aggregate(version, month);
	}

	/**
	 * 최근 1년(분석 기간 12개월) 집계 (OQ-065).
	 *
	 * <p><b>새로 계산하지 않는다.</b> 요약 리포트 화면이 보여주는 동결 진단
	 * ({@code diagnostic.analyzedMonths})의 값을 그대로 옮기고, 합계는 화면과 같은 방식
	 * (월별 합)으로만 낸다. 요약의 숫자와 화면의 숫자가 같아야 한다 (FR-AI-022).
	 *
	 * <ul>
	 *   <li>합계 — 화면처럼 <b>모든 달에 현금 근거가 있을 때만</b> 낸다. 한 달이라도 모르면
	 *       화면이 합계를 비워 두는데 요약만 말하면 안 된다
	 *   <li>월평균 — 동결 진단의 {@code monthlyAverage*}(완결 월 창)를 그대로 쓴다
	 *   <li>최고·최저 달 — 자료가 온전한({@code AVAILABLE}) 달 중에서만, 2개월 이상일 때만 고른다.
	 *       진행 중인 이번 달이 늘 "가장 적은 달" 이 되면 거짓 비교다
	 *   <li>잔액 — 화면처럼 잔액 근거가 온전할 때만
	 * </ul>
	 */
	private static Map<String, Object> yearAggregate(VersionRow version, BaselineProjection.Diagnostic d) {
		List<BaselineProjection.ActualMonth> months = d.analyzedMonths();
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("period", "YEAR");
		payload.put("fromMonth", months.getFirst().month());
		payload.put("month", months.getLast().month());

		if (months.stream().allMatch(TwinReadTool::hasCashEvidence)) {
			long in = 0L;
			long out = 0L;
			for (BaselineProjection.ActualMonth m : months) {
				in = Math.addExact(in, m.cashIn());
				out = Math.addExact(out, m.cashOut());
			}
			payload.put("yearCashIn", in);
			payload.put("yearCashOut", out);
			payload.put("yearNetCashFlow", Math.subtractExact(in, out));
		}

		List<BaselineProjection.ActualMonth> window = d.completedComparisonMonths();
		if (!window.isEmpty()) {
			payload.put("averageFromMonth", window.getFirst().month());
			payload.put("averageToMonth", window.getLast().month());
			payload.put("monthlyAverageCashIn", d.monthlyAverageCashIn());
			payload.put("monthlyAverageCashOut", d.monthlyAverageCashOut());
			payload.put("monthlyAverageNetCashFlow", d.monthlyAverageNetCashFlow());
		}

		List<BaselineProjection.ActualMonth> complete = months.stream()
				.filter(m -> m.dataStatus() == BaselineInput.Coverage.AVAILABLE)
				.toList();
		if (complete.size() >= 2) {
			pick(payload, "bestCashIn", complete, BaselineProjection.ActualMonth::cashIn, true);
			pick(payload, "worstCashIn", complete, BaselineProjection.ActualMonth::cashIn, false);
			pick(payload, "bestNetCashFlow", complete, BaselineProjection.ActualMonth::netCashFlow, true);
			pick(payload, "worstNetCashFlow", complete, BaselineProjection.ActualMonth::netCashFlow, false);
		}

		payload.put("currentCashBalance",
				d.cashBalanceCoverage() == BaselineInput.Coverage.AVAILABLE ? d.currentCashBalance() : null);
		payload.put("twinVersion", version.versionNo());
		payload.put("asOf", kst(version.asOfAt()));
		payload.put("sourceSyncedAt", kst(version.sourceSyncedAt()));
		payload.put("confidenceLevel", version.confidenceLevel());
		payload.put("dataCoverageDays", version.dataCoverageDays());
		payload.put("unclassifiedTransactionCount", version.unclassifiedCount());
		payload.put("unmatchedSettlementCount", version.unmatchedCount());
		return payload;
	}

	/** 가장 큰(작은) 달. 같으면 앞선 달이다 — 같은 Twin 에서 답이 흔들리지 않는다. */
	private static void pick(
			Map<String, Object> payload, String key, List<BaselineProjection.ActualMonth> months,
			ToLongFunction<BaselineProjection.ActualMonth> value, boolean highest) {

		BaselineProjection.ActualMonth chosen = months.getFirst();
		for (BaselineProjection.ActualMonth m : months) {
			long v = value.applyAsLong(m);
			long c = value.applyAsLong(chosen);
			if (highest ? v > c : v < c) {
				chosen = m;
			}
		}
		payload.put(key, value.applyAsLong(chosen));
		payload.put(key + "Month", chosen.month());
	}

	/** 화면({@code TwinViewService})과 같은 기준 — 근거 없는 달은 0원이 아니라 모름이다. */
	private static boolean hasCashEvidence(BaselineProjection.ActualMonth m) {
		return m.dataStatus() == BaselineInput.Coverage.AVAILABLE || m.cashIn() != 0 || m.cashOut() != 0;
	}

	/**
	 * 기준 시각보다 뒤인 월은 거절한다 (Spec 설계 4).
	 *
	 * <p>Twin 에 데이터가 없으면 0원 요약이 만들어지고, 사용자는 그것을
	 * "이번 달 매출 0원"으로 읽는다. 빈 결과보다 거절이 정확하다.
	 */
	private static void rejectFutureMonth(YearMonth month, OffsetDateTime asOfAt) {
		YearMonth basis = YearMonth.from(asOfAt.atZoneSameInstant(KST));
		if (month.isAfter(basis)) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR, "아직 집계되지 않은 기간입니다.");
		}
	}

	private Map<String, Object> aggregate(VersionRow version, YearMonth month) {
		OffsetDateTime from = month.atDay(1).atStartOfDay(KST).toOffsetDateTime();
		OffsetDateTime to = month.plusMonths(1).atDay(1).atStartOfDay(KST).toOffsetDateTime();

		long cashIn = 0L;
		long cashOut = 0L;
		long sales = 0L;
		long materialCost = 0L;
		boolean sawSales = false;
		boolean sawMaterialCost = false;

		for (FlowRow row : jdbcClient.sql(FLOW_SQL)
				.param("twinVersionId", version.twinVersionId())
				.param("from", from)
				.param("to", to)
				.query((rs, rowNum) -> new FlowRow(
						rs.getString("direction"),
						rs.getString("category"),
						rs.getLong("total")))
				.list()) {

			if ("IN".equals(row.direction())) {
				cashIn += row.total();
			} else {
				cashOut += row.total();
			}
			// "합이 0" 과 "분류된 근거가 없음" 을 구분한다 (S15P21A308-447).
			//
			// 자동 수집 경로는 분류를 하지 않는다 — 세 Normalizer 가 모두
			// TransactionCategory.UNKNOWN 을 넣고, 실제 분류는 사용자가 직접 할 때만
			// 붙는다. 그 상태에서 0 을 내보내면 요약 조립기가 그것을 확정 수치로 싣고,
			// AI 가 "매출은 0원입니다" 라고 말해도 교차검증을 통과한다. 근거 없는 값이
			// 아니라 근거 있는 틀린 값이라 기존 안전장치가 잡지 못한다.
			if ("SALES".equals(row.category())) {
				sales += row.total();
				sawSales = true;
			} else if ("MATERIAL_COST".equals(row.category())) {
				materialCost += row.total();
				sawMaterialCost = true;
			}
		}

		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("month", month.toString());
		payload.put("cashIn", cashIn);
		payload.put("cashOut", cashOut);
		payload.put("netCashFlow", cashIn - cashOut);
		payload.put("currentCashBalance", version.currentCashBalance());
		// 분류된 근거가 없으면 null 이다. 0 을 내보내면 요약이 "매출 0원" 을 확정
		// 수치로 말하게 된다 (S15P21A308-447).
		payload.put("sales", sawSales ? sales : null);
		payload.put("materialCost", sawMaterialCost ? materialCost : null);
		// 매출이 없거나 0이면 비율을 만들지 않는다. 0으로 나눈 값을 억지로 채우면
		// 근거 없는 수치가 요약에 들어간다 (FR-AI-022).
		payload.put("materialCostRatio",
				!sawSales || sales == 0 ? null : ratio(materialCost, sales));
		// 기준 시점과 버전을 함께 돌려준다 (FR-AI-014).
		payload.put("twinVersion", version.versionNo());
		payload.put("asOf", kst(version.asOfAt()));
		payload.put("sourceSyncedAt", kst(version.sourceSyncedAt()));
		payload.put("confidenceLevel", version.confidenceLevel());
		payload.put("dataCoverageDays", version.dataCoverageDays());
		// 요약이 다루지 못한 범위. 감추면 요약이 거짓이 된다 (Spec 설계 5).
		payload.put("unclassifiedTransactionCount", version.unclassifiedCount());
		payload.put("unmatchedSettlementCount", version.unmatchedCount());
		compareWithYearAverage(payload, version, month, cashIn - cashOut);
		return payload;
	}

	/**
	 * 이번 달 순현금흐름을 최근 1년 월평균과 견준다 (Spec 2026-09-26-ai-answer-polish 5).
	 *
	 * <p><b>차이를 여기서 낸다.</b> 모델에게 두 값을 주고 빼라고 하면 AI 가 금융 숫자를
	 * 계산하게 된다 (CLAUDE.md §7). 월평균은 요약 리포트 화면과 같은 동결 진단 값이다.
	 *
	 * <p>진행 중인 달이면 그렇다고 표시한다 — 완결 월 평균과 덜 끝난 달을 견주는 것이라
	 * 사장님이 그 사실을 알아야 한다.
	 *
	 * <p>비교는 덧붙이는 정보다. 동결 진단을 읽지 못해도 월 요약 자체는 막지 않는다.
	 */
	private void compareWithYearAverage(
			Map<String, Object> payload, VersionRow version, YearMonth month, long netCashFlow) {

		Optional<BaselineProjection.Diagnostic> diagnostic;
		try {
			diagnostic = baselines.find(version.twinVersionId()).map(BaselineProjection::diagnostic);
		} catch (RuntimeException e) {
			log.warn("월 요약 1년 평균 비교 생략 — 동결 진단을 읽지 못했다. twinVersion={} cause={}",
					version.versionNo(), e.getClass().getSimpleName());
			return;
		}
		diagnostic
				.filter(d -> d != null && d.monthlyAverageNetCashFlow() != null
						&& !d.completedComparisonMonths().isEmpty())
				.ifPresent(d -> {
					List<BaselineProjection.ActualMonth> window = d.completedComparisonMonths();
					payload.put("averageFromMonth", window.getFirst().month());
					payload.put("averageToMonth", window.getLast().month());
					payload.put("monthlyAverageNetCashFlow", d.monthlyAverageNetCashFlow());
					payload.put("netCashFlowVsAverage",
							Math.subtractExact(netCashFlow, d.monthlyAverageNetCashFlow()));
					payload.put("monthInProgress",
							month.equals(YearMonth.from(version.asOfAt().atZoneSameInstant(KST))));
				});
	}

	/** 소수점 첫째 자리 백분율. 금액이 아니므로 정수 규칙에 걸리지 않는다. */
	private static double ratio(long part, long whole) {
		return Math.round(part * 1000.0 / whole) / 10.0;
	}

	/**
	 * 시각을 KST 오프셋으로 정규화한다.
	 *
	 * <p>JDBC 드라이버는 {@code TIMESTAMPTZ} 를 UTC 오프셋({@code +00:00})의
	 * {@link OffsetDateTime} 으로 돌려준다. 같은 순간이지만 그대로 직렬화하면 응답에
	 * {@code 2026-09-01T00:00:00Z} 가 나가고, API 공통규약이 요구하는 {@code +09:00} 표기와
	 * 어긋난다 — 사용자가 9시간 이른 시각으로 읽는다.
	 *
	 * <p>이 프로젝트는 컬럼·PostgreSQL·JVM·컨테이너가 모두 KST 다. 표기도 맞춘다.
	 */
	private static OffsetDateTime kst(OffsetDateTime value) {
		return value == null ? null : value.atZoneSameInstant(KST).toOffsetDateTime();
	}

	/** 확정 Twin 버전 한 행. */
	private record VersionRow(
			long twinVersionId,
			long versionNo,
			OffsetDateTime asOfAt,
			OffsetDateTime sourceSyncedAt,
			long currentCashBalance,
			String confidenceLevel,
			Integer dataCoverageDays,
			int unclassifiedCount,
			int unmatchedCount) {
	}

	/** 방향·카테고리별 집계 한 행. */
	private record FlowRow(String direction, String category, long total) {
	}
}
