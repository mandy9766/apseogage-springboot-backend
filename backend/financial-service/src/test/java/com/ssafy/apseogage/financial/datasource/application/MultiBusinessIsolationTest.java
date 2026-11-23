package com.ssafy.apseogage.financial.datasource.application;
import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding;
import com.ssafy.apseogage.financial.datasource.infrastructure.BusinessProviderCredentialResolver;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
@SpringBootTest @ActiveProfiles("test") @Import(PostgresTestSupport.class)
class MultiBusinessIsolationTest {
 @Autowired ProviderBusinessBinding bindings;
 @Autowired ProviderCredentialResolver resolver;
 @Test void identitySurvivesReloadAndCannotBeReassigned() {
  String one="biz_01K00000000000000000001001",two="biz_01K00000000000000000002002";
  bindings.bind(1001,one); bindings.bind(1001,one); bindings.bind(2002,two);
  assertThat(bindings.require(1001).memberId()).isNotEqualTo(bindings.require(2002).memberId());
  assertThatThrownBy(()->bindings.bind(1001,two)).isInstanceOf(RuntimeException.class);
  assertThatThrownBy(()->bindings.bind(3003,one)).isInstanceOf(RuntimeException.class);
  assertThat(bindings.require(1001).publicId()).isEqualTo(one);
  assertThat(resolver).isInstanceOf(BusinessProviderCredentialResolver.class);
 }
 @Test void malformedIdentityCannotBeRegistered() {
  assertThatThrownBy(()->bindings.bind(44,"not-business")).isInstanceOf(RuntimeException.class);
  assertThatThrownBy(()->bindings.require(44)).isInstanceOf(RuntimeException.class);
 }
}
