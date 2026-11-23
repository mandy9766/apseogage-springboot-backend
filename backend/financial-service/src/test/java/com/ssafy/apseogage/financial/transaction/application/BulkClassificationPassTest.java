package com.ssafy.apseogage.financial.transaction.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.integration.domain.OwnershipAuthText;
import com.ssafy.apseogage.financial.transaction.infrastructure.GeneralClassificationReader;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * 일괄 분류는 <b>판정하지 않는다</b> — {@link GeneralClassificationService} 의 결과를 옮길 뿐이다.
 * 그래서 여기서 검증할 것은 "무엇을 분류했는가" 가 아니라
 * "무엇을 건드리지 않았는가" 와 "실패를 어떻게 넘겼는가" 다.
 */
class BulkClassificationPassTest {

	static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-21T03:00:00Z"), ZoneId.of("Asia/Seoul"));
	static final long BUSINESS = 7, STORE = 9;

	final GeneralClassificationReader reader = mock(GeneralClassificationReader.class);
	final GeneralClassificationService service = mock(GeneralClassificationService.class);
	static final OwnershipAuthText AUTH = OwnershipAuthText.of("앞서가게");
	final BulkClassificationPass pass = new BulkClassificationPass(reader, service, AUTH, CLOCK, 300);

	private static GeneralClassificationReader.Evidence evidence(String id, boolean confirmed, long version) {
		return new GeneralClassificationReader.Evidence(id, "BANK_TRANSACTION", "BANK", "OUT",
				"UNKNOWN", "UNCLASSIFIED", confirmed, "임대 9월분", null, version, "2026-09-21");
	}

	private static GeneralClassificationService.Proposal proposal(String id, String category, String source, String confidence) {
		return new GeneralClassificationService.Proposal(id, category, new BigDecimal(confidence), source, "근거", true);
	}

	@Test void writesTheProposalWithoutTouchingConfirmation() {
		when(reader.unclassified(BUSINESS, STORE, 300)).thenReturn(List.of("tx-1"));
		when(service.suggest(BUSINESS, STORE, "tx-1")).thenReturn(proposal("tx-1", "FIXED_OPEX", "AI_INTERPRETED", "0.93"));
		when(reader.find(BUSINESS, STORE, "tx-1")).thenReturn(Optional.of(evidence("tx-1", false, 4)));
		when(reader.applyProposal(anyLong(), anyLong(), anyString(), anyString(), anyString(), any(), anyLong(), any(), any(Runnable.class)))
				.thenReturn(1);

		var result = pass.run(BUSINESS, STORE);

		assertThat(result.classified()).isEqualTo(1);
		// 버전 4를 그대로 넘겨 조건부로 쓴다. user_confirmed 는 인자에 없다 — 쿼리가 건드리지 않는다.
		verify(reader).applyProposal(eq(BUSINESS), eq(STORE), eq("tx-1"), eq("FIXED_OPEX"),
				eq("AI_INTERPRETED"), eq(new BigDecimal("0.93")), eq(4L), any(OffsetDateTime.class), any(Runnable.class));
	}

	/** FR-NORM-009 — 분류하지 못한 것은 원장을 건드리지 않고 미분류로 남긴다. */
	@Test void leavesUnknownProposalsAloneInsteadOfWritingUnknown() {
		when(reader.unclassified(BUSINESS, STORE, 300)).thenReturn(List.of("tx-1"));
		when(service.suggest(BUSINESS, STORE, "tx-1")).thenReturn(proposal("tx-1", "UNKNOWN", "UNCLASSIFIED", "0"));

		var result = pass.run(BUSINESS, STORE);

		assertThat(result.leftUnclassified()).isEqualTo(1);
		assertThat(result.classified()).isZero();
		verify(reader, never()).applyProposal(anyLong(), anyLong(), anyString(), anyString(), anyString(), any(), anyLong(), any(), any(Runnable.class));
	}

	/** FR-NORM-008 — 저장 직전 사용자가 확정했으면 덮지 않는다. */
	@Test void doesNotOverwriteATransactionTheUserConfirmedMeanwhile() {
		when(reader.unclassified(BUSINESS, STORE, 300)).thenReturn(List.of("tx-1"));
		when(service.suggest(BUSINESS, STORE, "tx-1")).thenReturn(proposal("tx-1", "PAYROLL", "AI_INTERPRETED", "0.9"));
		when(reader.find(BUSINESS, STORE, "tx-1")).thenReturn(Optional.of(evidence("tx-1", true, 4)));

		var result = pass.run(BUSINESS, STORE);

		assertThat(result.skipped()).isEqualTo(1);
		verify(reader, never()).applyProposal(anyLong(), anyLong(), anyString(), anyString(), anyString(), any(), anyLong(), any(), any(Runnable.class));
	}

	/** 버전이 밀려 0행이면 실패가 아니라 건너뛴 것이다. */
	@Test void countsALostRaceAsSkippedRatherThanClassified() {
		when(reader.unclassified(BUSINESS, STORE, 300)).thenReturn(List.of("tx-1"));
		when(service.suggest(BUSINESS, STORE, "tx-1")).thenReturn(proposal("tx-1", "PAYROLL", "AI_INTERPRETED", "0.9"));
		when(reader.find(BUSINESS, STORE, "tx-1")).thenReturn(Optional.of(evidence("tx-1", false, 4)));
		when(reader.applyProposal(anyLong(), anyLong(), anyString(), anyString(), anyString(), any(), anyLong(), any(), any(Runnable.class)))
				.thenReturn(0);

		assertThat(pass.run(BUSINESS, STORE).skipped()).isEqualTo(1);
	}

	/** AI 장애가 한 건을 막아도 나머지는 계속 처리한다. */
	@Test void oneFailureDoesNotStopTheRest() {
		when(reader.unclassified(BUSINESS, STORE, 300)).thenReturn(List.of("tx-1", "tx-2"));
		when(service.suggest(BUSINESS, STORE, "tx-1")).thenThrow(new BusinessException(ErrorCode.AI_UNAVAILABLE));
		when(service.suggest(BUSINESS, STORE, "tx-2")).thenReturn(proposal("tx-2", "PAYROLL", "AI_INTERPRETED", "0.9"));
		when(reader.find(BUSINESS, STORE, "tx-2")).thenReturn(Optional.of(evidence("tx-2", false, 1)));
		when(reader.applyProposal(anyLong(), anyLong(), anyString(), anyString(), anyString(), any(), anyLong(), any(), any(Runnable.class)))
				.thenReturn(1);

		var result = pass.run(BUSINESS, STORE);

		assertThat(result.skipped()).isEqualTo(1);
		assertThat(result.classified()).isEqualTo(1);
	}

	/** 상한은 조회 단계에서 적용한다 — 초과분으로 LLM 을 부르지 않는다. */
	@Test void appliesTheLimitAtQueryTimeSoExcessNeverReachesTheModel() {
		var limited = new BulkClassificationPass(reader, service, AUTH, CLOCK, 2);
		when(reader.unclassified(BUSINESS, STORE, 2)).thenReturn(List.of("tx-1", "tx-2"));
		when(service.suggest(anyLong(), anyLong(), anyString())).thenReturn(proposal("x", "UNKNOWN", "UNCLASSIFIED", "0"));

		assertThat(limited.run(BUSINESS, STORE).attempted()).isEqualTo(2);
		verify(reader).unclassified(BUSINESS, STORE, 2);
	}

	/** 소유확인 1원 입금은 분류를 시도하기 전에 제외한다 — LLM 을 부르지 않는다. */
	@Test void excludesOwnershipVerificationDepositsBeforeClassifying() {
		when(reader.excludeOwnershipVerificationDeposits(eq(BUSINESS), eq(STORE), eq("앞서가게"), any()))
				.thenReturn(13);
		when(reader.unclassified(BUSINESS, STORE, 300)).thenReturn(List.of());

		var result = pass.run(BUSINESS, STORE);

		assertThat(result.excluded()).isEqualTo(13);
		verify(service, never()).suggest(anyLong(), anyLong(), anyString());
	}

	/**
	 * 규칙은 전체, 상한은 AI 에만 (Spec 2026-09-25-demo-rehearsal-fixes 테스트 기준 2).
	 * 판정은 실제 {@link GeneralClassificationService} 가 한다 — 규칙 대상은 적요에 키워드가 있다.
	 */
	@Test @SuppressWarnings("unchecked")
	void rulesClassifyEveryMatchingRowAndOnlyTheRemainderReachesTheCappedAiLoop() {
		var ai = mock(GeneralClassificationGateway.class);
		var provider = mock(org.springframework.beans.factory.ObjectProvider.class);
		when(provider.getIfAvailable()).thenReturn(ai);
		when(ai.suggest(anyString(), any())).thenReturn(
				new GeneralClassificationGateway.Suggestion("VARIABLE_OPEX", new BigDecimal("0.9"), "근거"));
		var real = new GeneralClassificationService(reader, provider);
		var capped = new BulkClassificationPass(reader, real, AUTH, CLOCK, 10);

		var all = new java.util.ArrayList<String>();
		for (int i = 0; i < 350; i++) {
			String id = "rule-" + i;
			all.add(id);
			when(reader.find(BUSINESS, STORE, id)).thenReturn(Optional.of(evidence(id, false, 1)));
		}
		var aiTargets = new java.util.ArrayList<String>();
		for (int i = 0; i < 50; i++) {
			String id = "ai-" + i;
			all.add(id);
			aiTargets.add(id);
			when(reader.find(BUSINESS, STORE, id)).thenReturn(Optional.of(new GeneralClassificationReader.Evidence(id,
					"BANK_TRANSACTION", "BANK", "OUT", "UNKNOWN", "UNCLASSIFIED", false, "가나상회", null, 1, "2026-09-21")));
		}
		// 목록 조회 뒤 사용자가 확정한 거래 — 규칙 대상 문구라도 덮지 않는다.
		all.add("user-1");
		when(reader.find(BUSINESS, STORE, "user-1")).thenReturn(Optional.of(evidence("user-1", true, 3)));
		when(reader.unclassified(BUSINESS, STORE, Integer.MAX_VALUE)).thenReturn(all);
		when(reader.unclassified(BUSINESS, STORE, 10)).thenReturn(aiTargets.subList(0, 10));
		when(reader.applyProposal(anyLong(), anyLong(), anyString(), anyString(), anyString(), any(), anyLong(), any(), any(Runnable.class)))
				.thenReturn(1);

		var result = capped.run(BUSINESS, STORE);

		assertThat(result.ruled()).isEqualTo(350);
		assertThat(result.classified()).isEqualTo(360);
		verify(reader, org.mockito.Mockito.times(350)).applyProposal(eq(BUSINESS), eq(STORE),
				org.mockito.ArgumentMatchers.startsWith("rule-"), eq("FIXED_OPEX"), eq("MERCHANT_RULE"),
				eq(BigDecimal.ONE), eq(1L), any(OffsetDateTime.class), any(Runnable.class));
		verify(ai, org.mockito.Mockito.atMost(10)).suggest(anyString(), any());
		verify(reader, never()).applyProposal(anyLong(), anyLong(), eq("user-1"), anyString(), anyString(), any(), anyLong(), any(), any(Runnable.class));
	}

	/** 목록 조회 뒤 다른 경로가 먼저 채운 출처는 규칙 패스가 덮지 않는다. */
	@Test void rulePassSkipsRowsWhoseSourceWasFilledMeanwhile() {
		when(reader.unclassified(BUSINESS, STORE, Integer.MAX_VALUE)).thenReturn(List.of("tx-1"));
		when(reader.find(BUSINESS, STORE, "tx-1")).thenReturn(Optional.of(new GeneralClassificationReader.Evidence("tx-1",
				"BANK_TRANSACTION", "BANK", "OUT", "PAYROLL", "AI_INTERPRETED", false, "임대 9월분", null, 5, "2026-09-21")));

		assertThat(pass.run(BUSINESS, STORE).ruled()).isZero();
		verify(service, never()).ruleProposal(any());
		verify(reader, never()).applyProposal(anyLong(), anyLong(), anyString(), anyString(), anyString(), any(), anyLong(), any(), any(Runnable.class));
	}

	@Test void doesNothingWhenThereIsNoUnclassifiedTransaction() {
		when(reader.unclassified(BUSINESS, STORE, 300)).thenReturn(List.of());

		assertThat(pass.run(BUSINESS, STORE).attempted()).isZero();
		verify(service, never()).suggest(anyLong(), anyLong(), anyString());
	}
    @Test void lostLeaseAfterAiStopsBeforeSavingOrCallingAnotherTransaction() {
        when(reader.unclassified(BUSINESS, STORE, 300)).thenReturn(List.of("tx-1", "tx-2"));
        var alive = new java.util.concurrent.atomic.AtomicBoolean(true);
        when(service.suggest(BUSINESS, STORE, "tx-1")).thenAnswer(call -> {
            alive.set(false);
            return proposal("tx-1", "PAYROLL", "AI_INTERPRETED", "0.9");
        });
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> pass.run(BUSINESS, STORE, () -> {
            if (!alive.get()) throw new IllegalStateException("lease lost");
        })).hasMessage("lease lost");
        verify(service, never()).suggest(BUSINESS, STORE, "tx-2");
        verify(reader, never()).applyProposal(anyLong(), anyLong(), anyString(), anyString(), anyString(), any(), anyLong(), any(), any(Runnable.class));
    }}
