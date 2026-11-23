package com.ssafy.apseogage.financial.ai.context.infrastructure;

import com.ssafy.apseogage.financial.ai.context.domain.ContextPeriod;
import com.ssafy.apseogage.financial.ai.context.domain.FinancialContext;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 챗봇이 쓸 금융 Safe Context 를 읽는다 ({@code FIN-I02}).
 *
 * <p><b>{@code TwinReadTool} 과 나눠 두는 이유.</b> 그쪽은 <b>한 달</b>을 요약하는
 * 계산 입력이고 이쪽은 <b>사용자가 물어본 기간</b>의 설명 근거다. 필요한 필드가 다르고
 * 이쪽은 월별로 잘라 준다 — "재료비가 왜 올랐어?" 에 답하려면 전월과 비교해야 한다.
 *
 * <p><b>SELECT 만 한다.</b> {@code financial} 스키마는 이 서비스가 소유하므로 직접 조회가
 * 정상 경로다 (CLAUDE.md §6).
 */
@Component
public class FinancialContextReader {

	/** 전 구간 KST 다 (컬럼 TIMESTAMPTZ · PostgreSQL · JVM · 컨테이너가 일치). */
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	/**
	 * 최신 확정 Twin 버전.
	 *
	 * <p>{@code business_id} 와 {@code store_id} 를 함께 넣는다. DB 계정 권한은 스키마
	 * 단위라 사업장을 구분하지 못한다 — 격리는 이 조건이 한다 (`NFR-007`).
	 *
	 * <p><b>{@code IS NOT DISTINCT FROM} 인 이유</b> — {@code financial_twin.store_id} 가
	 * V12 부터 NULL 을 허용한다 (OI-040). 매장 없는 사업장의 공용 Twin 이 그 값이다.
	 * {@code = :storeId} 로 두면 PostgreSQL 에서 {@code NULL = NULL} 이 참이 아니라
	 * 공용 Twin 을 <b>조용히 못 찾는다</b> — 오류가 아니라 빈 결과라서 눈에 띄지 않는다.
	 * {@code storeId} 가 있으면 기존과 같고, {@code null} 이면 공용 Twin 을 찾는다.
	 * 범위가 정확히 일치하는 Twin 만 본다 — 매장 Twin 을 공용의 대체로 쓰지 않는다.
	 */
	private static final String VERSION_SQL = """
			SELECT v.twin_version_id, v.version_no, v.as_of_at, v.source_synced_at,
			       v.current_cash_balance,
			       v.unclassified_transaction_count, v.unmatched_settlement_count
			  FROM financial.financial_twin t
			  JOIN financial.financial_twin_version v
			    ON v.financial_twin_id = t.financial_twin_id
			 WHERE t.business_id = :businessId
			   AND t.store_id IS NOT DISTINCT FROM CAST(:storeId AS BIGINT)
			 ORDER BY v.version_no DESC
			 LIMIT 1
			""";

	/**
	 * 기간 안의 확정 현금흐름을 <b>월별·방향별·카테고리별</b>로 집계한다.
	 *
	 * <p>조건이 각각 이유를 갖는다 — {@code TwinReadTool} 과 같은 규칙이다.
	 *
	 * <ul>
	 *   <li>{@code flow_status = 'OBSERVED'} — 확정 실적만. 예정·계획을 섞으면 사용자가
	 *       실적으로 읽는다 (`FR-NORM-002`)
	 *   <li>{@code affects_cash_balance} — 잔액에 영향 없는 항목 제외
	 *   <li>{@code category <> 'INTERNAL_TRANSFER'} — 계좌 간 이동은 매출도 비용도 아니다
	 *       (기획서 §21)
	 * </ul>
	 *
	 * <p>월 경계는 KST 다. {@code date_trunc} 에 타임존을 명시한다 — 서버 설정에
	 * 의존하면 환경마다 다른 달로 잘린다.
	 *
	 * <p><b>{@code event_type} 도 함께 묶는다.</b> {@code category} 와 다른 축이다 —
	 * 분류 체계에 {@code RENT} 는 없고 ({@code event_type} 이다) {@code LABOR_COST} 도
	 * 없다 ({@code PAYROLL} 이다). 축을 섞으면 항상 0인 필드가 생긴다.
	 */
	private static final String MONTHLY_SQL = """
			SELECT to_char(
			         date_trunc('month', COALESCE(cf.occurred_at, cf.expected_at)
			                             AT TIME ZONE 'Asia/Seoul'),
			         'YYYY-MM')                     AS month,
			       cf.direction                     AS direction,
			       cf.category                      AS category,
			       cf.event_type                    AS event_type,
			       SUM(cf.amount)                   AS total
			  FROM financial.financial_twin_cash_flow cf
			 WHERE cf.twin_version_id      = :twinVersionId
			   AND cf.flow_status          = 'OBSERVED'
			   AND cf.affects_cash_balance = TRUE
			   AND (cf.category IS NULL OR cf.category <> 'INTERNAL_TRANSFER')
			   AND COALESCE(cf.occurred_at, cf.expected_at) >= :from
			   AND COALESCE(cf.occurred_at, cf.expected_at) <  :to
			 GROUP BY 1, 2, 3, 4
			 ORDER BY 1
			""";

	/**
	 * 기간 안의 POS 매출을 월별로 모은다 (Spec 2026-09-26 C4).
	 *
	 * <p>{@link #MONTHLY_SQL} 은 {@code affects_cash_balance = TRUE} 만 보므로 POS 매출이
	 * 빠진다 — 그것이 맞다. POS 매출은 매출 발생 정보이고 현금은 정산 입금으로 들어온다
	 * (BR-001). 두 값을 한 필드에 더하면 같은 매출을 두 번 센다. 그래서 따로 모아
	 * {@code posSales} 로만 내보낸다.
	 *
	 * <p>같은 Twin 버전의 행만 본다 — 입금 매출과 기준 시점이 어긋나지 않는다.
	 */
	private static final String POS_MONTHLY_SQL = """
			SELECT to_char(
			         date_trunc('month', cf.occurred_at AT TIME ZONE 'Asia/Seoul'),
			         'YYYY-MM')                     AS month,
			       SUM(cf.amount)                   AS total
			  FROM financial.financial_twin_cash_flow cf
			 WHERE cf.twin_version_id = :twinVersionId
			   AND cf.event_type      = 'POS_SALE'
			   AND cf.affects_cash_balance = FALSE
			   AND cf.flow_status     = 'OBSERVED'
			   AND cf.occurred_at    >= :from
			   AND cf.occurred_at    <  :to
			 GROUP BY 1
			""";

	private final JdbcClient jdbcClient;

	public FinancialContextReader(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	/**
	 * 기간의 금융 Safe Context.
	 *
	 * <p>기간은 {@link ContextPeriod} 가 이미 검증했다 — 이 타입이 존재한다는 것이
	 * 기간이 유효하다는 증거다.
	 *
	 * @throws BusinessException {@code TWIN_NOT_READY} — 확정 Twin 이 없다
	 */
	public FinancialContext read(long businessId, long storeId, ContextPeriod period) {
		VersionRow version = jdbcClient.sql(VERSION_SQL)
				.param("businessId", businessId)
				.param("storeId", storeId)
				.query((rs, rowNum) -> new VersionRow(
						rs.getLong("twin_version_id"),
						rs.getLong("version_no"),
						rs.getObject("as_of_at", OffsetDateTime.class),
						rs.getObject("source_synced_at", OffsetDateTime.class),
						rs.getLong("current_cash_balance"),
						rs.getInt("unclassified_transaction_count"),
						rs.getInt("unmatched_settlement_count")))
				.optional()
				.orElseThrow(() -> new BusinessException(ErrorCode.TWIN_NOT_READY));

		return new FinancialContext(
				period.from(), period.to(),
				version.twinVersionId(), version.versionNo(),
				kst(version.asOfAt()), kst(version.sourceSyncedAt()),
				version.currentCashBalance(),
				monthly(version.twinVersionId(), period),
				version.unclassifiedCount(), version.unmatchedCount());
	}

	/** 월별 집계. 데이터가 없는 달은 만들지 않는다 — 0원 행을 넣으면 "매출 0원" 으로 읽힌다. */
	private List<FinancialContext.Monthly> monthly(long twinVersionId, ContextPeriod period) {
		OffsetDateTime start = period.from().atStartOfDay(KST).toOffsetDateTime();
		// 종료일 포함. 반열린 구간으로 만들려면 다음 날 00:00 이다.
		OffsetDateTime endExclusive =
				period.to().plusDays(1).atStartOfDay(KST).toOffsetDateTime();

		Map<String, Accumulator> byMonth = new LinkedHashMap<>();

		for (Row row : jdbcClient.sql(MONTHLY_SQL)
				.param("twinVersionId", twinVersionId)
				.param("from", start)
				.param("to", endExclusive)
				.query((rs, rowNum) -> new Row(
						rs.getString("month"),
						rs.getString("direction"),
						rs.getString("category"),
						rs.getString("event_type"),
						rs.getLong("total")))
				.list()) {

			byMonth.computeIfAbsent(row.month(), m -> new Accumulator()).add(row);
		}

		// POS 만 있고 계좌 흐름이 없는 달은 만들지 않는다. 만들면 그 달의 현금 유입·유출이
		// 0원으로 확정 수치가 된다 — 계좌 자료가 없는 것이지 0원이 아니다.
		jdbcClient.sql(POS_MONTHLY_SQL)
				.param("twinVersionId", twinVersionId)
				.param("from", start)
				.param("to", endExclusive)
				.query((org.springframework.jdbc.core.RowCallbackHandler) rs -> {
					Accumulator acc = byMonth.get(rs.getString("month"));
					if (acc != null) {
						acc.posSales = rs.getLong("total");
					}
				});

		List<FinancialContext.Monthly> out = new ArrayList<>();
		byMonth.forEach((month, acc) -> out.add(acc.toMonthly(month)));
		return List.copyOf(out);
	}

	/**
	 * 시각을 KST 오프셋으로 정규화한다.
	 *
	 * <p>JDBC 드라이버는 {@code TIMESTAMPTZ} 를 UTC 오프셋으로 돌려준다. 그대로 나가면
	 * 공통규약의 {@code +09:00} 표기와 어긋나 사용자가 9시간 이른 시각으로 읽는다.
	 */
	private static OffsetDateTime kst(OffsetDateTime value) {
		return value == null ? null : value.atZoneSameInstant(KST).toOffsetDateTime();
	}

	/**
	 * 한 달의 방향·카테고리 합계를 모은다.
	 *
	 * <p><b>"합이 0" 과 "분류된 근거가 없음" 을 구분한다</b> ({@code S15P21A308-447}).
	 *
	 * <p>자동 수집 경로는 분류를 하지 않는다 — {@code BankTransactionNormalizer} ·
	 * {@code PosSaleNormalizer} · {@code SettlementExpectationNormalizer} 가 모두
	 * {@code TransactionCategory.UNKNOWN} 을 넣고, 실제 분류는 사용자가 직접 할 때만
	 * 붙는다. 그 상태에서 항목 합계를 {@code 0} 으로 내보내면 소비자는 그것을
	 * <b>확정 수치</b>로 싣고, AI 가 "매출은 0원입니다" 라고 말해도 교차검증을 통과한다.
	 * 근거 없는 값이 아니라 <b>근거 있는 틀린 값</b>이라 기존 안전장치가 잡지 못한다.
	 *
	 * <p>그래서 해당 분류의 행을 한 번도 보지 못했으면 {@code null} 을 돌려준다.
	 * 행이 있었는데 합이 0이면 <b>0을 그대로</b> 돌려준다 — 진짜 0을 숨기지 않는다.
	 * {@code materialCostRatio} 가 이미 같은 규칙을 쓰고 있다.
	 */
	private static final class Accumulator {
		private long cashIn;
		private long cashOut;

		// 값과 "봤는가" 를 함께 둔다. Long 하나로 합치면 덧셈마다 unboxing 이 생기고
		// null 검사가 누산 코드에 섞인다.
		private long sales;
		private boolean sawSales;
		private long materialCost;
		private boolean sawMaterialCost;
		private long laborCost;
		private boolean sawLaborCost;
		private long rent;
		private boolean sawRent;
		/** POS 매출. POS 행이 없는 달은 {@code null} — 0원 매출로 읽히지 않게 한다. */
		private Long posSales;

		void add(Row row) {
			if ("IN".equals(row.direction())) {
				cashIn += row.total();
			} else {
				cashOut += row.total();
			}
			switch (String.valueOf(row.category())) {
				case "SALES" -> {
					sales += row.total();
					sawSales = true;
				}
				case "MATERIAL_COST" -> {
					materialCost += row.total();
					sawMaterialCost = true;
				}
				// 인건비의 분류값은 PAYROLL 이다. LABOR_COST 라는 값은 존재하지 않는다.
				case "PAYROLL" -> {
					laborCost += row.total();
					sawLaborCost = true;
				}
				default -> {
					// 그 밖의 분류는 유입·유출 합계에만 반영한다.
					// 항목을 늘리려면 계약(FIN-I02)을 먼저 고친다.
				}
			}
			// 임대료는 분류가 아니라 event_type 이다. FIXED_OPEX 의 부분집합이므로
			// 주요 항목을 더해 총비용을 만들면 두 번 세어진다 — 계약에 경고를 적어 두었다.
			if ("RENT".equals(row.eventType())) {
				rent += row.total();
				sawRent = true;
			}
		}

		/** 분류된 항목이 하나라도 있었는가. 없으면 소비자가 사유를 표시한다. */
		boolean sawAnyClassifiedItem() {
			return sawSales || sawMaterialCost || sawLaborCost || sawRent;
		}

		FinancialContext.Monthly toMonthly(String month) {
			return new FinancialContext.Monthly(
					month, cashIn, cashOut, cashIn - cashOut,
					sawSales ? sales : null,
					sawMaterialCost ? materialCost : null,
					sawLaborCost ? laborCost : null,
					sawRent ? rent : null,
					// 매출이 없거나 0이면 비율을 만들지 않는다. 0으로 나눈 값을 억지로
					// 채우면 근거 없는 수치가 답변에 들어간다.
					!sawSales || sales == 0
							? null
							: Math.round(materialCost * 1000.0 / sales) / 10.0,
					posSales);
		}
	}

	private record Row(
			String month, String direction, String category, String eventType, long total) {
	}

	private record VersionRow(
			long twinVersionId,
			long versionNo,
			OffsetDateTime asOfAt,
			OffsetDateTime sourceSyncedAt,
			long currentCashBalance,
			int unclassifiedCount,
			int unmatchedCount) {
	}

	/** 조회 결과가 없을 때를 호출자가 구분할 수 있게 한다. */
	public Optional<FinancialContext> readIfPresent(
			long businessId, long storeId, ContextPeriod period) {

		try {
			return Optional.of(read(businessId, storeId, period));
		} catch (BusinessException e) {
			if (e.errorCode() == ErrorCode.TWIN_NOT_READY) {
				return Optional.empty();
			}
			throw e;
		}
	}
}
