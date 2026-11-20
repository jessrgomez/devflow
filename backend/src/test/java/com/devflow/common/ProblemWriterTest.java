package com.devflow.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;

class ProblemWriterTest {

    @Test
    void writesTheProblem() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        ProblemWriter.write(response, HttpStatus.CONFLICT, "write_conflict", "Saved \"meanwhile\".");
        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getContentAsString()).contains("\"code\":\"write_conflict\"", "Saved \\\"meanwhile\\\".");
    }

    @Test
    void writesThroughTheByteStreamWhenAnAnswerWasAlreadyBeingWrittenThatWay() throws Exception {
        // IdempotencyFilter: the controller's answer was written as bytes, then couldn't be kept.
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.getOutputStream();
        ProblemWriter.write(response, HttpStatus.INTERNAL_SERVER_ERROR, "server_error", "Try again.");
        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentAsString()).contains("\"code\":\"server_error\"");
    }
}
