package com.ssafy.apseogage.financial.sync.infrastructure;

import com.ssafy.apseogage.financial.sync.application.SyncWorkerProperties;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 만료된 실행 lease 를 회수한다.
 *
 * <p>워커가 죽으면 Job 은 {@code RUNNING} 인 채 남고, 소스당 하나 규칙 때문에 그 소스의
 * 다음 Job 이 전부 막힌다. 되살릴 다른 방법이 없다 — 그래서 <b>회수는 선택이 아니다.</b>
 *
 * <h2>"재시도는 아무것도 못 받았을 때만" 규칙을 우회한다</h2>
 * 워커가 스스로 고르는 재시도({@code releaseForRetry})는 일부라도 받았으면 하지 않는다.
 * 여기는 다르다 — <b>워커가 죽어 아무것도 확정하지 못한</b> 경우라 되살리는 것 외에 길이 없다.
 * 안 되살리면 그 Job 이 소스를 영원히 점유한다.
 *
 * <p>대가는 재수집이다. 재개 지점이 없으므로({@code stage_progress} 를 지운다) 새 시도가
 * 처음부터 다시 긁고, 이미 저장한 건은 {@code source_record} 유니크가 중복으로 흡수한다.
 * 비용 수치는 {@link SyncWorkerProperties} 의 운영 값 주석에 있다.
 *
 * <h2>회수는 종료된 Job 을 건드리지 않는다</h2>
 * 조회가 {@code status = RUNNING AND leaseExpiresAt < now} 이고, 종료 경로 넷
 * ({@code completeSuccess}·{@code completeFailure}·{@code failRetriesExhausted}·
 * {@code failExpiredExhausted})이 모두 {@code leaseExpiresAt = null} 로 만든다.
 * 상태 조건과 NULL 비교가 각각 걸러내므로 재시도 불가로 끝난 Job 이 되살아나지 않는다.
 *
 * <p>배치 프로파일에서만 돈다 — 이유는 {@link QueuedSyncDispatchScheduler} 와 같다.
 */
@Component
@ConditionalOnProperty(name = "apseogage.sync.scheduler.enabled", havingValue = "true")
public class SyncLeaseRecoveryScheduler {

	private static final Logger log = LoggerFactory.getLogger(SyncLeaseRecoveryScheduler.class);

	/** 한 번에 회수할 Job 수. <b>임의 기본값.</b> 만료 lease 는 원래 소수다. */
	static final int BATCH_SIZE = 50;

	private static final String RECOVERY_ERROR_CODE = "SYNC_LEASE_EXPIRED";

	private final SyncJobWriteRepository jobs;
	private final SyncWorkerProperties properties;
	private final TransactionTemplate transaction;
	private final Clock clock;

	public SyncLeaseRecoveryScheduler(SyncJobWriteRepository jobs, SyncWorkerProperties properties,
			TransactionTemplate transaction, Clock clock) {
		this.jobs = jobs;
		this.properties = properties;
		this.transaction = transaction;
		this.clock = clock;
	}

	@Scheduled(fixedDelayString = "${apseogage.sync.lease-recovery-interval-ms:30000}",
			scheduler = "financialRecoveryScheduler")
	public void recover() {
		Instant now = clock.instant();
		for (SyncJobWriteEntity job : jobs.findExpiredLeases(now, Limit.of(BATCH_SIZE))) {
			recoverOne(job, now);
		}
	}

	/**
	 * Job 하나를 회수한다.
	 *
	 * <p><b>상한값을 여기서 알 필요가 없다.</b> 두 SQL 이 각각
	 * {@code attemptNo < maxRetries} 와 {@code attemptNo >= maxRetries} 를 들고 있어
	 * 순서대로 불러도 하나만 통과한다. 상한 기준은 행의 {@code max_retries} 컬럼 하나다.
	 *
	 * <p>예외를 Job 마다 가둔다 — 하나가 터져서 나머지 만료 lease 가 다음 주기까지
	 * 밀리면 그 소스들이 그만큼 더 멈춘다.
	 */
	private void recoverOne(SyncJobWriteEntity job, Instant now) {
		try {
			int requeued = transaction.execute(status ->
					jobs.requeueExpired(job.publicId(), job.attemptNo(), now));
			if (requeued > 0) {
				// ─ 진단 ─ attempt_no 소모 원인을 구분해 남긴다. 이 로그가 없으면
				// "lease 가 짧아서 산 워커가 회수된 것" 과 "제공자가 계속 실패한 것" 을
				// 나중에 구분할 수 없고, TTL 과소를 진단할 방법이 사라진다 (OI-047).
				log.warn("lease 회수 — attempt 소모 원인=LEASE_EXPIRED jobId={} attempt={}/{} "
								+ "lease={} 만료후={}초 worker={}",
						job.publicId(), job.attemptNo(), job.maxRetries(), properties.leaseDuration(),
						java.time.Duration.between(job.leaseExpiresAt(), now).toSeconds(),
						job.workerId());
				return;
			}

			int failed = transaction.execute(status -> jobs.failExpiredExhausted(job.publicId(),
					job.attemptNo(), RECOVERY_ERROR_CODE,
					"수집이 반복해서 중단되었습니다. 잠시 후 다시 시도해 주세요.", now));
			if (failed > 0) {
				log.warn("lease 회수 상한 소진 — 실패로 확정한다. 원인=LEASE_EXPIRED jobId={} attempt={}/{}",
						job.publicId(), job.attemptNo(), job.maxRetries());
				return;
			}
			// 둘 다 0 이면 그 사이 워커가 살아 돌아와 상태를 바꿨다. 경합에서 진 것이고 정상이다.
			log.debug("회수 대상이 이미 바뀌었다 jobId={}", job.publicId());
		} catch (RuntimeException e) {
			log.error("lease 회수 중 오류 — 이 Job 만 건너뛴다 jobId={}", job.publicId(), e);
		}
	}
}
