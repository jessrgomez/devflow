package com.devflow.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TextTest {

    @Test
    void trimsLikeJavaScript() {
        assertThat(Text.trim("  hello \t\n﻿")).isEqualTo("hello");
        assertThat(Text.trim(null)).isEmpty();
        assertThat(Text.trimToNull("   ")).isNull();
    }

    @Test
    void truncatesWithAnEllipsisWithoutSplittingAnEmoji() {
        assertThat(Text.truncate("short", 10)).isEqualTo("short");
        assertThat(Text.truncate("abcdefghij", 5)).isEqualTo("abcd…");
        String withEmoji = "abc😀def";
        assertThat(Text.truncate(withEmoji, 5)).isEqualTo("abc…");
    }
}
