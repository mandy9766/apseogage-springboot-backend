package com.ssafy.apseogage.auth.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.auth.common.api.PublicId;
import com.ssafy.apseogage.auth.common.config.ClockConfig;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.util.Base64;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class JwtConfigurationTest {

	private static KeyPair keyPair;
	private static KeyPair otherKeyPair;

	@BeforeAll
	static void generateKeys() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		keyPair = generator.generateKeyPair();
		otherKeyPair = generator.generateKeyPair();
	}

	@Test
	@DisplayName("base64 PEM 환경설정으로 JwtProvider Bean을 등록한다")
	void registersProviderFromBase64Pem() {
		context(privateKey(keyPair), publicKey(keyPair), "1800s")
				.run(context -> {
					assertThat(context).hasNotFailed().hasSingleBean(JwtProvider.class);
					JwtProvider provider = context.getBean(JwtProvider.class);
					PublicId userId = PublicId.generate(PublicId.Prefix.USER);
					assertThat(provider.parseUserId(provider.createAccessToken(userId, true, 0))).isEqualTo(userId);
				});
	}

	@Test
	@DisplayName("개인키가 없으면 기동을 거부한다")
	void rejectsMissingPrivateKey() {
		context("", publicKey(keyPair), "1800s")
				.run(context -> assertThat(context.getStartupFailure())
						.hasRootCauseMessage("JWT_PRIVATE_KEY_BASE64 is required"));
	}

	@Test
	@DisplayName("개인키와 공개키가 한 쌍이 아니면 기동을 거부한다")
	void rejectsMismatchedPair() {
		context(privateKey(keyPair), publicKey(otherKeyPair), "1800s")
				.run(context -> assertThat(context.getStartupFailure())
						.hasRootCauseMessage("JWT private and public keys do not match"));
	}

	@Test
	@DisplayName("Access Token TTL이 0이면 기동을 거부한다")
	void rejectsZeroTtl() {
		context(privateKey(keyPair), publicKey(keyPair), "0s")
				.run(context -> assertThat(context.getStartupFailure())
						.hasRootCauseMessage("JWT_ACCESS_TTL_SECONDS must be positive"));
	}

	private static ApplicationContextRunner context(
			String privateKey, String publicKey, String accessTtl) {
		return new ApplicationContextRunner()
				.withUserConfiguration(ClockConfig.class, JwtConfiguration.class)
				.withPropertyValues(
						"apseogage.auth.jwt.private-key-base64=" + privateKey,
						"apseogage.auth.jwt.public-key-base64=" + publicKey,
						"apseogage.auth.jwt.access-ttl=" + accessTtl);
	}

	private static String privateKey(KeyPair pair) {
		return base64Pem("PRIVATE KEY", pair.getPrivate().getEncoded());
	}

	private static String publicKey(KeyPair pair) {
		return base64Pem("PUBLIC KEY", pair.getPublic().getEncoded());
	}

	private static String base64Pem(String type, byte[] der) {
		String body = Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(der);
		String pem = "-----BEGIN " + type + "-----\n"
				+ body
				+ "\n-----END " + type + "-----\n";
		return Base64.getEncoder().encodeToString(pem.getBytes(StandardCharsets.US_ASCII));
	}
}
