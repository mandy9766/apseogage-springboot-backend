package com.ssafy.apseogage.financial.datasource.infrastructure;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Non-secret provider identity, retained so workers can recover after Redis eviction. */
@Repository
public class ProviderBusinessBinding {
 private final JdbcTemplate jdbc;
 public ProviderBusinessBinding(JdbcTemplate jdbc) { this.jdbc = jdbc; }

 @Transactional(propagation = Propagation.REQUIRES_NEW)
 public void bind(long businessId, String publicId) {
  if (businessId <= 0 || publicId == null || !publicId.matches("biz_[0-9A-HJKMNP-TV-Z]{26}"))
   throw new BusinessException(ErrorCode.UNAUTHORIZED);
  jdbc.update("INSERT INTO financial.provider_business_identity(business_id,business_public_id) VALUES (?,?) ON CONFLICT DO NOTHING", businessId, publicId);
  if (!require(businessId).publicId().equals(publicId)) throw new BusinessException(ErrorCode.UNAUTHORIZED);
 }

 public Identity require(long businessId) {
  var rows = jdbc.query("SELECT business_public_id,created_at FROM financial.provider_business_identity WHERE business_id=?",
   (rs, n) -> new Identity(rs.getString(1),rs.getTimestamp(2).toInstant()), businessId);
  if (rows.isEmpty()) throw new BusinessException(ErrorCode.EXTERNAL_AUTH_FAILED,
    "사업장 금융 계정 확인이 필요합니다. 계좌 연결을 다시 진행해 주세요.");
  return rows.getFirst();
 }
 public record Identity(String publicId, Instant createdAt) {
  public String credentialRef() { return "ssafy-business:" + publicId; }
  public String memberId() { return publicId + "@apseogage.local"; }
 }
}
