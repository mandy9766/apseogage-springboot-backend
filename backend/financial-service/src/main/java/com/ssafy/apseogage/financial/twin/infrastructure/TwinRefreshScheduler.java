package com.ssafy.apseogage.financial.twin.infrastructure;

import com.ssafy.apseogage.financial.twin.application.TwinVersionRefresh;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "apseogage.twin.refresh.enabled", havingValue = "true")
public class TwinRefreshScheduler {
    private static final Logger log = LoggerFactory.getLogger(TwinRefreshScheduler.class);
    private final TwinVersionRefresh refresh;

    public TwinRefreshScheduler(TwinVersionRefresh refresh) { this.refresh = refresh; }

    @Scheduled(fixedDelayString = "${apseogage.twin.refresh.interval-ms:30000}",
            scheduler = "financialTwinScheduler")
    public void refresh() {
        try {
            refresh.refresh(50);
        } catch (RuntimeException failure) {
            log.error("Twin 입력 순회 실패: 다음 주기에 재시도", failure);
        }
    }
}
