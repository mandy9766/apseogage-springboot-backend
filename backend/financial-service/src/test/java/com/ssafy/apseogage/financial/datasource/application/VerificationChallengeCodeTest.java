package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.financial.datasource.domain.AttemptQuota;
import com.ssafy.apseogage.financial.datasource.domain.VerificationPolicy;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationRepository;
import com.ssafy.apseogage.financial.integration.domain.AccountRef;
import com.ssafy.apseogage.financial.integration.domain.CollectionWindow;
import com.ssafy.apseogage.financial.integration.domain.Direction;
import com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort;
import com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction;
import com.ssafy.apseogage.financial.integration.domain.OwnershipAuthText;
import com.ssafy.apseogage.financial.integration.domain.OwnershipVerification;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.TransactionSlice;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * DS-07 이 1원 입금의 적요에서 인증 코드를 읽어 응답에 담는지 (S15P21A308-473).
 *
 * <p>SSAFY 는 {@code openAccountAuth} 응답에 코드를 주지 않는다. 명세가 "계좌거래내역조회에서
 * 인증코드를 확인할 수 있습니다" 라고 가리키는 경로를 우리가 대신 밟는다.
 */
class VerificationChallengeCodeTest {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final Instant NOW = OffsetDateTime.of(2026, 9, 21, 10, 0, 0, 0, ZoneOffset.ofHours(9)).toInstant();
	private static final String AUTH_TEXT = "앞서가게";

	private final FinancialAccountPort port = mock(FinancialAccountPort.class);
	private final ProviderAccountLocator locator = mock(ProviderAccountLocator.class);
	private final AccountVerificationRepository verifications = mock(AccountVerificationRepository.class);
	private final VerificationStartWriter writer = mock(VerificationStartWriter.class);

	@Test
	void 적요에서_코드를_읽어_응답에_담는다() {
		givenStartSucceeds();
		when(port.fetchTransactions(anyLong(), any(), any(), any(), any())).thenReturn(
				TransactionSlice.complete(List.of(
						deposit(1_000L, "이체 입금", NOW.minusSeconds(600)),
						deposit(1L, AUTH_TEXT + " 4821", NOW)),
						CollectionWindow.empty(LocalDate.now(KST), LocalDate.now(KST))));

		assertThat(start().challengeCode()).isEqualTo("4821");
	}

	@Test
	void 코드를_못_찾아도_시작은_성공한다() {
		givenStartSucceeds();
		// 1원이 아직 거래내역에 없다. 1원은 이미 나갔으니 실패로 만들면 안 된다.
		when(port.fetchTransactions(anyLong(), any(), any(), any(), any())).thenReturn(
				TransactionSlice.complete(List.of(),
						CollectionWindow.empty(LocalDate.now(KST), LocalDate.now(KST))));

		assertThat(start().challengeCode()).isNull();
	}

	@Test
	void 거래내역_조회가_실패해도_시작은_성공한다() {
		givenStartSucceeds();
		when(port.fetchTransactions(anyLong(), any(), any(), any(), any()))
				.thenThrow(new IllegalStateException("provider down"));

		VerificationStartView view = start();
		assertThat(view.challengeCode()).isNull();
		assertThat(view.verificationId()).isEqualTo("av_01JAV8Q3M7XKPZ9WY2RTBCDEF0");
	}

	private VerificationStartView start() {
		VerificationQuotaReader quota = mock(VerificationQuotaReader.class);
		when(quota.read(anyLong(), any())).thenReturn(AttemptQuota.empty());
		IdempotencyGuard guard = mock(IdempotencyGuard.class);
		when(guard.reserve(anyLong(), anyString(), anyString())).thenReturn(Optional.empty());
		AccountVerificationStartService service = new AccountVerificationStartService(locator, verifications, writer,
				quota, mock(VerificationStartLock.class), guard, VerificationPolicy.defaults(),
				OwnershipAuthText.of(AUTH_TEXT), Clock.fixed(NOW, KST));
		return service.start(new AccountVerificationStartService.StartCommand(
				1L, 2L, null, ProviderCode.SSAFY_FINANCE, "REAL", "account", "key"));
	}

	private void givenStartSucceeds() {
		ResolvedProviderAccount account = mock(ResolvedProviderAccount.class);
		when(account.accountIdentityHash()).thenReturn("hash");
		when(account.bankName()).thenReturn("한국은행");
		AccountRef ref = mock(AccountRef.class);
		when(account.account()).thenReturn(ref);
		when(locator.portFor(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.eq(ProviderCode.SSAFY_FINANCE))).thenReturn(port);
		when(locator.byExternalAccountId(1L, ProviderCode.SSAFY_FINANCE, "account")).thenReturn(account);
		when(verifications.findRestorable(anyLong(), anyLong(), anyString(), anyString(), any()))
				.thenReturn(Optional.empty());
		AccountVerificationEntity saved = savedEntity();
		when(writer.start(anyLong(), any(), anyLong(), anyString(), anyString(), any(), any()))
				.thenReturn(saved);
		when(port.startOwnershipVerification(anyLong(), any(), any(), anyString()))
				.thenReturn(new OwnershipVerification("7", "110-***-89", AUTH_TEXT));
	}

	private AccountVerificationEntity savedEntity() {
		AccountVerificationEntity entity = mock(AccountVerificationEntity.class);
		when(entity.publicId()).thenReturn("av_01JAV8Q3M7XKPZ9WY2RTBCDEF0");
		when(entity.verificationStatus()).thenReturn("PENDING");
		when(entity.verificationMethod()).thenReturn("ONE_WON");
		when(entity.accountNumberMasked()).thenReturn("110-***-89");
		when(entity.attemptsRemaining()).thenReturn(5);
		when(entity.expiresAt()).thenReturn(NOW.plusSeconds(600));
		when(entity.createdAt()).thenReturn(NOW);
		return entity;
	}

	private static NormalizedTransaction deposit(long amount, String summary, Instant at) {
		return new NormalizedTransaction(1L, ProviderCode.SSAFY_FINANCE, "acc", "rec-" + at.toEpochMilli(),
				at.atOffset(ZoneOffset.ofHours(9)), Direction.IN, amount, null, summary, null, Map.of());
	}
}
