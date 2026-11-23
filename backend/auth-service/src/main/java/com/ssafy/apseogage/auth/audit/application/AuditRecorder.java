package com.ssafy.apseogage.auth.audit.application;

import com.ssafy.apseogage.auth.audit.domain.AuditAction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 감사 기록을 남긴다 (BE-040-2 · NFR-011).
 *
 * <p><b>기록 실패가 사용자의 요청을 깨뜨리지 않는다.</b> 감사 때문에 로그인이 실패하는
 * 것은 과하다. 대신 실패를 경고로 남긴다 — 이 경고가 쌓이면 감사가 비어 있다는 뜻이고,
 * 그건 조용히 넘어가면 안 되는 상태다.
 *
 * <p>트랜잭션 경계는 {@link AuditLogWriter} 에 있다. 여기에 두면 예외를 잡아도
 * rollback-only 표시가 남아 커밋에서 다시 터진다 (그쪽 javadoc 참고).
 *
 * <p><b>값을 남기지 않는다.</b> 인자에 비밀번호·Token·CI·계좌번호를 넘기지 않는다.
 * {@code targetId} 는 공개 ID 이거나 마스킹한 식별자다 (공통규약 §5 · NFR-008).
 */
@Service
public class AuditRecorder {

	private static final Logger log = LoggerFactory.getLogger(AuditRecorder.class);

	private final AuditLogWriter writer;

	public AuditRecorder(AuditLogWriter writer) {
		this.writer = writer;
	}

	/** 사업장에 매이지 않는 사건 (로그인·로그아웃·비밀번호 재설정·로그인 수단 변경). */
	public void record(AuditAction action, String targetId, Long userId) {
		record(action, targetId, userId, null);
	}

	public void record(AuditAction action, String targetId, Long userId, Long businessId) {
		try {
			writer.write(action, targetId, userId, businessId);
		} catch (RuntimeException e) {
			log.warn("감사 기록 실패 action={} targetId={} userId={}", action, targetId, userId, e);
		}
	}
}
