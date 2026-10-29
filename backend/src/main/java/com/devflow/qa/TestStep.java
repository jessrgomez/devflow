package com.devflow.qa;

import jakarta.persistence.Embeddable;

/** One step of a test case: what to do and what should happen. */
@Embeddable
public record TestStep(String action, String expected) {
}
