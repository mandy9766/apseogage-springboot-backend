package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationRepository;
import com.ssafy.apseogage.financial.datasource.infrastructure.DataSourceEntity;
import com.ssafy.apseogage.financial.integration.domain.AccountIdentity;
import com.ssafy.apseogage.financial.integration.domain.NormalizedAccount;
import java.util.List;
import org.springframework.stereotype.Component;

/** Public sources collect the verified account; only historical Seed fixtures retain aggregate scope. */
@Component
public class VerifiedSourceAccounts {
 private final AccountVerificationRepository verifications;
 public VerifiedSourceAccounts(AccountVerificationRepository verifications) { this.verifications = verifications; }
 public List<NormalizedAccount> select(DataSourceEntity source, List<NormalizedAccount> accounts) {
  if (!requiresOwnership(source)) return accounts;
  var verification = verifications.findFirstByBusinessIdAndDataSourceId(source.businessId(), source.dataSourceId())
    .filter(v -> "VERIFIED".equals(v.verificationStatus()) && v.usedAt() != null)
    .orElseThrow(() -> new BusinessException(ErrorCode.BANK_ACCOUNT_NOT_VERIFIED));
  var selected = accounts.stream().filter(a -> verification.accountIdentityHash().equals(
    AccountIdentity.of(a.provider(), a.bankCode(), a.account().externalAccountId()))).toList();
  if (selected.size() != 1) throw new BusinessException(ErrorCode.BANK_ACCOUNT_NOT_VERIFIED);
  return selected;
 }
 public static boolean requiresOwnership(DataSourceEntity source) {
  return !source.mock() || !(source.seedVersion() == null || "1.0.0".equals(source.seedVersion()) || "1.1.0".equals(source.seedVersion()));
 }
}
