package com.ssafy.apseogage.financial.heldcard;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.ssafy.apseogage.financial.datasource.application.HeldCardQueryService;
import com.ssafy.apseogage.financial.heldcard.application.*;
import com.ssafy.apseogage.financial.integration.domain.HeldCardPort;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import tools.jackson.databind.ObjectMapper;

class HeldCardCollectionTest {
    HeldCardQueryService query;
    HeldCardEvidenceWriter writer;
    HeldCardCollector collector;
    HeldCardEvidenceWriter.Fence fence;
    @BeforeEach void setup() {
        query=mock(HeldCardQueryService.class);writer=mock(HeldCardEvidenceWriter.class);
        when(query.forBusiness(2L)).thenReturn(query);
        when(query.forSource(any())).thenReturn(query);
        fence=new HeldCardEvidenceWriter.Fence(1,2,3,4L,"worker",1,Instant.EPOCH,"biz",Instant.EPOCH,"C".repeat(43));
        when(writer.capture(1,"worker")).thenReturn(fence);
        when(writer.transactions(eq(fence),anyList())).thenReturn(new HeldCardEvidenceWriter.Written(0,0));
        when(writer.bills(eq(fence),anyList())).thenReturn(new HeldCardEvidenceWriter.Written(0,0));
        collector=new HeldCardCollector(query,writer,new ObjectMapper(),new com.ssafy.apseogage.financial.sync.application.SyncWorkerProperties(null,null,null));
    }
    @Test void fullAcceptedRangeIsChunkedAt31DaysAnd12Months() {
        var days=new ArrayList<List<LocalDate>>();var months=new ArrayList<List<YearMonth>>();
        when(query.transactions(eq(2L),eq(fence.cardToken()),any(),any())).thenAnswer(a->{days.add(List.of(a.getArgument(2),a.getArgument(3)));return new HeldCardPort.TransactionPage(fence.cardToken(),0,List.of());});
        when(query.bills(eq(2L),eq(fence.cardToken()),any(),any())).thenAnswer(a->{months.add(List.of(a.getArgument(2),a.getArgument(3)));return List.of();});
        collector.collect(1,"worker",LocalDate.of(2025,1,1),LocalDate.of(2026,2,1));
        assertThat(days).hasSize(13);assertThat(days.getFirst()).containsExactly(LocalDate.of(2025,1,1),LocalDate.of(2025,1,31));
        assertThat(days.getLast().getLast()).isEqualTo(LocalDate.of(2026,2,1));
        assertThat(months).containsExactly(List.of(YearMonth.of(2025,1),YearMonth.of(2025,12)),List.of(YearMonth.of(2026,1),YearMonth.of(2026,2)));
        verify(writer).finish(eq(fence),contains("HELD_CARD_FETCH"),eq(0L),eq(0L),eq(0L),eq(0L),eq(true));
    }
    @Test void failureStaysAFailedSliceWhenOtherCallsSucceedEmpty() {
        when(query.transactions(anyLong(),anyString(),any(),any())).thenThrow(new IllegalStateException("sensitive provider failure"));
        when(query.bills(anyLong(),anyString(),any(),any())).thenReturn(List.of());
        collector.collect(1,"worker",LocalDate.of(2026,9,1),LocalDate.of(2026,9,18));
        var json=org.mockito.ArgumentCaptor.forClass(String.class);
        verify(writer).finish(eq(fence),json.capture(),eq(0L),eq(0L),eq(0L),eq(1L),eq(true));
        assertThat(json.getValue()).contains("EXTERNAL_PROVIDER_UNAVAILABLE").doesNotContain("sensitive provider failure");
    }
    @Test void leaseLossDuringProviderCallStopsBeforeCompletionOrNextCall() {
        when(query.transactions(anyLong(),anyString(),any(),any())).thenReturn(new HeldCardPort.TransactionPage(fence.cardToken(),0,List.of()));
        when(writer.transactions(eq(fence),any())).thenThrow(new HeldCardEvidenceWriter.StaleCollection());
        collector.collect(1,"worker",LocalDate.of(2026,9,1),LocalDate.of(2026,9,18));
        verify(writer,never()).finish(any(),anyString(),anyLong(),anyLong(),anyLong(),anyLong(),anyBoolean());
        verify(query,never()).bills(anyLong(),anyString(),any(),any());
    }
    @Test void unsupportedModeCannotBecomeEmptySuccess() {
        var unsupported=new HeldCardCollector((HeldCardQueryService)null,writer,new ObjectMapper(),new com.ssafy.apseogage.financial.sync.application.SyncWorkerProperties(null,null,null));
        assertThatThrownBy(()->unsupported.collect(1,"worker",LocalDate.of(2026,9,1),LocalDate.of(2026,9,18)))
            .isInstanceOf(com.ssafy.apseogage.financial.common.error.BusinessException.class);
        verifyNoInteractions(writer);
    }
    @Test void transactionAndBillHeartbeatsKeepConfiguredNonDefaultLeaseDuration() {
        var properties=new com.ssafy.apseogage.financial.sync.application.SyncWorkerProperties(
            100,Duration.ofMinutes(7),Duration.ofSeconds(15));
        var configured=new HeldCardCollector(query,writer,new ObjectMapper(),properties);
        when(query.transactions(anyLong(),anyString(),any(),any())).thenReturn(new HeldCardPort.TransactionPage(fence.cardToken(),0,List.of()));
        when(query.bills(anyLong(),anyString(),any(),any())).thenReturn(List.of());

        configured.collect(1,"worker",LocalDate.of(2026,9,1),LocalDate.of(2026,9,18));

        var order=inOrder(writer,query);
        order.verify(writer).heartbeat(fence,Duration.ofMinutes(7));
        order.verify(query).transactions(2L,fence.cardToken(),LocalDate.of(2026,9,1),LocalDate.of(2026,9,18));
        order.verify(writer).heartbeat(fence,Duration.ofMinutes(7));
        order.verify(query).bills(2L,fence.cardToken(),YearMonth.of(2026,9),YearMonth.of(2026,9));
        verify(writer,times(2)).heartbeat(eq(fence),any());
    }
}
