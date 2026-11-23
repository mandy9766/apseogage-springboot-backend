package com.ssafy.apseogage.auth.audit.application;

import com.ssafy.apseogage.auth.audit.domain.AuditAction;
import com.ssafy.apseogage.auth.audit.domain.AuditLog;
import com.ssafy.apseogage.auth.audit.infrastructure.AuditLogRepository;
import com.ssafy.apseogage.auth.common.web.RequestIdFilter;
import java.time.Clock;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 감사 기록을 <b>본 업무와 분리된 트랜잭션</b>으로 저장한다 (BE-040-2).
 *
 * <p><b>{@link AuditRecorder} 와 나눠 둔 이유.</b> 예외를 삼키는 자리와 트랜잭션 경계는
 * 같은 클래스에 둘 수 없다. {@code @Transactional} 메서드 <i>안에서</i> 예외를 잡으면
 * 그 트랜잭션은 이미 rollback-only 로 표시돼 있어, 정상 반환해도 커밋 시점에
 * {@code UnexpectedRollbackException} 이 호출자에게 터진다 — 삼킨 의미가 없어지고
 * 감사 실패가 사용자 요청을 깨뜨린다. 그래서 <b>여기서는 잡지 않고 던지고</b>,
 * 트랜잭션 밖인 {@code AuditRecorder} 가 받는다.
 *
 * <p>{@code REQUIRES_NEW} 인 이유는 반대 방향이다. 호출자의 트랜잭션에 참여하면
 * 로그인 실패·권한 거부처럼 <b>예외로 끝나는 경로의 기록이 함께 롤백된다</b> —
 * 남아야 할 기록이 바로 그것들이다.
 *
 * <p>{@code requestId} 는 인자로 받지 않고 MDC 에서 읽는다. {@code RequestIdFilter} 가
 * 이미 넣어 둔 값이라 호출부마다 실어 나르면 한 곳에서 빠뜨린다. 필터를 타지 않는
 * 배치·테스트 경로에서는 비어 있고 그대로 {@code null} 로 남는다.
 */
@Component
public class AuditLogWriter {

	private final AuditLogRepository repository;
	private final Clock clock;

	public AuditLogWriter(AuditLogRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void write(AuditAction action, String targetId, Long userId, Long businessId) {
		repository.save(AuditLog.record(
				action, targetId, userId, businessId,
				MDC.get(RequestIdFilter.MDC_KEY), clock.instant()));
	}
}
