package com.devflow.common;

/** Record versions sent back by clients (optimistic concurrency). */
public final class Versions {

    private Versions() {
    }

    /**
     * The version in an If-Match header: {@code "3"}, {@code W/"3"} or {@code 3}. No header, or
     * {@code *} (any version), means no check (null). Anything else is a 400.
     */
    public static Long fromIfMatch(String header) {
        if (header == null || header.isBlank() || header.trim().equals("*")) {
            return null;
        }
        String value = header.trim();
        if (value.startsWith("W/")) {
            value = value.substring(2);
        }
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        if (!value.matches("\\d{1,18}")) {
            throw ValidationException.of("If-Match",
                    "If-Match must be the version of the record you changed, like \"3\".");
        }
        return Long.parseLong(value);
    }
}
