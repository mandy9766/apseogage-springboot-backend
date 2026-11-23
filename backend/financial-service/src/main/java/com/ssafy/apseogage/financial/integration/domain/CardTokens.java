package com.ssafy.apseogage.financial.integration.domain;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Business-scoped, non-reversible identifier for a provider held card. */
public final class CardTokens {

    private static final String ALGORITHM = "HmacSHA256";
    private final byte[] key;

    public CardTokens(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("ACCOUNT_TOKEN_SECRET is required for card tokens");
        }
        key = secret.getBytes(StandardCharsets.UTF_8);
    }

    public String tokenOf(ProviderCode provider, long businessId, SecretText cardNumber) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(cardNumber, "cardNumber");
        if (businessId <= 0 || cardNumber.isBlank()) {
            throw new IllegalArgumentException("businessId and cardNumber must be valid");
        }
        String material = "HELD_CARD|" + provider.name() + '|' + businessId + '|' + cardNumber.reveal();
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(key, ALGORITHM));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(material.getBytes(StandardCharsets.UTF_8)));
        }
        catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("Card token generation failed", e);
        }
    }
}
