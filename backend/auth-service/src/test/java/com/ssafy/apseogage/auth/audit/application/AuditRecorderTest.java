package com.ssafy.apseogage.auth.audit.application;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.ssafy.apseogage.auth.audit.domain.AuditAction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 감사 기록 실패가 사용자의 요청을 깨뜨리지 않는다 (BE-040-2).
 *
 * <p><b>왜 이 테스트가 따로 있나.</b> 이 보장은 처음 구현에서 실제로 깨져 있었다 —
 * {@code try/catch} 를 {@code @Transactional} 메서드 <i>안에</i> 두면 예외를 삼켜도
 * 트랜잭션이 rollback-only 로 남아 커밋에서 {@code UnexpectedRollbackException} 이
 * 호출자에게 터진다. 그래서 쓰기(트랜잭션)와 삼키기(경계 밖)를 두 빈으로 나눴다.
 *
 * <p>누군가 둘을 다시 한 클래스로 합치면 그 버그가 조용히 돌아온다. 이 테스트가
 * 그때 실패한다.
 */
class AuditRecorderTest {

	private final AuditLogWriter writer = mock(AuditLogWriter.class);
	private final AuditRecorder recorder = new AuditRecorder(writer);

	@Test
	@DisplayName("쓰기가 실패해도 호출자에게 예외를 던지지 않는다")
	void swallowsWriteFailure() {
		doThrow(new IllegalStateException("DB 장애"))
				.when(writer).write(any(), any(), any(), any());

		assertThatCode(() -> recorder.record(AuditAction.LOGIN_SUCCEEDED, "usr_1", 1L))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("사업장 없는 사건은 businessId 를 null 로 넘긴다")
	void passesNullBusinessForUserScopedEvents() {
		recorder.record(AuditAction.LOGOUT, "usr_1", 7L);

		verify(writer).write(eq(AuditAction.LOGOUT), eq("usr_1"), eq(7L), isNull());
	}
}
