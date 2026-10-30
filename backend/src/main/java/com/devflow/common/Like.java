package com.devflow.common;

import java.util.Locale;

/**
 * Patterns for case-insensitive LIKE searches. The user's text is a value, never
 * part of the query, and % and _ in it are escaped, so they match themselves.
 * Queries using these patterns must say {@code like :pattern escape '!'}.
 */
public final class Like {

    private Like() {
    }

    /** "%text%" in lower case with ! as escape character, or null when there is nothing to search for. */
    public static String contains(String text) {
        String escaped = escape(text);
        return escaped == null ? null : "%" + escaped + "%";
    }

    /** "text%" (starts with), like {@link #contains}. */
    public static String startsWith(String text) {
        String escaped = escape(text);
        return escaped == null ? null : escaped + "%";
    }

    private static String escape(String text) {
        String trimmed = Text.trimToNull(text);
        if (trimmed == null) {
            return null;
        }
        return trimmed.toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
