package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import com.ssafy.apseogage.financial.datasource.domain.SourceKind;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationRepository;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceListLoader;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceRepository;
import com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class DataSourceSeedReadinessTest {
    private final DataSourceAssembler assembler = new DataSourceAssembler();

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void rejectsNewMockWithoutSeedBeforeWriting(String seed) {
        var sources = mock(DataSourceRepository.class);
        var verifications = mock(AccountVerificationRepository.class);
        var bindings = mock(ProviderBusinessBinding.class);
        var creator = new DataSourceCreator(sources, verifications, Clock.systemUTC(), bindings);
        var command = new DataSourceConnectService.ConnectCommand(1L, 1L, null,
                SourceKind.LOAN, AdapterExposure.MOCK, ProviderCode.MOCK, null, false, seed, "seed-test");

        assertThatThrownBy(() -> creator.create(command)).isInstanceOfSatisfying(
                BusinessException.class, error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
        verifyNoInteractions(sources, verifications, bindings);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    void malformedMockIsReportedWithoutBreakingValidSources(String seed) {
        var malformed = source(1L, "ds_01M2QH1XQZ0RG3K6NK4A7HT523", seed);
        var valid = source(2L, "ds_01M2QH1XQZ0RG3K6NK4A7HT524", "1.1.0");
        var rows = new DataSourceListLoader.Rows(List.of(malformed, valid),
                Map.of(), Map.of(), Map.of(), Map.of());

        var result = assembler.assemble(rows, LocalDate.of(2026, 9, 18));

        assertThat(result.views()).singleElement().satisfies(view -> {
            assertThat(view.dataSourceId()).isEqualTo(valid.publicId());
            assertThat(view.seedVersion()).isEqualTo("1.1.0");
        });
        assertThat(assembler.readinessOf(result.views(), result.excludedCount()).missing())
                .contains("표시할 수 없는 소스 1건");
        assertThat(assembler.assembleOne(malformed, rows, LocalDate.of(2023, 9, 18))).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void malformedMockDoesNotMakeAnalysisReady(String seed) {
        var rows = new DataSourceListLoader.Rows(List.of(source(1L, "ds_invalid", seed)),
                Map.of(), Map.of(), Map.of(), Map.of());
        var result = assembler.assemble(rows, LocalDate.of(2026, 9, 18));
        assertThat(assembler.readinessOf(result.views(), result.excludedCount()).ready()).isFalse();
    }

    private DataSourceEntity source(long id, String publicId, String seed) {
        var source = mock(DataSourceEntity.class);
        when(source.dataSourceId()).thenReturn(id);
        when(source.publicId()).thenReturn(publicId);
        when(source.sourceType()).thenReturn("BANK_ACCOUNT");
        when(source.connectionStatus()).thenReturn("CONNECTED");
        when(source.mock()).thenReturn(true);
        when(source.seedVersion()).thenReturn(seed);
        return source;
    }
}
