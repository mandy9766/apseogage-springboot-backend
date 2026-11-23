package com.ssafy.apseogage.financial.settlement.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.financial.settlement.infrastructure.PendingSettlementExpectationReader;
import com.ssafy.apseogage.financial.settlement.infrastructure.PendingSettlementExpectationReader.PendingSettlement;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementExpectationRepository;
import com.ssafy.apseogage.financial.transaction.application.CashFlowEventWriter;
import com.ssafy.apseogage.financial.transaction.application.CashFlowWriteResult;
import com.ssafy.apseogage.financial.transaction.domain.CashFlowEventType;
import com.ssafy.apseogage.financial.transaction.domain.SettlementProjection;
import com.ssafy.apseogage.financial.transaction.domain.SourceRecordRef;
import com.ssafy.apseogage.financial.transaction.domain.SourceRecordType;
import com.ssafy.apseogage.financial.transaction.infrastructure.CashFlowEventEntity;
import com.ssafy.apseogage.financial.transaction.infrastructure.CashFlowEventRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

@ExtendWith(MockitoExtension.class)
class SettlementExpectationWriterTest {

	@Mock private CashFlowEventWriter events;
	@Mock private CashFlowEventRepository eventLookup;
	@Mock private SettlementExpectationRepository expectations;
	@Mock private PendingSettlementExpectationReader pendingReader;
	@Spy private Clock clock = Clock.systemUTC();
	@InjectMocks private SettlementExpectationWriter writer;

	@Test
	void selectedApprovalWithoutCurrentApprovalIsSkipped() {
		// The database boundary has no current eligible row. A detached approval cannot
		// authorize a new expectation after a decision has disabled it.
		var selected = new PendingSettlement(1, 2, 3, LocalDate.of(2027, 1, 2),
				"CARD", 100_000, new BigDecimal("0.025000"), 2, 1L, 1, 4, 5L, "CONFIRMED");

		assertThat(writer.write(selected)).isEqualTo(SettlementExpectationWriter.Result.SKIPPED);
		verifyNoInteractions(events, expectations);
	}

	@ParameterizedTest
	@MethodSource("changedApprovals")
	void changedApprovalCannotCreateFromDetachedSelection(PendingSettlement current) {
		var selected = approved(1L, 1, 5L, "CONFIRMED", "0.025000", 2);
		when(pendingReader.lockAndReadCurrent(eq(selected), any())).thenReturn(Optional.of(current));

		assertThat(writer.write(selected)).isEqualTo(SettlementExpectationWriter.Result.SKIPPED);
		verifyNoInteractions(events, expectations);
	}

	@Test
	void unchangedApprovalCreatesUsingVerifiedAmountDateAndVersion() {
		var selected = approved(1L, 1, 5L, "CONFIRMED", "0.025000", 2);
		when(pendingReader.lockAndReadCurrent(eq(selected), any())).thenReturn(Optional.of(selected));
		when(events.write(any(), any(), any())).thenReturn(CashFlowWriteResult.CREATED);
		var savedEvent = mock(CashFlowEventEntity.class);
		when(savedEvent.cashFlowEventId()).thenReturn(10L);
		when(eventLookup.findByBusinessIdAndSourceRecordIdAndEventType(1, 3, CashFlowEventType.SETTLEMENT))
				.thenReturn(Optional.of(savedEvent));

		assertThat(writer.write(selected)).isEqualTo(SettlementExpectationWriter.Result.CREATED);
		verify(events).write(any(), eq(new SourceRecordRef(1, 2L, 3, SourceRecordType.POS_SALE)),
				eq(new SettlementProjection(LocalDate.of(2027, 1, 2), "CARD", 100_000, 2_500,
						97_500, LocalDate.of(2027, 1, 4), 1)));
	}

	private static Stream<PendingSettlement> changedApprovals() {
		return Stream.of(
				approved(2L, 1, 5L, "CONFIRMED", "0.025000", 2),
				approved(1L, 2, 5L, "CONFIRMED", "0.025000", 2),
				approved(1L, 1, 6L, "CONFIRMED", "0.025000", 2),
				approved(1L, 1, 5L, "DEFERRED", "0.025000", 2),
				approved(1L, 1, 5L, "MODIFIED", "0.025000", 2),
				approved(1L, 1, 5L, "CONFIRMED", "0.040000", 2),
				approved(1L, 1, 5L, "CONFIRMED", "0.025000", 3));
	}

	private static PendingSettlement approved(Long version, int count, Long bankId,
			String status, String rate, int lag) {
		return new PendingSettlement(1, 2, 3, LocalDate.of(2027, 1, 2),
				"CARD", 100_000, new BigDecimal(rate), lag, version, count, 4, bankId, status);
	}
}
