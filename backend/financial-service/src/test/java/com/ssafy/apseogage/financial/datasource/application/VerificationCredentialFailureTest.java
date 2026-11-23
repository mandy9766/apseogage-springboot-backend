package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.datasource.domain.*;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationRepository;
import com.ssafy.apseogage.financial.integration.domain.*;
import java.time.Clock;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class VerificationCredentialFailureTest {
 @Test void credentialFailureBeforeDepositMustNotLeavePendingChallenge() {
  var locator = mock(ProviderAccountLocator.class);
  var verifications = mock(AccountVerificationRepository.class);
  var writer = mock(VerificationStartWriter.class);
  var quota = mock(VerificationQuotaReader.class);
  var lock = mock(VerificationStartLock.class);
  var guard = mock(IdempotencyGuard.class);
  var port = mock(FinancialAccountPort.class);
  var account = mock(ResolvedProviderAccount.class);
  when(guard.reserve(anyLong(),anyString(),anyString())).thenReturn(Optional.empty());
  when(locator.portFor(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.eq(ProviderCode.SSAFY_FINANCE))).thenReturn(port);
  when(locator.byExternalAccountId(1,ProviderCode.SSAFY_FINANCE,"account")).thenReturn(account);
  when(account.accountIdentityHash()).thenReturn("hash");
  when(quota.read(anyLong(),any())).thenReturn(AttemptQuota.empty());
  when(lock.acquire(1,"hash")).thenReturn("lock");
  when(verifications.findRestorable(anyLong(),anyLong(),anyString(),anyString(),any())).thenReturn(Optional.empty());
  when(locator.credentialFor(1,ProviderCode.SSAFY_FINANCE)).thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));
  var service = new AccountVerificationStartService(locator,verifications,writer,quota,lock,guard,
    VerificationPolicy.defaults(),OwnershipAuthText.of("test"),Clock.systemUTC());
  assertThatThrownBy(()->service.start(new AccountVerificationStartService.StartCommand(1,2,null,
    ProviderCode.SSAFY_FINANCE,"REAL","account","key"))).isInstanceOf(BusinessException.class);
  verifyNoInteractions(writer,port);
  verify(guard).release(1,"av-start","key");
  verify(lock).release(1,"hash","lock");
 }
}
