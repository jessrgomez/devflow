package com.devflow.handoff;

import com.devflow.common.FieldErrors;
import com.devflow.common.Text;
import com.devflow.release.Deployment;
import java.util.Set;

/**
 * What a Dev → QA handoff must look like (src/utils/handoffValidation.js has the same rules and
 * messages).
 */
final class HandoffValidator {

    static final int TEXT_MAX = 2000;
    static final int NOTES_MAX = 1000;
    /** Where QA can test: not production. */
    static final Set<String> ENVIRONMENTS = Set.of(Deployment.DEVELOPMENT, Deployment.STAGING, Deployment.UAT);

    /** Cleaned values: trimmed text, an empty environment is null. */
    record Values(String whatChanged, String howToTest, String environment, String notes) {

        static Values of(HandoffRequest request) {
            return new Values(Text.trim(request.whatChanged()), Text.trim(request.howToTest()),
                    Text.trimToNull(request.environment()), Text.trim(request.notes()));
        }
    }

    private HandoffValidator() {
    }

    static FieldErrors validate(Values values) {
        FieldErrors errors = new FieldErrors();
        if (values.whatChanged().isEmpty()) {
            errors.add("whatChanged", "Say what changed, so QA knows what to look at.");
        } else if (values.whatChanged().length() > TEXT_MAX) {
            errors.add("whatChanged", "Keep it under " + TEXT_MAX + " characters.");
        }
        if (values.howToTest().isEmpty()) {
            errors.add("howToTest", "Say how to test it: the steps, or the screen to open.");
        } else if (values.howToTest().length() > TEXT_MAX) {
            errors.add("howToTest", "Keep it under " + TEXT_MAX + " characters.");
        }
        if (values.environment() != null && !ENVIRONMENTS.contains(values.environment())) {
            errors.add("environment", "Choose development, staging or uat, or leave it empty.");
        }
        if (values.notes().length() > NOTES_MAX) {
            errors.add("notes", "Keep the notes under " + NOTES_MAX + " characters.");
        }
        return errors;
    }
}
