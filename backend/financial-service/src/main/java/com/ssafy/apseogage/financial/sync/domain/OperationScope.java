package com.ssafy.apseogage.financial.sync.domain;

import com.ssafy.apseogage.financial.common.api.PublicId;
import java.util.Objects;

/**
 * {@code financial.sync_job.operation_scope} — 멱등 판정의 범위.
 *
 * <pre>
 * sync_job_intake_uq
 *   UNIQUE (business_id, operation_scope, idempotency_key) WHERE idempotency_key IS NOT NULL
 * </pre>
 *
 * <h2>형식: {@code {jobType}:{dataSourcePublicId}}</h2>
 * 예: {@code INITIAL_SYNC:ds_01JAV8Q3M7XKPZ9WY2RTBCDEF}
 *
 * <p>V1 주석이 이 컬럼을 "서버가 정규화한 operation + <b>대상 자원 범위</b>.
 * Client 임의 범위를 신뢰하지 않는다" 로 정의한다. 소스별 scope 는 DDL 의 의도다.
 *
 * <h2>왜 소스를 scope 에 넣어야 하는가</h2>
 * SYNC-01 은 {@code dataSourceIds} 배열을 받는데 {@code sync_job.data_source_id} 는
 * 단일 {@code NOT NULL} 이다. 그래서 <b>소스별로 1행</b>이 된다.
 * 그 N 행이 같은 {@code Idempotency-Key} 를 갖는데 scope 까지 같으면
 * 위 UNIQUE 에 걸려 두 번째 행부터 INSERT 가 실패한다.
 *
 * <p>반대로 scope 가 소스별로 다르면 같은 키로 N 행이 공존하고,
 * <b>{@code (business_id, idempotency_key)} 로 형제 전체를 되찾을 수 있다</b> —
 * {@code parent_sync_job_id} 같은 새 컬럼이 필요 없는 이유다.
 * 그 조회는 {@code sync_job_intake_uq} 의 선두 컬럼이 {@code business_id} 라 인덱스를 탄다.
 *
 * <h2>접두어를 {@code job_type} 값과 똑같이 쓰는 이유</h2>
 * {@code sync:INITIAL:...} 처럼 따로 만들지 않았다. {@code sync:} 는 테이블 이름이 이미 말하고,
 * 축약형({@code INITIAL})을 쓰면 {@code job_type}({@code INITIAL_SYNC})과 두 표기가 생긴다.
 * 한쪽만 고치는 순간 같은 요청이 다른 scope 로 접수돼 멱등이 깨진다.
 *
 * <p>길이는 최대 57자다 — {@code INCREMENTAL_SYNC}(16) + {@code ':'}(1) + {@code public_id}(40).
 * 컬럼은 {@code VARCHAR(100)} 이라 여유가 있지만 <b>계산에 기대지 않고 생성 시점에 검증한다</b> —
 * 넘치면 DB 가 잘라내는 게 아니라 INSERT 가 실패하고, 그 실패는 접수 경로에서 난다.
 */
public record OperationScope(String value) {

	/** {@code sync_job.operation_scope VARCHAR(100)}. */
	public static final int MAX_LENGTH = 100;

	private static final char SEPARATOR = ':';

	public OperationScope {
		Objects.requireNonNull(value, "value");
		if (value.isBlank()) {
			throw new IllegalArgumentException("operation_scope 는 NOT NULL 이다 — 빈 값을 넣지 않는다");
		}
		if (value.length() > MAX_LENGTH) {
			throw new IllegalArgumentException(
					"operation_scope 가 %d자를 넘는다 (%d자): %s".formatted(MAX_LENGTH, value.length(), value));
		}
	}

	/**
	 * 소스 하나에 대한 scope 를 만든다.
	 *
	 * @param dataSourceId 대상 소스의 공개 식별자. 내부 PK 를 쓰지 않는 이유는
	 *     이 값이 {@code request_hash} 계산에도 들어가고, 내부 PK 는 환경마다 다르기 때문이다
	 */
	public static OperationScope of(SyncType type, PublicId dataSourceId) {
		Objects.requireNonNull(type, "type");
		Objects.requireNonNull(dataSourceId, "dataSourceId");
		return new OperationScope(type.jobType() + SEPARATOR + dataSourceId.value());
	}

	/** 저장된 scope 에서 소스 공개 식별자를 되뽑는다. */
	public String dataSourcePublicId() {
		int at = value.indexOf(SEPARATOR);
		if (at < 0) {
			throw new IllegalStateException(
					"구분자 '%c' 가 없는 operation_scope 다 — 이 형식으로 접수된 행이 아니다: %s"
							.formatted(SEPARATOR, value));
		}
		return value.substring(at + 1);
	}

	@Override
	public String toString() {
		return value;
	}
}
