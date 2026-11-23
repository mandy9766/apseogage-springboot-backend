package com.ssafy.apseogage.simulation.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.outbox.infrastructure.OutboxEventRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * 내부 접수 API 의 HTTP 계약 (docs/api-spec/simulation-job-contract.md).
 *
 * <p>서비스 계층 테스트가 판정 로직을 보고, 여기서는 <b>계약이 HTTP 로 드러나는 부분</b>만 본다:
 * 최초 202 / 재사용 200, 필수 필드 검증, 오류 코드, 404 정보 은닉, JOB-02 목록.
 *
 * <p><b>{@code api} 프로파일을 켠다.</b> Controller 가 {@code @Profile("api")} 라
 * 켜지 않으면 빈이 등록되지 않아 이 계약이 통째로 검증되지 않는다
 * (worker 전용 인스턴스가 제2 진입점이 되지 않게 하는 장치, NFR-009).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "api"})
@Import(PostgresTestSupport.class)
class InternalSimulationJobControllerTest {

	private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder post(String path) {
		return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
				.header("X-User-Id", "953").header("X-Business-Id", "77")
				.header("X-Store-Id", "42").header("X-Internal-Caller", "gateway-api");
	}

	private static final String PATH = "/internal/simulation-jobs";
	private static final long BUSINESS_ID = 77L;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private SimulationJobRepository jobs;

	@Autowired
	private OutboxEventRepository outbox;

	@Autowired
	private TransactionTemplate tx;

	@Autowired
	private org.springframework.jdbc.core.JdbcTemplate jdbc;

	@BeforeEach
	void reset() {
		jobs.deleteAll();
		outbox.deleteAll();
		// BR-020 — 접수가 이제 (business, store, scenarioPublicId, versionNo) 를 실제로 resolve 한다.
		ScenarioVersionFixture.ensure(jdbc, BUSINESS_ID, 42L, "scn_01JAV8Q3M7XKPZ9WY2RTBCDEF", 7L);
	}

	private static String body(long storeId, long scenarioVersion, long twinVersion) {
		return """
				{
				  "businessId": %d,
				  "storeId": %d,
				  "scenarioId": "scn_01JAV8Q3M7XKPZ9WY2RTBCDEF",
				  "jobType": "SIMULATION",
				  "scenarioVersion": %d,
				  "twinVersion": %d,
				  "input": { "horizonMonths": 12 }
				}
				""".formatted(BUSINESS_ID, storeId, scenarioVersion, twinVersion);
	}

	private static String defaultBody() {
		return body(42L, 7L, 18L);
	}

	/**
	 * QA-009 BT-01 — 시나리오 없이 접수한다. {@code scenarioId}/{@code scenarioVersion} 을
	 * 넣고 싶으면 {@code extraFields} 에 준다(거절돼야 한다).
	 */
	private static String backtestBody(String extraFields) {
		return """
				{
				  "businessId": %d,
				  "storeId": 42,
				  "jobType": "BACKTEST",
				  "twinVersion": 18%s,
				  "input": {
				    "datasetType": "SEED",
				    "seedVersion": "1.0.0",
				    "evaluationBaseMonth": "2026-06"
				  }
				}
				""".formatted(BUSINESS_ID, extraFields);
	}

	private MvcResult accept(String idempotencyKey, String requestBody) throws Exception {
		return mockMvc.perform(post(PATH)
						.header("Idempotency-Key", idempotencyKey)
						.header("X-Request-Id", "req-" + idempotencyKey)
						.contentType(MediaType.APPLICATION_JSON)
						.content(requestBody))
				.andReturn();
	}

	private String jobIdOf(MvcResult result) throws Exception {
		return (objectMapper
				.readTree(result.getResponse().getContentAsString())
				.get("jobId").asString());
	}

	@Nested
	@DisplayName("접수 (계약 §내부 접수)")
	class Intake {

		@Test
		@DisplayName("최초 접수는 202 이고 SIM-01 Body 를 구성할 값을 모두 돌려준다")
		void firstIntakeIsAccepted() throws Exception {
			mockMvc.perform(post(PATH)
							.header("Idempotency-Key", "key-1")
							.header("X-Request-Id", "req-1")
							.contentType(MediaType.APPLICATION_JSON)
							.content(defaultBody()))
					.andExpect(status().isAccepted())
					.andExpect(jsonPath("$.jobId").isNotEmpty())
					.andExpect(jsonPath("$.type").value("SIMULATION"))
					.andExpect(jsonPath("$.status").value("QUEUED"))
					.andExpect(jsonPath("$.scenarioVersion").value(7))
					.andExpect(jsonPath("$.twinVersion").value(18))
					.andExpect(jsonPath("$.acceptedAt").isNotEmpty())
					.andExpect(jsonPath("$.reused").value(false));
		}

		@Test
		@DisplayName("BT-01 — BACKTEST 는 시나리오 없이 202, type=BACKTEST 와 twinVersion 을 돌려준다")
		void backtestIsAcceptedWithoutScenario() throws Exception {
			mockMvc.perform(post(PATH)
							.header("Idempotency-Key", "key-bt-1")
							.header("X-Request-Id", "req-bt-1")
							.contentType(MediaType.APPLICATION_JSON)
							.content(backtestBody("")))
					.andExpect(status().isAccepted())
					.andExpect(jsonPath("$.jobId").isNotEmpty())
					.andExpect(jsonPath("$.type").value("BACKTEST"))
					.andExpect(jsonPath("$.status").value("QUEUED"))
					.andExpect(jsonPath("$.scenarioVersion").doesNotExist())
					.andExpect(jsonPath("$.twinVersion").value(18))
					.andExpect(jsonPath("$.reused").value(false));
		}

		@Test
		@DisplayName("BT-01 — BACKTEST 에 scenarioId·scenarioVersion 을 실으면 400 이다 (무시하지 않는다)")
		void backtestRejectsScenarioFields() throws Exception {
			// 서버 고정 계약을 클라이언트가 흔들지 못하게 한다. 조용히 무시하면 보낸 쪽은
			// 그 값이 반영됐다고 믿는다.
			for (String extra : new String[] {
					", \"scenarioId\": \"scn_01JAV8Q3M7XKPZ9WY2RTBCDEF\"",
					", \"scenarioVersion\": 7"}) {
				mockMvc.perform(post(PATH)
								.header("Idempotency-Key", "key-bt-reject-" + extra.hashCode())
								.header("X-Request-Id", "req-bt-reject")
								.contentType(MediaType.APPLICATION_JSON)
								.content(backtestBody(extra)))
						.andExpect(status().isBadRequest());
			}
		}

		@Test
		@DisplayName("같은 키·같은 본문 재요청은 200 이고 reused=true 다")
		void sameKeySameBodyIsReused() throws Exception {
			String first = jobIdOf(accept("key-2", defaultBody()));

			mockMvc.perform(post(PATH)
							.header("Idempotency-Key", "key-2")
							.contentType(MediaType.APPLICATION_JSON)
							.content(defaultBody()))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.reused").value(true))
					.andExpect(jsonPath("$.jobId").value(first.toString()));

			assertThat(jobs.count()).isEqualTo(1);
		}

		@Test
		@DisplayName("같은 키·다른 twinVersion 은 409 IDEMPOTENCY_KEY_REUSED 다")
		void sameKeyDifferentTwinVersionIsConflict() throws Exception {
			accept("key-3", defaultBody());

			mockMvc.perform(post(PATH)
							.header("Idempotency-Key", "key-3")
							.contentType(MediaType.APPLICATION_JSON)
							.content(body(42L, 7L, 19L)))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

			assertThat(jobs.count()).as("거부된 요청은 Job 을 만들지 않는다").isEqualTo(1);
		}

		@Test
		@DisplayName("scenarioVersion·twinVersion 누락은 400 이다 — 서버가 최신 확정을 해석하지 않는다")
		void missingRequiredVersionsIsBadRequest() throws Exception {
			String withoutVersions = """
					{
					  "businessId": 77,
					  "storeId": 42,
					  "scenarioId": "scn_01JAV8Q3M7XKPZ9WY2RTBCDEF",
					  "jobType": "SIMULATION",
					  "input": {}
					}
					""";

			mockMvc.perform(post(PATH)
							.header("Idempotency-Key", "key-4")
							.contentType(MediaType.APPLICATION_JSON)
							.content(withoutVersions))
					.andExpect(status().isBadRequest());

			assertThat(jobs.count()).isZero();
		}

		@Test
		@DisplayName("X-Request-Id 가 없으면 서버가 만든다 — Outbox 의 추적 키가 비지 않는다")
		void requestIdIsGeneratedWhenAbsent() throws Exception {
			mockMvc.perform(post(PATH)
							.header("Idempotency-Key", "key-5")
							.contentType(MediaType.APPLICATION_JSON)
							.content(defaultBody()))
					.andExpect(status().isAccepted());

			String payload = outbox.findAll().get(0).getPayload();
			assertThat(payload).contains("requestId");
			assertThat(payload)
					.as("빈 문자열이면 로그·Outbox 상관 키가 끊긴다 (NFR-024)")
					.doesNotContain("\"requestId\":\"\"");
		}
	}

	@Nested
	@DisplayName("조회 (JOB-01 · JOB-02)")
	class Query {

		@Test
		@DisplayName("접수된 Job 은 진행 정보와 함께 조회된다. QUEUED 의 progress 는 null 이다")
		void statusOfAcceptedJob() throws Exception {
			String jobId = jobIdOf(accept("key-6", defaultBody()));

			mockMvc.perform(get(PATH + "/" + jobId).param("businessId", "77"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.jobId").value(jobId.toString()))
					.andExpect(jsonPath("$.status").value("QUEUED"))
					.andExpect(jsonPath("$.twinVersion").value(18))
					.andExpect(jsonPath("$.progress").doesNotExist());
		}

		@Test
		@DisplayName("미등록·타 사업장 Job 은 404 JOB_NOT_FOUND 다 — 존재 여부를 숨긴다")
		void unknownAndForeignJobAreNotFound() throws Exception {
			String jobId = jobIdOf(accept("key-7", defaultBody()));

			mockMvc.perform(get(PATH + "/" + PublicId.generate(PublicId.Prefix.JOB).value()).param("businessId", "77"))
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));

			mockMvc.perform(get(PATH + "/" + jobId).param("businessId", "88"))
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
		}

		@Test
		@DisplayName("JOB-02 는 진행 중 Job 만, 자기 사업장 것만 돌려준다")
		void activeJobsAreScopedToBusiness() throws Exception {
			String mine = jobIdOf(accept("key-8", defaultBody()));
			// twinVersion 을 다르게 줘 요청 해시를 갈라 놓는다 — 같은 해시면 "키가 다른 같은 계산"
			// 병합 규칙에 걸려 새 Job 이 아니라 mine 으로 수렴해버린다. storeId 는 42 로 유지한다 —
			// scenario fixture 가 store 42 에만 있다.
			String cancelled = jobIdOf(accept("key-9", body(42L, 7L, 19L)));

			// 하나를 종료시켜 목록에서 빠지는지 본다.
			tx.execute(s -> jobs.cancelQueued(cancelled, BUSINESS_ID, Instant.now()));

			mockMvc.perform(get(PATH).param("businessId", "77"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.content.length()").value(1))
					.andExpect(jsonPath("$.content[0].jobId").value(mine.toString()));

			mockMvc.perform(get(PATH).param("businessId", "88"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.content.length()").value(0));
		}
	}

	@Nested
	@DisplayName("재시도 · 취소 (JOB-03 · JOB-04)")
	class RetryAndCancel {

		@Test
		@DisplayName("QUEUED 재시도는 409 JOB_NOT_RETRYABLE 이다")
		void retryOfQueuedIsRejected() throws Exception {
			String jobId = jobIdOf(accept("key-10", defaultBody()));

			mockMvc.perform(post(PATH + "/" + jobId + "/retry")
							.header("Idempotency-Key", "retry-1")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"businessId\": 77}"))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("JOB_NOT_RETRYABLE"));
		}

		@Test
		@DisplayName("QUEUED 취소는 200 이고 cancelledAt 이 채워진다")
		void cancelQueuedIsImmediate() throws Exception {
			String jobId = jobIdOf(accept("key-11", defaultBody()));

			mockMvc.perform(post(PATH + "/" + jobId + "/cancel")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"businessId\": 77}"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.status").value("CANCELLED"))
					.andExpect(jsonPath("$.cancelledAt").isNotEmpty());
		}

		@Test
		@DisplayName("RUNNING 취소는 202 이고 cancelledAt 이 아직 없다")
		void cancelRunningIsAccepted() throws Exception {
			String jobId = jobIdOf(accept("key-12", defaultBody()));
			tx.execute(s -> jobs.claimForRun(
					jobId, "w1", Instant.now().plusSeconds(60), Instant.now()));

			mockMvc.perform(post(PATH + "/" + jobId + "/cancel")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"businessId\": 77}"))
					.andExpect(status().isAccepted())
					.andExpect(jsonPath("$.status").value("RUNNING"))
					.andExpect(jsonPath("$.cancelRequestedAt").isNotEmpty())
					.andExpect(jsonPath("$.cancelledAt").doesNotExist());
		}

		@Test
		@DisplayName("타 사업장 취소는 404 다")
		void foreignCancelIsNotFound() throws Exception {
			String jobId = jobIdOf(accept("key-13", defaultBody()));

			mockMvc.perform(post(PATH + "/" + jobId + "/cancel")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"businessId\": 88}"))
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
		}
	}
}
