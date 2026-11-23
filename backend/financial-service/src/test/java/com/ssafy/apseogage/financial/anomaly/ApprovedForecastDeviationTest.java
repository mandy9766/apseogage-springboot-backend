package com.ssafy.apseogage.financial.anomaly;

import static org.assertj.core.api.Assertions.assertThat;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.anomaly.application.AnomalyDetectionService;
import com.ssafy.apseogage.financial.anomaly.infrastructure.AnomalyEvidenceReader;
import com.ssafy.apseogage.financial.outbox.application.OutboxAppender;
import com.ssafy.apseogage.financial.twin.application.*;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineAssumptions.*;
import com.ssafy.apseogage.financial.twin.infrastructure.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

/** Uses the normal observation -> approval -> frozen forecast -> next Twin path, without editing JSON. */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class ApprovedForecastDeviationTest {
    private static final ZoneId KST = AnomalyEvidenceReader.KST;
    private static final Instant CAPTURED = Instant.parse("2026-07-31T03:00:00Z");
    private static final Instant COMPLETE = Instant.parse("2026-08-31T15:00:00Z");
    @Autowired ApplicationContext beans;
    @Autowired JdbcTemplate jdbc;
    @Autowired TwinBaselineRepository baselines;
    @Autowired AnomalyEvidenceReader reader;

    @Test void approvedComputationWithIncompleteObservationEmitsDeviationAndPreservesForecast() {
        var fixture = seed(true, CAPTURED);
        var frozenBefore = frozen(fixture.version());
        var projection = baselines.find(fixture.version()).orElseThrow();
        assertThat(projection.forecastBasis().dataQuality().cashCoverage()).isEqualTo(BaselineInput.Coverage.INCOMPLETE);
        assertThat(baselines.approved(fixture.version()).orElseThrow().readiness().monthly()).isTrue();
        var august = projection.monthlyBaseline().stream().filter(m -> m.month().equals("2026-08")).findFirst().orElseThrow();
        long expected = august.cashIn() - august.cashOut();
        assertThat(expected).isPositive();
        completeCollection(fixture.scope(), true);
        var next = writer(COMPLETE).create(fixture.scope(), "INCREMENTAL_SYNC");
        assertThat(reader.read(fixture.scope(), next.twinVersionId(), COMPLETE).priorForecast()).isEqualTo(expected);
        assertThat(deviations(fixture.scope())).isEqualTo(1);
        assertThat(frozen(fixture.version())).isEqualTo(frozenBefore);
    }

    @Test void incompleteActualCollectionDoesNotEmitDeviation() {
        var fixture = seed(true, CAPTURED);
        completeCollection(fixture.scope(), false);
        writer(COMPLETE).create(fixture.scope(), "INCREMENTAL_SYNC");
        assertThat(deviations(fixture.scope())).isZero();
    }

    @Test void approvalWithUnconfirmedReceiptsIsNotAUsableForecast() {
        var fixture = seed(false, CAPTURED);
        assertThat(baselines.approved(fixture.version()).orElseThrow().readiness().monthly()).isFalse();
        completeCollection(fixture.scope(), true);
        var next = writer(COMPLETE).create(fixture.scope(), "INCREMENTAL_SYNC");
        assertThat(reader.read(fixture.scope(), next.twinVersionId(), COMPLETE).priorForecast()).isNull();
        assertThat(deviations(fixture.scope())).isZero();
    }

    @Test void forecastApprovedAfterMonthStartedCannotExplainThatMonth() {
        var fixture = seed(true, Instant.parse("2026-08-01T03:00:00Z"));
        completeCollection(fixture.scope(), true);
        var next = writer(COMPLETE).create(fixture.scope(), "INCREMENTAL_SYNC");
        assertThat(reader.read(fixture.scope(), next.twinVersionId(), COMPLETE).priorForecast()).isNull();
        assertThat(deviations(fixture.scope())).isZero();
    }

    private record Fixture(TwinScope scope, long version) {}
    private Fixture seed(boolean ready, Instant captured) {
        long business = 2000000 + Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 100000000);
        var scope = new TwinScope(business, business + 1);
        var at = captured.atOffset(ZoneOffset.UTC);
        long source = jdbc.queryForObject("""
            INSERT INTO financial.data_source(business_id,store_id,source_type,connection_status,is_mock,public_id,
              provides_item_level_sales,provider,created_at,updated_at)
            VALUES(?,?,'POS','DISCONNECTED',true,?,false,'TOSS_PLACE',?,?) RETURNING data_source_id
            """, Long.class, business, scope.storeId(), "ds_" + UUID.randomUUID(), at, at);
        jdbc.update("""
            INSERT INTO financial.financial_account(business_id,store_id,data_source_id,current_balance,is_primary,verification_status,created_at,updated_at)
            VALUES(?,?,?,100000,false,'VERIFIED',?,?)
            """, business, scope.storeId(), source, at, at);
        var day = captured.atZone(KST).toLocalDate();
        for (int i = 1; i <= 31; i++) {
            var sale = day.minusDays(i);
            jdbc.update("""
                INSERT INTO financial.pos_daily_sales(sales_date,day_of_week,is_business_day,payment_method,gross_sales_amount,
                  cancel_amount,refund_amount,net_sales_amount,order_count,created_at,updated_at,business_id,data_source_id,store_id)
                VALUES(?,?,true,'CASH',1000,0,0,1000,1,?,?,?,?,?)
                """, sale, sale.getDayOfWeek().name(), at.minusDays(i), at.minusDays(i), business, source, scope.storeId());
        }
        var writer = writer(captured);
        writer.create(scope, "INITIAL_SYNC");
        var base = YearMonth.from(day);
        var input = new ApprovedBaselineAssumptions(1, base.atDay(1), base.plusMonths(11).atEndOfMonth(),
                new Revenue(SourceScope.POS_ONLY, true, null, Map.of(), List.of(), new CurrentDay(day, 0L)),
                List.of(), List.of(new ReceiptTerm("cash", BigDecimal.ONE, 0, BigDecimal.ZERO)), List.of(),
                new Confirmations(Confirmation.NONE, ready ? Confirmation.CONFIRMED : Confirmation.UNKNOWN,
                        Confirmation.NONE, Confirmation.NONE, Confirmation.NONE, Confirmation.CONFIRMED, Confirmation.CONFIRMED), 0L);
        new TwinAssumptionService(writer).save(scope, 7, 1, UUID.randomUUID(), 0, input, "forecast-regression");
        long version = jdbc.queryForObject("""
            SELECT v.twin_version_id FROM financial.financial_twin_version v JOIN financial.financial_twin t USING(financial_twin_id)
            WHERE t.business_id=? AND v.version_no=2
            """, Long.class, business);
        return new Fixture(scope, version);
    }
    private void completeCollection(TwinScope scope, boolean complete) {
        jdbc.update("""
            INSERT INTO financial.data_source(business_id,store_id,source_type,connection_status,is_mock,public_id,
              provides_item_level_sales,provider,collection_start_at,collection_end_at,created_at,updated_at)
            VALUES(?,?,'BANK_ACCOUNT','CONNECTED',true,?,false,'SSAFY_FINANCE',?,?,?,?)
            """, scope.businessId(), scope.storeId(), "ds_" + UUID.randomUUID(),
                LocalDate.of(2026,8,complete ? 1 : 2).atStartOfDay(KST).toOffsetDateTime(),
                COMPLETE.atOffset(ZoneOffset.UTC), CAPTURED.atOffset(ZoneOffset.UTC), COMPLETE.atOffset(ZoneOffset.UTC));
    }
    private long deviations(TwinScope scope) {
        return jdbc.queryForObject("""
            SELECT count(*) FROM financial.outbox_event WHERE business_id=? AND event_type='ANOMALY_DETECTED'
              AND payload->>'alertType'='FORECAST_DEVIATION'
            """, Long.class, scope.businessId());
    }
    private String frozen(long version) {
        return jdbc.queryForObject("SELECT forecast_snapshot::text FROM financial.financial_twin_baseline WHERE twin_version_id=?", String.class, version);
    }
    private TwinVersionWriter writer(Instant instant) {
        return new TwinVersionWriter(beans.getBean(TwinRepository.class), beans.getBean(CashBalanceReader.class),
                beans.getBean(DebtBalanceReader.class), beans.getBean(TwinCoverageReader.class), Clock.fixed(instant, KST),
                beans.getBean(TwinInputStateReader.class), beans.getBean(OutboxAppender.class), beans.getBean(PlatformTransactionManager.class),
                beans.getBean(TwinBaselineWriter.class), beans.getBean(TwinAssumptionRepository.class), beans.getBean(AnomalyDetectionService.class));
    }
}
