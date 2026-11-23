package com.ssafy.apseogage.auth.auth.infrastructure;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 환경변수의 base64(PEM) RSA 키를 읽어 {@link JwtProvider}를 등록한다. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(JwtProperties.class)
@ConditionalOnProperty(
		prefix = "apseogage.auth.jwt",
		name = "enabled",
		havingValue = "true",
		matchIfMissing = true)
public class JwtConfiguration {

	private static final byte[] KEY_PAIR_CHECK_MESSAGE =
			"apseogage-jwt-key-pair-check".getBytes(StandardCharsets.US_ASCII);

	@Bean
	public JwtProvider jwtProvider(JwtProperties properties, Clock clock) {
		Duration accessTtl = properties.accessTtl();
		if (accessTtl == null || accessTtl.isZero() || accessTtl.isNegative()) {
			throw new IllegalStateException("JWT_ACCESS_TTL_SECONDS must be positive");
		}

		try {
			KeyFactory keyFactory = KeyFactory.getInstance("RSA");
			PrivateKey privateKey = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(
					decodePem(properties.privateKeyBase64(), "PRIVATE KEY", "JWT_PRIVATE_KEY_BASE64")));
			PublicKey publicKey = keyFactory.generatePublic(new X509EncodedKeySpec(
					decodePem(properties.publicKeyBase64(), "PUBLIC KEY", "JWT_PUBLIC_KEY_BASE64")));
			verifyPair(privateKey, publicKey);
			return new JwtProvider(privateKey, publicKey, accessTtl, clock);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("JWT RSA key configuration is invalid", e);
		}
	}

	private static byte[] decodePem(String base64Pem, String type, String propertyName) {
		if (base64Pem == null || base64Pem.isBlank()) {
			throw new IllegalStateException(propertyName + " is required");
		}

		try {
			String pem = new String(Base64.getDecoder().decode(base64Pem.trim()), StandardCharsets.US_ASCII);
			String begin = "-----BEGIN " + type + "-----";
			String end = "-----END " + type + "-----";
			if (!pem.contains(begin) || !pem.contains(end)) {
				throw new IllegalStateException(propertyName + " must be base64-encoded PEM");
			}
			String body = pem.replace(begin, "")
					.replace(end, "")
					.replaceAll("\\s", "");
			return Base64.getDecoder().decode(body);
		} catch (IllegalArgumentException e) {
			throw new IllegalStateException(propertyName + " is not valid Base64", e);
		}
	}

	private static void verifyPair(PrivateKey privateKey, PublicKey publicKey)
			throws GeneralSecurityException {
		Signature signature = Signature.getInstance("SHA256withRSA");
		signature.initSign(privateKey);
		signature.update(KEY_PAIR_CHECK_MESSAGE);
		byte[] signed = signature.sign();

		signature.initVerify(publicKey);
		signature.update(KEY_PAIR_CHECK_MESSAGE);
		if (!signature.verify(signed)) {
			throw new IllegalStateException("JWT private and public keys do not match");
		}
	}
}
