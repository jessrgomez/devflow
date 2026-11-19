package com.devflow.common;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;

/**
 * Writes an RFC 9457 problem from a servlet filter, which runs before (or around) the controllers and
 * so can't use ApiExceptionHandler. Same shape: { type, title, status, detail, code }.
 */
public final class ProblemWriter {

    private ProblemWriter() {
    }

    public static void write(HttpServletResponse response, HttpStatus status, String code, String detail)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType("application/problem+json");
        response.setCharacterEncoding("UTF-8");
        String body = "{\"type\":\"about:blank\",\"title\":\"" + json(status.getReasonPhrase())
                + "\",\"status\":" + status.value() + ",\"detail\":\"" + json(detail) + "\",\"code\":\""
                + json(code) + "\"}";
        try {
            response.getWriter().write(body);
        } catch (IllegalStateException streamInUse) {
            // The response was already being written as bytes (IdempotencyFilter replacing an answer
            // it couldn't keep): the same problem, through that stream.
            response.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String json(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
