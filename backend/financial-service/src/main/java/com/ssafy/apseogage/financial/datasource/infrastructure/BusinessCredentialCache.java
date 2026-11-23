package com.ssafy.apseogage.financial.datasource.infrastructure;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import java.time.Duration;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Values are secrets: never include Redis exceptions or values in public/log messages. */
@Component
public class BusinessCredentialCache {
 private final StringRedisTemplate redis;
 public BusinessCredentialCache(StringRedisTemplate redis) { this.redis = redis; }
 private String key(String publicId) { return "financial:ssafy:userkey:v1:" + publicId; }
 public Optional<SecretText> get(String publicId) {
  try { return Optional.ofNullable(redis.opsForValue().get(key(publicId)))
   .filter(value -> !value.isBlank()).map(SecretText::of); }
  catch (DataAccessException e) { throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
 }
 public void put(String publicId, SecretText value) {
  if (value == null || value.isBlank()) throw new BusinessException(ErrorCode.EXTERNAL_AUTH_FAILED);
  try { redis.opsForValue().set(key(publicId), value.reveal(), Duration.ofHours(1)); }
  catch (DataAccessException e) { throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); }
 }
}
