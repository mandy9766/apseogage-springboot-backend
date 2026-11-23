package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.integration.domain.HeldCardPort;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.springframework.stereotype.Service;

/** Business-scoped reads using the explicitly configured real or synthetic adapter. */
@Service
public class HeldCardQueryService {

    private final HeldCardPort port;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private com.ssafy.apseogage.financial.integration.domain.BusinessDemoPort demo;
    private final ProviderCredentialResolver credentials;

    public HeldCardQueryService(HeldCardPort port, ProviderCredentialResolver credentials) {
        this.port = port;
        this.credentials = credentials;
    }

    public HeldCardQueryService forBusiness(long business) {
        if (demo != null && demo.matches(business)) return new HeldCardQueryService(
            demo.cards(business), credentials);
        return this;
    }
    public HeldCardPort.SeedOrigin seedFixture(long business) { return forBusiness(business).seedFixture(); }

    public List<HeldCardPort.Card> list(long businessId) {
        requireBusiness(businessId);
        var scoped = forBusiness(businessId);
        return scoped.port.list(businessId, scoped.credential(businessId));
    }

    public HeldCardPort.SeedOrigin seedFixture() {
        return port.seedOrigin();
    }

    /** Resolve the persisted version, never reinterpret an old source using current settings. */
    public HeldCardQueryService forSource(com.ssafy.apseogage.financial.heldcard.domain.HeldCardSourceIdentity identity) {
        if (identity.mock() != (seedFixture()!=null)) throw new IllegalStateException("Held-card adapter mode changed");
        if (!identity.mock()) return this;
        return new HeldCardQueryService(port.forSeed(identity.seedVersion(), identity.manifestHash()), credentials);
    }

    private ProviderCredential credential(long businessId) {
        return seedFixture() == null ? credentials.resolve(businessId, ProviderCode.SSAFY_FINANCE)
                : ProviderCredential.none();
    }

    public HeldCardPort.TransactionPage transactions(long businessId, String cardId,
            LocalDate from, LocalDate to) {
        requireBusiness(businessId);
        requireCardId(cardId);
        if (from == null || to == null || from.isAfter(to)
                || java.time.temporal.ChronoUnit.DAYS.between(from, to) >= 31) {
            throw new IllegalArgumentException("transaction range must contain at most 31 days");
        }
        return port.transactions(businessId, credential(businessId),
                cardId, from, to);
    }

    public List<HeldCardPort.WeeklyBill> bills(long businessId, String cardId,
            YearMonth from, YearMonth to) {
        requireBusiness(businessId);
        requireCardId(cardId);
        if (from == null || to == null || from.isAfter(to)
                || java.time.temporal.ChronoUnit.MONTHS.between(from, to) >= 12) {
            throw new IllegalArgumentException("billing range must contain at most 12 months");
        }
        return port.bills(businessId, credential(businessId),
                cardId, from, to);
    }

    private static void requireBusiness(long businessId) {
        if (businessId <= 0) {
            throw new IllegalArgumentException("businessId must be positive");
        }
    }

    private static void requireCardId(String cardId) {
        if (cardId == null || !cardId.matches("[A-Za-z0-9_-]{43}")) {
            throw new IllegalArgumentException("cardId must be a Base64URL token");
        }
    }
}
