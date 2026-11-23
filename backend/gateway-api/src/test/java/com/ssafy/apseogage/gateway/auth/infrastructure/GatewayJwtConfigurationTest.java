package com.ssafy.apseogage.gateway.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import tools.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.gateway.auth.web.GatewayAuthenticationFilter;
import com.ssafy.apseogage.gateway.common.config.ClockConfig;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;

class GatewayJwtConfigurationTest {

	private static KeyPair keyPair;

	@BeforeAll
	static void generateKey() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		keyPair = generator.generateKeyPair();
	}

	@Test
	void registersVerifierFromPublicKeyOnly() {
		context(publicKey(keyPair)).run(context -> assertThat(context)
				.hasNotFailed()
				.hasSingleBean(GatewayJwtVerifier.class));
	}

	/**
	 * 검증기만 등록되고 아무도 부르지 않으면 인증이 걸리지 않는다.
	 * 필터 등록까지 같은 스위치 아래에 있어야 한다.
	 */
	@Test
	void registersAuthenticationFilterWithVerifier() {
		context(publicKey(keyPair)).run(context -> {
			assertThat(context).hasNotFailed().hasSingleBean(FilterRegistrationBean.class);
			assertThat(context.getBean(FilterRegistrationBean.class).getFilter())
					.isInstanceOf(GatewayAuthenticationFilter.class);
		});
	}

	@Test
	void rejectsMissingPublicKey() {
		context("").run(context -> assertThat(context.getStartupFailure())
				.hasRootCauseMessage("JWT_PUBLIC_KEY_BASE64 is required"));
	}

	@Test
	void rejectsPrivateKeyInPublicKeySetting() {
		context(privateKey(keyPair)).run(context -> assertThat(context.getStartupFailure())
				.hasRootCauseMessage("JWT_PUBLIC_KEY_BASE64 must be base64-encoded PEM"));
	}

	@Test
	void rejectsRsaKeyShorterThan2048Bits() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(1024);
		KeyPair weakKeyPair = generator.generateKeyPair();

		context(publicKey(weakKeyPair)).run(context -> assertThat(context.getStartupFailure())
				.hasRootCauseMessage("JWT RSA public key must be at least 2048 bits"));
	}

	@Test
	void canDisableJwtConfigurationForIsolatedTests() {
		runner()
				.withPropertyValues("apseogage.gateway.jwt.enabled=false")
				.run(context -> assertThat(context)
						.hasNotFailed()
						.doesNotHaveBean(GatewayJwtVerifier.class)
						.doesNotHaveBean(FilterRegistrationBean.class));
	}

	private static ApplicationContextRunner context(String publicKey) {
		return runner()
				.withPropertyValues("apseogage.gateway.jwt.public-key-base64=" + publicKey);
	}

	private static ApplicationContextRunner runner() {
		return new ApplicationContextRunner()
				.withUserConfiguration(ClockConfig.class, GatewayJwtConfiguration.class)
				// 필터가 401 본문을 규약 §8.1 형식으로 직렬화하는 데 쓴다.
				.withBean(ObjectMapper.class, ObjectMapper::new)
				.withBean(com.ssafy.apseogage.gateway.auth.application.AuthServiceClient.class,
						() -> org.mockito.Mockito.mock(com.ssafy.apseogage.gateway.auth.application.AuthServiceClient.class));
	}

	private static String publicKey(KeyPair pair) {
		return base64Pem("PUBLIC KEY", pair.getPublic().getEncoded());
	}

	private static String privateKey(KeyPair pair) {
		return base64Pem("PRIVATE KEY", pair.getPrivate().getEncoded());
	}

	private static String base64Pem(String type, byte[] der) {
		String body = Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(der);
		String pem = "-----BEGIN " + type + "-----\n"
				+ body
				+ "\n-----END " + type + "-----\n";
		return Base64.getEncoder().encodeToString(pem.getBytes(StandardCharsets.US_ASCII));
	}
}
