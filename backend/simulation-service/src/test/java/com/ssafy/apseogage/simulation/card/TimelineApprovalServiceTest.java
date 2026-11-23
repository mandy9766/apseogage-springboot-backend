package com.ssafy.apseogage.simulation.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.simulation.ai.chat.application.TwinBasisPort;
import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Scope;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Snapshot;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.TimelineMove;
import com.ssafy.apseogage.simulation.card.application.TimelineApprovalService;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/**
 * CARD-07 승인의 Twin 기준 재검증 (BE-032 REVIEW HIGH-4, Spec §구현 범위 4).
 *
 * <p>저장 판정은 {@code CardStorageServiceTest}(실 DB)가 덮는다. 여기서는 <b>승인 전에
 * Twin 을 대조하는지</b>와 <b>대조할 수 없을 때 거절하는지</b>만 본다.
 */
class TimelineApprovalServiceTest {

	private static final Scope SCOPE = new Scope(7, 77, 42);
	private static final Snapshot RESULT = new Snapshot(3, List.of(), Map.of());

	private final CardStorageService storage = mock(CardStorageService.class);
	private final TwinBasisPort port = mock(TwinBasisPort.class);

	@SuppressWarnings("unchecked")
	private TimelineApprovalService serviceWith(TwinBasisPort available) {
		ObjectProvider<TwinBasisPort> provider = mock(ObjectProvider.class);
		when(provider.getIfAvailable()).thenReturn(available);
		return new TimelineApprovalService(storage, provider);
	}

	private static List<TimelineMove> moves() {
		return List.of(new TimelineMove("card_1", "USER_SELECTED", List.of(YearMonth.of(2026, 11)), List.of(), 1));
	}

	private static TwinBasisPort.Basis basis(long twinVersion) {
		return new TwinBasisPort.Basis(twinVersion, OffsetDateTime.parse("2026-09-10T12:00:00+09:00"), null);
	}

	@Test
	@DisplayName("expectedTwinVersion 이 없으면 Twin 을 조회하지 않고 그대로 저장한다")
	void skipsTwinCheckWhenNotRequested() {
		when(storage.applyTimeline(any(), any(), anyLong(), any(), any())).thenReturn(RESULT);

		var result = serviceWith(port).approve(SCOPE, "scn_test", 2, null, moves(), null);

		assertThat(result).isEqualTo(RESULT);
		verify(port, never()).fetch(anyLong(), anyLong(), anyLong(), any());
	}

	@Test
	@DisplayName("Twin 버전이 같으면 저장으로 넘어간다")
	void delegatesWhenTwinVersionMatches() {
		when(port.fetch(7, 77, 42, null)).thenReturn(basis(14));
		when(storage.applyTimeline(any(), any(), anyLong(), any(), any())).thenReturn(RESULT);

		var result = serviceWith(port).approve(SCOPE, "scn_test", 2, 14L, moves(), null);

		assertThat(result).isEqualTo(RESULT);
		verify(storage).applyTimeline(eq(SCOPE), eq("scn_test"), eq(2L), any(), any());
	}

	@Test
	@DisplayName("후보 계산 뒤 Twin 이 갱신됐으면 409 이고 저장하지 않는다")
	void rejectsStaleTwinVersion() {
		when(port.fetch(7, 77, 42, null)).thenReturn(basis(15));

		assertThatThrownBy(() -> serviceWith(port).approve(SCOPE, "scn_test", 2, 14L, moves(), null))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.VERSION_CONFLICT));
		verify(storage, never()).applyTimeline(any(), any(), anyLong(), any(), any());
	}

	@Test
	@DisplayName("확정 Twin 이 없으면 409 TWIN_NOT_READY 이고 저장하지 않는다")
	void rejectsWhenTwinNotReady() {
		when(port.fetch(7, 77, 42, null)).thenThrow(new TwinBasisPort.TwinNotReadyException("없다"));

		assertThatThrownBy(() -> serviceWith(port).approve(SCOPE, "scn_test", 2, 14L, moves(), null))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.TWIN_NOT_READY));
		verify(storage, never()).applyTimeline(any(), any(), anyLong(), any(), any());
	}

	@Test
	@DisplayName("Financial 조회 실패는 503 이고 저장하지 않는다")
	void rejectsWhenTwinLookupFails() {
		when(port.fetch(7, 77, 42, null))
				.thenThrow(new TwinBasisPort.TwinBasisUnavailableException("timeout"));

		assertThatThrownBy(() -> serviceWith(port).approve(SCOPE, "scn_test", 2, 14L, moves(), null))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
		verify(storage, never()).applyTimeline(any(), any(), anyLong(), any(), any());
	}

	@Test
	@DisplayName("Financial 미연동으로 포트가 없으면 승인하지 않는다 (fail-closed)")
	void rejectsWhenPortIsAbsent() {
		assertThatThrownBy(() -> serviceWith(null).approve(SCOPE, "scn_test", 2, 14L, moves(), null))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
		verify(storage, never()).applyTimeline(any(), any(), anyLong(), any(), any());
	}
}
