package com.ssafy.apseogage.financial.importfile.infrastructure;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** All Import writes share the Financial transaction manager, including JPA Outbox writes. */
@Repository
public class DeliveryImportRepository {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    public DeliveryImportRepository(JdbcTemplate jdbc, PlatformTransactionManager manager) {
        this.jdbc = jdbc; this.transaction = new TransactionTemplate(manager);
    }
    public <T> T transaction(Supplier<T> work) {
        try { return transaction.execute(status -> work.get()); }
        catch(org.springframework.dao.DataAccessException | org.springframework.transaction.TransactionException e) {
            throw new com.ssafy.apseogage.financial.common.error.BusinessException(com.ssafy.apseogage.financial.common.error.ErrorCode.SERVICE_UNAVAILABLE);
        }
    }
    public void lock(long businessId) {
        // Serializes intake keys and file ownership checks, including two previously absent rows.
        jdbc.queryForList("select pg_advisory_xact_lock(?)", businessId);
    }
    public Optional<Row> find(String sql, Object... args) {
        return jdbc.queryForList(sql, args).stream().findFirst().map(Row::new);
    }
    public long insert(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    public int update(String sql, Object... args) { return jdbc.update(sql, args); }
    public static Timestamp time(Instant value) { return Timestamp.from(value); }
    public record Row(Map<String,Object> values) {
        public com.ssafy.apseogage.financial.importfile.domain.ImportProvenance provenance() {
            return new com.ssafy.apseogage.financial.importfile.domain.ImportProvenance(
                text("provenance_kind") == null ? "UNKNOWN" : text("provenance_kind"), text("dataset_version"), text("manifest_hash"));
        }
        public String text(String key) { return (String) values.get(key); }
        public long number(String key) { Object value=values.get(key); return value==null ? 0 : ((Number)value).longValue(); }
        public int count(String key) { return Math.toIntExact(number(key)); }
        public boolean empty(String key) { return values.get(key)==null; }
        public Instant instant(String key) { Object value=values.get(key); return value==null ? null : ((Timestamp)value).toInstant(); }
        public OffsetDateTime dateTime(String key) { var value=instant(key); return value==null ? null : value.atZone(ZoneId.of("Asia/Seoul")).toOffsetDateTime(); }
        public String json(String key) { Object value=values.get(key); return value==null ? null : value.toString(); }
    }
}
