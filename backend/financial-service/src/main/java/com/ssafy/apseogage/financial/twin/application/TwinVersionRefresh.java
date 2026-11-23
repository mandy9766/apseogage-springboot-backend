package com.ssafy.apseogage.financial.twin.application;

import com.ssafy.apseogage.financial.twin.infrastructure.TwinRefreshScopeReader;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** BE-019: 변경 입력 순회. 실패 범위에서도 커서를 전진시켜 뒤의 사업장을 굶기지 않는다. */
@Service
public class TwinVersionRefresh {
    private static final Logger log = LoggerFactory.getLogger(TwinVersionRefresh.class);
    private final TwinRefreshScopeReader scopes;
    private final TwinVersionWriter writer;
    private long afterBusiness;
    private long afterStore;
    private TwinScope upper;

    public TwinVersionRefresh(TwinRefreshScopeReader scopes, TwinVersionWriter writer) {
        this.scopes = scopes;
        this.writer = writer;
    }

    public synchronized int refresh(int limit) {
        if (limit <= 0) return 0;
        if (upper == null) upper = scopes.last().orElse(null);
        if (upper == null) return 0;
        var batch = scopes.after(afterBusiness, afterStore, upper, limit);
        int created = 0;
        for (var scope : batch) {
            try {
                if (writer.refresh(scope).isPresent()) created++;
            } catch (RuntimeException failure) {
                log.error("Twin 갱신 실패: 다음 순회에 재시도 businessId={} storeId={}",
                        scope.businessId(), scope.storeId(), failure);
            }
            afterBusiness = scope.businessId();
            afterStore = scope.storeId() == null ? 0 : scope.storeId();
        }
        if (batch.size() < limit || (afterBusiness == upper.businessId()
                && afterStore == (upper.storeId() == null ? 0 : upper.storeId()))) {
            afterBusiness = 0;
            afterStore = 0;
            upper = null;
        }
        return created;
    }
}
