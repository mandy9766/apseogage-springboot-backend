package com.ssafy.apseogage.financial.datasource.domain;

import java.util.Optional;
import java.util.Set;

/**
 * {@code financial.data_source.connection_status} (공통규약 §10 "데이터 소스 상태").
 *
 * <h2>전이표</h2>
 * <pre>
 * From \ 사건    DS-02   SYNC성공   SYNC부분   실패     DS-04      DS-05
 * (없음)         CONNECTED  —        —        —        —          —
 * CONNECTING     —      CONNECTED  PARTIAL  FAILED   ⛔ 409     DISCONNECTED
 * CONNECTED      —      CONNECTED  PARTIAL  FAILED   ⛔ 409     DISCONNECTED
 * PARTIAL        —      CONNECTED  PARTIAL  FAILED   ⛔ 409     DISCONNECTED
 * FAILED         —      CONNECTED  PARTIAL  FAILED   ✅ CONNECTED  DISCONNECTED
 * DISCONNECTED   ⛔ 409  —         —        —        ✅ CONNECTED  (멱등)
 * </pre>
 *
 * <p><b>BE-003 이 쓰는 상태는 {@link #CONNECTED} 와 {@link #DISCONNECTED} 둘뿐이다.</b>
 * {@code ds.md} DS-02 가 "소유 확인이 끝난 신규 소스는 {@code CONNECTED}" 라고 못박고,
 * Initial Sync 는 {@code SYNC-01} 이 따로 한다. {@link #CONNECTING} 은 POS-08 확정 전과
 * INITIAL_SYNC 진행 중에 쓰는 상태이고, {@link #PARTIAL}·{@link #FAILED} 로의 전이는
 * 수집(BE-005)이 만든다. 여기서는 <b>읽기만</b> 한다.
 *
 * <p>그래서 {@code canTransitionTo} 같은 메서드를 두지 않았다 — 우리가 수행하지 않는
 * 전이까지 규칙으로 박으면, 그 규칙을 실제로 쓰는 쪽(BE-005)이 다른 판단을 할 때
 * 두 개의 정본이 생긴다.
 */
public enum ConnectionStatus {

	/** 연결 절차가 진행 중. BE-003 은 만들지 않는다 (POS-08 확정 전 · INITIAL_SYNC 진행 중). */
	CONNECTING,

	/** 정상 연결. DS-02 신규 생성과 DS-04 재연결 성공의 결과다. */
	CONNECTED,

	/** 일부 구간만 확보. 수집(BE-005)이 불완전 슬라이스를 저장할 때 남긴다. */
	PARTIAL,

	/** 인증 만료·제공자 오류로 수집이 멈춤. DS-04 로 되살릴 수 있다. */
	FAILED,

	/** 사용자가 DS-05 로 해제. DS-04 로 되살릴 수 있다. */
	DISCONNECTED;

	/**
	 * DS-04 재연결을 허용하는 상태.
	 *
	 * <p>{@code ds.md} DS-04 는 "인증이 만료되거나 실패해 상태가 {@code FAILED} 또는
	 * {@code DISCONNECTED} 인 소스를 다시 연결한다" 로 대상을 좁힌다.
	 */
	private static final Set<ConnectionStatus> RECONNECTABLE = Set.of(FAILED, DISCONNECTED);

	/**
	 * 지금 DS-04 로 재연결할 수 있는가.
	 *
	 * <p>{@code false} 면 {@code 409 DATA_SOURCE_NOT_RECONNECTABLE} 이고
	 * <b>기존 상태를 바꾸지 않는다.</b> 이미 연결된 소스를 재연결로 덮어쓰면
	 * 정상 동작 중인 수집이 조용히 끊긴다.
	 */
	public boolean reconnectable() {
		return RECONNECTABLE.contains(this);
	}

	/**
	 * DB 문자열을 상태로 바꾼다.
	 *
	 * <p>{@link Optional} 인 이유는 DS-01 이 <b>어떤 경우에도 500 을 내면 안 되기</b>
	 * 때문이다 (완료 기준). 컬럼이 {@code VARCHAR(20)} 이라 DB 가 값을 강제하지 않으므로,
	 * 우리가 모르는 값이 들어와도 목록 조회 전체가 무너지지 않아야 한다.
	 */
	public static Optional<ConnectionStatus> fromStorage(String stored) {
		if (stored == null || stored.isBlank()) {
			return Optional.empty();
		}
		for (ConnectionStatus status : values()) {
			if (status.name().equals(stored)) {
				return Optional.of(status);
			}
		}
		return Optional.empty();
	}
}
