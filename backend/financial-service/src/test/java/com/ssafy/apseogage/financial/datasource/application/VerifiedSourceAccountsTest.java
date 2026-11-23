package com.ssafy.apseogage.financial.datasource.application;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.financial.datasource.infrastructure.*;
import com.ssafy.apseogage.financial.integration.domain.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
class VerifiedSourceAccountsTest {
 private final AccountVerificationRepository repository=mock(AccountVerificationRepository.class);
 private final VerifiedSourceAccounts selector=new VerifiedSourceAccounts(repository);
 private final DataSourceEntity source=mock(DataSourceEntity.class);
 private NormalizedAccount account(String token) {
  return new NormalizedAccount(1L,ProviderCode.SSAFY_FINANCE,new AccountRef(token,"***",SecretText.of("synthetic")),"004","bank",AccountType.CHECKING,100,null,null,"KRW");
 }
 @Test void onlyConfirmedAccountIsCollectedFromMultiAccountProvider() {
  when(source.businessId()).thenReturn(1L); when(source.dataSourceId()).thenReturn(2L);
  var proof=mock(AccountVerificationEntity.class);
  when(proof.verificationStatus()).thenReturn("VERIFIED"); when(proof.usedAt()).thenReturn(Instant.EPOCH);
  when(proof.accountIdentityHash()).thenReturn(AccountIdentity.of(ProviderCode.SSAFY_FINANCE,"004","one"));
  when(repository.findFirstByBusinessIdAndDataSourceId(1L,2L)).thenReturn(Optional.of(proof));
  var one=account("one"); var two=account("two");
  assertThat(selector.select(source,List.of(one,two))).containsExactly(one);
  assertThatThrownBy(()->selector.select(source,List.of(two))).isInstanceOf(RuntimeException.class);
 }
 @Test void missingOwnershipNeverSelectsAllAccounts() {
  assertThatThrownBy(()->selector.select(source,List.of(account("one")))).isInstanceOf(RuntimeException.class);
 }
 @Test void seedCollectionKeepsItsExistingAccountSet() {
  when(source.mock()).thenReturn(true);
  var accounts=List.of(account("one"),account("two"));
  assertThat(selector.select(source,accounts)).isEqualTo(accounts);
  verifyNoInteractions(repository);
 }
}
