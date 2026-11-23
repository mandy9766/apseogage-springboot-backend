package com.ssafy.apseogage.financial.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.transaction.domain.DocumentedSettlementNormalizer.Statement;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** 시드 정산 설명은 내부 ID 가 아니라 사람이 읽는 문구다 (2026-09-26 demo-realism-polish §1). */
class DocumentedSettlementNormalizerTest {

    @ParameterizedTest
    @CsvSource({
        "CARD,CARD_SETTLEMENT,2026-09-14,2026-09-14,카드매출 정산 (9/14 판매분)",
        "DELIVERY,DELIVERY_SETTLEMENT,2026-09-14,2026-09-20,배달앱 정산 (9/14~9/20 판매분)",
        "DELIVERY,DELIVERY_SETTLEMENT,2026-09-01,2026-09-01,배달앱 정산 (9/1 판매분)",
        "CARD,CARD_SETTLEMENT,2026-09-28,2026-10-04,카드매출 정산 (9/28~10/4 판매분)",
    })
    @DisplayName("채널과 판매 기간으로 설명을 만들고 원본 ID 는 metadata 에 남긴다")
    void describesChannelAndSalesPeriod(String channel, SourceRecordType type, LocalDate from, LocalDate to, String expected) {
        var statement = new Statement("stl-x-1", channel, from, to, 100_000L, 2_500L, 97_500L,
                to.plusDays(3), "2.2.20260926", "hash");

        var event = new DocumentedSettlementNormalizer(type)
                .normalize(new SourceRecordRef(1L, 2L, 3L, type), statement);

        assertThat(event.description()).isEqualTo(expected);
        assertThat(event.eventMetadata()).containsEntry("sourceRef", "stl-x-1");
        assertThat(event.amount()).isEqualTo(97_500L);
    }

    @ParameterizedTest
    @CsvSource({"OTHER,2026-09-14,2026-09-14,정산 (9/14 판매분)", "OTHER,2026-09-14,2026-09-20,정산 (9/14~9/20 판매분)"})
    @DisplayName("모르는 채널은 채널 이름 없이 정산으로 적는다")
    void unknownChannelFallsBackToPlainSettlement(String channel, LocalDate from, LocalDate to, String expected) {
        assertThat(DocumentedSettlementNormalizer.description(new Statement("stl-x-2", channel, from, to,
                1L, 0L, 1L, to, "v", "h"))).isEqualTo(expected);
    }
}
