package com.ssafy.apseogage.financial.heldcard.application;

import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.datasource.application.HeldCardQueryService;
import com.ssafy.apseogage.financial.heldcard.infrastructure.HeldCardConnectionRepository;
import com.ssafy.apseogage.financial.heldcard.presentation.HeldCardResponses.Candidates;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class HeldCardSelectionService {
    private final HeldCardQueryService query;
    private final HeldCardConnectionRepository repository;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final SecureRandom random=new SecureRandom();
    @Autowired public HeldCardSelectionService(ObjectProvider<HeldCardQueryService> query,HeldCardConnectionRepository repository,TransactionTemplate tx,Clock clock) {
        this(query.getIfAvailable(),repository,tx,clock);
    }
    public HeldCardSelectionService(HeldCardQueryService query,HeldCardConnectionRepository repository,TransactionTemplate tx,Clock clock) {
        this.query=query;this.repository=repository;this.tx=tx;this.clock=clock;
    }
    public boolean requiresProviderIdentity() { return requiresProviderIdentity(0); }
    public boolean requiresProviderIdentity(long business) {
        requireProvider(query);
        return query.seedFixture(business) == null;
    }
    public Candidates list(InternalContext c) {
        HeldCardConnectionRepository.requireStore(c);
        requireProvider(query);
        var identity=repository.identity(c.businessId());
        final java.util.List<com.ssafy.apseogage.financial.integration.domain.HeldCardPort.Card> cards;
        try { cards=query.list(c.businessId()); }
        catch(IntegrationException e) { throw safeFailure(e); }
        return tx.execute(status->{
            repository.lock(c.businessId());
            return new Candidates(cards.stream().map(card->{
                byte[] bytes=new byte[32];random.nextBytes(bytes);
                return repository.issue(c,card,Base64.getUrlEncoder().withoutPadding().encodeToString(bytes),clock.instant(),identity);
            }).toList(),identity.provenance(),identity.seedVersion(),identity.manifestHash());
        });
    }
    static void requireProvider(HeldCardQueryService query) {
        if(query==null) throw new BusinessException(ErrorCode.EXTERNAL_PROVIDER_UNAVAILABLE,"보유 카드 조회는 실제 제공자 연결 설정이 필요합니다.");
    }
    static BusinessException safeFailure(IntegrationException e) {
        return new BusinessException(e.type()==com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType.CREDENTIAL_INVALID?ErrorCode.EXTERNAL_AUTH_FAILED:ErrorCode.EXTERNAL_PROVIDER_UNAVAILABLE);
    }
}
