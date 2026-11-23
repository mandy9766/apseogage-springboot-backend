package com.ssafy.apseogage.financial.datasource.presentation;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding;
import com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import org.springframework.stereotype.Component;

/** Bind only a validated internal Gateway context. Never accept an end-user identity override. */
@Component
public class ProviderIdentityContext {
 private final ProviderBusinessBinding bindings;
 private final FinancialAccountPort accounts;
 @org.springframework.beans.factory.annotation.Autowired(required=false)
 private com.ssafy.apseogage.financial.integration.domain.BusinessDemoPort demo;
 public ProviderIdentityContext(ProviderBusinessBinding bindings, FinancialAccountPort accounts) {
  this.bindings = bindings; this.accounts = accounts;
 }
 public void bind(InternalContext context, String publicId, boolean required) {
  // Explicit synthetic adapter has no external member, including verify/reconnect callbacks.
  // REAL keeps its existing identity validation; provider failures never switch this mode.
  if (accounts.provider() == ProviderCode.MOCK || (demo != null && demo.matches(context.businessId()))) return;
  if (publicId == null && !required) return;
  if (!"gateway-api".equals(context.caller()) && !"gateway".equals(context.caller()))
   throw new BusinessException(ErrorCode.UNAUTHORIZED);
  bindings.bind(context.businessId(), publicId);
 }
}
