package com.ssafy.apseogage.auth.audit.infrastructure;

import com.ssafy.apseogage.auth.audit.domain.AuditLog;
import org.springframework.data.repository.Repository;

/**
 * 감사 기록 저장소 (BE-040-2).
 *
 * <p><b>{@code JpaRepository} 를 상속하지 않는다.</b> 감사 로그는 쓰기 전용이다 —
 * 지우거나 고치는 메서드가 딸려 오면 안 된다. 나중에 손댈 수 있는 기록은 감사가
 * 아니다. 조회가 필요해지면 그때 필요한 질의만 여기에 더한다.
 */
public interface AuditLogRepository extends Repository<AuditLog, Long> {

	AuditLog save(AuditLog auditLog);
}
