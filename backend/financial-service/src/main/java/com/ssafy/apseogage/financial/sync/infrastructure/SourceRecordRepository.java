package com.ssafy.apseogage.financial.sync.infrastructure;

import java.util.Optional;
import org.springframework.data.repository.Repository;

/**
 * {@code source_record} 적재.
 *
 * <h2>"조회해서 없으면 INSERT" 를 쓰지 않는다</h2>
 * 같은 거래가 두 Job 에서 동시에 들어오면 두 조회가 모두 "없음" 을 보고 두 INSERT 가 뜬다.
 * 조회는 경합의 심판이 못 된다 — <b>유니크 제약이 심판이고, 충돌을 받은 쪽이 중복으로 센다.</b>
 *
 * <pre>
 * try {
 *     repository.saveAndFlush(record);   // createdCount++
 * } catch (DataIntegrityViolationException duplicate) {
 *     // duplicateCount++ — 정상 경로다. 예외가 아니라 판정 결과다
 * }
 * </pre>
 *
 * <p>{@code saveAndFlush} 인 이유는 {@code save} 만 부르면 INSERT 가 트랜잭션 끝까지 미뤄져
 * <b>어느 거래에서 충돌이 났는지 모른 채</b> commit 시점에 한꺼번에 터지기 때문이다.
 * 그러면 건수 집계가 불가능하고, 배치 전체가 하나의 중복 때문에 죽는다.
 *
 * <p>충돌을 잡은 트랜잭션은 abort 상태라 그 안에서 다른 쿼리를 실행할 수 없다.
 * 거래 1건의 적재를 <b>각각 독립 트랜잭션</b>으로 두는 것이 이 방식의 전제이며,
 * 그 경계는 application 이 건다.
 *
 * <h2>조회는 왜 남겨두는가</h2>
 * 중복 판정용이 아니다. 제공자가 <b>취소·정정</b>한 거래를 다시 내려보냈을 때
 * (sync.md §3.1 "기존 행의 상태·정정 값 갱신") 기존 행을 찾아야 한다.
 * 그 갱신은 새 행을 만들지 않으므로 중복 집계에도 잡히지 않는다.
 */
public interface SourceRecordRepository extends Repository<SourceRecordEntity, Long> {

	/** 원본 1건 적재. 유니크 충돌은 예외가 아니라 "중복" 판정이다 (클래스 javadoc). */
	SourceRecordEntity saveAndFlush(SourceRecordEntity record);

	/**
	 * 제공자 식별자로 기존 원본을 찾는다 — {@code source_record_external_record_uq} 와 같은 범위다.
	 *
	 * <p>조회 범위가 제약과 어긋나면 "조회에서는 못 찾았는데 INSERT 에서 충돌" 이 나고,
	 * 그것을 경합으로 해석할 근거가 사라진다.
	 *
	 * <p>{@code businessId} 를 조건에 넣어 사업장 격리를 DB 까지 가져간다 (NFR-007).
	 * {@code data_source_id} 가 이미 사업장을 함의하지만, 격리는 조회 시점에 명시적으로
	 * 강제하는 편이 낫다 — 빠뜨린 호출이 조용히 남의 데이터를 보는 경로를 남기지 않는다.
	 */
	Optional<SourceRecordEntity> findByBusinessIdAndDataSourceIdAndExternalRecordId(
			long businessId, long dataSourceId, String externalRecordId);

	/** 제공자 식별자가 없는 원본(파일 Import 등)의 같은 용도 조회. */
	Optional<SourceRecordEntity> findByBusinessIdAndDataSourceIdAndSourceFingerprint(
			long businessId, long dataSourceId, String sourceFingerprint);
}
