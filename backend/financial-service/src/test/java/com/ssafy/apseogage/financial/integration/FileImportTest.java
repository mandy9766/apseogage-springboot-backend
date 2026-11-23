package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.integration.domain.PaymentChannel;
import com.ssafy.apseogage.financial.integration.domain.PosPaymentMethod;
import com.ssafy.apseogage.financial.integration.domain.SettlementImportResult;
import com.ssafy.apseogage.financial.integration.infrastructure.config.SettlementColumnProfile;
import com.ssafy.apseogage.financial.integration.domain.NormalizedPosDailySales;
import com.ssafy.apseogage.financial.integration.infrastructure.posfile.StandardPosFileParser;
import com.ssafy.apseogage.financial.integration.infrastructure.settlementfile.SettlementFileAdapter;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 파일 Import 경로 — 표준 POS 파일(FR-DATA-005)과 정산 파일(FR-DATA-008~010).
 *
 * <p>공통 원칙: <b>부분 실패를 전체 실패로 바꾸지 않고, 값을 보정하지 않는다.</b>
 */
class FileImportTest {

	private static final Long BUSINESS_ID = 11L;

	private static InputStream csv(String content) {
		return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
	}

	@Nested
	@DisplayName("표준 POS 파일 (import_file.file_type = POS_SALES)")
	class StandardPosFile {

		private final StandardPosFileParser parser = new StandardPosFileParser();

		@Test
		@DisplayName("한국어 헤더를 읽는다")
		void parsesKoreanHeader() {
			StandardPosFileParser.Result result = parser.parse(BUSINESS_ID, "S1", csv("""
					영업일자,결제수단,총매출금액,취소금액,환불금액,순매출금액,주문건수,영업여부,매장코드
					2026-08-01,카드,520000,0,0,520000,41,Y,S1
					2026-08-01,현금,110000,,,110000,12,Y,S1
					"""));

			assertThat(result.invalidRows()).isEmpty();
			assertThat(result.validRows()).hasSize(2);
			assertThat(result.validRows().get(0).salesDate()).isEqualTo(LocalDate.of(2026, 8, 1));
			assertThat(result.validRows().get(0).paymentMethod()).isEqualTo(PosPaymentMethod.CARD);
			assertThat(result.validRows().get(0).grossSalesAmount()).isEqualTo(520_000L);
		}

		@Test
		@DisplayName("영문 별칭 헤더와 열 순서 변경을 받는다 — 사용자가 엑셀에서 열을 옮긴다")
		void acceptsAliasesAndReordering() {
			StandardPosFileParser.Result result = parser.parse(BUSINESS_ID, "S1", csv("""
					orderCount,paymentMethod,salesDate,grossSalesAmount
					41,CARD,2026-08-01,520000
					"""));

			assertThat(result.invalidRows()).isEmpty();
			assertThat(result.validRows().get(0).orderCount()).isEqualTo(41);
		}

		@Test
		@DisplayName("순매출금액이 계산과 다르면 파일 값을 보존한 채 오류 행이 된다 — 보정하지 않는다")
		void doesNotSilentlyFixNetAmount() {
			StandardPosFileParser.Result result = parser.parse(BUSINESS_ID, "S1", csv("""
					영업일자,결제수단,총매출금액,취소금액,순매출금액,주문건수
					2026-08-01,카드,520000,20000,520000,41
					"""));

			assertThat(result.validRows()).isEmpty();
			assertThat(result.invalidRows()).singleElement().satisfies(row -> {
				assertThat(row.column()).isEqualTo("순매출금액");
				assertThat(row.reason()).contains("다르다");
			});
		}

		@Test
		@DisplayName("한 행이 틀려도 나머지는 살린다 (FR-DATA-010)")
		void partialFailure() {
			StandardPosFileParser.Result result = parser.parse(BUSINESS_ID, "S1", csv("""
					영업일자,결제수단,총매출금액,주문건수
					2026-08-01,카드,520000,41
					2026-08-02,카드,오십만원,30
					2026-08-03,카드,480000,38
					"""));

			assertThat(result.validRows()).hasSize(2);
			assertThat(result.invalidRows()).singleElement()
					.satisfies(row -> assertThat(row.rowNumber()).isEqualTo(2));
			assertThat(result.totalRowCount()).isEqualTo(3);
		}

		@Test
		@DisplayName("모르는 결제수단을 OTHER 로 삼키지 않는다 — 사용자가 오타를 알아야 한다")
		void rejectsUnknownPaymentMethod() {
			StandardPosFileParser.Result result = parser.parse(BUSINESS_ID, "S1", csv("""
					영업일자,결제수단,총매출금액,주문건수
					2026-08-01,카드결제,520000,41
					"""));

			assertThat(result.validRows()).isEmpty();
			assertThat(result.invalidRows()).singleElement()
					.satisfies(row -> assertThat(row.column()).isEqualTo("결제수단"));
		}

		@Test
		@DisplayName("같은 매장·일자·결제수단이 두 번이면 오류다 — DB UNIQUE 가 막기 전에 잡는다")
		void rejectsDuplicateKey() {
			StandardPosFileParser.Result result = parser.parse(BUSINESS_ID, "S1", csv("""
					영업일자,결제수단,총매출금액,주문건수
					2026-08-01,카드,520000,41
					2026-08-01,카드,480000,38
					"""));

			assertThat(result.validRows()).hasSize(1);
			assertThat(result.invalidRows()).singleElement()
					.satisfies(row -> assertThat(row.reason()).contains("두 번"));
		}

		@Test
		@DisplayName("매장이 다르면 같은 일자·결제수단이어도 정상이다 — 서로 다른 매장의 매출을 지우지 않는다")
		void differentStoresAreNotDuplicates() {
			// MR 리뷰 P2-4 재현. DDL 의 유일 키는
			// pos_daily_sales_daily_uq (data_source_id, store_id, sales_date, payment_method) 다.
			// 파서가 (일자, 결제수단) 만 보면 S2 의 매출이 중복으로 지워진다.
			StandardPosFileParser.Result result = parser.parse(BUSINESS_ID, null, csv("""
					매장코드,영업일자,결제수단,총매출금액,주문건수
					S1,2026-09-01,CARD,1000,1
					S2,2026-09-01,CARD,2000,1
					"""));

			assertThat(result.invalidRows()).isEmpty();
			assertThat(result.validRows()).hasSize(2);
			assertThat(result.validRows()).extracting(NormalizedPosDailySales::storeCode)
					.containsExactly("S1", "S2");
			assertThat(result.validRows()).extracting(NormalizedPosDailySales::grossSalesAmount)
					.containsExactly(1_000L, 2_000L);
		}

		@Test
		@DisplayName("같은 매장이 두 번이면 여전히 막는다 — 매장을 키에 넣어도 실제 중복은 잡아야 한다")
		void sameStoreStillRejected() {
			StandardPosFileParser.Result result = parser.parse(BUSINESS_ID, null, csv("""
					매장코드,영업일자,결제수단,총매출금액,주문건수
					S1,2026-09-01,CARD,1000,1
					S2,2026-09-01,CARD,2000,1
					S1,2026-09-01,CARD,3000,1
					"""));

			assertThat(result.validRows()).hasSize(2);
			assertThat(result.invalidRows()).singleElement()
					.satisfies(row -> assertThat(row.reason()).contains("두 번"));
		}

		@Test
		@DisplayName("매장코드 열이 없으면 기본 매장으로 묶인다 — 그때는 일자·결제수단이 곧 중복 키다")
		void defaultStoreCollapsesToDateAndMethod() {
			StandardPosFileParser.Result result = parser.parse(BUSINESS_ID, "S1", csv("""
					영업일자,결제수단,총매출금액,주문건수
					2026-09-01,CARD,1000,1
					2026-09-01,CARD,2000,1
					"""));

			assertThat(result.validRows()).hasSize(1);
			assertThat(result.invalidRows()).hasSize(1);
		}

		@Test
		@DisplayName("필수 열이 없으면 행을 읽지 않고 무엇이 없는지 알려준다")
		void reportsMissingRequiredColumns() {
			StandardPosFileParser.Result result = parser.parse(BUSINESS_ID, "S1", csv("""
					영업일자,총매출금액
					2026-08-01,520000
					"""));

			assertThat(result.validRows()).isEmpty();
			assertThat(result.invalidRows()).singleElement().satisfies(row -> {
				assertThat(row.reason()).contains("필수 열");
				assertThat(row.column()).contains("결제수단").contains("주문건수");
			});
		}

		@Test
		@DisplayName("매장을 정할 수 없으면 오류다 — pos_daily_sales.store_id 가 NOT NULL 이다")
		void requiresStore() {
			StandardPosFileParser.Result result = parser.parse(BUSINESS_ID, null, csv("""
					영업일자,결제수단,총매출금액,주문건수
					2026-08-01,카드,520000,41
					"""));

			assertThat(result.invalidRows()).singleElement()
					.satisfies(row -> assertThat(row.column()).isEqualTo("매장코드"));
		}
	}

	@Nested
	@DisplayName("정산 파일 (Mapping Profile 기반)")
	class SettlementFile {

		@Test
		@DisplayName("프로파일이 없으면 파싱하지 않고 이유를 말한다 — 열 이름을 추측하지 않는다")
		void refusesWithoutProfile() {
			SettlementFileAdapter adapter = new SettlementFileAdapter(PaymentChannel.CARD, List.of());

			SettlementImportResult result = adapter.parse(BUSINESS_ID, "정산.csv", csv("""
					매출일자,매출금액,가맹점수수료,입금액,입금일
					2026-08-01,1000000,21000,979000,2026-08-10
					"""));

			assertThat(result.validRows()).isEmpty();
			assertThat(result.invalidRows()).singleElement()
					.satisfies(row -> assertThat(row.reason()).contains("등록되지 않았다").contains("OI-002"));
			assertThat(adapter.requiredColumns()).isEmpty();
		}

		@Test
		@DisplayName("프로파일을 주면 헤더를 대응해 파싱한다 — 샘플이 들어오면 설정 한 줄로 열린다")
		void parsesWithProfile() {
			SettlementFileAdapter adapter = new SettlementFileAdapter(PaymentChannel.CARD, List.of(cardProfile()));

			SettlementImportResult result = adapter.parse(BUSINESS_ID, "정산.csv", csv("""
					매출일자,매출금액,가맹점수수료,입금액,입금일
					2026-08-01,1000000,21000,979000,2026-08-10
					"""));

			assertThat(result.invalidRows()).isEmpty();
			assertThat(result.validRows()).singleElement().satisfies(row -> {
				assertThat(row.grossAmount()).isEqualTo(1_000_000L);
				assertThat(row.deductionAmount()).isEqualTo(21_000L);
				assertThat(row.expectedNetAmount()).isEqualTo(979_000L);
				assertThat(row.deductionBreakdown()).containsEntry("가맹점수수료", 21_000L);
				assertThat(row.expectedSettlementAt().toLocalDate()).isEqualTo(LocalDate.of(2026, 8, 10));
			});
		}

		@Test
		@DisplayName("존재하지 않는 날짜는 오류다 — 다른 날짜로 보정하지 않는다 (MR 리뷰 P2-5)")
		void rejectsNonExistentDate() {
			// DateTimeFormatter.ofPattern 의 기본 해석은 SMART 다. 2026-02-30 을 거절하지 않고
			// 2026-02-28 로 조용히 당긴다. 사용자가 적은 정산 예정일과 다른 현금 일정이 생긴다.
			SettlementFileAdapter adapter = new SettlementFileAdapter(PaymentChannel.CARD, List.of(cardProfile()));

			SettlementImportResult result = adapter.parse(BUSINESS_ID, "정산.csv", csv("""
					매출일자,매출금액,가맹점수수료,입금액,입금일
					2026-02-01,1000000,21000,979000,2026-02-30
					"""));

			assertThat(result.validRows()).isEmpty();
			assertThat(result.invalidRows()).singleElement()
					.satisfies(row -> assertThat(row.column()).isEqualTo("입금일"));
		}

		@Test
		@DisplayName("정상 날짜는 그대로 읽는다 — 엄격 해석이 멀쩡한 날짜를 거절하면 안 된다")
		void acceptsOrdinaryDate() {
			SettlementFileAdapter adapter = new SettlementFileAdapter(PaymentChannel.CARD, List.of(cardProfile()));

			SettlementImportResult result = adapter.parse(BUSINESS_ID, "정산.csv", csv("""
					매출일자,매출금액,가맹점수수료,입금액,입금일
					2026-08-01,1000000,21000,979000,2026-12-31
					"""));

			assertThat(result.invalidRows()).isEmpty();
			assertThat(result.validRows()).singleElement().satisfies(row ->
					assertThat(row.expectedSettlementAt().toLocalDate()).isEqualTo(LocalDate.of(2026, 12, 31)));
		}

		@Test
		@DisplayName("윤년 2월 29일은 정상이다 — 2028-02-29 는 실제로 존재한다")
		void acceptsLeapDay() {
			SettlementFileAdapter adapter = new SettlementFileAdapter(PaymentChannel.CARD, List.of(cardProfile()));

			SettlementImportResult result = adapter.parse(BUSINESS_ID, "정산.csv", csv("""
					매출일자,매출금액,가맹점수수료,입금액,입금일
					2028-02-01,1000000,21000,979000,2028-02-29
					"""));

			assertThat(result.invalidRows()).isEmpty();
			assertThat(result.validRows()).singleElement().satisfies(row ->
					assertThat(row.expectedSettlementAt().toLocalDate()).isEqualTo(LocalDate.of(2028, 2, 29)));
		}

		@Test
		@DisplayName("평년 2월 29일은 오류다 — 2026-02-29 는 존재하지 않는다")
		void rejectsLeapDayInNonLeapYear() {
			SettlementFileAdapter adapter = new SettlementFileAdapter(PaymentChannel.CARD, List.of(cardProfile()));

			SettlementImportResult result = adapter.parse(BUSINESS_ID, "정산.csv", csv("""
					매출일자,매출금액,가맹점수수료,입금액,입금일
					2026-02-01,1000000,21000,979000,2026-02-29
					"""));

			assertThat(result.validRows()).isEmpty();
			assertThat(result.invalidRows()).hasSize(1);
		}

		@Test
		@DisplayName("13월도 오류다 — 월 자체가 범위 밖이면 SMART 해석도 12월로 당긴다")
		void rejectsMonthOutOfRange() {
			SettlementFileAdapter adapter = new SettlementFileAdapter(PaymentChannel.CARD, List.of(cardProfile()));

			SettlementImportResult result = adapter.parse(BUSINESS_ID, "정산.csv", csv("""
					매출일자,매출금액,가맹점수수료,입금액,입금일
					2026-08-01,1000000,21000,979000,2026-13-01
					"""));

			assertThat(result.validRows()).isEmpty();
			assertThat(result.invalidRows()).hasSize(1);
		}

		@Test
		@DisplayName("총액 - 공제 가 실정산액과 다르면 오류다 — 어느 쪽도 보정하지 않는다 (BR-045)")
		void rejectsInconsistentAmounts() {
			SettlementFileAdapter adapter = new SettlementFileAdapter(PaymentChannel.CARD, List.of(cardProfile()));

			SettlementImportResult result = adapter.parse(BUSINESS_ID, "정산.csv", csv("""
					매출일자,매출금액,가맹점수수료,입금액,입금일
					2026-08-01,1000000,21000,980000,2026-08-10
					"""));

			assertThat(result.validRows()).isEmpty();
			assertThat(result.invalidRows()).singleElement()
					.satisfies(row -> assertThat(row.reason()).contains("실정산액과 다르다"));
		}

		@Test
		@DisplayName("정산 예정일이 비면 추정해 채우지 않고 오류다 (BR-045)")
		void refusesToInventSettlementDate() {
			SettlementFileAdapter adapter = new SettlementFileAdapter(PaymentChannel.CARD, List.of(cardProfile()));

			SettlementImportResult result = adapter.parse(BUSINESS_ID, "정산.csv", csv("""
					매출일자,매출금액,가맹점수수료,입금액,입금일
					2026-08-01,1000000,21000,979000,
					"""));

			assertThat(result.invalidRows()).singleElement()
					.satisfies(row -> assertThat(row.reason()).contains("추정해 채우지 않는다"));
		}

		@Test
		@DisplayName("다채널 공제를 성분별로 보존한 뒤 합계를 낸다 (FR-DATA-009)")
		void sumsDeductionsKeepingBreakdown() {
			SettlementColumnProfile delivery = new SettlementColumnProfile(
					"배달사A", PaymentChannel.DELIVERY, null, "정산시작일", "정산종료일",
					"주문금액", List.of("중개이용료", "결제정산이용료", "배달비"), "지급액", "지급일", "yyyy-MM-dd");
			SettlementFileAdapter adapter = new SettlementFileAdapter(PaymentChannel.DELIVERY, List.of(delivery));

			SettlementImportResult result = adapter.parse(BUSINESS_ID, "배달정산.csv", csv("""
					정산시작일,정산종료일,주문금액,중개이용료,결제정산이용료,배달비,지급액,지급일
					2026-08-01,2026-08-15,2000000,136000,60000,180000,1624000,2026-08-20
					"""));

			assertThat(result.invalidRows()).isEmpty();
			assertThat(result.validRows()).singleElement().satisfies(row -> {
				assertThat(row.deductionAmount()).isEqualTo(376_000L);
				assertThat(row.deductionBreakdown()).hasSize(3);
				assertThat(row.salesPeriodStart()).isEqualTo(LocalDate.of(2026, 8, 1));
				assertThat(row.salesPeriodEnd()).isEqualTo(LocalDate.of(2026, 8, 15));
			});
		}

		@Test
		@DisplayName("다른 채널 프로파일은 쓰지 않는다 — 카드 파서가 배달 파일을 읽지 않는다")
		void ignoresOtherChannelProfiles() {
			SettlementFileAdapter cardAdapter = new SettlementFileAdapter(PaymentChannel.CARD, List.of(
					new SettlementColumnProfile("배달사A", PaymentChannel.DELIVERY, null, null, null,
							"주문금액", List.of("중개이용료"), "지급액", "지급일", "yyyy-MM-dd")));

			assertThat(cardAdapter.requiredColumns()).isEmpty();
		}

		@Test
		@DisplayName("프로파일이 한글 리터럴이 든 형식을 줘도 동작한다 — 리터럴 안의 글자를 건드리지 않는다")
		void supportsPatternWithLiterals() {
			SettlementColumnProfile profile = new SettlementColumnProfile("카드사B", PaymentChannel.CARD,
					"매출일자", null, null, "매출금액", List.of("가맹점수수료"), "입금액", "입금일",
					"yyyy년 MM월 dd일");
			SettlementFileAdapter adapter = new SettlementFileAdapter(PaymentChannel.CARD, List.of(profile));

			SettlementImportResult ok = adapter.parse(BUSINESS_ID, "정산.csv", csv("""
					매출일자,매출금액,가맹점수수료,입금액,입금일
					2026년 08월 01일,1000000,21000,979000,2026년 08월 10일
					"""));

			assertThat(ok.invalidRows()).isEmpty();
			assertThat(ok.validRows()).singleElement().satisfies(row ->
					assertThat(row.expectedSettlementAt().toLocalDate()).isEqualTo(LocalDate.of(2026, 8, 10)));

			// 같은 형식에서도 존재하지 않는 날짜는 거절한다
			SettlementImportResult bad = adapter.parse(BUSINESS_ID, "정산.csv", csv("""
					매출일자,매출금액,가맹점수수료,입금액,입금일
					2026년 02월 01일,1000000,21000,979000,2026년 02월 30일
					"""));

			assertThat(bad.validRows()).isEmpty();
			assertThat(bad.invalidRows()).hasSize(1);
		}

		private SettlementColumnProfile cardProfile() {
			return new SettlementColumnProfile("카드사A", PaymentChannel.CARD, "매출일자", null, null,
					"매출금액", List.of("가맹점수수료"), "입금액", "입금일", "yyyy-MM-dd");
		}
	}
}
