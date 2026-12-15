package com.devflow.release;

import com.devflow.common.FieldErrors;
import com.devflow.common.Text;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What a recorded deployment must look like, from the Releases page and from CI
 * alike (src/utils/releaseValidation.js has the same rules and messages).
 */
final class DeploymentValidator {

    static final Set<String> ENVIRONMENTS = Set.of(Deployment.DEVELOPMENT, Deployment.STAGING, Deployment.UAT,
            Deployment.PRODUCTION);
    static final String ENVIRONMENT_MESSAGE = "Choose development, staging, uat or production.";
    static final Set<String> STATUSES = Set.of(Deployment.SUCCEEDED, Deployment.FAILED);
    static final Pattern COMMIT_SHA = Pattern.compile("^[0-9a-f]{7,40}$");
    static final int URL_MAX = 2048;
    static final int NOTES_MAX = 500;

    /** Cleaned values: status defaults to succeeded, the commit is lower-case, empty fields are null. */
    record Values(String environment, String status, String commitSha, String url, String notes) {

        static Values of(DeploymentRequest request) {
            String status = Text.trimToNull(request.status());
            String sha = Text.trimToNull(request.commitSha());
            return new Values(Text.trim(request.environment()), status == null ? Deployment.SUCCEEDED : status,
                    sha == null ? null : sha.toLowerCase(Locale.ROOT), Text.trimToNull(request.url()),
                    Text.trim(request.notes()));
        }
    }

    private DeploymentValidator() {
    }

    static FieldErrors validate(Values values) {
        FieldErrors errors = new FieldErrors();
        if (!ENVIRONMENTS.contains(values.environment())) {
            errors.add("environment", ENVIRONMENT_MESSAGE);
        }
        if (!STATUSES.contains(values.status())) {
            errors.add("status", "Choose whether the deployment succeeded or failed.");
        }
        if (values.commitSha() != null && !COMMIT_SHA.matcher(values.commitSha()).matches()) {
            errors.add("commitSha", "Enter a commit SHA: 7 to 40 letters a–f and digits.");
        }
        if (values.url() != null && !isWebLink(values.url())) {
            errors.add("url", "Enter a full link, starting with https://");
        }
        if (values.notes().length() > NOTES_MAX) {
            errors.add("notes", "Keep the notes under " + NOTES_MAX + " characters.");
        }
        return errors;
    }

    private static boolean isWebLink(String text) {
        if (text.length() > URL_MAX) {
            return false;
        }
        try {
            URI uri = new URI(text);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            return (scheme.equals("https") || scheme.equals("http")) && uri.getHost() != null;
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
