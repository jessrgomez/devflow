package com.devflow.qa;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class EvidenceRulesTest {

    @Test
    void acceptsOnlyTheListedFileTypesUpToTenMegabytes() {
        assertThat(EvidenceRules.checkFile("screen.PNG", 1000)).isNull();
        assertThat(EvidenceRules.checkFile("trace.har", 10L * 1024 * 1024)).isNull();
        assertThat(EvidenceRules.checkFile("big.mp4", 10L * 1024 * 1024 + 1))
                .isEqualTo("big.mp4 is 10 MB. Files can be up to 10 MB.");
        assertThat(EvidenceRules.checkFile("drawing.svg", 10))
                .isEqualTo("drawing.svg can’t be attached. Use an image, video, PDF or text log.");
        assertThat(EvidenceRules.checkFile("no-extension", 10)).contains("can’t be attached");
    }

    @Test
    void contentTypesComeFromTheExtension() {
        assertThat(EvidenceRules.CONTENT_TYPES.get(EvidenceRules.extension("Clip.MOV"))).isEqualTo("video/quicktime");
        assertThat(EvidenceRules.CONTENT_TYPES.get(EvidenceRules.extension("console.log"))).isEqualTo("text/plain");
    }

    @Test
    void parsesLinksLikeTheForm() {
        assertThat(EvidenceRules.parseLink("https://ci.example.com/runs/4821").url())
                .isEqualTo("https://ci.example.com/runs/4821");
        assertThat(EvidenceRules.parseLink("").error()).isEqualTo("Paste a link first.");
        assertThat(EvidenceRules.parseLink("ci.example.com/runs").error())
                .isEqualTo("Enter a full link, starting with https://");
        assertThat(EvidenceRules.parseLink("https://").error()).isEqualTo("Enter a full link, starting with https://");
        assertThat(EvidenceRules.parseLink("javascript:alert(1)").error())
                .isEqualTo("Only http and https links can be added.");
        assertThat(EvidenceRules.parseLink("ftp://files.example.com/x").error())
                .isEqualTo("Only http and https links can be added.");
    }

    @Test
    void describesLinksByHostAndPath() {
        assertThat(EvidenceRules.describeLink("https://ci.example.com/runs/4821?x=1")).isEqualTo("ci.example.com/runs/4821");
        assertThat(EvidenceRules.describeLink("https://example.com/")).isEqualTo("example.com");
    }

    @Test
    void formatsFileSizesLikeTheFrontend() {
        assertThat(EvidenceRules.formatFileSize(812)).isEqualTo("812 B");
        assertThat(EvidenceRules.formatFileSize(4300)).isEqualTo("4.2 KB");
        assertThat(EvidenceRules.formatFileSize(12L * 1024 * 1024)).isEqualTo("12 MB");
    }
}
