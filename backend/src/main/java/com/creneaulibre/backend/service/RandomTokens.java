package com.creneaulibre.backend.service;

import java.security.SecureRandom;
import java.util.HexFormat;

/** Unguessable tokens for the public links: claims, invitations and calendar feeds. */
public final class RandomTokens {

    /** 32 bytes, that is 64 hexadecimal characters. */
    private static final int BYTES = 32;

    private static final SecureRandom RANDOM = new SecureRandom();

    private RandomTokens() {
    }

    public static String next() {
        byte[] bytes = new byte[BYTES];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
