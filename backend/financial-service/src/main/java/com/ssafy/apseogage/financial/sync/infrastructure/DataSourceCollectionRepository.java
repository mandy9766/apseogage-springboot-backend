package com.ssafy.apseogage.financial.sync.infrastructure;

import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceEntity;
import java.time.Instant;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * 수집 결과를 {@code data_source} 에 반영한다. <b>워커 전용이다.</b>
 *
 * <h2>왜 {@code DataSourceRepository} 에 얹지 않았는가</h2>
 * <ol>
 *   <li>BE-003 이 그 인터페이스를 DS-01~08 의 <b>사용자 요청 경로</b>로 선언했다.
 *       거기에 백그라운드 갱신을 얹으면 {@code SyncJobRepository} 의 "쓰지 않는다" 를
 *       지워야 했던 것과 같은 일이 반복된다</li>
 *   <li>DS-02·04·05 의 쓰기는 사용자 요청에 대응하는 상태 전이라 실패하면 그 요청이 실패한다.
 *       워커의 쓰기는 백그라운드라 <b>경합 조건과 실패 처리가 다르다</b> —
 *       여기서는 갱신 0 이 정상이고 예외가 아니다</li>
 *   <li>OI-024 의 "불완전하면 {@code collection_end_at} 을 전진시키지 않는다" 가
 *       코드 규율이 아니라 <b>SQL 자체</b>로 들어가야 한다</li>
 * </ol>
 *
 * <h2>OI-024 를 SQL 로 강제하는 방법</h2>
 * {@code boolean complete} 를 받아 WHERE 에서 검사하지 않는다. 그러면 잘못된 값을 넘기는
 * 순간 규칙이 뚫리고, 그건 여전히 코드 규율이다.
 *
 * <p>대신 <b>메서드를 둘로 나눴다.</b>
 * {@link #recordPartialCollection}의 SET 절에는 {@code collectionEndAt} 이 <b>아예 없다.</b>
 * 없는 것은 잘못 쓸 수 없다 — 파라미터 검사보다 강하다.
 *
 * <h2>WHERE 가 실제로 막는 것</h2>
 * <ul>
 *   <li><b>수집 지점 후퇴</b> — {@code collectionEndAt IS NULL OR collectionEndAt < :collectedTo}.
 *       늦게 끝난 옛 Job 이 워터마크를 뒤로 당기면 그 사이 구간을 다시는 안 가져온다</li>
 *   <li><b>해제된 소스 되살리기</b> — {@code connectionStatus <> 'DISCONNECTED'}.
 *       {@code ConnectionStatus} 전이표에서 {@code DISCONNECTED} 행은 SYNC 사건 칸이 전부 비어 있다.
 *       사용자가 DS-05 로 끊었는데 진행 중이던 수집이 {@code CONNECTED} 로 되돌리면 안 된다</li>
 *   <li><b>남의 사업장</b> — {@code businessId} 를 조건에 넣어 격리를 DB 까지 가져간다 (NFR-007)</li>
 * </ul>
 *
 * <p>전이표({@code ConnectionStatus} javadoc)와 대조한 결과 나머지 전이는 그대로 맞는다 —
 * {@code CONNECTING}·{@code CONNECTED}·{@code PARTIAL}·{@code FAILED} 넷은 모두
 * SYNC성공 → {@code CONNECTED}, SYNC부분 → {@code PARTIAL}, 실패 → {@code FAILED} 다.
 * 그래서 출발 상태를 따로 제한하지 않고 {@code DISCONNECTED} 만 뺀다.
 */
public interface DataSourceCollectionRepository extends Repository<DataSourceEntity, Long> {

	/** {@code ConnectionStatus} 와 같은 값. JPQL 은 enum 을 모르는 String 컬럼이라 리터럴을 쓴다. */
	String CONNECTED = "CONNECTED";

	String PARTIAL = "PARTIAL";

	String FAILED = "FAILED";

	String DISCONNECTED = "DISCONNECTED";

	/**
	 * 완전한 수집 — 수집 지점을 전진시킨다.
	 *
	 * <p>{@code collectionStartAt} 은 <b>더 이른 값일 때만</b> 당긴다. 최초 수집이 36개월을
	 * 확보한 뒤 증분이 최근 구간만 가져왔다고 해서 시작점이 뒤로 밀리면,
	 * DS-01 의 {@code collectedFrom} 이 갑자기 좁아지고 {@code collectionGaps[PROVIDER_LIMIT]} 가
	 * 없던 부족 기간을 만들어낸다.
	 *
	 * @return 1 이면 반영됨. <b>0 은 정상이다</b> — 이미 더 앞선 지점이 기록됐거나
	 *     소스가 {@code DISCONNECTED} 다. 호출자는 로그만 남기고 Job 을 실패시키지 않는다
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE DataSourceEntity d
			   SET d.collectionStartAt = CASE
			           WHEN d.collectionStartAt IS NULL OR d.collectionStartAt > :collectedFrom
			           THEN :collectedFrom ELSE d.collectionStartAt END,
			       d.collectionEndAt = :collectedTo,
			       d.lastSuccessAt = :now,
			       d.connectionStatus = 'CONNECTED',
			       d.lastErrorCode = null,
			       d.lastErrorMessage = null,
			       d.updatedAt = :now
			 WHERE d.dataSourceId = :dataSourceId
			   AND d.businessId = :businessId
			   AND d.connectionStatus <> 'DISCONNECTED'
			   AND (d.collectionEndAt IS NULL OR d.collectionEndAt < :collectedTo)
			""")
	int recordCompleteCollection(@Param("businessId") long businessId,
			@Param("dataSourceId") long dataSourceId, @Param("collectedFrom") Instant collectedFrom,
			@Param("collectedTo") Instant collectedTo, @Param("now") Instant now);

	/**
	 * 불완전한 수집 — <b>{@code collection_end_at} 을 건드리지 않는다</b> (OI-024).
	 *
	 * <p>SET 절에 그 컬럼이 없다. 전진시키면 다음 증분이 빠진 구간을 건너뛰고,
	 * 그 거래를 다시 가져올 기회가 사라진다.
	 *
	 * <p>{@code lastSuccessAt} 은 갱신한다 — 수집은 실제로 돌았고 일부는 받았다.
	 * 이 값이 멈춰 있으면 화면이 "며칠째 수집이 안 된다" 로 읽는다.
	 *
	 * <p>{@code collectionStartAt} 은 더 이른 값일 때만 당긴다. 받은 만큼은 확보한 것이므로
	 * 시작점을 앞으로 넓히는 것은 사실과 맞다. 끝점만 못 미는 것이다.
	 *
	 * <p>덜 받았다는 사실 자체는 {@code sync_job.stage_progress} 에 남는다.
	 * 어느 구간이 비었는지는 <b>기록하지 않는다</b> — 제공자 API 에 페이징이 없어
	 * 잘린 위치를 특정할 수 없고, 없는 구간을 지어내지 않는다 (BR-045).
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE DataSourceEntity d
			   SET d.collectionStartAt = CASE
			           WHEN d.collectionStartAt IS NULL OR d.collectionStartAt > :collectedFrom
			           THEN :collectedFrom ELSE d.collectionStartAt END,
			       d.lastSuccessAt = :now,
			       d.connectionStatus = 'PARTIAL',
			       d.lastErrorCode = null,
			       d.lastErrorMessage = null,
			       d.updatedAt = :now
			 WHERE d.dataSourceId = :dataSourceId
			   AND d.businessId = :businessId
			   AND d.connectionStatus <> 'DISCONNECTED'
			""")
	int recordPartialCollection(@Param("businessId") long businessId,
			@Param("dataSourceId") long dataSourceId, @Param("collectedFrom") Instant collectedFrom,
			@Param("now") Instant now);

	/**
	 * 시드 기간 한계 수집 — 검증된 시드 기간을 수집 구간으로 기록한다 (Spec 2026-09-25-demo-rehearsal-fixes §1).
	 *
	 * <p>{@link #recordPartialCollection} 직후 같은 트랜잭션에서, {@code SeedSourceEvidenceCollector} 가
	 * 시드 전체를 행 단위로 확인한 경우에만 부른다. 상태는 {@code PARTIAL} 그대로 둔다 — 36개월을 다 받은 것은 아니다.
	 *
	 * <p>시작점은 <b>그대로 덮는다.</b> 바로 앞의 부분 수집이 요청 시작(36개월 전)으로 당겨 놓았는데,
	 * 시드에는 그 앞 자료가 없다. 끝점은 후퇴하지 않는다.
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE DataSourceEntity d
			   SET d.collectionStartAt = :collectedFrom,
			       d.collectionEndAt = CASE
			           WHEN d.collectionEndAt IS NULL OR d.collectionEndAt < :collectedTo
			           THEN :collectedTo ELSE d.collectionEndAt END,
			       d.updatedAt = :now
			 WHERE d.dataSourceId = :dataSourceId
			   AND d.businessId = :businessId
			   AND d.connectionStatus = 'PARTIAL'
			""")
	int recordVerifiedSeedWindow(@Param("businessId") long businessId,
			@Param("dataSourceId") long dataSourceId, @Param("collectedFrom") Instant collectedFrom,
			@Param("collectedTo") Instant collectedTo, @Param("now") Instant now);

	/**
	 * 수집할 계좌가 없었다 — <b>수집 지점을 둘 다 건드리지 않는다.</b>
	 *
	 * <p>제공자에게 물었고 정상적으로 "계좌 없음" 을 받은 경우다. 연결은 멀쩡하므로
	 * {@code CONNECTED} 로 두고 {@code lastSuccessAt} 을 갱신한다 — 전이표에서
	 * "SYNC성공 → CONNECTED" 이고, 목록을 받아온 것 자체는 성공이다.
	 *
	 * <p><b>{@link #recordCompleteCollection} 을 쓰면 안 된다.</b> 그쪽은 36개월 구간을
	 * 전진시키는데, 물어본 계좌가 없으면 확보한 구간도 없다. 없는 것을 확보로 바꾸면
	 * DS-01 이 "36개월 전부 확보, 거래 0건" 으로 읽는다 (BR-045).
	 *
	 * <p>{@code lastSuccessAt} 을 갱신하는 이유는 {@link #recordPartialCollection} 과 같다 —
	 * 이 값이 멈춰 있으면 화면이 "며칠째 수집이 안 된다" 로 읽는다. 수집은 실제로 돌았다.
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE DataSourceEntity d
			   SET d.lastSuccessAt = :now,
			       d.connectionStatus = 'CONNECTED',
			       d.lastErrorCode = null,
			       d.lastErrorMessage = null,
			       d.updatedAt = :now
			 WHERE d.dataSourceId = :dataSourceId
			   AND d.businessId = :businessId
			   AND d.connectionStatus <> 'DISCONNECTED'
			""")
	int recordEmptyCollection(@Param("businessId") long businessId,
			@Param("dataSourceId") long dataSourceId, @Param("now") Instant now);

	/**
	 * 수집 실패 — 상태와 오류만 남긴다. 수집 지점은 둘 다 그대로다.
	 *
	 * <p>{@code errorMessage} 에 제공자 응답 원문을 그대로 넣지 않는다. 계좌번호·Token 이
	 * 섞여 들어올 수 있고, 이 값은 DS-01 의 {@code error} 를 통해 화면까지 나간다.
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE DataSourceEntity d
			   SET d.connectionStatus = 'FAILED',
			       d.lastErrorCode = :errorCode,
			       d.lastErrorMessage = :errorMessage,
			       d.updatedAt = :now
			 WHERE d.dataSourceId = :dataSourceId
			   AND d.businessId = :businessId
			   AND d.connectionStatus <> 'DISCONNECTED'
			""")
	int recordFailedCollection(@Param("businessId") long businessId,
			@Param("dataSourceId") long dataSourceId, @Param("errorCode") String errorCode,
			@Param("errorMessage") String errorMessage, @Param("now") Instant now);

	/**
	 * 부채 수집 성공 — <b>수집 지점을 시점으로 전진시킨다</b> (BE-006 · FR-DATA-020).
	 *
	 * <h2>왜 {@link #recordCompleteCollection} 을 쓸 수 없는가</h2>
	 * 그쪽은 {@code collectedTo} 에 {@code sync_job.range_end_at} 을 받는데, 대출 Job 은
	 * 그 값이 <b>NULL</b> 이다 — 대출은 구간 조회가 아니라 시점 조회라 물어본 구간이 없고,
	 * 없는 구간을 지어내지 않는다 (BR-045). NULL 을 넘기면 {@code collectionEndAt < NULL} 이
	 * 참이 되지 않아 0행이 갱신되고, 통과하더라도 {@code SET collection_end_at = NULL} 은
	 * 전진이 아니라 지우기다.
	 *
	 * <h2>왜 {@link #recordEmptyCollection} 도 아닌가</h2>
	 * 그쪽은 수집 지점을 둘 다 건드리지 않는다. 그러면 {@code collection_end_at} 이 영영
	 * NULL 이라 {@code SyncJobIntake} 의 증분 필터
	 * ({@code syncType != INCREMENTAL || collectionEndAt != null})에서 대출 소스가 조용히
	 * 빠진다. 부채 잔액은 매달 상환으로 줄어드는 값이라 갱신 경로가 없으면 이 티켓의 값이
	 * 곧 낡는다.
	 *
	 * <h2>{@code collection_start_at} 은 건드리지 않는다</h2>
	 * 시작점은 "이 날부터의 자료를 확보했다" 는 뜻인데 대출에는 그런 구간이 없다.
	 * NULL 로 두면 DS-01 의 {@code collectionGaps[PROVIDER_LIMIT]} 도 만들어지지 않는다 —
	 * {@code CollectionGap.providerLimit} 이 {@code actualFrom == null} 에서 {@code null} 을
	 * 돌려준다. 없는 부족 기간을 그리지 않는다.
	 *
	 * <h2>0건도 이 경로다</h2>
	 * 제공자에게 물었고 "부채 없음" 을 받은 것은 수집 결과다. 거래가 0건인 계좌를
	 * {@code COMPLETE} 로 치는 것과 같다. 목록 조회 자체가 실패하면
	 * {@code IntegrationException} 이 나고 그건 {@link #recordFailedCollection} 이다.
	 *
	 * @param now 이 수집이 끝난 시각. {@code collection_end_at} 이 이 값으로 전진한다
	 * @return 1 이면 반영됨. <b>0 은 정상이다</b> — 더 최근 수집이 이미 기록됐거나
	 *     타 사업장이거나 연결이 끊겼다
	 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE DataSourceEntity d
			   SET d.collectionEndAt = :now,
			       d.lastSuccessAt = :now,
			       d.connectionStatus = 'CONNECTED',
			       d.lastErrorCode = null,
			       d.lastErrorMessage = null,
			       d.updatedAt = :now
			 WHERE d.dataSourceId = :dataSourceId
			   AND d.businessId = :businessId
			   AND d.connectionStatus <> 'DISCONNECTED'
			   AND (d.collectionEndAt IS NULL OR d.collectionEndAt < :now)
			""")
	int recordLoanCollection(@Param("businessId") long businessId,
			@Param("dataSourceId") long dataSourceId, @Param("now") Instant now);
}
