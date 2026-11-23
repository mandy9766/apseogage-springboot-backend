package com.ssafy.apseogage.financial.sync.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 수집 워커 운영 값. <b>여기 있는 기본값은 전부 임의로 정한 것이다</b> — 실측이 아니다.
 *
 * <h2>리스 TTL 을 조정하기 전에 읽을 것</h2>
 *
 * <h3>버텨야 하는 구간은 "계좌 하나" 다</h3>
 * 워커는 슬라이스(=계좌)마다 heartbeat 를 친다. 그래서 리스가 버텨야 하는 시간은
 * <b>연속된 두 heartbeat 사이</b>, 즉 계좌 하나를 처리하는 시간이다.
 * <b>계좌 수를 곱하지 않는다.</b>
 *
 * <pre>
 * TTL &gt; max(계좌 목록 조회, 계좌 하나 처리) × 안전계수
 * 계좌 하나 처리 = 거래 조회 1회(36개월 단일 호출) + 저장(청크 커밋)
 * </pre>
 *
 * <h3>양쪽 비용</h3>
 * <ul>
 *   <li><b>과대</b> — 진짜 죽은 워커의 회수가 그만큼 늦다. 그동안 그 소스는
 *       {@code sync_job_one_running_per_source_uq} 때문에 다음 Job 을 못 잡는다.
 *       <b>TTL 이 곧 그 소스의 최대 정지 시간</b>이다</li>
 *   <li><b>과소</b> — 살아 있는 워커가 회수당한다. heartbeat 가 0 을 돌려주면 워커가
 *       스스로 멈추므로 데이터는 깨지지 않지만, 아래 재수집 비용을 물고
 *       {@code attempt_no} 를 한 번 소모한다</li>
 * </ul>
 *
 * <h3>회수 1회의 재수집 비용</h3>
 * 재개 지점이 없다 — 회수는 {@code stage_progress} 를 지우고 새 시도는 처음부터 다시 긁는다.
 * 이미 저장한 건은 {@code source_record} 유니크가 중복으로 흡수하므로 데이터는 정확하지만,
 * <b>청크가 전부 충돌해 저장 경로가 건별 폴백으로 떨어진다.</b>
 * 36개월 700건(Seed 12개월 226건에서 외삽) 기준 <b>계좌당 외부 호출 1회 + 약 700 커밋</b>이다.
 *
 * <h3>과소를 어떻게 진단하는가</h3>
 * {@code SyncLeaseRecoveryScheduler} 와 {@code SyncJobWorker} 가 {@code attempt_no} 소모 원인을
 * 로그에 구분해 남긴다 ({@code 원인=LEASE_EXPIRED} vs {@code 원인=COLLECTION_FAILED}).
 * 전자가 늘어나면 TTL 이 짧은 것이고, 후자가 늘어나면 제공자 쪽 문제다.
 * 이 구분이 없으면 둘을 갈라낼 방법이 없다.
 *
 * @param chunkSize 원본 적재 한 트랜잭션에 담을 거래 수. <b>임의 기본값 100.</b>
 *     건별 커밋이면 700건에 700 커밋이 되고, 청크만 쓰면 충돌 1건이 성공분까지 롤백시킨다
 * @param leaseDuration 실행 lease 길이. <b>임의 기본값 5분.</b> 계좌 하나 처리를 60초로
 *     <b>추정</b>하고 안전계수 5 를 곱한 값이다 — 실측이 아니다. real 어댑터가 붙은 뒤
 *     36개월 단일 호출 소요를 재서 다시 정한다 (OI-047)
 * @param heartbeatInterval 참고값. 실제 heartbeat 는 슬라이스 사이에서만 치므로 주기가 아니라
 *     계좌 처리 시간에 좌우된다. 현재 코드는 이 값을 읽지 않는다
 */
@ConfigurationProperties(prefix = "apseogage.sync")
public record SyncWorkerProperties(
		Integer chunkSize,
		Duration leaseDuration,
		Duration heartbeatInterval) {

	public SyncWorkerProperties {
		chunkSize = chunkSize == null || chunkSize <= 0 ? 100 : chunkSize;
		leaseDuration = leaseDuration == null ? Duration.ofMinutes(5) : leaseDuration;
		heartbeatInterval = heartbeatInterval == null ? Duration.ofMinutes(2) : heartbeatInterval;
	}
}
