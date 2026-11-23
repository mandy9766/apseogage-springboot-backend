package com.ssafy.apseogage.auth.audit.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;

/**
 * 누가·무엇을·언제 했는지의 기록 (BE-040-2 · NFR-011).
 *
 * <p><b>무엇을 남기고 무엇을 남기지 않는가.</b> 남기는 것은 <i>행위</i>다 — 누가
 * 로그인했고 무엇을 바꿨는지. 남기지 않는 것은 <i>값</i>이다. 비밀번호·Token·CI·
 * 계좌번호 원문은 어떤 필드에도 들어가지 않는다 (NFR-008). 사고가 났을 때 필요한
 * 것은 "그 값이 무엇이었나" 가 아니라 "누가 언제 건드렸나" 이고, 값을 남기면
 * 감사 로그 자체가 유출 대상이 된다.
 *
 * <p>{@code businessId} 는 <b>없을 수 있다.</b> 로그인·로그아웃·비밀번호 재설정은
 * 사업장에 매이지 않는다 (V7).
 *
 * <p>{@code before_data}·{@code after_data} 는 매핑하지 않는다. 지금 기록하는 사건이
 * 전부 "값 변경" 이 아니라 "행위" 라 쓸 자리가 없고, 쓰지 않는 JSONB 매핑을 먼저
 * 만들면 그 자리에 개인정보가 들어가는 것을 막을 근거도 함께 사라진다.
 * 필요해지면 그때 마스킹 규칙과 같이 넣는다.
 */
@Entity
@Table(name = "audit_log")
public class AuditLog {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "audit_log_id", nullable = false)
	private Long auditLogId;

	/** 같은 요청의 다른 로그와 이어 보기 위한 값. 배치·내부 호출이면 {@code null} 일 수 있다. */
	@Column(name = "request_id", length = 100)
	private String requestId;

	@Column(name = "action", nullable = false, length = 100)
	private String action;

	@Column(name = "target_type", nullable = false, length = 50)
	private String targetType;

	/** 대상의 <b>공개 ID</b> (usr_·biz_·aid_). 내부 PK 를 넣지 않는다 (공통규약 §5). */
	@Column(name = "target_id", nullable = false, length = 100)
	private String targetId;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	/** 사업장 단위 사건이 아니면 {@code null} (V7). */
	@Column(name = "business_id")
	private Long businessId;

	/** 행위자. 로그인 실패처럼 사용자를 특정하지 못하면 {@code null} 이다. */
	@Column(name = "user_id")
	private Long userId;

	protected AuditLog() {
		// JPA
	}

	public static AuditLog record(
			AuditAction action, String targetId, Long userId, Long businessId,
			String requestId, Instant now) {

		Objects.requireNonNull(action, "action");
		Objects.requireNonNull(targetId, "targetId");
		Objects.requireNonNull(now, "now");

		AuditLog log = new AuditLog();
		log.action = action.name();
		log.targetType = action.targetType().name();
		log.targetId = targetId;
		log.userId = userId;
		log.businessId = businessId;
		log.requestId = requestId;
		log.createdAt = now;
		return log;
	}

	public String action() {
		return action;
	}

	public String targetType() {
		return targetType;
	}

	public String targetId() {
		return targetId;
	}

	public Long userId() {
		return userId;
	}

	public Long businessId() {
		return businessId;
	}

	public String requestId() {
		return requestId;
	}

	public Instant createdAt() {
		return createdAt;
	}
}
