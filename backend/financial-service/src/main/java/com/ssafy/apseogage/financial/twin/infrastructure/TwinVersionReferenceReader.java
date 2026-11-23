package com.ssafy.apseogage.financial.twin.infrastructure;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Resolve an already stored internal Twin reference in Financial's own schema. */
@Repository
public class TwinVersionReferenceReader {
    public record Reference(long twinVersionId,long versionNo,long businessId,long storeId) {}
    private final JdbcClient jdbc;
    public TwinVersionReferenceReader(JdbcClient jdbc){this.jdbc=jdbc;}
    public Optional<Reference> find(long business,long store,long id){
        return jdbc.sql("""
            SELECT v.twin_version_id,v.version_no,t.business_id,t.store_id
            FROM financial.financial_twin_version v JOIN financial.financial_twin t USING(financial_twin_id)
            WHERE v.twin_version_id=:id AND t.business_id=:business AND t.store_id=:store
            """).param("id",id).param("business",business).param("store",store)
            .query((rs,n)->new Reference(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getLong(4))).optional();
    }
}
