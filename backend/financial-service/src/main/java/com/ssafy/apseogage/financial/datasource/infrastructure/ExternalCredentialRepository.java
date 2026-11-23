package com.ssafy.apseogage.financial.datasource.infrastructure;

import java.time.Instant;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** {@code external_credential} — DS-05 의 자격증명 폐기 기록. */
public interface ExternalCredentialRepository extends Repository<ExternalCredentialEntity, Long> {

	/**
	 * 소스에 딸린 살아 있는 자격증명을 폐기한다. 폐기한 건수를 돌려준다.
	 *
	 * <p>DS-05 응답의 {@code credentialRevoked} 는 이 결과 위에 서 있다.
	 * "폐기했다" 고 답하려면 실제로 무언가를 폐기했거나, 애초에 폐기할 것이 없었어야 한다.
	 *
	 * <p>계좌 소스는 여기 행이 없다 — OI-005 Q1 이 D 로 확정돼 저장하는 자격증명이 없다.
	 * 그 경우 0 이 돌아오고, 캐시 삭제가 폐기에 해당한다.
	 *
	 * <p>이미 {@code REVOKED} 인 행은 건드리지 않는다. {@code revoked_at} 을 덮어쓰면
	 * 최초 폐기 시각을 잃는다 — DS-05 는 멱등해야 하고, 멱등은 "같은 결과" 이지
	 * "같은 일을 다시 함" 이 아니다.
	 */
	@Modifying
	@Query("""
			UPDATE ExternalCredentialEntity c
			   SET c.status = 'REVOKED',
			       c.revokedAt = :now,
			       c.updatedAt = :now
			 WHERE c.businessId = :businessId
			   AND c.dataSourceId = :dataSourceId
			   AND c.status <> 'REVOKED'
			""")
	int revokeByDataSource(@Param("businessId") long businessId,
			@Param("dataSourceId") long dataSourceId,
			@Param("now") Instant now);

	long countByBusinessIdAndDataSourceId(long businessId, long dataSourceId);
}
