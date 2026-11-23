package com.ssafy.apseogage.financial.datasource.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import com.ssafy.apseogage.financial.datasource.application.ProviderAccountLocator;
import com.ssafy.apseogage.financial.datasource.application.VerificationStartLock;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * DS-07·DS-08 HTTP 경계.
 *
 * <h2>이 계층이 확인해야 하는 것</h2>
 * 도메인·application 이 판정한 것이 <b>직렬화 이후에도 유지되는가</b>다. 판정이 맞아도
 * 상태 코드가 200 으로 나가거나 응답에 원문이 섞이면 사용자가 보는 결과는 틀린 것이다.
 * 그래서 여기서는 값이 아니라 <b>HTTP 로 나간 모양</b>을 본다.
 *
 * <h2>누출 검사를 필드별로 하지 않는다</h2>
 * 응답 JSON 전체를 문자열로 훑는다. 필드를 하나씩 단정하면 나중에 필드가 늘 때 그 필드가
 * 검사에서 빠지고, 빠진 것을 아무도 모른다 ({@code DataSourceControllerTest} 와 같은 방식).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class BankAccountVerificationControllerTest {

	private static final long BUSINESS = 92_001L;
	private static final long USER = 77L;
	private static final String REQUEST_ID = "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11";
	private static final String BASE = ApiPaths.INTERNAL + "/bank-account-verifications";

	/** {@code MockFinancialAccountAdapter.FIXED_AUTH_CODE}. 응답에 이 값이 있으면 누출이다. */
	private static final String CORRECT_CODE = "1234";
	private static final String WRONG_CODE = "0000";

	/** 계좌번호 원문처럼 보이는 값. Seed 픽스처의 원문이 응답에 새는지 본다. */
	private static final Pattern LONG_DIGITS = Pattern.compile("\"[^\"]*\\d{10,}[^\"]*\"");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ProviderAccountLocator locator;

	@Autowired
	private VerificationStartLock startLock;

	private String accountId;

	@Autowired
	private org.springframework.data.redis.core.StringRedisTemplate redis;

	@BeforeEach
	void setUp() throws Exception {
		jdbc.execute("TRUNCATE financial.account_verification RESTART IDENTITY CASCADE");
		// Redis 도 비운다. 시작 락은 TTL 30초라 앞 테스트가 남긴 키가 뒤 테스트를 409 로
		// 만든다 — 실제로 그렇게 깨졌다. 멱등 키(TTL 24시간)도 같은 이유다.
		redis.getConnectionFactory().getConnection().serverCommands().flushAll();
		accountId = firstConnectableAccountId();
	}

	// ── DS-07 성공 경로 ─────────────────────────────────────────

	@Test
	@DisplayName("DS-07 — 새 확인은 201 이고 Location 이 붙는다")
	void startCreatesVerification() throws Exception {
		MvcResult result = start(newKey())
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("PENDING"))
				.andExpect(jsonPath("$.verificationMethod").value("ONE_WON"))
				.andExpect(jsonPath("$.attemptsRemaining").value(5))
				.andReturn();

		String id = jsonValue(result, "verificationId");
		assertThat(id).startsWith("av_");
		assertThat(result.getResponse().getHeader("Location")).isEqualTo(BASE + "/" + id);
	}

	@Test
	@DisplayName("DS-07 — 안내 문구가 4자리를 말하고 인증값은 담지 않는다")
	void challengeHintSaysFourDigitsWithoutTheCode() throws Exception {
		MvcResult result = start(newKey()).andReturn();
		String hint = jsonValue(result, "challengeHint");

		assertThat(hint).contains("4자리");
		// 우리는 이 값을 알지도 못한다. Mock 의 고정 코드가 섞이면 구현이 잘못된 것이다.
		assertThat(hint).doesNotContain(CORRECT_CODE);
	}

	@Test
	@DisplayName("DS-07 — 시각에 offset 이 있다 (규약 §5)")
	void timestampsCarryOffset() throws Exception {
		MvcResult result = start(newKey()).andReturn();

		// 파싱에 성공한다는 것이 곧 offset 이 있다는 뜻이다.
		assertThat(OffsetDateTime.parse(jsonValue(result, "expiresAt"))).isNotNull();
		assertThat(OffsetDateTime.parse(jsonValue(result, "createdAt"))).isNotNull();
	}

	// ── DS-07 201 / 200 갈림 ────────────────────────────────────

	@Nested
	@DisplayName("201 / 200 갈림")
	class CreatedOrRestored {

		@Test
		@DisplayName("같은 멱등 키 재요청은 200 이고 같은 verificationId 다")
		void sameIdempotencyKeyReturns200() throws Exception {
			String key = newKey();
			String first = jsonValue(start(key).andExpect(status().isCreated()).andReturn(), "verificationId");

			MvcResult second = start(key).andExpect(status().isOk()).andReturn();

			assertThat(jsonValue(second, "verificationId")).isEqualTo(first);
		}

		@Test
		@DisplayName("다른 키라도 같은 계좌의 유효한 PENDING 이 있으면 200 으로 복원한다")
		void differentKeySameAccountRestores() throws Exception {
			String first = jsonValue(start(newKey()).andExpect(status().isCreated()).andReturn(),
					"verificationId");

			// 새로고침 후 다시 누른 상황 — 키가 새로 만들어진다.
			MvcResult restored = start(newKey()).andExpect(status().isOk()).andReturn();

			assertThat(jsonValue(restored, "verificationId"))
					.as("1원 인증이 또 실행되면 안 된다 — 같은 리소스를 돌려줘야 한다")
					.isEqualTo(first);
		}

		@Test
		@DisplayName("복원(200)에도 Location 을 붙인다 — 계약이 둘 다 요구한다")
		void restoredResponseAlsoCarriesLocation() throws Exception {
			start(newKey()).andExpect(status().isCreated());

			MvcResult restored = start(newKey()).andExpect(status().isOk()).andReturn();

			// 계약: "기존 리소스와 Location 을 200 으로 반환한다."
			// 붙이지 않으면 클라이언트가 복원 응답에서 DS-08 경로를 만들 수 없다.
			assertThat(restored.getResponse().getHeader("Location"))
					.isEqualTo(BASE + "/" + jsonValue(restored, "verificationId"));
		}

		@Test
		@DisplayName("201 과 200 의 본문 구조가 같다 — 상태 코드만 갈린다")
		void bothResponsesHaveTheSameShape() throws Exception {
			MvcResult created = start(newKey()).andReturn();
			MvcResult restored = start(newKey()).andReturn();

			assertThat(fieldNames(restored)).isEqualTo(fieldNames(created));
		}
	}

	// ── DS-08 ──────────────────────────────────────────────────

	@Nested
	@DisplayName("DS-08 검증")
	class Verify {

		@Test
		@DisplayName("정확한 코드는 200 VERIFIED 이고 usableUntil 이 expiresAt 보다 뒤다")
		void correctCodeVerifies() throws Exception {
			MvcResult started = start(newKey()).andReturn();
			String id = jsonValue(started, "verificationId");
			OffsetDateTime codeEntryDeadline = OffsetDateTime.parse(jsonValue(started, "expiresAt"));

			MvcResult verified = verify(id, CORRECT_CODE)
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.status").value("VERIFIED"))
					.andReturn();

			// 만료를 다시 쓰지 않으면 인증 직후 DS-02 연결이 410 으로 거절된다.
			assertThat(OffsetDateTime.parse(jsonValue(verified, "usableUntil")))
					.isAfter(codeEntryDeadline);
			assertThat(jsonValue(verified, "verifiedAt")).isNotBlank();
		}

		@Test
		@DisplayName("이미 성공한 검증의 재요청도 200 이고 시도를 차감하지 않는다")
		void replayReturns200WithoutSpendingAnAttempt() throws Exception {
			String id = jsonValue(start(newKey()).andReturn(), "verificationId");
			verify(id, CORRECT_CODE).andExpect(status().isOk());
			int afterFirst = attemptCountOf(id);

			verify(id, CORRECT_CODE).andExpect(status().isOk())
					.andExpect(jsonPath("$.status").value("VERIFIED"));

			assertThat(attemptCountOf(id)).isEqualTo(afterFirst);
		}

		@Test
		@DisplayName("틀린 코드는 422 이고 남은 횟수만 알려준다")
		void wrongCodeIs422() throws Exception {
			String id = jsonValue(start(newKey()).andReturn(), "verificationId");

			MvcResult failed = verify(id, WRONG_CODE)
					.andExpect(status().isUnprocessableEntity())
					.andExpect(jsonPath("$.code").value("BANK_ACCOUNT_VERIFICATION_FAILED"))
					.andReturn();

			String body = body(failed);
			assertThat(body).contains("4회");
			// 기대 인증값은 어디에도 없다 (ds.md DS-08 §3).
			assertThat(body).doesNotContain(CORRECT_CODE);
			assertThat(attemptCountOf(id)).isEqualTo(1);
		}

		@Test
		@DisplayName("상한을 다 쓰면 429 다 — 500 이 아니다")
		void attemptsExceededIs429() throws Exception {
			String id = jsonValue(start(newKey()).andReturn(), "verificationId");
			for (int i = 0; i < 5; i++) {
				verify(id, WRONG_CODE).andExpect(status().isUnprocessableEntity());
			}

			// DDL 제약(attempt_count <= max_attempts)이 터지면 여기가 500 이 된다.
			verify(id, WRONG_CODE)
					.andExpect(status().isTooManyRequests())
					.andExpect(jsonPath("$.code").value("BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED"));
		}

		@Test
		@DisplayName("시한이 지나면 410 이다")
		void expiredIs410() throws Exception {
			String id = jsonValue(start(newKey()).andReturn(), "verificationId");
			// 두 시각을 함께 당긴다. expires_at 만 과거로 보내면
			// account_verification_expiry_ck (expires_at > requested_at) 가 막는다 —
			// 그 제약이 "만료된 행" 을 억지로 만들지 못하게 하고 있다는 뜻이기도 하다.
			jdbc.update("""
					UPDATE financial.account_verification
					   SET requested_at = requested_at - interval '1 hour',
					       expires_at   = expires_at   - interval '1 hour'
					 WHERE public_id = ?
					""", id);

			verify(id, CORRECT_CODE)
					.andExpect(status().isGone())
					.andExpect(jsonPath("$.code").value("BANK_ACCOUNT_VERIFICATION_EXPIRED"));

			// 판정만 하고 끝내지 않는다 — 복원 후보에서 빠지도록 닫는다.
			assertThat(statusOf(id)).isEqualTo("EXPIRED");
		}

		@Test
		@DisplayName("없는 확인 ID 는 404 RESOURCE_NOT_FOUND — 계좌 소실(404)과 코드가 다르다")
		void unknownVerificationIs404() throws Exception {
			verify("av_01JAV8Q3M7XKPZ9WY2RTBCDEFG", CORRECT_CODE)
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		}

		@Test
		@DisplayName("식별자 형식이 틀리면 400 이다 — '없는 자원' 이 아니라 '잘못된 요청' 이다")
		void malformedIdIs400() throws Exception {
			verify("ds_01JAV8Q3M7XKPZ9WY2RTBCDEFG", CORRECT_CODE)
					.andExpect(status().isBadRequest());
		}
	}

	// ── 409 ─────────────────────────────────────────────────────

	@Test
	@DisplayName("같은 계좌의 시작이 진행 중이면 409 다 — 1원이 두 번 나가지 않는다")
	void concurrentStartOnTheSameAccountIs409() throws Exception {
		// 동시 요청을 MockMvc 로 재현하는 대신, 앞선 요청이 잡고 있는 상태를 만든다.
		// 확인하려는 것은 "락이 잡혀 있을 때 컨트롤러가 409 를 내는가" 다.
		String hash = locator.byExternalAccountId(BUSINESS, ProviderCode.MOCK, accountId)
				.accountIdentityHash();
		startLock.acquire(BUSINESS, hash);

		start(newKey())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("BANK_ACCOUNT_VERIFICATION_IN_PROGRESS"));
	}

	// ── 400 ─────────────────────────────────────────────────────

	@Test
	@DisplayName("FILE adapterMode 는 400 이다 — 정산 파일은 1원 인증을 하지 않는다")
	void fileAdapterIs400() throws Exception {
		mockMvc.perform(post(BASE)
						.headers(internalHeaders())
						.header("Idempotency-Key", newKey())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"provider":"MOCK","accountId":"%s","adapterMode":"FILE"}
								""".formatted(accountId)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	@DisplayName("목록에 없는 accountId 는 400 이다 — DS-07 계약에 404 가 없다")
	void unknownAccountIdIs400() throws Exception {
		mockMvc.perform(post(BASE)
						.headers(internalHeaders())
						.header("Idempotency-Key", newKey())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"provider":"MOCK","accountId":"not-a-real-account","adapterMode":"MOCK"}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	// ── 누출 검사 ───────────────────────────────────────────────

	@Nested
	@DisplayName("누출 검사")
	class Leakage {

		@Test
		@DisplayName("DS-07·DS-08 응답 어디에도 인증값과 계좌번호 원문이 없다")
		void responsesCarryNoSecrets() throws Exception {
			String started = body(start(newKey()).andReturn());
			String id = jsonValue(start(newKey()).andReturn(), "verificationId");
			String verified = body(verify(id, CORRECT_CODE).andReturn());

			for (String json : new String[] {started, verified}) {
				assertThat(json)
						.as("인증값이 응답에 실렸다 — 소유 확인의 의미가 사라진다")
						.doesNotContain(CORRECT_CODE);
				assertThat(LONG_DIGITS.matcher(json).find())
						.as("10자리 이상 연속 숫자가 있다 — 계좌번호 원문일 수 있다.\n%s", json)
						.isFalse();
			}
		}

		@Test
		@DisplayName("표시명은 의도적으로 응답에 있다 — 비밀이 아니라 사용자가 찾아야 하는 이름이다")
		void authTextIsPresentByDesign() throws Exception {
			// authText 는 사용자 거래내역에 그대로 찍히는 값이다. 가리면 사용자가
			// 어느 1원 입금인지 못 찾는다. 누출 검사 대상이 아니라는 사실을 여기 고정한다.
			assertThat(jsonValue(start(newKey()).andReturn(), "challengeHint"))
					.contains("앞서가게");
		}

		@Test
		@DisplayName("오류 응답에도 인증값이 없다")
		void errorResponsesCarryNoSecrets() throws Exception {
			String id = jsonValue(start(newKey()).andReturn(), "verificationId");

			assertThat(body(verify(id, WRONG_CODE).andReturn())).doesNotContain(CORRECT_CODE);
		}
	}

	// ── 도우미 ──────────────────────────────────────────────────

	private String firstConnectableAccountId() throws Exception {
		MvcResult result = mockMvc.perform(get(ApiPaths.INTERNAL + "/bank-accounts")
						.param("provider", "MOCK")
						.headers(internalHeaders()))
				.andExpect(status().isOk())
				.andReturn();
		return com.jayway.jsonpath.JsonPath.read(body(result), "$.accounts[0].accountId");
	}

	private org.springframework.test.web.servlet.ResultActions start(String idempotencyKey) throws Exception {
		return mockMvc.perform(post(BASE)
				.headers(internalHeaders())
				.header("Idempotency-Key", idempotencyKey)
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"provider":"MOCK","accountId":"%s","adapterMode":"MOCK"}
						""".formatted(accountId)));
	}

	private org.springframework.test.web.servlet.ResultActions verify(String id, String code) throws Exception {
		return mockMvc.perform(post(BASE + "/" + id + "/verify")
				.headers(internalHeaders())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"verificationCode":"%s"}
						""".formatted(code)));
	}

	private static String newKey() {
		return UUID.randomUUID().toString();
	}

	private static String body(MvcResult result) throws Exception {
		return result.getResponse().getContentAsString();
	}

	private static String jsonValue(MvcResult result, String field) throws Exception {
		return com.jayway.jsonpath.JsonPath.read(body(result), "$." + field).toString();
	}

	private static java.util.Set<String> fieldNames(MvcResult result) throws Exception {
		java.util.Map<String, Object> map = com.jayway.jsonpath.JsonPath.read(body(result), "$");
		return map.keySet();
	}

	private int attemptCountOf(String publicId) {
		return jdbc.queryForObject(
				"SELECT attempt_count FROM financial.account_verification WHERE public_id = ?",
				Integer.class, publicId);
	}

	private String statusOf(String publicId) {
		return jdbc.queryForObject(
				"SELECT verification_status FROM financial.account_verification WHERE public_id = ?",
				String.class, publicId);
	}

	private static org.springframework.http.HttpHeaders internalHeaders() {
		org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
		headers.add(InternalContextResolver.USER_ID, String.valueOf(USER));
		headers.add(InternalContextResolver.BUSINESS_ID, String.valueOf(BUSINESS));
		headers.add(InternalContextResolver.CALLER, "gateway");
		headers.add(RequestIdFilter.HEADER, REQUEST_ID);
		return headers;
	}
}
