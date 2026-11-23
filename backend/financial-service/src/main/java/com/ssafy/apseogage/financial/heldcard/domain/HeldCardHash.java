package com.ssafy.apseogage.financial.heldcard.domain;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.HexFormat;

public final class HeldCardHash {
    private HeldCardHash() {}
    public static String sha256(String input) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
