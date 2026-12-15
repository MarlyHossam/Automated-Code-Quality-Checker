package com.codequality.checker.dto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Describes submitted source without revealing it. Spring logs request and response objects with their
 * {@code toString()} at DEBUG and TRACE, so every DTO that holds source uses this instead of printing the text.
 */
final class SourceText {
    private SourceText() {
    }

    /** For example {@code <62 chars, sha256 3f2a9c1b04de>}. The hash lets logs tell submissions apart. */
    static String describe(String source) {
        if (source == null) {
            return "null";
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8));
            return "<" + source.length() + " chars, sha256 " + HexFormat.of().formatHex(digest, 0, 6) + ">";
        } catch (NoSuchAlgorithmException impossible) {
            return "<" + source.length() + " chars>";
        }
    }
}
