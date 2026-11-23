package com.ssafy.apseogage.financial.datasource.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * {@code financial.external_credential} 한 행 — 자격증명 <b>참조와 수명주기 이력</b>.
 *
 * <h2>여기에 값이 들어 있지 않다</h2>
 * {@code credential_ref} 는 컬럼 주석이 못박듯 "자격증명 저장소 참조 키" 다.
 * Refresh Token·API Key 원문은 DB 에 저장하지 않는다 (NFR-008).
 *
 * <h2>계좌 경로는 이 행을 만들지 않는다</h2>
 * OI-005 Q1 이 D(저장하지 않고 Redis 캐시 + 계정 API 재획득)로 확정됐다. SSAFY
 * {@code userKey} 는 파생 가능한 값이라 {@code issued_at}·{@code expires_at}·
 * {@code revoked_at} 에 채울 것이 없다. 빈 수명주기 이력만 쌓는 행을 만들지 않는다.
 *
 * <p>그래서 BE-003 에서 이 엔티티가 실제로 쓰이는 곳은 <b>DS-05 하나</b>다 —
 * 대출 소스를 해제할 때 {@code status=REVOKED}·{@code revoked_at} 을 남기고, 그것이
 * 응답의 {@code credentialRevoked} 를 진실로 만든다. 대출 자격증명을 <b>어디에</b> 둘지
 * (OI-005 Q2)는 BE-006 이 정한다 — 그 결정과 무관하게 폐기 기록은 여기 남는다.
 */
@Entity
@Table(name = "external_credential")
public class ExternalCredentialEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "external_credential_id", nullable = false)
	private Long externalCredentialId;

	@Column(name = "business_id", nullable = false)
	private long businessId;

	/** 사용자 동의로 발급된 자격증명이면 채운다. 사업장 단위면 null 이다 (OI-018). */
	@Column(name = "user_id")
	private Long userId;

	@Column(name = "data_source_id")
	private Long dataSourceId;

	@Column(name = "provider", nullable = false, length = 50)
	private String provider;

	/** {@code OAUTH_REFRESH_TOKEN / API_KEY / CONNECTION_INFO}. */
	@Column(name = "credential_type", nullable = false, length = 30)
	private String credentialType;

	/** 참조 키만. 원문이 아니다. */
	@Column(name = "credential_ref", nullable = false, length = 255)
	private String credentialRef;

	@Column(name = "scope", length = 500)
	private String scope;

	/** {@code ACTIVE / EXPIRED / REVOKED}. */
	@Column(name = "status", nullable = false, length = 20)
	private String status;

	@Column(name = "issued_at")
	private Instant issuedAt;

	@Column(name = "expires_at")
	private Instant expiresAt;

	@Column(name = "last_refreshed_at")
	private Instant lastRefreshedAt;

	@Column(name = "revoked_at")
	private Instant revokedAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected ExternalCredentialEntity() {
	}

	public Long externalCredentialId() {
		return externalCredentialId;
	}

	public long businessId() {
		return businessId;
	}

	public Long dataSourceId() {
		return dataSourceId;
	}

	public String provider() {
		return provider;
	}

	public String credentialType() {
		return credentialType;
	}

	public String status() {
		return status;
	}

	public Instant revokedAt() {
		return revokedAt;
	}
}
