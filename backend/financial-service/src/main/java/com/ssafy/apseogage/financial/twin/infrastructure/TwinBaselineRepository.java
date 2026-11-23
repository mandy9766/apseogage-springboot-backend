package com.ssafy.apseogage.financial.twin.infrastructure;

import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.twin.domain.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
public class TwinBaselineRepository {
    private final JdbcClient jdbc;
    private final ObjectMapper mapper;
    public TwinBaselineRepository(JdbcClient jdbc, ObjectMapper mapper) { this.jdbc=jdbc; this.mapper=mapper; }

    public void requireScope(long versionId, TwinScope scope, Instant asOf) {
        boolean exists = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM financial.financial_twin_version v
                JOIN financial.financial_twin t ON t.financial_twin_id=v.financial_twin_id
                WHERE v.twin_version_id=:id AND t.business_id=:business
                  AND t.store_id IS NOT DISTINCT FROM CAST(:store AS BIGINT) AND v.as_of_at=:asOf)
                """).param("id",versionId).param("business",scope.businessId()).param("store",scope.storeId())
                .param("asOf",BaselineInputReader.at(asOf)).query(Boolean.class).single();
        if (!exists) throw new IllegalArgumentException("Twin baseline scope mismatch");
    }

    public Optional<BaselineProjection> find(long versionId) {
        return jdbc.sql("SELECT schema_version,forecast_snapshot::text,input_snapshot::text FROM financial.financial_twin_baseline WHERE twin_version_id=:id")
                .param("id",versionId).query((rs,n) -> {
                    if (rs.getInt(1)!=1 && rs.getInt(1)!=2 && rs.getInt(1)!=3) throw new IllegalStateException("Unsupported baseline schema");
                    return new FrozenDiagnosticReader(mapper).read(rs.getString(2),rs.getString(3),rs.getInt(1));
                }).optional();
    }

    public Optional<FrozenApprovedBaseline> approved(long versionId) {
        return jdbc.sql("SELECT input_snapshot->'approvedBaseline' FROM financial.financial_twin_baseline WHERE twin_version_id=:id AND schema_version=2")
                .param("id",versionId).query((rs,n)->mapper.readValue(rs.getString(1),FrozenApprovedBaseline.class)).optional();
    }

    public Optional<FrozenEstimatedBaseline> estimated(long versionId) {
        return jdbc.sql("SELECT input_snapshot->'estimatedBaseline' FROM financial.financial_twin_baseline WHERE twin_version_id=:id AND schema_version=3")
                .param("id",versionId).query((rs,n)->mapper.readValue(rs.getString(1),FrozenEstimatedBaseline.class)).optional();
    }

    public void insertEstimated(long versionId,BaselineInput input,BaselineProjection projection,FrozenEstimatedBaseline estimated) {
        requireScope(versionId,new TwinScope(input.businessId(),input.storeId()),input.asOf());
        if(!input.asOf().equals(estimated.asOf()) || !projection.forecastBasis().asOf().equals(estimated.asOf())
                || !projection.forecastBasis().assumptionVersion().equals(estimated.assumptionVersion())
                || !projection.forecastBasis().modelVersion().equals(estimated.modelVersion()))
            throw new IllegalArgumentException("Estimated baseline provenance mismatch");
        jdbc.sql("""
                INSERT INTO financial.financial_twin_baseline(twin_version_id,schema_version,input_snapshot,forecast_snapshot,created_at,public_id)
                VALUES(:id,3,CAST(:input AS JSONB),CAST(:output AS JSONB),:asOf,:publicId)
                """).param("id",versionId).param("input",mapper.writeValueAsString(Map.of("observation",input,"estimatedBaseline",estimated)))
                .param("output",mapper.writeValueAsString(projection)).param("asOf",BaselineInputReader.at(input.asOf()))
                .param("publicId",PublicId.generate(PublicId.Prefix.BASELINE).value()).update();
    }

    public void insertApproved(long versionId,BaselineInput input,BaselineProjection projection,FrozenApprovedBaseline approved) {
        jdbc.sql("""
                INSERT INTO financial.financial_twin_baseline(twin_version_id,schema_version,input_snapshot,forecast_snapshot,created_at,public_id)
                VALUES(:id,2,CAST(:input AS JSONB),CAST(:output AS JSONB),:asOf,:publicId)
                """).param("id",versionId).param("input",mapper.writeValueAsString(Map.of("observation",input,"approvedBaseline",approved)))
                .param("output",mapper.writeValueAsString(projection)).param("asOf",BaselineInputReader.at(input.asOf()))
                .param("publicId",PublicId.generate(PublicId.Prefix.BASELINE).value()).update();
    }

    public void insert(long versionId, BaselineInput input, BaselineProjection projection) {
        jdbc.sql("""
                INSERT INTO financial.financial_twin_baseline(twin_version_id,schema_version,input_snapshot,forecast_snapshot,created_at,public_id)
                VALUES (:id,1,CAST(:input AS JSONB),CAST(:output AS JSONB),:asOf,:publicId)
                """).param("id",versionId).param("input",mapper.writeValueAsString(input)).param("output",mapper.writeValueAsString(projection))
                .param("asOf",BaselineInputReader.at(input.asOf())).param("publicId",PublicId.generate(PublicId.Prefix.BASELINE).value()).update();
    }

    /** Unique (version,type) makes retries immutable, including concurrent retries. */
    public void insertDiagnostic(long versionId, TwinScope scope, BaselineProjection projection, String type) {
        if (scope.storeId()==null) return;
        if (!Set.of("INITIAL_REPORT","DIAGNOSIS").contains(type)) throw new IllegalArgumentException("Unsupported diagnostic type");
        var d=projection.diagnostic();
        var availability = Map.of("currentCashBalance",d.cashBalanceCoverage().name(),"remainingFixedCost",known(d.remainingFixedCost()),
                "taxReserve",known(d.taxReserve()),"availableCash",known(d.availableCash()),"actualCashFlow","INCOMPLETE");
        jdbc.sql("""
                INSERT INTO financial.diagnostic_snapshot(business_id,store_id,twin_version_id,snapshot_type,
                  analysis_start_at,analysis_end_at,transaction_count,recurring_pattern_count,unclassified_count,
                  actual_cash_in,actual_cash_out,actual_net_cash_flow,monthly_average_cash_in,monthly_average_cash_out,
                  cost_structure,current_cash_balance,remaining_fixed_cost,tax_reserve,available_cash,
                  confidence_level,as_of_at,created_at,public_id,availability,diagnostic_basis)
                VALUES (:business,:store,:id,:type,:start,:end,:transactions,:recurring,:unclassified,
                  :cashIn,:cashOut,:net,:averageIn,:averageOut,CAST(:costs AS JSONB),:cash,:fixed,:tax,:available,
                  'LOW',:end,:end,:publicId,CAST(:availability AS JSONB),CAST(:basis AS JSONB))
                ON CONFLICT(twin_version_id,snapshot_type) DO NOTHING
                """).param("business",scope.businessId()).param("store",scope.storeId()).param("id",versionId).param("type",type)
                .param("start",BaselineInputReader.at(d.analysisStart())).param("end",BaselineInputReader.at(d.analysisEnd()))
                .param("transactions",d.transactionCount()).param("recurring",d.recurringPatternCount()).param("unclassified",d.unclassifiedCount())
                .param("cashIn",d.actualCashIn()).param("cashOut",d.actualCashOut()).param("net",d.actualNetCashFlow())
                .param("averageIn",d.monthlyAverageCashIn()).param("averageOut",d.monthlyAverageCashOut())
                .param("costs",mapper.writeValueAsString(projection.costComponents())).param("cash",d.currentCashBalance())
                .param("fixed",d.remainingFixedCost()).param("tax",d.taxReserve()).param("available",d.availableCash())
                .param("publicId",PublicId.generate(PublicId.Prefix.DIAGNOSTIC).value())
                .param("availability",mapper.writeValueAsString(availability)).param("basis",mapper.writeValueAsString(d)).update();
    }
    private static String known(Long amount){return amount==null?"INCOMPLETE":"AVAILABLE";}
}
