package com.ssafy.apseogage.financial.datasource.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;

/**
 * DS-01~06 HTTP 경계.
 *
 * <h2>누출 검사를 필드별로 하지 않는다</h2>
 * 내부 PK·계좌번호 원문·{@code userKey} 는 <b>응답 JSON 전체를 문자열로 훑어</b> 확인한다.
 * 필드를 하나씩 단정하면 나중에 필드가 늘 때 그 필드가 검사에서 빠지고, 빠진 것을
 * 아무도 알 수 없다. application 계층에서 이미 확인하지만 <b>직렬화 과정에 새는 경로가
 * 따로 있으므로</b>(getter 추가·`@JsonUnwrapped`·엔티티 직접 노출) 여기서 한 번 더 한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class DataSourceControllerTest {

	private static final long BUSINESS = 91_001L;
	private static final long USER = 77L;
	private static final String REQUEST_ID = "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11";

	/** 실제 계좌번호처럼 보이는 값. 응답에 이 문자열이 있으면 안 된다. */
	private static final String RAW_ACCOUNT_NUMBER = "110123456789";

	/** SSAFY userKey 는 36자 UUID 다. 응답에 UUID 모양이 있으면 의심한다. */
	private static final Pattern UUID_SHAPE =
			Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	private ControllerFixtures fixtures;

	@BeforeEach
	void setUp() {
		fixtures = new ControllerFixtures(jdbc);
		fixtures.clean();
		jdbc.update("INSERT INTO financial.provider_business_identity(business_id,business_public_id,created_at) VALUES (?, ?, '2000-01-01T00:00:00Z') ON CONFLICT (business_id) DO UPDATE SET created_at = EXCLUDED.created_at", BUSINESS, "biz_00000000000000000000091001");
	}

	// ── 누출 검사 ────────────────────────────────────────────────

	@Test
	@DisplayName("응답 어디에도 내부 숫자 PK 가 없다 — public_id 만 나간다")
	void responseCarriesNoInternalIdentifiers() throws Exception {
		long bankPk = fixtures.dataSource(BUSINESS, "ds_01JAV8Q3M7XKPZ9WY2RTBCDEFG", "BANK_ACCOUNT",
				"CONNECTED", "SSAFY_FINANCE");
		fixtures.account(BUSINESS, bankPk, "110-***-****89", "신한은행", 10_430_000L);
		long posPk = fixtures.dataSource(BUSINESS, "ds_01JAV8Q3M7XKPZ9WY2RTBCDEFH", "POS", "FAILED",
				"TOSS_PLACE");
		fixtures.sourceRecords(BUSINESS, bankPk, 3);

		String body = getJson("/data-sources");

		// 내부 PK 가 한 자리 숫자면 우연히 다른 값과 겹칠 수 있어, JSON 키 이름과 함께 본다.
		assertNoInternalPk(body, bankPk, posPk);
		// 사업장·사용자 내부 ID 도 나가지 않는다.
		assertThat(body).doesNotContain(String.valueOf(BUSINESS));
		assertThat(body).doesNotContain(String.valueOf(USER));
	}

	@Test
	@DisplayName("응답 어디에도 계좌번호 원문과 userKey 모양 값이 없다")
	void responseLeaksNoSecrets() throws Exception {
		long pk = fixtures.dataSource(BUSINESS, "ds_01JAV8Q3M7XKPZ9WY2RTBCDEFG", "BANK_ACCOUNT",
				"CONNECTED", "SSAFY_FINANCE");
		fixtures.account(BUSINESS, pk, "110-***-****89", "신한은행", 1000L);

		String body = getJson("/data-sources");

		assertNoSecrets(body);
		// 마스킹 값은 나가야 한다 — 아무것도 안 나가는 것과 구분한다.
		assertThat(body).contains("110-***-****89");
	}

	@Test
	@DisplayName("DS-03 상세와 DS-05 해제 응답에도 같은 검사를 적용한다")
	void detailAndDisconnectAlsoLeakNothing() throws Exception {
		long pk = fixtures.dataSource(BUSINESS, "ds_01JAV8Q3M7XKPZ9WY2RTBCDEFG", "BANK_ACCOUNT",
				"CONNECTED", "SSAFY_FINANCE");
		fixtures.account(BUSINESS, pk, "110-***-****89", "신한은행", 1000L);
		fixtures.syncJob(BUSINESS, pk, "INCREMENTAL_SYNC", "SUCCEEDED");

		String detail = getJson("/data-sources/ds_01JAV8Q3M7XKPZ9WY2RTBCDEFG");
		assertNoInternalPk(detail, pk);
		assertNoSecrets(detail);

		String disconnected = mockMvc.perform(delete(
						ApiPaths.INTERNAL + "/data-sources/ds_01JAV8Q3M7XKPZ9WY2RTBCDEFG")
						.headers(internalHeaders()))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		assertNoInternalPk(disconnected, pk);
		assertNoSecrets(disconnected);
	}

	// ── DS-01 ───────────────────────────────────────────────────

	@Test
	@DisplayName("DS-01 — 실패 소스가 섞여도 200 이고 배열에 둘 다 있다")
	void listReturnsOkWithPartialFailure() throws Exception {
		long ok = fixtures.dataSource(BUSINESS, "ds_01JAV8Q3M7XKPZ9WY2RTBCDEFG", "BANK_ACCOUNT",
				"CONNECTED", "SSAFY_FINANCE");
		fixtures.account(BUSINESS, ok, "110-***-****89", "신한은행", 10_430_000L);
		long bad = fixtures.dataSource(BUSINESS, "ds_01JAV8Q3M7XKPZ9WY2RTBCDEFH", "POS", "FAILED",
				"TOSS_PLACE");
		fixtures.failure(bad, "POS_UNAUTHORIZED", "POS 인증이 만료되었습니다.");

		mockMvc.perform(get(ApiPaths.INTERNAL + "/data-sources").headers(internalHeaders()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.sources.length()").value(2))
				.andExpect(jsonPath("$.analysisReadiness.confidenceLevel").exists())
				.andExpect(jsonPath("$.sources[?(@.status == 'FAILED')].error.code")
						.value("POS_UNAUTHORIZED"))
				// 금액은 정수다. 문자열·실수로 내리지 않는다 (FR-NORM-003).
				.andExpect(jsonPath("$.sources[?(@.type == 'BANK_ACCOUNT')].currentBalance")
						.value(10_430_000));
	}

	@Test
	@DisplayName("DS-01 — 소스가 없으면 200 빈 배열이다")
	void emptyListIsOk() throws Exception {
		mockMvc.perform(get(ApiPaths.INTERNAL + "/data-sources").headers(internalHeaders()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.sources").isEmpty())
				.andExpect(jsonPath("$.analysisReadiness.ready").value(false));
	}

	@Test
	@DisplayName("시각에 +09:00 offset 이 붙는다 — Z 로 나가면 9시간 어긋난다")
	void timestampsCarryKstOffset() throws Exception {
		long pk = fixtures.dataSource(BUSINESS, "ds_01JAV8Q3M7XKPZ9WY2RTBCDEFG", "BANK_ACCOUNT",
				"CONNECTED", "SSAFY_FINANCE");
		fixtures.collectionRange(pk, Instant.parse("2025-09-01T00:00:00Z"),
				Instant.parse("2026-09-01T00:00:00Z"));

		String body = getJson("/data-sources");

		assertThat(body).contains("+09:00");
		assertThat(body).doesNotContain("T00:00:00Z");
		// 날짜는 offset 없이 yyyy-MM-dd 다.
		assertThat(body).containsPattern("\"collectedFrom\":\"\\d{4}-\\d{2}-\\d{2}\"");
	}

	@Test
	@DisplayName("X-Request-Id 가 응답 헤더에 있다")
	void requestIdIsEchoed() throws Exception {
		mockMvc.perform(get(ApiPaths.INTERNAL + "/data-sources").headers(internalHeaders()))
				.andExpect(header().string(RequestIdFilter.HEADER, REQUEST_ID));
	}

	@Test
	@DisplayName("필수 헤더가 없으면 401 이다 — fail-closed")
	void missingContextHeadersAreUnauthorized() throws Exception {
		mockMvc.perform(get(ApiPaths.INTERNAL + "/data-sources"))
				.andExpect(status().isUnauthorized());
	}

	// ── DS-03 ───────────────────────────────────────────────────

	@Test
	@DisplayName("DS-03 — 없는 소스와 형식 오류를 구분한다 (404 / 400)")
	void detailDistinguishesNotFoundFromMalformed() throws Exception {
		mockMvc.perform(get(ApiPaths.INTERNAL + "/data-sources/ds_01JAV8Q3M7XKPZ9WY2RTBCDEFJ")
						.headers(internalHeaders()))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("DATA_SOURCE_NOT_FOUND"));

		// 형식이 틀린 값은 "없는 자원" 이 아니라 "잘못된 요청" 이다.
		mockMvc.perform(get(ApiPaths.INTERNAL + "/data-sources/not-an-id")
						.headers(internalHeaders()))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	// ── DS-02 ───────────────────────────────────────────────────

	@Test
	@DisplayName("DS-02 — 201 이고 Location 이 실제로 DS-03 으로 조회된다")
	void locationHeaderIsFetchable() throws Exception {
		fixtures.verification(BUSINESS, USER, "av_01JT9K3M2Q8XKPZ9WY2RTBCDEF", "SSAFY_FINANCE",
				"hash-a", Instant.parse("2026-12-31T00:00:00Z"));

		MvcResult created = mockMvc.perform(post(ApiPaths.INTERNAL + "/data-sources")
						.headers(internalHeaders())
						.header("Idempotency-Key", UUID.randomUUID().toString())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "type": "BANK_ACCOUNT",
								  "adapterMode": "REAL",
								  "provider": "SSAFY_FINANCE",
								  "ownershipVerificationId": "av_01JT9K3M2Q8XKPZ9WY2RTBCDEF"
								}
								"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("CONNECTED"))
				.andExpect(jsonPath("$.nextAction").value("START_INITIAL_SYNC"))
				.andExpect(jsonPath("$.displayName").value("사업용 계좌"))
				.andReturn();

		String location = created.getResponse().getHeader("Location");
		String createdId = com.jayway.jsonpath.JsonPath.read(
				created.getResponse().getContentAsString(), "$.dataSourceId");

		assertThat(location).isNotBlank().endsWith(createdId);

		// Location 만 맞고 그 경로가 404 면 계약 위반이다. 실제로 GET 해 본다.
		mockMvc.perform(get(location).headers(internalHeaders()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.dataSourceId").value(createdId));
	}

	@Test
	/**
	 * 헤더 누락 처리는 {@code GlobalExceptionHandler} 에 위임했지만 <b>테스트는 남긴다.</b>
	 *
	 * <p>공통 핸들러가 그 예외를 다룬다는 것과, <b>우리 엔드포인트에서 실제로 그 결과가
	 * 나온다</b>는 것은 다른 문제다. 누가 헤더를 선택 값으로 바꾸거나 다른 이름으로
	 * 고치면 공통 핸들러는 그대로여도 이 계약이 깨진다.
	 */
	@DisplayName("DS-02 — Idempotency-Key 가 없으면 400 이다 (500 이 아니다)")
	void missingIdempotencyKeyIsBadRequest() throws Exception {
		mockMvc.perform(post(ApiPaths.INTERNAL + "/data-sources")
						.headers(internalHeaders())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"type":"BANK_ACCOUNT","adapterMode":"REAL","provider":"SSAFY_FINANCE"}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.details[0].field").value("Idempotency-Key"))
				// 헤더 값이나 예외 원문을 노출하지 않는다 (공통규약 §8).
				.andExpect(jsonPath("$.details[0].value").doesNotExist());
	}

	@Test
	@DisplayName("DS-04 — Idempotency-Key 가 없으면 400 이다. DS-02 와 같은 계약이다")
	void missingIdempotencyKeyOnReconnectIsBadRequest() throws Exception {
		fixtures.dataSource(BUSINESS, "ds_01JAV8Q3M7XKPZ9WY2RTBCDEFG", "BANK_ACCOUNT", "FAILED",
				"SSAFY_FINANCE");

		mockMvc.perform(post(ApiPaths.INTERNAL
						+ "/data-sources/ds_01JAV8Q3M7XKPZ9WY2RTBCDEFG/reconnect")
						.headers(internalHeaders())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.details[0].field").value("Idempotency-Key"));
	}

	@Test
	@DisplayName("DS-02 — 모르는 enum 값은 400 이다")
	void unknownEnumIsBadRequest() throws Exception {
		mockMvc.perform(post(ApiPaths.INTERNAL + "/data-sources")
						.headers(internalHeaders())
						.header("Idempotency-Key", UUID.randomUUID().toString())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"type":"CRYPTO_WALLET","adapterMode":"REAL","provider":"SSAFY_FINANCE"}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	@DisplayName("DS-02 — adapterMode=FILE 은 400 이다. 이 API 가 받지 않는다")
	void fileAdapterIsRejected() throws Exception {
		mockMvc.perform(post(ApiPaths.INTERNAL + "/data-sources")
						.headers(internalHeaders())
						.header("Idempotency-Key", UUID.randomUUID().toString())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"type":"BANK_ACCOUNT","adapterMode":"FILE","provider":"SSAFY_FINANCE"}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0].field").value("adapterMode"));
	}

	@Test
	@DisplayName("DS-02 — 소유 확인 없이 계좌를 연결하면 404 다 (존재를 숨긴다)")
	void connectWithoutVerificationHidesExistence() throws Exception {
		mockMvc.perform(post(ApiPaths.INTERNAL + "/data-sources")
						.headers(internalHeaders())
						.header("Idempotency-Key", UUID.randomUUID().toString())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "type": "BANK_ACCOUNT",
								  "adapterMode": "REAL",
								  "provider": "SSAFY_FINANCE",
								  "ownershipVerificationId": "av_01JT9K3M2Q8XKPZ9WY2RTBCDEF"
								}
								"""))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("DATA_SOURCE_NOT_FOUND"));
	}

	// ── DS-04 ───────────────────────────────────────────────────

	@Test
	@DisplayName("DS-04 — CONNECTED 소스는 409 다")
	void reconnectingConnectedSourceIsConflict() throws Exception {
		fixtures.dataSource(BUSINESS, "ds_01JAV8Q3M7XKPZ9WY2RTBCDEFG", "BANK_ACCOUNT", "CONNECTED",
				"SSAFY_FINANCE");

		mockMvc.perform(post(ApiPaths.INTERNAL
						+ "/data-sources/ds_01JAV8Q3M7XKPZ9WY2RTBCDEFG/reconnect")
						.headers(internalHeaders())
						.header("Idempotency-Key", UUID.randomUUID().toString())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("DATA_SOURCE_NOT_RECONNECTABLE"));
	}

	@Test
	@DisplayName("DS-04 — POS 는 409 POS_RECONNECT_REQUIRES_CONFIRMATION 이다")
	void posReconnectRequiresConfirmation() throws Exception {
		fixtures.dataSource(BUSINESS, "ds_01JAV8Q3M7XKPZ9WY2RTBCDEFH", "POS", "FAILED", "TOSS_PLACE");

		mockMvc.perform(post(ApiPaths.INTERNAL
						+ "/data-sources/ds_01JAV8Q3M7XKPZ9WY2RTBCDEFH/reconnect")
						.headers(internalHeaders())
						.header("Idempotency-Key", UUID.randomUUID().toString())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("POS_RECONNECT_REQUIRES_CONFIRMATION"));
	}

	@Test
	@DisplayName("DS-04 — FAILED 계좌 소스는 200 이고 nextAction 을 안내한다")
	void reconnectFailedSourceIsOk() throws Exception {
		long pk = fixtures.dataSource(BUSINESS, "ds_01JAV8Q3M7XKPZ9WY2RTBCDEFG", "BANK_ACCOUNT",
				"FAILED", "SSAFY_FINANCE");
		fixtures.consumedVerification(BUSINESS, USER, "av_01JT9K3M2Q8XKPZ9WY2RTBCDEFCDEG",
				"SSAFY_FINANCE", "hash-a", pk);
		fixtures.verification(BUSINESS, USER, "av_01JT9K3M2Q8XKPZ9WY2RTBCDEF", "SSAFY_FINANCE",
				"hash-a", Instant.parse("2026-12-31T00:00:00Z"));

		mockMvc.perform(post(ApiPaths.INTERNAL
						+ "/data-sources/ds_01JAV8Q3M7XKPZ9WY2RTBCDEFG/reconnect")
						.headers(internalHeaders())
						.header("Idempotency-Key", UUID.randomUUID().toString())
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"ownershipVerificationId":"av_01JT9K3M2Q8XKPZ9WY2RTBCDEF"}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CONNECTED"))
				.andExpect(jsonPath("$.nextAction").value("START_INCREMENTAL_SYNC"));
	}

	// ── DS-05 ───────────────────────────────────────────────────

	@Test
	@DisplayName("DS-05 — 200 이고 보존 안내를 함께 낸다")
	void disconnectReturnsRetentionInfo() throws Exception {
		long pk = fixtures.dataSource(BUSINESS, "ds_01JAV8Q3M7XKPZ9WY2RTBCDEFH", "POS", "CONNECTED",
				"TOSS_PLACE");
		fixtures.sourceRecords(BUSINESS, pk, 12);

		mockMvc.perform(delete(ApiPaths.INTERNAL + "/data-sources/ds_01JAV8Q3M7XKPZ9WY2RTBCDEFH")
						.headers(internalHeaders()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("DISCONNECTED"))
				.andExpect(jsonPath("$.dataRetention.keptTransactions").value(12))
				.andExpect(jsonPath("$.dataRetention.affectedFeatures").isNotEmpty())
				.andExpect(jsonPath("$.credentialRevoked").value(true));
	}

	@Test
	@DisplayName("DS-05 — keepData=false 도 실제 보존 건수를 낸다 (D-10)")
	void keepDataFalseStillReportsRealCount() throws Exception {
		long pk = fixtures.dataSource(BUSINESS, "ds_01JAV8Q3M7XKPZ9WY2RTBCDEFH", "POS", "CONNECTED",
						"TOSS_PLACE");
		fixtures.sourceRecords(BUSINESS, pk, 7);

		// 0 을 돌려주면 거짓이 된다 — 우리는 지우지 않는다.
		mockMvc.perform(delete(ApiPaths.INTERNAL + "/data-sources/ds_01JAV8Q3M7XKPZ9WY2RTBCDEFH")
						.param("keepData", "false")
						.headers(internalHeaders()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.dataRetention.keptTransactions").value(7));
	}

	// ── DS-06 ───────────────────────────────────────────────────

	@Test
	@DisplayName("DS-06 — provider 가 없으면 400 이다")
	void missingProviderIsBadRequest() throws Exception {
		mockMvc.perform(get(ApiPaths.INTERNAL + "/bank-accounts").headers(internalHeaders()))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	@DisplayName("DS-06 — MOCK Adapter 로 계좌 목록을 내리고 원문이 없다")
	void connectableAccountsUseMockAdapter() throws Exception {
		// 기본 배선이 mock 이다 (AdapterSelectionConfig 의 matchIfMissing).
		String body = mockMvc.perform(get(ApiPaths.INTERNAL + "/bank-accounts")
						.param("provider", "MOCK")
						.headers(internalHeaders()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.accounts").isArray())
				// 시드 라우팅이 없는 사업장 — 대출 묶음은 빈 배열이다.
				.andExpect(jsonPath("$.loanAccounts.length()").value(0))
				.andReturn().getResponse().getContentAsString();

		assertNoSecrets(body);
	}

	// ── 공통 ────────────────────────────────────────────────────

	private String getJson(String path) throws Exception {
		return mockMvc.perform(get(ApiPaths.INTERNAL + path).headers(internalHeaders()))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
	}

	private static org.springframework.http.HttpHeaders internalHeaders() {
		org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
		headers.add(InternalContextResolver.USER_ID, String.valueOf(USER));
		headers.add(InternalContextResolver.BUSINESS_ID, String.valueOf(BUSINESS));
		headers.add(InternalContextResolver.CALLER, "gateway");
        headers.add("X-Business-Public-Id", "biz_00000000000000000000091001");
		headers.add(RequestIdFilter.HEADER, REQUEST_ID);
		return headers;
	}

	/**
	 * 내부 PK 가 JSON 어디에도 없는지 본다.
	 *
	 * <p>숫자 하나를 그냥 찾으면 잔액·건수와 겹칠 수 있어, <b>모든 JSON 값 위치</b>에서
	 * 그 숫자가 단독으로 등장하는지 정규식으로 확인한다.
	 */
	private static void assertNoInternalPk(String json, long... internalPks) {
		for (long pk : internalPks) {
			assertThat(json)
					.as("내부 PK %d 가 응답에 있다 — public_id 만 나가야 한다 (규약 §5)", pk)
					.doesNotContainPattern("\"(dataSourceId|id|financialAccountId|loanAccountId|"
							+ "syncJobId|accountVerificationId|externalCredentialId)\"\\s*:\\s*"
							+ pk + "\\b");
		}
	}

	/** 계좌번호 원문과 {@code userKey} 모양 값이 없는지 본다. */
	private static void assertNoSecrets(String json) {
		assertThat(json)
				.as("계좌번호 원문이 응답에 있다 (NFR-006)")
				.doesNotContain(RAW_ACCOUNT_NUMBER);
		assertThat(UUID_SHAPE.matcher(json).find())
				.as("UUID 모양 값이 응답에 있다 — userKey·apiKey 가 새는 경로다 (NFR-008)")
				.isFalse();
		for (String forbidden : new String[] {"userKey", "apiKey", "accountNo",
				"credentialRef", "accountIdentityHash", "verificationCodeHash"}) {
			assertThat(json)
					.as("%s 가 응답에 있다", forbidden)
					.doesNotContain(forbidden);
		}
	}
}
