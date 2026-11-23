package com.ssafy.apseogage.financial.ai.context;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.ai.context.domain.ContextPeriod;
import com.ssafy.apseogage.financial.ai.context.domain.FinancialContext;
import com.ssafy.apseogage.financial.ai.context.infrastructure.FinancialContextReader;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * {@code FIN-I02} 집계 규칙을 실제 PostgreSQL 로 검증한다.
 *
 * <p>이 응답이 그대로 LLM 프롬프트의 확정 수치가 되고, 교차검증의 기준값이 된다
 * ({@code FR-AI-010}). 여기서 틀린 숫자가 나오면 검증을 통과한 <b>틀린 답변</b>이 된다 —
 * 검증기가 잡을 수 없는 유일한 종류의 오류다. 그래서 mock 이 아니라 DB 로 본다.
 *
 * <p>{@code laborCost}·{@code rent} 를 특히 본다. {@code category} 와 {@code event_type}
 * 은 서로 다른 축이라, 축을 섞으면 <b>오류 없이 항상 0</b>이 나온다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class FinancialContextReaderTest {

	private static final long BUSINESS_ID = 71L;
	private static final long OTHER_BUSINESS_ID = 72L;
	private static final long STORE_ID = 61L;
	private static final long OTHER_STORE_ID = 62L;
	private static final long TWIN_ID = 3100L;
	private static final long OTHER_TWIN_ID = 3101L;
	private static final long VERSION_ID = 4100L;
	private static final long OTHER_VERSION_ID = 4101L;
	private static final long VERSION_NO = 18L;

	private static final OffsetDateTime AS_OF =
			OffsetDateTime.of(2026, 9, 1, 9, 0, 0, 0, ZoneOffset.ofHours(9));

	/** 2026-06-01 ~ 2026-08-31 — 계약 예시와 같은 3개월. */
	private static final ContextPeriod PERIOD =
			new ContextPeriod(LocalDate.of(2026, 6, 1), LocalDate.of(2026, 8, 31));

	private long nextId = 6000L;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private FinancialContextReader reader;

	@BeforeEach
	void setUp() {
		clean();
		nextId = 6000L;
		insertTwin(TWIN_ID, BUSINESS_ID, STORE_ID);
		insertVersion(VERSION_ID, TWIN_ID, 3, 0);
	}

	/**
	 * 뒷정리를 반드시 한다. Testcontainer 를 테스트 전체가 공유하므로 남긴 행이
	 * 다른 테스트의 삭제를 FK 위반으로 실패시킨다.
	 */
	@AfterEach
	void tearDown() {
		clean();
	}

	private void clean() {
		jdbc.sql("DELETE FROM financial.financial_twin_cash_flow").update();
		jdbc.sql("DELETE FROM financial.diagnostic_snapshot").update();
		jdbc.sql("DELETE FROM financial.financial_twin_baseline").update();
		jdbc.sql("DELETE FROM financial.financial_twin_version").update();
		jdbc.sql("DELETE FROM financial.financial_twin").update();
		jdbc.sql("DELETE FROM financial.cash_flow_event").update();
	}

	private static OffsetDateTime kst(int month, int day, int hour) {
		return OffsetDateTime.of(2026, month, day, hour, 0, 0, 0, ZoneOffset.ofHours(9));
	}

	private FinancialContext read() {
		return reader.read(BUSINESS_ID, STORE_ID, PERIOD);
	}

	private static FinancialContext.Monthly august(FinancialContext c) {
		return c.monthly().stream()
				.filter(m -> m.month().equals("2026-08"))
				.findFirst()
				.orElseThrow(() -> new AssertionError("2026-08 집계가 없다"));
	}

	@Nested
	@DisplayName("주요 항목 — category 와 event_type 은 다른 축이다")
	class Categories {

		@Test
		@DisplayName("laborCost 는 PAYROLL 분류에서 나온다")
		void laborCostFromPayroll() {
			// 존재하지 않는 값(LABOR_COST)으로 맞추면 오류 없이 0이 나온다.
			flow("OUT", "PAYROLL", "PAYROLL", 5_400_000L, kst(8, 25, 12));

			assertThat(august(read()).laborCost()).isEqualTo(5_400_000L);
		}

		@Test
		@DisplayName("rent 는 event_type = RENT 에서 나온다")
		void rentFromEventType() {
			// 분류는 FIXED_OPEX 다. 분류로 찾으면 영원히 0이다.
			flow("OUT", "FIXED_OPEX", "RENT", 2_200_000L, kst(8, 5, 12));

			assertThat(august(read()).rent()).isEqualTo(2_200_000L);
		}

		@Test
		@DisplayName("rent 는 그 달 유출 합계에도 들어간다 — 부분집합이다")
		void rentIsSubsetOfCashOut() {
			flow("OUT", "FIXED_OPEX", "RENT", 2_200_000L, kst(8, 5, 12));
			flow("OUT", "FIXED_OPEX", "UTILITY", 300_000L, kst(8, 6, 12));

			FinancialContext.Monthly m = august(read());

			assertThat(m.rent()).isEqualTo(2_200_000L);
			assertThat(m.cashOut()).isEqualTo(2_500_000L);
		}

		@Test
		@DisplayName("매출·재료비를 분류로 센다")
		void salesAndMaterialCost() {
			flow("IN", "SALES", "POS_SALE", 32_400_000L, kst(8, 15, 12));
			flow("OUT", "MATERIAL_COST", "MATERIAL", 8_262_000L, kst(8, 20, 12));

			FinancialContext.Monthly m = august(read());

			assertThat(m.sales()).isEqualTo(32_400_000L);
			assertThat(m.materialCost()).isEqualTo(8_262_000L);
			assertThat(m.cashIn()).isEqualTo(32_400_000L);
			assertThat(m.netCashFlow()).isEqualTo(32_400_000L - 8_262_000L);
		}
	}

	@Nested
	@DisplayName("POS 매출은 입금 매출과 다른 축이다 (BR-001, Spec 2026-09-26 C4)")
	class PosSales {

		@Test
		@DisplayName("잔액에 영향 없는 POS_SALE 합계가 posSales 로 따로 나온다 — sales·cashIn 에 섞이지 않는다")
		void posSalesSeparateFromDeposits() {
			flow("IN", "SALES", "BANK_TRANSACTION", 30_000_000L, kst(8, 15, 12));
			flow("IN", "SALES", "POS_SALE", 20_000_000L, "OBSERVED", false, kst(8, 10, 0));
			flow("IN", "SALES", "POS_SALE", 13_100_000L, "OBSERVED", false, kst(8, 11, 0));
			// 예정 POS 는 실적이 아니다.
			flow("IN", "SALES", "POS_SALE", 99_000_000L, "EXPECTED", false, kst(8, 29, 0));

			FinancialContext.Monthly m = august(read());

			assertThat(m.posSales()).isEqualTo(33_100_000L);
			assertThat(m.sales()).isEqualTo(30_000_000L);
			assertThat(m.cashIn()).isEqualTo(30_000_000L);
		}

		@Test
		@DisplayName("POS 자료가 없으면 null 이다 — 0원 매출로 읽히지 않는다")
		void noPosIsNull() {
			flow("IN", "SALES", "BANK_TRANSACTION", 30_000_000L, kst(8, 15, 12));

			assertThat(august(read()).posSales()).isNull();
		}

		@Test
		@DisplayName("계좌 흐름이 없는 달은 POS 만으로 만들지 않는다 — 현금 유입 0원이 확정 수치가 된다")
		void posOnlyMonthNotCreated() {
			flow("IN", "SALES", "POS_SALE", 20_000_000L, "OBSERVED", false, kst(7, 10, 0));

			assertThat(read().monthly()).isEmpty();
		}
	}

	@Nested
	@DisplayName("확정 실적만 집계한다 (FR-NORM-002)")
	class ObservedOnly {

		@Test
		@DisplayName("EXPECTED 는 섞이지 않는다")
		void excludesExpected() {
			flow("IN", "SALES", "POS_SALE", 10_000_000L, "OBSERVED", true, kst(8, 10, 12));
			flow("IN", "SALES", "POS_SALE", 99_000_000L, "EXPECTED", true, kst(8, 28, 12));

			assertThat(august(read()).sales()).isEqualTo(10_000_000L);
		}

		@Test
		@DisplayName("잔액에 영향 없는 항목은 제외한다")
		void excludesNonCash() {
			flow("OUT", "FIXED_OPEX", "UTILITY", 88_000_000L, "OBSERVED", false, kst(8, 28, 12));

			assertThat(read().monthly()).isEmpty();
		}

		@Test
		@DisplayName("INTERNAL_TRANSFER 는 매출도 비용도 아니다")
		void excludesInternalTransfer() {
			flow("IN", "SALES", "POS_SALE", 1_000_000L, kst(8, 10, 12));
			flow("IN", "INTERNAL_TRANSFER", "INTERNAL_TRANSFER", 77_000_000L, kst(8, 28, 12));

			FinancialContext.Monthly m = august(read());

			assertThat(m.sales()).isEqualTo(1_000_000L);
			assertThat(m.cashIn()).isEqualTo(1_000_000L);
		}
	}

	@Nested
	@DisplayName("월 경계는 KST 다")
	class MonthBoundary {

		@Test
		@DisplayName("1일 00:00 KST 거래는 그 달에 든다")
		void firstInstantOfMonth() {
			// UTC 로 자르면 전월 15:00 이 되어 7월로 밀린다.
			flow("IN", "SALES", "POS_SALE", 1_000_000L, kst(8, 1, 0));

			assertThat(august(read()).sales()).isEqualTo(1_000_000L);
		}

		@Test
		@DisplayName("말일 23:59 KST 거래도 그 달에 든다")
		void lastInstantOfMonth() {
			flow("IN", "SALES", "POS_SALE", 2_000_000L, kst(8, 31, 23));

			assertThat(august(read()).sales()).isEqualTo(2_000_000L);
		}

		@Test
		@DisplayName("기간 밖의 달은 담지 않는다")
		void outsidePeriod() {
			flow("IN", "SALES", "POS_SALE", 3_000_000L, kst(5, 31, 12));
			flow("IN", "SALES", "POS_SALE", 4_000_000L, kst(9, 1, 12));

			assertThat(read().monthly()).isEmpty();
		}

		@Test
		@DisplayName("달마다 따로 집계한다 — 전월 비교가 이 계약의 목적이다")
		void perMonth() {
			flow("IN", "SALES", "POS_SALE", 30_000_000L, kst(7, 15, 12));
			flow("IN", "SALES", "POS_SALE", 32_400_000L, kst(8, 15, 12));

			List<FinancialContext.Monthly> monthly = read().monthly();

			assertThat(monthly).hasSize(2);
			assertThat(monthly).extracting(FinancialContext.Monthly::month)
					.containsExactly("2026-07", "2026-08");
		}

		@Test
		@DisplayName("데이터가 없는 달은 만들지 않는다 — 0원 행은 매출 0원 으로 읽힌다")
		void noEmptyMonths() {
			flow("IN", "SALES", "POS_SALE", 32_400_000L, kst(8, 15, 12));

			assertThat(read().monthly()).hasSize(1);
		}
	}

	@Nested
	@DisplayName("재료비 비중")
	class MaterialCostRatio {

		@Test
		@DisplayName("소수점 첫째 자리로 맞춘다 — 교차검증이 완전일치다")
		void oneDecimal() {
			flow("IN", "SALES", "POS_SALE", 32_400_000L, kst(8, 15, 12));
			flow("OUT", "MATERIAL_COST", "MATERIAL", 8_262_000L, kst(8, 20, 12));

			assertThat(august(read()).materialCostRatio()).isEqualTo(25.5);
		}

		@Test
		@DisplayName("매출이 0이면 null 이다 — 억지로 0을 채우면 근거 없는 수치가 된다")
		void nullWhenNoSales() {
			flow("OUT", "MATERIAL_COST", "MATERIAL", 500_000L, kst(8, 20, 12));

			assertThat(august(read()).materialCostRatio()).isNull();
		}
	}

	@Nested
	@DisplayName("사업장 격리 (NFR-007)")
	class Isolation {

		@Test
		@DisplayName("소유하지 않은 사업장으로는 조회되지 않는다")
		void otherBusiness() {
			// store 는 사업장 하나에만 속한다 (UNIQUE(store_id)). 그래서 실제 유출
			// 시나리오는 "맞는 storeId + 남의 businessId" 다 — DB 계정 권한은 스키마
			// 단위라 사업장을 구분하지 못하므로 SQL 조건이 유일한 방어다.
			assertThatThrownBy(() -> reader.read(OTHER_BUSINESS_ID, STORE_ID, PERIOD))
					.isInstanceOf(BusinessException.class);
		}

		@Test
		@DisplayName("store_id 가 다르면 조회되지 않는다")
		void otherStore() {
			assertThatThrownBy(() -> reader.read(BUSINESS_ID, OTHER_STORE_ID, PERIOD))
					.isInstanceOf(BusinessException.class);
		}

		@Test
		@DisplayName("다른 사업장의 거래가 합계에 섞이지 않는다")
		void noCrossBusinessLeak() {
			insertTwin(OTHER_TWIN_ID, OTHER_BUSINESS_ID, OTHER_STORE_ID);
			insertVersion(OTHER_VERSION_ID, OTHER_TWIN_ID, 0, 0);

			flow(VERSION_ID, BUSINESS_ID, STORE_ID,
					"IN", "SALES", "POS_SALE", 1_000_000L, "OBSERVED", true, kst(8, 10, 12));
			flow(OTHER_VERSION_ID, OTHER_BUSINESS_ID, OTHER_STORE_ID,
					"IN", "SALES", "POS_SALE", 500_000_000L, "OBSERVED", true, kst(8, 10, 12));

			assertThat(august(read()).sales()).isEqualTo(1_000_000L);
		}
	}

	@Nested
	@DisplayName("근거와 완전성")
	class BasisAndCoverage {

		@Test
		@DisplayName("근거 Twin 의 PK 와 버전 번호를 둘 다 준다 (OQ-014)")
		void bothIdentifiers() {
			FinancialContext c = read();

			assertThat(c.twinVersionId()).isEqualTo(VERSION_ID);
			assertThat(c.versionNo()).isEqualTo(VERSION_NO);
		}

		@Test
		@DisplayName("시각은 KST offset 으로 온다")
		void kstOffset() {
			assertThat(read().asOf().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		}

		@Test
		@DisplayName("coverage 는 0이어도 온다 — 감추면 답변이 거짓이 된다")
		void coverageAlwaysPresent() {
			FinancialContext c = read();

			assertThat(c.unclassifiedCount()).isEqualTo(3);
			assertThat(c.unmatchedCount()).isZero();
		}

		@Test
		@DisplayName("요청 기간을 그대로 돌려준다")
		void echoesPeriod() {
			FinancialContext c = read();

			assertThat(c.from()).isEqualTo(PERIOD.from());
			assertThat(c.to()).isEqualTo(PERIOD.to());
		}

		@Test
		@DisplayName("확정 Twin 이 없으면 readIfPresent 가 비어 있다")
		void readIfPresentEmpty() {
			Optional<FinancialContext> result =
					reader.readIfPresent(BUSINESS_ID, OTHER_STORE_ID, PERIOD);

			assertThat(result).isEmpty();
		}

		@Test
		@DisplayName("거래가 없어도 근거와 잔액은 온다 — 답변을 막지 않는다")
		void emptyButUsable() {
			FinancialContext c = read();

			assertThat(c.monthly()).isEmpty();
			assertThat(c.currentCashBalance()).isEqualTo(8_700_000L);
		}
	}

	// --- 픽스처 -------------------------------------------------------------

	private void insertTwin(long twinId, long businessId, long storeId) {
		jdbc.sql("""
				INSERT INTO financial.financial_twin
				  (financial_twin_id, business_id, store_id, created_at, updated_at)
				VALUES (:id, :businessId, :storeId, :now, :now)
				""")
				.param("id", twinId)
				.param("businessId", businessId)
				.param("storeId", storeId)
				.param("now", AS_OF)
				.update();
	}

	private void insertVersion(long versionId, long twinId, int unclassified, int unmatched) {
		jdbc.sql("""
				INSERT INTO financial.financial_twin_version
				  (twin_version_id, financial_twin_id, version_no, as_of_at,
				   current_cash_balance, generation_reason, source_synced_at, created_at,
				   unclassified_transaction_count, unmatched_settlement_count,
				   confidence_level, data_coverage_days, public_id)
				VALUES (:id, :twinId, :versionNo, :asOf, :balance, 'SCHEDULED_SYNC',
				        :syncedAt, :asOf, :unclassified, :unmatched, 'HIGH', 92, :publicId)
				""")
				.param("id", versionId)
				.param("twinId", twinId)
				.param("versionNo", VERSION_NO)
				.param("asOf", AS_OF)
				.param("balance", 8_700_000L)
				.param("syncedAt", AS_OF.minusMinutes(5))
				.param("unclassified", unclassified)
				.param("unmatched", unmatched)
				.param("publicId", "snp_ctx-" + versionId)
				.update();
	}

	private void flow(String direction, String category, String eventType, long amount,
			OffsetDateTime occurredAt) {
		flow(direction, category, eventType, amount, "OBSERVED", true, occurredAt);
	}

	private void flow(String direction, String category, String eventType, long amount,
			String flowStatus, boolean affectsBalance, OffsetDateTime occurredAt) {
		flow(VERSION_ID, BUSINESS_ID, STORE_ID, direction, category, eventType, amount,
				flowStatus, affectsBalance, occurredAt);
	}

	/**
	 * {@code financial_twin_cash_flow} 는 원본 이벤트를 FK 로 참조한다.
	 * Twin 은 확정 거래의 스냅샷이므로 원본이 반드시 있어야 한다.
	 */
	private void flow(long versionId, long businessId, long storeId,
			String direction, String category, String eventType, long amount,
			String flowStatus, boolean affectsBalance, OffsetDateTime occurredAt) {

		long id = nextId++;

		jdbc.sql("""
				INSERT INTO financial.cash_flow_event
				  (cash_flow_event_id, business_id, store_id, event_type, direction, amount,
				   flow_status, category, source_type, affects_cash_balance, is_excluded,
				   occurred_at, created_at, updated_at,
				   classification_source, user_confirmed, review_status, public_id, is_one_time)
				VALUES (:id, :businessId, :storeId, :eventType, :direction, :amount,
				        :flowStatus, :category, 'BANK_TRANSACTION', :affectsBalance, FALSE,
				        :occurredAt, :now, :now,
				        'USER_INPUT', TRUE, 'CONFIRMED', :publicId, FALSE)
				""")
				.param("id", id)
				.param("businessId", businessId)
				.param("storeId", storeId)
				.param("eventType", eventType)
				.param("direction", direction)
				.param("amount", amount)
				.param("flowStatus", flowStatus)
				.param("category", category)
				.param("affectsBalance", affectsBalance)
				.param("occurredAt", occurredAt)
				.param("now", AS_OF)
				.param("publicId", "cfe_ctx-" + id)
				.update();

		jdbc.sql("""
				INSERT INTO financial.financial_twin_cash_flow
				  (twin_cash_flow_id, twin_version_id, source_cash_flow_event_id,
				   event_type, direction, amount, flow_status, category,
				   occurred_at, affects_cash_balance, created_at)
				VALUES (:id, :versionId, :sourceId, :eventType, :direction, :amount,
				        :flowStatus, :category, :occurredAt, :affectsBalance, :now)
				""")
				.param("id", id)
				.param("versionId", versionId)
				.param("sourceId", id)
				.param("eventType", eventType)
				.param("direction", direction)
				.param("amount", amount)
				.param("flowStatus", flowStatus)
				.param("category", category)
				.param("occurredAt", occurredAt)
				.param("affectsBalance", affectsBalance)
				.param("now", AS_OF)
				.update();
	}
}
