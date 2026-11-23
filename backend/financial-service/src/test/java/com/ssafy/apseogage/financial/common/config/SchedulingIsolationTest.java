package com.ssafy.apseogage.financial.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.financial.outbox.application.OutboxPublisher;
import com.ssafy.apseogage.financial.outbox.infrastructure.OutboxPublishScheduler;
import com.ssafy.apseogage.financial.sync.application.SyncJobWorker;
import com.ssafy.apseogage.financial.sync.application.SyncWorkerProperties;
import com.ssafy.apseogage.financial.sync.infrastructure.QueuedSyncDispatchScheduler;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteEntity;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteRepository;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncLeaseRecoveryScheduler;
import com.ssafy.apseogage.financial.transaction.application.CashFlowNormalizationSweep;
import com.ssafy.apseogage.financial.transaction.infrastructure.CashFlowNormalizationScheduler;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

class SchedulingIsolationTest {

	@ParameterizedTest(name = "blocked {0} does not stop collection, recovery or POS normalization")
	@ValueSource(strings = {"outbox", "collection"})
	void blockedExternalWorkDoesNotStarveOtherScheduledWork(String blocked) throws Exception {
		CountDownLatch entered = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch healthy = new CountDownLatch(1);
		CountDownLatch recovered = new CountDownLatch(1);
		CountDownLatch normalized = new CountDownLatch(1);
		var publisher = mock(OutboxPublisher.class);
		var jobs = mock(SyncJobWriteRepository.class);
		var worker = mock(SyncJobWorker.class);
		var sweep = mock(CashFlowNormalizationSweep.class);
		var job = mock(SyncJobWriteEntity.class);
		when(job.publicId()).thenReturn("job_isolation");
		when(job.businessId()).thenReturn(1L);
		when(jobs.findDataSourceIdsWithQueued(any())).thenReturn(List.of(1L));
		when(jobs.findNextQueued(anyLong(), any())).thenReturn(List.of(job));
		doAnswer(call -> {
			if (blocked.equals("outbox")) {
				entered.countDown();
				release.await();
			} else if (entered.getCount() == 0) {
				healthy.countDown();
			}
			return 0;
		}).when(publisher).publishPending();
		when(worker.tryRun(anyString(), anyLong(), anyString())).thenAnswer(call -> {
			if (blocked.equals("collection")) {
				entered.countDown();
				release.await();
			} else if (entered.getCount() == 0) {
				healthy.countDown();
			}
			return true;
		});
		when(jobs.findExpiredLeases(any(), any())).thenAnswer(call -> {
			if (entered.getCount() == 0) recovered.countDown();
			return List.of();
		});
		doAnswer(call -> {
			if (entered.getCount() == 0) normalized.countDown();
			return 0;
		}).when(sweep).sweepPosSales(anyInt());

		try (var context = new AnnotationConfigApplicationContext()) {
			context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("isolation",
					java.util.Map.of("apseogage.outbox.publish-interval-ms", "20",
							"apseogage.sync.dispatch-sweep-interval-ms", "20",
							"apseogage.sync.lease-recovery-interval-ms", "20",
							"apseogage.transaction.normalization-sweep-interval-ms", "20",
							"apseogage.sync.scheduler.enabled", "true",
							"apseogage.transaction.normalization-scheduler.enabled", "true")));
			context.registerBean(OutboxPublisher.class, () -> publisher);
			context.registerBean(SyncJobWriteRepository.class, () -> jobs);
			context.registerBean(SyncJobWorker.class, () -> worker);
			context.registerBean(SyncWorkerProperties.class, () -> new SyncWorkerProperties(null, null, null));
			context.registerBean(TransactionTemplate.class, () -> mock(TransactionTemplate.class));
			context.registerBean(Clock.class, Clock::systemUTC);
			context.registerBean(CashFlowNormalizationSweep.class, () -> sweep);
			context.register(SchedulingConfig.class, OutboxPublishScheduler.class,
					QueuedSyncDispatchScheduler.class, SyncLeaseRecoveryScheduler.class,
					CashFlowNormalizationScheduler.class);
			context.refresh();
			try {
				assertThat(entered.await(5, TimeUnit.SECONDS)).as("blocked work started").isTrue();
				assertThat(recovered.await(3, TimeUnit.SECONDS)).as("lease recovery during outage").isTrue();
				assertThat(normalized.await(3, TimeUnit.SECONDS)).as("POS normalization during outage").isTrue();
				assertThat(healthy.await(3, TimeUnit.SECONDS)).as("unaffected external work").isTrue();
			} finally {
				release.countDown();
			}
		} finally {
			release.countDown();
		}
	}
}
