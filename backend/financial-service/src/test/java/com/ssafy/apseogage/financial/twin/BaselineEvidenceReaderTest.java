package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.infrastructure.BaselineEvidenceReader;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class,RedisTestSupport.class})
class BaselineEvidenceReaderTest {
    @Autowired BaselineEvidenceReader reader;
    @Test void absentDocumentsAreUnknownRatherThanZero() {
        var evidence=reader.read(new TwinScope(982001,982002L),Instant.now());
        assertThat(evidence.origins()).isEmpty();
        assertThat(evidence.blockers()).contains("SOURCE_DOCUMENT_MISSING");
        assertThat(evidence.posCompleteDays()).isEmpty();
        assertThat(evidence.bankComplete()).isFalse();
        assertThat(evidence.cardComplete()).isFalse();
        assertThat(evidence.settlementComplete()).isFalse();
        assertThat(evidence.taxNotices()).isEmpty();
    }
}
