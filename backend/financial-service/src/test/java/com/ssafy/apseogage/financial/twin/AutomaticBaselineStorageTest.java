package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.twin.application.*;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinBaselineRepository;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest @ActiveProfiles("test") @Import({PostgresTestSupport.class,RedisTestSupport.class})
class AutomaticBaselineStorageTest {
    @Autowired TwinVersionWriter writer;
    @Autowired TwinBaselineRepository baselines;
    @Autowired TwinSnapshotService snapshots;
    @Autowired JdbcTemplate jdbc;
    @Autowired tools.jackson.databind.ObjectMapper json;

    @Test void explicitAnalysisFreezesBlockedSchemaThreeWithoutConsentAndRetryKeepsFirstContext() {
        long id=3_000_000+Math.floorMod(UUID.randomUUID().getMostSignificantBits(),1_000_000);
        var scope=new TwinScope(id,id);var key=UUID.randomUUID();var context=new TwinCaptureContext(7,"automatic-storage",100);
        var first=writer.create(scope,"INITIAL_SYNC",key,context);
        var estimate=baselines.estimated(first.twinVersionId());
        assertThat(estimate).as("Explicit analysis without approval freezes automatic evidence, even when blocked").isPresent();
        assertThat(estimate.orElseThrow().readiness().monthly()).isFalse();
        assertThat(estimate.orElseThrow().readiness().limitations()).contains("SOURCE_DOCUMENT_MISSING");
        assertThat(baselines.approved(first.twinVersionId())).isEmpty();
        var stored=json.readTree(jdbc.queryForObject("SELECT input_snapshot::text FROM financial.financial_twin_baseline WHERE twin_version_id=?",String.class,first.twinVersionId()));
        assertThat(stored.has("observation")).isTrue();assertThat(stored.has("approvedBaseline")).isFalse();
        assertThat(stored.path("estimatedBaseline").toString()).doesNotContain("confirmations","confirmedAt","approvedByUserId");
        assertThat(writer.create(scope,"INITIAL_SYNC",key,new TwinCaptureContext(7,"retry",999))).isEqualTo(first);
        assertThat(baselines.estimated(first.twinVersionId())).isEqualTo(estimate);
        assertThat(snapshots.find(id,id,first.versionNo()).orElseThrow().estimatedBaseline()).isEqualTo(estimate.orElseThrow());
    }
}
