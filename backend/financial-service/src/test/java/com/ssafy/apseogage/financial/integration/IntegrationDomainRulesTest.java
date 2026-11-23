package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.integration.domain.AccountTokens;
import com.ssafy.apseogage.financial.integration.domain.CollectionWindow;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import com.ssafy.apseogage.financial.integration.domain.Won;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.InstitutionTransactionUniqueNoGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** 연동 도메인 규칙 — 금액 변환 · 계좌 토큰 · 수집 구간 · 기관거래고유번호 채번. */
class IntegrationDomainRulesTest {

	private static final Clock FIXED = Clock.fixed(Instant.parse("2026-09-08T10:15:30Z"),
			ZoneId.of("Asia/Seoul"));

	@Nested
	@DisplayName("Won — 금액은 원 단위 정수다 (FR-NORM-003)")
	class WonRules {

		@Test
		@DisplayName("Double 은 HALF_UP 으로 원 단위가 된다 — 제공자의 이자 산출식과 같은 규칙 (§2.7.9)")
		void roundsHalfUp() {
			assertThat(Won.fromDouble(1234.4)).isEqualTo(1234L);
			assertThat(Won.fromDouble(1234.5)).isEqualTo(1235L);
			assertThat(Won.fromDouble(-1234.5)).isEqualTo(-1235L);
		}

		@Test
		@DisplayName("이진 오차를 들여오지 않는다 — BigDecimal.valueOf(double) 대신 문자열 경유")
		void avoidsBinaryError() {
			// 0.1 + 0.2 == 0.30000000000000004 인 그 문제. 문자열 경유가 아니면 여기서 샌다.
			assertThat(Won.fromDouble(28_400_000.005)).isEqualTo(28_400_000L);
		}

		@Test
		@DisplayName("소수부가 실제로 있으면 알려준다 — 조용히 잃지 않는다")
		void notifiesOnFraction() {
			AtomicBoolean notified = new AtomicBoolean(false);

			Won.fromDouble(100.5, () -> notified.set(true));

			assertThat(notified).isTrue();
		}

		@Test
		@DisplayName("소수부가 없으면 알리지 않는다")
		void silentOnWholeNumber() {
			AtomicBoolean notified = new AtomicBoolean(false);

			Won.fromDouble(100.0, () -> notified.set(true));

			assertThat(notified).isFalse();
		}

		@Test
		@DisplayName("천 단위 구분자·통화 기호·괄호 음수를 정리한다")
		void parsesFormattedText() {
			assertThat(Won.fromText("1,234,000")).isEqualTo(1_234_000L);
			assertThat(Won.fromText("₩ 1,234,000 ")).isEqualTo(1_234_000L);
			assertThat(Won.fromText("(1,000)")).isEqualTo(-1_000L);
		}

		@Test
		@DisplayName("문자열에 소수점이 있으면 반올림하지 않고 예외다 — 열을 잘못 잡았다는 신호다")
		void rejectsDecimalText() {
			assertThatThrownBy(() -> Won.fromText("1234.5"))
					.isInstanceOf(NumberFormatException.class)
					.hasMessageContaining("소수점");
		}
	}

	@Nested
	@DisplayName("AccountTokens — 계좌번호를 저장하지 않고 중복을 막는다 (NFR-006)")
	class AccountTokenRules {

		private final AccountTokens tokens = new AccountTokens("test-secret-0123456789");

		@Test
		@DisplayName("같은 계좌는 항상 같은 토큰이다 — UNIQUE(data_source_id, external_account_id) 가 성립한다")
		void deterministic() {
			SecretText account = SecretText.of("0016174648358792");

			String first = tokens.tokenOf(ProviderCode.SSAFY_FINANCE, account);
			String second = tokens.tokenOf(ProviderCode.SSAFY_FINANCE, account);

			assertThat(first).isEqualTo(second);
		}

		@Test
		@DisplayName("토큰에 계좌번호 원문 조각이 남지 않는다")
		void leaksNothing() {
			String raw = "0016174648358792";

			String token = tokens.tokenOf(ProviderCode.SSAFY_FINANCE, SecretText.of(raw));

			assertThat(token).doesNotContain(raw);
			assertThat(token).doesNotContain(raw.substring(0, 8));
		}

		@Test
		@DisplayName("제공자가 다르면 토큰도 다르다 — 같은 번호가 다른 은행에 있을 수 있다")
		void namespacedByProvider() {
			SecretText account = SecretText.of("0016174648358792");

			assertThat(tokens.tokenOf(ProviderCode.SSAFY_FINANCE, account))
					.isNotEqualTo(tokens.tokenOf(ProviderCode.MOCK, account));
		}

		@Test
		@DisplayName("키가 다르면 토큰도 다르다 — 단순 해시가 아니다")
		void keyed() {
			SecretText account = SecretText.of("0016174648358792");

			assertThat(tokens.tokenOf(ProviderCode.SSAFY_FINANCE, account))
					.isNotEqualTo(new AccountTokens("other-secret").tokenOf(ProviderCode.SSAFY_FINANCE, account));
		}

		@Test
		@DisplayName("키가 비어 있으면 만들어지지 않는다 — 평문 저장으로 떨어지지 않는다")
		void requiresSecret() {
			assertThatThrownBy(() -> new AccountTokens(""))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("ACCOUNT_TOKEN_SECRET");
		}

		@Test
		@DisplayName("VARCHAR(255) 안에 넉넉히 들어간다")
		void fitsColumn() {
			assertThat(tokens.tokenOf(ProviderCode.SSAFY_FINANCE, SecretText.of("0016174648358792")))
					.hasSize(32);
		}
	}

	@Nested
	@DisplayName("CollectionWindow — 요청 구간과 실제 구간을 구분한다 (FR-DATA-002)")
	class CollectionWindowRules {

		@Test
		@DisplayName("실제로 받은 개월 수를 센다")
		void countsCoveredMonths() {
			CollectionWindow window = new CollectionWindow(
					LocalDate.of(2025, 9, 1), LocalDate.of(2026, 8, 31),
					LocalDate.of(2026, 6, 3), LocalDate.of(2026, 8, 30), 120);

			assertThat(window.coveredMonths()).isEqualTo(3);
		}

		@Test
		@DisplayName("부족 기간을 그대로 표시한다 — 0으로 만들려고 추정 생성하지 않는다 (BR-045)")
		void reportsShortfall() {
			CollectionWindow window = new CollectionWindow(
					LocalDate.of(2025, 9, 1), LocalDate.of(2026, 8, 31),
					LocalDate.of(2026, 6, 3), LocalDate.of(2026, 8, 30), 120);

			assertThat(window.shortfallMonths(12)).isEqualTo(9);
		}

		@Test
		@DisplayName("0건이면 커버 0개월, 부족 12개월이다")
		void emptyWindow() {
			CollectionWindow window = CollectionWindow.empty(LocalDate.of(2025, 9, 1), LocalDate.of(2026, 8, 31));

			assertThat(window.coveredMonths()).isZero();
			assertThat(window.shortfallMonths(12)).isEqualTo(12);
		}
	}

	@Nested
	@DisplayName("기관거래고유번호 채번 (§2.3.1)")
	class UniqueNoRules {

		@Test
		@DisplayName("20자리 숫자다")
		void twentyDigits() {
			String value = new InstitutionTransactionUniqueNoGenerator(FIXED).next();

			assertThat(value).hasSize(20);
			assertThat(value).containsOnlyDigits();
		}

		@Test
		@DisplayName("앞 14자리가 호출 시각이다 — 로그에서 언제 보낸 요청인지 읽을 수 있다")
		void startsWithTimestamp() {
			String value = new InstitutionTransactionUniqueNoGenerator(FIXED).next();

			// KST 기준 2026-09-08 19:15:30
			assertThat(value).startsWith("20260908191530");
		}

		@Test
		@DisplayName("같은 초에 여러 번 불러도 서로 다르다 — 재시도에 같은 번호를 재사용할 수 없다")
		void distinctWithinSameSecond() {
			InstitutionTransactionUniqueNoGenerator generator =
					new InstitutionTransactionUniqueNoGenerator(FIXED);

			Set<String> values = new HashSet<>();
			for (int i = 0; i < 500; i++) {
				values.add(generator.next());
			}

			// 6자리 난수라 500번에 충돌이 아주 드물다. 완전 배제는 못 하므로 여유를 둔다.
			assertThat(values).hasSizeGreaterThan(495);
		}

		@Test
		@DisplayName("suffix 를 고정하면 같은 번호가 나온다 — H1007 재현에 쓴다")
		void reproducibleForDuplicateTest() {
			InstitutionTransactionUniqueNoGenerator generator =
					new InstitutionTransactionUniqueNoGenerator(FIXED, () -> 42);

			assertThat(generator.next()).isEqualTo(generator.next());
		}
	}
}
