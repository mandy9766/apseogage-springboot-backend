package com.ssafy.apseogage.financial.sync.domain;

import com.ssafy.apseogage.financial.common.api.PublicId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Objects;
import java.util.TreeSet;

/**
 * {@code financial.sync_job.request_hash} — "같은 키로 다른 요청" 을 잡는 근거.
 *
 * <pre>
 * sync_job_request_hash_ck  CHECK (idempotency_key IS NULL OR request_hash IS NOT NULL)
 * </pre>
 *
 * <h2>이 해시가 없으면 무엇이 새는가</h2>
 * 복수 소스 요청은 소스별로 {@code sync_job} 1행이 된다. 같은 {@code Idempotency-Key} 로
 * {@code ["ds_A","ds_B"]} 를 접수한 뒤 <b>같은 키에 {@code ["ds_A"]} 만</b> 보내면,
 * {@code ds_A} 행은 기존 것을 재사용하고 {@code ds_B} 행은 그냥 존재하지 않는다.
 * {@code 409} 도 {@code 200} 도 아닌 <b>조용한 부분 재사용</b>이다.
 *
 * <p>그래서 형제 행 <b>전부</b>에 같은 해시를 넣는다. 겹치는 행에서 저장된 해시와
 * 지금 계산한 해시가 다르면 {@code 409 IDEMPOTENCY_KEY_REUSED} 로 잡힌다.
 *
 * <h2>무엇을 넣고 무엇을 빼는가</h2>
 * <ul>
 *   <li>넣는다 — {@code syncType}, <b>정렬된</b> 소스 공개 식별자 집합</li>
 *   <li>뺀다 — {@code X-Request-Id}, 인증 토큰, 수집 기준일, 접수 시각</li>
 * </ul>
 *
 * <p><b>정렬하는 이유.</b> {@code ["ds_B","ds_A"]} 와 {@code ["ds_A","ds_B"]} 는 같은 요청이다.
 * 배열 순서 같은 의미 없는 차이가 "다른 요청" 으로 판정되면 사용자는 재시도할 때마다
 * {@code 409} 를 본다. 중복도 제거한다 — {@code ["ds_A","ds_A"]} 는 소스 하나다.
 *
 * <p><b>수집 기준일을 빼는 이유.</b> 재시도가 자정을 넘기면 기준일이 바뀌고 해시도 바뀐다.
 * 그러면 같은 키가 {@code 409} 로 튕긴다 — 접수 구간은 최초 접수 시점에 고정되고
 * 재시도도 같은 범위를 쓴다 (연결 기준 §1). 범위는 {@code range_start_at}·{@code range_end_at}
 * 에 이미 남는다.
 *
 * <p>{@code businessId} 도 넣지 않는다 — UNIQUE 와 조회가 이미 {@code business_id} 로
 * 범위를 자르므로 해시에 또 넣으면 같은 사실을 두 번 말하는 것이다.
 */
public record SyncRequestHash(String value) {

	/** {@code sync_job.request_hash VARCHAR(64)} — SHA-256 hex 길이와 같다. */
	public static final int LENGTH = 64;

	public SyncRequestHash {
		Objects.requireNonNull(value, "value");
		if (value.length() != LENGTH) {
			throw new IllegalArgumentException(
					"request_hash 는 SHA-256 hex %d자다 (%d자): %s".formatted(LENGTH, value.length(), value));
		}
	}

	/**
	 * 요청 하나의 해시를 만든다. 형제 행 전부가 이 값을 공유한다.
	 *
	 * @param dataSourceIds 대상 소스 집합. 순서와 중복은 무시된다
	 * @throws IllegalArgumentException 소스가 하나도 없을 때. "연결된 소스 없음" 은
	 *     {@code 422 NO_CONNECTED_DATA_SOURCE} 이고 해시를 계산할 일이 아니다
	 */
	public static SyncRequestHash of(SyncType type, Collection<PublicId> dataSourceIds) {
		Objects.requireNonNull(type, "type");
		Objects.requireNonNull(dataSourceIds, "dataSourceIds");
		if (dataSourceIds.isEmpty()) {
			throw new IllegalArgumentException(
					"대상 소스가 없다 — 422 NO_CONNECTED_DATA_SOURCE 로 처리할 상황이지 해시를 만들 상황이 아니다");
		}
		TreeSet<String> sorted = new TreeSet<>();
		for (PublicId id : dataSourceIds) {
			sorted.add(Objects.requireNonNull(id, "dataSourceId").value());
		}
		return new SyncRequestHash(sha256("syncType=" + type.name() + "|dataSources=" + String.join(",", sorted)));
	}

	private static String sha256(String canonical) {
		try {
			return HexFormat.of().formatHex(
					MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 은 모든 JVM 에 있다", e);
		}
	}

	@Override
	public String toString() {
		return value;
	}
}
