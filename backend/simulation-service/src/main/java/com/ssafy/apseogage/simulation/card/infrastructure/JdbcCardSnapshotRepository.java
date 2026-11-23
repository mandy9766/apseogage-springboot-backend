package com.ssafy.apseogage.simulation.card.infrastructure;

import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;

/** Explicit column mapping preserves legacy metadata without exposing a public DTO. */
@Repository
public class JdbcCardSnapshotRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public JdbcCardSnapshotRepository(DataSource source) { jdbc = new NamedParameterJdbcTemplate(source); }

    public List<CardSnapshot> findAll(long versionId) {
        return jdbc.query("SELECT * FROM simulation.scenario_card WHERE scenario_version_id=:version ORDER BY scenario_card_id",
                Map.of("version",versionId), (rs, row) -> {
            long id = rs.getLong("scenario_card_id");
            return CardSnapshot.builder()
                    .cardId(rs.getString("public_id"))
                    .presetId(rs.getString("preset_id"))
                    .category(rs.getString("category"))
                    .kind(rs.getString("kind"))
                    .actionType(rs.getString("action_type"))
                    .title(rs.getString("title"))
                    .status(rs.getString("status"))
                    .source(rs.getString("source"))
                    .locked(rs.getBoolean("locked"))
                    .enabled(rs.getBoolean("enabled"))
                    .userConfirmed(rs.getBoolean("user_confirmed"))
                    .createdAt(rs.getObject("created_at", OffsetDateTime.class))
                    .updatedAt(rs.getObject("updated_at", OffsetDateTime.class))
                    .scheduleMode(rs.getString("schedule_mode"))
                    .creationMethod(rs.getString("creation_method"))
                    .aiImpactSummary(rs.getString("ai_impact_summary"))
                    .aiSummaryStatus(rs.getString("ai_summary_status"))
                    .allowedMonthStart(rs.getObject("allowed_month_start", LocalDate.class))
                    .allowedMonthEnd(rs.getObject("allowed_month_end", LocalDate.class))
                    .guidanceSnapshot(rs.getString("guidance_snapshot"))
                    .runDurationMonths(rs.getObject("run_duration_months", Integer.class))
                    .effects(effects(id)).executionMonths(executionMonths(id)).allowedMonths(allowedMonths(id)).build();
        });
    }
    private List<CardEffectSnapshot> effects(long cardId) {
        return jdbc.query("SELECT * FROM simulation.scenario_card_effect WHERE scenario_card_id=:card ORDER BY display_order,card_effect_id",
                Map.of("card",cardId), (rs,row) -> CardEffectSnapshot.builder()
                    .effectId(rs.getString("public_id"))
                    .name(rs.getString("name"))
                    .direction(rs.getString("direction"))
                    .effectType(rs.getString("effect_type"))
                    .inputMode(rs.getString("input_mode"))
                    .valueType(rs.getString("value_type"))
                    .unit(rs.getString("unit"))
                    .amount(rs.getObject("amount", Long.class))
                    .rate(rs.getObject("rate", BigDecimal.class))
                    .minimumValue(rs.getObject("minimum_value", BigDecimal.class))
                    .maximumValue(rs.getObject("maximum_value", BigDecimal.class))
                    .recurrence(rs.getString("recurrence"))
                    .paymentTerms(rs.getString("payment_terms"))
                    .startOffsetMonth(rs.getObject("start_offset_month", Integer.class))
                    .durationMonths(rs.getObject("duration_months", Integer.class))
                    .displayOrder(rs.getInt("display_order"))
                    .createdAt(rs.getObject("created_at", OffsetDateTime.class))
                    .effectSource(rs.getString("effect_source"))
                    .userConfirmed(rs.getBoolean("user_confirmed"))
                    .periodAnchor(rs.getString("period_anchor"))
                    .effectRole(rs.getString("effect_role"))
                    .enabled(rs.getObject("enabled", Boolean.class))
                    .valueDirection(rs.getString("value_direction"))
                    .valueOperation(rs.getString("value_operation"))
                    .rateBasis(rs.getString("rate_basis"))
                    .scopeType(rs.getString("scope_type"))
                    .scopeReferenceKey(rs.getString("scope_reference_key"))
                    .changeCause(rs.getString("change_cause"))
                    .costLink(rs.getString("cost_link")).build());
    }
    private List<CardSnapshot.ExecutionMonth> executionMonths(long cardId) {
        return jdbc.query("SELECT * FROM simulation.scenario_card_execution_month WHERE scenario_card_id=:card ORDER BY display_order,execution_month",
                Map.of("card",cardId), (rs,row) -> new CardSnapshot.ExecutionMonth(
                    YearMonth.from(rs.getObject("execution_month",LocalDate.class)),rs.getString("selection_source"),
                    rs.getBoolean("is_confirmed"),rs.getObject("confirmed_at",OffsetDateTime.class),
                    rs.getString("placement_reason"),rs.getInt("display_order"),rs.getObject("created_at",OffsetDateTime.class)));
    }
    private List<CardSnapshot.AllowedMonth> allowedMonths(long cardId) {
        return jdbc.query("SELECT * FROM simulation.scenario_card_allowed_month WHERE scenario_card_id=:card ORDER BY allowed_month",
                Map.of("card",cardId), (rs,row) -> new CardSnapshot.AllowedMonth(
                    YearMonth.from(rs.getObject("allowed_month",LocalDate.class)),rs.getObject("created_at",OffsetDateTime.class)));
    }
    /** Only inserts a new snapshot. Existing card/effect/month rows are never updated or deleted. */
    public void insert(long versionId, CardSnapshot card, OffsetDateTime now) {
        var params = new MapSqlParameterSource("parent",versionId);
        params.addValue("cardId",card.cardId());
        params.addValue("presetId",card.presetId());
        params.addValue("category",card.category());
        params.addValue("kind",card.kind());
        params.addValue("actionType",card.actionType());
        params.addValue("title",card.title());
        params.addValue("status",card.status());
        params.addValue("source",card.source());
        params.addValue("locked",card.locked());
        params.addValue("enabled",card.enabled());
        params.addValue("userConfirmed",card.userConfirmed());
        params.addValue("createdAt",card.createdAt());
        params.addValue("updatedAt",card.updatedAt());
        params.addValue("scheduleMode",card.scheduleMode());
        params.addValue("creationMethod",card.creationMethod());
        params.addValue("aiImpactSummary",card.aiImpactSummary());
        params.addValue("aiSummaryStatus",card.aiSummaryStatus());
        params.addValue("allowedMonthStart",card.allowedMonthStart());
        params.addValue("allowedMonthEnd",card.allowedMonthEnd());
        params.addValue("guidanceSnapshot",card.guidanceSnapshot());
        params.addValue("runDurationMonths",card.runDurationMonths());
        Long id = jdbc.queryForObject("""
                INSERT INTO simulation.scenario_card (scenario_version_id,public_id,preset_id,category,kind,action_type,title,status,source,locked,enabled,user_confirmed,created_at,updated_at,schedule_mode,creation_method,ai_impact_summary,ai_summary_status,allowed_month_start,allowed_month_end,guidance_snapshot,run_duration_months)
                VALUES (:parent,:cardId,:presetId,:category,:kind,:actionType,:title,:status,:source,:locked,:enabled,:userConfirmed,:createdAt,:updatedAt,:scheduleMode,:creationMethod,:aiImpactSummary,:aiSummaryStatus,:allowedMonthStart,:allowedMonthEnd,CAST(:guidanceSnapshot AS jsonb),:runDurationMonths) RETURNING scenario_card_id
                """, params, Long.class);
        for (CardEffectSnapshot effect : card.effects()) insertEffect(id,effect);
        for (var month : card.executionMonths()) {
            jdbc.update("""
                INSERT INTO simulation.scenario_card_execution_month
                (scenario_card_id,execution_month,selection_source,created_at,is_confirmed,confirmed_at,placement_reason,display_order)
                VALUES(:card,:month,:source,:created,:confirmed,:confirmedAt,:reason,:position)
                """,new MapSqlParameterSource("card",id).addValue("month",month.month().atDay(1))
                    .addValue("source",month.selectionSource()).addValue("created",month.createdAt()==null?now:month.createdAt())
                    .addValue("confirmed",month.confirmed()).addValue("confirmedAt",month.confirmedAt())
                    .addValue("reason",month.placementReason()).addValue("position",month.displayOrder()));
        }
        for (var month : card.allowedMonths()) {
            jdbc.update("""
                INSERT INTO simulation.scenario_card_allowed_month(scenario_card_id,allowed_month,created_at)
                VALUES(:card,:month,:created)
                """, new MapSqlParameterSource("card",id).addValue("month",month.month().atDay(1))
                    .addValue("created",month.createdAt()==null?now:month.createdAt()));
        }
    }
    private void insertEffect(long cardId, CardEffectSnapshot effect) {
        var params = new MapSqlParameterSource("parent",cardId);
        params.addValue("effectId",effect.effectId());
        params.addValue("name",effect.name());
        params.addValue("direction",effect.direction());
        params.addValue("effectType",effect.effectType());
        params.addValue("inputMode",effect.inputMode());
        params.addValue("valueType",effect.valueType());
        params.addValue("unit",effect.unit());
        params.addValue("amount",effect.amount());
        params.addValue("rate",effect.rate());
        params.addValue("minimumValue",effect.minimumValue());
        params.addValue("maximumValue",effect.maximumValue());
        params.addValue("recurrence",effect.recurrence());
        params.addValue("paymentTerms",effect.paymentTerms());
        params.addValue("startOffsetMonth",effect.startOffsetMonth());
        params.addValue("durationMonths",effect.durationMonths());
        params.addValue("displayOrder",effect.displayOrder());
        params.addValue("createdAt",effect.createdAt());
        params.addValue("effectSource",effect.effectSource());
        params.addValue("userConfirmed",effect.userConfirmed());
        params.addValue("periodAnchor",effect.periodAnchor());
        params.addValue("effectRole",effect.effectRole());
        params.addValue("enabled",effect.enabled());
        params.addValue("valueDirection",effect.valueDirection());
        params.addValue("valueOperation",effect.valueOperation());
        params.addValue("rateBasis",effect.rateBasis());
        params.addValue("scopeType",effect.scopeType());
        params.addValue("scopeReferenceKey",effect.scopeReferenceKey());
        params.addValue("changeCause",effect.changeCause());
        params.addValue("costLink",effect.costLink());
        jdbc.update("""
                INSERT INTO simulation.scenario_card_effect (scenario_card_id,public_id,name,direction,effect_type,input_mode,value_type,unit,amount,rate,minimum_value,maximum_value,recurrence,payment_terms,start_offset_month,duration_months,display_order,created_at,effect_source,user_confirmed,period_anchor,effect_role,enabled,value_direction,value_operation,rate_basis,scope_type,scope_reference_key,change_cause,cost_link)
                VALUES (:parent,:effectId,:name,:direction,:effectType,:inputMode,:valueType,:unit,:amount,:rate,:minimumValue,:maximumValue,:recurrence,CAST(:paymentTerms AS jsonb),:startOffsetMonth,:durationMonths,:displayOrder,:createdAt,:effectSource,:userConfirmed,:periodAnchor,:effectRole,:enabled,:valueDirection,:valueOperation,:rateBasis,:scopeType,:scopeReferenceKey,:changeCause,CAST(:costLink AS jsonb))
                """,params);
    }
}
