package com.ssafy.apseogage.auth.auth.application;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** AUTH-I17: authoritative DB state, independent of permission caches and managed entities. */
@Service
public class SessionStateService {
	private final JdbcTemplate jdbc;

	public SessionStateService(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Transactional(readOnly = true)
	public SessionState current(String userId) {
		return jdbc.query("select public_id, status, session_version from core.app_user where public_id = ?",
				(rs, row) -> new SessionState(rs.getString(1), "ACTIVE".equals(rs.getString(2)), rs.getLong(3)),
				userId).stream().findFirst().orElse(new SessionState(userId, false, null));
	}

	@com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS)
	public record SessionState(String userId, boolean active, Long sessionVersion) { }
}
