package com.devflow.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class MentionsTest {

    private static final List<String> PEOPLE = List.of("Alex Rivera", "Alex", "Hana Kim", "Zoë Müller");

    private static List<String> mentioned(String body) {
        return Mentions.find(body, PEOPLE, Function.identity());
    }

    @Test
    void findsFullNamesCaseInsensitivelyInMemberOrder() {
        assertThat(mentioned("@hana kim and @ALEX RIVERA, please look")).containsExactly("Alex Rivera", "Hana Kim");
    }

    @Test
    void theLongestNameWins() {
        assertThat(mentioned("@Alex Rivera can you check?")).containsExactly("Alex Rivera");
        assertThat(mentioned("@Alex can you check?")).containsExactly("Alex");
        assertThat(mentioned("@Alex and @Alex Rivera")).containsExactly("Alex Rivera", "Alex");
    }

    @Test
    void aMentionEndsWhereTheNameEnds() {
        assertThat(mentioned("@Hana Kim, (@Alex Rivera) and @Zoë Müller.")).containsExactly("Alex Rivera",
                "Hana Kim", "Zoë Müller");
        assertThat(mentioned("@Hana Kimberly")).isEmpty();
        assertThat(mentioned("@Alexander")).isEmpty();
    }

    @Test
    void anAtSignAfterALetterOrDigitIsNotAMention() {
        assertThat(mentioned("mail@Hana Kim")).isEmpty();
        assertThat(mentioned("x2@Alex")).isEmpty();
        assertThat(mentioned("(@Alex)")).containsExactly("Alex");
    }

    @Test
    void repeatedMentionsCountOnce() {
        assertThat(mentioned("@Hana Kim @Hana Kim")).containsExactly("Hana Kim");
    }

    @Test
    void namesAreMatchedLiterally() {
        assertThat(Mentions.find("@A.B and @Ana (QA)", List.of("A.B", "AxB", "Ana (QA)"), Function.identity()))
                .containsExactly("A.B", "Ana (QA)");
    }
}
