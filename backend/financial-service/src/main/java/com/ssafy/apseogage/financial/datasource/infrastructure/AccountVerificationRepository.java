package com.ssafy.apseogage.financial.datasource.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * {@code account_verification} 발급·조회·상태 전이.
 *
 * <h2>INSERT 만 엔티티로, 나머지는 전부 조건부 UPDATE</h2>
 * 읽고 나서 쓰면 그 사이가 비어 있다. 같은 검증에 동시 요청 2건이 오면 둘 다
 * {@code attempt_count} 를 같은 값에서 +1 해서 <b>2회 시도가 1회로 기록</b>된다.
 * 조건을 UPDATE 의 WHERE 에 두면 DB 가 행을 잠그고 순서를 세우므로, 진 쪽은 {@code 0}
 * 을 받는다 — 그것을 오류 코드로 번역한다.
 *
 * <h2>DDL 제약에 기대지 않고 먼저 거른다</h2>
 * {@code account_verification_attempts_ck (attempt_count <= max_attempts)} 가 마지막
 * 방어선이지만, 제약 위반은 예외로 터져 {@code 500} 이 되기 쉽다. 그래서 증가 UPDATE 의
 * WHERE 에 {@code attempt_count < max_attempts} 를 두어 <b>상한에 닿으면 0행</b>이 되게
 * 하고, 그것을 {@code 429} 로 답한다. 제약은 그 뒤에 남는다.
 */
public interface AccountVerificationRepository extends Repository<AccountVerificationEntity, Long> {

	// ── 발급 ────────────────────────────────────────────────────

	/**
	 * DS-07 이 만드는 새 검증행.
	 *
	 * <p><b>제공자를 부르기 전에 커밋한다</b> — 순서를 뒤집으면 1원이 나간 뒤 프로세스가
	 * 죽었을 때 그 사실을 아는 행이 없다. 근거는 {@link AccountVerificationEntity#start}.
	 */
	AccountVerificationEntity save(AccountVerificationEntity verification);

	/**
	 * {@code openAccountAuth} 성공 후 제공자 참조값을 붙인다.
	 *
	 * <p>{@code PENDING} 이고 아직 참조값이 없을 때만 쓴다 — 재시도가 남의 값을 덮지
	 * 않게 한다. 실패해도(0행) 요청 자체는 성공이다. 참조값은 감사용이고 검증 흐름이
	 * 그 값에 의존하지 않기 때문이다.
	 *
	 * <p>내부 PK 를 알고 있어도 {@code businessId} 를 함께 받는다. 방금 만든 행이라
	 * 남의 것일 리 없지만, 그 "리 없다" 가 호출부의 사정이라 시그니처로 보이지 않는다.
	 * 조건을 여기 박아 두면 나중에 이 메서드를 다른 곳에서 쓸 때도 새지 않는다
	 * ({@code RepositoryIsolationRulesTest} 가 강제한다).
	 */
	@Modifying
	@Query("""
			UPDATE AccountVerificationEntity v
			   SET v.providerReference = :providerReference,
			       v.updatedAt = :now
			 WHERE v.accountVerificationId = :id
			   AND v.businessId = :businessId
			   AND v.verificationStatus = 'PENDING'
			   AND v.providerReference IS NULL
			""")
	int recordProviderReference(@Param("businessId") long businessId,
			@Param("id") Long id,
			@Param("providerReference") String providerReference,
			@Param("now") Instant now);

	/**
	 * 제공자 호출이 실패했다 — 시작하지 못한 검증을 {@code FAILED} 로 닫는다.
	 *
	 * <p>닫지 않고 두면 {@link #findRestorable} 이 그 행을 복원 대상으로 잡아서,
	 * 사용자가 <b>오지 않을 1원 입금을 10분 동안 기다린다.</b>
	 *
	 * <p>{@code attempt_count} 는 건드리지 않는다. 사용자가 틀린 것이 아니다.
	 */
	@Modifying
	@Query("""
			UPDATE AccountVerificationEntity v
			   SET v.verificationStatus = 'FAILED',
			       v.failureReason = :reason,
			       v.updatedAt = :now
			 WHERE v.accountVerificationId = :id
			   AND v.businessId = :businessId
			   AND v.verificationStatus = 'PENDING'
			""")
	int markStartFailed(@Param("businessId") long businessId, @Param("id") Long id,
			@Param("reason") String reason, @Param("now") Instant now);

	// ── 복원 ────────────────────────────────────────────────────

	/**
	 * 같은 범위의 유효한 {@code PENDING} 검증 — DS-07 이 {@code 200} 으로 복원한다.
	 *
	 * <p>계약: "같은 사용자·사업장·provider·계좌에 만료되지 않은 {@code PENDING} 요청이
	 * 있으면 새 1원 인증을 만들지 않고 기존 리소스를 {@code 200} 으로 반환한다."
	 * <b>타 사용자 요청의 존재는 반환하지 않는다</b> — 그래서 {@code requestedByUserId} 가
	 * 조건에 들어간다.
	 *
	 * <h2>{@code providerReference IS NULL} 인 행도 복원 대상이다</h2>
	 * 참조값이 없는 {@code PENDING} 은 두 가지를 뜻한다 — 제공자를 부르기 직전에 죽었거나
	 * (1원 안 나감), 부르는 도중에 죽었거나(1원 나갔는데 기록 못 함). <b>둘을 구분할
	 * 수단이 없다.</b>
	 *
	 * <p>복원하면 전자일 때 사용자가 오지 않을 입금을 최대 10분 기다린다.
	 * 복원하지 않으면 후자일 때 1원이 한 건 더 나가고 <b>되돌릴 수 없다.</b>
	 * 손해가 비대칭이라 복원하는 쪽을 고른다.
	 *
	 * <p>여러 건이 잡히면 <b>가장 최근 것</b>을 쓴다. 정상 흐름에서는 Redis 락과 이 복원
	 * 경로가 함께 1건으로 묶지만, 락 TTL 경계에서 2건이 생길 수 있다. 그때 오래된 쪽을
	 * 주면 사용자가 방금 받은 1원이 아니라 이전 1원의 코드를 넣게 된다.
	 */
	default Optional<AccountVerificationEntity> findRestorable(long businessId, long requestedByUserId,
			String provider, String accountIdentityHash, Instant now) {

		return findPendingCandidates(businessId, requestedByUserId, provider, accountIdentityHash, now)
				.stream()
				.findFirst();
	}

	/** {@link #findRestorable} 전용. 직접 부르지 않는다 — 정렬·다건 처리를 그쪽에 모아 둔다. */
	@Query("""
			SELECT v FROM AccountVerificationEntity v
			 WHERE v.businessId = :businessId
			   AND v.requestedByUserId = :requestedByUserId
			   AND v.provider = :provider
			   AND v.accountIdentityHash = :accountIdentityHash
			   AND v.verificationStatus = 'PENDING'
			   AND v.expiresAt > :now
			 ORDER BY v.requestedAt DESC
			""")
	List<AccountVerificationEntity> findPendingCandidates(
			@Param("businessId") long businessId,
			@Param("requestedByUserId") long requestedByUserId,
			@Param("provider") String provider,
			@Param("accountIdentityHash") String accountIdentityHash,
			@Param("now") Instant now);

	// ── 판정에 쓸 조회 ──────────────────────────────────────────

	/**
	 * 판정에 쓸 검증행. <b>{@code businessId} 와 {@code userId} 를 둘 다 조건에 넣는다.</b>
	 *
	 * <p>{@code ds.md} DS-04·DS-08 은 "검증 ID 에 묶인 계좌·사업장·사용자가 현재 요청과
	 * 모두 같은지" 를 요구한다. 사용자 비교를 쿼리 밖에서 하면 그 비교를 빠뜨린 호출이
	 * 남의 검증을 쓴다 — 조건을 여기 박아 두면 빠뜨릴 수 없다.
	 *
	 * <p>비어 있으면 {@code 404} 다. {@code 403} 을 쓰지 않는다 — 그 ID 가 실재한다는
	 * 사실이 새어 나간다 (규약 §2).
	 */
	Optional<AccountVerificationEntity> findByBusinessIdAndRequestedByUserIdAndPublicId(
			long businessId, long requestedByUserId, String publicId);

	/**
	 * 이 계좌가 이미 어떤 소스에 연결돼 있는가 — DS-02 의 중복 판정.
	 *
	 * <p>계좌번호 원문이 아니라 {@code account_identity_hash} 로 본다 (NFR-008).
	 * {@code data_source_id IS NOT NULL} 이 "연결에 쓰였다" 는 뜻이다.
	 *
	 * <p>{@code DISCONNECTED} 소스도 걸린다 (D-9). 해제한 계좌를 DS-02 로 다시 연결하면
	 * 같은 계좌의 거래가 두 {@code data_source} 로 갈라져 이중 집계되므로,
	 * 되살리는 경로는 DS-04 하나로 둔다.
	 *
	 * <p><b>DS-06 의 {@code connected} 판정도 이 메서드를 쓴다</b> (BE-004 Q2).
	 * 두 API 가 다른 근거를 보면 같은 계좌를 두고 서로 다른 답을 한다.
	 */
	boolean existsByBusinessIdAndAccountIdentityHashAndDataSourceIdIsNotNull(
			long businessId, String accountIdentityHash);

	/** 사업장에 연결된 계좌 fingerprint 전부 — DS-06 이 목록에 {@code connected} 를 표시한다. */
	@Query("""
			SELECT DISTINCT v.accountIdentityHash FROM AccountVerificationEntity v
			 WHERE v.businessId = :businessId
			   AND v.dataSourceId IS NOT NULL
			""")
	List<String> findConnectedAccountIdentityHashes(@Param("businessId") long businessId);

	/**
	 * 이 소스가 소비한 검증행 — DS-04 의 "같은 계좌인가" 판정 기준.
	 *
	 * <p>소비는 소스당 한 번이므로 실제로 0..1행이다. {@code findFirst} 로 두는 것은
	 * 재연결이 반복되면 같은 소스에 여러 검증행이 붙기 때문이다. 계좌 fingerprint 는
	 * 그 행들 사이에서 같아야 하므로 어느 것을 봐도 결과가 같다.
	 */
	Optional<AccountVerificationEntity> findFirstByBusinessIdAndDataSourceId(
			long businessId, Long dataSourceId);

	// ── DS-08 상태 전이 ─────────────────────────────────────────

	/**
	 * 검증 시도 1회를 <b>기록</b>한다. 성공하면 1, 상한에 닿았거나 만료됐으면 0.
	 *
	 * <h2>이 UPDATE 는 제공자를 부르기 전에 커밋돼야 한다</h2>
	 * OI-017 이 "조용히 새기 쉽다" 고 지목한 곳이다. 인증 실패를 예외로 던져 트랜잭션을
	 * 되돌리면 <b>{@code attempt_count} 증가도 함께 사라져서 틀린 코드를 무한히 시도할 수
	 * 있다.</b> 그래서 호출부는 이 메서드를 {@code REQUIRES_NEW} 경계에서 부르고,
	 * 커밋된 뒤에 제공자를 호출한다.
	 *
	 * <p>{@code attempt_count < max_attempts} 가 WHERE 에 있으므로 증가 결과는 최대
	 * {@code max_attempts} 다 — DDL 의 {@code attempts_ck} 를 절대 넘지 않는다.
	 * 넘는 순간 제약 위반 예외가 {@code 500} 이 되므로, 그 경로를 만들지 않는다.
	 */
	@Modifying
	@Query("""
			UPDATE AccountVerificationEntity v
			   SET v.attemptCount = v.attemptCount + 1,
			       v.updatedAt = :now
			 WHERE v.businessId = :businessId
			   AND v.requestedByUserId = :requestedByUserId
			   AND v.publicId = :publicId
			   AND v.verificationStatus = 'PENDING'
			   AND v.attemptCount < v.maxAttempts
			   AND v.expiresAt > :now
			""")
	int recordAttempt(@Param("businessId") long businessId,
			@Param("requestedByUserId") long requestedByUserId,
			@Param("publicId") String publicId,
			@Param("now") Instant now);

	/**
	 * 검증 성공 — {@code VERIFIED} 로 전이하고 <b>만료를 연결 완료 시한으로 다시 쓴다.</b>
	 *
	 * <p>{@code expiresAt} 이 두 뜻을 겸하는 이유는 {@code VerificationPolicy} 에 있다.
	 * 여기서 다시 쓰지 않으면 DS-08 응답의 {@code usableUntil} 이 코드 입력 시한이 되어,
	 * 사용자가 인증을 마치자마자 DS-02 연결이 만료로 거절된다.
	 *
	 * @param connectionDeadline {@code VerificationPolicy.connectionDeadline(verifiedAt)}
	 */
	@Modifying
	@Query("""
			UPDATE AccountVerificationEntity v
			   SET v.verificationStatus = 'VERIFIED',
			       v.verifiedAt = :verifiedAt,
			       v.expiresAt = :connectionDeadline,
			       v.failureReason = NULL,
			       v.updatedAt = :verifiedAt
			 WHERE v.businessId = :businessId
			   AND v.requestedByUserId = :requestedByUserId
			   AND v.publicId = :publicId
			   AND v.verificationStatus = 'PENDING'
			""")
	int markVerified(@Param("businessId") long businessId,
			@Param("requestedByUserId") long requestedByUserId,
			@Param("publicId") String publicId,
			@Param("verifiedAt") Instant verifiedAt,
			@Param("connectionDeadline") Instant connectionDeadline);

	/**
	 * 시도 상한을 다 썼다 — {@code FAILED} 로 닫는다.
	 *
	 * <p>{@code attempt_count >= max_attempts} 일 때만 닫는다. 조건 없이 닫으면 아직 시도가
	 * 남은 검증을 실수로 잠글 수 있다.
	 */
	@Modifying
	@Query("""
			UPDATE AccountVerificationEntity v
			   SET v.verificationStatus = 'FAILED',
			       v.failureReason = :reason,
			       v.updatedAt = :now
			 WHERE v.businessId = :businessId
			   AND v.requestedByUserId = :requestedByUserId
			   AND v.publicId = :publicId
			   AND v.verificationStatus = 'PENDING'
			   AND v.attemptCount >= v.maxAttempts
			""")
	int markAttemptsExhausted(@Param("businessId") long businessId,
			@Param("requestedByUserId") long requestedByUserId,
			@Param("publicId") String publicId,
			@Param("reason") String reason,
			@Param("now") Instant now);

	/**
	 * 시한이 지난 {@code PENDING} 을 {@code EXPIRED} 로 닫는다.
	 *
	 * <p>닫아 두지 않으면 {@link #findRestorable} 이 지난 행을 계속 후보로 본다.
	 * 별도 스윕 없이 <b>그 검증을 다시 만졌을 때</b> 닫는다 — 배치를 하나 더 만들 만큼
	 * 급한 일이 아니고, 만료 판정 자체는 {@code expiresAt} 비교로 이미 정확하다.
	 */
	@Modifying
	@Query("""
			UPDATE AccountVerificationEntity v
			   SET v.verificationStatus = 'EXPIRED',
			       v.updatedAt = :now
			 WHERE v.businessId = :businessId
			   AND v.publicId = :publicId
			   AND v.verificationStatus = 'PENDING'
			   AND v.expiresAt <= :now
			""")
	int markExpired(@Param("businessId") long businessId,
			@Param("publicId") String publicId,
			@Param("now") Instant now);

	/**
	 * 검증을 <b>한 번만</b> 소비한다. 성공하면 1, 이미 쓰였거나 만료됐으면 0 을 돌려준다.
	 *
	 * <h2>왜 조회 후 setter 가 아니라 조건부 UPDATE 인가</h2>
	 * 읽고 나서 쓰면 그 사이에 다른 트랜잭션이 같은 행을 소비할 수 있다. 같은 검증 ID 로
	 * 동시 요청 2건이 들어오면 <b>둘 다 성공해 DataSource 가 2개</b> 생긴다.
	 * 조건을 UPDATE 의 WHERE 에 두면 DB 가 한 행을 잠그고 순서를 세우므로,
	 * 진 쪽은 {@code 0} 을 받는다 — 그것을 {@code 409} 로 번역한다.
	 *
	 * <p>{@code DDL} 의 {@code account_verification_consumption_ck} 도 같은 불변조건을
	 * 강제하지만 <b>그것에 기대지 않는다.</b> 제약 위반은 예외로 터져 나오고, 예외는
	 * {@code 500} 이 되기 쉽다. 우리가 먼저 걸러 {@code 409} 로 답하고, 제약은 마지막
	 * 방어선으로 남긴다.
	 *
	 * <p>WHERE 절이 제약과 정확히 같은 조건을 갖는다 — {@code verifiedAt IS NOT NULL} 이
	 * 빠지면 UPDATE 가 제약을 건드려 예외가 된다.
	 *
	 * @param dataSourceId 이 검증을 소비한 소스. 제약이 NOT NULL 을 요구한다
	 * @param now 소비 시각. {@code expiresAt} 비교 기준도 이 값이다 — 시계를 두 번 읽지 않는다
	 */
	@Modifying
	@Query("""
			UPDATE AccountVerificationEntity v
			   SET v.usedAt = :now,
			       v.dataSourceId = :dataSourceId,
			       v.updatedAt = :now
			 WHERE v.businessId = :businessId
			   AND v.requestedByUserId = :requestedByUserId
			   AND v.publicId = :publicId
			   AND v.verificationStatus = 'VERIFIED'
			   AND v.verifiedAt IS NOT NULL
			   AND v.usedAt IS NULL
			   AND v.expiresAt > :now
			""")
	int consume(@Param("businessId") long businessId,
			@Param("requestedByUserId") long requestedByUserId,
			@Param("publicId") String publicId,
			@Param("dataSourceId") Long dataSourceId,
			@Param("now") Instant now);

	// ── 사업장 단위 상한 집계 (OI-017) ──────────────────────────

	/**
	 * 창 안에서 시작한 소유 확인 수.
	 *
	 * <p>상태를 가리지 않는다 — 시작했다는 것 자체가 <b>1원 입금을 만들었다</b>는 뜻이고,
	 * 그 뒤 실패했든 성공했든 계좌에 남은 거래는 사라지지 않는다.
	 *
	 * <p>{@code V2} 의 {@code account_verification_quota_idx (business_id, requested_at)}
	 * 를 탄다. 인덱스가 없으면 이 쿼리가 매 DS-07·DS-08 요청마다 full scan 이 된다.
	 */
	@Query("""
			SELECT count(v) FROM AccountVerificationEntity v
			 WHERE v.businessId = :businessId
			   AND v.requestedAt > :windowStart
			""")
	long countStartsSince(@Param("businessId") long businessId, @Param("windowStart") Instant windowStart);

	/**
	 * 창 안의 <b>실패 시도 합계</b> — 행 수가 아니라 {@code attempt_count} 의 합이다.
	 *
	 * <p>행 수를 세면 계좌를 바꿔가며 한 번씩 시도하는 것과 한 계좌에 다섯 번 시도하는
	 * 것이 같은 값이 된다. 우리가 막으려는 것은 <b>총 시도 횟수</b>이므로 합을 센다.
	 *
	 * <p>제공자 장애로 시작만 실패한 행은 {@code attempt_count = 0} 이라 이 합에
	 * 들어오지 않는다. 사용자가 틀린 것이 아닌 실패로 사용자를 잠그지 않는다.
	 *
	 * <p>{@link #countStartsSince} 와 같은 WHERE 라 같은 인덱스를 탄다. 한 쿼리로 합치지
	 * 않은 것은 native projection 의 별칭 매핑이 환경에 따라 갈려서다 — 왕복 한 번을
	 * 아끼자고 조용히 틀릴 수 있는 코드를 두지 않는다.
	 */
	@Query("""
			SELECT coalesce(sum(v.attemptCount), 0) FROM AccountVerificationEntity v
			 WHERE v.businessId = :businessId
			   AND v.requestedAt > :windowStart
			""")
	long sumAttemptsSince(@Param("businessId") long businessId, @Param("windowStart") Instant windowStart);
}
