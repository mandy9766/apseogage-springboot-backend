package com.ssafy.apseogage.financial.sync.infrastructure;

import com.ssafy.apseogage.financial.sync.application.SyncJobWorker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * QUEUED 스윕 — 대기 중인 수집 Job 을 집어 워커에 넘긴다.
 *
 * <p><b>Kafka 를 쓰지 않으므로 이 스윕이 유일한 실행 신호다.</b> simulation 은 메시지를
 * 놓쳤을 때의 보조 수단으로 스윕을 두지만 여기서는 본선이다 ({@code sync/README.md}).
 *
 * <h2>어디서 도는가 — batch 프로파일에서만</h2>
 * 아키텍처 v53 이 <b>수집을 batch 배포 단위에 배정</b>했다 ({@code application-batch.yml} —
 * "POS/금융 API/CSV 수집"). api 는 접수만 한다. 그래서 이 스케줄러는
 * {@code apseogage.sync.scheduler.enabled} 가 <b>명시적으로 켜진 곳에서만</b> 돈다.
 *
 * <p>{@code OutboxPublishScheduler} 와 {@code matchIfMissing} 이 반대다. 그쪽은 기본 켜짐이고
 * api 가 끄는 형태인데, 여기서는 <b>기본 꺼짐</b>이다 — 프로파일 없이 뜨는 컨텍스트(테스트 포함)가
 * 제공자를 호출하기 시작하면 안 된다. 켜는 곳을 한 군데로 좁히는 편이 안전하다.
 *
 * <p>v53 표에는 "Scheduler 는 api" 라고 적혀 있다. 그 문장과 코드가 다른 이유는 OI-044 에 있다 —
 * 표의 그 항목은 Outbox 발행 스케줄러를 가리키는 것으로 읽히고, 실제로 그 스케줄러도 batch 에 있다.
 *
 * <p>양쪽에서 돌아도 데이터는 안전하다 — 선점은 조건부 UPDATE 와
 * {@code sync_job_one_running_per_source_uq} 가 심판이라 한쪽만 이긴다.
 */
@Component
@ConditionalOnProperty(name = "apseogage.sync.scheduler.enabled", havingValue = "true")
public class QueuedSyncDispatchScheduler {

	private static final Logger log = LoggerFactory.getLogger(QueuedSyncDispatchScheduler.class);

	/**
	 * 한 번에 볼 소스 수. <b>임의 기본값</b> 이고 simulation 의 스윕과 같은 값이다.
	 *
	 * <p>여기서 넘친 소스는 다음 스윕으로 밀리는데, 조회가 가장 오래된 대기 Job 순이라
	 * 밀린 소스가 그다음 차례를 가져간다 ({@code findDataSourceIdsWithQueued}).
	 */
	static final int BATCH_SIZE = 50;

	private final SyncJobWriteRepository jobs;
	private final SyncJobWorker worker;

	public QueuedSyncDispatchScheduler(SyncJobWriteRepository jobs, SyncJobWorker worker) {
		this.jobs = jobs;
		this.worker = worker;
	}

	@Scheduled(fixedDelayString = "${apseogage.sync.dispatch-sweep-interval-ms:10000}",
			scheduler = "financialSyncScheduler")
	public void sweep() {
		for (Long dataSourceId : jobs.findDataSourceIdsWithQueued(Limit.of(BATCH_SIZE))) {
			dispatchOne(dataSourceId);
		}
	}

	/**
	 * 소스 하나의 다음 Job 을 실행한다.
	 *
	 * <p><b>소스마다 예외를 가둔다.</b> {@code SyncJobWorker.tryRun} 은 수집 본문의 예외만
	 * 잡는다 — 선점 쿼리의 DB 오류나 선점 직후 조회 실패는 그 바깥으로 나온다.
	 * 여기서 잡지 않으면 소스 하나의 사고가 <b>그 스윕 전체를 멈춰</b> 뒤에 있는 소스들이
	 * 다음 주기까지 밀린다.
	 *
	 * <p>형제 Job 은 소스별로 따로 잡는다 — 묶으면 소스 하나가 느릴 때 나머지가 같이 멈추고,
	 * 소스 단위 부분 UNIQUE 가 주는 병렬성을 버리게 된다.
	 */
	private void dispatchOne(Long dataSourceId) {
		try {
			jobs.findNextQueued(dataSourceId, Limit.of(1)).stream()
					.findFirst()
					.ifPresent(job -> worker.tryRun(job.publicId(), job.businessId(), workerId()));
		} catch (RuntimeException e) {
			log.error("스윕 중 오류 — 이 소스만 건너뛴다 dataSourceId={}", dataSourceId, e);
		}
	}

	/**
	 * 이 실행을 잡은 주체의 이름. {@code sync_job.worker_id} 에 남는다.
	 *
	 * <p>인스턴스 식별자가 아니라 <b>스레드 이름</b>이다. 같은 컨테이너에서 스윕과 회수가
	 * 동시에 돌 수 있고, 로그에서 둘을 구분할 수 있어야 한다.
	 * 컬럼이 {@code VARCHAR(100)} 이라 길면 자른다.
	 */
	private static String workerId() {
		String name = "sweep-" + Thread.currentThread().getName();
		return name.length() > 100 ? name.substring(0, 100) : name;
	}
}
