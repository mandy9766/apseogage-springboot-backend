package com.ssafy.apseogage.financial.heldcard.application;

import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.datasource.application.HeldCardQueryService;
import com.ssafy.apseogage.financial.heldcard.infrastructure.HeldCardConnectionRepository;
import com.ssafy.apseogage.financial.heldcard.presentation.HeldCardResponses.Connection;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class HeldCardConnectionService {
    private final HeldCardQueryService query;
    private final HeldCardConnectionRepository repository;
    private final TransactionTemplate tx;
    private final Clock clock;
    @Autowired public HeldCardConnectionService(ObjectProvider<HeldCardQueryService> query,HeldCardConnectionRepository repository,TransactionTemplate tx,Clock clock) {
        this(query.getIfAvailable(),repository,tx,clock);
    }
    public HeldCardConnectionService(HeldCardQueryService query,HeldCardConnectionRepository repository,TransactionTemplate tx,Clock clock) {
        this.query=query;this.repository=repository;this.tx=tx;this.clock=clock;
    }
    public Connection connect(InternalContext c,String token,String key,String source) {
        HeldCardConnectionRepository.requireStore(c);
        if(token==null || !token.matches("[A-Za-z0-9_-]{43}") || key==null || key.isBlank() || key.length()>255)
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        String hash=repository.requestHash(c,token,source);
        var preflight=tx.execute(status->{
            repository.lock(c.businessId());
            var replay=repository.receipt(c,key,source,hash);
            return replay!=null?new Preflight(replay,null):new Preflight(null,repository.selection(c,token,clock.instant()));
        });
        if(preflight.replay()!=null) return preflight.replay();
        var selection=preflight.selection();
        HeldCardSelectionService.requireProvider(query);
        final java.util.List<com.ssafy.apseogage.financial.integration.domain.HeldCardPort.Card> cards;
        try { cards=query.list(c.businessId()); }
        catch(IntegrationException e) { throw HeldCardSelectionService.safeFailure(e); }
        return tx.execute(status->repository.consumeAndConnect(c,token,key,source,hash,cards,selection.identity(),clock.instant()));
    }
    private record Preflight(Connection replay,HeldCardConnectionRepository.Selection selection) {}
}
