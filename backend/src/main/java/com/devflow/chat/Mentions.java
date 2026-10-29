package com.devflow.chat;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Finds who a message mentions as "@Full Name" (case-insensitive). Like the
 * chat UI's highlighting, the longest name wins ("@Alex Rivera" doesn't also
 * mention someone called "Alex"), and a mention ends where the name ends
 * ("@Alex Rivera," counts, "@Alex Riveras" doesn't). The "@" must not follow a
 * letter or digit, so "mail@Hana Kim" isn't a mention (the UI only suggests
 * names after a space or "(").
 */
final class Mentions {

    private Mentions() {
    }

    /** The people mentioned in {@code body}, in the order of {@code people}. */
    static <T> List<T> find(String body, List<T> people, Function<T, String> nameOf) {
        List<T> named = people.stream().filter(person -> !nameOf.apply(person).isBlank()).toList();
        if (named.isEmpty() || body.indexOf('@') == -1) {
            return List.of();
        }
        String names = named.stream()
                .map(nameOf)
                .sorted(Comparator.comparingInt(String::length).reversed())
                .map(Pattern::quote)
                .collect(Collectors.joining("|"));
        Pattern pattern = Pattern.compile("(?<![\\p{L}\\p{N}])@(" + names + ")(?![\\p{L}\\p{N}])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

        Set<String> mentionedNames = new HashSet<>();
        Matcher matcher = pattern.matcher(body);
        while (matcher.find()) {
            mentionedNames.add(matcher.group(1).toLowerCase(Locale.ROOT));
        }
        return named.stream()
                .filter(person -> mentionedNames.contains(nameOf.apply(person).toLowerCase(Locale.ROOT)))
                .toList();
    }
}
