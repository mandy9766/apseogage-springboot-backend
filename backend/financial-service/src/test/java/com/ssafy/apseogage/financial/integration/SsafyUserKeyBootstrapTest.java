package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import tools.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationProperties;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyMemberClient;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyUserKeyProvider;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code userKey} 부트스트랩 (§2.2.1 계정 생성 / §2.2.2 계정 조회).
 *
 * <p>{@code userKey} 는 따로 발급받아 보관하는 값이 아니라 {@code apiKey} + {@code userId}
 * 로 얻는 값이다. 이 테스트는 그 획득 순서를 고정한다 —
 * <b>조회 → 없으면 생성 → 얻은 값을 이후 호출에 사용</b>.
 *
 * <p>스텁 서버를 쓰므로 자격증명 없이 CI 에서 돌아간다. 실호출 확인은
 * {@code SsafyFinancePoCTest} 가 한다.
 */
class SsafyUserKeyBootstrapTest {

	private static final String USER_ID = "poc@example.com";
	private static final String ISSUED_USER_KEY = "cf1d49ba-663b-495d-9227-fc2643aa7c5e";

	private SsafyStubServer stub;

	@BeforeEach
	void setUp() {
		stub = SsafyStubServer.start();
	}

	@AfterEach
	void tearDown() {
		stub.close();
	}

	// ────────────────────────────────────────────────────────────

	@Test
	@DisplayName("계정이 이미 있으면 조회만으로 userKey 를 얻는다 — 생성을 부르지 않는다")
	void fetchesExistingUserKey() {
		stub.respond("/member/search", memberResponse(ISSUED_USER_KEY));

		SsafyUserKeyProvider provider = provider("");

		assertThat(provider.userKey().reveal()).isEqualTo(ISSUED_USER_KEY);
		// /member 는 등록하지 않았다. 불렸다면 스텁이 Q1000 을 돌려줘 위 단정이 깨진다.
		assertThat(stub.requestBodies()).hasSize(1);
		assertThat(stub.requestBodies().get(0)).contains(USER_ID);
	}

	@Test
	@DisplayName("계정이 없으면(E4003) 생성해서 userKey 를 얻는다")
	void createsAccountWhenMissing() {
		stub.respond("/member/search", error("E4003", "존재하지 않는 ID입니다."));
		stub.respond("/member", memberResponse(ISSUED_USER_KEY));

		SsafyUserKeyProvider provider = provider("");

		assertThat(provider.userKey().reveal()).isEqualTo(ISSUED_USER_KEY);
		// 조회 한 번, 생성 한 번. 순서가 뒤집히면 이미 있는 계정에 E4002 가 나고 userKey 를 못 받는다.
		assertThat(stub.requestBodies()).hasSize(2);
	}

	@Test
	@DisplayName("조회~생성 사이에 누가 먼저 만들면(E4002) 다시 조회해서 얻는다")
	void recoversFromConcurrentCreation() {
		stub.respond("/member/search", error("E4003", "존재하지 않는 ID입니다."));
		stub.respond("/member", error("E4002", "이미 존재하는 ID입니다."));

		SsafyUserKeyProvider provider = provider("");

		// 두 번째 조회에서 성공하도록 응답을 갈아 끼운다.
		stub.respond("/member/search", memberResponse(ISSUED_USER_KEY));

		assertThat(provider.userKey().reveal()).isEqualTo(ISSUED_USER_KEY);
	}

	@Test
	@DisplayName("설정에 userKey 가 있으면 계정 API 를 아예 부르지 않는다")
	void skipsMemberApiWhenPreconfigured() {
		SsafyUserKeyProvider provider = provider("preconfigured-user-key");

		assertThat(provider.preconfigured()).isTrue();
		assertThat(provider.userKey().reveal()).isEqualTo("preconfigured-user-key");
		assertThat(stub.requestBodies()).isEmpty();
	}

	@Test
	@DisplayName("한 번 얻은 userKey 는 캐시한다 — 호출마다 계정 API 를 다시 부르지 않는다")
	void cachesResolvedUserKey() {
		stub.respond("/member/search", memberResponse(ISSUED_USER_KEY));

		SsafyUserKeyProvider provider = provider("");
		provider.userKey();
		provider.userKey();
		provider.get();

		assertThat(stub.requestBodies()).hasSize(1);
	}

	@Test
	@DisplayName("userId 도 없으면 무엇이 비었는지 말하며 실패한다")
	void failsWithoutUserId() {
		IntegrationProperties.Ssafy config = new IntegrationProperties.Ssafy(
				stub.baseUrl(), "test-api-key", "", "", "앞서가게", "00100", "001",
				Duration.ofSeconds(2), Duration.ofSeconds(5));
		SsafyUserKeyProvider provider = new SsafyUserKeyProvider(config,
				new SsafyMemberClient(config, new ObjectMapper()));

		assertThatThrownBy(provider::userKey)
				.isInstanceOf(IntegrationException.class)
				.hasMessageContaining("SSAFY_FINANCE_USER_ID");
	}

	@Test
	@DisplayName("apiKey 가 틀리면(E4004) 계정 없음과 구분해 CREDENTIAL_INVALID 로 올린다")
	void distinguishesBadApiKey() {
		stub.respond("/member/search", error("E4004", "존재하지 않는 API KEY입니다."));

		SsafyUserKeyProvider provider = provider("");

		assertThatThrownBy(provider::userKey)
				.isInstanceOf(IntegrationException.class)
				.satisfies(thrown -> assertThat(((IntegrationException) thrown).type())
						.isEqualTo(IntegrationErrorType.CREDENTIAL_INVALID));
		// 계정 생성으로 넘어가지 않아야 한다 — apiKey 가 틀린 상태로 계정을 만들 수는 없다.
		assertThat(stub.requestBodies()).hasSize(1);
	}

	@Test
	@DisplayName("계정 API 요청 본문에 apiKey 가 실려 나가지만 예외 메시지에는 남지 않는다")
	void doesNotLeakApiKeyIntoErrors() {
		stub.respond("/member/search", error("E4004", "존재하지 않는 API KEY입니다."));

		SsafyUserKeyProvider provider = provider("");

		assertThatThrownBy(provider::userKey)
				.hasMessageNotContaining("test-api-key");
	}

	// ────────────────────────────────────────────────────────────

	private SsafyUserKeyProvider provider(String configuredUserKey) {
		IntegrationProperties.Ssafy config = new IntegrationProperties.Ssafy(
				stub.baseUrl(), "test-api-key", configuredUserKey, USER_ID, "앞서가게", "00100", "001",
				Duration.ofSeconds(2), Duration.ofSeconds(5));
		return new SsafyUserKeyProvider(config, new SsafyMemberClient(config, new ObjectMapper()));
	}

	/** §2.2.1·§2.2.2 성공 응답 — 공통 {@code Header} 가 없고 최상위에 필드가 온다. */
	private static String memberResponse(String userKey) {
		return """
				{
				  "userId": "%s",
				  "userName": "poc",
				  "institutionCode": "00100",
				  "userKey": "%s",
				  "created": "2026-09-08T12:41:30.921299+09:00",
				  "modified": "2026-09-08T12:41:30.921295+09:00"
				}""".formatted(USER_ID, userKey);
	}

	private static String error(String code, String message) {
		return """
				{"responseCode": "%s", "responseMessage": "%s"}""".formatted(code, message);
	}
}
