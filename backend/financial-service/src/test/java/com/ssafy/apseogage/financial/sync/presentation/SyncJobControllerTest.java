package com.ssafy.apseogage.financial.sync.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
import tools.jackson.databind.ObjectMapper;

/**
 * SYNC-01 접수·조회 HTTP 경계.
 *
 * <p>{@code Location} 은 <b>실제로 GET 해본다.</b> 헤더만 맞고 그 경로가 {@code 404} 면
 * 계약을 지킨 것이 아니다 — DS-02 테스트와 같은 규칙이다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class SyncJobControllerTest {

	private static final long BUSINESS = 9300L;
	private static final long OTHER_BUSINESS = 9301L;
	private static final long USER = 55L;

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper objectMapper;

	@BeforeEach
	void setUp() {
		jdbc.update("DELETE FROM financial.sync_job WHERE business_id IN (?, ?)",
				BUSINESS, OTHER_BUSINESS);
		jdbc.update("DELETE FROM financial.data_source WHERE business_id IN (?, ?)",
				BUSINESS, OTHER_BUSINESS);
	}

	@Test
	@DisplayName("접수 → 조회 왕복. Location 이 실제로 열린다")
	void acceptThenFetchTheLocation() throws Exception {
		insertDataSource(BUSINESS);

		MvcResult accepted = accept(BUSINESS, UUID.randomUUID().toString())
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.status").value("QUEUED"))
				.andExpect(jsonPath("$.type").value("INITIAL_SYNC"))
				.andExpect(header().exists("Location"))
				.andReturn();

		String location = accepted.getResponse().getHeader("Location");
		assertThat(location).startsWith(ApiPaths.INTERNAL + "/sync-jobs/job_");

		mvc.perform(get(location).headers(internalHeaders(BUSINESS)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("QUEUED"))
				.andExpect(jsonPath("$.partial").value(false));
	}

	@Test
	@DisplayName("소스가 여럿이면 형제 jobId 가 전부 실리고, 비대표 id 로도 같은 집합이 나온다")
	void siblingsAreExposedAndAnyIdResolvesTheSet() throws Exception {
		insertDataSource(BUSINESS);
		insertDataSource(BUSINESS);
		insertDataSource(BUSINESS);

		MvcResult accepted = accept(BUSINESS, UUID.randomUUID().toString())
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.jobIds.length()").value(3))
				.andReturn();

		List<String> jobIds = jobIdsOf(accepted);
		assertThat(jobIds.get(0)).as("대표가 맨 앞이다")
				.isEqualTo(jsonValue(accepted, "jobId"));

		// 비대표(마지막) id 로 물어도 같은 집합이다 — Outbox 구독자가 그 id 를 들고 있다.
		mvc.perform(get(ApiPaths.INTERNAL + "/sync-jobs/" + jobIds.get(2))
						.headers(internalHeaders(BUSINESS)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.sources.length()").value(3))
				.andExpect(jsonPath("$.requestedJobId").value(jobIds.get(2)))
				.andExpect(jsonPath("$.jobId").value(jobIds.get(0)));
	}

	@Test
	@DisplayName("같은 Idempotency-Key 재요청은 409 가 아니라 기존 Job 을 200 으로 돌려준다")
	void sameKeyReturnsTheExistingJob() throws Exception {
		insertDataSource(BUSINESS);
		String key = UUID.randomUUID().toString();

		MvcResult first = accept(BUSINESS, key).andExpect(status().isAccepted()).andReturn();
		MvcResult second = accept(BUSINESS, key).andExpect(status().isOk()).andReturn();

		assertThat(jsonValue(second, "jobId")).isEqualTo(jsonValue(first, "jobId"));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.sync_job WHERE business_id = ?",
				Integer.class, BUSINESS)).as("자원이 하나여야 한다").isEqualTo(1);
	}

	@Test
	@DisplayName("연결된 소스가 없으면 422 NO_CONNECTED_DATA_SOURCE")
	void noConnectedSource() throws Exception {
		accept(BUSINESS, UUID.randomUUID().toString())
				.andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("NO_CONNECTED_DATA_SOURCE"));
	}

	@Test
	@DisplayName("진행 중인 동기화가 있으면 409 SYNC_ALREADY_RUNNING")
	void syncAlreadyRunning() throws Exception {
		insertDataSource(BUSINESS);
		accept(BUSINESS, UUID.randomUUID().toString()).andExpect(status().isAccepted());

		// 키가 다르면 기존 Job 으로 수렴하지 않는다 — 진행 중이라는 이유로 막혀야 한다.
		accept(BUSINESS, UUID.randomUUID().toString())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("SYNC_ALREADY_RUNNING"));
	}

	@Test
	@DisplayName("다른 사업장의 jobId 조회는 404 다 — 존재 여부도 숨긴다")
	void otherBusinessJobIsNotFound() throws Exception {
		insertDataSource(OTHER_BUSINESS);
		MvcResult accepted = accept(OTHER_BUSINESS, UUID.randomUUID().toString())
				.andExpect(status().isAccepted()).andReturn();

		mvc.perform(get(ApiPaths.INTERNAL + "/sync-jobs/" + jsonValue(accepted, "jobId"))
						.headers(internalHeaders(BUSINESS)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
	}

	@Test
	@DisplayName("syncType 이 계약 밖이면 400 VALIDATION_ERROR")
	void unknownSyncTypeIsRejected() throws Exception {
		mvc.perform(post(ApiPaths.INTERNAL + "/sync-jobs")
						.headers(internalHeaders(BUSINESS))
						.header("Idempotency-Key", UUID.randomUUID().toString())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"syncType\":\"EVERYTHING\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	@DisplayName("Idempotency-Key 가 없으면 400 이다 — 계약이 필수로 정했다")
	void missingIdempotencyKeyIsRejected() throws Exception {
		mvc.perform(post(ApiPaths.INTERNAL + "/sync-jobs")
						.headers(internalHeaders(BUSINESS))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"syncType\":\"INITIAL\"}"))
				.andExpect(status().isBadRequest());
	}

	@Test
	@DisplayName("필수 헤더가 없으면 401 이다 — fail-closed")
	void missingInternalHeadersIsUnauthorized() throws Exception {
		mvc.perform(post(ApiPaths.INTERNAL + "/sync-jobs")
						.header("Idempotency-Key", UUID.randomUUID().toString())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"syncType\":\"INITIAL\"}"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("응답에 내부 PK 가 없다 — 소스 식별자는 공개 ID 다")
	void noInternalPrimaryKeysLeak() throws Exception {
		long sourceId = insertDataSource(BUSINESS);
		MvcResult accepted = accept(BUSINESS, UUID.randomUUID().toString()).andReturn();

		MvcResult fetched = mvc.perform(
						get(ApiPaths.INTERNAL + "/sync-jobs/" + jsonValue(accepted, "jobId"))
								.headers(internalHeaders(BUSINESS)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.sources[0].dataSourceId").value(
						jdbc.queryForObject("SELECT public_id FROM financial.data_source"
								+ " WHERE data_source_id = ?", String.class, sourceId)))
				.andReturn();

		// 응답 전체를 문자열로 훑는다 — 필드를 하나씩 보면 나중에 추가된 필드를 놓친다.
		assertThat(fetched.getResponse().getContentAsString())
				.doesNotContain("\"" + sourceId + "\"")
				.doesNotContain(":" + sourceId + ",");
	}

	// ── 보조 ────────────────────────────────────────────────────

	private org.springframework.test.web.servlet.ResultActions accept(long businessId, String key)
			throws Exception {
		return mvc.perform(post(ApiPaths.INTERNAL + "/sync-jobs")
				.headers(internalHeaders(businessId))
				.header("Idempotency-Key", key)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"syncType\":\"INITIAL\"}"));
	}

	private static org.springframework.http.HttpHeaders internalHeaders(long businessId) {
		org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
		headers.add(InternalContextResolver.USER_ID, String.valueOf(USER));
		headers.add(InternalContextResolver.BUSINESS_ID, String.valueOf(businessId));
		// 누가 불렀는지 없으면 401 이다 — 감사 로그가 쓸모없어지기 때문이다 (fail-closed).
		headers.add(InternalContextResolver.CALLER, "gateway-api");
		return headers;
	}

	private long insertDataSource(long businessId) {
		String publicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
		jdbc.update("""
				INSERT INTO financial.data_source
				  (business_id, source_type, connection_status, is_mock, public_id,
				   provides_item_level_sales, provider, created_at, updated_at)
				VALUES (?, 'BANK_ACCOUNT', 'CONNECTED', true, ?, false, 'MOCK', now(), now())
				""", businessId, publicId);
		return jdbc.queryForObject(
				"SELECT data_source_id FROM financial.data_source WHERE public_id = ?",
				Long.class, publicId);
	}

	private String jsonValue(MvcResult result, String field) throws Exception {
		return objectMapper.readTree(result.getResponse().getContentAsString()).path(field).asString();
	}

	private List<String> jobIdsOf(MvcResult result) throws Exception {
		return objectMapper.readTree(result.getResponse().getContentAsString())
				.path("jobIds").valueStream().map(node -> node.asString()).toList();
	}
}
