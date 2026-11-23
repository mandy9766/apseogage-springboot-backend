package com.ssafy.apseogage.notification.alert.infrastructure;

import java.time.Duration;
import java.time.Instant;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Redis is a disposable projection. PostgreSQL posting time always decides eligibility. */
@Component
public class CooldownCache {
    private final StringRedisTemplate redis;
    public CooldownCache(StringRedisTemplate redis) { this.redis=redis; }
    public void afterCommit(long user,long business,String type,String scenario,Instant posted,int minutes) {
        if(!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Posting requires a transaction");
        if(minutes==0) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try { redis.opsForValue().set("notification:cooldown:"+user+":"+business+":"+type+":"+scenario,posted.toString(),Duration.ofMinutes(minutes)); }
                catch(RuntimeException e) { LoggerFactory.getLogger(CooldownCache.class).warn("Cooldown cache unavailable; PostgreSQL receipt remains authoritative"); }
            }
        });
    }
}
