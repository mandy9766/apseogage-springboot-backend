package com.ssafy.apseogage.auth.business.domain;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "store_idempotency")
@IdClass(StoreIdempotency.Key.class)
public class StoreIdempotency {
    @Id @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private AppUser user;
    @Id @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;
    @Id @Column(name = "idempotency_key", nullable = false)
    private UUID idempotencyKey;
    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "store_id", nullable = false)
    private Store store;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected StoreIdempotency() {}
    public static StoreIdempotency record(AppUser user, Business business, UUID key, String hash, Store store, Instant now) {
        StoreIdempotency record = new StoreIdempotency();
        record.user = user; record.business = business; record.idempotencyKey = key;
        record.requestHash = hash; record.store = store; record.createdAt = now;
        return record;
    }
    public boolean hasRequestHash(String hash) { return requestHash.equals(hash); }
    public Store store() { return store; }

    public static class Key implements Serializable {
        private Long user;
        private Long business;
        private UUID idempotencyKey;
        @Override public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Key key)) return false;
            return Objects.equals(user, key.user) && Objects.equals(business, key.business)
                    && Objects.equals(idempotencyKey, key.idempotencyKey);
        }
        @Override public int hashCode() { return Objects.hash(user, business, idempotencyKey); }
    }
}
