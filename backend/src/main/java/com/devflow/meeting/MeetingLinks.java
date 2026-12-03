package com.devflow.meeting;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which call links DevFlow accepts (a project's call link, a meeting's own link), from
 * src/utils/meetingLink.js (same rules and messages). Only https links to the known meeting
 * services, so nobody can plant a phishing link behind a "Join call" button.
 *
 * The link is read with one pattern, the same in both languages, instead of each language's URL
 * parser (they disagree on odd input such as backslashes): https://, a host of letters, digits,
 * dots and dashes, optionally :443, then a path, query or fragment without spaces, backslashes or
 * control characters. No user name ("https://zoom.us@evil.example") and no other port.
 */
public final class MeetingLinks {

    public static final int URL_MAX = 2048;

    /** The services' own hosts; Zoom's company subdomains (acme.zoom.us) are allowed too. */
    static final Set<String> HOSTS = Set.of("meet.google.com", "teams.microsoft.com", "teams.live.com", "zoom.us",
            "meet.jit.si");
    private static final String ZOOM_SUBDOMAINS = ".zoom.us";

    private static final Pattern LINK = Pattern.compile(
            "^https://([a-z0-9.-]+)(?::443)?(?:[/?#][^\\s\\\\\\p{Cntrl}]*)?$", Pattern.CASE_INSENSITIVE);

    static final String TOO_LONG = "Keep the link under " + URL_MAX + " characters.";
    static final String NOT_A_LINK = "Enter a full link, starting with https://";
    static final String UNKNOWN_SERVICE = "Use a Google Meet, Microsoft Teams, Zoom or Jitsi link.";

    private MeetingLinks() {
    }

    /** Why this (trimmed, non-empty) link can't be used, or null if it can. */
    public static String check(String url) {
        if (url.length() > URL_MAX) {
            return TOO_LONG;
        }
        Matcher matcher = LINK.matcher(url);
        if (!matcher.matches()) {
            return NOT_A_LINK;
        }
        return isKnownHost(matcher.group(1).toLowerCase(Locale.ROOT)) ? null : UNKNOWN_SERVICE;
    }

    /** True for a link {@link #check} accepts. */
    public static boolean isAllowed(String url) {
        return url != null && check(url) == null;
    }

    static boolean isKnownHost(String host) {
        if (HOSTS.contains(host)) {
            return true;
        }
        if (!host.endsWith(ZOOM_SUBDOMAINS)) {
            return false;
        }
        String subdomain = host.substring(0, host.length() - ZOOM_SUBDOMAINS.length());
        return !subdomain.isEmpty() && !subdomain.startsWith(".") && !subdomain.endsWith(".")
                && !subdomain.contains("..") && !subdomain.startsWith("-");
    }
}
