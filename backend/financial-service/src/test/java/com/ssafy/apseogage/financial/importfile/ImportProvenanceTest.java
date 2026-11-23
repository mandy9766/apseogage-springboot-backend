package com.ssafy.apseogage.financial.importfile;

import com.ssafy.apseogage.financial.importfile.domain.ImportProvenance;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ImportProvenanceTest {
    @Test void fixtureRequiresVersionAndLowercaseManifestDigest() {
        assertThatThrownBy(() -> new ImportProvenance("TEST_FIXTURE", "", "a".repeat(64))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ImportProvenance("TEST_FIXTURE", "v1", "A".repeat(64))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ImportProvenance("REAL", null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new ImportProvenance("TEST_FIXTURE", "v1", "a".repeat(64)).kind()).isEqualTo("TEST_FIXTURE");
    }
    @Test void replayCannotChangeOriginOrDataset() {
        var fixture = new ImportProvenance("TEST_FIXTURE", "v1", "a".repeat(64));
        assertThatThrownBy(() -> fixture.requireSame(ImportProvenance.userFile())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fixture.requireSame(new ImportProvenance("TEST_FIXTURE", "v2", "a".repeat(64)))).isInstanceOf(IllegalArgumentException.class);
        assertThatCode(() -> fixture.requireSame(fixture)).doesNotThrowAnyException();
    }
    @Test void crossFileOverlapCannotEraseFixtureLineage() {
        var fixture=new ImportProvenance("TEST_FIXTURE","v1","a".repeat(64));
        assertThat(fixture.canShareObservation(ImportProvenance.userFile())).isFalse();
        assertThat(ImportProvenance.userFile().canShareObservation(fixture)).isFalse();
        assertThat(ImportProvenance.unknown().canShareObservation(fixture)).isFalse();
        assertThat(fixture.canShareObservation(fixture)).isTrue();
        assertThat(ImportProvenance.unknown().canShareObservation(ImportProvenance.userFile())).isTrue();
    }
}
