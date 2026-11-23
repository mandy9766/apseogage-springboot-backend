package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.twin.application.TwinSnapshotService;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinSnapshotReader;
import com.ssafy.apseogage.financial.twin.presentation.TwinSnapshotResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

class TwinSnapshotReadinessTest {

	@Test
	void aFlowWithoutMonthlyDayIsNotAUsableMonthlySnapshot() {
		var reader = mock(TwinSnapshotReader.class);
		var at = Instant.parse("2026-09-16T00:00:00Z");
		when(reader.findVersion(1L, null, 1L)).thenReturn(Optional.of(
				new TwinSnapshotReader.VersionHeader(10, 1, null, at, at, "LOW", 30,
						100_000, null, 0, 0, true, null)));
		when(reader.recurringFlows(10L)).thenReturn(List.of(
				new TwinSnapshotReader.RecurringFlow(20, "rp_test", "OUT", "SUPPLY", 10_000,
						null, LocalDate.of(2026, 9, 1), null, "MONTHLY", 1)));
		assertThatThrownBy(() -> new TwinSnapshotService(reader, mock(com.ssafy.apseogage.financial.twin.infrastructure.TwinBaselineRepository.class), new ObjectMapper()).find(1, null, 1))
				.isInstanceOfSatisfying(BusinessException.class,
						error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.TWIN_NOT_READY));
	}

	@ParameterizedTest
	@ValueSource(strings = {"WEEKLY", "BUSINESS_DAY"})
	void unsupportedFrequencyCannotBeInterpretedAsMonthly(String frequency) {
		var reader = readyReader();
		when(reader.recurringFlows(10L)).thenReturn(List.of(flow(25, frequency, 1)));
		assertNotReady(reader);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 32})
	void invalidMonthlyDaysAreRejected(int day) {
		var reader = readyReader();
		when(reader.recurringFlows(10L)).thenReturn(List.of(flow(day, "MONTHLY", 1)));
		assertNotReady(reader);
	}

	@Test
	void multiMonthIntervalIsNotSilentlyChargedEveryMonth() {
		var reader = readyReader();
		when(reader.recurringFlows(10L)).thenReturn(List.of(flow(25, "MONTHLY", 2)));
		assertNotReady(reader);
	}

	@Test
	void aLegacyVersionIsNotRebuiltFromCurrentPatterns() {
		var reader = mock(TwinSnapshotReader.class);
		var at = Instant.parse("2026-09-16T00:00:00Z");
		when(reader.findVersion(1L, null, 1L)).thenReturn(Optional.of(
				new TwinSnapshotReader.VersionHeader(10, 1, null, at, at, "LOW", 30,
						100_000, null, 0, 0, false, null)));
		assertNotReady(reader);
		org.mockito.Mockito.verify(reader, org.mockito.Mockito.never()).recurringFlows(10L);
	}

	@Test
	void validMonthlyFlowAndItsEndDateArePreserved() {
		var reader = readyReader();
		var flow = flow(31, "MONTHLY", 1);
		when(reader.recurringFlows(10L)).thenReturn(List.of(flow));
		var snapshot = new TwinSnapshotService(reader, mock(com.ssafy.apseogage.financial.twin.infrastructure.TwinBaselineRepository.class), new ObjectMapper()).find(1, null, 1).orElseThrow();
		assertThat(snapshot.recurringFlows()).containsExactly(flow);
		assertThat(TwinSnapshotResponse.from(1, snapshot).recurringFlows().getFirst().effectiveTo())
				.isEqualTo("2026-11-30");
	}

	@Test
	void aCompleteEmptySnapshotIsValid() {
		assertThat(new TwinSnapshotService(readyReader(), mock(com.ssafy.apseogage.financial.twin.infrastructure.TwinBaselineRepository.class), new ObjectMapper()).find(1, null, 1).orElseThrow().recurringFlows()).isEmpty();
	}

	private static TwinSnapshotReader readyReader() {
		var reader = mock(TwinSnapshotReader.class);
		var at = Instant.parse("2026-09-16T00:00:00Z");
		when(reader.findVersion(1L, null, 1L)).thenReturn(Optional.of(
				new TwinSnapshotReader.VersionHeader(10, 1, null, at, at, "LOW", 30,
						100_000, null, 0, 0, true, null)));
		when(reader.monthToDate(10L, 100_000L, at)).thenReturn(new TwinSnapshotReader.MonthToDate(100_000, 0, 0));
		return reader;
	}

	private static TwinSnapshotReader.RecurringFlow flow(Integer day, String frequency, int interval) {
		return new TwinSnapshotReader.RecurringFlow(20, "rp_test", "OUT", "SUPPLY", 10_000,
				day, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 11, 30), frequency, interval);
	}

	private static void assertNotReady(TwinSnapshotReader reader) {
		assertThatThrownBy(() -> new TwinSnapshotService(reader, mock(com.ssafy.apseogage.financial.twin.infrastructure.TwinBaselineRepository.class), new ObjectMapper()).find(1, null, 1))
				.isInstanceOfSatisfying(BusinessException.class,
						error -> assertThat(error.errorCode()).isEqualTo(ErrorCode.TWIN_NOT_READY));
	}
}
