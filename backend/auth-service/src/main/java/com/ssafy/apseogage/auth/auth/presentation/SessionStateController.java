package com.ssafy.apseogage.auth.auth.presentation;

import com.ssafy.apseogage.auth.auth.application.SessionStateService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SessionStateController {
	private final SessionStateService sessions;

	public SessionStateController(SessionStateService sessions) {
		this.sessions = sessions;
	}

	@GetMapping("/internal/auth/users/{userId}/session-state")
	public ResponseEntity<SessionStateService.SessionState> current(@PathVariable String userId) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(sessions.current(userId));
	}
}
