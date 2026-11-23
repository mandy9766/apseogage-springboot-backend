package com.ssafy.apseogage.auth.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.auth.PostgresTestSupport;
import com.ssafy.apseogage.auth.auth.application.LocalAuthService;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * 감사 기록이 실제 {@code core.audit_log} 에 남는지 본다 (BE-040-2 · NFR-011).
 *
 * <p><b>{@code @Transactional} 을 붙이지 않는다.</b> {@code AuditRecorder} 가
 * {@code REQUIRES_NEW} 로 따로 커밋하는 것이 이 기능의 핵심이라, 테스트가 트랜잭션으로
 * 감싸 롤백해 버리면 정작 확인하려는 성질을 확인하지 못한다. 대신 각 테스트가 직접
 * 지운다.
 *
 * <p>단위 테스트는 {@code AuditRecorder} 를 Mock 으로 두므로 <b>V1 의 컬럼 제약과
 * V7 의 NULL 허용을 확인하지 못한다</b> — 그것이 이 테스트가 따로 있는 이유다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class AuditLogPersistenceTest {

	private static final String PASSWORD = "Example!2026";

	@Autowired
	private LocalAuthService localAuthService;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	@DisplayName("로그인 성공이 사업장 없이 기록된다 — V7 이 business_id 를 NULL 허용으로 바꿨다")
	void recordsLoginWithoutBusiness() {
		String email = "audit-success@example.com";
		localAuthService.signup(email, PASSWORD, "김사장", true);

		localAuthService.login(email, PASSWORD);

		Map<String, Object> row = latest("LOGIN_SUCCEEDED");
		assertThat(row.get("target_type")).isEqualTo("USER");
		assertThat((String) row.get("target_id")).startsWith("usr_");
		assertThat(row.get("business_id")).as("사업장에 매이지 않는 사건이다").isNull();
		assertThat(row.get("user_id")).isNotNull();
	}

	/**
	 * 실패는 본 트랜잭션이 예외로 끝나는 경로다. 같은 트랜잭션에 기록했다면 함께
	 * 롤백돼 사라진다 — 무차별 대입이 흔적을 남기지 않게 된다.
	 */
	@Test
	@DisplayName("로그인 실패는 요청이 예외로 끝나도 기록이 남는다")
	void keepsRecordEvenWhenLoginFails() {
		assertThatThrownBy(() -> localAuthService.login("audit-ghost@example.com", PASSWORD))
				.isInstanceOf(BusinessException.class);

		Map<String, Object> row = latest("LOGIN_FAILED");
		assertThat((String) row.get("target_id"))
				.as("원문이 아니라 마스킹한 값이다 (NFR-008)")
				.isEqualTo("aud***@example.com");
		assertThat(row.get("user_id")).as("없는 계정이라 행위자를 특정할 수 없다").isNull();
	}

	@Test
	@DisplayName("감사 기록에 자격증명 원문이 들어가지 않는다")
	void neverStoresCredentials() {
		String email = "audit-secret@example.com";
		localAuthService.signup(email, PASSWORD, "김사장", true);
		localAuthService.login(email, PASSWORD);

		List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM core.audit_log");

		assertThat(rows).isNotEmpty();
		assertThat(rows.toString())
				.doesNotContain(PASSWORD)
				.as("이메일 원문도 남기지 않는다")
				.doesNotContain(email);
	}

	private Map<String, Object> latest(String action) {
		List<Map<String, Object>> rows = jdbc.queryForList(
				"SELECT * FROM core.audit_log WHERE action = ? ORDER BY audit_log_id DESC LIMIT 1",
				action);
		assertThat(rows).as("%s 기록이 남아야 한다", action).hasSize(1);
		return rows.get(0);
	}
}
