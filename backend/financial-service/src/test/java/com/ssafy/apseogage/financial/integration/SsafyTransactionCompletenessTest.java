package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.integration.domain.AccountRef;
import com.ssafy.apseogage.financial.integration.domain.AccountTokens;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import com.ssafy.apseogage.financial.integration.domain.TransactionSlice;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationProperties;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.InstitutionTransactionUniqueNoGenerator;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinanceClient;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyFinancialAccountAdapter;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyHeaderFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/**
 * 거래 조회 결과의 <b>완전성</b>을 계약으로 고정한다 (MR 리뷰 P1-2).
 *
 * <h2>고치기 전에 무엇이 문제였나</h2>
 * 제공자가 선언한 {@code REC.totalCount} 와 실제 목록 길이가 달라도 로그만 남기고
 * 정상 {@link TransactionSlice} 를 돌려줬다. 반환값에 선언 건수도 완전성 여부도 없어서
 * <b>호출자가 정상 수집과 잘린 수집을 구분할 수단이 아예 없었다.</b>
 *
 * <p>거래내역 API 에는 페이징 파라미터가 없다 (capability-matrix §2.4). 잘림이 실제로
 * 가능한 시나리오이고, 12개월 조회 상한은 아직 확인하지 못했다. 잘린 결과가 정상으로
 * 흘러가면 BE-005 가 "성공했으니 수집 완료 지점을 전진" 시키고, 그 뒤로는 빠진 거래를
 * 영영 다시 가져오지 않는다.
 *
 * <h2>채택한 계약 — 타입으로 강제한다</h2>
 * <ul>
 *   <li>{@code transactions()} 는 <b>완전한 슬라이스에서만</b> 목록을 준다.
 *       불완전하면 던진다 — 모르고 지나칠 수 없다</li>
 *   <li>부분 데이터가 필요한 화면(FR-DATA-002 부족 기간·신뢰 수준 표시)은
 *       {@code transactionsAllowingPartial()} 을 <b>명시적으로</b> 부른다</li>
 *   <li>목록 구조 자체가 틀린 것은 불완전이 아니라 <b>응답 계약 위반</b>이라 실패다</li>
 * </ul>
 *
 * <p>명세상 {@code totalCount} 와 {@code list} 는 둘 다 필수가 아니다(N). 없는 것과
 * 틀린 것을 구분해야 한다 — 아래 테스트가 그 경계를 고정한다.
 */
class SsafyTransactionCompletenessTest {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final Long BUSINESS_ID = 11L;
	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-08T01:00:00Z"), KST);
	private static final String TRANSACTIONS = "/edu/demandDeposit/inquireTransactionHistoryList";

	private SsafyStubServer stub;
	private SsafyFinancialAccountAdapter adapter;

	@BeforeEach
	void setUp() {
		stub = SsafyStubServer.start();
		IntegrationProperties.Ssafy config = new IntegrationProperties.Ssafy(
				stub.baseUrl(), "test-api-key", "test-user-key", "test@example.com", "앞서가게",
				"00100", "001", Duration.ofSeconds(2), Duration.ofSeconds(5));
		SsafyHeaderFactory headerFactory = new SsafyHeaderFactory(config,
				new InstitutionTransactionUniqueNoGenerator(CLOCK), CLOCK, config::userKey);
		adapter = new SsafyFinancialAccountAdapter(
				new SsafyFinanceClient(config, headerFactory, new ObjectMapper()),
				new AccountTokens("completeness-secret"));
	}

	@AfterEach
	void tearDown() {
		stub.close();
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("선언 건수와 실제 건수가 다르면 불완전이다")
	class Incomplete {

		@Test
		@DisplayName("리뷰 재현 — totalCount=2 인데 거래 1건이면 정상 성공이 아니다")
		void declaredMoreThanReceived() {
			stub.respond(TRANSACTIONS, history("\"2\"", 1));

			TransactionSlice slice = fetch();

			assertThat(slice.complete()).isFalse();
			assertThat(slice.declaredCount()).isEqualTo(2);
			assertThat(slice.transactionsAllowingPartial()).hasSize(1);
		}

		@Test
		@DisplayName("불완전한 슬라이스에서 transactions() 를 부르면 던진다 — 모르고 지나칠 수 없다")
		void partialSliceRefusesPlainAccess() {
			stub.respond(TRANSACTIONS, history("\"2\"", 1));

			TransactionSlice slice = fetch();

			assertThatThrownBy(slice::transactions)
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("불완전");
		}

		@Test
		@DisplayName("불완전한 슬라이스는 합계도 주지 않는다 — 부분 합계는 틀린 값이다")
		void partialSliceRefusesTotal() {
			stub.respond(TRANSACTIONS, history("\"2\"", 1));

			assertThatThrownBy(fetch()::totalAmount).isInstanceOf(IllegalStateException.class);
		}

		@Test
		@DisplayName("선언 건수가 실제보다 적어도 불완전이다 — 어느 방향이든 신뢰할 수 없다")
		void declaredFewerThanReceived() {
			stub.respond(TRANSACTIONS, history("\"1\"", 2));

			TransactionSlice slice = fetch();

			assertThat(slice.complete()).isFalse();
			assertThat(slice.declaredCount()).isEqualTo(1);
			assertThat(slice.transactionsAllowingPartial()).hasSize(2);
		}
	}

	@Nested
	@DisplayName("완전한 응답은 그대로 쓸 수 있다")
	class Complete {

		@Test
		@DisplayName("선언 건수와 실제 건수가 같으면 완전하다")
		void matchingCounts() {
			stub.respond(TRANSACTIONS, history("\"2\"", 2));

			TransactionSlice slice = fetch();

			assertThat(slice.complete()).isTrue();
			assertThat(slice.declaredCount()).isEqualTo(2);
			assertThat(slice.transactions()).hasSize(2);
			assertThat(slice.transactionsAllowingPartial()).hasSize(2);
			assertThat(slice.totalAmount()).isPositive();
		}

		@Test
		@DisplayName("거래가 0건이어도 완전하다 — 없는 것과 잘린 것은 다르다")
		void emptyIsComplete() {
			stub.respond(TRANSACTIONS, """
					{"Header":{"responseCode":"H0000"},"REC":{"totalCount":"0","list":[]}}""");

			TransactionSlice slice = fetch();

			assertThat(slice.complete()).isTrue();
			assertThat(slice.transactions()).isEmpty();
		}

		@Test
		@DisplayName("totalCount 가 없으면 비교 대상이 없다 — 완전으로 본다 (명세상 필수 아님)")
		void absentTotalCountIsComplete() {
			stub.respond(TRANSACTIONS, """
					{"Header":{"responseCode":"H0000"},"REC":{"list":[
					  {"transactionUniqueNo":"1","transactionDate":"20260908","transactionTime":"120000",
					   "transactionType":"1","transactionBalance":"500000","transactionSummary":"입금"}
					]}}""");

			TransactionSlice slice = fetch();

			assertThat(slice.complete()).isTrue();
			assertThat(slice.transactions()).hasSize(1);
		}

		@Test
		@DisplayName("list 가 없으면 거래가 없는 것이다 — 명세상 필수 아님(N)")
		void absentListIsEmptyAndComplete() {
			stub.respond(TRANSACTIONS, """
					{"Header":{"responseCode":"H0000"},"REC":{"totalCount":"0"}}""");

			TransactionSlice slice = fetch();

			assertThat(slice.complete()).isTrue();
			assertThat(slice.transactions()).isEmpty();
		}
	}

	@Nested
	@DisplayName("응답 계약 위반은 불완전이 아니라 오류다")
	class ContractViolation {

		@Test
		@DisplayName("list 가 배열이 아니면 실패한다 — 빈 목록으로 삼키지 않는다")
		void listIsNotAnArray() {
			stub.respond(TRANSACTIONS, """
					{"Header":{"responseCode":"H0000"},"REC":{"totalCount":"1","list":"거래 없음"}}""");

			assertThatThrownBy(SsafyTransactionCompletenessTest.this::fetch)
					.isInstanceOf(IntegrationException.class)
					.hasMessageContaining("list");
		}

		@Test
		@DisplayName("list 가 객체여도 실패한다")
		void listIsAnObject() {
			stub.respond(TRANSACTIONS, """
					{"Header":{"responseCode":"H0000"},"REC":{"totalCount":"1","list":{"a":1}}}""");

			assertThatThrownBy(SsafyTransactionCompletenessTest.this::fetch)
					.isInstanceOf(IntegrationException.class);
		}

		@Test
		@DisplayName("totalCount 가 숫자가 아니면 실패한다 — 조용히 0 으로 읽지 않는다")
		void totalCountIsNotANumber() {
			stub.respond(TRANSACTIONS, """
					{"Header":{"responseCode":"H0000"},"REC":{"totalCount":"많음","list":[]}}""");

			assertThatThrownBy(SsafyTransactionCompletenessTest.this::fetch)
					.isInstanceOf(IntegrationException.class)
					.satisfies(e -> assertThat(((IntegrationException) e).type())
							.isEqualTo(IntegrationErrorType.UNKNOWN));
		}
	}

	// ────────────────────────────────────────────────────────────

	private TransactionSlice fetch() {
		AccountRef account = adapter.accountRef(SecretText.of("0011234567890123"));
		return adapter.fetchTransactions(BUSINESS_ID, ProviderCredential.none(), account,
				LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));
	}

	/** @param declared 따옴표 포함해 넘긴다. {@code count} 는 실제로 만들 거래 수다 */
	private static String history(String declared, int count) {
		StringBuilder list = new StringBuilder();
		for (int i = 0; i < count; i++) {
			if (i > 0) {
				list.append(',');
			}
			list.append("""
					{"transactionUniqueNo":"%d","transactionDate":"2026090%d","transactionTime":"120000",
					 "transactionType":"1","transactionTypeName":"입금","transactionBalance":"%d",
					 "transactionAfterBalance":"%d","transactionSummary":"입금 %d","transactionMemo":""}"""
					.formatted(i + 1, i + 1, 500_000 + i, 1_000_000 + i, i));
		}
		return """
				{"Header":{"responseCode":"H0000"},"REC":{"totalCount":%s,"list":[%s]}}"""
				.formatted(declared, list);
	}
}
