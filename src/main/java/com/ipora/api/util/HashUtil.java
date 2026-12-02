package com.ipora.api.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Utilitario para hash SHA-256. Usado tanto para guardar o refresh token
 * (RefreshTokenService) quanto para a denylist de access tokens
 * (TokenRevogadoService / SecurityFilter).
 */
public final class HashUtil {

    private HashUtil() {
    }

    public static String sha256(String valor) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(valor.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponivel no ambiente.", e);
        }
    }
}
