package com.ssafy.apseogage.financial.anomaly;

import static org.assertj.core.api.Assertions.*;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.anomaly.infrastructure.AnomalyEvidenceReader;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.Coverage;
import com.ssafy.apseogage.financial.twin.domain.BaselineProjection.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class,RedisTestSupport.class})
class AnomalyEvidenceReaderTest {
    @Autowired TwinVersionWriter writer;
    @Autowired AnomalyEvidenceReader reader;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired Clock clock;

    @Test void sharedPlannedReceiptCannotBeUsedAsAStoreForecast() {
        var fixture=forecastWithScheduledReceipt(true);
        assertThat(reader.read(fixture.scope(),fixture.version(),clock.instant()).priorForecast()).isNull();
    }

    @Test void explicitlyStoreOwnedReceiptRetainsItsFrozenForecast() {
        var fixture=forecastWithScheduledReceipt(false);
        assertThat(reader.read(fixture.scope(),fixture.version(),clock.instant()).priorForecast()).isEqualTo(1000000L);
    }

    private record Fixture(TwinScope scope,long version) {}

    private Fixture forecastWithScheduledReceipt(boolean shared) {
        long business=2000000+Math.floorMod(UUID.randomUUID().getMostSignificantBits(),100000000);
        var scope=new TwinScope(business,business+1);
        var month=YearMonth.from(clock.instant().atZone(AnomalyEvidenceReader.KST)).minusMonths(1);
        var capturedAt=month.atDay(1).atStartOfDay(AnomalyEvidenceReader.KST).minusDays(1).toInstant();
        String eventId=PublicId.generate(PublicId.Prefix.CASH_FLOW_EVENT).value();
        jdbc.update("""
          INSERT INTO financial.cash_flow_event(business_id,store_id,event_type,direction,amount,flow_status,
            expected_at,category,source_type,affects_cash_balance,is_excluded,is_one_time,classification_source,
            user_confirmed,review_status,public_id,created_at,updated_at)
          VALUES(?,?,'USER_PLANNED','IN',1000000,'PLANNED',?,'OTHER','USER',true,false,true,
            'USER_INPUT',true,'NONE',?,?,?)
          """,business,shared?null:scope.storeId(),month.atDay(15).atStartOfDay(AnomalyEvidenceReader.KST).toOffsetDateTime(),
                eventId,AnomalyEvidenceReader.at(capturedAt),AnomalyEvidenceReader.at(capturedAt));
        long version=writer.create(scope,"INITIAL_SYNC").twinVersionId();
        // Supply a valid pre-month frozen forecast; the query under test must decide whether its
        // captured source ownership is eligible, independently of forecast training availability.
        var months=new ArrayList<MonthlyBaseline>();
        var costs=new ArrayList<OperatingExpense>();
        for(int i=0;i<12;i++) {
            String key=month.plusMonths(i).toString();
            months.add(new MonthlyBaseline(key,0L,0L,0L,1000000L,0L,1000000L,0L,
                    new DataStatus(Coverage.AVAILABLE,Coverage.AVAILABLE,Coverage.AVAILABLE),"LOW",List.of()));
            costs.add(new OperatingExpense(key,0L,Coverage.AVAILABLE,List.of(),List.of()));
        }
        var basis=new ForecastBasis(capturedAt,month.toString(),"test","test",new TrainingPeriod(null,null),
                "test",List.of(),"test","STORE_AND_SHARED_OBSERVED_POS",
                new DataQuality(Coverage.AVAILABLE,true,Coverage.AVAILABLE,Coverage.AVAILABLE),List.of());
        var projection=new BaselineProjection(basis,months,List.of(),costs,List.of(),null);
        jdbc.update("UPDATE financial.financial_twin_version SET as_of_at=? WHERE twin_version_id=?",
                AnomalyEvidenceReader.at(capturedAt),version);
        jdbc.update("""
                UPDATE financial.financial_twin_baseline SET schema_version=2,forecast_snapshot=?::jsonb,
                  input_snapshot=jsonb_build_object('observation',input_snapshot,
                    'approvedBaseline',jsonb_build_object('readiness',jsonb_build_object('monthly',true)))
                WHERE twin_version_id=?
                """,
                json.writeValueAsString(projection),version);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin_cash_flow WHERE twin_version_id=? AND source_public_id=?",
                Long.class,version,eventId)).isEqualTo(1);
        return new Fixture(scope,version);
    }
}
