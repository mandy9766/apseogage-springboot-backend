package com.ssafy.apseogage.financial.twin.infrastructure;

import com.ssafy.apseogage.financial.twin.application.TwinBuildWorker;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Restores explicitly accepted work only; does not enable automatic refresh. */
@Component
@Profile("batch")
@ConditionalOnProperty(name="apseogage.twin.build-recovery.enabled",havingValue="true")
public class TwinBuildRecoveryScheduler {
    private final TwinBuildWorker worker;
    public TwinBuildRecoveryScheduler(TwinBuildWorker worker){this.worker=worker;}
    @Scheduled(fixedDelayString="${apseogage.twin.build-recovery.interval-ms:30000}",scheduler="financialTwinScheduler")
    public void recover(){worker.recover();}
}
