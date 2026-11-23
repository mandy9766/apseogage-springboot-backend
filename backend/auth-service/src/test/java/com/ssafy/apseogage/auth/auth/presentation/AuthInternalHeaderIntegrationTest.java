package com.ssafy.apseogage.auth.auth.presentation;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.auth.PostgresTestSupport;
import com.ssafy.apseogage.auth.common.web.InternalRequestHeaderFilter;
import com.ssafy.apseogage.auth.common.web.RequestIdFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** 실제 Spring Filter Bean과 Controller를 연결해 Internal 호출 경계를 검증한다. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class AuthInternalHeaderIntegrationTest {

	@Autowired
	private MockMvc mvc;

	@LocalServerPort
	private int port;

	@Test
	@DisplayName("실제 Filter Bean은 X-Internal-Caller 누락을 거절한다")
	void rejectsMissingCaller() throws Exception {
		mvc.perform(get("/internal/auth/email-availability")
						.param("email", "header-test@example.com")
						.header(RequestIdFilter.HEADER, "header-integration"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	@Test
	@DisplayName("실제 Filter Bean은 호출자가 보낸 X-Request-Id 누락을 거절한다")
	void rejectsMissingRequestId() throws Exception {
		mvc.perform(get("/internal/auth/email-availability")
						.param("email", "header-test@example.com")
						.header(InternalRequestHeaderFilter.CALLER_HEADER, "gateway"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	@Test
	@DisplayName("실제 Filter Bean은 두 필수 헤더가 있는 Gateway 요청을 통과시킨다")
	void acceptsGatewayWithRequiredHeaders() throws Exception {
		mvc.perform(get("/internal/auth/email-availability")
						.param("email", "header-test@example.com")
						.header(RequestIdFilter.HEADER, "header-integration")
						.header(InternalRequestHeaderFilter.CALLER_HEADER, "gateway"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.available").value(true));
	}

	@Test
	@DisplayName("경로 파라미터 표현이 달라도 Internal 헤더 검증을 우회할 수 없다")
	void normalizedInternalPathsMustRejectMissingHeaders() throws Exception {
		java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient();
		for (String path : new String[] {
				"/internal/auth;/email-availability?email=header-test@example.com",
				"/internal/auth/email-availability;ignored?email=header-test@example.com",
				"/%69nternal/auth/email-availability?email=header-test@example.com",
				"/int%65rnal/auth/email-availability?email=header-test@example.com"}) {
			var request = java.net.http.HttpRequest.newBuilder(
						java.net.URI.create("http://localhost:" + port + path)).GET().build();
			var response = client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
			org.assertj.core.api.Assertions.assertThat(response.statusCode()).isEqualTo(401);
			org.assertj.core.api.Assertions.assertThat(response.body()).contains("UNAUTHORIZED");
		}
	}
}
