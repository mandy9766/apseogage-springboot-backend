package com.ssafy.apseogage.financial.datasource.application;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.financial.datasource.infrastructure.*;
import com.ssafy.apseogage.financial.integration.domain.*;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyMemberClient;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
class BusinessCredentialRegressionTest {
 private final ProviderBusinessBinding bindings=mock(ProviderBusinessBinding.class);
 private final BusinessCredentialCache cache=mock(BusinessCredentialCache.class);
 private final SsafyMemberClient member=mock(SsafyMemberClient.class);
 @SuppressWarnings("unchecked") private final ObjectProvider<SsafyMemberClient> members=mock(ObjectProvider.class);
 private final BusinessProviderCredentialResolver resolver=new BusinessProviderCredentialResolver(bindings,cache,members);
 private final String first="biz_01K00000000000000000000001", second="biz_01K00000000000000000000002";
 private void setup() {
  when(bindings.require(1001)).thenReturn(new ProviderBusinessBinding.Identity(first,Instant.EPOCH));
  when(bindings.require(2002)).thenReturn(new ProviderBusinessBinding.Identity(second,Instant.EPOCH));
  when(cache.get(anyString())).thenReturn(Optional.empty());
  when(members.getIfAvailable()).thenReturn(member);
  when(member.issueOrFetchUserKey(first+"@apseogage.local")).thenReturn(SecretText.of("synthetic-key-one"));
  when(member.issueOrFetchUserKey(second+"@apseogage.local")).thenReturn(SecretText.of("synthetic-key-two"));
 }
 @Test void realCredentialsCannotBeSharedBetweenBusinesses() {
  setup();
  var one=resolver.resolve(1001,ProviderCode.SSAFY_FINANCE);
  var two=resolver.resolve(2002,ProviderCode.SSAFY_FINANCE);
  assertThat(one).isNotEqualTo(two);
  verify(cache).put(first,one.userKey()); verify(cache).put(second,two.userKey());
  assertThat(one.toString()).doesNotContain("synthetic-key-one");
 }
 @Test void cacheEvictionReacquiresSameBusinessAccount() {
  setup(); assertThat(resolver.resolve(1001,ProviderCode.SSAFY_FINANCE))
   .isEqualTo(resolver.resolve(1001,ProviderCode.SSAFY_FINANCE));
  verify(member,times(2)).issueOrFetchUserKey(first+"@apseogage.local");
 }
 @Test void cachedBusinessKeyDoesNotCallProvider() {
  setup(); when(cache.get(first)).thenReturn(Optional.of(SecretText.of("cached")));
  assertThat(resolver.resolve(1001,ProviderCode.SSAFY_FINANCE).userKey()).isEqualTo(SecretText.of("cached"));
  verifyNoInteractions(member);
 }
 @Test void missingBindingNeverFallsBack() {
  when(bindings.require(1001)).thenThrow(new com.ssafy.apseogage.financial.common.error.BusinessException(
   com.ssafy.apseogage.financial.common.error.ErrorCode.EXTERNAL_AUTH_FAILED));
  assertThatThrownBy(()->resolver.resolve(1001,ProviderCode.SSAFY_FINANCE)).isInstanceOf(RuntimeException.class);
  verifyNoInteractions(member,cache);
 }
 @Test void providerFailureDoesNotCacheOrReturnEmptyCredential() {
  setup(); when(member.issueOrFetchUserKey(anyString())).thenThrow(new IntegrationException(IntegrationErrorType.TRANSPORT,ProviderCode.SSAFY_FINANCE,null,"unavailable"));
  assertThatThrownBy(()->resolver.resolve(1001,ProviderCode.SSAFY_FINANCE)).isInstanceOf(IntegrationException.class);
  verify(cache,never()).put(anyString(),any());
 }
 @Test void unverifiedLegacySourceIsRejected() {
  setup(); assertThatThrownBy(()->resolver.requireBoundSource(1001,null)).isInstanceOf(RuntimeException.class);
  assertThatThrownBy(()->resolver.requireBoundSource(1001,"ssafy-business:"+second)).isInstanceOf(RuntimeException.class);
  resolver.requireBoundSource(1001,"ssafy-business:"+first);
 }
 @Test void mockDoesNotAcquireRealCredentials() {
  assertThat(resolver.resolve(1001,ProviderCode.MOCK)).isEqualTo(ProviderCredential.none());
  verifyNoInteractions(bindings,cache,member);
 }
}
