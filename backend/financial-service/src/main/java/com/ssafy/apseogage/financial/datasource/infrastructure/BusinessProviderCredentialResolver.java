package com.ssafy.apseogage.financial.datasource.infrastructure;
import com.ssafy.apseogage.financial.datasource.application.ProviderCredentialResolver;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.infrastructure.BusinessCredentialCache;
import com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding;
import com.ssafy.apseogage.financial.integration.domain.*;
import com.ssafy.apseogage.financial.integration.infrastructure.ssafy.SsafyMemberClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

@Component
public class BusinessProviderCredentialResolver implements ProviderCredentialResolver {
 private final ProviderBusinessBinding bindings;
 private final BusinessCredentialCache cache;
 private final ObjectProvider<SsafyMemberClient> members;
 public BusinessProviderCredentialResolver(ProviderBusinessBinding bindings, BusinessCredentialCache cache,
   ObjectProvider<SsafyMemberClient> members) { this.bindings=bindings; this.cache=cache; this.members=members; }
 @Override public ProviderCredential resolve(long businessId, ProviderCode provider) {
  if (provider == ProviderCode.MOCK) return ProviderCredential.none();
  if (provider != ProviderCode.SSAFY_FINANCE) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
  var identity=bindings.require(businessId);
  var cached=cache.get(identity.publicId());
  if (cached.isPresent()) return new ProviderCredential(cached.get());
  var client=members.getIfAvailable();
  if (client == null) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
  var key=client.issueOrFetchUserKey(identity.memberId());
  cache.put(identity.publicId(), key);
  return new ProviderCredential(key);
 }
 @Override public void requireBoundSource(long businessId, String reference) {
  if (!bindings.require(businessId).credentialRef().equals(reference))
   throw new BusinessException(ErrorCode.EXTERNAL_AUTH_FAILED, "계좌 소유 확인 후 다시 연결해 주세요.");
 }
}
