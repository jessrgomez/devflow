package com.devflow.common;

/** Text helpers that behave like the frontend's, so both sides count and cut text the same way. */
public final class Text {

    private Text() {
    }

    /** Like JavaScript's String.prototype.trim(): also removes no-break spaces and the BOM. Null becomes "". */
    public static String trim(String text) {
        if (text == null) {
            return "";
        }
        int start = 0;
        int end = text.length();
        while (start < end && isJsWhitespace(text.charAt(start))) {
            start++;
        }
        while (end > start && isJsWhitespace(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    /** Trimmed text, or null when nothing is left. */
    public static String trimToNull(String text) {
        String trimmed = trim(text);
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Cuts text to {@code max} characters, ending in "…" when it was longer. Never splits an emoji. */
    public static String truncate(String text, int max) {
        if (text.length() <= max) {
            return text;
        }
        int end = max - 1;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "…";
    }

    private static boolean isJsWhitespace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '﻿';
    }
}
