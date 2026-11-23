package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceListLoader;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 파일 소스는 실시간 연동이 아니다 — DS-01 이 FILE 로 보여야 한다 (Spec 2026-09-25-demo-rehearsal-fixes §4). */
class DataSourceFileExposureTest {
    private final DataSourceAssembler assembler = new DataSourceAssembler();

    @Test void posStandardFileIsExposedAsFileWithItsLastImportSuccess() {
        Instant imported = Instant.parse("2026-09-25T01:00:00Z");
        var view = view(source("POS", "POS_STANDARD_FILE", false, imported));

        assertThat(view.adapterMode()).isEqualTo(AdapterExposure.FILE);
        assertThat(view.lastSucceededAt()).isEqualTo(imported);
        assertThat(view.seedVersion()).isNull();
    }

    /** 시드로 만든 소스는 파일이라도 MOCK 이 우선이다 — 기존 규칙 그대로. */
    @Test void mockStillWinsOverTheFileProvider() {
        var source = source("POS", "POS_STANDARD_FILE", true, null);
        when(source.seedVersion()).thenReturn("2.2.20260925");

        assertThat(view(source).adapterMode()).isEqualTo(AdapterExposure.MOCK);
    }

    @Test void deliverySettlementFileKeepsFileAndRealProvidersStayReal() {
        assertThat(view(source("DELIVERY_SETTLEMENT", "DELIVERY_SETTLEMENT_FILE", false, null)).adapterMode())
                .isEqualTo(AdapterExposure.FILE);
        assertThat(view(source("POS", "TOSS_PLACE", false, null)).adapterMode()).isEqualTo(AdapterExposure.REAL);
    }

    private DataSourceView view(DataSourceEntity source) {
        var rows = new DataSourceListLoader.Rows(List.of(source), Map.of(), Map.of(), Map.of(), Map.of());
        return assembler.assembleOne(source, rows, LocalDate.of(2023, 9, 25)).orElseThrow();
    }

    private DataSourceEntity source(String type, String provider, boolean mock, Instant lastSuccess) {
        var source = mock(DataSourceEntity.class);
        when(source.dataSourceId()).thenReturn(1L);
        when(source.publicId()).thenReturn("ds_01M2QH1XQZ0RG3K6NK4A7HT523");
        when(source.sourceType()).thenReturn(type);
        when(source.connectionStatus()).thenReturn("DISCONNECTED");
        when(source.provider()).thenReturn(provider);
        when(source.mock()).thenReturn(mock);
        when(source.lastSuccessAt()).thenReturn(lastSuccess);
        return source;
    }
}
