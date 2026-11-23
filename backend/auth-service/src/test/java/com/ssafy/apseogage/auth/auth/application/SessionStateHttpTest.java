package com.ssafy.apseogage.auth.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import com.ssafy.apseogage.auth.PostgresTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class SessionStateHttpTest {
	@LocalServerPort int port;
	@Autowired LocalAuthService auth;
	@Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

	@Test
	void freshSessionStateIsAvailableOnlyThroughInternalHeaders() {
		var session = auth.signup("state-" + java.util.UUID.randomUUID() + "@example.com", "Example!2026", "owner", true);
		var response = RestClient.create("http://localhost:" + port).get()
				.uri("/internal/auth/users/{id}/session-state", session.userId().value())
				.header("X-Internal-Caller", "gateway").header("X-Request-Id", "req-session-state")
				.exchange((request, result) -> new Object[] {result.getStatusCode().value(),
						new String(result.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8),
						result.getHeaders().getFirst("Cache-Control")});
		assertThat(response[0]).isEqualTo(200);
		assertThat(response[1].toString()).contains("\"sessionVersion\":0", "\"active\":true", session.userId().value());
		assertThat(response[2]).isEqualTo("no-store");
	}

	@Test
	void unknownAndInactiveStateAndInternalHeadersFollowContract() {
		var client = RestClient.create("http://localhost:" + port);
		String path = "/internal/auth/users/usr_unknown/session-state";
		for (String caller : new String[] {"", "financial"}) {
			int status = client.get().uri(path).header("X-Internal-Caller", caller)
					.header("X-Request-Id", "req-state").exchange((request, result) -> result.getStatusCode().value());
			assertThat(status).isEqualTo(401);
		}
		int missingRequestId = client.get().uri(path).header("X-Internal-Caller", "gateway")
				.exchange((request, result) -> result.getStatusCode().value());
		assertThat(missingRequestId).isEqualTo(401);
		String unknown = client.get().uri(path).header("X-Internal-Caller", "gateway")
				.header("X-Request-Id", "req-state").retrieve().body(String.class);
		assertThat(unknown).contains("\"userId\":\"usr_unknown\"", "\"active\":false", "\"sessionVersion\":null");
		var session = auth.signup("inactive-" + java.util.UUID.randomUUID() + "@example.com", "Example!2026", "owner", true);
		jdbc.update("update core.app_user set status='SUSPENDED' where public_id=?", session.userId().value());
		String inactive = client.get().uri("/internal/auth/users/{id}/session-state", session.userId().value())
				.header("X-Internal-Caller", "gateway").header("X-Request-Id", "req-state").retrieve().body(String.class);
		assertThat(inactive).contains("\"active\":false", "\"sessionVersion\":0");
	}
}
